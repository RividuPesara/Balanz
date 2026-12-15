package com.balanz.feature.recovery

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.BackupRepo
import com.balanz.core.database.DbBackup
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.GlowBackground
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.QuietButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.theme.Balanz
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

data class RecoveryState(val backups: List<DbBackup> = emptyList(), val message: String? = null, val restored: Boolean = false)

@HiltViewModel
class RecoveryViewModel @Inject constructor(private val backups: BackupRepo) : ViewModel() {
    private val _state = MutableStateFlow(RecoveryState())
    val state: StateFlow<RecoveryState> = _state.asStateFlow()

    init {
        viewModelScope.launch { _state.value = _state.value.copy(backups = backups.list()) }
    }

    fun export(backup: DbBackup, target: android.net.Uri) {
        viewModelScope.launch {
            val msg = runCatching { backups.export(backup, target) }.fold({ "Backup saved." }, { "Could not save the backup: ${it.message}" })
            _state.value = _state.value.copy(message = msg)
        }
    }

    fun restore(backup: DbBackup) {
        viewModelScope.launch {
            runCatching { backups.restore(backup) }.fold(
                onSuccess = { _state.value = _state.value.copy(restored = true) },
                onFailure = { _state.value = _state.value.copy(message = "Restore failed: ${it.message}") },
            )
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }
}

@Composable
fun RecoveryRoute(error: Throwable, viewModel: RecoveryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var exporting by remember { mutableStateOf<DbBackup?>(null) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val b = exporting
        if (uri != null && b != null) viewModel.export(b, uri)
        exporting = null
    }

    if (state.restored) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Backup restored") },
            text = { Text("Balanz needs to restart to open it.") },
            confirmButton = { TextButton({ restartApp(context) }) { Text("Restart") } },
        )
    }
    state.message?.let { msg ->
        AlertDialog(onDismissRequest = viewModel::clearMessage, text = { Text(msg) }, confirmButton = { TextButton(viewModel::clearMessage) { Text("OK") } })
    }

    GlowBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp)) {
            IconBadge(Icons.Rounded.ErrorOutline, size = 56.dp, tint = Balanz.colors.expense, container = Balanz.colors.expense.copy(alpha = 0.12f))
            Spacer(Modifier.height(16.dp))
            Text("Balanz could not open your data", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "An update could not convert your saved data. Nothing has been deleted. Save a backup first, then try restoring it.",
                style = MaterialTheme.typography.bodyLarge,
                color = Balanz.colors.muted,
            )
            Spacer(Modifier.height(20.dp))
            if (state.backups.isEmpty()) {
                BalanzCard { Text("No backups were found on this phone.", color = Balanz.colors.muted) }
            } else {
                BalanzCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                    state.backups.forEachIndexed { i, b ->
                        if (i > 0) RowDivider()
                        ListRow(
                            title = "Version ${b.version} backup",
                            subtitle = DateFormat.getDateTimeInstance().format(Date(b.stamp)),
                        )
                        Row(Modifier.padding(start = 8.dp, bottom = 8.dp)) {
                            QuietButton("Save a copy", {
                                exporting = b
                                saver.launch("balanz-v${b.version}-${b.stamp}.zip")
                            })
                            Spacer(Modifier.width(8.dp))
                            QuietButton("Restore", { viewModel.restore(b) }, color = Balanz.colors.expense)
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("Details", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.muted)
            Spacer(Modifier.height(4.dp))
            Text(error.toString(), style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
        }
    }
}

// room keeps the failed schema in memory so only a fresh process can open the restored file
private fun restartApp(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(Intent.makeRestartActivityTask(intent.component))
    Runtime.getRuntime().exit(0)
}
