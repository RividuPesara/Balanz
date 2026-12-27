package com.balanz.core.sms

import com.balanz.core.common.formatMoney
import com.balanz.core.common.normalize
import com.balanz.core.common.smsHash
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRuleRepo
import com.balanz.core.data.DbTransaction
import com.balanz.core.data.GapMatch
import com.balanz.core.data.RuleRepo
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.data.UnmatchedSmsRepo
import com.balanz.core.data.signedCents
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
import com.balanz.core.rules.NotPayment
import com.balanz.core.rules.RuleEngine
import com.balanz.core.rules.RuleResult
import com.balanz.core.rules.ShopName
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
    // payments from before reviewFrom are filed in the same step, so an import that is cut short leaves none of them waiting
    suspend fun process(sms: IncomingSms, engine: RuleEngine? = null, reviewFrom: Long = 0): ProcessResult {
        val ruleEngine = engine ?: buildEngine()
        // a bank clock running ahead would make every later message look older than this one
        val dated = if (sms.sentAt > sms.receivedAt + CLOCK_SKEW) sms.copy(sentAt = sms.receivedAt, sentAtKnown = false) else sms
        return tx {
            val result = processLocked(dated, ruleEngine)
            val older = (result as? ProcessResult.Recorded)?.let { listOfNotNull(it.transaction, it.inferred) }.orEmpty().filter { it.occurredAt < reviewFrom }
            if (older.isNotEmpty()) transactions.keepWithoutReview(older.map { it.id })
            result
        }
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

    // the last sms can be older than the import period, it still says what the account holds
    suspend fun fillUnknownBalances(newestFirst: List<IncomingSms>, engine: RuleEngine) {
        newestFirst.groupBy { it.sender.uppercase() }.forEach { (sender, messages) ->
            val candidates = accounts.forSender(sender)
            candidates.filter { it.balanceCents == null }.forEach { account ->
                messages.firstNotNullOfOrNull { sms ->
                    val match = runCatching { engine.evaluate(sms.sender, sms.body) }.getOrNull() as? RuleResult.Matched
                    match?.balanceCents?.takeIf { resolveAccount(candidates, match.accountDigits, match.accountTail)?.id == account.id }?.let { it to sms.sentAt }
                }?.let { (balance, at) ->
                    tx { if (accounts.get(account.id)?.balanceCents == null) accounts.updateBalance(account.id, balance, at) }
                }
            }
        }
    }

    suspend fun assignAccount(transactionId: Long, accountId: Long): Transaction? = tx {
        val found = requireNotNull(transactions.get(transactionId)) { "no transaction $transactionId" }
        val account = requireNotNull(accounts.get(accountId)) { "no account $accountId" }
        val direction = if (found.type.isOutflow) Direction.OUT else Direction.IN
        val txn = if (found.needsAmount) found.copy(amountCents = rupeesFromBalance(account, direction, found.balanceAfterCents, found.occurredAt)) else found
        if (txn != found) transactions.update(txn)
        transactions.setAccount(transactionId, accountId)
        val balance = txn.balanceAfterCents
        if (balance == null || !isNext(account, txn.occurredAt, txn.signedCents, balance)) {
            if (!isNewer(account, txn.occurredAt) && !txn.needsAmount) transactions.absorbIntoGap(accountId, insideGap(account, txn.occurredAt), txn.signedCents)
            null
        } else {
            val inferred = recordGap(account, direction, txn.amountCents, balance, txn.occurredAt)
            accounts.updateBalance(accountId, balance, txn.occurredAt)
            inferred
        }
    }

    private suspend fun processLocked(sms: IncomingSms, engine: RuleEngine): ProcessResult {
        val candidates = accounts.forSender(sms.sender)
        // a bank whose only account was archived is not offered again as a new bank
        if (candidates.isEmpty() && (engine.isIgnoredSender(sms.sender) || accounts.isArchivedSender(sms.sender))) return ProcessResult.UnknownSender

        val hash = smsHash(sms.sender, sms.sentAt, sms.body)
        if (transactions.hashExists(hash) || unmatched.hashExists(hash)) return ProcessResult.Duplicate
        if (!sms.sentAtKnown && transactions.liveCopyExists(sms.body, sms.sentAt)) return ProcessResult.Duplicate
        if (candidates.isEmpty()) return keepNewSender(sms, engine, hash)

        val match = when (val r = engine.evaluate(sms.sender, sms.body)) {
            RuleResult.Blocked -> return ProcessResult.Blocked
            RuleResult.Ignored -> return ProcessResult.Ignored
            is RuleResult.NoMatch -> {
                if (BankText.isAdvert(r.text)) return ProcessResult.Ignored
                val id = unmatched.insert(UnmatchedSms(sender = sms.sender, body = sms.body, receivedAt = sms.receivedAt, sentAt = sms.sentAt, smsHash = hash))
                return ProcessResult.Unmatched(id, sms.sender, engine.formatChanged(sms.sender, r.text))
            }
            is RuleResult.Matched -> r
        }

        // a broad rule can still fit a declined payment or a reminder, so it waits for review unless the rule was taught on that wording
        if (NotPayment.reason(withoutShop(normalize(sms.body), match.merchant)) != null && NotPayment.reason(match.rule.template) == null) {
            val id = unmatched.insert(UnmatchedSms(sender = sms.sender, body = sms.body, receivedAt = sms.receivedAt, sentAt = sms.sentAt, smsHash = hash))
            return ProcessResult.Unmatched(id, sms.sender)
        }

        // zero amounts are card checks and holds that move no money
        val printed = match.amountCents?.takeIf { it > 0 } ?: return ProcessResult.Ignored
        val rule = match.rule
        val account = resolveAccount(candidates, match.accountDigits, match.accountTail)
        val balance = match.balanceCents
        val known = account?.let { if (balance == null) it else knownAt(it, sms.sentAt) }
        val type = if (rule.direction == Direction.IN) TxnType.INCOME else TxnType.EXPENSE
        val foreign = match.currency != null
        val amount = if (foreign) rupeesFromBalance(known, rule.direction, balance, sms.sentAt) else printed
        val signed = if (rule.direction == Direction.IN) amount else -amount
        val repeat = account?.takeIf { balance != null }?.let { transactions.sentBefore(it.id, sms.body, sms.sentAt) }
        // the first copy was removed in favour of the hand entry, which answers for this one too
        if (repeat?.source == TxnSource.MANUAL) return ProcessResult.Duplicate
        // a message sent again prints what the balance was back then, not what it is
        val canReconcile = known != null && balance != null && repeat == null && isNext(known, sms.sentAt, signed, balance)

        // a hand entry for the same payment is kept out of the sums and the sms is flagged instead
        val twin = account?.takeIf { amount > 0 && repeat == null }?.let { transactions.manualTwin(it.id, type, amount, sms.sentAt, printed = balance != null) }
        if (known != null && twin != null) handOver(twin, known, sms, balance)
        val inferred = if (canReconcile) recordGap(known, rule.direction, amount, balance, sms.sentAt) else null
        // an sms older than the known balance was already inside a gap when that balance arrived
        val late = if (known != null && amount > 0 && repeat == null && !canReconcile && !isNewer(known, sms.sentAt)) transactions.absorbIntoGap(known.id, insideGap(known, sms.sentAt), signed) else GapMatch.None
        val duplicateOf = twin?.id ?: repeat?.id ?: (late as? GapMatch.AlreadyExplained)?.gapId

        val trusted = !rule.needsTrust || transactions.confirmedFromRule(rule.id) >= SmsRule.TRUST_AFTER
        val confirmed = rule.autoConfirm && trusted && !rule.askTransfer && rule.defaultCategoryId != null && duplicateOf == null && !foreign
        val draft = Transaction(
            accountId = account?.id,
            type = type,
            amountCents = amount,
            categoryId = rule.defaultCategoryId,
            status = if (confirmed) TxnStatus.CONFIRMED else TxnStatus.PENDING,
            source = TxnSource.SMS,
            occurredAt = sms.sentAt,
            balanceAfterCents = balance.takeIf { repeat == null },
            ruleId = rule.id,
            merchant = match.merchant,
            rawSms = sms.body,
            smsHash = hash,
            note = match.currency?.let { "$it ${formatMoney(printed, alwaysShowCents = true)}" },
            possibleDuplicateOf = duplicateOf,
        )
        // a bank rule's own category wins and transfer prompts must stay pending for the user
        val auto = if (rule.defaultCategoryId == null && !rule.askTransfer && duplicateOf == null && !foreign) CategoryRuleMatcher.match(categoryRules.active(), draft) else null
        // a taught rule still earns its trust first, so a category rule only fills the category until then
        val filed = auto?.let { draft.copy(categoryId = it.rule.categoryId, status = if (trusted) TxnStatus.CONFIRMED else TxnStatus.PENDING) } ?: draft
        val saved = filed.copy(id = transactions.insert(filed))

        if (canReconcile && known == account) accounts.updateBalance(known.id, balance, sms.sentAt)

        // the inferred gap is often the transfer when the receiving bank sends no credit sms
        return ProcessResult.Recorded(saved, inferred, saved.takeUnless { it.needsAmount }?.let { findTransfer(it) } ?: inferred?.let { findTransfer(it) })
    }

    // the bank knows when the money moved, so its sms explains the balance from here on and the hand entry stops doing so
    private suspend fun handOver(twin: Transaction, known: Account, sms: IncomingSms, balance: Long?) {
        // one taken over from another payment has already stopped
        val counted = twin.rawSms == null && !isNewer(known, twin.occurredAt)
        if (counted) transactions.absorbIntoGap(known.id, twin.occurredAt, -twin.signedCents)
        transactions.markReported(twin.id, sms.body, balance ?: known.balanceCents.takeIf { counted || !isNewer(known, sms.sentAt) })
    }

    private fun withoutShop(text: String, shop: String?): String =
        if (shop != null && ShopName.isName(shop)) text.replaceFirst(shop, ShopName.PLACEHOLDER) else text

    // zero when the balances cannot tell, then the user is asked
    private suspend fun rupeesFromBalance(account: Account?, direction: Direction, balance: Long?, at: Long): Long {
        val last = account?.balanceCents ?: return 0
        if (balance == null || !isNewer(account, at)) return 0
        val recorded = account.balanceUpdatedAt?.let { transactions.signedBetween(account.id, it, at) } ?: 0
        val moved = balance - last - recorded
        return (if (direction == Direction.IN) moved else -moved).coerceAtLeast(0)
    }

    // a bank the user has not added yet is kept so it can become an account instead of being lost
    private suspend fun keepNewSender(sms: IncomingSms, engine: RuleEngine, hash: String): ProcessResult {
        val text = when (val r = engine.evaluate(sms.sender, sms.body)) {
            RuleResult.Blocked -> return ProcessResult.Blocked
            is RuleResult.NoMatch -> r.text
            is RuleResult.Matched -> null
            RuleResult.Ignored -> return ProcessResult.UnknownSender
        }
        if (text != null && !BankText.looksLikeBank(text)) return ProcessResult.UnknownSender
        val id = unmatched.insert(UnmatchedSms(sender = sms.sender, body = sms.body, receivedAt = sms.receivedAt, sentAt = sms.sentAt, smsHash = hash))
        return ProcessResult.NewSender(id, sms.sender)
    }

    private suspend fun recordGap(account: Account, direction: Direction, amount: Long, balance: Long, at: Long): Transaction? {
        val recorded = account.balanceUpdatedAt?.let { transactions.signedBetween(account.id, it, at) } ?: 0
        val gap = BalanceReconciler.check(account, direction, amount, balance, at, recorded) ?: return null
        if (account.balanceUpdatedAt?.let { transactions.dropStaleGap(account.id, it, gap.signedCents) } == true) return null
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
        val window = TransferMatcher.CHARGED_WINDOW_MILLIS
        val from = minOf(txn.windowStart ?: txn.occurredAt, txn.occurredAt - window)
        val nearby = transactions.between(from, txn.occurredAt + window)
        val covering = transactions.inferredCovering(txn.occurredAt)
        return TransferMatcher.suggestFor(txn, (nearby + covering).distinctBy { it.id })
    }

    // a balance typed in by hand is newer than every past sms, so those are checked against the last one the bank printed
    private suspend fun knownAt(account: Account, at: Long): Account {
        val updatedAt = account.balanceUpdatedAt
        if (updatedAt == null || at >= updatedAt || transactions.smsSentAt(account.id, updatedAt)) return account
        val last = transactions.lastPrinted(account.id)
        if (last != null && last.occurredAt > at) return account
        if (transactions.inferredCovering(at).any { it.accountId == account.id }) return account
        return account.copy(balanceCents = last?.balanceAfterCents, balanceUpdatedAt = last?.occurredAt)
    }

    // two messages can share a second, then the balances tell which one came last
    private fun isNext(account: Account, at: Long, signed: Long, balance: Long): Boolean =
        isNewer(account, at) || (account.balanceUpdatedAt == at && account.balanceCents == balance - signed)

    // a gap ends just before the message that revealed it, so one from that same second is moved inside
    private fun insideGap(account: Account, at: Long): Long = if (at == account.balanceUpdatedAt) at - 1 else at

    // an older sms must never move the balance back or reconcile against a newer one
    private fun isNewer(account: Account, at: Long): Boolean = account.balanceUpdatedAt.let { it == null || at > it }

    companion object {
        private const val MIN_TAIL = 3
        const val CLOCK_SKEW = 5 * 60_000L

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
