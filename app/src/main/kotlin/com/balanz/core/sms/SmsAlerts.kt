package com.balanz.core.sms

import com.balanz.core.data.AccountRepo
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.notifications.NotificationText
import com.balanz.core.notifications.OpenTarget
import com.balanz.core.notifications.TxnNotifier
import javax.inject.Inject

class SmsAlerts @Inject constructor(
    private val accounts: AccountRepo,
    private val notifier: TxnNotifier,
) {
    suspend fun announce(result: ProcessResult) {
        when (result) {
            is ProcessResult.Unmatched ->
                notifier.post(NotificationText.unmatched(result.sender), OpenTarget.UNMATCHED, result.id)
            is ProcessResult.Recorded -> announceRecorded(result)
            else -> Unit
        }
    }

    private suspend fun announceRecorded(result: ProcessResult.Recorded) {
        val txn = result.transaction
        val transfer = result.transfer
        // one transfer prompt replaces the separate expense and income prompts
        if (transfer != null) {
            val from = name(transfer.outflow.accountId) ?: return
            val to = name(transfer.inflow.accountId) ?: return
            notifier.post(NotificationText.transfer(transfer.outflow.amountCents, from, to), OpenTarget.INBOX, transfer.outflow.id)
            return
        }

        // auto confirmed rules exist so the user is not asked again
        if (txn.status == TxnStatus.PENDING) {
            val accountName = name(txn.accountId)
            val alert = if (txn.type == TxnType.INCOME) NotificationText.income(txn.amountCents, accountName)
            else NotificationText.expense(txn.amountCents, accountName)
            notifier.post(alert, OpenTarget.INBOX, txn.id)
        }

        val inferred = result.inferred ?: return
        val accountName = name(inferred.accountId) ?: return
        val alert = if (inferred.type == TxnType.UNKNOWN_IN) NotificationText.inferredIn(inferred.amountCents, accountName)
        else NotificationText.inferredOut(inferred.amountCents, accountName)
        notifier.post(alert, OpenTarget.INBOX, inferred.id)
    }

    private suspend fun name(accountId: Long?): String? = accountId?.let { accounts.get(it)?.name }
}
