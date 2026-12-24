package com.balanz.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.theme.Balanz

// says what the in and out figures above it hold and what they leave out
@Composable
fun TotalsNotes(
    unexplainedIn: Long,
    unexplainedOut: Long,
    likelyTransfers: Int,
    modifier: Modifier = Modifier,
    toReview: Int = 0,
    onReview: () -> Unit = {},
    onUnexplainedIn: () -> Unit = onReview,
    onUnexplainedOut: () -> Unit = onReview,
) {
    Column(modifier) {
        if (unexplainedIn > 0) UnexplainedRow("Unexplained in", unexplainedIn, onUnexplainedIn)
        if (unexplainedOut > 0) UnexplainedRow("Unexplained out", unexplainedOut, onUnexplainedOut)
        if (toReview > 0) {
            Text(
                "Includes $toReview to review",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.primary,
                modifier = Modifier.clickable(onClick = onReview).padding(vertical = 4.dp),
            )
        }
        if (likelyTransfers > 0) {
            Text(
                if (likelyTransfers == 1) "1 likely transfer between your accounts is left out" else "$likelyTransfers likely transfers between your accounts are left out",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.muted,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun UnexplainedRow(label: String, cents: Long, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "File it", onClick = onClick).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary, modifier = Modifier.weight(1f))
        Text(formatMoney(cents), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.warning)
        Text("File it", style = MaterialTheme.typography.labelLarge, color = Balanz.colors.primary, modifier = Modifier.padding(start = 12.dp))
    }
}
