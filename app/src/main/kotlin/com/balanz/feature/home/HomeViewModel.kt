package com.balanz.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.PotRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.domain.BudgetCalculator
import com.balanz.core.domain.BudgetSummary
import com.balanz.core.domain.Cycle
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.MoneyTotals
import com.balanz.core.domain.StartingBalance
import com.balanz.core.domain.SpendPace
import com.balanz.core.domain.TransferSuggestion
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class HomeState(
    val loading: Boolean = true,
    val accounts: List<Account> = emptyList(),
    val excluded: Set<Long> = emptySet(),
    val cycle: Cycle? = null,
    val daysLeft: Int = 0,
    val inCents: Long = 0,
    val startingCents: Long = 0,
    val startingIsYours: Boolean = false,
    val spentCents: Long = 0,
    val unexplainedInCents: Long = 0,
    val unexplainedOutCents: Long = 0,
    val reviewCount: Int = 0,
    val unfiledCents: Long = 0,
    val likelyTransfers: Int = 0,
    val cumulative: List<Float> = emptyList(),
    val previousCumulative: List<Float> = emptyList(),
    val budgetedCumulative: List<Float> = emptyList(),
    val cycleDays: Int = 0,
    val budget: BudgetSummary? = null,
    val pendingCount: Int = 0,
    val recent: List<Transaction> = emptyList(),
    val categories: Map<Long, Category> = emptyMap(),
    // money kept in pots is still in the accounts but is not free to spend
    val setAsideCents: Long = 0,
) {
    // credit left on a card is the bank's money
    val counted: List<Account> get() = accounts.filter { it.id !in excluded && !it.isCredit }
    val totalBalanceCents: Long get() = counted.sumOf { it.balanceCents ?: 0 }
    val hasBalances: Boolean get() = counted.any { it.balanceCents != null }
    val freeCents: Long get() = totalBalanceCents - setAsideCents
    val moneyInCents: Long get() = inCents + startingCents

    // follows the balances, some banks never send a message when money arrives
    val savedCents: Long get() = moneyInCents + unexplainedInCents - spentCents - unexplainedOutCents

    // with budgets set the chart follows budgeted spending against an even pace, otherwise all spending against last cycle
    val pace: SpendPace? get() {
        if (cycleDays <= 1) return null
        val total = budget?.flexBudgetCents?.takeIf { it > 0 }
        return when {
            total != null && budgetedCumulative.isNotEmpty() -> SpendPace(budgetedCumulative, SpendPace.budgetLine(total, cycleDays), true)
            cumulative.isNotEmpty() -> SpendPace(cumulative, previousCumulative, false)
            else -> null
        }
    }

    // spending so far against the same day of the last cycle, null when there is nothing to compare
    val versusLastCents: Long? get() {
        val today = cumulative.lastIndex
        if (today < 0 || previousCumulative.isEmpty()) return null
        val before = previousCumulative[today.coerceAtMost(previousCumulative.lastIndex)]
        if (before <= 0f) return null
        return cumulative[today].toLong() - before.toLong()
    }
}

private data class HomeSettings(
    val accounts: List<Account>,
    val excluded: Set<Long>,
    val rollover: Boolean,
    val budgetExcluded: Set<Long>,
    val earliest: Long?,
    val startingOverride: Long?,
)

// an account left out here is left out of the balance and the money in and out, cash added by hand always counts
// what is left to spend follows the accounts picked for the budget instead, so it says the same as the budget page
private fun Transaction.counts(excluded: Set<Long>) = accountId == null || accountId !in excluded

private data class Recent(val txns: List<Transaction>, val categories: Map<Long, Category>, val setAsideCents: Long)

