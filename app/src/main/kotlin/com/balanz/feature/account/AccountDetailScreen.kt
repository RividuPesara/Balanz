package com.balanz.feature.account

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.component.cardSliceShape
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.ui.MoneyText
import com.balanz.core.ui.TransactionRow
import com.balanz.core.ui.outText
import com.balanz.core.ui.accountSubtitle

@Composable
fun AccountDetailRoute(onBack: () -> Unit, onEdit: (Long) -> Unit, onOpen: (Long) -> Unit, onAdd: (Long) -> Unit, viewModel: AccountDetailViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AccountDetailScreen(state, onBack, { onEdit(viewModel.accountId) }, onOpen, { onAdd(viewModel.accountId) })
}

@Composable
fun AccountDetailScreen(state: AccountDetailState, onBack: () -> Unit, onEdit: () -> Unit, onOpen: (Long) -> Unit, onAdd: () -> Unit) {
    val account = state.account
    SheetScaffold(
        header = { BalanzTopBar(account?.name ?: "Account", onBack = onBack, actions = { CircleIconButton(Icons.Outlined.Edit, "Edit account", onEdit) }) },
    ) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
                if (account != null) {
                    item(key = "balance") {
                        BalanzCard(contentPadding = PaddingValues(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconBadge(BalanzIcons.account(account.iconKey))
                                Spacer(Modifier.width(12.dp))
                                Text(accountSubtitle(account), style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(if (account.isCredit) "Credit left" else "Balance", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
                            val balance = account.balanceCents
                            if (balance != null) MoneyText(balance, MaterialTheme.typography.displaySmall)
                            else Text("Not known yet", style = MaterialTheme.typography.headlineMedium, color = Balanz.colors.muted)
                            Text(
                                account.balanceUpdatedAt?.let { "Updated ${DateUtils.getRelativeTimeSpanString(it)}" }
                                    ?: if (account.sender != null) "Updates with the next SMS that shows a balance" else "Follows what you add by hand",
                                style = MaterialTheme.typography.bodySmall,
                                color = Balanz.colors.muted,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusPill(formatMoney(state.inThisCycle), Balanz.colors.income, icon = Icons.AutoMirrored.Rounded.TrendingUp)
                                StatusPill(outText(state.outThisCycle), Balanz.colors.expense, icon = Icons.AutoMirrored.Rounded.TrendingDown)
                                Text("this month", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted, modifier = Modifier.align(Alignment.CenterVertically))
                            }
                        }
                    }
                }
                // rows drawn before the balance loads would hold the list below it
                if (!state.loading) item(key = "title") { SectionTitle("Transactions") }
                if (!state.loading && state.transactions.isEmpty()) {
                    item(key = "empty") { EmptyState("No transactions yet", "Payments from this account show up here.", icon = Icons.AutoMirrored.Outlined.ReceiptLong) }
                } else if (state.transactions.isNotEmpty()) {
                    // one card holding years of payments runs out of memory
                    itemsIndexed(state.transactions, key = { _, txn -> txn.id }) { i, txn ->
                        Surface(shape = cardSliceShape(first = i == 0, last = i == state.transactions.lastIndex), color = Balanz.colors.surface) {
                            Column {
                                if (i > 0) RowDivider()
                                TransactionRow(txn, txn.categoryId?.let(state.categories::get), null, onClick = { onOpen(txn.id) })
                            }
                        }
                    }
                }
            }
            PrimaryButton("Add transaction", onAdd, icon = Icons.Rounded.Add, modifier = Modifier.padding(16.dp).navigationBarsPadding())
        }
    }
}
