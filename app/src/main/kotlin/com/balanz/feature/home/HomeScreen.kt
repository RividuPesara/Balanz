package com.balanz.feature.home

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.balanz.core.domain.SpendPace
import com.balanz.core.domain.PaceLevel
import com.balanz.core.domain.Cycle
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BellButton
import com.balanz.core.designsystem.component.GlowBackground
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.LevelBar
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SecondaryButton
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SpendLineChart
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.domain.BudgetLevel
import com.balanz.core.model.Account
import com.balanz.core.ui.AccountChecklistDialog
import com.balanz.core.ui.BalanzPermissions
import com.balanz.core.ui.MoneyText
import com.balanz.core.ui.TotalsNotes
import com.balanz.core.ui.TransactionRow
import com.balanz.core.ui.accountSubtitle
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import com.balanz.core.ui.rememberPermissionsLauncher

@Composable
fun HomeRoute(bottomPadding: Dp, onInbox: () -> Unit, onBudget: () -> Unit, onAccounts: () -> Unit, onAccount: (Long) -> Unit = {}, onHistory: () -> Unit = {}, onOpen: (Long) -> Unit = {}, viewModel: HomeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    var smsOff by remember { mutableStateOf(!BalanzPermissions.smsAllowed(context)) }
    // it can be switched off in the phone's settings at any time
    LifecycleResumeEffect(Unit) {
        smsOff = !BalanzPermissions.smsAllowed(context)
        onPauseOrDispose {}
    }
    val launcher = rememberPermissionsLauncher { granted ->
        smsOff = !BalanzPermissions.smsAllowed(context)
        // android stops asking after two refusals, then only its own settings can turn it on
        if (granted.values.any { !it } && activity != null && BalanzPermissions.sms.none(activity::shouldShowRequestPermissionRationale)) context.startActivity(BalanzPermissions.appSettingsIntent(context))
    }
    HomeScreen(
        state, bottomPadding, onInbox, onBudget, onAccounts, onAccount, onHistory, onOpen, viewModel::setCounted, onStarting = viewModel::setStartingBalance,
        smsOff = smsOff, onAllowSms = { launcher.launch(BalanzPermissions.sms.toTypedArray()) },
    )
}

private val dayMonth = DateTimeFormatter.ofPattern("d MMM")

private fun greeting(): String = when (LocalTime.now().hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
fun HomeScreen(
    state: HomeState,
    bottomPadding: Dp,
    onInbox: () -> Unit,
    onBudget: () -> Unit,
    onAccounts: () -> Unit,
    onAccount: (Long) -> Unit = {},
    onHistory: () -> Unit = {},
    onOpen: (Long) -> Unit = {},
    onCounted: (Long, Boolean) -> Unit = { _, _ -> },
    startShown: Boolean = false,
    onStarting: (Long?) -> Unit = {},
    smsOff: Boolean = false,
    onAllowSms: () -> Unit = {},
) {
    // the balance stays hidden each time the app opens so it is never on screen by surprise
    var shown by rememberSaveable { mutableStateOf(startShown) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    GlowBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = bottomPadding),
        ) {
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(greeting(), style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted)
                    Text("Your money", style = MaterialTheme.typography.headlineSmall, color = Balanz.colors.ink)
                }
                BellButton(state.pendingCount, onInbox)
            }
            state.cycle?.let { c ->
                Spacer(Modifier.height(8.dp))
                val left = if (state.daysLeft == 1) "1 day left" else "${state.daysLeft} days left"
                StatusPill("${c.start.format(dayMonth)} to ${c.endExclusive.minusDays(1).format(dayMonth)} · $left", Balanz.colors.inkSecondary, Modifier.padding(horizontal = 6.dp))
            }
            Spacer(Modifier.height(12.dp))
            // someone who only keeps cash has nothing to allow
            if (smsOff && state.accounts.any { it.sender != null }) {
                SmsOffCard(onAllowSms)
                Spacer(Modifier.height(12.dp))
            }
            BalanceCard(state, shown, { shown = !shown }, { choosing = true })

            SectionTitle("This month")
            CycleCard(state, onBudget, onInbox, onStarting)

            SectionTitle("Accounts")
            if (state.accounts.isEmpty() && !state.loading) {
                BalanzCard { SecondaryButton("Add an account", onAccounts) }
            } else {
                BalanzCard(contentPadding = PaddingValues(0.dp)) {
                    state.accounts.forEachIndexed { i, a ->
                        if (i > 0) RowDivider()
                        ListRow(
                            a.name,
                            subtitle = accountSubtitle(a),
                            leading = { IconBadge(BalanzIcons.account(a.iconKey)) },
                            trailing = {
                                a.balanceCents?.let {
                                    if (shown) MoneyText(it, MaterialTheme.typography.titleSmall, prefix = "") else Text("••••", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.muted)
                                }
                            },
                            onClick = { onAccount(a.id) },
                        )
                    }
                }
            }
            if (state.recent.isNotEmpty()) {
                SectionTitle("Recent", trailing = { TextButton(onHistory) { Text("See all", style = MaterialTheme.typography.labelLarge) } })
                BalanzCard(contentPadding = PaddingValues(0.dp)) {
                    state.recent.forEachIndexed { i, txn ->
                        if (i > 0) RowDivider()
                        TransactionRow(
                            txn,
                            txn.categoryId?.let(state.categories::get),
                            state.accounts.firstOrNull { it.id == txn.accountId }?.name,
                            onClick = { onOpen(txn.id) },
                        )
                    }
                }
            }
            Spacer(Modifier.width(1.dp))
        }
    }
    if (choosing) {
        AccountChecklistDialog(
            "Accounts in the total",
            "Leave out savings so the total shows only what you spend from.",
            state.accounts.filter { !it.isCredit }, state.excluded, onCounted, onDone = { choosing = false },
        )
    }
}

