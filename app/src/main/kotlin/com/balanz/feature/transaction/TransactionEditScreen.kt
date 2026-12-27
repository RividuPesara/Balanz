package com.balanz.feature.transaction

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CallSplit
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SegmentedToggle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.TxnSource
import com.balanz.core.ui.CategoryChip
import com.balanz.core.ui.RepeatNotice
import com.balanz.core.ui.TransferPickerDialog
import com.balanz.core.ui.formatWhen
import com.balanz.core.ui.label
import com.balanz.core.ui.repeatText
import com.balanz.core.ui.windowText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun TransactionEditRoute(onDone: () -> Unit, viewModel: TransactionEditViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) onDone() }
    TransactionEditScreen(
        state,
        TxnActions(
            back = onDone,
            amount = viewModel::onAmount,
            flow = viewModel::onFlow,
            account = viewModel::onAccount,
            toAccount = viewModel::onToAccount,
            category = viewModel::onCategory,
            date = viewModel::onDate,
            note = viewModel::onNote,
            goal = viewModel::onGoal,
            tag = viewModel::onTag,
            newTag = viewModel::onNewTag,
            addTag = viewModel::addTag,
            save = viewModel::save,
            delete = viewModel::askDelete,
            link = viewModel::startLink,
            unlink = viewModel::unlink,
            split = viewModel::askSplit,
            refund = viewModel::onRefund,
            remove = viewModel::delete,
            keepBoth = viewModel::keepBoth,
        ),
    )
    if (state.askRepeat) {
        AlertDialog(
            onDismissRequest = viewModel::cancelRepeat,
            containerColor = Color.White,
            title = { Text("Is this the same payment?") },
            text = { Text(repeatText(state.repeatOf) + ". Keep both only if you paid twice.") },
            confirmButton = { TextButton(viewModel::keepBoth) { Text("Keep both") } },
            dismissButton = { TextButton(viewModel::delete) { Text("Remove this one", color = Balanz.colors.expense) } },
        )
    }
    state.pick?.let { p ->
        TransferPickerDialog(p, state.accounts, viewModel::pickLinkAccount, viewModel::link, null, viewModel::cancelLink)
    }
    state.original?.takeIf { state.splitting }?.let { txn -> SplitDialog(txn.amountCents, viewModel::split, viewModel::cancelSplit) }
    if (state.confirmDelete) {
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            containerColor = Color.White,
            title = { Text("Delete this transaction?") },
            text = { Text("It's removed from history and budgets. An SMS that arrives again won't bring it back.") },
            confirmButton = { TextButton(viewModel::delete) { Text("Delete", color = Balanz.colors.expense) } },
            dismissButton = { TextButton(viewModel::cancelDelete) { Text("Cancel") } },
        )
    }
}

class TxnActions(
    val back: () -> Unit = {},
    val amount: (String) -> Unit = {},
    val flow: (MoneyFlow) -> Unit = {},
    val account: (Long?) -> Unit = {},
    val toAccount: (Long?) -> Unit = {},
    val category: (Long?) -> Unit = {},
    val date: (LocalDate) -> Unit = {},
    val note: (String) -> Unit = {},
    val goal: (Long?) -> Unit = {},
    val tag: (Long) -> Unit = {},
    val newTag: (String) -> Unit = {},
    val addTag: () -> Unit = {},
    val save: () -> Unit = {},
    val delete: () -> Unit = {},
    val link: () -> Unit = {},
    val unlink: () -> Unit = {},
    val split: () -> Unit = {},
    val refund: () -> Unit = {},
    val remove: () -> Unit = {},
    val keepBoth: () -> Unit = {},
)

