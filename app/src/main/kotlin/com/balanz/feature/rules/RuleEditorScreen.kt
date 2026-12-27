package com.balanz.feature.rules

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SecondaryButton
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SegmentedToggle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.component.ToggleRow
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Category
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import com.balanz.core.rules.DraftReport
import com.balanz.core.rules.MatchPreview
import com.balanz.core.rules.TeachHelper
import com.balanz.core.ui.CategoryChip

@Composable
fun RuleEditorRoute(onDone: () -> Unit, viewModel: RuleEditorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) onDone() }

    RuleEditorScreen(
        state = state,
        categories = viewModel.categoriesFor(state.draft.direction, categories),
        actions = EditorActions(
            back = onDone,
            mode = viewModel::setMode,
            sample = viewModel::onSample,
            template = viewModel::onTemplate,
            name = viewModel::onName,
            sender = viewModel::onSender,
            direction = viewModel::onDirection,
            askTransfer = viewModel::onAskTransfer,
            autoConfirm = viewModel::onAutoConfirm,
            category = viewModel::onCategory,
            enabled = viewModel::onEnabled,
            tap = viewModel::tapAt,
            assign = viewModel::assign,
            clear = viewModel::clearSelection,
            test = viewModel::test,
            save = viewModel::save,
            delete = viewModel::askDelete,
        ),
    )

    when (val after = state.after) {
        is AfterSave.OfferReprocess -> AlertDialog(
            onDismissRequest = viewModel::finish,
            containerColor = Color.White,
            title = { Text("Check waiting messages?") },
            text = { Text("${after.waiting} unmatched ${if (after.waiting == 1) "message" else "messages"} from ${after.sender} can be run through the rules again.") },
            confirmButton = { TextButton(viewModel::reprocess) { Text("Check now") } },
            dismissButton = { TextButton(viewModel::finish) { Text("Not now") } },
        )
        AfterSave.Working -> AlertDialog(
            onDismissRequest = {},
            containerColor = Color.White,
            title = { Text("Checking messages") },
            text = { CircularProgressIndicator(color = Balanz.colors.primary) },
            confirmButton = {},
        )
        is AfterSave.Reprocessed -> AlertDialog(
            onDismissRequest = viewModel::finish,
            containerColor = Color.White,
            title = { Text("Done") },
            text = { Text("${after.recorded} of ${after.waiting} waiting messages matched a rule.") },
            confirmButton = { TextButton(viewModel::finish) { Text("OK") } },
        )
        null -> Unit
    }
    if (state.confirmDelete) {
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            containerColor = Color.White,
            title = { Text("Delete this rule?") },
            text = { Text("Transactions it already recorded stay. New messages it would have caught will wait as unmatched.") },
            confirmButton = { TextButton(viewModel::delete) { Text("Delete", color = Balanz.colors.expense) } },
            dismissButton = { TextButton(viewModel::cancelDelete) { Text("Cancel") } },
        )
    }
}

