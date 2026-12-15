package com.balanz.feature.settings

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.GlowBackground
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Settings
import com.balanz.core.ui.BalanzPermissions
import com.balanz.core.ui.DayOfMonthPicker
import com.balanz.core.ui.ImportProgress
import com.balanz.core.ui.ImportState
import com.balanz.core.ui.cycleDayHint
import com.balanz.core.ui.rememberPermissionsLauncher

@Composable
fun SettingsRoute(
    onAccounts: () -> Unit,
    onCategories: () -> Unit,
    onBlockList: () -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.current.collectAsStateWithLifecycle()
    val import by viewModel.import.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var askCycle by remember { mutableStateOf(false) }
    val launcher = rememberPermissionsLauncher { granted -> if (granted.values.all { it }) viewModel.runImport() }

    SettingsScreen(
        settings = settings,
        bottomPadding = bottomPadding,
        onAccounts = onAccounts,
        onCategories = onCategories,
        onCycle = { askCycle = true },
        onBlockList = onBlockList,
        onImport = {
            if (BalanzPermissions.canReadSms(context)) viewModel.runImport() else launcher.launch(BalanzPermissions.sms.toTypedArray())
        },
    )

    if (askCycle) CycleDayDialog(settings.cycleStartDay, { viewModel.setCycleDay(it); askCycle = false }, { askCycle = false })
    ImportDialog(import, viewModel::dismissImport)
}

@Composable
fun SettingsScreen(
    settings: Settings,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onAccounts: () -> Unit,
    onCategories: () -> Unit,
    onCycle: () -> Unit,
    onBlockList: () -> Unit,
    onImport: () -> Unit,
) {
    GlowBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomPadding),
        ) {
            Text("Settings", style = MaterialTheme.typography.headlineLarge, color = Balanz.colors.ink, modifier = Modifier.padding(4.dp))
            Spacer(Modifier.height(12.dp))
            SectionTitle("Money")
            BalanzCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                NavRow("Accounts", "Banks, wallets and their SMS senders", Icons.Rounded.AccountBalance, onAccounts)
                RowDivider()
                NavRow("Categories and budgets", "Names, icons, order and monthly limits", Icons.Rounded.Category, onCategories)
                RowDivider()
                NavRow("Budget cycle", cycleDayHint(settings.cycleStartDay), Icons.Rounded.CalendarMonth, onCycle)
            }
            Spacer(Modifier.height(16.dp))
            SectionTitle("SMS")
            BalanzCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                NavRow("Block list", settings.blockKeywords.joinToString(", ").ifEmpty { "Empty" }, Icons.Rounded.Block, onBlockList)
                RowDivider()
                val last = settings.lastImportAt?.let { "Last run ${DateUtils.getRelativeTimeSpanString(it)}" } ?: "Never run"
                NavRow("Re-import SMS", "$last. Duplicates are skipped", Icons.Rounded.Sync, onImport)
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "Balanz has no internet permission. Everything stays on this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.muted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun NavRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    ListRow(
        title = title,
        subtitle = subtitle,
        leading = { IconBadge(icon, tint = Balanz.colors.primary, container = Balanz.colors.primaryContainer) },
        trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Balanz.colors.muted) },
        onClick = onClick,
    )
}

@Composable
fun CycleDayDialog(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var day by remember { mutableIntStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Balanz.colors.background,
        title = { Text("Budget cycle starts on") },
        text = {
            Column {
                DayOfMonthPicker(day, { day = it })
                Spacer(Modifier.height(12.dp))
                Text(cycleDayHint(day), style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            }
        },
        confirmButton = { TextButton({ onPick(day) }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ImportDialog(state: ImportState, onDismiss: () -> Unit) {
    when (state) {
        ImportState.Idle -> Unit
        is ImportState.Running -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Reading your SMS") },
            text = { ImportProgress(state) },
            confirmButton = {},
        )
        is ImportState.Finished -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (state.ok) "Import finished" else "SMS access needed") },
            text = { Text(state.summary) },
            confirmButton = { TextButton(onDismiss) { Text("OK") } },
        )
    }
}
