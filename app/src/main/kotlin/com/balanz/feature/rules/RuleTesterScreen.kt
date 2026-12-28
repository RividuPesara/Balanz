package com.balanz.feature.rules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SecondaryButton
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.component.StatTile
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.rules.LibraryReport
import com.balanz.core.rules.RuleResult

@Composable
fun RuleTesterRoute(onBack: () -> Unit, onTeach: (sender: String, body: String) -> Unit, viewModel: RuleTesterViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RuleTesterScreen(state, onBack, viewModel::onSender, viewModel::onBody, viewModel::runLibrary) { onTeach(state.sender, state.body) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleTesterScreen(
    state: TesterState,
    onBack: () -> Unit,
    onSender: (String) -> Unit,
    onBody: (String) -> Unit,
    onRunLibrary: () -> Unit,
    onTeach: () -> Unit,
) {
    SheetScaffold(header = { BalanzTopBar("Rule tester", onBack = onBack) }) {
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp),
        ) {
            if (state.senders.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.senders.forEach { s -> SoftChip(s, { onSender(s) }, selected = s.equals(state.sender, ignoreCase = true)) }
                }
                Spacer(Modifier.height(12.dp))
            }
            BalanzTextField(state.body, onBody, "SMS text", placeholder = "Paste any message to see which rule catches it", singleLine = false, minLines = 3)
            state.result?.let {
                Spacer(Modifier.height(12.dp))
                ResultCard(it, onTeach)
            }

            SectionTitle("All rules on past SMS")
            BalanzCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    "Runs every rule over the messages from your account senders, the same way new SMS are handled.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.inkSecondary,
                )
                Spacer(Modifier.height(12.dp))
                if (state.running) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Balanz.colors.primary, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Reading past messages", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted)
                    }
                } else {
                    SecondaryButton(if (state.library == null) "Run on past SMS" else "Run again", onRunLibrary)
                }
            }
            state.library?.let { LibraryResult(it) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultCard(result: RuleResult, onTeach: () -> Unit) {
    BalanzCard(contentPadding = PaddingValues(14.dp)) {
        when (result) {
            is RuleResult.Matched -> {
                val tint = result.rule.direction.tint()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(result.rule.direction.icon(), tint = tint, container = tint.copy(alpha = 0.12f))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(result.rule.name, style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                        Text("Caught by this rule", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                    }
                    StatusPill(result.rule.direction.label(), tint)
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    result.amountCents?.let { StatusPill("Amount ${formatMoney(it, alwaysShowCents = true)}", tokenColor("amount")) }
                    result.balanceCents?.let { StatusPill("Balance ${formatMoney(it, alwaysShowCents = true)}", tokenColor("balance")) }
                    result.accountDigits?.takeIf { it.isNotEmpty() }?.let { StatusPill("Account $it", tokenColor("account")) }
                    result.merchant?.takeIf { it.isNotEmpty() }?.let { StatusPill(it, tokenColor("merchant")) }
                }
            }
            RuleResult.Ignored -> Outcome(Icons.Rounded.Block, "Ignored", "A rule set to Ignore matches it, so it's skipped.")
            RuleResult.Blocked -> Outcome(Icons.Rounded.Block, "Blocked", "It has a security code or a block list word, so it's dropped and never stored.")
            is RuleResult.NoMatch -> {
                Outcome(Icons.Rounded.HelpOutline, "No rule matches", "It would wait in the inbox as an unmatched message.")
                Spacer(Modifier.height(12.dp))
                SecondaryButton("Teach a rule from it", onTeach, icon = Icons.Rounded.School)
            }
        }
    }
}

@Composable
private fun Outcome(icon: ImageVector, title: String, body: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
            Text(body, style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp), color = Balanz.colors.muted)
        }
    }
}

@Composable
private fun LibraryResult(report: LibraryReport) {
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile("Messages", "${report.checked}", Modifier.weight(1f), caption = "${report.blocked} blocked", container = Balanz.colors.tileSky)
        StatTile("Unmatched", "${report.unmatched}", Modifier.weight(1f), caption = "${report.overlaps} match two rules", container = Balanz.colors.tilePeach)
    }
    if (report.perRule.isNotEmpty()) {
        SectionTitle("Per rule")
        BalanzCard(contentPadding = PaddingValues(0.dp)) {
            report.perRule.sortedWith(compareBy({ it.rule.sender.uppercase() }, { it.rule.priority })).forEachIndexed { i, c ->
                if (i > 0) RowDivider()
                ListRow(
                    c.rule.name,
                    subtitle = c.rule.sender + if (!c.rule.isEnabled) " · off" else "",
                    trailing = {
                        Text(
                            "${c.matches}",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (c.matches == 0) Balanz.colors.muted else Balanz.colors.ink,
                        )
                    },
                )
            }
        }
    }
}
