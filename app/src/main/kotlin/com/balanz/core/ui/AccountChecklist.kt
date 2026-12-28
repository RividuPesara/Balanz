package com.balanz.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Account

@Composable
fun AccountChecklistDialog(
    title: String,
    message: String,
    accounts: List<Account>,
    excluded: Set<Long>,
    onToggle: (Long, Boolean) -> Unit,
    onDone: () -> Unit,
    onCancel: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onCancel ?: onDone,
        containerColor = Color.White,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(message, style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted)
                Spacer(Modifier.height(6.dp))
                accounts.forEach { a ->
                    val counted = a.id !in excluded
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(counted, role = Role.Checkbox) { onToggle(a.id, it) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(counted, null, Modifier.padding(end = 12.dp))
                        Text(a.name, style = MaterialTheme.typography.bodyLarge, color = Balanz.colors.ink)
                    }
                }
            }
        },
        confirmButton = { TextButton(onDone) { Text("Done") } },
        dismissButton = onCancel?.let { { TextButton(it) { Text("Cancel") } } },
    )
}
