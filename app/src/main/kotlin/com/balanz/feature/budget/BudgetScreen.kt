package com.balanz.feature.budget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.parseHex
import com.balanz.core.domain.BudgetLevel
import com.balanz.core.domain.CategorySpend
import com.balanz.core.ui.MoneyText
import java.time.format.DateTimeFormatter

@Composable
fun BudgetRoute(bottomPadding: Dp, onInbox: () -> Unit, viewModel: BudgetViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    BudgetScreen(
        state, bottomPadding,
        BudgetActions(viewModel::previous, viewModel::next, { viewModel.startEdit(it.category) }, onInbox),
    )
    state.edit?.let { e ->
        AlertDialog(
            onDismissRequest = viewModel::cancelEdit,
            containerColor = Color.White,
            title = { Text(if (e.category.monthlyBudgetCents == null) "Budget for ${e.category.name}" else "Change ${e.category.name} budget") },
            text = {
                BalanzTextField(
                    e.text, viewModel::onEditText, "Each cycle",
                    prefix = "LKR ",
                    keyboardType = KeyboardType.Decimal,
                    isError = e.showError,
                    supporting = if (e.showError) "Enter an amount above zero" else null,
                )
            },
            confirmButton = { TextButton(viewModel::saveEdit) { Text("Save") } },
            dismissButton = {
                Row {
                    if (e.category.monthlyBudgetCents != null) TextButton(viewModel::removeBudget) { Text("Remove", color = Balanz.colors.expense) }
                    TextButton(viewModel::cancelEdit) { Text("Cancel") }
                }
            },
        )
    }
}

class BudgetActions(
    val previous: () -> Unit = {},
    val next: () -> Unit = {},
    val edit: (CategorySpend) -> Unit = {},
    val inbox: () -> Unit = {},
)

private val cycleDay = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun BudgetScreen(state: BudgetState, bottomPadding: Dp, actions: BudgetActions) {
    val summary = state.summary
    SheetScaffold(header = { BalanzTopBar("Budget") }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottomPadding)) {
            item(key = "cycle") { CycleRow(state, actions) }
            item(key = "summary") { SummaryCard(state) }

            if (state.uncategorisedCount > 0) {
                item(key = "loose") {
                    Spacer(Modifier.height(8.dp))
                    BalanzCard(contentPadding = PaddingValues(0.dp)) {
                        ListRow(
                            "${state.uncategorisedCount} ${if (state.uncategorisedCount == 1) "payment" else "payments"} without a category",
                            subtitle = "Not counted in any budget yet",
                            leading = { IconBadge(Icons.Outlined.Inbox, tint = Balanz.colors.warning, container = Balanz.colors.warning.copy(alpha = 0.12f)) },
                            trailing = { MoneyText(state.uncategorisedCents, MaterialTheme.typography.titleSmall, prefix = "") },
                            onClick = actions.inbox,
                        )
                    }
                }
            }

            if (summary.budgeted.isNotEmpty()) {
                item(key = "budgeted-title") { SectionTitle("Budgets") }
                item(key = "budgeted") {
                    BalanzCard(contentPadding = PaddingValues(0.dp)) {
                        summary.budgeted.forEachIndexed { i, s ->
                            if (i > 0) RowDivider()
                            BudgetRow(s, actions)
                        }
                    }
                }
            }

            if (summary.noBudget.isNotEmpty()) {
                item(key = "free-title") {
                    SectionTitle("No budget set", trailing = {
                        Text(formatMoney(state.noBudgetSpentCents), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.inkSecondary)
                    })
                }
                item(key = "free") {
                    BalanzCard(contentPadding = PaddingValues(0.dp)) {
                        summary.noBudget.forEachIndexed { i, s ->
                            if (i > 0) RowDivider()
                            val tint = parseHex(s.category.colorHex)
                            ListRow(
                                s.category.name,
                                subtitle = "Tap to set a budget",
                                leading = { IconBadge(BalanzIcons.category(s.category.iconKey), tint = tint, container = tint.copy(alpha = 0.12f)) },
                                trailing = { MoneyText(s.spentCents, MaterialTheme.typography.titleSmall, prefix = "", color = if (s.spentCents == 0L) Balanz.colors.muted else Balanz.colors.ink) },
                                onClick = { actions.edit(s) },
                            )
                        }
                    }
                }
            }

            if (!state.loading && summary.budgeted.isEmpty() && summary.noBudget.isEmpty()) {
                item(key = "empty") {
                    EmptyState("No categories", "Add an expense category in Settings to start tracking spending.", icon = Icons.Outlined.PieChart, modifier = Modifier.padding(top = 32.dp))
                }
            }
        }
    }
}