@Composable
private fun SmsOffCard(onAllow: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Balanz.colors.tilePeach, RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 6.dp)) {
        Text("Balanz can't read your SMS", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
        Text(
            "New payments aren't recorded while SMS access is off. Allow it and Balanz reads what you missed.",
            style = MaterialTheme.typography.bodyMedium,
            color = Balanz.colors.inkSecondary,
        )
        TextButton(onAllow, contentPadding = PaddingValues(0.dp)) { Text("Allow SMS access", style = MaterialTheme.typography.labelLarge) }
    }
}

@Composable
private fun BalanceCard(state: HomeState, shown: Boolean, onToggle: () -> Unit, onChoose: () -> Unit) {
    BalanzCard(contentPadding = PaddingValues(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Total balance", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary, modifier = Modifier.weight(1f))
            IconButton(onToggle) {
                Icon(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown) "Hide balance" else "Show balance", tint = Balanz.colors.inkSecondary)
            }
            IconButton(onChoose) { Icon(Icons.Outlined.Tune, "Choose accounts", tint = Balanz.colors.inkSecondary) }
        }
        when {
            !state.hasBalances -> Text("Not known yet", style = MaterialTheme.typography.headlineMedium, color = Balanz.colors.muted)
            shown -> MoneyText(state.totalBalanceCents, MaterialTheme.typography.displaySmall)
            else -> Text("LKR ••••••", style = MaterialTheme.typography.displaySmall, color = Balanz.colors.ink, modifier = Modifier.clickable(onClick = onToggle))
        }
        if (state.counted.size < state.accounts.size) {
            Spacer(Modifier.height(4.dp))
            Text("${state.counted.size} of ${state.accounts.size} accounts", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
        }
        if (shown && state.hasBalances && state.setAsideCents > 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                if (state.freeCents >= 0) "${formatMoney(state.setAsideCents)} set aside in pots, ${formatMoney(state.freeCents)} free"
                else "${formatMoney(state.setAsideCents)} set aside in pots, more than the balance",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.inkSecondary,
            )
        }
    }
}

