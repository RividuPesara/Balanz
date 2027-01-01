package com.balanz.feature.budget

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.formatMoney
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.domain.BudgetCalculator
import com.balanz.core.domain.CategorySpend
import com.balanz.core.domain.Cycle
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.TransferSuggestion
import com.balanz.core.model.Transaction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class CategoryState(
    val loading: Boolean = true,
    val spend: CategorySpend? = null,
    val cycle: Cycle? = null,
    val isCurrent: Boolean = true,
    val daysLeft: Int = 0,
    val trend: List<Pair<LocalDate, Long>> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val accounts: Map<Long, String> = emptyMap(),
    val edit: BudgetEdit? = null,
) {
    val leftCents: Long? get() = spend?.budgetCents?.let { it - spend.spentCents }

    // a bill is paid in one go, so there is nothing to spread over the days
    val perDayCents: Long? get() = leftCents?.takeIf { isCurrent && daysLeft > 0 && it > 0 && spend?.category?.isFixed == false }?.let { it / daysLeft }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CategoryViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val categories: CategoryRepo,
    transactions: TransactionRepo,
    accounts: AccountRepo,
    settings: SettingsRepo,
    clock: Clock,
) : ViewModel() {

    private data class Window(val now: Cycle, val shown: Cycle, val trend: List<Cycle>, val txns: List<Transaction>, val transfers: List<TransferSuggestion>)

    val categoryId: Long = saved.get<Long>(CATEGORY_ID_ARG) ?: -1L
    private val zone = ZoneId.systemDefault()

    // opens on the month that was on the budget screen, null follows today
    private val day = MutableStateFlow(saved.get<Long>(DAY_ARG)?.takeIf { it >= 0 }?.let(LocalDate::ofEpochDay))
    private val edit = MutableStateFlow<BudgetEdit?>(null)

    private val window = combine(
        settings.settings.map { it.cycleStartDay }.distinctUntilChanged().flatMapLatest { start -> CycleCalculator(start, zone).let { calc -> calc.cycles(clock::now).map { calc to it } } },
        day,
    ) { (calc, now), picked ->
        val shown = picked?.let(calc::cycleContaining)?.takeIf { it.start < now.start } ?: now
        Triple(now, shown, generateSequence(shown) { calc.previous(it) }.take(TREND_CYCLES).toList().reversed())
    }.flatMapLatest { (now, shown, trend) ->
        combine(transactions.observeBetween(trend.first().startMillis(zone), shown.endMillis(zone)), transactions.observeLikely()) { txns, transfers -> Window(now, shown, trend, txns, transfers) }
    }

    val state: StateFlow<CategoryState> = combine(
        window,
        categories.observeAll().map { list -> list.firstOrNull { it.id == categoryId } },
        accounts.observeAll(),
        settings.settings.map { it.budgetExcludedAccounts to it.rollover }.distinctUntilChanged(),
        edit,
    ) { w, category, accountList, (excluded, rollover), e ->
        if (category == null) return@combine CategoryState(loading = false)
        val mine = BudgetCalculator.counted(w.txns, excluded, w.transfers).filter { it.categoryId == categoryId && it.isSpending }
        fun within(c: Cycle) = mine.filter { it.occurredAt >= c.startMillis(zone) && it.occurredAt < c.endMillis(zone) }
        val before = w.trend[w.trend.size - 2]
        val rows = within(w.shown)
        val summary = BudgetCalculator.summarise(listOf(category), rows, within(before).takeIf { rollover }, w.shown.startMillis(zone), before.settledMillis(zone))
        val today = Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate()
        CategoryState(
            loading = false,
            spend = (summary.budgeted + summary.noBudget).firstOrNull() ?: CategorySpend(category, rows.sumOf { it.spentCents }, null),
            cycle = w.shown,
            isCurrent = w.shown == w.now,
            daysLeft = ChronoUnit.DAYS.between(today, w.shown.endExclusive).toInt(),
            trend = w.trend.map { c -> c.start to within(c).sumOf { it.spentCents } },
            transactions = rows.sortedByDescending { it.occurredAt },
            accounts = accountList.associate { it.id to it.name },
            edit = e,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryState())

    fun previous() {
        state.value.cycle?.let { c -> day.value = c.start.minusDays(1) }
    }

    fun next() {
        state.value.cycle?.let { c -> day.value = c.endExclusive }
    }

    fun startEdit() {
        val category = state.value.spend?.category ?: return
        edit.value = BudgetEdit(category, category.monthlyBudgetCents?.let { formatMoney(it, alwaysShowCents = false) }.orEmpty())
    }

    fun onEditText(text: String) = edit.update { it?.copy(text = text, showError = false) }

    fun cancelEdit() = edit.update { null }

    fun saveEdit() {
        val cents = edit.value?.cents
        if (cents == null) edit.update { it?.copy(showError = true) } else setBudget(cents)
    }

    fun removeBudget() = setBudget(null)

    private fun setBudget(cents: Long?) {
        viewModelScope.launch {
            categories.setBudget(categoryId, cents)
            edit.value = null
        }
    }

    companion object {
        const val CATEGORY_ID_ARG = "categoryId"
        const val DAY_ARG = "day"
        private const val TREND_CYCLES = 6
    }
}
