package com.balanz.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.designsystem.component.AuroraBackground
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.DarkDialogBarIcons
import com.balanz.core.designsystem.component.GlowBackground
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.QuietButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SecondaryButton
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.parseHex
import com.balanz.core.domain.ImportPeriod
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.ui.AccountForm
import com.balanz.core.ui.BalanzPermissions
import com.balanz.core.ui.DayOfMonthPicker
import com.balanz.core.ui.ImportPeriodPicker
import com.balanz.core.ui.ReviewThisMonthRow
import com.balanz.core.ui.ImportProgress
import com.balanz.core.ui.ImportState
import com.balanz.core.ui.SenderScan
import com.balanz.core.ui.SenderSheet
import com.balanz.core.ui.accountSubtitle
import com.balanz.core.ui.cycleDayHint
import com.balanz.core.ui.rememberPermissionsLauncher
import com.balanz.feature.rules.SenderAnalysisRoute
import kotlinx.coroutines.delay
import java.time.LocalDate

@Composable
fun OnboardingRoute(viewModel: OnboardingViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val categories by viewModel.expenseCategories.collectAsStateWithLifecycle()

    BackHandler(enabled = state.step != OnboardingStep.WELCOME) { viewModel.back() }

    AnimatedContent(state.step, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "onboarding") { step ->
        when (step) {
            OnboardingStep.WELCOME -> WelcomeStep(viewModel::next)
            OnboardingStep.WHY_SMS -> WhySmsStep(viewModel::next)
            OnboardingStep.PERMISSIONS -> PermissionsStep(viewModel::next)
            OnboardingStep.BATTERY -> BatteryStep(viewModel::next)
            OnboardingStep.ACCOUNTS -> AccountsStep(accounts, viewModel::openAccountSheet, viewModel::next)
            OnboardingStep.BUDGETS -> BudgetsStep(categories, state.budgets, viewModel::onBudget, viewModel::budgetError, viewModel::saveBudgets, viewModel::next)
            OnboardingStep.CYCLE -> CycleStep(state.cycleDay, viewModel::setCycleDay, viewModel::saveCycleDay)
            OnboardingStep.IMPORT -> ImportStep(accounts, state.import, state.importPeriod, state.importFrom, state.cycleDay, viewModel::setImportPeriod, state.reviewOlder, viewModel::setReviewOlder, viewModel::runImport, viewModel::finish)
        }
    }

    state.accountSheet?.let { sheet ->
        AccountSheetView(sheet, viewModel::onAccountDraft, viewModel::scanSenders, viewModel::saveAccount, viewModel::closeAccountSheet)
        if (sheet.scan != SenderScan.Idle) {
            SenderPicker(sheet.scan, viewModel::pickSender, viewModel::dismissScan)
        }
    }

    state.packOffer?.let { offer ->
        AlertDialog(
            onDismissRequest = viewModel::declinePack,
            title = { Text("Add ${offer.sender} rules?") },
            text = { Text("Balanz knows how to read ${offer.sender} messages. This adds: ${offer.ruleNames.joinToString(", ")}. You can edit them later.") },
            confirmButton = { TextButton(viewModel::acceptPack) { Text("Add rules") } },
            dismissButton = { TextButton(viewModel::declinePack) { Text("Not now") } },
        )
    }

    state.learnSender?.let { sender ->
        Dialog(viewModel::doneLearning, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            DarkDialogBarIcons()
            SenderAnalysisRoute(onBack = viewModel::doneLearning, onTeach = null, setup = true, sender = sender)
        }
    }
}

@Composable
private fun WelcomeStep(onNext: () -> Unit) {
    AuroraBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(28.dp))
            WordCarousel()
            Spacer(Modifier.weight(1f))
            Text("Turn bank SMS\ninto a budget", style = MaterialTheme.typography.headlineLarge, color = Balanz.colors.ink)
            Spacer(Modifier.height(12.dp))
            Text(
                "Balanz reads the alerts your bank already sends and keeps every payment on track, right on this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = Balanz.colors.inkSecondary,
                modifier = Modifier.widthIn(max = 290.dp),
            )
            Spacer(Modifier.height(28.dp))
            SecondaryButton("Get started", onNext, modifier = Modifier.padding(bottom = 16.dp))
        }
    }
}

