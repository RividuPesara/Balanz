package com.balanz.core.domain

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnType
import kotlin.math.abs

data class TransferSuggestion(val outflow: Transaction, val inflow: Transaction)

object TransferMatcher {
    const val WINDOW_MILLIS = 30 * 60 * 1000L

    private val OUTFLOWS = setOf(TxnType.EXPENSE, TxnType.UNKNOWN_OUT)
    private val INFLOWS = setOf(TxnType.INCOME, TxnType.UNKNOWN_IN)

    fun matches(outflow: Transaction, inflow: Transaction): Boolean {
        if (outflow.type !in OUTFLOWS || inflow.type !in INFLOWS) return false
        if (outflow.transferGroupId != null || inflow.transferGroupId != null) return false
        val outAccount = outflow.accountId ?: return false
        val inAccount = inflow.accountId ?: return false
        if (outAccount == inAccount || outflow.amountCents != inflow.amountCents) return false

        val bothSms = outflow.source == TxnSource.SMS && inflow.source == TxnSource.SMS
        if (bothSms && abs(outflow.occurredAt - inflow.occurredAt) <= WINDOW_MILLIS) return true

        // a bank with no credit sms only shows the inflow later as a gap with a time window
        val windowStart = inflow.windowStart
        return outflow.source == TxnSource.SMS && inflow.source == TxnSource.INFERRED &&
            windowStart != null && outflow.occurredAt in windowStart..inflow.occurredAt
    }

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
            .minByOrNull { abs(it.outflow.occurredAt - it.inflow.occurredAt) }

    // each transaction is used in at most one pair, closest in time first
    fun suggestAll(transactions: List<Transaction>): List<TransferSuggestion> {
        val inflows = transactions.filter { it.type in INFLOWS }.groupBy { it.amountCents }
        val pairs = transactions.filter { it.type in OUTFLOWS }
            .flatMap { out -> inflows[out.amountCents].orEmpty().filter { matches(out, it) }.map { TransferSuggestion(out, it) } }
            .sortedBy { abs(it.outflow.occurredAt - it.inflow.occurredAt) }
        val used = mutableSetOf<Long>()
        return pairs.filter { p ->
            (p.outflow.id !in used && p.inflow.id !in used).also { ok -> if (ok) used += listOf(p.outflow.id, p.inflow.id) }
        }
    }
}
