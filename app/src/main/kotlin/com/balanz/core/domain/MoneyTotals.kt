package com.balanz.core.domain

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType

// every screen adds up through here so home, history and budget can never disagree
data class MoneyTotals(
    val inCents: Long,
    val outCents: Long,
    val unexplainedInCents: Long,
    val unexplainedOutCents: Long,
    val reviewCount: Int,
) {
    companion object {
        fun of(txns: List<Transaction>): MoneyTotals {
            fun sum(type: TxnType) = txns.filter { it.type == type }.sumOf { it.amountCents }
            return MoneyTotals(
                inCents = sum(TxnType.INCOME),
                outCents = sum(TxnType.EXPENSE),
                unexplainedInCents = sum(TxnType.UNKNOWN_IN),
                unexplainedOutCents = sum(TxnType.UNKNOWN_OUT),
                reviewCount = txns.count { it.status == TxnStatus.PENDING && (it.type == TxnType.INCOME || it.type == TxnType.EXPENSE) },
            )
        }

        // needs both accounts in the list, so call it before leaving any account out
        fun countable(txns: List<Transaction>): List<Transaction> {
            // a possible duplicate is counted once the user says it is a payment of its own
            val settled = txns.filter { it.status != TxnStatus.PENDING || it.possibleDuplicateOf == null }
            val moved = TransferMatcher.likely(settled).flatMap { listOf(it.outflow.id, it.inflow.id) }.toSet()
            return if (moved.isEmpty()) settled else settled.filter { it.id !in moved }
        }
    }
}
