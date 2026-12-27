package com.balanz.feature.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.component.bleed
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.ui.CategoryChip
import com.balanz.core.domain.TransferSuggestion
import com.balanz.core.ui.TotalsNotes
import com.balanz.core.ui.TransactionRow
import com.balanz.core.model.TxnSource
import com.balanz.core.ui.cycleLabel
import com.balanz.core.ui.dayHeading
import com.balanz.core.ui.formatWhen
import com.balanz.core.ui.outText

@Composable
fun HistoryRoute(bottomPadding: Dp, onOpen: (Long) -> Unit, onAdd: () -> Unit, viewModel: HistoryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HistoryScreen(
        state, bottomPadding,
        HistoryActions(viewModel::previous, viewModel::next, viewModel::setType, viewModel::setAccount, viewModel::setCategory, onOpen, onAdd, viewModel::setTag, viewModel::link, viewModel::setSearch),
    )
}

class HistoryActions(
    val previous: () -> Unit = {},
    val next: () -> Unit = {},
    val type: (TypeFilter) -> Unit = {},
    val account: (Long?) -> Unit = {},
    val category: (Long?) -> Unit = {},
    val open: (Long) -> Unit = {},
    val add: () -> Unit = {},
    val tag: (Long?) -> Unit = {},
    val link: (TransferSuggestion) -> Unit = {},
    val search: (String) -> Unit = {},
)

private val typeLabels = mapOf(TypeFilter.ALL to "All", TypeFilter.OUT to "Money out", TypeFilter.IN to "Money in", TypeFilter.TRANSFER to "Transfers")

