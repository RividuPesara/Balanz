package com.balanz.core.sms

import com.balanz.core.common.smsHash
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRuleRepo
import com.balanz.core.data.DbTransaction
import com.balanz.core.data.RuleRepo
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.data.UnmatchedSmsRepo
import com.balanz.core.domain.BalanceReconciler
import com.balanz.core.domain.CategoryRuleMatcher
import com.balanz.core.domain.TransferMatcher
import com.balanz.core.domain.TransferSuggestion
import com.balanz.core.model.Account
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.model.UnmatchedSms
import com.balanz.core.rules.BankText
import com.balanz.core.rules.RuleEngine
import com.balanz.core.rules.RuleResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class IncomingSms(val sender: String, val body: String, val sentAt: Long, val receivedAt: Long, val sentAtKnown: Boolean = true)

sealed interface ProcessResult {
    data object UnknownSender : ProcessResult
    data object Duplicate : ProcessResult
    data object Blocked : ProcessResult
    data object Ignored : ProcessResult
    data class Unmatched(val id: Long, val sender: String, val formatChanged: Boolean = false) : ProcessResult
    data class NewSender(val id: Long, val sender: String) : ProcessResult
    data class Recorded(
        val transaction: Transaction,
        val inferred: Transaction?,
        val transfer: TransferSuggestion?,
    ) : ProcessResult
}

