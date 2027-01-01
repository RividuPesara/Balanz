package com.balanz.feature.budget

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.ColumnChart
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.LevelBar
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.cardSliceShape
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.parseHex
import com.balanz.core.domain.CategorySpend
import com.balanz.core.domain.UpcomingPayment
import com.balanz.core.model.PlannedPayment
import com.balanz.core.ui.MoneyText
import com.balanz.core.ui.TransactionRow

@Composable
fun CategoryRoute(
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    viewModel: CategoryViewModel = hiltViewModel(),
    upcomingViewModel: UpcomingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val upcoming by upcomingViewModel.state.collectAsStateWithLifecycle()
    upcoming.edit?.let { PlannedDialog(it, upcoming, upcomingViewModel) }
    state.edit?.let { BudgetEditDialog(it, viewModel::onEditText, viewModel::saveEdit, viewModel::removeBudget, viewModel::cancelEdit) }
    CategoryScreen(
        state, upcoming.copy(payments = upcoming.payments.filter { it.categoryId == viewModel.categoryId }), bottomPadding,
        onBack, viewModel::previous, viewModel::next, viewModel::startEdit, onOpen, upcomingViewModel::hide, upcomingViewModel::startEdit, upcomingViewModel::markPaid,
    )
}

@Composable
fun CategoryScreen(
    state: CategoryState,
    upcoming: UpcomingState,
    bottomPadding: Dp,
    onBack: () -> Unit = {},
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onEdit: () -> Unit = {},
    onOpen: (Long) -> Unit = {},
    onHide: (UpcomingPayment) -> Unit = {},
    onEditPlanned: (PlannedPayment) -> Unit = {},
    onPaid: (UpcomingPayment) -> Unit = {},
) {
    var picked by remember { mutableStateOf<UpcomingPayment?>(null) }
    picked?.let { p -> UpcomingDialog(p, upcoming.nameOf(p), onHide, onEditPlanned, onPaid) { picked = null } }
    val spend = state.spend
    SheetScaffold(
        header = {
            BalanzTopBar(
                spend?.category?.name ?: "Category", onBack = onBack,
                actions = { if (spend?.budgetCents != null) CircleIconButton(Icons.Outlined.Edit, "Change budget", onEdit) },
            )
        },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottomPadding)) {
            if (!state.loading && spend == null) {
                item(key = "gone") { EmptyState("Category not found", "It may have been deleted.", modifier = Modifier.padding(top = 32.dp)) }
            }
            if (spend != null) {
                item(key = "cycle") { CycleRow(state.cycle, state.isCurrent, state.daysLeft, onPrevious, onNext) }
                item(key = "summary") { CategoryCard(state, spend, onEdit) }
                if (state.isCurrent && upcoming.payments.isNotEmpty()) {
                    item(key = "upcoming-title") { SectionTitle("Coming up") }
                    item(key = "upcoming") {
                        BalanzCard(contentPadding = PaddingValues(0.dp)) {
                            upcoming.payments.forEachIndexed { i, p ->
                                if (i > 0) RowDivider()
                                UpcomingRow(p, upcoming) { picked = p }
                            }
                        }
                    }
                }
                if (state.trend.any { it.second > 0 }) {
                    item(key = "trend-title") { SectionTitle("Last ${state.trend.size} months") }
                    item(key = "trend") {
                        BalanzCard(contentPadding = PaddingValues(16.dp)) {
                            ColumnChart(
                                state.trend.map { it.second.coerceAtLeast(0).toFloat() },
                                state.trend.map { trendLabel(it.first) },
                                description = state.trend.joinToString { "${trendLabel(it.first)} ${formatMoney(it.second)}" },
                            )
                        }
                    }
                }
                item(key = "payments-title") { SectionTitle("Payments") }
                if (state.transactions.isEmpty()) {
                    item(key = "empty") { EmptyState("Nothing spent", "Payments in this category show up here.", icon = Icons.AutoMirrored.Outlined.ReceiptLong) }
                }
                itemsIndexed(state.transactions, key = { _, txn -> txn.id }) { i, txn ->
                    Surface(shape = cardSliceShape(first = i == 0, last = i == state.transactions.lastIndex), color = Balanz.colors.surface) {
                        Column {
                            if (i > 0) RowDivider()
                            TransactionRow(txn, spend.category, state.accounts[txn.accountId], onClick = { onOpen(txn.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryCard(state: CategoryState, spend: CategorySpend, onEdit: () -> Unit) {
    val tint = parseHex(spend.category.colorHex)
    val left = state.leftCents
    Spacer(Modifier.height(12.dp))
    BalanzCard(contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(BalanzIcons.category(spend.category.iconKey), tint = tint, container = tint.copy(alpha = 0.12f))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    when {
                        left == null -> "Spent"
                        left < 0 -> "Over budget by"
                        spend.category.isFixed -> "Left to pay"
                        else -> "Left to spend"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary,
                )
                MoneyText(left?.let { kotlin.math.abs(it) } ?: spend.spentCents, MaterialTheme.typography.headlineMedium, color = if (left != null && left < 0) Balanz.colors.expense else Balanz.colors.ink)
            }
        }
        val budget = spend.budgetCents
        if (budget == null) {
            Spacer(Modifier.height(14.dp))
            PrimaryButton("Set a budget", onEdit)
        } else {
            Spacer(Modifier.height(14.dp))
            LevelBar(spend.ratio ?: 0.0, levelColor(spend.level), Modifier.height(8.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                "${formatMoney(spend.spentCents)} of ${formatMoney(budget)} spent" + if (spend.carriedCents > 0) ", with ${formatMoney(spend.carriedCents)} carried over" else "",
                style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted,
            )
            state.perDayCents?.let { Text("${formatMoney(it)} a day until the month ends", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted) }
        }
    }
}