class EditorActions(
    val back: () -> Unit = {},
    val mode: (EditorMode) -> Unit = {},
    val sample: (String) -> Unit = {},
    val template: (String) -> Unit = {},
    val name: (String) -> Unit = {},
    val sender: (String) -> Unit = {},
    val direction: (Direction) -> Unit = {},
    val askTransfer: (Boolean) -> Unit = {},
    val autoConfirm: (Boolean) -> Unit = {},
    val category: (Long?) -> Unit = {},
    val enabled: (Boolean) -> Unit = {},
    val tap: (Int) -> Unit = {},
    val assign: (String) -> Unit = {},
    val clear: () -> Unit = {},
    val test: () -> Unit = {},
    val save: () -> Unit = {},
    val delete: () -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleEditorScreen(state: EditorState, categories: List<Category>, actions: EditorActions) {
    val d = state.draft
    SheetScaffold(
        header = {
            BalanzTopBar(
                if (state.isNew) "New rule" else "Edit rule",
                onBack = actions.back,
                actions = { if (!state.isNew) CircleIconButton(Icons.Outlined.DeleteOutline, "Delete rule", actions.delete, tint = Balanz.colors.expense) },
            )
        },
    ) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                SegmentedToggle(listOf("Teach", "Template"), d.mode.ordinal, { actions.mode(EditorMode.entries[it]) })
                Spacer(Modifier.height(14.dp))

                if (d.mode == EditorMode.TEACH) {
                    BalanzTextField(d.sample, actions.sample, "Sample SMS", placeholder = "Paste a message from your bank", singleLine = false, minLines = 3)
                    if (d.text.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        BalanzCard(contentPadding = PaddingValues(14.dp)) {
                            Text(
                                if (d.selection == null) "Tap a word to select it, tap another to stretch the selection" else "What is the selected part?",
                                style = MaterialTheme.typography.bodySmall,
                                color = Balanz.colors.muted,
                            )
                            Spacer(Modifier.height(10.dp))
                            SampleText(d, actions.tap)
                            Spacer(Modifier.height(12.dp))
                            if (d.selection != null) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TOKEN_ORDER.forEach { token -> SoftChip(tokenLabel(token), { actions.assign(token) }, accent = tokenColor(token)) }
                                    SoftChip("Clear", actions.clear, icon = Icons.Rounded.Close, accent = Balanz.colors.inkSecondary)
                                }
                            } else {
                                Legend(d.marks)
                            }
                        }
                    }
                } else {
                    BalanzTextField(
                        d.template, actions.template, "Template",
                        singleLine = false, minLines = 3,
                        supporting = "Use {amount}, {balance}, {account}, {merchant} and {*} for text that changes",
                    )
                    Spacer(Modifier.height(12.dp))
                    BalanzTextField(d.sample, actions.sample, "Sample SMS to check against", placeholder = "Optional", singleLine = false, minLines = 2)
                }

                Problems(d, state.showErrors)

                SectionTitle("Rule")
                BalanzCard(contentPadding = PaddingValues(14.dp)) {
                    BalanzTextField(d.name, actions.name, "Name", placeholder = d.defaultName)
                    Spacer(Modifier.height(14.dp))
                    Text("Sender", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                    if (state.senders.isEmpty()) {
                        Text("Add an account with an SMS sender first", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.expense)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.senders.forEach { s -> SoftChip(s, { actions.sender(s) }, selected = s.equals(d.sender, ignoreCase = true)) }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    SegmentedToggle(listOf("Money out", "Money in", "Ignore"), d.direction.ordinal, { actions.direction(Direction.entries[it]) })
                    if (d.direction == Direction.IGNORE) {
                        Text(
                            "Matching messages are skipped and never stored.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Balanz.colors.muted,
                            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                        )
                    }
                }

                if (d.direction != Direction.IGNORE) {
                    SectionTitle("When it matches")
                    BalanzCard(contentPadding = PaddingValues(0.dp)) {
                        ToggleRow(
                            "Ask if it's a transfer", d.askTransfer, actions.askTransfer,
                            subtitle = if (d.direction == Direction.OUT) "Expense or transfer?" else "Income or transfer?",
                        )
                        RowDivider()
                        Column(Modifier.padding(14.dp)) {
                            Text("Default category", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp), color = Balanz.colors.ink)
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SoftChip("None", { actions.category(null) }, selected = d.defaultCategoryId == null, accent = Balanz.colors.inkSecondary)
                                categories.forEach { c -> CategoryChip(c, { actions.category(c.id) }, selected = c.id == d.defaultCategoryId) }
                            }
                        }
                        RowDivider()
                        ToggleRow(
                            "Auto-confirm", d.autoConfirm, actions.autoConfirm,
                            subtitle = when {
                                d.packId != null -> "Save straight to history with the default category"
                                state.confirmedCount >= SmsRule.TRUST_AFTER -> "Save straight to history with the default category"
                                else -> "Starts once you confirm ${SmsRule.TRUST_AFTER} of its payments (${state.confirmedCount} so far). Until then they wait in the inbox"
                            },
                        )
                    }
                    if (d.warnings.isNotEmpty()) {
                        Notice(Icons.Rounded.WarningAmber, "Ask if it's a transfer keeps these waiting in the inbox, so Auto-confirm has no effect", Balanz.colors.warning)
                    }
                }

                Spacer(Modifier.height(12.dp))
                BalanzCard(contentPadding = PaddingValues(0.dp)) {
                    ToggleRow("Rule is on", d.isEnabled, actions.enabled)
                }

                SectionTitle("Test")
                TestCard(state, d, actions.test)
                Spacer(Modifier.height(16.dp))
            }
            if (state.askedDate) {
                Text(
                    "${d.fixedDate.orEmpty()} is different in every message, so this rule would only read this one. Tap it above and choose ${tokenLabel("*")}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.warning,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                )
            }
            PrimaryButton(if (state.askedDate) "Save anyway" else "Save rule", actions.save, enabled = !state.loading && !state.saving, modifier = Modifier.padding(16.dp).navigationBarsPadding())
        }
    }
}

