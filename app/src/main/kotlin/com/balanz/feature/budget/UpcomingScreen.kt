package com.balanz.feature.budget

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.ToggleRow
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.parseHex
import com.balanz.core.domain.UpcomingPayment
import com.balanz.core.model.PlannedPayment
import com.balanz.core.ui.MoneyText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
fun UpcomingRoute(bottomPadding: Dp, onBack: () -> Unit, viewModel: UpcomingViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    state.edit?.let { PlannedDialog(it, state, viewModel) }
    UpcomingScreen(state, bottomPadding, onBack, viewModel::hide, viewModel::showHidden, viewModel::setReminders, viewModel::startNew, viewModel::startEdit, viewModel::markPaid)
}

@Composable
fun UpcomingScreen(
    state: UpcomingState,
    bottomPadding: Dp,
    onBack: () -> Unit = {},
    onHide: (UpcomingPayment) -> Unit = {},
    onShowHidden: () -> Unit = {},
    onReminders: (Boolean) -> Unit = {},
    onAdd: () -> Unit = {},
    onEdit: (PlannedPayment) -> Unit = {},
    onPaid: (UpcomingPayment) -> Unit = {},
) {
    var open by remember { mutableStateOf<UpcomingPayment?>(null) }
    open?.let { p -> UpcomingDialog(p, state.nameOf(p), onHide, onEdit, onPaid) { open = null } }
    SheetScaffold(header = { BalanzTopBar("Upcoming payments", onBack = onBack) }) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottomPadding + 68.dp)) {
                if (state.payments.isNotEmpty()) {
                    item(key = "summary") {
                        BalanzCard(contentPadding = PaddingValues(16.dp)) {
                            Text("Next ${UpcomingState.DAYS_AHEAD} days", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
                            MoneyText(state.soonCents, MaterialTheme.typography.displaySmall)
                            Text(
                                "${state.soonCount} ${if (state.soonCount == 1) "payment" else "payments"}, going by what you added or paid last time",
                                style = MaterialTheme.typography.bodySmall,
                                color = Balanz.colors.muted,
                            )
                        }
                    }
                    item(key = "title") { SectionTitle("Coming up") }
                    item(key = "list") {
                        BalanzCard(contentPadding = PaddingValues(0.dp)) {
                            state.payments.forEachIndexed { i, p ->
                                if (i > 0) RowDivider()
                                UpcomingRow(p, state) { open = p }
                            }
                        }
                    }
                } else if (!state.loading) {
                    item(key = "empty") {
                        EmptyState(
                            "Nothing coming up", "Rent, bills and subscriptions show up here once Balanz has seen them three months in a row. You can also add one yourself.",
                            icon = Icons.Outlined.EventRepeat, modifier = Modifier.padding(top = 32.dp),
                        )
                    }
                }
                if (!state.loading) {
                    item(key = "options") {
                        Spacer(Modifier.height(16.dp))
                        BalanzCard(contentPadding = PaddingValues(0.dp)) {
                            ToggleRow("Remind me the day before", state.reminders, onReminders, subtitle = "A notification at about 9 in the morning")
                            if (state.hiddenCount > 0) {
                                RowDivider()
                                ListRow("Show hidden payments", subtitle = "${state.hiddenCount} you said ${if (state.hiddenCount == 1) "is" else "are"} not monthly", onClick = onShowHidden)
                            }
                        }
                    }
                }
            }
            PrimaryButton("Add payment", onAdd, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = bottomPadding), icon = Icons.Rounded.Add)
        }
    }
}

private val dueDay = DateTimeFormatter.ofPattern("EEE d MMM")

internal fun dueText(due: LocalDate, today: LocalDate): String = when (val days = ChronoUnit.DAYS.between(today, due)) {
    0L -> "Due today"
    1L -> "Due tomorrow"
    -1L -> "Was due yesterday"
    else -> if (days < 0) "Was due ${-days} days ago" else "${due.format(dueDay)}, in $days days"
}

@Composable
internal fun UpcomingRow(p: UpcomingPayment, state: UpcomingState, onClick: () -> Unit) {
    val category = state.categories[p.categoryId]
    val tint = category?.let { parseHex(it.colorHex) } ?: Balanz.colors.primary
    ListRow(
        state.nameOf(p),
        subtitle = dueText(p.due, state.today),
        leading = { IconBadge(category?.let { BalanzIcons.category(it.iconKey) } ?: if (p.isCard) Icons.Outlined.CreditCard else Icons.Outlined.EventRepeat, tint = tint, container = tint.copy(alpha = 0.12f)) },
        trailing = {
            if (p.amountCents == 0L) Text("Check bill", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            else Column(horizontalAlignment = Alignment.End) {
                MoneyText(p.amountCents, MaterialTheme.typography.titleSmall, prefix = "")
                if (p.varies) Text("last time", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            }
        },
        onClick = onClick,
    )
}

private const val PAST_ROWS = 4
private val paidDay = DateTimeFormatter.ofPattern("d MMM yyyy")

@Composable
internal fun UpcomingDialog(p: UpcomingPayment, name: String, onHide: (UpcomingPayment) -> Unit, onEdit: (PlannedPayment) -> Unit, onPaid: (UpcomingPayment) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text(name) },
        text = {
            Column {
                if (p.past.isEmpty()) Text("No payment seen yet. It moves to the next month when the bank message arrives, or when you mark it as paid.", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
                else Text("Paid before", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                p.past.take(PAST_ROWS).forEach { t ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text(Instant.ofEpochMilli(t.occurredAt).atZone(ZoneId.systemDefault()).format(paidDay), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.ink)
                        Text(formatMoney(t.amountCents), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
        dismissButton = {
            val plan = p.plan
            if (plan == null) TextButton({ onHide(p); onDismiss() }) { Text("Not monthly", color = Balanz.colors.expense) }
            else Row {
                TextButton({ onEdit(plan); onDismiss() }) { Text("Edit") }
                TextButton({ onPaid(p); onDismiss() }) { Text("Mark as paid") }
            }
        },
    )
}
