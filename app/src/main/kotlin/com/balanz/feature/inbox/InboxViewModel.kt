package com.balanz.feature.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.data.UnmatchedSmsRepo
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.TransferMatcher
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.Transaction
import com.balanz.core.model.UnmatchedSms
import com.balanz.core.sms.AutoFiler
import com.balanz.core.sms.SmsPipeline
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

enum class InboxTab { PENDING, UNMATCHED }

data class TransferHint(val other: Transaction, val otherAccount: String, val outflowId: Long, val inflowId: Long)

data class PendingItem(val txn: Transaction, val account: Account?, val category: Category?, val transfer: TransferHint?)

data class RuleSuggestion(val rule: CategoryRule, val categoryName: String, val accountName: String, val amountCents: Long)

data class InboxState(
    val loading: Boolean = true,
    val tab: InboxTab = InboxTab.PENDING,
    val pending: List<PendingItem> = emptyList(),
    val unmatched: List<UnmatchedSms> = emptyList(),
    val expense: List<Category> = emptyList(),
    val income: List<Category> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val cycleStart: LocalDate? = null,
    val cycleStartMillis: Long = 0,
) {
    val olderCount: Int get() = pending.count { it.txn.occurredAt < cycleStartMillis }
}

private data class Lists(val expense: List<Category>, val income: List<Category>, val accounts: List<Account>, val cycleStart: LocalDate)

@HiltViewModel
class InboxViewModel @Inject constructor(
    private val transactions: TransactionRepo,
    private val unmatchedRepo: UnmatchedSmsRepo,
    private val pipeline: SmsPipeline,
    private val autoFiler: AutoFiler,
    private val accounts: AccountRepo,
    private val categories: CategoryRepo,
    settings: SettingsRepo,
    clock: Clock,
) : ViewModel() {

    private val zone = ZoneId.systemDefault()

    private val tab = MutableStateFlow(InboxTab.PENDING)

    private val _suggestion = MutableStateFlow<RuleSuggestion?>(null)
    val suggestion: StateFlow<RuleSuggestion?> = _suggestion.asStateFlow()

    private val lists = combine(
        categories.observeActive(CategoryKind.EXPENSE),
        categories.observeActive(CategoryKind.INCOME),
        accounts.observeActive(),
        settings.settings.map { CycleCalculator(it.cycleStartDay, zone).cycleAt(clock.now()).start }.distinctUntilChanged(),
    ) { expense, income, accountList, start -> Lists(expense, income, accountList, start) }

    val state: StateFlow<InboxState> = combine(
        tab,
        transactions.observePending(),
        transactions.observeRecent(RECENT_FOR_TRANSFERS),
        unmatchedRepo.observeAll(),
        lists,
    ) { t, pending, recent, unmatched, (expense, income, accountList, start) ->
        val byId = accountList.associateBy { it.id }
        val categoryById = (expense + income).associateBy { it.id }
        // a pending payment may pair with money that already arrived and was confirmed
        val pairs = TransferMatcher.suggestAll((pending + recent).distinctBy { it.id })
        InboxState(
            loading = false,
            tab = t,
            pending = pending.map { txn ->
                val pair = pairs.firstOrNull { it.outflow.id == txn.id || it.inflow.id == txn.id }
                val hint = pair?.let { p ->
                    val other = if (p.outflow.id == txn.id) p.inflow else p.outflow
                    byId[other.accountId]?.let { TransferHint(other, it.name, p.outflow.id, p.inflow.id) }
                }
                PendingItem(txn, txn.accountId?.let(byId::get), txn.categoryId?.let(categoryById::get), hint)
            },
            unmatched = unmatched.sortedByDescending { it.receivedAt },
            expense = expense,
            income = income,
            accounts = accountList,
            cycleStart = start,
            cycleStartMillis = start.atStartOfDay(zone).toInstant().toEpochMilli(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxState())

    fun setTab(t: InboxTab) = tab.update { t }

    fun pickCategory(txnId: Long, category: Category) {
        viewModelScope.launch {
            transactions.confirmCategory(txnId, category)
            val txn = transactions.get(txnId) ?: return@launch
            val rule = autoFiler.suggestion(txn, category.id) ?: return@launch
            val account = txn.accountId?.let { accounts.get(it) } ?: return@launch
            _suggestion.value = RuleSuggestion(rule, category.name, account.name, txn.amountCents)
        }
    }

    fun acceptSuggestion() {
        val s = _suggestion.value ?: return
        _suggestion.value = null
        viewModelScope.launch { autoFiler.addRule(s.rule) }
    }

    // years of imported sms cannot all be filed by hand so older ones are kept as plain spending
    fun keepOlderUncategorised() {
        val before = state.value.cycleStartMillis
        if (before > 0) viewModelScope.launch { transactions.confirmPendingBefore(before) }
    }

    fun dismissSuggestion() {
        _suggestion.value = null
    }

    fun markTransfer(txnId: Long) {
        viewModelScope.launch { transactions.markTransfer(txnId) }
    }

    fun linkTransfer(hint: TransferHint) {
        viewModelScope.launch { transactions.linkTransfer(hint.outflowId, hint.inflowId) }
    }

    fun assignAccount(txnId: Long, accountId: Long) {
        viewModelScope.launch { pipeline.assignAccount(txnId, accountId) }
    }

    fun dismissUnmatched(id: Long) {
        viewModelScope.launch { unmatchedRepo.delete(id) }
    }

    private companion object {
        const val RECENT_FOR_TRANSFERS = 100
    }
}
