package com.balanz.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Transaction

@Composable
fun repeatText(original: Transaction?): String =
    original?.let { "This may already be counted as ${it.title(null, LocalRuleNames.current[it.ruleId])} on ${formatWhen(it.occurredAt)}" } ?: "This may already be counted"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RepeatNotice(text: String, onRemove: () -> Unit, onKeepBoth: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(Balanz.colors.tilePeach, RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.ink)
        FlowRow {
            TextButton(onRemove) { Text("Remove this one", style = MaterialTheme.typography.labelLarge) }
            TextButton(onKeepBoth) { Text("Keep both", style = MaterialTheme.typography.labelLarge) }
        }
    }
}
