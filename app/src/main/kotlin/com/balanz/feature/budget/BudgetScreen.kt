package com.balanz.feature.budget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.balanz.core.common.amountProblem
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.ChartSlice
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.ColumnChart
import com.balanz.core.designsystem.component.DonutChart
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.LevelBar
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SegmentedToggle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.component.cardSliceShape
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.parseHex
import com.balanz.core.domain.BudgetLevel
import com.balanz.core.domain.BudgetPlanner
import com.balanz.core.domain.CategorySpend
import com.balanz.core.domain.RecurringFinder
import com.balanz.core.domain.SpendGroup
import com.balanz.core.domain.SpendingInsights
import com.balanz.core.model.Category
import com.balanz.core.model.Goal
import com.balanz.core.model.GoalProgress
import com.balanz.core.model.TxnStatus
import com.balanz.core.ui.AccountChecklistDialog
import com.balanz.core.ui.MoneyText
import com.balanz.core.ui.TransactionRow
import com.balanz.core.domain.Cycle
import com.balanz.core.ui.cycleLabel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun BudgetRoute(
    bottomPadding: Dp,
    onInbox: () -> Unit,
    onOpen: (Long) -> Unit,
    onCategory: (Long, LocalDate?) -> Unit,
    onUpcoming: () -> Unit,
    viewModel: BudgetViewModel = hiltViewModel(),
    goalsViewModel: GoalsViewModel = hiltViewModel(),
    upcomingViewModel: UpcomingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val goals by goalsViewModel.state.collectAsStateWithLifecycle()
    val upcoming by upcomingViewModel.state.collectAsStateWithLifecycle()
    goals.edit?.let { GoalDialog(it, goals, goalsViewModel) }
    BudgetScreen(
        state, bottomPadding,
        BudgetActions(
            viewModel::previous, viewModel::next, { onCategory(it.category.id, state.cycle?.start) }, onInbox, viewModel::suggest,
            acceptDraft = viewModel::acceptSuggestion,
            editDraft = viewModel::startEdit,
            removeDraft = viewModel::removeSuggestion,
            acceptAll = viewModel::acceptAllSuggestions,
            dismissAll = viewModel::dismissAllSuggestions,
            newGoal = goalsViewModel::startNew,
            openGoal = goalsViewModel::open,
            chooseAccounts = viewModel::chooseAccounts,
            open = onOpen,
            upcoming = onUpcoming,
        ),
        goals.goals,
        upcoming = upcoming,
    )
    state.choosingAccounts?.let { left ->
        AccountChecklistDialog(
            "Which accounts are for spending?",
            "Budgets and suggestions follow only the ticked accounts. Leave out savings, fixed deposits and anything you do not spend from.",
            state.accounts, left, viewModel::toggleAccount, viewModel::saveAccounts, viewModel::cancelAccounts,
        )
    }
    if (state.noHistory) {
        AlertDialog(
            onDismissRequest = viewModel::dismissNoHistory,
            containerColor = Color.White,
            title = { Text("Not enough history yet") },
            text = { Text("File a few payments into categories first, then Balanz can suggest budgets from what you spend.") },
            confirmButton = { TextButton(viewModel::dismissNoHistory) { Text("OK") } },
        )
    }
    state.edit?.let { BudgetEditDialog(it, viewModel::onEditText, viewModel::saveEdit, viewModel::removeBudget, viewModel::cancelEdit) }
}

@Composable
internal fun BudgetEditDialog(e: BudgetEdit, onText: (String) -> Unit, onSave: () -> Unit, onRemove: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Color.White,
        title = { Text(if (e.category.monthlyBudgetCents == null) "Budget for ${e.category.name}" else "Change ${e.category.name} budget") },
        text = {
            BalanzTextField(
                e.text, onText, "Each month",
                prefix = "LKR ",
                keyboardType = KeyboardType.Decimal,
                isError = e.showError,
                supporting = if (e.showError) amountProblem(e.text) else null,
            )
        },
        confirmButton = { TextButton(onSave) { Text("Save") } },
        dismissButton = {
            Row {
                if (e.category.monthlyBudgetCents != null) TextButton(onRemove) { Text("Remove", color = Balanz.colors.expense) }
                TextButton(onCancel) { Text("Cancel") }
            }
        },
    )
}