private val dateFormat = DateTimeFormatter.ofPattern("EEE d MMMM yyyy")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionEditScreen(state: TxnEditState, actions: TxnActions) {
    val d = state.draft
    var pickDate by remember { mutableStateOf(false) }
    SheetScaffold(
        header = {
            BalanzTopBar(
                if (state.isNew) "Add transaction" else "Transaction",
                onBack = actions.back,
                actions = { if (!state.isNew) CircleIconButton(Icons.Outlined.DeleteOutline, "Delete", actions.delete, tint = Balanz.colors.expense) },
            )
        },
    ) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                if (state.original?.isUnansweredRepeat == true) {
                    RepeatNotice(repeatText(state.repeatOf), actions.remove, actions.keepBoth)
                    Spacer(Modifier.height(14.dp))
                }
                SegmentedToggle(listOf("Money out", "Money in", "Transfer"), d.flow.ordinal, { actions.flow(MoneyFlow.entries[it]) })
                Spacer(Modifier.height(14.dp))
                BalanzTextField(
                    d.amount, actions.amount, "Amount",
                    prefix = "LKR ",
                    keyboardType = KeyboardType.Decimal,
                    isError = state.showErrors && d.amountError != null,
                    supporting = d.amountError.takeIf { state.showErrors },
                )
                if (state.canSplit) {
                    Spacer(Modifier.height(8.dp))
                    SoftChip("Split this amount", actions.split, icon = Icons.Outlined.CallSplit, accent = Balanz.colors.inkSecondary)
                }
                Spacer(Modifier.height(14.dp))
                Text("Date", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                SoftChip(d.date.format(dateFormat), { pickDate = true }, icon = Icons.Outlined.CalendarMonth, accent = Balanz.colors.ink)

                val pickBoth = state.isNew && d.flow == MoneyFlow.TRANSFER
                SectionTitle(if (pickBoth) "From account" else "Account")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftChip("None", { actions.account(null) }, selected = d.accountId == null, accent = Balanz.colors.inkSecondary)
                    state.accounts.forEach { a ->
                        SoftChip(a.name, { actions.account(a.id) }, icon = BalanzIcons.account(a.iconKey), selected = a.id == d.accountId)
                    }
                }
                if (pickBoth) {
                    SectionTitle("To account")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftChip("Not tracked", { actions.toAccount(null) }, selected = d.toAccountId == null, accent = Balanz.colors.inkSecondary)
                        state.accounts.filter { it.id != d.accountId }.forEach { a ->
                            SoftChip(a.name, { actions.toAccount(a.id) }, icon = BalanzIcons.account(a.iconKey), selected = a.id == d.toAccountId)
                        }
                    }
                }

                if (!state.isNew && d.flow == MoneyFlow.TRANSFER) {
                    SectionTitle("Other side")
                    val other = state.linked
                    if (other != null) {
                        val name = state.accounts.firstOrNull { it.id == other.accountId }?.name ?: "Another account"
                        Row(
                            Modifier.fillMaxWidth().background(Balanz.colors.surfaceMuted, RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                                Text("LKR ${formatMoney(other.amountCents)} · ${formatWhen(other.occurredAt)}", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                            }
                            SoftChip("Unlink", actions.unlink, accent = Balanz.colors.inkSecondary)
                        }
                    } else if (state.original?.isUnansweredRepeat != true) {
                        Text("Not linked to the other account yet.", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
                        SoftChip("Link the other side", actions.link, icon = Icons.Rounded.SwapHoriz, selected = true)
                    }
                }

                if (d.flow != MoneyFlow.TRANSFER) {
                    SectionTitle("Category")
                    if (d.flow == MoneyFlow.IN) {
                        SoftChip("Money back for something you bought", actions.refund, icon = Icons.AutoMirrored.Rounded.Undo, selected = d.refund, accent = Balanz.colors.inkSecondary)
                        Spacer(Modifier.height(10.dp))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.categories.forEach { c -> CategoryChip(c, { actions.category(c.id) }, selected = c.id == d.categoryId) }
                    }
                } else {
                    Text(
                        "Transfers move money between your own accounts and stay out of spending and income.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Balanz.colors.muted,
                        modifier = Modifier.padding(start = 4.dp, top = 14.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))
                BalanzTextField(d.note, actions.note, "Note", placeholder = "Optional")

                SectionTitle("Tags")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.tags.forEach { t -> SoftChip(t.name, { actions.tag(t.id) }, icon = Icons.Outlined.Sell, selected = t.id in d.tagIds) }
                }
                Spacer(Modifier.height(if (state.tags.isEmpty()) 0.dp else 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BalanzTextField(d.newTag, actions.newTag, "New tag", modifier = Modifier.weight(1f), placeholder = "Trip, Gift, Work")
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(Icons.Rounded.Add, "Add tag", actions.addTag, container = Balanz.colors.primaryContainer, tint = Balanz.colors.primary)
                }

                if (state.goals.isNotEmpty() && d.flow != MoneyFlow.IN) {
                    SectionTitle("Send to a goal")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.goals.forEach { g -> SoftChip(g.name, { actions.goal(g.id) }, icon = Icons.Outlined.Savings, selected = g.id == d.goalId) }
                    }
                    Text(
                        "The amount counts towards the goal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Balanz.colors.muted,
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                    )
                }

                state.original?.takeIf { it.source != TxnSource.MANUAL }?.let { txn ->
                    SectionTitle("From your bank")
                    BalanzCard(contentPadding = PaddingValues(14.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(txn.type.label(), Balanz.colors.inkSecondary)
                            state.ruleName?.let { StatusPill("Rule: $it", Balanz.colors.primary) }
                            txn.merchant?.let { StatusPill(it, Balanz.colors.inkSecondary) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Received ${formatWhen(txn.occurredAt)}", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                        txn.windowText()?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted) }
                        txn.rawSms?.let { raw ->
                            Spacer(Modifier.height(10.dp))
                            Text(
                                raw,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Balanz.colors.inkSecondary,
                                modifier = Modifier.fillMaxWidth().background(Balanz.colors.surfaceMuted, RoundedCornerShape(14.dp)).padding(12.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            if (state.needsCategory) {
                Text(
                    "Pick a category to finish reviewing, or leave it in the inbox for later.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.warning,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                )
            }
            PrimaryButton(if (state.isNew) "Add" else if (state.needsCategory) "Leave it for later" else "Save", actions.save, enabled = !state.loading && !state.saving, modifier = Modifier.padding(16.dp).navigationBarsPadding())
        }
    }

    if (pickDate) DateDialog(d.date, state.today, { actions.date(it); pickDate = false }, { pickDate = false })
}

@Composable
private fun SplitDialog(totalCents: Long, onSplit: (Long) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val part = text.toCentsOrNull()?.takeIf { it in 1 until totalCents }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Split this amount") },
        text = {
            Column {
                Text(
                    "Take part of LKR ${formatMoney(totalCents)} out so each part can be filed or linked on its own.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.inkSecondary,
                )
                Spacer(Modifier.height(12.dp))
                BalanzTextField(
                    text, { text = it }, "Amount to take out",
                    prefix = "LKR ",
                    keyboardType = KeyboardType.Decimal,
                    supporting = part?.let { "LKR ${formatMoney(totalCents - it)} stays here" },
                    isError = text.isNotBlank() && part == null,
                )
            }
        },
        confirmButton = { TextButton({ part?.let(onSplit) }, enabled = part != null) { Text("Split") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

// the material picker works in utc midnight so the date is converted at the edges
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(current: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = current.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(today)
                override fun isSelectableYear(year: Int) = year <= today.year
            }
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({ picker.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss() }) { Text("OK") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    ) { DatePicker(picker) }
}
