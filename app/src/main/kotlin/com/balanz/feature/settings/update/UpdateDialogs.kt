package com.balanz.feature.settings.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.update.Release
import com.balanz.core.update.ReleaseNotes

@Composable
fun UpdateDialog(state: UpdateState, currentVersion: String, onDownload: (Release) -> Unit, onInstall: () -> Unit, onRetry: () -> Unit, onDismiss: () -> Unit) {
    if (state == UpdateState.Idle) return
    AlertDialog(
        // a stray tap outside must not throw a running download away
        onDismissRequest = { if (state !is UpdateState.Downloading) onDismiss() },
        containerColor = Color.White,
        title = {
            Text(
                when (state) {
                    UpdateState.Idle, UpdateState.Checking -> "Checking for updates"
                    UpdateState.UpToDate -> "You're up to date"
                    is UpdateState.Available -> "Version ${state.release.version} is available"
                    is UpdateState.Downloading -> "Downloading version ${state.version}"
                    is UpdateState.Ready -> "Version ${state.version} is ready"
                    is UpdateState.Failed -> "Couldn't update"
                },
            )
        },
        text = {
            when (state) {
                UpdateState.Idle -> Unit
                UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Balanz.colors.primary)
                UpdateState.UpToDate -> Text("Version $currentVersion is the newest one.")
                is UpdateState.Available -> Column {
                    if (state.release.notes.isNotEmpty()) {
                        Text("What's new", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                        Spacer(Modifier.height(8.dp))
                        Changes(state.release.notes)
                        Spacer(Modifier.height(14.dp))
                    }
                    Text("You have version $currentVersion. Your data stays on this phone.", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                }
                is UpdateState.Downloading -> LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth(), color = Balanz.colors.primary)
                is UpdateState.Ready -> Text("Android asks you to confirm. The first time, it also asks you to allow Balanz to install updates.")
                is UpdateState.Failed -> Text(state.message)
            }
        },
        confirmButton = {
            when (state) {
                is UpdateState.Available -> TextButton({ onDownload(state.release) }) { Text("Update") }
                is UpdateState.Ready -> TextButton(onInstall) { Text("Install") }
                is UpdateState.Failed -> TextButton(onRetry) { Text("Try again") }
                UpdateState.UpToDate -> TextButton(onDismiss) { Text("OK") }
                else -> Unit
            }
        },
        dismissButton = {
            when (state) {
                is UpdateState.Available, is UpdateState.Ready -> TextButton(onDismiss) { Text("Later") }
                is UpdateState.Failed -> TextButton(onDismiss) { Text("Close") }
                UpdateState.Checking, is UpdateState.Downloading -> TextButton(onDismiss) { Text("Cancel") }
                else -> Unit
            }
        },
    )
}

@Composable
fun WhatsNewDialog(notes: ReleaseNotes, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("What's new in ${notes.version}") },
        text = { Changes(notes.changes) },
        confirmButton = { TextButton(onDismiss) { Text("Got it") } },
    )
}

@Composable
private fun Changes(changes: List<String>) {
    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        changes.forEach { change ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("•", color = Balanz.colors.primary)
                Text(change, style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
            }
        }
    }
}
