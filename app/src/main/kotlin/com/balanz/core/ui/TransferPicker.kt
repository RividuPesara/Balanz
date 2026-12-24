package com.balanz.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.domain.TransferCandidate
import com.balanz.core.model.Account
import com.balanz.core.model.Transaction

data class TransferPick(
    val txn: Transaction,
    val accountId: Long? = null,
    val candidates: List<TransferCandidate> = emptyList(),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransferPickerDialog(
    pick: TransferPick,
    accounts: List<Account>,
    onAccount: (Long) -> Unit,
    onLink: (Transaction) -> Unit,
    onWithoutLink: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val txn = pick.txn
    val others = accounts.filter { it.id != txn.accountId }
    val picked = others.firstOrNull { it.id == pick.accountId }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text(if (txn.type.isOutflow) "Where did it go?" else "Where did it come from?") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Pick the account, then the matching ${if (txn.type.isOutflow) "money in" else "payment"} for LKR ${formatMoney(txn.amountCents)}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.inkSecondary,
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    others.forEach { a -> SoftChip(a.name, { onAccount(a.id) }, icon = BalanzIcons.account(a.iconKey), selected = a.id == pick.accountId) }
                }
                if (picked != null) {
                    Spacer(Modifier.height(14.dp))
                    if (pick.candidates.isEmpty()) {
                        Text(
                            "Nothing in ${picked.name} fits within three days. Pick another account, or keep it as a transfer without the other side.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Balanz.colors.muted,
                        )
                    }
                    pick.candidates.forEach { c -> CandidateRow(txn, c) { onLink(c.txn) } }
                }
            }
        },
        confirmButton = { onWithoutLink?.let { TextButton(it) { Text("Don't link") } } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CandidateRow(txn: Transaction, c: TransferCandidate, onClick: () -> Unit) {
    val other = c.txn
    val note = when {
        c.feeCents > 0 -> "The other LKR ${formatMoney(c.feeCents)} is kept as a bank charge"
        !c.splits -> null
        other.amountCents > txn.amountCents -> "LKR ${formatMoney(other.amountCents - txn.amountCents)} of it stays unexplained"
        else -> "LKR ${formatMoney(txn.amountCents - other.amountCents)} of this stays unexplained"
    }
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth().background(Balanz.colors.surfaceMuted, RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(other.title(null, LocalRuleNames.current[other.ruleId]), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink, maxLines = 1)
            Text(formatWhen(other.occurredAt), style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Balanz.colors.warning) }
        }
        Text("LKR ${formatMoney(other.amountCents)}", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
    }
}