private val carouselWords = listOf(
    "Track" to Icons.AutoMirrored.Rounded.ReceiptLong,
    "Budget" to Icons.Rounded.PieChart,
    "Balance" to Icons.Rounded.AccountBalanceWallet,
)

// rolls through the words like the pay track control wheel in the mockups
@Composable
private fun WordCarousel() {
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_200)
            index = (index + 1) % carouselWords.size
        }
    }
    AnimatedContent(
        index,
        transitionSpec = {
            (slideInVertically { it / 3 } + fadeIn()) togetherWith (slideOutVertically { -it / 3 } + fadeOut())
        },
        label = "words",
    ) { i ->
        val faded = MaterialTheme.typography.displayMedium.copy(fontSize = 36.sp, color = Balanz.colors.ink.copy(alpha = 0.12f))
        Column {
            Text(carouselWords[(i + carouselWords.size - 1) % carouselWords.size].first, style = faded)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(carouselWords[i].second, null, tint = Balanz.colors.primaryLight, modifier = Modifier.size(38.dp))
                Spacer(Modifier.width(12.dp))
                Text(carouselWords[i].first, style = MaterialTheme.typography.displayMedium, color = Balanz.colors.ink)
            }
            Spacer(Modifier.height(14.dp))
            Text(carouselWords[(i + 1) % carouselWords.size].first, style = faded)
        }
    }
}

@Composable
private fun StepScaffold(
    title: String,
    body: String,
    primary: String,
    onPrimary: () -> Unit,
    primaryEnabled: Boolean = true,
    secondary: Pair<String, () -> Unit>? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    GlowBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp)) {
                Text(title, style = MaterialTheme.typography.headlineLarge, color = Balanz.colors.ink)
                Spacer(Modifier.height(10.dp))
                Text(body, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 23.sp), color = Balanz.colors.inkSecondary)
                Spacer(Modifier.height(20.dp))
                content()
            }
            Column(Modifier.padding(16.dp)) {
                PrimaryButton(primary, onPrimary, enabled = primaryEnabled)
                secondary?.let { (label, action) ->
                    Spacer(Modifier.height(4.dp))
                    QuietButton(label, action, Modifier.align(Alignment.CenterHorizontally), color = Balanz.colors.muted)
                }
            }
        }
    }
}

@Composable
private fun Point(icon: ImageVector, title: String, body: String) {
    ListRow(title, subtitle = body, leading = { IconBadge(icon) })
}

@Composable
private fun WhySmsStep(onNext: () -> Unit) {
    StepScaffold(
        "Why SMS access",
        "Balanz reads transaction alerts from your banks to record spending for you.",
        "Continue",
        onNext,
    ) {
        SmsPreview()
        Spacer(Modifier.height(12.dp))
        BalanzCard(contentPadding = PaddingValues(0.dp)) {
            Point(Icons.Rounded.Sms, "Bank messages only", "It records the senders you add and tells you if it spots another bank.")
            RowDivider()
            Point(Icons.Rounded.Lock, "OTPs are dropped", "Codes and PINs are blocked before anything is saved.")
            RowDivider()
            Point(Icons.Rounded.PhoneAndroid, "Your data stays here", "The internet is only used to check for and download updates.")
        }
    }
}

