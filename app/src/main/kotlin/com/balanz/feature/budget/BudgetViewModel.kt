package com.balanz.feature.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.amountProblem
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.domain.BudgetCalculator
import com.balanz.core.domain.BudgetPlanner
import com.balanz.core.domain.BudgetSummary
import com.balanz.core.domain.Cycle
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.MoneyTotals
import com.balanz.core.domain.SpendingInsights
import com.balanz.core.domain.StartingBalance
import com.balanz.core.domain.TransferSuggestion
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class BudgetEdit(val category: Category, val text: String, val showError: Boolean = false) {
    val cents: Long? get() = text.takeIf { amountProblem(it) == null }?.toCentsOrNull()
}

data class CycleSpend(
    val cycle: Cycle,
    val spentCents: Long,
    val inCents: Long = 0,
    val unexplainedInCents: Long = 0,
    val unexplainedOutCents: Long = 0,
    val whole: Boolean = true,
    // only the first month has one, what the accounts held before the first message
    val startingCents: Long = 0,
    // spending with no category yet, it is in spentCents but no category's budget sees it
    val unfiledCents: Long = 0,
) {
    val start: LocalDate get() = cycle.start
    val savedCents: Long get() = inCents + startingCents + unexplainedInCents - spentCents - unexplainedOutCents
}
private data class CycleWindow(val cycle: Cycle, val current: Boolean, val trend: List<Cycle>, val txns: List<Transaction>, val transfers: List<TransferSuggestion>)

private data class FirstMonth(val start: LocalDate, val startingCents: Long)

private data class Around(val categories: List<Category>, val accounts: List<Account>, val earliest: Long?, val first: FirstMonth?)

