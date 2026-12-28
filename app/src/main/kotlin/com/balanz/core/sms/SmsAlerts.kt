package com.balanz.core.sms

import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.TransactionRepo
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.notifications.NotificationText
import com.balanz.core.notifications.OpenTarget
import com.balanz.core.notifications.QuickAction
import com.balanz.core.notifications.TxnNotifier
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class SmsAlerts @Inject constructor(
    private val accounts: AccountRepo,
    private val notifier: TxnNotifier,
    private val categories: CategoryRepo,
    private val transactions: TransactionRepo,
    private val clock: Clock,
) {
    suspend fun announce(result: ProcessResult) {
        when (result) {
            is ProcessResult.Unmatched -> {
                val text = if (result.formatChanged) NotificationText.formatChanged(result.sender) else NotificationText.unmatched(result.sender)
                notifier.post(text, OpenTarget.UNMATCHED, result.id)
            }
            is ProcessResult.NewSender -> notifier.post(NotificationText.newSender(result.sender), OpenTarget.UNMATCHED, result.id)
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
            notifier.cancelPayments(listOf(transfer.outflow.id, transfer.inflow.id))
            notifier.post(NotificationText.transfer(minOf(transfer.outflow.amountCents, transfer.inflow.amountCents), from, to), OpenTarget.INBOX, transfer.outflow.id)
            return
        }

        // auto confirmed rules exist so the user is not asked again
        if (txn.status == TxnStatus.PENDING) {
            val accountName = name(txn.accountId)
            val shop = txn.merchant?.takeIf { it.isNotBlank() }
            val alert = when {
                txn.needsAmount -> NotificationText.needsAmount(txn.note.orEmpty(), shop, moneyIn = !txn.type.isOutflow)
                txn.type == TxnType.REFUND -> NotificationText.refund(txn.amountCents, accountName, shop)
                txn.type == TxnType.INCOME -> NotificationText.income(txn.amountCents, accountName)
                else -> NotificationText.expense(txn.amountCents, accountName, shop)
            }
            // a possible repeat needs its own question answered in the inbox first
            notifier.post(alert, OpenTarget.INBOX, txn.id, if (txn.needsAmount || txn.possibleDuplicateOf != null) emptyList() else quickActions(txn))
        }

        val inferred = result.inferred ?: return
        val accountName = name(inferred.accountId) ?: return
        val alert = if (inferred.type == TxnType.UNKNOWN_IN) NotificationText.inferredIn(inferred.amountCents, accountName)
        else NotificationText.inferredOut(inferred.amountCents, accountName)
        notifier.post(alert, OpenTarget.INBOX, inferred.id, quickActions(inferred))
    }

    private suspend fun quickActions(txn: Transaction): List<QuickAction> {
        val kind = if (txn.type.isOutflow || txn.type == TxnType.REFUND) CategoryKind.EXPENSE else CategoryKind.INCOME
        val types = if (kind == CategoryKind.EXPENSE) listOf(TxnType.EXPENSE) else listOf(TxnType.INCOME)
        val used = transactions.mostUsedCategoryIds(types, clock.now() - RECENT_MILLIS)
        return pickQuick(categories.observeActive(kind).first(), used, txn.categoryId).map { QuickAction(it.name, it.id) }
    }

    private suspend fun name(accountId: Long?): String? = accountId?.let { accounts.get(it)?.name }

    companion object {
        private const val RECENT_MILLIS = 90L * 24 * 60 * 60 * 1000
        private const val QUICK_COUNT = 3

        // the rule's suggestion comes first, then what the user picks most, then their own order
        fun pickQuick(active: List<Category>, mostUsedIds: List<Long>, suggestedId: Long?): List<Category> {
            val byId = active.associateBy { it.id }
            val order = listOfNotNull(suggestedId) + mostUsedIds + active.sortedBy { it.sortOrder }.map { it.id }
            return order.distinct().mapNotNull(byId::get).take(QUICK_COUNT)
        }
    }
}
