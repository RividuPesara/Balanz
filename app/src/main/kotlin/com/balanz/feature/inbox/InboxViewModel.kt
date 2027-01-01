package com.balanz.feature.inbox

import com.balanz.core.common.normalize
import com.balanz.core.rules.BankText
import com.balanz.core.model.Direction
import com.balanz.core.data.RuleRepo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CardBillFiler
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.ManualLedger
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.data.UnmatchedSmsRepo
import com.balanz.core.domain.CardBill
import com.balanz.core.domain.CardBills
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.MoneyTotals
import com.balanz.core.domain.RecurringFinder
import com.balanz.core.domain.RecurringGroup
import com.balanz.core.domain.TransferMatcher
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.Transaction
import com.balanz.core.model.UnmatchedSms
import com.balanz.core.sms.AutoFiler
import com.balanz.core.sms.SmsPipeline
import com.balanz.core.ui.TransferPick
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

enum class InboxTab { PENDING, UNMATCHED }

data class TransferHint(val other: Transaction, val otherAccount: String, val outflowId: Long, val inflowId: Long, val splits: Boolean = false, val feeCents: Long = 0)

data class PendingItem(
    val txn: Transaction,
    val account: Account?,
    val category: Category?,
    val transfer: TransferHint?,
    val duplicateOf: Transaction? = null,
    val cardBill: CardBill? = null,
    val cardName: String? = null,
)

data class RuleSuggestion(val rule: CategoryRule, val categoryName: String, val accountName: String, val amountCents: Long)

data class NewSenderGroup(val sender: String, val count: Int, val latest: UnmatchedSms, val accountDigits: String?)

data class ChangedSender(val sender: String, val count: Int, val since: Long)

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
    val newSenders: List<NewSenderGroup> = emptyList(),
    val changed: List<ChangedSender> = emptyList(),
    val recurring: List<RecurringGroup> = emptyList(),
) {
    val olderCount: Int get() = pending.count { it.txn.occurredAt < cycleStartMillis && !it.txn.needsAmount && it.txn.possibleDuplicateOf == null }
}