@Composable
private fun CycleCard(state: HomeState, onBudget: () -> Unit, onInbox: () -> Unit, onStarting: (Long?) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) StartingBalanceDialog(state, { onStarting(it); editing = false }, { editing = false })
    BalanzCard(contentPadding = PaddingValues(16.dp)) {
        Row {
            Figure("Money in", state.moneyInCents, Balanz.colors.income, Modifier.weight(1f))
            Figure("Money out", state.spentCents, Balanz.colors.expense, Modifier.weight(1f))
            Figure("Saved", state.savedCents, if (state.savedCents < 0) Balanz.colors.expense else Balanz.colors.ink, Modifier.weight(1f))
        }
        if (state.unexplainedInCents > 0 || state.unexplainedOutCents > 0) {
            Text(
                "Saved also counts the unexplained money below",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.muted,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (state.startingCents > 0 || state.startingIsYours) {
            Text(
                "Includes ${formatMoney(state.startingCents)} starting balance",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.primary,
                modifier = Modifier.padding(top = 6.dp).clickable { editing = true },
            )
        }
        TotalsNotes(
            state.unexplainedInCents, state.unexplainedOutCents, state.likelyTransfers,
            Modifier.padding(top = 6.dp),
            toReview = state.reviewCount,
            onReview = onInbox,
        )
        val pace = state.pace
        val cycle = state.cycle
        if (pace != null && cycle != null) {
            val lineColor = when (pace.level) {
                PaceLevel.AHEAD -> Balanz.colors.expense
                PaceLevel.SLIGHTLY_AHEAD -> Balanz.colors.warning
                else -> Balanz.colors.primary
            }
            val said = versusText(pace, state.spentCents, state.unfiledCents)
            Spacer(Modifier.height(18.dp))
            Text("Spending so far", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
            Text(said, style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            Spacer(Modifier.height(12.dp))
            SpendLineChart(
                pace.line,
                pace.reference,
                state.cycleDays,
                Modifier.fillMaxWidth().height(110.dp),
                description = said,
                lineColor = lineColor,
            )
            Spacer(Modifier.height(6.dp))
            DateAxis(cycle, pace.line.lastIndex, state.cycleDays)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Legend(if (pace.byBudget) "Budgeted spending" else "This month", lineColor)
                Spacer(Modifier.width(14.dp))
                Legend(if (pace.byBudget) "Budget pace" else "Last month", Balanz.colors.muted)
            }
        }
        state.budget?.takeIf { it.budgeted.isNotEmpty() }?.let { b ->
            Spacer(Modifier.height(18.dp))
            Column(Modifier.clickable(onClick = onBudget)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Left to spend", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink, modifier = Modifier.weight(1f))
                    Text("${formatMoney(b.leftThisCycleCents ?: 0)} of ${formatMoney(b.totalBudgetCents)}", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
                }
                Spacer(Modifier.height(8.dp))
                val level = b.ratio?.let(BudgetLevel::of)
                LevelBar(
                    b.ratio ?: 0.0,
                    when (level) {
                        BudgetLevel.OVER -> Balanz.colors.expense
                        BudgetLevel.NEAR -> Balanz.colors.warning
                        else -> Balanz.colors.primary
                    },
                    Modifier.height(6.dp),
                )
            }
        }
    }
}

@Composable
private fun StartingBalanceDialog(state: HomeState, onSave: (Long?) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(formatMoney(state.startingCents)) }
    val cents = text.toCentsOrNull()?.takeIf { it >= 0 } ?: if (text.isBlank()) 0L else null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Starting balance") },
        text = {
            Column {
                Text(
                    "Your first month has no salary in Balanz yet, so it counts what your accounts held when the month began. Change it if it's wrong, or set 0 to leave it out.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.inkSecondary,
                )
                Spacer(Modifier.height(12.dp))
                BalanzTextField(text, { text = it }, "Amount", prefix = "LKR ", keyboardType = KeyboardType.Decimal, isError = cents == null)
                if (state.startingIsYours) {
                    TextButton({ onSave(null) }, contentPadding = PaddingValues(0.dp)) { Text("Work it out from my accounts", style = MaterialTheme.typography.labelLarge) }
                }
            }
        },
        confirmButton = { TextButton({ cents?.let(onSave) }, enabled = cents != null) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

// the budget line only follows filed payments, so it looks better than it is until the rest are filed
private fun versusText(pace: SpendPace, spentCents: Long, unfiledCents: Long): String =
    paceText(pace, spentCents) + if (pace.byBudget && unfiledCents > 0) ", without ${formatMoney(unfiledCents)} not filed yet" else ""

private fun paceText(pace: SpendPace, spentCents: Long): String {
    val diff = pace.diffCents ?: return "LKR ${formatMoney(spentCents)} spent this month"
    return when {
        pace.byBudget && diff > 0 -> "LKR ${formatMoney(diff)} over your budget pace"
        pace.byBudget && diff < 0 -> "LKR ${formatMoney(-diff)} under your budget pace"
        pace.byBudget -> "Right on your budget pace"
        diff > 0 -> "LKR ${formatMoney(diff)} more than this point last month"
        diff < 0 -> "LKR ${formatMoney(-diff)} less than this point last month"
        else -> "The same as this point last month"
    }
}

// start and end of the cycle with today under the dot, today is left out near the ends so labels never overlap
@Composable
private fun DateAxis(cycle: Cycle, todayIndex: Int, days: Int) {
    val style = MaterialTheme.typography.labelSmall
    val fraction = if (days > 1) todayIndex.toFloat() / (days - 1) else 0f
    Box(Modifier.fillMaxWidth()) {
        Text(cycle.start.format(dayMonth), style = style, color = Balanz.colors.muted, modifier = Modifier.align(Alignment.CenterStart))
        if (fraction in 0.18f..0.82f) {
            Text("Today", style = style, color = Balanz.colors.inkSecondary, modifier = Modifier.align(BiasAlignment(fraction * 2 - 1, 0f)))
        }
        Text(cycle.endExclusive.minusDays(1).format(dayMonth), style = style, color = Balanz.colors.muted, modifier = Modifier.align(Alignment.CenterEnd))
    }
}

// a cut off number reads as a different amount, so it shrinks instead
private val fitFigure = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 16.sp)

@Composable
private fun Figure(label: String, cents: Long, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
        Spacer(Modifier.height(2.dp))
        Text((if (cents < 0) "-" else "") + formatMoney(kotlin.math.abs(cents)), style = MaterialTheme.typography.titleMedium, color = color, maxLines = 1, autoSize = fitFigure)
    }
}

@Composable
private fun Legend(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Canvas(Modifier.size(width = 14.dp, height = 3.dp)) { drawRect(color) }
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
    }
}
