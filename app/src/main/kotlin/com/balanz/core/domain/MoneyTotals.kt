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
                outCents = txns.sumOf { it.spentCents },
                unexplainedInCents = sum(TxnType.UNKNOWN_IN),
                unexplainedOutCents = sum(TxnType.UNKNOWN_OUT),
                reviewCount = txns.count { it.status == TxnStatus.PENDING && (it.type == TxnType.INCOME || it.isSpending) },
            )
        }

        // a possible duplicate is counted once the user says it is a payment of its own
        fun settled(txns: List<Transaction>): List<Transaction> = txns.filter { !it.isUnansweredRepeat }

        // a screen passes the transfers found over all months, with only its own rows a side can be missing
        fun countable(txns: List<Transaction>, transfers: List<TransferSuggestion> = TransferMatcher.likely(settled(txns))): List<Transaction> {
            val moved = transfers.flatMap { listOf(it.outflow.id, it.inflow.id) }.toSet()
            return settled(txns).filter { it.id !in moved }
        }
    }
}
