package com.balanz.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BellButton
import com.balanz.core.designsystem.component.BarSpark
import com.balanz.core.designsystem.component.GlowBackground
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SecondaryButton
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.StatTile
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.ui.MoneyText
import com.balanz.core.ui.TransactionRow
import com.balanz.core.ui.accountSubtitle
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun HomeRoute(bottomPadding: Dp, onInbox: () -> Unit, onBudget: () -> Unit, onAccounts: () -> Unit, onAccount: (Long) -> Unit = {}, onHistory: () -> Unit = {}, onOpen: (Long) -> Unit = {}, viewModel: HomeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeScreen(state, bottomPadding, onInbox, onBudget, onAccounts, onAccount, onHistory, onOpen)
}

private val dayMonth = DateTimeFormatter.ofPattern("d MMM")

private fun greeting(): String = when (LocalTime.now().hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
fun HomeScreen(state: HomeState, bottomPadding: Dp, onInbox: () -> Unit, onBudget: () -> Unit, onAccounts: () -> Unit, onAccount: (Long) -> Unit = {}, onHistory: () -> Unit = {}, onOpen: (Long) -> Unit = {}) {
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
            Spacer(Modifier.height(14.dp))

            BalanzCard(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)) {
                Text("Total balance", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
                Spacer(Modifier.height(4.dp))
                if (state.hasBalances) {
                    MoneyText(state.totalBalanceCents, MaterialTheme.typography.displaySmall)
                } else {
                    Text("Not known yet", style = MaterialTheme.typography.headlineMedium, color = Balanz.colors.muted)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(formatMoney(state.inCents), Balanz.colors.income, icon = Icons.AutoMirrored.Rounded.TrendingUp)
                    StatusPill("-" + formatMoney(state.spentCents), Balanz.colors.expense, icon = Icons.AutoMirrored.Rounded.TrendingDown)
                    Spacer(Modifier.weight(1f))
                    state.cycle?.let { StatusPill(it.start.format(dayMonth) + " to " + it.endExclusive.minusDays(1).format(dayMonth), Balanz.colors.inkSecondary) }
                }
                Spacer(Modifier.height(16.dp))
                BarSpark(state.dailySpend, activeUntil = state.todayIndex + 1)
                Spacer(Modifier.height(6.dp))
                Text("Daily spending this cycle", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            }

            SectionTitle("This cycle")
            val budget = state.budget
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    "Left to spend",
                    budget?.leftThisCycleCents?.let(::formatMoney) ?: "No limit",
                    Modifier.weight(1f),
                    unit = if (budget?.leftThisCycleCents != null) "LKR" else null,
                    caption = budget?.takeIf { it.budgeted.isNotEmpty() }?.let { "of ${formatMoney(it.totalBudgetCents)} budgeted" } ?: "Set budgets in Settings",
                    icon = Icons.Outlined.Savings,
                    container = Balanz.colors.tileLilac,
                    onClick = onBudget,
                )
                StatTile(
                    "Days left",
                    "${state.daysLeft}",
                    Modifier.weight(1f),
                    unit = if (state.daysLeft == 1) "day" else "days",
                    caption = state.cycle?.let { "Resets ${it.endExclusive.format(dayMonth)}" },
                    icon = Icons.Outlined.CalendarMonth,
                    container = Balanz.colors.tileMint,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    "To review",
                    "${state.pendingCount}",
                    Modifier.weight(1f),
                    unit = "in inbox",
                    caption = if (state.pendingCount == 0) "All caught up" else "Tap to categorise",
                    icon = Icons.Outlined.Inbox,
                    container = Balanz.colors.tilePeach,
                    onClick = onInbox,
                )
                StatTile(
                    "Spent",
                    formatMoney(state.spentCents),
                    Modifier.weight(1f),
                    unit = "LKR",
                    caption = "${budget?.budgeted?.count { it.spentCents > 0 } ?: 0} budgets in use",
                    icon = Icons.Outlined.PieChart,
                    container = Balanz.colors.tileSky,
                    onClick = onBudget,
                )
            }

            SectionTitle("Accounts")
            if (state.accounts.isEmpty() && !state.loading) {
                BalanzCard {
                    SecondaryButton("Add an account", onAccounts)
                }
            } else {
                BalanzCard(contentPadding = PaddingValues(0.dp)) {
                    state.accounts.forEachIndexed { i, a ->
                        if (i > 0) RowDivider()
                        ListRow(
                            a.name,
                            subtitle = accountSubtitle(a),
                            leading = { IconBadge(BalanzIcons.account(a.iconKey)) },
                            trailing = { a.balanceCents?.let { MoneyText(it, MaterialTheme.typography.titleSmall, prefix = "") } },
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
}
