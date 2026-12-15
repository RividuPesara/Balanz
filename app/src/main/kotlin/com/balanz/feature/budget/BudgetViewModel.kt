package com.balanz.feature.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.domain.BudgetCalculator
import com.balanz.core.domain.BudgetSummary
import com.balanz.core.domain.Cycle
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.model.Category
import com.balanz.core.model.TxnType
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
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class BudgetEdit(val category: Category, val text: String, val showError: Boolean = false) {
    val cents: Long? get() = text.toCentsOrNull()?.takeIf { it > 0 }
}

data class BudgetState(
    val loading: Boolean = true,
    val cycle: Cycle? = null,
    val isCurrent: Boolean = true,
    val daysLeft: Int = 0,
    val summary: BudgetSummary = BudgetSummary(emptyList(), emptyList()),
    val uncategorisedCount: Int = 0,
    val uncategorisedCents: Long = 0,
    val edit: BudgetEdit? = null,
) {
    val noBudgetSpentCents: Long get() = summary.noBudget.sumOf { it.spentCents }

    // what can still be spent each day so the budget lasts to the end of the cycle
    val perDayCents: Long? get() {
        val left = summary.leftThisCycleCents ?: return null
        return if (isCurrent && left > 0 && daysLeft > 0) left / daysLeft else null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BudgetViewModel @Inject constructor(
    transactions: TransactionRepo,
    private val categories: CategoryRepo,
    settings: SettingsRepo,
    private val clock: Clock,
) : ViewModel() {

    private val zone = ZoneId.systemDefault()
    private val offset = MutableStateFlow(0)
    private val edit = MutableStateFlow<BudgetEdit?>(null)

    private val cycle = combine(settings.settings.map { it.cycleStartDay }.distinctUntilChanged(), offset) { day, back ->
        val calc = CycleCalculator(day, zone)
        var c = calc.cycleAt(clock.now())
        repeat(-back) { c = calc.previous(c) }
        c to (back == 0)
    }

    // the offset travels with its cycle so a state never mixes a new offset with the old cycle's rows
    private val cycleTxns = cycle.flatMapLatest { (c, current) ->
        transactions.observeBetween(c.startMillis(zone), c.endMillis(zone)).map { Triple(c, current, it) }
    }

    val state: StateFlow<BudgetState> = combine(cycleTxns, categories.observeAll(), edit) { (c, current, txns), cats, e ->
        val today = Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate()
        val loose = txns.filter { it.type == TxnType.EXPENSE && it.categoryId == null }
        BudgetState(
            loading = false,
            cycle = c,
            isCurrent = current,
            daysLeft = ChronoUnit.DAYS.between(today, c.endExclusive).toInt(),
            summary = BudgetCalculator.summarise(cats, txns),
            uncategorisedCount = loose.size,
            uncategorisedCents = loose.sumOf { it.amountCents },
            edit = e,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetState())

    fun previous() = offset.update { it - 1 }

    fun next() = offset.update { minOf(0, it + 1) }

    fun startEdit(category: Category) = edit.update {
        BudgetEdit(category, category.monthlyBudgetCents?.let { formatMoney(it, alwaysShowCents = false) }.orEmpty())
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
}