class BudgetActions(
    val previous: () -> Unit = {},
    val next: () -> Unit = {},
    val category: (CategorySpend) -> Unit = {},
    val inbox: () -> Unit = {},
    val suggest: () -> Unit = {},
    val acceptDraft: (Category) -> Unit = {},
    val editDraft: (Category) -> Unit = {},
    val removeDraft: (Category) -> Unit = {},
    val acceptAll: () -> Unit = {},
    val dismissAll: () -> Unit = {},
    val newGoal: () -> Unit = {},
    val openGoal: (Goal) -> Unit = {},
    val chooseAccounts: () -> Unit = {},
    val open: (Long) -> Unit = {},
    val upcoming: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnfiledSheet(state: BudgetState, onOpen: (Long) -> Unit, onDismiss: () -> Unit) {
    val names = state.accounts.associate { it.id to it.name }
    ModalBottomSheet(onDismiss, containerColor = Balanz.colors.sheet) {
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            item(key = "title") {
                Column(Modifier.padding(start = 4.dp, bottom = 12.dp)) {
                    Text("Not filed yet", style = MaterialTheme.typography.titleLarge)
                    Text("Tap a payment to pick its category", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted)
                }
            }
            itemsIndexed(state.uncategorised, key = { _, txn -> txn.id }) { i, txn ->
                Surface(shape = cardSliceShape(first = i == 0, last = i == state.uncategorised.lastIndex), color = Balanz.colors.surface) {
                    Column {
                        if (i > 0) RowDivider()
                        TransactionRow(txn, null, names[txn.accountId], onClick = { onOpen(txn.id) })
                    }
                }
            }
        }
    }
}

private val budgetTabs = listOf("Budgets", "Where it went")

