package com.balanz.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.domain.BudgetCalculator
import com.balanz.core.domain.BudgetSummary
import com.balanz.core.domain.Cycle
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class HomeState(
    val loading: Boolean = true,
    val accounts: List<Account> = emptyList(),
    val cycle: Cycle? = null,
    val daysLeft: Int = 0,
    val inCents: Long = 0,
    val spentCents: Long = 0,
    val dailySpend: List<Float> = emptyList(),
    val todayIndex: Int = 0,
    val budget: BudgetSummary? = null,
    val pendingCount: Int = 0,
    val recent: List<Transaction> = emptyList(),
    val categories: Map<Long, Category> = emptyMap(),
) {
    val totalBalanceCents: Long = accounts.sumOf { it.balanceCents ?: 0 }
    val hasBalances: Boolean = accounts.any { it.balanceCents != null }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    accounts: AccountRepo,
    categories: CategoryRepo,
    transactions: TransactionRepo,
    settings: SettingsRepo,
    private val clock: Clock,
) : ViewModel() {

    private val zone: ZoneId = ZoneId.systemDefault()

    private val cycle = settings.settings.map { it.cycleStartDay }.distinctUntilChanged()
        .map { CycleCalculator(it, zone).cycleAt(clock.now()) }

    private val cycleTxns = cycle.flatMapLatest { c ->
        transactions.observeBetween(c.startMillis(zone), c.endMillis(zone)).map { c to it }
    }

    private val recent = combine(transactions.observeRecent(RECENT), categories.observeAll()) { txns, cats ->
        txns to cats.associateBy { it.id }
    }

    val state: StateFlow<HomeState> = combine(
        accounts.observeActive(),
        categories.observeActive(CategoryKind.EXPENSE),
        cycleTxns,
        transactions.observePendingCount(),
        recent,
    ) { accountList, expenseCategories, (c, txns), pending, (latest, categoryById) ->
        val today = Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate()
        HomeState(
            loading = false,
            accounts = accountList,
            cycle = c,
            daysLeft = ChronoUnit.DAYS.between(today, c.endExclusive).toInt(),
            inCents = txns.filter { it.type == TxnType.INCOME }.sumOf { it.amountCents },
            spentCents = txns.filter { it.type == TxnType.EXPENSE }.sumOf { it.amountCents },
            dailySpend = dailySpend(c, txns),
            todayIndex = ChronoUnit.DAYS.between(c.start, today).toInt(),
            budget = BudgetCalculator.summarise(expenseCategories, txns),
            pendingCount = pending,
            recent = latest,
            categories = categoryById,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    private fun dailySpend(c: Cycle, txns: List<Transaction>): List<Float> {
        val days = ChronoUnit.DAYS.between(c.start, c.endExclusive).toInt()
        val totals = FloatArray(days)
        txns.filter { it.type == TxnType.EXPENSE }.forEach { t ->
            val day = ChronoUnit.DAYS.between(c.start, Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()).toInt()
            if (day in 0 until days) totals[day] += t.amountCents.toFloat()
        }
        return totals.toList()
    }

    private companion object {
        const val RECENT = 5
    }
}
