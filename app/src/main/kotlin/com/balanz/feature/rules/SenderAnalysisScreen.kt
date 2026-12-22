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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Direction
import com.balanz.core.rules.MinedType

@Composable
fun SenderAnalysisRoute(onBack: () -> Unit, onTeach: (String, String) -> Unit, viewModel: SenderAnalysisViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SenderAnalysisScreen(state, AnalysisActions(onBack, viewModel::toggle, viewModel::setDirection, viewModel::create, { onTeach(state.sender, it) }))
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
    val teach: (String) -> Unit = {},
)

@Composable
fun SenderAnalysisScreen(state: AnalysisState, actions: AnalysisActions) {
    SheetScaffold(header = { BalanzTopBar("Messages from ${state.sender}", onBack = actions.back) }) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(
                        when {
                            state.loading -> "Reading your messages…"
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
                itemsIndexed(state.rows, key = { i, r -> "$i${r.type.template}" }) { i, row -> TypeCard(row, { actions.toggle(i) }, { actions.direction(i, it) }, actions.teach) }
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

private fun MinedType.Problem.message(): String = when (this) {
    MinedType.Problem.MANY_AMOUNTS -> "Has more than one amount, so it's safer to teach it by hand."
    MinedType.Problem.UNSAFE -> "The wording changes too much to read safely. Teach it by hand."
    MinedType.Problem.OVERLAPS -> "Would also read another kind of message. Teach it by hand."
}

@Composable
private fun TypeCard(row: TypeRow, onToggle: () -> Unit, onDirection: (Direction) -> Unit, onTeach: (String) -> Unit) {
    val t = row.type
    BalanzCard(contentPadding = PaddingValues(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(row.selected && row.usable, { onToggle() }, enabled = row.usable)
            Column(Modifier.weight(1f)) {
                Text(t.name, style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink, maxLines = 1)
                Text(if (t.count == 1) "Seen once" else "${t.count} messages", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            }
        }
        Column(Modifier.padding(start = 8.dp)) {
            Text(
                highlighted(t.template),
                style = MaterialTheme.typography.bodyMedium,
                color = Balanz.colors.inkSecondary,
                modifier = Modifier.fillMaxWidth().background(Balanz.colors.surfaceMuted, RoundedCornerShape(14.dp)).padding(12.dp),
            )
            Spacer(Modifier.height(10.dp))
            val problem = t.problem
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
                    Text(problem.message(), style = MaterialTheme.typography.bodySmall, color = Balanz.colors.inkSecondary, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                SoftChip("Teach by hand", { onTeach(t.sample) }, icon = Icons.Rounded.School, selected = true)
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