@Composable
fun BudgetScreen(state: BudgetState, bottomPadding: Dp, actions: BudgetActions, goals: List<GoalProgress> = emptyList(), startTab: Int = 0, upcoming: UpcomingState = UpcomingState()) {
    val summary = state.summary
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    var filing by rememberSaveable { mutableStateOf(false) }
    if (filing && state.uncategorised.isNotEmpty()) UnfiledSheet(state, actions.open) { filing = false }
    LaunchedEffect(state.loading, state.uncategorised.isEmpty()) {
        if (!state.loading && state.uncategorised.isEmpty()) filing = false
    }
    SheetScaffold(header = { BalanzTopBar("Budget") }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottomPadding)) {
            item(key = "cycle") { CycleRow(state.cycle, state.isCurrent, state.daysLeft, actions.previous, actions.next) }
            item(key = "summary") { SummaryCard(state, actions.suggest, actions.chooseAccounts) }

            if (state.uncategorisedCount > 0) {
                item(key = "loose") {
                    Spacer(Modifier.height(8.dp))
                    BalanzCard(contentPadding = PaddingValues(0.dp)) {
                        ListRow(
                            "${state.uncategorisedCount} not filed yet",
                            subtitle = "Pick categories to count them in a budget",
                            leading = { IconBadge(Icons.Outlined.Inbox, tint = Balanz.colors.warning, container = Balanz.colors.warning.copy(alpha = 0.12f)) },
                            trailing = { MoneyText(state.uncategorisedCents, MaterialTheme.typography.titleSmall, prefix = "") },
                            // the inbox never lists a confirmed payment, like the bank charge of a transfer
                            onClick = { if (state.uncategorised.all { it.status == TxnStatus.PENDING }) actions.inbox() else filing = true },
                        )
                    }
                }
            }

            if (summary.budgeted.isNotEmpty() || summary.noBudget.isNotEmpty()) {
                item(key = "tabs") {
                    Spacer(Modifier.height(16.dp))
                    SegmentedToggle(budgetTabs, tab, { tab = it })
                }
            }

            if (tab == 0 && state.suggestions.isNotEmpty()) {
                item(key = "drafts-title") { SectionTitle("Suggested budgets") }
                item(key = "drafts") { DraftsCard(state, actions) }
            }

            if (tab == 0 && state.isCurrent && !upcoming.loading) {
                item(key = "upcoming-title") {
                    SectionTitle("Upcoming payments", trailing = { TextButton(actions.upcoming) { Text("See all", style = MaterialTheme.typography.labelLarge) } })
                }
                item(key = "upcoming") { UpcomingCard(upcoming, actions.upcoming) }
            }

            val bills = summary.budgeted.filter { it.category.isFixed }
            val flexible = summary.budgeted.filter { !it.category.isFixed }
            val suggestAgain: @Composable () -> Unit = { TextButton(actions.suggest) { Text("Suggest again", style = MaterialTheme.typography.labelLarge) } }
            if (tab == 0 && bills.isNotEmpty()) {
                item(key = "bills-title") { SectionTitle("Bills", trailing = suggestAgain.takeIf { flexible.isEmpty() }) }
                item(key = "bills") {
                    BalanzCard(contentPadding = PaddingValues(0.dp)) {
                        bills.forEachIndexed { i, s ->
                            if (i > 0) RowDivider()
                            BillRow(s, actions)
                        }
                    }
                }
            }
            if (tab == 0 && flexible.isNotEmpty()) {
                item(key = "budgeted-title") { SectionTitle("Budgets", trailing = suggestAgain) }
                item(key = "budgeted") {
                    BalanzCard(contentPadding = PaddingValues(0.dp)) {
                        flexible.forEachIndexed { i, s ->
                            if (i > 0) RowDivider()
                            BudgetRow(s, actions)
                        }
                    }
                }
            }

            if (tab == 0 && summary.noBudget.isNotEmpty()) {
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
                                subtitle = "Tap to see it or set a budget",
                                leading = { IconBadge(BalanzIcons.category(s.category.iconKey), tint = tint, container = tint.copy(alpha = 0.12f)) },
                                trailing = { MoneyText(s.spentCents, MaterialTheme.typography.titleSmall, prefix = "", color = if (s.spentCents == 0L) Balanz.colors.muted else Balanz.colors.ink) },
                                onClick = { actions.category(s) },
                            )
                        }
                    }
                }
            }

            val spends = (summary.budgeted + summary.noBudget).filter { it.spentCents > 0 }
            val hasTrend = state.trend.any { it.spentCents > 0 }
            val hasSpending = spends.isNotEmpty() || state.insights.byShop.isNotEmpty()
            if (tab == 1 && hasSpending) {
                item(key = "where-gap") { Spacer(Modifier.height(16.dp)) }
                item(key = "where") { WhereItWent(spends, state.insights) }
            }
            if (tab == 1 && !hasSpending && !hasTrend) {
                item(key = "where-empty") {
                    EmptyState("Nothing spent yet", "Spending this cycle will show up here by category, day, account and shop.", icon = Icons.Outlined.PieChart, modifier = Modifier.padding(top = 32.dp))
                }
            }
            if (tab == 1 && hasTrend) {
                item(key = "trend-title") { SectionTitle("Last ${state.trend.size} months") }
                item(key = "trend") { TrendCard(state.trend, state.averageBeforeCents) }
            }

            if (tab == 0) {
                item(key = "goals-title") {
                    SectionTitle("Pots", trailing = { TextButton(actions.newGoal) { Text("New pot", style = MaterialTheme.typography.labelLarge) } })
                }
                item(key = "goals") { GoalsCard(goals, actions) }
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
internal fun CycleRow(cycle: Cycle?, isCurrent: Boolean, daysLeft: Int, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous cycle", onPrevious)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                cycle?.let { cycleLabel(it, LocalDate.now()) }.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                color = Balanz.colors.ink,
            )
            Text(
                if (isCurrent) "${daysLeft} ${if (daysLeft == 1) "day" else "days"} left" else "Earlier month",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.muted,
            )
        }
        if (isCurrent) Spacer(Modifier.width(36.dp))
        else CircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next cycle", onNext)
    }
}