private data class Window(val cycle: Cycle, val previous: Cycle, val txns: List<Transaction>, val transfers: List<TransferSuggestion>, val moved: Map<Long, Long>)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    accounts: AccountRepo,
    categories: CategoryRepo,
    transactions: TransactionRepo,
    private val settings: SettingsRepo,
    private val clock: Clock,
    pots: PotRepo,
) : ViewModel() {

    private val zone: ZoneId = ZoneId.systemDefault()

    private val window = settings.settings.map { it.cycleStartDay }.distinctUntilChanged()
        .flatMapLatest { day -> CycleCalculator(day, zone).let { calc -> calc.cycles(clock::now).map { it to calc.previous(it) } } }
        .flatMapLatest { (c, prev) ->
            combine(transactions.observeBetween(prev.startMillis(zone), c.endMillis(zone)), transactions.observeLikely(), transactions.observeMovedSince(c.startMillis(zone))) { txns, transfers, moved ->
                Window(c, prev, txns, transfers, moved)
            }
        }

    private val recent = combine(transactions.observeRecent(RECENT * 10), categories.observeAll(), pots.observe()) { txns, cats, p ->
        Recent(txns, cats.associateBy { it.id }, p.sumOf { it.savedCents.coerceAtLeast(0) })
    }

    private val accountsAndExcluded = combine(
        accounts.observeActive(),
        settings.settings.distinctUntilChanged(),
        transactions.observeEarliest(),
    ) { a, s, earliest -> HomeSettings(a, s.totalExcludedAccounts, s.rollover, s.budgetExcludedAccounts, earliest, s.startingBalanceCents) }

    val state: StateFlow<HomeState> = combine(
        accountsAndExcluded,
        categories.observeActive(CategoryKind.EXPENSE),
        window,
        transactions.observePendingCount(),
        recent,
    ) { home, expenseCategories, w, pending, (latest, categoryById, setAside) ->
        val (accountList, excluded, rollover, budgetExcluded) = home
        val c = w.cycle
        val countable = MoneyTotals.countable(w.txns, w.transfers)
        val shown = countable.filter { it.counts(excluded) }
        val (budgetBefore, budgetNow) = countable.filter { it.counts(budgetExcluded) }.partition { it.occurredAt < c.startMillis(zone) }
        val today = Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate()
        val now = shown.filter { it.occurredAt >= c.startMillis(zone) }
        val before = shown.filter { it.occurredAt < c.startMillis(zone) }
        val totals = MoneyTotals.of(now)
        val todayIndex = ChronoUnit.DAYS.between(c.start, today).toInt()
        // a bill lands in one go so an even pace would call every rent day overspending
        val budgetedIds = expenseCategories.filter { it.monthlyBudgetCents != null && !it.isFixed }.map { it.id }.toSet()
        HomeState(
            loading = false,
            accounts = accountList,
            excluded = excluded,
            cycle = c,
            daysLeft = ChronoUnit.DAYS.between(today, c.endExclusive).toInt(),
            inCents = totals.inCents,
            startingCents = if (home.earliest == null || home.earliest >= c.startMillis(zone)) {
                home.startingOverride ?: StartingBalance.of(accountList.filter { it.id !in excluded }, w.moved)
            } else {
                0
            },
            startingIsYours = home.startingOverride != null,
            spentCents = totals.outCents,
            unexplainedInCents = totals.unexplainedInCents,
            unexplainedOutCents = totals.unexplainedOutCents,
            reviewCount = totals.reviewCount,
            unfiledCents = budgetNow.filter { it.isSpending && it.categoryId == null }.sumOf { it.spentCents },
            likelyTransfers = w.transfers.count { it.outflow.occurredAt >= c.startMillis(zone) && it.outflow.occurredAt < c.endMillis(zone) && (it.outflow.counts(excluded) || it.inflow.counts(excluded)) },
            cumulative = cumulative(c, now).take(todayIndex + 1),
            previousCumulative = if (w.previous.isWhole(home.earliest, zone)) cumulative(w.previous, before) else emptyList(),
            // the same rows as left to spend so the chart and the bar never disagree
            budgetedCumulative = cumulative(c, budgetNow.filter { it.categoryId in budgetedIds }).take(todayIndex + 1),
            cycleDays = ChronoUnit.DAYS.between(c.start, c.endExclusive).toInt(),
            // left to spend matches the budget tab
            budget = BudgetCalculator.summarise(
                expenseCategories,
                budgetNow,
                budgetBefore.takeIf { rollover },
                c.startMillis(zone),
                w.previous.settledMillis(zone),
            ),
            pendingCount = pending,
            recent = latest.filter { it.counts(excluded) }.take(RECENT),
            categories = categoryById,
            setAsideCents = setAside,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun setCounted(accountId: Long, counted: Boolean) {
        val excluded = state.value.excluded
        viewModelScope.launch { settings.setTotalExcludedAccounts(if (counted) excluded - accountId else excluded + accountId) }
    }

    fun setStartingBalance(cents: Long?) {
        viewModelScope.launch { settings.setStartingBalance(cents) }
    }

    private fun cumulative(c: Cycle, txns: List<Transaction>): List<Float> {
        val days = ChronoUnit.DAYS.between(c.start, c.endExclusive).toInt()
        val totals = FloatArray(days)
        txns.filter { it.isSpending }.forEach { t ->
            val day = ChronoUnit.DAYS.between(c.start, Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()).toInt()
            if (day in 0 until days) totals[day] += t.spentCents.toFloat()
        }
        for (i in 1 until days) totals[i] += totals[i - 1]
        return totals.map { it.coerceAtLeast(0f) }
    }

    companion object {
        private const val RECENT = 5
    }
}
