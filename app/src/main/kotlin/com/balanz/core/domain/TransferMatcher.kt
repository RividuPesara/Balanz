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
    const val PICK_WINDOW_MILLIS = 3 * 24 * 60 * 60 * 1000L
    const val MAX_FEE_CENTS = 100_00L

    private val OUTFLOWS = setOf(TxnType.EXPENSE, TxnType.UNKNOWN_OUT)
    private val INFLOWS = setOf(TxnType.INCOME, TxnType.UNKNOWN_IN)

    // the sending bank takes its charge on top, so a little more leaves than arrives
    fun feeCents(outflow: Transaction, inflow: Transaction): Long {
        val extra = outflow.amountCents - inflow.amountCents
        return if (outflow.type == TxnType.EXPENSE && extra in 1..MAX_FEE_CENTS && extra * 2 <= inflow.amountCents) extra else 0
    }

    fun matches(outflow: Transaction, inflow: Transaction): Boolean {
        if (outflow.type !in OUTFLOWS || inflow.type !in INFLOWS) return false
        if (outflow.transferGroupId != null || inflow.transferGroupId != null) return false
        val outAccount = outflow.accountId ?: return false
        val inAccount = inflow.accountId ?: return false
        if (outAccount == inAccount) return false
        if (outflow.amountCents != inflow.amountCents && feeCents(outflow, inflow) == 0L) return false

        val bothSms = outflow.source == TxnSource.SMS && inflow.source == TxnSource.SMS
        if (bothSms && abs(outflow.occurredAt - inflow.occurredAt) <= WINDOW_MILLIS) return true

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
            part.amountCents < whole.amountCents && part.occurredAt in start..whole.occurredAt
    }

    // each transaction is used in at most one pair, exact amounts first then ones with a charge, then the closest in time
    fun suggestAll(transactions: List<Transaction>): List<TransferSuggestion> {
        val whole = wholePairs(transactions)
        val parts = transactions.filter { it.source == TxnSource.INFERRED }.flatMap { gap ->
            transactions.mapNotNull {
                when {
                    isPart(it, gap) -> TransferSuggestion(it, gap)
                    isPart(gap, it) -> TransferSuggestion(gap, it)
                    else -> null
                }
            }
        }
        return eachOnce(whole.sortedWith(closest) + parts.sortedBy { abs(it.outflow.occurredAt - it.inflow.occurredAt) })
    }

    // pairs sure enough to leave out of the totals until the user links them or files them as something else
    fun likely(transactions: List<Transaction>): List<TransferSuggestion> {
        val undecided = transactions.filter { it.status == TxnStatus.PENDING || it.categoryId == null }
        return eachOnce(wholePairs(undecided).filter { it.feeCents == 0L || it.inflow.source == TxnSource.SMS }.sortedWith(closest))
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