@Composable
private fun SummaryCard(state: BudgetState, onSuggest: () -> Unit, onAccounts: () -> Unit) {
    val summary = state.summary
    val left = summary.leftThisCycleCents
    Spacer(Modifier.height(12.dp))
    BalanzCard(contentPadding = PaddingValues(16.dp)) {
        if (left == null) {
            Text(if (state.isCurrent) "Spent this month" else "Spent that month", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
            MoneyText(state.spentCents, MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(6.dp))
            Text(
                "Balanz can suggest a budget for each category from your income and what you usually spend.",
                style = MaterialTheme.typography.bodyMedium,
                color = Balanz.colors.muted,
            )
            if (state.suggestions.isEmpty()) {
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Suggest budgets", onSuggest, icon = Icons.Outlined.AutoAwesome)
            }
            AccountsLine(state, onAccounts)
            return@BalanzCard
        }

        val over = left < 0
        Text(if (over) "Over budget by" else "Left this month", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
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
        if (summary.billsDueCents > 0) {
            Spacer(Modifier.height(6.dp))
            Text("${formatMoney(summary.billsDueCents)} kept for bills not paid yet", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
        }
        val outside = state.noBudgetSpentCents + state.uncategorisedCents
        if (outside > 0) {
            Spacer(Modifier.height(6.dp))
            Text("Plus ${formatMoney(outside)} spent outside budgets", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
        }
        AccountsLine(state, onAccounts)
    }
}

@Composable
private fun AccountsLine(state: BudgetState, onAccounts: () -> Unit) {
    if (state.accounts.size < 2) return
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (state.accountsChosen) "From ${state.countedAccounts} of ${state.accounts.size} accounts" else "From all ${state.accounts.size} accounts",
            style = MaterialTheme.typography.bodySmall,
            color = Balanz.colors.muted,
            modifier = Modifier.weight(1f),
        )
        TextButton(onAccounts) { Text("Change", style = MaterialTheme.typography.labelLarge) }
    }
}

private const val UPCOMING_ROWS = 3

@Composable
private fun UpcomingCard(upcoming: UpcomingState, onOpen: () -> Unit) {
    BalanzCard(contentPadding = PaddingValues(0.dp)) {
        if (upcoming.payments.isEmpty()) {
            ListRow(
                "Nothing coming up",
                subtitle = "Tap to add rent, a bill or a subscription",
                leading = { IconBadge(Icons.Outlined.EventRepeat, tint = Balanz.colors.primary, container = Balanz.colors.primary.copy(alpha = 0.12f)) },
                onClick = onOpen,
            )
        }
        upcoming.payments.take(UPCOMING_ROWS).forEachIndexed { i, p ->
            if (i > 0) RowDivider()
            UpcomingRow(p, upcoming, onOpen)
        }
    }
}

private val goalDay = DateTimeFormatter.ofPattern("d MMM yyyy")

internal fun goalPlan(g: GoalProgress, today: LocalDate): String? {
    val date = g.date?.takeIf { !g.reached } ?: return null
    val left = formatMoney(g.leftCents)
    val month = g.perMonthCents(today)
    return when {
        g.due != null -> "$left more before it is due on ${date.format(goalDay)}"
        date < today -> "$left short on ${date.format(goalDay)}"
        month != null -> "Save ${formatMoney(month)} a month to get there by ${date.format(goalDay)}"
        else -> "Save $left by ${date.format(goalDay)}"
    }
}

@Composable
private fun GoalsCard(goals: List<GoalProgress>, actions: BudgetActions) {
    BalanzCard(contentPadding = PaddingValues(0.dp)) {
        if (goals.isEmpty()) {
            ListRow(
                "Start a pot",
                subtitle = "Set money aside for rent, a bill or anything you are saving for",
                leading = { IconBadge(Icons.Outlined.Savings, tint = Balanz.colors.income, container = Balanz.colors.income.copy(alpha = 0.12f)) },
                onClick = actions.newGoal,
            )
            return@BalanzCard
        }
        goals.forEachIndexed { i, g ->
            if (i > 0) RowDivider()
            Column(Modifier.fillMaxWidth()) {
                ListRow(
                    g.goal.name,
                    subtitle = potLine(g),
                    leading = { IconBadge(Icons.Outlined.Savings, tint = Balanz.colors.income, container = Balanz.colors.income.copy(alpha = 0.12f)) },
                    trailing = { Text("${(g.ratio * 100).toInt()}%", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink) },
                    onClick = { actions.openGoal(g.goal) },
                )
                LevelBar(g.ratio, Balanz.colors.income, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp).height(6.dp))
                goalPlan(g, LocalDate.now())?.let {
                    Text(it, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), style = MaterialTheme.typography.bodySmall, color = Balanz.colors.inkSecondary)
                }
            }
        }
    }
}

// a pot for a payment says what it is for, as its name can be anything
internal fun potLine(g: GoalProgress): String {
    val money = if (g.reached) "${formatMoney(g.savedCents)} set aside, enough" else "${formatMoney(g.savedCents)} of ${formatMoney(g.targetCents)} set aside"
    val forWhat = g.paymentName?.takeIf { it.isNotBlank() && !it.equals(g.goal.name, ignoreCase = true) }
    return if (forWhat == null) money else "For $forWhat, $money"
}

