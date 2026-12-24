package com.balanz.feature.settings

import android.app.ActivityManager
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdate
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.StatTile
import com.balanz.core.designsystem.component.ToggleRow
import com.balanz.core.designsystem.component.bleed
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.domain.ImportPeriod
import com.balanz.core.model.Settings
import com.balanz.core.ui.BalanzPermissions
import com.balanz.core.ui.DayOfMonthPicker
import com.balanz.core.ui.ImportPeriodPicker
import com.balanz.core.ui.ReviewThisMonthRow
import com.balanz.core.ui.ImportProgress
import com.balanz.core.ui.ImportState
import com.balanz.core.ui.cycleDayHint
import com.balanz.core.ui.rememberPermissionsLauncher
import com.balanz.feature.settings.update.UpdateDialog
import com.balanz.feature.settings.update.UpdateViewModel
import com.balanz.feature.settings.update.WhatsNewDialog
import java.time.LocalDate

@Composable
fun SettingsRoute(
    onAccounts: () -> Unit,
    onCategories: () -> Unit,
    onBlockList: () -> Unit,
    onRules: () -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onCategoryRules: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    updates: UpdateViewModel = hiltViewModel(),
) {
    val settings by viewModel.current.collectAsStateWithLifecycle()
    val import by viewModel.import.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val update by updates.state.collectAsStateWithLifecycle()
    var showNews by remember { mutableStateOf(false) }
    var askReset by remember { mutableStateOf(false) }
    var askCycle by remember { mutableStateOf(false) }
    var askPeriod by remember { mutableStateOf(false) }
    var period by rememberSaveable { mutableStateOf(ImportPeriod.DEFAULT) }
    var from by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var reviewOlder by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberPermissionsLauncher { granted -> if (granted.values.all { it }) viewModel.runImport(period, from, reviewOlder) }
    val exportMessage by viewModel.exportMessage.collectAsStateWithLifecycle()
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let(viewModel::exportCsv) }

    SettingsScreen(
        settings = settings,
        bottomPadding = bottomPadding,
        onAccounts = onAccounts,
        onCategories = onCategories,
        onCycle = { askCycle = true },
        onBlockList = onBlockList,
        onRules = onRules,
        onImport = { askPeriod = true },
        onExport = { saver.launch("balanz-${LocalDate.now()}.csv") },
        onCategoryRules = onCategoryRules,
        onRollover = viewModel::setRollover,
        version = updates.currentVersion,
        onUpdates = updates::check,
        onWhatsNew = { showNews = true },
        onReset = { askReset = true },
    )

    UpdateDialog(
        update,
        updates.currentVersion,
        onDownload = updates::download,
        onInstall = { runCatching { context.startActivity(updates.installIntent()) }.onFailure { updates.installFailed() } },
        onRetry = updates::check,
        onDismiss = updates::dismiss,
    )
    if (askReset) {
        ResetDialog(
            // android wipes the whole app and closes it, so nothing can be left behind
            onReset = { context.getSystemService(ActivityManager::class.java).clearApplicationUserData() },
            onDismiss = { askReset = false },
        )
    }
    if (showNews) WhatsNewDialog(updates.notes) { showNews = false }

    if (askCycle) CycleDayDialog(settings.cycleStartDay, { viewModel.setCycleDay(it); askCycle = false }, { askCycle = false })
    ImportDialog(import, viewModel::dismissImport)
    if (askPeriod) {
        AlertDialog(
            onDismissRequest = { askPeriod = false },
            containerColor = Color.White,
            title = { Text("Import messages from") },
            text = {
                Column {
                    Text(
                        "Older messages are left out, so you can start fresh. Payments already in Balanz are skipped.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Balanz.colors.muted,
                    )
                    Spacer(Modifier.height(14.dp))
                    ImportPeriodPicker(period, from, settings.cycleStartDay, { p, d -> period = p; from = d })
                    ReviewThisMonthRow(period, reviewOlder, { reviewOlder = it }, Modifier.padding(top = 14.dp).bleed(14.dp))
                }
            },
            confirmButton = {
                TextButton({
                    askPeriod = false
                    if (BalanzPermissions.canReadSms(context)) viewModel.runImport(period, from, reviewOlder) else launcher.launch(BalanzPermissions.sms.toTypedArray())
                }) { Text("Import") }
            },
            dismissButton = { TextButton({ askPeriod = false }) { Text("Cancel") } },
        )
    }
    exportMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = viewModel::dismissExport,
            containerColor = Color.White,
            title = { Text("Export to CSV") },
            text = { Text(msg) },
            confirmButton = { TextButton(viewModel::dismissExport) { Text("OK") } },
        )
    }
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
    onRules: () -> Unit = {},
    onExport: () -> Unit = {},
    onCategoryRules: () -> Unit = {},
    onRollover: (Boolean) -> Unit = {},
    version: String = "",
    onUpdates: () -> Unit = {},
    onWhatsNew: () -> Unit = {},
    onReset: () -> Unit = {},
) {
    SheetScaffold(header = { BalanzTopBar("Settings") }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = bottomPadding),
        ) {
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    "Month starts",
                    ordinal(settings.cycleStartDay),
                    Modifier.weight(1f),
                    unit = "of month",
                    icon = Icons.Outlined.CalendarMonth,
                    container = Balanz.colors.tileSky,
                    onClick = onCycle,
                )
                StatTile(
                    "Last import",
                    settings.lastImportAt?.let { DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString() } ?: "Never",
                    Modifier.weight(1f),
                    caption = "Tap to read SMS again",
                    icon = Icons.Outlined.Sync,
                    container = Balanz.colors.tileMint,
                    onClick = onImport,
                )
            }
            SectionTitle("Money")
            BalanzCard(contentPadding = PaddingValues(0.dp)) {
                NavRow("Accounts", "Banks, wallets and their SMS senders", Icons.Outlined.AccountBalance, onAccounts)
                RowDivider()
                NavRow("Categories and budgets", "Names, icons, order and monthly limits", Icons.Outlined.Category, onCategories)
                RowDivider()
                NavRow("Category rules", "File payments by amount, day, account or SMS text", Icons.Outlined.AutoAwesome, onCategoryRules)
                RowDivider()
                NavRow("Month starts on", cycleDayHint(settings.cycleStartDay), Icons.Outlined.CalendarMonth, onCycle)
                RowDivider()
                ToggleRow(
                    "Carry over leftover budget",
                    settings.rollover,
                    onRollover,
                    subtitle = "Unused budget moves to the next month, up to one month's worth",
                )
            }
            SectionTitle("SMS")
            BalanzCard(contentPadding = PaddingValues(0.dp)) {
                NavRow("SMS rules", "How each bank's messages are read", Icons.Outlined.Rule, onRules)
                RowDivider()
                NavRow("Block list", settings.blockKeywords.joinToString(", ").ifEmpty { "Empty" }, Icons.Outlined.Block, onBlockList)
                RowDivider()
                val last = settings.lastImportAt?.let { "Last run ${DateUtils.getRelativeTimeSpanString(it)}" } ?: "Never run"
                NavRow("Re-import SMS", "$last. Duplicates are skipped", Icons.Outlined.Sync, onImport)
            }
            SectionTitle("Data")
            BalanzCard(contentPadding = PaddingValues(0.dp)) {
                NavRow("Export to CSV", "Every transaction as a spreadsheet file", Icons.Outlined.FileDownload, onExport)
                RowDivider()
                NavRow("Reset Balanz", "Delete everything and start again", Icons.Outlined.DeleteOutline, onReset)
            }
            SectionTitle("App")
            BalanzCard(contentPadding = PaddingValues(0.dp)) {
                val checked = settings.lastUpdateCheckAt?.let { "Last checked ${DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString().lowercase()}" } ?: "Never checked"
                NavRow("Check for updates", "Version $version. $checked", Icons.Outlined.SystemUpdate, onUpdates)
                RowDivider()
                NavRow("What's new", "Changes in this version", Icons.Outlined.NewReleases, onWhatsNew)
            }
        }
    }
}

@Composable
fun ResetDialog(onReset: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Delete everything?") },
        text = {
            Text("All accounts, payments, budgets, goals and rules are deleted for good. Your SMS messages stay on your phone. Balanz closes, and the next time you open it you set it up again.")
        },
        confirmButton = { TextButton(onReset) { Text("Delete everything", color = Balanz.colors.expense) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NavRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    ListRow(
        title = title,
        subtitle = subtitle,
        leading = { IconBadge(icon) },
        trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Balanz.colors.muted, modifier = Modifier.size(20.dp)) },
        onClick = onClick,
    )
}

@Composable
fun CycleDayDialog(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var day by remember { mutableIntStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Your month starts on") },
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

private fun ordinal(day: Int): String = day.toString() + when {
    day in 11..13 -> "th"
    day % 10 == 1 -> "st"
    day % 10 == 2 -> "nd"
    day % 10 == 3 -> "rd"
    else -> "th"
}