data class BudgetState(
    val loading: Boolean = true,
    val cycle: Cycle? = null,
    val isCurrent: Boolean = true,
    val daysLeft: Int = 0,
    val summary: BudgetSummary = BudgetSummary(emptyList(), emptyList()),
    val uncategorisedCount: Int = 0,
    val uncategorisedCents: Long = 0,
    val uncategorised: List<Transaction> = emptyList(),
    val edit: BudgetEdit? = null,
    val trend: List<CycleSpend> = emptyList(),
    val suggestions: List<Category> = emptyList(),
    val incomeCents: Long? = null,
    val unexplainedInCents: Long = 0,
    // a usual month's spending that no draft covers, not filed yet or gone from an account without a message
    val unfiledCents: Long = 0,
    // nothing was spent in the months the drafts come from, so they are typical shares of income
    val draftsGuessed: Boolean = false,
    val incomeUnclear: Boolean = false,
    val noHistory: Boolean = false,
    val insights: SpendingInsights = SpendingInsights(),
    val accounts: List<Account> = emptyList(),
    val excludedAccounts: Set<Long> = emptySet(),
    val accountsChosen: Boolean = false,
    val choosingAccounts: Set<Long>? = null,
) {
    val averageBeforeCents: Long? get() {
        val before = trend.dropLast(1).filter { it.whole && it.spentCents > 0 }
        return if (before.isEmpty()) null else before.sumOf { it.spentCents } / before.size
    }

    val countedAccounts: Int get() = accounts.count { it.id !in excludedAccounts }

    val suggestedCents: Long get() = suggestions.sumOf { it.suggestedBudgetCents ?: 0 }
    val noBudgetSpentCents: Long get() = summary.noBudget.sumOf { it.spentCents } + summary.archivedSpentCents
    val spentCents: Long get() = noBudgetSpentCents + uncategorisedCents

    // what can still be spent each day so the budget lasts to the end of the cycle, with unpaid bills set aside
    val perDayCents: Long? get() {
        val left = summary.flexLeftCents ?: return null
        return if (isCurrent && left > 0 && daysLeft > 0) left / daysLeft else null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BudgetViewModel @Inject constructor(
    private val transactions: TransactionRepo,
    private val categories: CategoryRepo,
    accounts: AccountRepo,
    private val settings: SettingsRepo,
    private val clock: Clock,
) : ViewModel() {

    private val zone = ZoneId.systemDefault()
    private val offset = MutableStateFlow(0)
    private val edit = MutableStateFlow<BudgetEdit?>(null)
    private val noHistory = MutableStateFlow(false)
    // the left out accounts while the picker is open, null when it is closed
    private val choosing = MutableStateFlow<Set<Long>?>(null)
    private val budgetAccounts = settings.settings.map { Triple(it.budgetExcludedAccounts, it.budgetAccountsChosen, it.rollover) }.distinctUntilChanged()

    private val today = settings.settings.map { it.cycleStartDay }.distinctUntilChanged()
        .flatMapLatest { day -> CycleCalculator(day, zone).let { calc -> calc.cycles(clock::now).map { calc to it } } }

    private val cycle = combine(today, offset) { (calc, now), back ->
        var c = now
        repeat(-back) { c = calc.previous(c) }
        val trend = generateSequence(c) { calc.previous(it) }.take(TREND_CYCLES).toList().reversed()
        Triple(c, back == 0, trend)
    }

    // the offset travels with its cycle so a state never mixes a new offset with the old cycle's rows
    private val window = cycle.flatMapLatest { (c, current, trend) ->
        combine(transactions.observeBetween(trend.first().startMillis(zone), c.endMillis(zone)), transactions.observeLikely()) { txns, transfers -> CycleWindow(c, current, trend, txns, transfers) }
    }

    // home counts what was there before the first message as money for that month, so this does too
    private val firstMonth = combine(today, transactions.observeEarliest()) { (calc, _), earliest -> earliest?.let(calc::cycleAt) }.distinctUntilChanged().flatMapLatest { first ->
        if (first == null) flowOf(null)
        else combine(transactions.observeMovedSince(first.startMillis(zone)), accounts.observeActive(), settings.settings) { moved, list, s ->
            FirstMonth(first.start, s.startingBalanceCents ?: StartingBalance.of(list.filter { it.id !in s.budgetExcludedAccounts }, moved))
        }
    }

    val state: StateFlow<BudgetState> = combine(
        window,
        combine(categories.observeAll(), accounts.observeAll(), transactions.observeEarliest(), firstMonth, ::Around),
        combine(edit, noHistory, choosing) { e, empty, pick -> Triple(e, empty, pick) },
        budgetAccounts,
    ) { all, (cats, accountList, earliest, first), (e, empty, pick), (excluded, chosen, rollover) ->
        val accountNames = accountList.associate { it.id to it.name }
        val w = all.copy(txns = BudgetCalculator.counted(all.txns, excluded, all.transfers))
        val c = w.cycle
        val txns = w.txns.filter { it.occurredAt >= c.startMillis(zone) }
        val today = Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate()
        val loose = txns.filter { it.isSpending && it.categoryId == null }
        val trend = w.trend.map { t ->
            val from = t.startMillis(zone)
            val to = t.endMillis(zone)
            val inCycle = w.txns.filter { it.occurredAt >= from && it.occurredAt < to }
            val unfiled = inCycle.filter { it.isSpending && it.categoryId == null }.sumOf { it.spentCents }
            MoneyTotals.of(inCycle).let { CycleSpend(t, it.outCents, it.inCents, it.unexplainedInCents, it.unexplainedOutCents, t.isWhole(earliest, zone), first?.takeIf { f -> f.start == t.start }?.startingCents ?: 0, unfiled) }
        }
        val planned = trend.dropLast(if (w.current) 1 else 0).takeLast(PLAN_CYCLES)
        // the same months the drafts are worked out from, a half imported one would make it look smaller
        val usual = planned.filter { it.whole && it.spentCents + it.unexplainedOutCents > 0 }.ifEmpty { planned.filter { it.spentCents + it.unexplainedOutCents > 0 } }
        val unclear = BudgetPlanner.incomeUnclear(planned.sumOf { it.inCents }, planned.sumOf { it.unexplainedInCents })
        BudgetState(
            loading = false,
            cycle = c,
            isCurrent = w.current,
            daysLeft = ChronoUnit.DAYS.between(today, c.endExclusive).toInt(),
            summary = BudgetCalculator.summarise(cats, txns, previousCycle(w).takeIf { rollover }, c.startMillis(zone), w.trend[w.trend.size - 2].settledMillis(zone)),
            uncategorisedCount = loose.size,
            uncategorisedCents = loose.sumOf { it.spentCents },
            uncategorised = loose.sortedByDescending { it.occurredAt },
            edit = e,
            trend = trend,
            suggestions = cats.filter { it.suggestedBudgetCents != null && !it.isArchived && it.kind == CategoryKind.EXPENSE }.sortedBy { it.sortOrder },
            incomeCents = if (unclear) null else BudgetPlanner.income(planned.map { it.inCents }),
            unexplainedInCents = planned.sumOf { it.unexplainedInCents },
            unfiledCents = BudgetPlanner.usual(usual.map { (it.unfiledCents + it.unexplainedOutCents).coerceAtLeast(0) }),
            draftsGuessed = planned.none { it.spentCents > 0 },
            incomeUnclear = unclear,
            noHistory = empty,
            insights = SpendingInsights.of(txns, accountNames, zone),
            accounts = accountList.filter { !it.isArchived },
            excludedAccounts = excluded,
            accountsChosen = chosen,
            choosingAccounts = pick,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetState())

    private fun previousCycle(w: CycleWindow): List<Transaction>? {
        val before = w.trend.getOrNull(w.trend.size - 2) ?: return null
        return w.txns.filter { it.occurredAt >= before.startMillis(zone) && it.occurredAt < before.endMillis(zone) }
    }

    fun previous() = offset.update { it - 1 }

    fun next() = offset.update { minOf(0, it + 1) }

    // a draft opens with its suggested amount so editing it is one step
    fun startEdit(category: Category) = edit.update {
        BudgetEdit(category, (category.suggestedBudgetCents ?: category.monthlyBudgetCents)?.let { formatMoney(it, alwaysShowCents = false) }.orEmpty())
    }

    fun onEditText(text: String) = edit.update { it?.copy(text = text, showError = false) }

    fun cancelEdit() = edit.update { null }

    fun saveEdit() {
        val e = edit.value ?: return
        val cents = e.cents
        if (cents == null) {
            edit.update { it?.copy(showError = true) }
            return
        }
        viewModelScope.launch {
            categories.setBudget(e.category.id, cents)
            edit.update { null }
        }
    }

    fun removeBudget() {
        val e = edit.value ?: return
        viewModelScope.launch {
            categories.setBudget(e.category.id, null)
            edit.update { null }
        }
    }

    // the first time, the user says which accounts a budget is for before anything is suggested
    fun suggest() {
        if (!state.value.accountsChosen) {
            chooseAccounts()
            return
        }
        viewModelScope.launch { plan() }
    }

    // the last few finished cycles stand for a normal month better than the one still running
    private suspend fun plan() {
        val current = settings.current()
        val calc = CycleCalculator(current.cycleStartDay, zone)
        val now = calc.cycleAt(clock.now())
        val past = generateSequence(calc.previous(now)) { calc.previous(it) }.take(PLAN_CYCLES).toList()
        val all = BudgetCalculator.counted(transactions.between(past.last().startMillis(zone), now.endMillis(zone)), current.budgetExcludedAccounts, transactions.observeLikely().first())
        val windows = past.map { cycle -> all.filter { it.occurredAt >= cycle.startMillis(zone) && it.occurredAt < cycle.endMillis(zone) } }
        // this cycle is included so a rent that just went up is already seen
        val fixed = BudgetPlanner.fixedCosts(all)
        val totals = windows.map(MoneyTotals::of)
        // shares of an income that is mostly missing would be far too small
        val incomes = if (BudgetPlanner.incomeUnclear(totals.sumOf { it.inCents }, totals.sumOf { it.unexplainedInCents })) emptyList() else totals.map { it.inCents }
        val earliest = transactions.observeEarliest().first()
        val spent = past.zip(windows).filter { (_, txns) -> txns.any { it.type == TxnType.EXPENSE } }
        val whole = spent.filter { (cycle, _) -> cycle.isWhole(earliest, zone) }.ifEmpty { spent }
        val spends = whole.map { (_, txns) ->
            txns.filter { it.isSpending && it.categoryId != null && it.id !in fixed.txnIds }
                .groupBy { it.categoryId!! }.mapValues { (_, l) -> l.sumOf { it.spentCents }.coerceAtLeast(0) }
        }
        val result = BudgetPlanner.plan(categories.observeAll().first(), incomes, spends, fixed.perCategory, spentAnything = spent.isNotEmpty())
        // a suggestion equal to the budget already set needs no decision
        val changed = result.lines.filter { it.suggestedCents != it.category.monthlyBudgetCents }
        categories.setSuggestions(changed.associate { it.category.id to it.suggestedCents })
        noHistory.value = result.lines.isEmpty()
    }

    fun dismissNoHistory() = noHistory.update { false }

    fun chooseAccounts() = choosing.update { state.value.excludedAccounts }

    fun toggleAccount(id: Long, counted: Boolean) = choosing.update { it?.let { set -> if (counted) set - id else set + id } }

    fun cancelAccounts() = choosing.update { null }

    // the first pick goes straight on to the suggestions it was asked for
    fun saveAccounts() {
        val picked = choosing.value ?: return
        val first = !state.value.accountsChosen
        choosing.update { null }
        viewModelScope.launch {
            settings.setBudgetAccounts(picked)
            if (first) plan()
        }
    }

    fun acceptSuggestion(category: Category) {
        viewModelScope.launch { categories.acceptSuggestion(category.id) }
    }

    fun removeSuggestion(category: Category) {
        viewModelScope.launch { categories.clearSuggestion(category.id) }
    }

    fun acceptAllSuggestions() {
        viewModelScope.launch { categories.acceptAllSuggestions() }
    }

    fun dismissAllSuggestions() {
        viewModelScope.launch { categories.clearSuggestions() }
    }

    companion object {
        private const val TREND_CYCLES = 6
        const val PLAN_CYCLES = 3
    }
}