private val repeats = listOf(null to "Once", 1 to "Every month", 3 to "Every 3 months", 12 to "Every year")

// the material picker works in utc midnight
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoalDateDialog(current: LocalDate?, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val today = LocalDate.now()
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = current?.let { it.toEpochDay() * DAY_MILLIS },
        selectableDates = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / DAY_MILLIS > today.toEpochDay()
                override fun isSelectableYear(year: Int) = year >= today.year
            }
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton({ picker.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(it / DAY_MILLIS)) } ?: onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    ) { DatePicker(picker) }
}

private const val DAY_MILLIS = 24 * 60 * 60 * 1000L

@Composable
private fun GoalDialog(e: GoalEdit, state: GoalsState, vm: GoalsViewModel) {
    var pickingDate by remember { mutableStateOf(false) }
    if (pickingDate) GoalDateDialog(e.date, { d -> vm.change { it.copy(date = d) }; pickingDate = false }) { pickingDate = false }
    if (e.original != null && e.confirmDelete) {
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            containerColor = Color.White,
            title = { Text("Delete ${e.original.name}?") },
            text = {
                val aside = state.editing?.savedCents?.takeIf { it > 0 }?.let { "The LKR ${formatMoney(it)} set aside is no longer tracked. " }.orEmpty()
                Text(aside + "Payments you sent to this pot stay in your history.")
            },
            confirmButton = { TextButton(vm::delete) { Text("Delete", color = Balanz.colors.expense) } },
            dismissButton = { TextButton(vm::cancelDelete) { Text("Cancel") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = vm::cancel,
        containerColor = Color.White,
        title = { Text(if (e.original == null) "New pot" else e.original.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val inPot = state.editing
                if (inPot != null) {
                    Text("${formatMoney(inPot.savedCents)} set aside of ${formatMoney(inPot.targetCents)}", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                    Spacer(Modifier.height(8.dp))
                    BalanzTextField(
                        e.move, { t -> vm.change { it.copy(move = t, moveError = false) } }, "Amount",
                        prefix = "LKR ",
                        keyboardType = KeyboardType.Decimal,
                        isError = e.moveError,
                        supporting = if (e.moveError) (if (e.moveCents == null) "Enter an amount" else "There is only ${formatMoney(inPot.savedCents)} in this pot") else null,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(vm::putIn) { Text("Put in") }
                        TextButton(vm::takeOut, enabled = inPot.savedCents > 0) { Text("Take out") }
                        Spacer(Modifier.weight(1f))
                        if (inPot.goal.plannedPaymentId == null && inPot.savedCents > 0) TextButton(vm::used) { Text("Spent it") }
                    }
                    Text(
                        if (inPot.goal.plannedPaymentId != null) "The money stays in your account. When the payment comes in or you mark it as paid, it is taken from here." else "The money stays in your account, it is just not counted as free to spend.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Balanz.colors.muted,
                    )
                    Spacer(Modifier.height(12.dp))
                    RowDivider()
                    Spacer(Modifier.height(12.dp))
                }
                if (state.payments.isNotEmpty()) {
                    Text("For an upcoming payment", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted, modifier = Modifier.padding(start = 4.dp))
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.payments, key = { it.id }) { p ->
                            SoftChip(p.name.ifBlank { "Card bill" }, selected = e.plannedPaymentId == p.id, onClick = { vm.link(p) })
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                BalanzTextField(
                    e.name, { t -> vm.change { it.copy(name = t) } }, "Name",
                    placeholder = "Rent, new phone",
                    isError = e.showErrors && e.nameError,
                )
                Spacer(Modifier.height(10.dp))
                BalanzTextField(
                    e.target, { t -> vm.change { it.copy(target = t) } }, if (e.plannedPaymentId != null) "Amount to save up" else "Target",
                    prefix = "LKR ",
                    keyboardType = KeyboardType.Decimal,
                    isError = e.showErrors && e.targetCents == null,
                )
                Spacer(Modifier.height(10.dp))
                if (e.original == null) BalanzTextField(
                    e.saved, { t -> vm.change { it.copy(saved = t) } }, "Already put aside",
                    prefix = "LKR ",
                    keyboardType = KeyboardType.Decimal,
                    isError = e.showErrors && e.savedCents == null,
                    supporting = "Payments you send to this pot are added on top",
                )
                Spacer(Modifier.height(6.dp))
                if (e.plannedPaymentId == null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Reach it by", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                        Text(e.date?.format(goalDay) ?: "No date", style = MaterialTheme.typography.bodyLarge, color = Balanz.colors.ink)
                    }
                    if (e.date != null) TextButton({ vm.change { it.copy(date = null) } }) { Text("Clear") }
                    TextButton({ pickingDate = true }) { Text(if (e.date == null) "Pick a date" else "Change") }
                }
                if (e.plannedPaymentId == null && e.date != null) {
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(repeats, key = { it.second }) { (months, label) ->
                            SoftChip(label, selected = e.repeatMonths == months, onClick = { vm.change { it.copy(repeatMonths = months) } })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(vm::save) { Text("Save") } },
        dismissButton = {
            Row {
                if (e.original != null) TextButton(vm::askDelete) { Text("Delete", color = Balanz.colors.expense) }
                TextButton(vm::cancel) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun DraftsCard(state: BudgetState, actions: BudgetActions) {
    val income = state.incomeCents
    // drafts replace budgets already set, so the total counts each category once
    val others = state.summary.budgeted.filter { b -> state.suggestions.none { it.id == b.category.id } }.sumOf { it.category.monthlyBudgetCents ?: 0 }
    // spending with no category is still spent, so it comes off what is left to save
    val left = (income ?: 0) - state.suggestedCents - others - state.unfiledCents
    BalanzCard(contentPadding = PaddingValues(0.dp)) {
        Text(
            if (state.incomeUnclear) {
                "Drafts from what you usually spend. ${formatMoney(state.unexplainedInCents)} came in lately without an explanation, so your income isn't clear yet. File it in the inbox and suggest again to see what is left to save."
            } else if (income != null && state.draftsGuessed) {
                "Nothing spent yet, so these are typical shares of about ${formatMoney(income)} coming in each month. Nothing counts until you accept it."
            } else if (income != null) {
                "Drafts from what you usually spend, with about ${formatMoney(income)} coming in each month. Nothing counts until you accept it."
            } else {
                "Drafts from what you usually spend. Nothing counts until you accept it."
            },
            style = MaterialTheme.typography.bodySmall,
            color = Balanz.colors.muted,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
        )
        if (state.incomeUnclear) TextButton(actions.inbox, Modifier.padding(start = 4.dp)) { Text("Open the inbox", style = MaterialTheme.typography.labelLarge) }
        state.suggestions.forEach { c ->
            val tint = parseHex(c.colorHex)
            val current = c.monthlyBudgetCents
            ListRow(
                c.name,
                subtitle = current?.let { "Now ${formatMoney(it)}" } ?: "No budget yet",
                leading = { IconBadge(BalanzIcons.category(c.iconKey), tint = tint, container = tint.copy(alpha = 0.12f)) },
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MoneyText(c.suggestedBudgetCents ?: 0, MaterialTheme.typography.titleSmall, prefix = "")
                        Spacer(Modifier.width(6.dp))
                        CircleIconButton(Icons.Rounded.Close, "Remove ${c.name} suggestion", { actions.removeDraft(c) }, container = Balanz.colors.surfaceMuted, tint = Balanz.colors.inkSecondary)
                        Spacer(Modifier.width(4.dp))
                        CircleIconButton(Icons.Rounded.Check, "Accept ${c.name} suggestion", { actions.acceptDraft(c) }, container = Balanz.colors.primaryContainer, tint = Balanz.colors.primary)
                    }
                },
                onClick = { actions.editDraft(c) },
            )
        }
        RowDivider()
        Column(Modifier.padding(16.dp)) {
            if (state.unfiledCents > 0) {
                Text(
                    "About ${formatMoney(state.unfiledCents)} a month has no category, so no draft covers it." + (if (income != null) " It is still taken off what is left." else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = Balanz.colors.muted,
                )
                Spacer(Modifier.height(8.dp))
            }
            if (income != null) {
                Text(
                    if (left >= 0) "Leaves ${formatMoney(left)} to save, ${left * 100 / income}% of income" else "This is ${formatMoney(-left)} more than comes in",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (left >= 0) Balanz.colors.income else Balanz.colors.expense,
                )
                if (left >= 0 && left < income * BudgetPlanner.SAVINGS_SHARE) {
                    Spacer(Modifier.height(4.dp))
                    Text("Less than the ${(BudgetPlanner.SAVINGS_SHARE * 100).toInt()}% often saved. Tap a draft to lower it.", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                }
                Spacer(Modifier.height(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(actions.dismissAll) { Text("Dismiss all", style = MaterialTheme.typography.labelLarge, color = Balanz.colors.inkSecondary) }
                Spacer(Modifier.weight(1f))
                PrimaryButton("Accept all", actions.acceptAll, icon = Icons.Rounded.Check, modifier = Modifier.width(160.dp))
            }
        }
    }
}

// a bill is paid or not, so it shows what is still owed instead of a progress bar
@Composable
private fun BillRow(s: CategorySpend, actions: BudgetActions) {
    val budget = s.budgetCents ?: return
    val tint = parseHex(s.category.colorHex)
    val owed = budget - s.spentCents
    val extra = s.spentCents - budget
    val subtitle = when {
        s.spentCents == 0L -> "Not paid yet"
        owed > 0 -> "${formatMoney(s.spentCents)} of ${formatMoney(budget)} paid"
        extra > 0 -> "${formatMoney(s.spentCents)} paid, ${formatMoney(extra)} more than usual"
        else -> "${formatMoney(s.spentCents)} paid"
    }
    ListRow(
        s.category.name,
        subtitle = subtitle,
        leading = { IconBadge(BalanzIcons.category(s.category.iconKey), tint = tint, container = tint.copy(alpha = 0.12f)) },
        trailing = {
            if (owed > 0) {
                Column(horizontalAlignment = Alignment.End) {
                    MoneyText(owed, MaterialTheme.typography.titleSmall, prefix = "")
                    Text("to pay", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                }
            } else {
                StatusPill("Paid", if (extra > budget * RecurringFinder.TOLERANCE) Balanz.colors.warning else Balanz.colors.income)
            }
        },
        onClick = { actions.category(s) },
    )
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
            subtitle = "${formatMoney(s.spentCents)} of ${formatMoney(budget)}" + if (s.carriedCents > 0) " with ${formatMoney(s.carriedCents)} carried over" else "",
            leading = { IconBadge(BalanzIcons.category(s.category.iconKey), tint = tint, container = tint.copy(alpha = 0.12f)) },
            trailing = {
                Column(horizontalAlignment = Alignment.End) {
                    MoneyText(if (left < 0) -left else left, MaterialTheme.typography.titleSmall, prefix = "", color = if (left < 0) Balanz.colors.expense else Balanz.colors.ink)
                    Text(if (left < 0) "over" else "left", style = MaterialTheme.typography.bodySmall, color = if (left < 0) Balanz.colors.expense else Balanz.colors.muted)
                }
            },
            onClick = { actions.category(s) },
        )
        LevelBar(s.ratio ?: 0.0, color, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp).height(6.dp))
    }
}

@Composable
internal fun levelColor(level: BudgetLevel?): Color = when (level) {
    BudgetLevel.OVER -> Balanz.colors.expense
    BudgetLevel.NEAR -> Balanz.colors.warning
    else -> Balanz.colors.primary
}

private const val TOP_SLICES = 5

private val groupings = listOf("Category", "Day", "Account", "Shop")

@Composable
private fun WhereItWent(spends: List<CategorySpend>, insights: SpendingInsights) {
    var by by rememberSaveable { mutableIntStateOf(0) }
    BalanzCard(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
        SegmentedToggle(groupings, by, { by = it })
        Spacer(Modifier.height(14.dp))
        when (by) {
            0 -> if (spends.isNotEmpty()) CategoryDonut(spends)
            else Text("Nothing has a category yet. Pick one in the inbox to see it here.", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted)
            1 -> WeekdayBars(insights)
            2 -> Ranked(insights.byAccount)
            else -> Ranked(insights.byShop)
        }
    }
}

@Composable
private fun CategoryDonut(spends: List<CategorySpend>) {
    val sorted = spends.sortedByDescending { it.spentCents }
    val top = sorted.take(TOP_SLICES)
    val rest = sorted.drop(TOP_SLICES).sumOf { it.spentCents }
    val total = sorted.sumOf { it.spentCents }
    val rows = top.map { Triple(it.category.name, parseHex(it.category.colorHex), it.spentCents) } +
        listOfNotNull(Triple("Other", Balanz.colors.muted, rest).takeIf { rest > 0 })
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
            DonutChart(
                rows.map { ChartSlice(it.second, it.third.toFloat()) },
                Modifier.fillMaxSize(),
                description = rows.joinToString { "${it.first} ${formatMoney(it.third)}" },
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(formatMoney(total), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                Text("spent", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { (name, color, cents) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(color))
                    Spacer(Modifier.width(8.dp))
                    Text(name, style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.ink, maxLines = 1, modifier = Modifier.weight(1f))
                    Text("${(cents * 100 / total).coerceAtLeast(if (cents > 0) 1 else 0)}%", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted)
                }
            }
        }
    }
}

private val weekdayLabels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

@Composable
private fun WeekdayBars(insights: SpendingInsights) {
    insights.busiestDay?.let { day ->
        Text(
            "You spend most on ${day.getDisplayName(TextStyle.FULL, Locale.getDefault())}s",
            style = MaterialTheme.typography.titleSmall,
            color = Balanz.colors.ink,
        )
        Spacer(Modifier.height(10.dp))
    }
    ColumnChart(
        insights.byWeekday.map { it.toFloat() },
        weekdayLabels,
        highlight = insights.busiestDay?.let { it.value - 1 } ?: -1,
        description = weekdayLabels.zip(insights.byWeekday).joinToString { (d, c) -> "$d ${formatMoney(c)}" },
    )
}

@Composable
private fun Ranked(groups: List<SpendGroup>) {
    if (groups.isEmpty()) {
        Text("Nothing spent yet this month.", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted)
        return
    }
    val max = groups.first().cents.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        groups.take(RANKED_ROWS).forEach { g ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.label, style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.ink, maxLines = 1, modifier = Modifier.weight(1f))
                    Text(formatMoney(g.cents), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                }
                Spacer(Modifier.height(6.dp))
                LevelBar(g.cents.toDouble() / max, Balanz.colors.primary, Modifier.height(6.dp))
            }
        }
    }
}

private const val RANKED_ROWS = 6

private val trendMonth = DateTimeFormatter.ofPattern("MMM")
private val trendDay = DateTimeFormatter.ofPattern("d MMM")

internal fun trendLabel(start: LocalDate): String = start.format(if (start.dayOfMonth == 1) trendMonth else trendDay)

@Composable
private fun TrendCard(trend: List<CycleSpend>, average: Long?) {
    val viewed = trend.lastOrNull() ?: return
    BalanzCard(contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("This month", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                MoneyText(viewed.spentCents, MaterialTheme.typography.titleLarge)
            }
            average?.let {
                Column(horizontalAlignment = Alignment.End) {
                    Text("Average before", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                    Text(formatMoney(it), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.inkSecondary)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        ColumnChart(
            trend.map { it.spentCents.coerceAtLeast(0).toFloat() },
            trend.map { trendLabel(it.start) },
            description = trend.joinToString { "${trendLabel(it.start)} ${formatMoney(it.spentCents)}" },
        )
    }
    SectionTitle("Saved each month")
    BalanzCard(contentPadding = PaddingValues(0.dp)) {
        trend.reversed().forEachIndexed { i, t ->
            if (i > 0) RowDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(monthName(t.cycle, LocalDate.now()), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                    Text("${formatMoney(t.inCents)} in, ${formatMoney(t.spentCents)} out" + (if (t.startingCents > 0) ", ${formatMoney(t.startingCents)} to start with" else "") + (if (t.unexplainedInCents > 0) ", ${formatMoney(t.unexplainedInCents)} in unexplained" else "") + (if (t.unexplainedOutCents > 0) ", ${formatMoney(t.unexplainedOutCents)} out unexplained" else ""), style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                }
                Text(
                    (if (t.savedCents < 0) "-" else "+") + formatMoney(kotlin.math.abs(t.savedCents)),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (t.savedCents < 0) Balanz.colors.expense else Balanz.colors.income,
                )
            }
        }
    }
}

private val savedMonth = DateTimeFormatter.ofPattern("MMMM yyyy")

internal fun monthName(cycle: Cycle, today: LocalDate): String = if (cycle.start.dayOfMonth == 1) cycle.start.format(savedMonth) else cycleLabel(cycle, today)