private data class Lists(val expense: List<Category>, val income: List<Category>, val accounts: List<Account>, val cycleStart: LocalDate, val moneySenders: Set<String>, val notBills: Set<String> = emptySet())

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class InboxViewModel @Inject constructor(
    private val transactions: TransactionRepo,
    private val unmatchedRepo: UnmatchedSmsRepo,
    private val pipeline: SmsPipeline,
    private val autoFiler: AutoFiler,
    private val accounts: AccountRepo,
    private val categories: CategoryRepo,
    private val settings: SettingsRepo,
    private val ledger: ManualLedger,
    rules: RuleRepo,
    private val cardBills: CardBillFiler,
    clock: Clock,
) : ViewModel() {

    private val zone = ZoneId.systemDefault()

    private val tab = MutableStateFlow(InboxTab.PENDING)
    private val filing = mutableSetOf<String>()

    private val _pick = MutableStateFlow<TransferPick?>(null)
    val pick: StateFlow<TransferPick?> = _pick.asStateFlow()

    private val _suggestion = MutableStateFlow<RuleSuggestion?>(null)
    val suggestion: StateFlow<RuleSuggestion?> = _suggestion.asStateFlow()

    private val lists = combine(
        categories.observeActive(CategoryKind.EXPENSE),
        categories.observeActive(CategoryKind.INCOME),
        accounts.observeActive(),
        settings.settings.map { it.cycleStartDay }.distinctUntilChanged().flatMapLatest { day -> CycleCalculator(day, zone).cycles(clock::now).map { it.start } },
        rules.observeAll().map { list -> list.filter { it.isEnabled && it.direction != Direction.IGNORE }.map { it.sender.uppercase() }.toSet() },
    ) { expense, income, accountList, start, moneySenders -> Lists(expense, income, accountList, start, moneySenders) }
        .combine(settings.settings.map { it.notCardBills }.distinctUntilChanged()) { l, notBills -> l.copy(notBills = notBills) }

    private val recurring = combine(
        transactions.observeUncategorised(),
        settings.settings.map { it.dismissedRecurring }.distinctUntilChanged(),
        transactions.observeLikely(),
    ) { loose, dismissed, transfers -> RecurringFinder.find(MoneyTotals.countable(loose, transfers), clock.now()).filter { it.key !in dismissed } }

    val state: StateFlow<InboxState> = combine(
        combine(tab, recurring) { t, r -> t to r },
        combine(transactions.observePending(), transactions.observeRepeated()) { p, r -> p to r },
        transactions.observeRecent(RECENT_FOR_TRANSFERS),
        unmatchedRepo.observeAll(),
        lists,
    ) { (t, regular), (pending, repeated), recent, unmatched, (expense, income, accountList, start, moneySenders, notBills) ->
        val senders = accountList.mapNotNull { it.sender?.uppercase() }.toSet()
        val (fromKnown, fromNew) = unmatched.sortedByDescending { it.receivedAt }.partition { it.sender.uppercase() in senders }
        val byId = accountList.associateBy { it.id }
        val categoryById = (expense + income).associateBy { it.id }
        // a pending payment may pair with money that already arrived and was confirmed
        val known = (pending + recent).distinctBy { it.id }
        // a possible repeat is asked about first, linking it would count the payment behind it twice
        val pairs = TransferMatcher.suggestAll(MoneyTotals.settled(known)).flatMap { listOf(it.outflow.id to it, it.inflow.id to it) }.toMap()
        val bills = CardBills.find(pending.filter { it.id !in pairs }, accountList.filter { it.isCredit }.map { it.id }.toSet(), notBills)
            .flatMap { b -> listOfNotNull(b.payment, b.received).map { it.id to b } }.toMap()
        val byTxnId = repeated.associateBy { it.id }
        InboxState(
            loading = false,
            tab = t,
            pending = pending.map { txn ->
                val hint = pairs[txn.id]?.let { p ->
                    val other = if (p.outflow.id == txn.id) p.inflow else p.outflow
                    byId[other.accountId]?.let { TransferHint(other, it.name, p.outflow.id, p.inflow.id, p.splits, p.feeCents) }
                }
                val bill = bills[txn.id]
                PendingItem(
                    txn, txn.accountId?.let(byId::get), txn.categoryId?.let(categoryById::get), hint, txn.possibleDuplicateOf?.let(byTxnId::get),
                    bill, bill?.received?.accountId?.let(byId::get)?.name,
                )
            },
            unmatched = fromKnown,
            newSenders = fromNew.groupBy { it.sender.uppercase() }.values.map { rows ->
                NewSenderGroup(rows.first().sender, rows.size, rows.first(), rows.firstNotNullOfOrNull { BankText.accountDigits(normalize(it.body)) })
            },
            changed = fromKnown.filter { it.sender.uppercase() in moneySenders && BankText.looksLikeMoney(normalize(it.body)) }
                .groupBy { it.sender.uppercase() }.values
                .map { rows -> ChangedSender(rows.first().sender, rows.size, rows.minOf { it.receivedAt }) },
            expense = expense,
            income = income,
            accounts = accountList,
            cycleStart = start,
            cycleStartMillis = start.atStartOfDay(zone).toInstant().toEpochMilli(),
            recurring = regular,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxState())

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

    // files every past payment in the group and keeps a rule so the next one is filed too
    fun fileRecurring(group: RecurringGroup, category: Category) {
        // a second tap would leave a second rule
        if (!filing.add(group.key)) return
        viewModelScope.launch {
            group.txns.forEach { transactions.confirmCategory(it.id, category) }
            autoFiler.addRule(RecurringFinder.ruleFor(group, category.id))
        }.invokeOnCompletion { filing.remove(group.key) }
    }

    fun dismissRecurring(group: RecurringGroup) {
        viewModelScope.launch { settings.dismissRecurring(group.key) }
    }

    fun dismissSuggestion() {
        _suggestion.value = null
    }

    fun startTransfer(txnId: Long) {
        val txn = state.value.pending.firstOrNull { it.txn.id == txnId }?.txn ?: return
        val others = state.value.accounts.filter { it.id != txn.accountId }
        _pick.value = TransferPick(txn)
        // with only one other account there is nothing to choose
        others.singleOrNull()?.let { pickTransferAccount(it.id) }
    }

    fun pickTransferAccount(accountId: Long) {
        val current = _pick.value ?: return
        viewModelScope.launch {
            val found = transactions.transferCandidates(current.txn, accountId)
            _pick.update { it?.copy(accountId = accountId, candidates = found) }
        }
    }

    fun linkPicked(other: Transaction) {
        val txn = _pick.value?.txn ?: return
        _pick.value = null
        viewModelScope.launch {
            if (txn.type.isOutflow) transactions.linkTransfer(txn.id, other.id) else transactions.linkTransfer(other.id, txn.id)
        }
    }

    fun transferWithoutLink() {
        val txn = _pick.value?.txn ?: return
        _pick.value = null
        viewModelScope.launch { transactions.markTransfer(txn.id) }
    }

    fun cancelTransfer() {
        _pick.value = null
    }

    fun keepBoth(txnId: Long) {
        viewModelScope.launch { transactions.clearDuplicate(txnId) }
    }

    fun removeDuplicate(txnId: Long) {
        viewModelScope.launch { ledger.delete(txnId) }
    }

    fun linkTransfer(hint: TransferHint) {
        viewModelScope.launch { transactions.linkTransfer(hint.outflowId, hint.inflowId) }
    }

    fun confirmCardBill(bill: CardBill) {
        viewModelScope.launch { cardBills.confirm(bill) }
    }

    fun rejectCardBill(bill: CardBill) {
        viewModelScope.launch { cardBills.reject(bill) }
    }

    fun assignAccount(txnId: Long, accountId: Long) {
        viewModelScope.launch { pipeline.assignAccount(txnId, accountId) }
    }

    // the sender stays ignored so later messages from it are not kept either
    fun ignoreSender(sender: String) {
        viewModelScope.launch {
            settings.ignoreSender(sender)
            unmatchedRepo.forSenderOldestFirst(sender).forEach { unmatchedRepo.delete(it.id) }
        }
    }

    fun dismissUnmatched(id: Long) {
        viewModelScope.launch { unmatchedRepo.dismiss(id) }
    }

    fun dismissAllUnmatched() {
        val ids = state.value.unmatched.map { it.id }
        viewModelScope.launch { ids.forEach { unmatchedRepo.dismiss(it) } }
    }

    private companion object {
        const val RECENT_FOR_TRANSFERS = 100
    }
}