@Composable
private fun CycleRow(state: BudgetState, actions: BudgetActions) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous cycle", actions.previous)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                state.cycle?.let { it.start.format(cycleDay) + " to " + it.endExclusive.minusDays(1).format(cycleDay) }.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                color = Balanz.colors.ink,
            )
            Text(
                if (state.isCurrent) "${state.daysLeft} ${if (state.daysLeft == 1) "day" else "days"} left" else "Earlier cycle",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.muted,
            )
        }
        if (state.isCurrent) Spacer(Modifier.width(36.dp))
        else CircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next cycle", actions.next)
    }
}

@Composable
private fun SummaryCard(state: BudgetState) {
    val summary = state.summary
    val left = summary.leftThisCycleCents
    Spacer(Modifier.height(12.dp))
    BalanzCard(contentPadding = PaddingValues(16.dp)) {
        if (left == null) {
            Text("Spent this cycle", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
            MoneyText(state.noBudgetSpentCents, MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(6.dp))
            Text(
                "Tap a category below to give it a budget. Balanz then shows how much is left each cycle.",
                style = MaterialTheme.typography.bodyMedium,
                color = Balanz.colors.muted,
            )
            return@BalanzCard
        }

        val over = left < 0
        Text(if (over) "Over budget by" else "Left this cycle", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
        MoneyText(if (over) -left else left, MaterialTheme.typography.displaySmall, color = if (over) Balanz.colors.expense else Balanz.colors.ink)
        Spacer(Modifier.height(12.dp))
        LevelBar(summary.ratio, levelColor(BudgetLevel.of(summary.ratio)), Modifier.height(10.dp))
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${formatMoney(summary.spentInBudgetedCents)} of ${formatMoney(summary.totalBudgetCents)} spent",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
                color = Balanz.colors.muted,
                modifier = Modifier.weight(1f),
            )
            state.perDayCents?.let { StatusPill("${formatMoney(it)} a day", Balanz.colors.primary) }
        }
    }
}

@Composable
private fun BudgetRow(s: CategorySpend, actions: BudgetActions) {
    val budget = s.budgetCents ?: return
    val tint = parseHex(s.category.colorHex)
    val left = budget - s.spentCents
    val color = levelColor(s.level)
    Column(Modifier.fillMaxWidth()) {
        ListRow(
            s.category.name,
            subtitle = "${formatMoney(s.spentCents)} of ${formatMoney(budget)}",
            leading = { IconBadge(BalanzIcons.category(s.category.iconKey), tint = tint, container = tint.copy(alpha = 0.12f)) },
            trailing = {
                Column(horizontalAlignment = Alignment.End) {
                    MoneyText(if (left < 0) -left else left, MaterialTheme.typography.titleSmall, prefix = "", color = if (left < 0) Balanz.colors.expense else Balanz.colors.ink)
                    Text(if (left < 0) "over" else "left", style = MaterialTheme.typography.bodySmall, color = if (left < 0) Balanz.colors.expense else Balanz.colors.muted)
                }
            },
            onClick = { actions.edit(s) },
        )
        LevelBar(s.ratio ?: 0.0, color, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp).height(6.dp))
    }
}

@Composable
private fun LevelBar(ratio: Double, color: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Box(modifier.fillMaxWidth().clip(shape).background(Balanz.colors.surfaceMuted)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(ratio.coerceIn(0.0, 1.0).toFloat()).clip(shape).background(color))
    }
}

@Composable
private fun levelColor(level: BudgetLevel?): Color = when (level) {
    BudgetLevel.OVER -> Balanz.colors.expense
    BudgetLevel.NEAR -> Balanz.colors.warning
    else -> Balanz.colors.primary
}