@Composable
fun HistoryScreen(state: HistoryState, bottomPadding: Dp, actions: HistoryActions) {
    var searchOpen by rememberSaveable { mutableStateOf(state.filters.search.isNotEmpty()) }
    // typed here first, the list behind it is slower than a keyboard
    var search by rememberSaveable { mutableStateOf(state.filters.search) }
    SheetScaffold(
        header = {
            BalanzTopBar(
                "History",
                actions = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircleIconButton(if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search, if (searchOpen) "Close search" else "Search", {
                            searchOpen = !searchOpen
                            search = ""
                            actions.search("")
                        })
                        CircleIconButton(Icons.Rounded.Add, "Add transaction", actions.add)
                    }
                },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (searchOpen) {
                BalanzTextField(search, { search = it; actions.search(it) }, "", Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), placeholder = "Shop, note, category or amount")
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottomPadding),
            ) {
                if (state.filters.searching) item(key = "found") {
                    val count = state.days.sumOf { it.items.size }
                    Text(if (count == 1) "1 payment in all months" else "$count payments in all months", style = MaterialTheme.typography.titleMedium, color = Balanz.colors.ink, modifier = Modifier.padding(horizontal = 4.dp))
                } else item(key = "cycle") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous cycle", actions.previous)
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            val c = state.cycle
                            Text(
                                c?.let { cycleLabel(it, state.today) }.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                color = Balanz.colors.ink,
                            )
                            Text(if (state.isCurrent) "This month" else "Earlier month", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                        }
                        if (state.isCurrent) Spacer(Modifier.width(36.dp))
                        else CircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next cycle", actions.next)
                    }
                }
                item(key = "totals") {
                    Row(Modifier.padding(top = 12.dp, start = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(formatMoney(state.inCents), Balanz.colors.income, icon = Icons.AutoMirrored.Rounded.TrendingUp)
                        StatusPill(outText(state.outCents), Balanz.colors.expense, icon = Icons.AutoMirrored.Rounded.TrendingDown)
                    }
                }
                if (state.unexplainedInCents > 0 || state.unexplainedOutCents > 0 || state.likelyTransfers > 0) {
                    item(key = "notes") {
                        TotalsNotes(
                            state.unexplainedInCents, state.unexplainedOutCents, state.likelyTransfers,
                            Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp),
                            onUnexplainedIn = { actions.type(TypeFilter.IN) },
                            onUnexplainedOut = { actions.type(TypeFilter.OUT) },
                        )
                    }
                }
                item(key = "filters") { Filters(state, actions) }

                if (state.likely.isNotEmpty()) {
                    item(key = "likely") {
                        SectionTitle("Likely transfers")
                        BalanzCard(contentPadding = PaddingValues(0.dp)) {
                            state.likely.forEachIndexed { i, pair ->
                                if (i > 0) RowDivider()
                                LikelyRow(pair, state.accountNames) { actions.link(pair) }
                            }
                        }
                    }
                }
                if (!state.loading && state.days.isEmpty() && state.likely.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            "Nothing here",
                            if (state.filters.searching) "No payment in any month has that in it." else if (state.filters == HistoryFilters()) "Transactions from this month show up here." else "No transactions match these filters.",
                            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                            modifier = Modifier.padding(top = 32.dp),
                        )
                    }
                }
                state.days.forEach { day ->
                    item(key = "d${day.date}") { SectionTitle(dayHeading(day.date, state.today)) }
                    item(key = "c${day.date}") {
                        BalanzCard(contentPadding = PaddingValues(0.dp)) {
                            day.items.forEachIndexed { i, txn ->
                                if (i > 0) RowDivider()
                                TransactionRow(
                                    txn,
                                    txn.categoryId?.let(state.categoryById::get),
                                    txn.accountId?.let(state.accountNames::get),
                                    showDate = false,
                                    onClick = { actions.open(txn.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LikelyRow(pair: TransferSuggestion, names: Map<Long, String>, onLink: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "${names[pair.outflow.accountId].orEmpty()} to ${names[pair.inflow.accountId].orEmpty()}",
                style = MaterialTheme.typography.titleSmall,
                color = Balanz.colors.ink,
            )
            val at = if (pair.outflow.source == TxnSource.INFERRED) pair.inflow.occurredAt else pair.outflow.occurredAt
            Text(
                formatWhen(at) + if (pair.feeCents > 0) " · ${formatMoney(pair.feeCents)} charge" else "",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.muted,
            )
        }
        Text(formatMoney(minOf(pair.outflow.amountCents, pair.inflow.amountCents)), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
        SoftChip("Link", onLink, modifier = Modifier.padding(start = 12.dp), selected = true)
    }
}

@Composable
private fun Filters(state: HistoryState, actions: HistoryActions) {
    val f = state.filters
    Column(Modifier.padding(top = 12.dp)) {
        LazyRow(Modifier.bleed(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(TypeFilter.entries) { t -> SoftChip(typeLabels.getValue(t), { actions.type(t) }, selected = f.type == t, accent = Balanz.colors.ink) }
        }
        if (state.accounts.size > 1) {
            LazyRow(Modifier.padding(top = 8.dp).bleed(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                item { SoftChip("All accounts", { actions.account(null) }, selected = f.accountId == null) }
                items(state.accounts, key = { it.id }) { a ->
                    SoftChip(a.name, { actions.account(if (f.accountId == a.id) null else a.id) }, icon = BalanzIcons.account(a.iconKey), selected = f.accountId == a.id)
                }
            }
        }
        if (f.type != TypeFilter.TRANSFER) {
            val cats = state.categories.filter { !it.isArchived }
            LazyRow(Modifier.padding(top = 8.dp).bleed(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                items(cats, key = { it.id }) { c -> CategoryChip(c, { actions.category(if (f.categoryId == c.id) null else c.id) }, selected = f.categoryId == c.id) }
            }
        }
        if (state.tags.isNotEmpty()) {
            LazyRow(Modifier.padding(top = 8.dp).bleed(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                items(state.tags, key = { it.id }) { t ->
                    SoftChip(t.name, { actions.tag(if (f.tagId == t.id) null else t.id) }, icon = Icons.Outlined.Sell, selected = f.tagId == t.id)
                }
            }
        }
    }
}
