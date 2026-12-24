package com.balanz.feature.rules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Direction
import com.balanz.core.rules.MinedType

// setup opens this by itself after a bank is added, so it names the bank and quietly closes when there is nothing to learn
@Composable
fun SenderAnalysisRoute(
    onBack: () -> Unit,
    onTeach: ((String, String) -> Unit)?,
    setup: Boolean = false,
    sender: String? = null,
    viewModel: SenderAnalysisViewModel = hiltViewModel(key = sender?.let { "analyse-$it" }),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(sender) { sender?.let(viewModel::start) }
    LaunchedEffect(state.loading, state.rows.isEmpty()) { if (setup && !state.loading && state.rows.isEmpty()) onBack() }
    SenderAnalysisScreen(
        state,
        AnalysisActions(
            onBack, viewModel::toggle, viewModel::setDirection, viewModel::create, onTeach?.let { t -> { t(state.sender, it) } },
            viewModel::rename, viewModel::editTemplate, viewModel::resetTemplate,
        ),
        setup,
    )
    state.result?.let { msg ->
        AlertDialog(
            onDismissRequest = onBack,
            containerColor = Color.White,
            title = { Text("Rules added") },
            text = { Text("$msg New rules keep payments waiting in the inbox until you confirm three from each.") },
            confirmButton = { TextButton(onBack) { Text("Done") } },
        )
    }
}

class AnalysisActions(
    val back: () -> Unit = {},
    val toggle: (Int) -> Unit = {},
    val direction: (Int, Direction) -> Unit = { _, _ -> },
    val create: () -> Unit = {},
    val teach: ((String) -> Unit)? = {},
    val rename: (Int, String) -> Unit = { _, _ -> },
    val editTemplate: (Int, String) -> Unit = { _, _ -> },
    val resetTemplate: (Int) -> Unit = {},
)