@Composable
private fun PermissionsStep(onNext: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose {}
    }
    val launcher = rememberPermissionsLauncher { refresh++ }
    val statuses = remember(refresh) { BalanzPermissions.all.associateWith { BalanzPermissions.granted(context, it) } }
    val smsGranted = BalanzPermissions.sms.all { statuses[it] == true }

    StepScaffold(
        "Allow access",
        "Android will ask you to confirm. You can change this any time in system settings.",
        if (smsGranted) "Continue" else "Allow",
        { if (smsGranted) onNext() else launcher.launch(BalanzPermissions.all.toTypedArray()) },
        secondary = if (smsGranted) null else "Skip, I'll add transactions by hand" to onNext,
    ) {
        BalanzCard(contentPadding = PaddingValues(0.dp)) {
            PermissionRow(Icons.Rounded.Sms, "Read and receive SMS", "Needed to record payments automatically", smsGranted)
            if (BalanzPermissions.all.size > BalanzPermissions.sms.size) {
                RowDivider()
                val notify = statuses[BalanzPermissions.all.last()] == true
                PermissionRow(Icons.Rounded.Notifications, "Notifications", "A short note for each payment so you can categorise it", notify)
            }
        }
    }
}

@Composable
private fun PermissionRow(icon: ImageVector, title: String, body: String, granted: Boolean) {
    ListRow(
        title, subtitle = body,
        leading = { IconBadge(icon) },
        trailing = { if (granted) Icon(Icons.Rounded.CheckCircle, "Allowed", tint = Balanz.colors.income) },
    )
}

@Composable
private fun BatteryStep(onNext: () -> Unit) {
    val context = LocalContext.current
    StepScaffold(
        "Keep Balanz awake",
        "Samsung phones can put apps to sleep, which stops new payments from being recorded until you open the app.",
        "Done",
        onNext,
    ) {
        BalanzCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.BatteryChargingFull, tint = Balanz.colors.warning, container = Balanz.colors.warning.copy(alpha = 0.14f))
                Spacer(Modifier.width(12.dp))
                Text("Open app info, tap Battery, then pick Unrestricted.", style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(16.dp))
            SecondaryButton("Open app info", { context.startActivity(BalanzPermissions.appSettingsIntent(context)) })
        }
    }
}