@Singleton
class SmsPipeline @Inject constructor(
    private val accounts: AccountRepo,
    private val transactions: TransactionRepo,
    private val unmatched: UnmatchedSmsRepo,
    private val rules: RuleRepo,
    private val settings: SettingsRepo,
    private val tx: DbTransaction,
    private val categoryRules: CategoryRuleRepo,
) {
    suspend fun buildEngine(): RuleEngine = settings.current().let { RuleEngine(rules.enabled(), it.blockKeywords, it.ignoredSenders) }

    // pass an engine when feeding many messages so the rules compile once
    suspend fun process(sms: IncomingSms, engine: RuleEngine? = null): ProcessResult {
        val ruleEngine = engine ?: buildEngine()
        return tx { processLocked(sms, ruleEngine) }
    }

    // returns how many unmatched messages from this sender were consumed
    suspend fun reprocess(sender: String): Int {
        if (accounts.forSender(sender).isEmpty()) return 0
        val engine = buildEngine()
        return unmatched.forSenderOldestFirst(sender).count { row ->
            tx {
                // the row goes first or its own hash would mark the message as a duplicate
                unmatched.delete(row.id)
                processLocked(IncomingSms(row.sender, row.body, row.sentAt, row.receivedAt), engine)
            } !is ProcessResult.Unmatched
        }
    }

    suspend fun assignAccount(transactionId: Long, accountId: Long): Transaction? = tx {
        val txn = requireNotNull(transactions.get(transactionId)) { "no transaction $transactionId" }
        val account = requireNotNull(accounts.get(accountId)) { "no account $accountId" }
        transactions.setAccount(transactionId, accountId)
        val balance = txn.balanceAfterCents
        if (balance == null || !isNext(account, txn, balance)) {
            if (txn.accountId == null && !isNewer(account, txn.occurredAt)) settleGap(txn.copy(accountId = accountId))
            null
        } else {
            val direction = if (txn.type.isOutflow) Direction.OUT else Direction.IN
            val inferred = recordGap(account, direction, txn.amountCents, balance, txn.occurredAt)
            accounts.updateBalance(accountId, balance, txn.occurredAt)
            inferred
        }
    }

    private suspend fun processLocked(sms: IncomingSms, engine: RuleEngine): ProcessResult {
        val candidates = accounts.forSender(sms.sender)
        if (candidates.isEmpty() && engine.isIgnoredSender(sms.sender)) return ProcessResult.UnknownSender

        val hash = smsHash(sms.sender, sms.sentAt, sms.body)
        if (transactions.hashExists(hash) || unmatched.hashExists(hash)) return ProcessResult.Duplicate
        if (!sms.sentAtKnown && transactions.liveCopyExists(sms.body, sms.sentAt)) return ProcessResult.Duplicate
        if (candidates.isEmpty()) return keepNewSender(sms, engine, hash)

        val match = when (val r = engine.evaluate(sms.sender, sms.body)) {
            RuleResult.Blocked -> return ProcessResult.Blocked
            RuleResult.Ignored -> return ProcessResult.Ignored
            is RuleResult.NoMatch -> {
                val id = unmatched.insert(UnmatchedSms(sender = sms.sender, body = sms.body, receivedAt = sms.receivedAt, sentAt = sms.sentAt, smsHash = hash))
                return ProcessResult.Unmatched(id, sms.sender, engine.formatChanged(sms.sender, r.text))
            }
            is RuleResult.Matched -> r
        }

        // zero amounts are card checks and holds that move no money
        val amount = match.amountCents?.takeIf { it > 0 } ?: return ProcessResult.Ignored
        val rule = match.rule
        val account = resolveAccount(candidates, match.accountDigits, match.accountTail)
        val balance = match.balanceCents
        val trusted = !rule.needsTrust || transactions.confirmedFromRule(rule.id) >= SmsRule.TRUST_AFTER
        val confirmed = rule.autoConfirm && trusted && !rule.askTransfer && rule.defaultCategoryId != null
        val draft = Transaction(
            accountId = account?.id,
            type = if (rule.direction == Direction.IN) TxnType.INCOME else TxnType.EXPENSE,
            amountCents = amount,
            categoryId = rule.defaultCategoryId,
            status = if (confirmed) TxnStatus.CONFIRMED else TxnStatus.PENDING,
            source = TxnSource.SMS,
            occurredAt = sms.sentAt,
            balanceAfterCents = balance,
            ruleId = rule.id,
            merchant = match.merchant,
            rawSms = sms.body,
            smsHash = hash,
        )
        // a bank rule's own category wins and transfer prompts must stay pending for the user
        val auto = if (rule.defaultCategoryId == null && !rule.askTransfer) CategoryRuleMatcher.match(categoryRules.active(), draft) else null
        val filed = auto?.let { draft.copy(categoryId = it.rule.categoryId, status = TxnStatus.CONFIRMED) } ?: draft

        val canReconcile = account != null && balance != null && isNext(account, draft, balance)
        val inferred = if (canReconcile) recordGap(account, rule.direction, amount, balance, sms.sentAt) else null
        val inserted = filed.copy(id = transactions.insert(filed))
        if (canReconcile) accounts.updateBalance(account.id, balance, sms.sentAt)
        val saved = if (account != null && !canReconcile && !isNewer(account, sms.sentAt)) settleGap(inserted) else inserted

        // the inferred gap is often the transfer when the receiving bank sends no credit sms
        return ProcessResult.Recorded(saved, inferred, findTransfer(saved) ?: inferred?.let { findTransfer(it) })
    }

    // a bank the user has not added yet is kept so it can become an account instead of being lost
    private suspend fun keepNewSender(sms: IncomingSms, engine: RuleEngine, hash: String): ProcessResult {
        val text = when (val r = engine.evaluate(sms.sender, sms.body)) {
            RuleResult.Blocked -> return ProcessResult.Blocked
            is RuleResult.NoMatch -> r.text
            is RuleResult.Matched -> null
            RuleResult.Ignored -> return ProcessResult.UnknownSender
        }
        // rules left over from an archived account do not make its bank new again
        val wanted = if (text == null) !accounts.hasArchived(sms.sender) else BankText.looksLikeBank(text)
        if (!wanted) return ProcessResult.UnknownSender
        val id = unmatched.insert(UnmatchedSms(sender = sms.sender, body = sms.body, receivedAt = sms.receivedAt, sentAt = sms.sentAt, smsHash = hash))
        return ProcessResult.NewSender(id, sms.sender)
    }

    private suspend fun recordGap(account: Account, direction: Direction, amount: Long, balance: Long, at: Long): Transaction? {
        val gap = BalanceReconciler.check(account, direction, amount, balance, at) ?: return null
        val draft = Transaction(
            accountId = account.id,
            type = if (gap.signedCents > 0) TxnType.UNKNOWN_IN else TxnType.UNKNOWN_OUT,
            amountCents = abs(gap.signedCents),
            status = TxnStatus.PENDING,
            source = TxnSource.INFERRED,
            // one millisecond earlier so the gap sorts before the sms that revealed it
            occurredAt = at - 1,
            windowStart = gap.from,
        )
        return draft.copy(id = transactions.insert(draft))
    }

    private suspend fun findTransfer(txn: Transaction): TransferSuggestion? {
        val window = TransferMatcher.WINDOW_MILLIS
        val from = minOf(txn.windowStart ?: txn.occurredAt, txn.occurredAt - window)
        val nearby = transactions.between(from, txn.occurredAt + window)
        val covering = transactions.inferredCovering(txn.occurredAt)
        return TransferMatcher.suggestFor(txn, (nearby + covering).distinctBy { it.id })
    }

    // a late message explains money that was already booked as a gap so the gap shrinks by it
    private suspend fun settleGap(txn: Transaction): Transaction {
        val gaps = transactions.gapsCovering(txn.accountId ?: return txn, txn.occurredAt)
        val gap = gaps.firstOrNull { signed(it) == signed(txn) } ?: gaps.firstOrNull { it.transferGroupId == null } ?: return txn
        val rest = signed(gap) - signed(txn)
        if (rest == 0L) return replaceGap(gap, txn)
        val sameSide = (rest < 0) == gap.type.isOutflow
        transactions.update(
            if (sameSide) gap.copy(amountCents = abs(rest))
            else gap.copy(amountCents = abs(rest), type = if (rest > 0) TxnType.UNKNOWN_IN else TxnType.UNKNOWN_OUT, categoryId = null, goalId = null, status = TxnStatus.PENDING),
        )
        return txn
    }

    // what the user already said about the gap now belongs to the message that explains it
    private suspend fun replaceGap(gap: Transaction, txn: Transaction): Transaction {
        val unexplained = gap.type == TxnType.UNKNOWN_IN || gap.type == TxnType.UNKNOWN_OUT
        val merged = if (gap.status == TxnStatus.PENDING || txn.status == TxnStatus.CONFIRMED) txn else txn.copy(
            type = if (unexplained) txn.type else gap.type,
            categoryId = gap.categoryId,
            status = TxnStatus.CONFIRMED,
            note = txn.note ?: gap.note,
            goalId = gap.goalId,
            transferGroupId = gap.transferGroupId,
        )
        transactions.moveTags(gap.id, txn.id)
        transactions.delete(gap.id)
        transactions.update(merged)
        return merged
    }

    private fun signed(txn: Transaction): Long = if (txn.type.isOutflow) -txn.amountCents else txn.amountCents

    // two messages can share a second, then the balances tell which one came last
    private fun isNext(account: Account, txn: Transaction, balance: Long): Boolean =
        isNewer(account, txn.occurredAt) || (account.balanceUpdatedAt == txn.occurredAt && account.balanceCents == balance - signed(txn))

    // an older sms must never move the balance back or reconcile against a newer one
    private fun isNewer(account: Account, at: Long): Boolean = account.balanceUpdatedAt.let { it == null || at > it }

    companion object {
        private const val MIN_TAIL = 3

        fun resolveAccount(candidates: List<Account>, digits: String?, tail: String? = digits): Account? {
            if (digits.isNullOrEmpty()) return candidates.singleOrNull()
            val bySuffix = candidates.filter { a -> a.accountSuffix?.let { digits.endsWith(it) } == true }
            if (bySuffix.size == 1) return bySuffix.single()
            // the user may have saved four digits while the bank only shows three
            val byTail = candidates.filter { a -> tail != null && tail.length >= MIN_TAIL && a.accountSuffix?.endsWith(tail) == true }
            if (bySuffix.isEmpty() && byTail.size == 1) return byTail.single()
            // a lone account with no suffix configured still owns its sender
            return candidates.singleOrNull()?.takeIf { it.accountSuffix == null && bySuffix.isEmpty() }
        }
    }
}
