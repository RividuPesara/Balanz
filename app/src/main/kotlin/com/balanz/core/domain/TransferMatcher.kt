package com.balanz.core.domain

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import java.util.TreeMap
import kotlin.math.abs

data class TransferSuggestion(val outflow: Transaction, val inflow: Transaction) {
    val feeCents: Long get() = TransferMatcher.feeCents(outflow, inflow)

    // set when one side is an unexplained amount holding the transfer and other money
    val splits: Boolean get() = outflow.amountCents != inflow.amountCents && feeCents == 0L
}

// one transaction the user can pick as the other side, splits when it holds more than the transfer
data class TransferCandidate(val txn: Transaction, val splits: Boolean, val feeCents: Long = 0)

object TransferMatcher {
    const val WINDOW_MILLIS = 30 * 60 * 1000L
    const val CHARGED_WINDOW_MILLIS = 4 * 60 * 60 * 1000L
    const val PICK_WINDOW_MILLIS = 3 * 24 * 60 * 60 * 1000L
    const val MAX_FEE_CENTS = 100_00L
    const val USUAL_FEE_CENTS = 25_00L
    private const val MAX_PARTS = 6

    private val OUTFLOWS = setOf(TxnType.EXPENSE, TxnType.UNKNOWN_OUT)
    // one side can be marked as a transfer before the other arrives
    private val CHARGED = setOf(TxnType.EXPENSE, TxnType.TRANSFER_OUT)
    private val INFLOWS = setOf(TxnType.INCOME, TxnType.UNKNOWN_IN)
    private val MOVED = Regex("""\b(?:transfer(?:red)?|trf|cefts?|slips)\b""", RegexOption.IGNORE_CASE)
    private val BOUGHT = Regex("""\b(?:pos|purchase)\b""", RegexOption.IGNORE_CASE)

    // the sending bank takes its charge on top, so a little more leaves than arrives
    fun feeCents(outflow: Transaction, inflow: Transaction): Long {
        val extra = outflow.amountCents - inflow.amountCents
        return if (outflow.type in CHARGED && extra in 1..MAX_FEE_CENTS && extra * 2 <= inflow.amountCents) extra else 0
    }

    fun matches(outflow: Transaction, inflow: Transaction): Boolean {
        if (outflow.type !in OUTFLOWS || inflow.type !in INFLOWS || inflow.amountCents == 0L) return false
        if (outflow.transferGroupId != null || inflow.transferGroupId != null) return false
        val outAccount = outflow.accountId ?: return false
        val inAccount = inflow.accountId ?: return false
        if (outAccount == inAccount) return false
        val fee = feeCents(outflow, inflow)
        if (outflow.amountCents != inflow.amountCents && fee == 0L) return false

        // the fixed charge between banks is telling enough to wait longer for a slow message
        val window = if (fee == USUAL_FEE_CENTS) CHARGED_WINDOW_MILLIS else WINDOW_MILLIS
        val bothSms = outflow.source == TxnSource.SMS && inflow.source == TxnSource.SMS
        if (bothSms && abs(outflow.occurredAt - inflow.occurredAt) <= window) return true

        // a bank with no credit sms only shows the inflow later as a gap with a time window
        val windowStart = inflow.windowStart
        return outflow.source == TxnSource.SMS && inflow.source == TxnSource.INFERRED &&
            windowStart != null && outflow.occurredAt in windowStart..inflow.occurredAt
    }

    private val closest = compareBy<TransferSuggestion>({ it.feeCents > 0 }, { abs(it.outflow.occurredAt - it.inflow.occurredAt) })

    fun suggestFor(txn: Transaction, candidates: List<Transaction>): TransferSuggestion? =
        candidates.asSequence()
            .filter { it.id != txn.id }
            .mapNotNull { other ->
                when {
                    matches(txn, other) -> TransferSuggestion(txn, other)
                    matches(other, txn) -> TransferSuggestion(other, txn)
                    else -> null
                }
            }
            .minWithOrNull(closest)

    // a bank with no credit sms can fold the transfer and other money into one bigger gap
    fun isPart(outflow: Transaction, inflow: Transaction): Boolean {
        if (outflow.type !in OUTFLOWS || inflow.type !in INFLOWS) return false
        if (outflow.transferGroupId != null || inflow.transferGroupId != null) return false
        val outAccount = outflow.accountId ?: return false
        if (outAccount == inflow.accountId || inflow.accountId == null) return false
        val (part, whole) = if (outflow.source == TxnSource.SMS) outflow to inflow else inflow to outflow
        val start = whole.windowStart ?: return false
        return part.source == TxnSource.SMS && whole.source == TxnSource.INFERRED &&
            part.amountCents in 1 until whole.amountCents && part.occurredAt in start..whole.occurredAt
    }

    // each transaction is used in at most one pair, exact amounts first then ones with a charge, then the closest in time
    fun suggestAll(transactions: List<Transaction>): List<TransferSuggestion> {
        val whole = eachOnce(wholePairs(transactions.filter { !it.isDecided() || !isPurchase(it) }).sortedWith(closest))
        // something bought or already filed is no piece of a bigger amount that moved
        val open = transactions.filter { !it.isDecided() && !isPurchase(it) }
        val sums = sums(open, whole)
        val used = (whole + sums).ids()
        val parts = open.filter { it.source == TxnSource.INFERRED }.flatMap { gap ->
            open.mapNotNull {
                when {
                    isPart(it, gap) -> TransferSuggestion(it, gap)
                    isPart(gap, it) -> TransferSuggestion(gap, it)
                    else -> null
                }
            }
        }
        val rest = parts.filter { it.outflow.id !in used && it.inflow.id !in used }
        return whole + sums + eachOnce(rest.sortedBy { abs(it.outflow.occurredAt - it.inflow.occurredAt) })
    }