@Composable
private fun AccountsStep(accounts: List<Account>, onAdd: () -> Unit, onNext: () -> Unit) {
    StepScaffold(
        "Your accounts",
        "Add each bank account that sends you SMS. A cash wallet works too, for things you enter by hand.",
        "Continue",
        onNext,
        primaryEnabled = accounts.isNotEmpty(),
    ) {
        if (accounts.isNotEmpty()) {
            BalanzCard(contentPadding = PaddingValues(0.dp)) {
                accounts.forEachIndexed { i, a ->
                    if (i > 0) RowDivider()
                    ListRow(a.name, subtitle = accountSubtitle(a), leading = { IconBadge(BalanzIcons.account(a.iconKey)) })
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        SecondaryButton(if (accounts.isEmpty()) "Add an account" else "Add another", onAdd, icon = Icons.Rounded.Add)
    }
}

@Composable
private fun BudgetsStep(
    categories: List<Category>,
    budgets: Map<Long, String>,
    onBudget: (Long, String) -> Unit,
    isError: (String?) -> Boolean,
    onSave: () -> Unit,
    onSkip: () -> Unit,
) {
    StepScaffold(
        "Monthly budgets",
        "Set a limit for the categories you want to watch. Leave the rest empty.",
        "Continue",
        onSave,
        primaryEnabled = budgets.values.none(isError),
        secondary = "Skip for now" to onSkip,
    ) {
        BalanzCard(contentPadding = PaddingValues(0.dp)) {
            categories.forEachIndexed { i, c ->
                if (i > 0) RowDivider()
                val text = budgets[c.id].orEmpty()
                val tint = parseHex(c.colorHex)
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(BalanzIcons.category(c.iconKey), tint = tint, container = tint.copy(alpha = 0.14f))
                    Spacer(Modifier.width(12.dp))
                    Text(c.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { onBudget(c.id, it) },
                        placeholder = { Text("None") },
                        prefix = { Text("LKR ") },
                        isError = isError(text),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Balanz.colors.divider),
                        modifier = Modifier.width(150.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CycleStep(day: Int, onDay: (Int) -> Unit, onSave: () -> Unit) {
    StepScaffold(
        "When does your month start?",
        "Pick your payday if you budget from salary to salary.",
        "Continue",
        onSave,
    ) {
        BalanzCard { DayOfMonthPicker(day, onDay) }
        Spacer(Modifier.height(12.dp))
        Text(cycleDayHint(day), style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted)
    }
}

@Composable
private fun ImportStep(
    accounts: List<Account>,
    import: ImportState,
    period: ImportPeriod,
    from: LocalDate?,
    monthStartDay: Int,
    onPeriod: (ImportPeriod, LocalDate?) -> Unit,
    reviewOlder: Boolean,
    onReviewOlder: (Boolean) -> Unit,
    onImport: () -> Unit,
    onFinish: () -> Unit,
) {
    val context = LocalContext.current
    val canRead = remember { BalanzPermissions.canReadSms(context) }
    val hasSenders = accounts.any { it.sender != null }
    if (!canRead || !hasSenders) {
        StepScaffold(
            "You're set",
            if (!canRead) "Without SMS access Balanz works as a manual tracker. You can allow it later in Settings."
            else "None of your accounts has an SMS sender, so there is nothing to import.",
            "Open Balanz",
            onFinish,
        )
        return
    }
    when (import) {
        ImportState.Idle -> StepScaffold(
            "Import past messages",
            "Balanz can read the bank SMS already on this phone so your history is not empty. Pick how far back to go, or choose From today to start fresh with nothing old.",
            "Import",
            onImport,
            secondary = "Skip" to onFinish,
        ) {
            ImportPeriodPicker(period, from, monthStartDay, onPeriod)
            if (period.reachesOlder) {
                Spacer(Modifier.height(16.dp))
                BalanzCard(contentPadding = PaddingValues(0.dp)) { ReviewThisMonthRow(period, reviewOlder, onReviewOlder) }
            }
        }
        is ImportState.Running -> StepScaffold("Reading your SMS", "This runs once and can take a minute.", "Importing", {}, primaryEnabled = false) {
            BalanzCard { ImportProgress(import) }
        }
        is ImportState.Finished -> StepScaffold(
            if (import.ok) "All done" else "SMS access needed",
            import.summary,
            "Open Balanz",
            onFinish,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountSheetView(
    sheet: AccountSheet,
    onChange: (com.balanz.core.ui.AccountDraft) -> Unit,
    onScan: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), containerColor = Balanz.colors.sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding()) {
            Text("New account", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            AccountForm(
                draft = sheet.draft,
                onChange = onChange,
                showErrors = sheet.showErrors,
                senderTrailing = { SoftChip("Detect from SMS", onScan, icon = Icons.Rounded.Search) },
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton("Save account", onSave)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SenderPicker(scan: SenderScan, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, containerColor = Balanz.colors.sheet) {
        SenderSheet(scan, onPick)
    }
}

@Composable
private fun SmsPreview() {
    BalanzCard(contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Sms, null, tint = Balanz.colors.muted, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text("YOURBANK", style = MaterialTheme.typography.labelMedium, color = Balanz.colors.muted)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Your a/c ****4821 is debited LKR 2,450.00 at KEELLS SUPER on 12/03",
            style = MaterialTheme.typography.bodyMedium,
            color = Balanz.colors.inkSecondary,
            modifier = Modifier.background(Balanz.colors.surfaceMuted, RoundedCornerShape(14.dp)).padding(12.dp),
        )
        Icon(
            Icons.Rounded.ArrowDownward, null,
            tint = Balanz.colors.primary,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp).size(18.dp),
        )
        Row(
            Modifier.fillMaxWidth().background(Balanz.colors.primaryContainer, RoundedCornerShape(14.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(Icons.Rounded.ShoppingCart, tint = Balanz.colors.primary, container = Color.White)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Keells Super", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                Text("Groceries", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
            }
            Text("-2,450.00", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
        }
    }
}
