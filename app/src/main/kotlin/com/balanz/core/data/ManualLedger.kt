package com.balanz.core.data

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnType
import java.util.UUID
import javax.inject.Inject

class ManualLedger @Inject constructor(
    private val transactions: TransactionRepo,
    private val accounts: AccountRepo,
    private val tx: DbTransaction,
    private val clock: Clock,
) {
    suspend fun save(txn: Transaction): Long = tx {
        val old = if (txn.id == 0L) null else transactions.get(txn.id)
        old?.let { adjust(it, -1) }
        val id = if (txn.id == 0L) transactions.insert(txn) else txn.id.also { transactions.update(txn) }
        adjust(txn, 1)
        id
    }

    // both sides of a transfer between two of the user's accounts share one group id
    suspend fun saveTransfer(out: Transaction, toAccountId: Long): Long = tx {
        val group = UUID.randomUUID().toString()
        val id = save(out.copy(type = TxnType.TRANSFER_OUT, transferGroupId = group))
        save(out.copy(id = 0, accountId = toAccountId, type = TxnType.TRANSFER_IN, transferGroupId = group, goalId = null))
        id
    }

    suspend fun delete(id: Long) = tx {
        val old = transactions.get(id) ?: return@tx
        adjust(old, -1)
        transactions.delete(id)
    }

    // accounts with an sms sender get their balance from the bank so only manual-only accounts follow hand entries
    private suspend fun adjust(txn: Transaction, sign: Int) {
        val accountId = txn.accountId ?: return
        val account = accounts.get(accountId) ?: return
        if (account.sender != null) {
            // a hand entry dated before the bank's last balance explains part of the gap that balance revealed
            val known = account.balanceUpdatedAt
            if (txn.source == TxnSource.MANUAL && known != null && txn.occurredAt <= known) transactions.absorbIntoGap(accountId, txn.occurredAt, sign * txn.signedCents, reopenUntil = known.takeIf { sign < 0 })
            return
        }
        val balance = account.balanceCents ?: return
        val delta = if (txn.type.isOutflow) -txn.amountCents else txn.amountCents
        accounts.updateBalance(accountId, balance + sign * delta, clock.now())
    }
}