// taps are mapped back to a character offset so words and suggestions can be picked on the text itself
@Composable
private fun SampleText(d: RuleDraft, onTap: (Int) -> Unit) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val selection = d.selection
    val markColors = TOKEN_ORDER.associateWith { tokenColor(it) }
    val suggestionBg = Balanz.colors.primaryContainer
    val ink = Balanz.colors.ink
    val text = buildAnnotatedString {
        append(d.text)
        d.suggestions.filter { s -> d.marks.none { it.range.first <= s.last && s.first <= it.range.last } }.forEach {
            addStyle(SpanStyle(background = suggestionBg, textDecoration = TextDecoration.Underline), it.first, it.last + 1)
        }
        d.marks.forEach {
            addStyle(SpanStyle(background = markColors.getValue(it.token), color = Color.White), it.range.first, it.range.last + 1)
        }
        if (selection != null) addStyle(SpanStyle(background = ink, color = Color.White), selection.first, selection.last + 1)
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp),
        color = ink,
        onTextLayout = { layout = it },
        modifier = Modifier.fillMaxWidth().pointerInput(d.text) {
            detectTapGestures { pos -> layout?.let { onTap(it.getOffsetForPosition(pos)) } }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(marks: List<TeachHelper.Mark>) {
    if (marks.isEmpty()) {
        Text("Underlined parts look like amounts or account numbers.", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        marks.map { it.token }.distinct().sortedBy { TOKEN_ORDER.indexOf(it) }.forEach { StatusPill(tokenLabel(it), tokenColor(it)) }
    }
}

@Composable
private fun Problems(d: RuleDraft, showErrors: Boolean) {
    val issues = d.issues
    if (issues.isEmpty() && !(showErrors && d.sender.isBlank())) return
    Spacer(Modifier.height(10.dp))
    val color = if (showErrors) Balanz.colors.expense else Balanz.colors.inkSecondary
    issues.forEach { Notice(Icons.Rounded.ErrorOutline, it.message(), color) }
    if (showErrors && d.sender.isBlank()) Notice(Icons.Rounded.ErrorOutline, "Pick the sender this rule is for", color)
}

@Composable
private fun Notice(icon: ImageVector, text: String, color: Color) {
    Row(Modifier.padding(start = 4.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = color, modifier = Modifier.padding(top = 1.dp).size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun TestCard(state: EditorState, d: RuleDraft, onTest: () -> Unit) {
    val report = state.report
    BalanzCard(contentPadding = PaddingValues(14.dp)) {
        if (report == null) {
            Text(
                "Run this rule on the past messages from ${d.sender.ifBlank { "the sender" }} to see what it would catch.",
                style = MaterialTheme.typography.bodyMedium,
                color = Balanz.colors.inkSecondary,
            )
        } else {
            ReportSummary(report, d.sender)
        }
        Spacer(Modifier.height(12.dp))
        if (state.testing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Balanz.colors.primary, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Reading past messages", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted)
            }
        } else {
            SecondaryButton(if (report == null) "Test on past SMS" else "Test again", onTest, enabled = d.template.isNotBlank() && d.sender.isNotBlank())
        }
    }
}

@Composable
private fun ReportSummary(report: DraftReport, sender: String) {
    Text(
        "Matches ${report.matches.size} of ${report.checked} messages from $sender",
        style = MaterialTheme.typography.titleSmall,
        color = Balanz.colors.ink,
    )
    Spacer(Modifier.height(6.dp))
    if (report.conflicts > 0) {
        StatusPill("${report.conflicts} also caught by another rule", Balanz.colors.warning, icon = Icons.Rounded.WarningAmber)
    } else {
        StatusPill("No conflicts", Balanz.colors.income)
    }
    report.matches.take(4).forEach { Spacer(Modifier.height(10.dp)); Preview(it) }
    if (report.checked == 0) {
        Spacer(Modifier.height(6.dp))
        Text("No past messages were found. Allow SMS access to test against your inbox.", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Preview(p: MatchPreview) {
    Column(Modifier.fillMaxWidth().background(Balanz.colors.surfaceMuted, RoundedCornerShape(12.dp)).padding(10.dp)) {
        Text(p.text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Default), color = Balanz.colors.inkSecondary, maxLines = 2)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            p.amountCents?.let { StatusPill("Amount ${formatMoney(it, alwaysShowCents = true)}", tokenColor("amount")) }
            p.balanceCents?.let { StatusPill("Balance ${formatMoney(it, alwaysShowCents = true)}", tokenColor("balance")) }
            p.accountDigits?.takeIf { it.isNotEmpty() }?.let { StatusPill("Account $it", tokenColor("account")) }
            p.merchant?.takeIf { it.isNotEmpty() }?.let { StatusPill(it, tokenColor("merchant")) }
        }
    }
}
