package com.balanz.core.data

import com.balanz.core.common.smsBodyHash
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.database.DismissedSmsEntity
import com.balanz.core.database.TransactionDao
import com.balanz.core.database.TransactionEntity
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.domain.TransferCandidate
import com.balanz.core.domain.TransferMatcher
import com.balanz.core.domain.TransferSuggestion
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs

sealed interface GapMatch {
    data object None : GapMatch
    data class Absorbed(val gapId: Long) : GapMatch
    data class AlreadyExplained(val gapId: Long) : GapMatch
}

val Transaction.signedCents: Long get() = if (type.isOutflow) -amountCents else amountCents

val Transaction.isUnexplained: Boolean get() = (type == TxnType.UNKNOWN_IN || type == TxnType.UNKNOWN_OUT) && transferGroupId == null

class TransactionRepo @Inject constructor(
    private val dao: TransactionDao,
    private val tx: DbTransaction,
) {
    fun observeRecent(limit: Int = 20): Flow<List<Transaction>> = dao.observeRecent(limit).map(::models)

    fun observePending(): Flow<List<Transaction>> = dao.observeByStatus(TxnStatus.PENDING).map(::models)

    // looks through every month, 1500 also finds 1,500.75
    fun observeSearch(text: String): Flow<List<Transaction>> {
        val typed = text.trim()
        val cents = typed.toCentsOrNull()
        return dao.observeSearch(typed, cents, cents?.let { if ('.' in typed) it else it + 99 }, SEARCH_LIMIT).map(::models)
    }

    fun observeRepeated(): Flow<List<Transaction>> = dao.observeRepeated().map(::models)

    fun observePendingCount(): Flow<Int> = dao.observeCount(TxnStatus.PENDING)

    fun observeUncategorised(): Flow<List<Transaction>> = dao.observeUncategorised().map(::models)

    fun observeBetween(start: Long, end: Long): Flow<List<Transaction>> = dao.observeBetween(start, end).map(::models)

    fun observeEarliest(): Flow<Long?> = dao.observeEarliest()

    fun observeMovedSince(from: Long): Flow<Map<Long, Long>> = dao.observeMovedSince(from).map { list -> list.associate { it.accountId to it.cents } }

    // found over all months at once, a screen that pairs only its own rows can miss a side and then disagrees with the others
    fun observeLikely(): Flow<List<TransferSuggestion>> =
        dao.observeUndecided().distinctUntilChanged().map { TransferMatcher.likely(models(it)) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeForAccount(accountId: Long): Flow<List<Transaction>> = dao.observeForAccount(accountId).map(::models)

    suspend fun get(id: Long): Transaction? = dao.getById(id)?.toModel()

    suspend fun all(): List<Transaction> = models(dao.getAll())

    suspend fun hashExists(hash: String): Boolean = dao.hashExists(hash)

    // for phones that only know when a message was received, not when it was sent
    suspend fun liveCopyExists(body: String, receivedAt: Long): Boolean =
        dao.liveCopyExists(body, smsBodyHash(body), receivedAt - DELIVERY_MILLIS, receivedAt + STORED_LATER_MILLIS)

    suspend fun insert(txn: Transaction): Long {
        require(txn.amountCents > 0 || txn.needsAmount) { "amount must be positive" }
        return dao.insert(txn.toEntity())
    }

    suspend fun update(txn: Transaction) = dao.update(txn.toEntity())

    suspend fun setCategory(id: Long, categoryId: Long?, confirm: Boolean) =
        dao.setCategory(id, categoryId, if (confirm) TxnStatus.CONFIRMED else TxnStatus.PENDING)

    suspend fun delete(id: Long) = tx {
        val txn = dao.getById(id) ?: return@tx
        if (txn.smsHash != null) dao.remember(DismissedSmsEntity(txn.smsHash, smsBodyHash(txn.rawSms.orEmpty()), txn.occurredAt))
        // the bank charge came out of the same message as the transfer
        if (txn.type == TxnType.TRANSFER_OUT) txn.transferGroupId?.let { charges(it) }?.forEach { dao.delete(it.id) }
        dao.delete(id)
        releaseCopies(txn)
    }

    // a copy whose original is gone is the payment itself, otherwise it would stay out of the totals
    private suspend fun releaseCopies(gone: TransactionEntity) {
        dao.getDuplicatesOf(gone.id).groupBy { it.rawSms }.values.forEach { same ->
            val first = same.first().copy(possibleDuplicateOf = gone.possibleDuplicateOf)
            // a message sent again takes the place of the first one, that is when the money moved
            val sentAgain = gone.source == TxnSource.SMS && first.rawSms == gone.rawSms
            dao.update(if (sentAgain) first.copy(occurredAt = gone.occurredAt, balanceAfterCents = gone.balanceAfterCents) else first)
            same.drop(1).forEach { dao.update(it.copy(possibleDuplicateOf = first.id)) }
        }
    }

    fun observePendingIds(): Flow<List<Long>> = dao.observePendingIds()

    suspend fun netForAccount(accountId: Long): Long = dao.netForAccount(accountId)

    suspend fun setGoal(id: Long, goalId: Long?) = dao.setGoal(id, goalId)

    // the category decides the type so an unknown gap becomes a plain expense or income once it is explained
    suspend fun confirmCategory(id: Long, category: Category) = tx {
        val txn = dao.getById(id)?.toModel()?.takeUnless { it.needsAmount } ?: return@tx
        clearDuplicate(id)
        val type = when {
            category.kind == CategoryKind.INCOME -> TxnType.INCOME
            txn.type.isOutflow -> TxnType.EXPENSE
            // money that comes in for something bought gives that spending back
            else -> TxnType.REFUND
        }
        dao.update(txn.copy(type = type, categoryId = category.id, status = TxnStatus.CONFIRMED, transferGroupId = txn.transferGroupId.takeIf { !txn.type.isTransfer }, possibleDuplicateOf = null).toEntity())
    }

    // a notification can outlive the decision the user already made in the app
    // a possible repeat is only answered in the inbox, where the other payment is shown next to it
    suspend fun confirmIfPending(id: Long, category: Category) = tx {
        if (dao.getById(id)?.let { it.status == TxnStatus.PENDING && it.possibleDuplicateOf == null } == true) confirmCategory(id, category)
    }

    // a transfer whose other side never shows up in an sms still leaves spending and income totals
    suspend fun markTransfer(id: Long) = tx {
        val txn = dao.getById(id)?.toModel() ?: return@tx
        dao.markTransfer(id, if (txn.type.isOutflow) TxnType.TRANSFER_OUT else TxnType.TRANSFER_IN, UUID.randomUUID().toString())
    }

    suspend fun between(start: Long, end: Long): List<Transaction> = models(dao.getBetween(start, end))

    suspend fun inferredCovering(at: Long): List<Transaction> = models(dao.getInferredCovering(at))

    suspend fun mostUsedCategoryIds(types: List<TxnType>, since: Long): List<Long> = dao.mostUsedCategoryIds(types, since)

    suspend fun countSame(categoryId: Long, accountId: Long?, type: TxnType, amountCents: Long): Int =
        dao.countSame(categoryId, accountId, type, amountCents)

    suspend fun setAccount(id: Long, accountId: Long) = dao.setAccount(id, accountId)

    suspend fun markDuplicate(id: Long, of: Long) = dao.markDuplicate(id, of)

    suspend fun paidBefore(accountId: Long, amountCents: Long, merchant: String?, at: Long): Transaction? =
        dao.paidBefore(accountId, amountCents, merchant, at - REFUND_WINDOW, at)?.toModel()

    // the balance is worked out from when the bank sent a message, also after the user moves it to another day
    suspend fun rememberSentAt(txn: Transaction) {
        if (txn.smsHash != null) dao.remember(DismissedSmsEntity(txn.smsHash, smsBodyHash(txn.rawSms.orEmpty()), txn.occurredAt))
    }

    suspend fun confirmedFromRule(ruleId: Long): Int = dao.countConfirmedFromRule(ruleId)

    suspend fun confirmPendingBefore(before: Long): Int = dao.confirmPendingBefore(before)

    // sqlite limits how many ids fit in one query
    suspend fun keepWithoutReview(ids: List<Long>) = tx { ids.chunked(500).forEach { dao.confirmPending(it) } }

    // both sides share a group id and drop out of spending and income totals
    suspend fun linkTransfer(outflowId: Long, inflowId: Long): String = tx {
        val out = requireNotNull(dao.getById(outflowId)?.toModel()) { "no transaction $outflowId" }
        val inflow = requireNotNull(dao.getById(inflowId)?.toModel()) { "no transaction $inflowId" }
        val groupId = UUID.randomUUID().toString()
        val fee = TransferMatcher.feeCents(out, inflow)
        // an unexplained amount can hold the transfer and other money, the rest stays unexplained
        when {
            fee > 0 -> takeCharge(out, fee, groupId)
            out.amountCents > inflow.amountCents -> splitOff(out, inflow.amountCents)
            inflow.amountCents > out.amountCents -> splitOff(inflow, out.amountCents)
        }
        dao.markTransfer(outflowId, TxnType.TRANSFER_OUT, groupId)
        dao.markTransfer(inflowId, TxnType.TRANSFER_IN, groupId)
        groupId
    }

    // both sides go back to the inbox as they were before the link
    suspend fun unlinkTransfer(id: Long) = tx {
        val group = dao.getById(id)?.transferGroupId ?: return@tx
        val charges = charges(group)
        charges.forEach { dao.delete(it.id) }
        dao.getByGroup(group).map { it.toModel() }.forEach { t ->
            val type = when {
                t.source == TxnSource.INFERRED -> if (t.type.isOutflow) TxnType.UNKNOWN_OUT else TxnType.UNKNOWN_IN
                t.type.isOutflow -> TxnType.EXPENSE
                else -> TxnType.INCOME
            }
            val whole = if (t.type == TxnType.TRANSFER_OUT) t.amountCents + charges.sumOf { it.amountCents } else t.amountCents
            dao.update(t.copy(type = type, amountCents = whole, transferGroupId = null, status = TxnStatus.PENDING).toEntity())
        }
    }

    suspend fun linkedWith(txn: Transaction): Transaction? =
        txn.transferGroupId?.takeIf { txn.type.isTransfer }?.let { g -> dao.getByGroup(g).map { it.toModel() }.firstOrNull { it.id != txn.id && it.type.isTransfer } }

    // a charge shares its transfer's group id so undoing the link can put it back
    private suspend fun charges(group: String): List<Transaction> = models(dao.getByGroup(group)).filter { it.type == TxnType.EXPENSE }

    private suspend fun takeCharge(out: Transaction, fee: Long, groupId: String) {
        dao.update(out.copy(amountCents = out.amountCents - fee).toEntity())
        dao.insert(
            Transaction(
                accountId = out.accountId, type = TxnType.EXPENSE, amountCents = fee, status = TxnStatus.CONFIRMED, source = out.source,
                occurredAt = out.occurredAt, transferGroupId = groupId, ruleId = out.ruleId, note = CHARGE_NOTE,
                categoryId = dao.chargeCategory(CHARGE_NOTE),
            ).toEntity(),
        )
    }

    // splits part of an unexplained amount into its own row so each part can be explained on its own
    suspend fun splitUnexplained(id: Long, partCents: Long): Long = tx {
        val txn = requireNotNull(dao.getById(id)?.toModel()) { "no transaction $id" }
        require(txn.isUnexplained) { "only an unexplained amount can be split" }
        require(partCents in 1 until txn.amountCents) { "the part must be less than the whole" }
        splitOff(txn, txn.amountCents - partCents)
    }

    // the original row keeps the given amount and a new row takes the rest
    private suspend fun splitOff(txn: Transaction, keep: Long): Long {
        require(txn.isUnexplained) { "only an unexplained amount can be split" }
        dao.update(txn.copy(amountCents = keep).toEntity())
        return dao.insert(txn.copy(id = 0, amountCents = txn.amountCents - keep, status = TxnStatus.PENDING, categoryId = null).toEntity())
    }

    suspend fun transferCandidates(txn: Transaction, accountId: Long): List<TransferCandidate> {
        val window = TransferMatcher.PICK_WINDOW_MILLIS
        val from = minOf(txn.windowStart ?: txn.occurredAt, txn.occurredAt) - window
        val pool = models(dao.getBetween(from, txn.occurredAt + window)) + models(dao.getInferredCovering(txn.occurredAt))
        return TransferMatcher.candidates(txn, accountId, pool.distinctBy { it.id })
    }

    suspend fun signedBetween(accountId: Long, from: Long, to: Long): Long = dao.signedBetween(accountId, from, to)

    suspend fun lastPrinted(accountId: Long): Transaction? = dao.lastPrinted(accountId)?.toModel()

    suspend fun smsSentAt(accountId: Long, at: Long): Boolean = dao.smsSentAt(accountId, at)

    // the balance is part of the text, so a second payment would read differently
    suspend fun sentBefore(accountId: Long, body: String, at: Long): Transaction? =
        dao.sameText(accountId, body, at - RESEND_WINDOW, at + RESEND_WINDOW)?.toModel()

    // a payment typed in by hand that the bank sms is about to report again
    suspend fun manualTwin(accountId: Long, type: TxnType, amountCents: Long, at: Long, printed: Boolean): Transaction? =
        dao.manualTwin(accountId, if (type.isOutflow) listOf(type, TxnType.TRANSFER_OUT) else listOf(TxnType.INCOME, TxnType.REFUND, TxnType.TRANSFER_IN), amountCents, at, at - TWIN_WINDOW, at + TWIN_WINDOW, printed)?.toModel()

    // the hand entry keeps the bank's text so a second payment of the same amount is not taken for it too
    // with a balance its sms is the one that explains what the account holds
    suspend fun markReported(id: Long, sms: String, balance: Long?) = tx {
        dao.clearDuplicatesOf(id)
        dao.setReported(id, sms, balance)
    }

    // money recorded late inside a gap's window was part of that gap all along
    suspend fun absorbIntoGap(accountId: Long, at: Long, signedCents: Long, reopenUntil: Long? = null, sms: Boolean = false): GapMatch {
        // the sms a gap is measured from is already in that balance, only another one from the same moment is not
        val covering = dao.getInferredCovering(at).map { it.toModel() }.filter { it.accountId == accountId && (!sms || it.windowStart != at || dao.smsSentAt(accountId, at)) }
        val open = covering.filter { it.isUnexplained }.minByOrNull { it.occurredAt }
        if (open == null && reopenUntil != null) return GapMatch.Absorbed(reopenGap(accountId, at, reopenUntil, -signedCents))
        if (open == null) return covering.minByOrNull { it.occurredAt }?.let { GapMatch.AlreadyExplained(it.id) } ?: GapMatch.None
        val left = open.signedCents - signedCents
        when {
            left == 0L -> dao.delete(open.id)
            else -> dao.update(open.copy(type = if (left > 0) TxnType.UNKNOWN_IN else TxnType.UNKNOWN_OUT, amountCents = abs(left)).toEntity())
        }
        return GapMatch.Absorbed(open.id)
    }

    // undoing a hand entry whose gap was used up brings the unexplained amount back
    private suspend fun reopenGap(accountId: Long, from: Long, until: Long, signedCents: Long): Long = insert(
        Transaction(
            accountId = accountId,
            type = if (signedCents > 0) TxnType.UNKNOWN_IN else TxnType.UNKNOWN_OUT,
            amountCents = abs(signedCents),
            status = TxnStatus.PENDING,
            source = TxnSource.INFERRED,
            occurredAt = until,
            windowStart = from,
        ),
    )

    // some texts give the balance from before the payment, so a gap the size of that payment is taken back by the next one
    suspend fun dropStaleGap(accountId: Long, seenAt: Long, signedCents: Long): Boolean {
        val then = models(dao.getBetween(seenAt - 1, seenAt)).filter { it.accountId == accountId }
        val gap = then.firstOrNull { it.source == TxnSource.INFERRED && it.isUnexplained && it.signedCents == -signedCents } ?: return false
        if (then.none { it.source == TxnSource.SMS && it.occurredAt == seenAt && it.signedCents == signedCents }) return false
        dao.delete(gap.id)
        return true
    }

    // two payments after all, so the one that was left out until now explains money of its own
    suspend fun clearDuplicate(id: Long) = tx {
        val copy = dao.getById(id)?.toModel() ?: return@tx
        val original = dao.getById(copy.possibleDuplicateOf ?: return@tx)?.toModel()
        dao.clearDuplicate(id)
        val hand = original?.takeIf { it.source == TxnSource.MANUAL }
        val covered = hand?.takeIf { it.balanceAfterCents != null }
        if (covered != null && askAboutNext(covered, abs(copy.occurredAt - covered.occurredAt))) return@tx
        hand?.let { dao.setReported(it.id, null, null) }
        val leftOut = covered ?: copy.takeIf { it.status == TxnStatus.PENDING } ?: return@tx
        leftOut.accountId?.let { absorbIntoGap(it, leftOut.occurredAt, leftOut.signedCents) }
    }

    // when the closest payment was not the one typed in by hand, the next one of the same amount can still be
    // going outwards never asks about the same payment twice
    private suspend fun askAboutNext(hand: Transaction, distance: Long): Boolean {
        val type = if (hand.type.isOutflow) TxnType.EXPENSE else TxnType.INCOME
        val next = dao.nextReport(hand.accountId ?: return false, type, hand.amountCents, hand.occurredAt, distance, hand.occurredAt - TWIN_WINDOW, hand.occurredAt + TWIN_WINDOW) ?: return false
        dao.update(next.copy(possibleDuplicateOf = hand.id))
        dao.setReported(hand.id, next.rawSms, next.balanceAfterCents)
        return true
    }

    private companion object {
        const val CHARGE_NOTE = "Bank charge"
        const val DELIVERY_MILLIS = 10 * 60 * 1000L
        // the phone's own message app can note a message a moment before this one hears about it
        const val STORED_LATER_MILLIS = 60 * 1000L
        const val SEARCH_LIMIT = 300
        const val REFUND_WINDOW = 60L * 24 * 60 * 60 * 1000
        const val TWIN_WINDOW = 2 * 24 * 60 * 60 * 1000L
        private const val RESEND_WINDOW = 24 * 60 * 60 * 1000L
    }

    private fun models(list: List<TransactionEntity>) = list.map { it.toModel() }
}