    // pairs sure enough to leave out of the totals until the user links them or files them as something else
    fun likely(transactions: List<Transaction>): List<TransferSuggestion> {
        val undecided = transactions.filter { !it.isDecided() && !isPurchase(it) }
        val whole = eachOnce(wholePairs(undecided).filter { it.feeCents == 0L || it.inflow.source == TxnSource.SMS }.sortedWith(closest))
        return whole + sums(undecided, whole)
    }

    // a shop payment that happens to match money arriving elsewhere is still a payment
    fun isPurchase(txn: Transaction): Boolean {
        if (!txn.type.isOutflow || txn.source != TxnSource.SMS) return false
        val text = txn.rawSms.orEmpty()
        return !MOVED.containsMatchIn(text) && (txn.merchant != null || BOUGHT.containsMatchIn(text))
    }

    private fun Transaction.isDecided() = status == TxnStatus.CONFIRMED && categoryId != null

    private fun List<TransferSuggestion>.ids() = flatMap { listOf(it.outflow.id, it.inflow.id) }.toSet()

    // several transfers made before the other bank's next message all land in one gap
    private fun sums(transactions: List<Transaction>, taken: List<TransferSuggestion>): List<TransferSuggestion> {
        val used = taken.ids().toMutableSet()
        val byTime = transactions.filter { it.source == TxnSource.SMS && it.id !in used }.groupByTo(TreeMap()) { it.occurredAt }
        return transactions.filter { it.unexplained() && it.source == TxnSource.INFERRED && it.id !in used }.sortedBy { it.occurredAt }.flatMap { gap ->
            val inside = byTime.subMap(minOf(gap.windowStart ?: gap.occurredAt, gap.occurredAt), true, gap.occurredAt, true).values.flatten()
            val parts = inside.filter { it.id !in used && (isPart(it, gap) || isPart(gap, it)) }.sortedBy { it.occurredAt }
            onlySum(parts, gap.amountCents).onEach { used += it.id }
                .map { if (gap.type.isOutflow) TransferSuggestion(gap, it) else TransferSuggestion(it, gap) }
        }
    }

    // more than one way to reach the total would be a guess
    private fun onlySum(parts: List<Transaction>, total: Long): List<Transaction> {
        if (parts.size !in 2..MAX_PARTS) return emptyList()
        val ways = (1 until (1 shl parts.size)).map { mask -> parts.filterIndexed { i, _ -> mask shr i and 1 == 1 } }
        return ways.filter { way -> way.size > 1 && way.sumOf { it.amountCents } == total }.singleOrNull().orEmpty()
    }

    private fun wholePairs(transactions: List<Transaction>): List<TransferSuggestion> {
        val inflows = transactions.filter { it.type in INFLOWS }.groupByTo(TreeMap()) { it.amountCents }
        return transactions.filter { it.type in OUTFLOWS }.flatMap { out ->
            inflows.subMap(out.amountCents - MAX_FEE_CENTS, true, out.amountCents, true).values.flatten().filter { matches(out, it) }.map { TransferSuggestion(out, it) }
        }
    }

    private fun eachOnce(pairs: List<TransferSuggestion>): List<TransferSuggestion> {
        val used = mutableSetOf<Long>()
        return pairs.filter { p ->
            (p.outflow.id !in used && p.inflow.id !in used).also { ok -> if (ok) used += listOf(p.outflow.id, p.inflow.id) }
        }
    }

    // what the user can link by hand in another account, the same amount first then the closest in time
    fun candidates(txn: Transaction, accountId: Long, pool: List<Transaction>): List<TransferCandidate> = pool.asSequence()
        .filter { it.id != txn.id && it.accountId == accountId && it.accountId != txn.accountId && it.transferGroupId == null }
        .filter { it.type.isOutflow != txn.type.isOutflow }
        .filter { fits(txn, it) && near(txn, it) }
        .map { feeBetween(txn, it).let { fee -> TransferCandidate(it, it.amountCents != txn.amountCents && fee == 0L, fee) } }
        .sortedWith(compareBy<TransferCandidate> { it.splits }.thenBy { it.feeCents > 0 }.thenBy { abs(it.txn.occurredAt - txn.occurredAt) })
        .toList()

    private fun Transaction.unexplained() = (type == TxnType.UNKNOWN_IN || type == TxnType.UNKNOWN_OUT) && transferGroupId == null

    private fun feeBetween(a: Transaction, b: Transaction) = if (a.type.isOutflow) feeCents(a, b) else feeCents(b, a)

    private fun fits(a: Transaction, b: Transaction) = a.amountCents == b.amountCents || feeBetween(a, b) > 0 ||
        (b.unexplained() && b.amountCents > a.amountCents) || (a.unexplained() && a.amountCents > b.amountCents)

    private fun near(a: Transaction, b: Transaction): Boolean {
        if (abs(a.occurredAt - b.occurredAt) <= PICK_WINDOW_MILLIS) return true
        return covers(a, b.occurredAt) || covers(b, a.occurredAt)
    }

    private fun covers(gap: Transaction, at: Long) = gap.windowStart?.let { at in it..gap.occurredAt } == true
}
