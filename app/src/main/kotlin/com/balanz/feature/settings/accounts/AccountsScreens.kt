package com.balanz.feature.settings.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.designsystem.component.ArchivedRow
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SecondaryButton
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Account
import com.balanz.core.ui.AccountForm
import com.balanz.core.ui.MoneyText
import com.balanz.core.ui.SenderScan
import com.balanz.core.ui.SenderSheet
import com.balanz.core.ui.accountSubtitle

@Composable
fun AccountsRoute(onBack: () -> Unit, onOpen: (Long?) -> Unit, viewModel: AccountsViewModel = hiltViewModel()) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    AccountsScreen(accounts, onBack, onOpen)
}

@Composable
fun AccountsScreen(accounts: List<Account>?, onBack: () -> Unit, onOpen: (Long?) -> Unit, startShowingArchived: Boolean = false) {
    var showArchived by rememberSaveable { mutableStateOf(startShowingArchived) }
    SheetScaffold(header = { BalanzTopBar("Accounts", onBack = onBack) }) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val active = accounts.orEmpty().filter { !it.isArchived }
                val archived = accounts.orEmpty().filter { it.isArchived }
                if (accounts != null && active.isEmpty()) {
                    item { EmptyState("No accounts yet", "Add a bank account to start reading its SMS, or a cash wallet for manual entries.") }
                }
                if (active.isNotEmpty()) item { AccountGroup(active, onOpen) }
                if (archived.isNotEmpty()) {
                    item { ArchivedRow(archived.size, showArchived) { showArchived = !showArchived } }
                    if (showArchived) item { Box(Modifier.alpha(0.6f)) { AccountGroup(archived, onOpen) } }
                }
            }
            PrimaryButton(
                "Add account", { onOpen(null) },
                icon = Icons.Rounded.Add,
                modifier = Modifier.padding(16.dp).navigationBarsPadding(),
            )
        }
    }
}

@Composable
private fun AccountGroup(accounts: List<Account>, onOpen: (Long?) -> Unit) {
    BalanzCard(contentPadding = PaddingValues(0.dp)) {
        accounts.forEachIndexed { index, a ->
            if (index > 0) RowDivider()
            ListRow(
                title = a.name,
                subtitle = accountSubtitle(a),
                leading = { IconBadge(BalanzIcons.account(a.iconKey)) },
                trailing = { a.balanceCents?.let { MoneyText(it, MaterialTheme.typography.titleMedium) } },
                onClick = { onOpen(a.id) },
            )
        }
    }
}

@Composable
fun AccountEditRoute(onDone: (learnSender: String?) -> Unit, viewModel: AccountEditViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) onDone(state.learnSender) }
    AccountEditScreen(
        state = state,
        onBack = { onDone(null) },
        onChange = viewModel::onChange,
        onScan = viewModel::scanSenders,
        onPickSender = viewModel::pickSender,
        onDismissScan = viewModel::dismissScan,
        onSave = viewModel::save,
        onArchive = viewModel::setArchived,
        onAcceptPack = viewModel::acceptPack,
        onDeclinePack = viewModel::declinePack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountEditScreen(
    state: AccountEditState,
    onBack: () -> Unit,
    onChange: (com.balanz.core.ui.AccountDraft) -> Unit,
    onScan: () -> Unit,
    onPickSender: (String) -> Unit,
    onDismissScan: () -> Unit,
    onSave: () -> Unit,
    onArchive: (Boolean) -> Unit,
    onAcceptPack: () -> Unit,
    onDeclinePack: () -> Unit,
) {
    var archiving by rememberSaveable { mutableStateOf(false) }
    if (archiving) {
        AlertDialog(
            onDismissRequest = { archiving = false },
            title = { Text("Archive ${state.original?.name.orEmpty()}?") },
            text = { Text("Its payments leave your totals, budgets and history, past months too, and new messages for it aren't read. Restore it to bring everything back.") },
            confirmButton = { TextButton({ archiving = false; onArchive(true) }) { Text("Archive") } },
            dismissButton = { TextButton({ archiving = false }) { Text("Cancel") } },
        )
    }
    SheetScaffold(header = { BalanzTopBar(if (state.id == null) "New account" else "Edit account", onBack = onBack) }) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                BalanzCard {
                    AccountForm(
                        draft = state.draft,
                        onChange = onChange,
                        showErrors = state.showErrors,
                        senderTrailing = { SoftChip("Detect from SMS", onScan, icon = Icons.Rounded.Search) },
                    )
                }
                val original = state.original
                if (original != null) {
                    Spacer(Modifier.height(16.dp))
                    SecondaryButton(if (original.isArchived) "Restore account" else "Archive account", { if (original.isArchived) onArchive(false) else archiving = true })
                }
            }
            PrimaryButton("Save", onSave, enabled = !state.saving, modifier = Modifier.padding(16.dp).navigationBarsPadding())
        }
    }

    when (val scan = state.scan) {
        SenderScan.Idle -> Unit
        else -> ModalBottomSheet(onDismissRequest = onDismissScan, containerColor = Balanz.colors.sheet) {
            SenderSheet(scan, onPickSender)
        }
    }

    state.packOffer?.let { offer ->
        AlertDialog(
            onDismissRequest = onDeclinePack,
            title = { Text("Add ${offer.sender} rules?") },
            text = { Text("Balanz knows how to read ${offer.sender} messages. This adds: ${offer.ruleNames.joinToString(", ")}. You can edit them later.") },
            confirmButton = { TextButton(onAcceptPack) { Text("Add rules") } },
            dismissButton = { TextButton(onDeclinePack) { Text("Not now") } },
        )
    }
}
