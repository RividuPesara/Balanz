package com.balanz.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TagRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.domain.Cycle
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.MoneyTotals
import com.balanz.core.domain.TransferSuggestion
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.Tag
import com.balanz.core.model.Transaction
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
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

enum class TypeFilter { ALL, OUT, IN, TRANSFER }

data class HistoryFilters(
    val type: TypeFilter = TypeFilter.ALL,
    val accountId: Long? = null,
    val categoryId: Long? = null,
    val tagId: Long? = null,
    val search: String = "",
) {
    // one letter would list nearly everything
    val searching: Boolean get() = search.trim().length >= 2
}

data class DayGroup(val date: LocalDate, val items: List<Transaction>)

data class HistoryState(
    val loading: Boolean = true,
    val cycle: Cycle? = null,
    val isCurrent: Boolean = true,
    val filters: HistoryFilters = HistoryFilters(),
    val days: List<DayGroup> = emptyList(),
    val inCents: Long = 0,
    val outCents: Long = 0,
    val unexplainedInCents: Long = 0,
    val unexplainedOutCents: Long = 0,
    val likelyTransfers: Int = 0,
    val likely: List<TransferSuggestion> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val today: LocalDate = LocalDate.now(),
) {
    val accountNames: Map<Long, String> = accounts.associate { it.id to it.name }
    val categoryById: Map<Long, Category> = categories.associateBy { it.id }
}

private data class CycleTxns(val cycle: Cycle, val current: Boolean, val txns: List<Transaction>, val transfers: List<TransferSuggestion>)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val transactions: TransactionRepo,
    accounts: AccountRepo,
    categories: CategoryRepo,
    settings: SettingsRepo,
    tags: TagRepo,
    private val clock: Clock,
) : ViewModel() {

    private val zone = ZoneId.systemDefault()
    private val offset = MutableStateFlow(0)
    private val filters = MutableStateFlow(HistoryFilters())

    private val today = settings.settings.map { it.cycleStartDay }.distinctUntilChanged()
        .flatMapLatest { day -> CycleCalculator(day, zone).let { calc -> calc.cycles(clock::now).map { calc to it } } }

    private val cycle = combine(today, offset) { (calc, now), back ->
        var c = now
        repeat(-back) { c = calc.previous(c) }
        c to (back == 0)
    }

    // the offset travels with its cycle so a state never mixes a new offset with the old cycle's rows
    // a search looks through every month
    private val cycleTxns = combine(cycle, filters.map { f -> f.search.takeIf { f.searching } }.distinctUntilChanged()) { c, text -> c to text }.flatMapLatest { (viewed, text) ->
        val (c, current) = viewed
        val rows = if (text == null) transactions.observeBetween(c.startMillis(zone), c.endMillis(zone)) else transactions.observeSearch(text)
        combine(rows, transactions.observeLikely()) { txns, transfers -> CycleTxns(c, current, txns, transfers) }
    }

    val state: StateFlow<HistoryState> = combine(
        cycleTxns,
        filters,
        accounts.observeActive(),
        categories.observeAll(),
        combine(tags.observeAll(), tags.observeLinks()) { t, l -> t to l },
    ) { (c, current, all, pairs), f, accountList, cats, (tagList, links) ->
        val shown = all.filter { matches(it, f, links[it.id].orEmpty()) }
        val shownIds = shown.map { it.id }.toSet()
        val totals = MoneyTotals.of(MoneyTotals.countable(shown, pairs))
        HistoryState(
            loading = false,
            cycle = c,
            isCurrent = current,
            filters = f,
            days = shown.groupBy { day(it.occurredAt) }.toSortedMap(compareByDescending { it }).map { (d, list) -> DayGroup(d, list) },
            inCents = totals.inCents,
            outCents = totals.outCents,
            unexplainedInCents = totals.unexplainedInCents,
            unexplainedOutCents = totals.unexplainedOutCents,
            likelyTransfers = pairs.count { it.outflow.id in shownIds || it.inflow.id in shownIds },
            likely = if (f.type != TypeFilter.TRANSFER || f.tagId != null || f.searching) emptyList() else pairs.filter { p ->
                val sides = listOf(p.outflow, p.inflow)
                sides.any { it.occurredAt >= c.startMillis(zone) && it.occurredAt < c.endMillis(zone) } && (f.accountId == null || sides.any { it.accountId == f.accountId })
            }.sortedByDescending { it.outflow.occurredAt },
            accounts = accountList,
            categories = cats,
            tags = tagList,
            today = day(clock.now()),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryState())

    fun link(pair: TransferSuggestion) {
        viewModelScope.launch { transactions.linkTransfer(pair.outflow.id, pair.inflow.id) }
    }

    fun previous() = offset.update { it - 1 }

    fun next() = offset.update { minOf(0, it + 1) }

    fun setType(type: TypeFilter) = filters.update { it.copy(type = type, categoryId = if (type == TypeFilter.TRANSFER) null else it.categoryId) }

    fun setAccount(id: Long?) = filters.update { it.copy(accountId = id) }

    fun setCategory(id: Long?) = filters.update { it.copy(categoryId = id) }

    fun setSearch(text: String) = filters.update { it.copy(search = text) }
    fun setTag(id: Long?) = filters.update { it.copy(tagId = id) }

    private fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    companion object {
        // unexplained gaps count with their side so a money out filter still shows them
        fun matches(t: Transaction, f: HistoryFilters, tagIds: Set<Long> = emptySet()): Boolean {
            val typeOk = when (f.type) {
                TypeFilter.ALL -> true
                // money back is taken off what went out, so it is listed there too
                TypeFilter.OUT -> t.isSpending || t.type == TxnType.UNKNOWN_OUT
                TypeFilter.IN -> t.type == TxnType.INCOME || t.type == TxnType.UNKNOWN_IN
                TypeFilter.TRANSFER -> t.type.isTransfer
            }
            return typeOk && (f.accountId == null || t.accountId == f.accountId) && (f.categoryId == null || t.categoryId == f.categoryId) &&
                (f.tagId == null || f.tagId in tagIds)
        }
    }
}
