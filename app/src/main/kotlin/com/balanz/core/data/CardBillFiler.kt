package com.balanz.core.data

import com.balanz.core.domain.CardBill
import com.balanz.core.domain.CardBills
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import kotlin.math.abs

class CardBillFiler @Inject constructor(
    private val transactions: TransactionRepo,
    private val accounts: AccountRepo,
    private val settings: SettingsRepo,
    private val tx: DbTransaction,
) {
    // the answer also covers what is already waiting for the same payee and every later bill
    suspend fun confirm(bill: CardBill) {
        val key = bill.payment?.let(CardBills::payeeKey)
        if (key != null) settings.answerCardBill(key, isBill = true)
        tx {
            file(bill.payment, bill.received)
            if (key != null) transactions.observePending().first().filter { CardBills.payeeKey(it) == key }.forEach { settle(it) }
        }
    }

    suspend fun reject(bill: CardBill) = listOfNotNull(bill.payment, bill.received).forEach { settings.answerCardBill(CardBills.answerKey(it), isBill = false) }

    // files a payment without asking when its payee was confirmed before
    suspend fun settle(txn: Transaction): Transaction {
        val payees = settings.current().cardBillPayees
        if (payees.isEmpty()) return txn
        val cards = accounts.observeActive().first().filter { it.isCredit }.map { it.id }.toSet()
        val known = CardBills.payeeKey(txn) in payees
        when {
            CardBills.isPayment(txn, cards) && known && cards.isNotEmpty() ->
                file(txn, near(txn).filter { CardBills.isReceived(it, cards) && CardBills.settles(txn, it) }.minByOrNull { abs(it.occurredAt - txn.occurredAt) })
            CardBills.isReceived(txn, cards) -> {
                val payment = near(txn).filter { it.type == TxnType.TRANSFER_OUT && it.accountId !in cards && CardBills.payeeKey(it) in payees && CardBills.settles(it, txn) }
                    .sortedBy { abs(it.occurredAt - txn.occurredAt) }.firstOrNull { transactions.linkedWith(it) == null } ?: return txn
                file(payment, txn)
            }
            else -> return txn
        }
        return transactions.get(txn.id) ?: txn
    }

    private suspend fun near(txn: Transaction) = transactions.between(txn.occurredAt - CardBills.SETTLES_WITHIN, txn.occurredAt + CardBills.SETTLES_WITHIN)

    private suspend fun file(payment: Transaction?, received: Transaction?) {
        if (payment != null && received != null) transactions.linkTransfer(payment.id, received.id)
        else (payment ?: received)?.let { transactions.markTransfer(it.id) }
    }
}