@Composable
fun SenderAnalysisScreen(state: AnalysisState, actions: AnalysisActions, setup: Boolean = false) {
    var showOthers by rememberSaveable { mutableStateOf(false) }
    SheetScaffold(
        header = {
            BalanzTopBar(
                if (setup) "Set up ${state.sender}" else "Messages from ${state.sender}",
                onBack = actions.back,
                actions = { if (setup) TextButton(actions.back) { Text("Skip") } },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(
                        when {
                            state.loading -> "Reading your messages…"
                            setup && state.payments.isEmpty() -> "Balanz can already read the payments from ${state.sender}. Its other messages are listed below."
                            setup -> "We found ${state.payments.size} more ${if (state.payments.size == 1) "kind" else "kinds"} of payment message from ${state.sender}. Tick the ones Balanz should read and fix anything that looks wrong. You can change them later in Rules."
                            state.rows.isEmpty() -> "Read ${state.read} messages. Your rules already cover all of them."
                            else -> "Read ${state.read} messages. ${state.covered} already fit your rules. The rest look like ${state.rows.size} kinds of message. Values that change, like amounts and dates, are left open."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Balanz.colors.muted,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                if (!state.loading && state.rows.isEmpty()) {
                    item { EmptyState("Nothing new to learn", "Every message from ${state.sender} is already read by a rule.", icon = Icons.Outlined.AutoAwesome) }
                }
                val card: @Composable (Int) -> Unit = { i ->
                    TypeCard(state.rows[i], { actions.toggle(i) }, { actions.direction(i, it) }, actions.teach, { actions.rename(i, it) }, { actions.editTemplate(i, it) }, { actions.resetTemplate(i) })
                }
                items(state.payments, key = { it }) { card(it) }
                if (state.others.isNotEmpty()) {
                    item(key = "others") { OthersRow(state.others.size, showOthers) { showOthers = !showOthers } }
                    if (showOthers) items(state.others, key = { it }) { card(it) }
                }
            }
            if (state.rows.any { it.usable }) {
                val n = state.chosen.size
                PrimaryButton(
                    if (n == 0) "Pick at least one" else "Add ${if (n == 1) "1 rule" else "$n rules"}",
                    actions.create,
                    enabled = n > 0 && !state.saving,
                    modifier = Modifier.padding(16.dp).navigationBarsPadding(),
                )
            }
        }
    }
}

// setup has no teach screen yet, so there it points to where one can be found later
private fun MinedType.Problem.message(canTeach: Boolean): String {
    val how = if (canTeach) "Teach it by hand." else "You can teach it later from the inbox."
    return when (this) {
        MinedType.Problem.MANY_AMOUNTS -> "Has more than one amount, so Balanz can't tell which to use. $how"
        MinedType.Problem.UNSAFE -> "The wording changes too much to read safely. $how"
        MinedType.Problem.OVERLAPS -> "Would also read another kind of message. $how"
    }
}

@Composable
private fun OthersRow(count: Int, showing: Boolean, onToggle: () -> Unit) {
    BalanzCard(contentPadding = PaddingValues(0.dp)) {
        ListRow(
            if (count == 1) "1 kind that isn't a payment" else "$count kinds that aren't payments",
            subtitle = "Adverts and notices. The ticked ones are ignored from now on",
            trailing = { Icon(if (showing) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (showing) "Hide" else "Show", tint = Balanz.colors.inkSecondary) },
            onClick = onToggle,
        )
    }
}

@Composable
private fun TypeCard(
    row: TypeRow,
    onToggle: () -> Unit,
    onDirection: (Direction) -> Unit,
    onTeach: ((String) -> Unit)?,
    onRename: (String) -> Unit,
    onTemplate: (String) -> Unit,
    onReset: () -> Unit,
) {
    val t = row.type
    var editing by rememberSaveable { mutableStateOf(false) }
    BalanzCard(contentPadding = PaddingValues(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(row.selected && row.usable, { onToggle() }, enabled = row.usable)
            Column(Modifier.weight(1f)) {
                Text(row.name.ifBlank { t.name }, style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink, maxLines = 1)
                Text(if (t.count == 1) "Seen once" else "${t.count} messages", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            }
            TextButton({ editing = !editing }) {
                Icon(if (editing) Icons.Rounded.Check else Icons.Rounded.Edit, null, Modifier.padding(end = 6.dp).size(18.dp))
                Text(if (editing) "Done" else "Edit")
            }
        }
        Column(Modifier.padding(start = 8.dp)) {
            if (editing) {
                BalanzTextField(row.name, onRename, "Name")
                Spacer(Modifier.height(10.dp))
                BalanzTextField(
                    row.template,
                    onTemplate,
                    "Wording",
                    singleLine = false,
                    minLines = 3,
                    isError = row.edited && !row.usable,
                    supporting = when {
                        !row.edited -> "Keep {amount} where the amount goes. {balance}, {account} and {merchant} are optional, {*} skips words."
                        row.issue != null -> row.issue.message()
                        row.reads == 0 -> "Doesn't read any of these messages any more"
                        else -> "Reads ${row.reads} of ${t.count} ${if (t.count == 1) "message" else "messages"}"
                    },
                )
                if (row.edited) TextButton(onReset, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Undo changes") }
            } else {
                Text(
                    highlighted(row.template),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.inkSecondary,
                    modifier = Modifier.fillMaxWidth().background(Balanz.colors.surfaceMuted, RoundedCornerShape(14.dp)).padding(12.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            val problem = t.problem.takeIf { !row.edited }
            if (problem == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Direction.entries.forEach { d -> SoftChip(d.label(), { onDirection(d) }, icon = d.icon(), selected = row.direction == d) }
                }
                val hint = when {
                    row.missingAmount -> "No amount was found in this message, so it can only be ignored."
                    !t.directionClear && !row.selected -> "The wording points both ways. Pick which way the money went."
                    else -> null
                }
                if (hint != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = Balanz.colors.inkSecondary)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, null, tint = Balanz.colors.warning, modifier = Modifier.padding(end = 6.dp))
                    Text(problem.message(onTeach != null), style = MaterialTheme.typography.bodySmall, color = Balanz.colors.inkSecondary, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                onTeach?.let { teach -> SoftChip("Teach by hand", { teach(t.sample) }, icon = Icons.Rounded.School, selected = true) }
            }
        }
    }
}

private val TOKEN = Regex("""\{(amount|balance|account|merchant|\*)\}""")

@Composable
private fun highlighted(template: String) = buildAnnotatedString {
    var last = 0
    val accent = Balanz.colors.primary
    TOKEN.findAll(template).forEach { m ->
        append(template.substring(last, m.range.first))
        withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold, background = Balanz.colors.primaryContainer)) {
            append(" ${tokenLabel(m.groupValues[1])} ")
        }
        last = m.range.last + 1
    }
    append(template.substring(last))
}
