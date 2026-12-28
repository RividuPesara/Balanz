package com.balanz.core.data

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import java.util.UUID
import javax.inject.Inject

class ManualLedger @Inject constructor(
    private val transactions: TransactionRepo,
    private val accounts: AccountRepo,
    private val tx: DbTransaction,
    private val clock: Clock,
) {
    suspend fun save(edited: Transaction): Long = tx {
        val old = if (edited.id == 0L) null else transactions.get(edited.id)
        // the sms can arrive while a hand entry is open, and what it said only holds for its own account
        val reported = old?.takeIf { it.accountId == edited.accountId }
        val row = if (edited.source == TxnSource.MANUAL) edited.copy(rawSms = reported?.rawSms, balanceAfterCents = reported?.balanceAfterCents) else edited
        // saving a possible repeat as handled says it is a payment of its own
        val handled = old != null && row.status == TxnStatus.CONFIRMED
        if (handled) transactions.clearDuplicate(row.id)
        val txn = if (handled) row.copy(possibleDuplicateOf = null) else row
        listOfNotNull(old?.accountId, txn.accountId).distinct().forEach { startBalance(it) }
        old?.let { adjust(it, -1) }
        if (old != null && old.occurredAt != txn.occurredAt) transactions.rememberSentAt(old)
        val id = if (txn.id == 0L) transactions.insert(txn) else txn.id.also { transactions.update(txn) }
        adjust(txn, 1)
        old?.takeIf { it.needsAmount }?.let { explainGap(txn) }
        old?.let { updatePartner(it, txn) }
        id
    }

    // the bank's next balance already showed this money leaving before its rupee amount was known
    private suspend fun explainGap(txn: Transaction) {
        val account = txn.accountId?.let { accounts.get(it) } ?: return
        val known = account.balanceUpdatedAt ?: return
        if (account.sender != null && txn.occurredAt < known) transactions.absorbIntoGap(account.id, txn.occurredAt, txn.signedCents)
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
        val partner = transactions.linkedWith(old)
        when {
            partner == null -> Unit
            partner.source == TxnSource.MANUAL -> remove(partner)
            // the bank did report the other side, so the user is asked again what it was
            else -> transactions.unlinkTransfer(id)
        }
        remove(transactions.get(id) ?: return@tx)
    }

    private suspend fun remove(txn: Transaction) {
        txn.accountId?.let { startBalance(it) }
        adjust(txn, -1)
        transactions.delete(txn.id)
    }

    private suspend fun updatePartner(old: Transaction, new: Transaction) {
        val partner = transactions.linkedWith(old) ?: return
        val stillLinked = new.transferGroupId == old.transferGroupId
        when {
            stillLinked && partner.source == TxnSource.MANUAL && new.source == TxnSource.MANUAL -> {
                val moved = partner.copy(amountCents = new.amountCents, occurredAt = new.occurredAt)
                adjust(partner, -1)
                transactions.update(moved)
                adjust(moved, 1)
            }
            stillLinked -> Unit
            partner.source == TxnSource.MANUAL -> remove(partner)
            // the bank did report this side so the user is asked again what it was
            else -> transactions.update(partner.copy(type = plainType(partner), transferGroupId = null, status = TxnStatus.PENDING))
        }
    }

    private fun plainType(txn: Transaction): TxnType = when {
        txn.source == TxnSource.INFERRED -> if (txn.type.isOutflow) TxnType.UNKNOWN_OUT else TxnType.UNKNOWN_IN
        else -> if (txn.type.isOutflow) TxnType.EXPENSE else TxnType.INCOME
    }

    // entries made before the account had a balance still count towards it
    private suspend fun startBalance(accountId: Long) {
        val account = accounts.get(accountId) ?: return
        if (account.sender == null && account.balanceCents == null) accounts.updateBalance(accountId, transactions.netForAccount(accountId), clock.now())
    }

    // accounts with an sms sender get their balance from the bank so only manual-only accounts follow hand entries
    private suspend fun adjust(txn: Transaction, sign: Int) {
        val accountId = txn.accountId ?: return
        val account = accounts.get(accountId) ?: return
        if (account.sender != null) {
            // a hand entry dated before the bank's last balance explains part of the gap that balance revealed
            // one the bank reported too has its sms for that
            val known = account.balanceUpdatedAt
            if (txn.source == TxnSource.MANUAL && txn.rawSms == null && known != null && txn.occurredAt <= known) transactions.absorbIntoGap(accountId, txn.occurredAt, sign * txn.signedCents, reopenUntil = known.takeIf { sign < 0 })
            return
        }
        val balance = account.balanceCents ?: return
        // the money was counted after this, so the count already has it
        if (account.countedAt != null && txn.occurredAt <= account.countedAt) return
        val delta = if (txn.type.isOutflow) -txn.amountCents else txn.amountCents
        accounts.updateBalance(accountId, balance + sign * delta, clock.now())
    }
}
