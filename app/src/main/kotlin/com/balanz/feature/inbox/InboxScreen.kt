package com.balanz.feature.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatLkr
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.SegmentedToggle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.component.bleed
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.domain.CardBill
import com.balanz.core.domain.RecurringGroup
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import com.balanz.core.model.UnmatchedSms
import com.balanz.core.ui.CategoryChip
import com.balanz.core.ui.RepeatNotice
import com.balanz.core.ui.TransferPickerDialog
import com.balanz.core.ui.MoneyText
import com.balanz.core.ui.LocalRuleNames
import com.balanz.core.ui.formatWhen
import com.balanz.core.ui.repeatText
import com.balanz.core.ui.signedCents
import com.balanz.core.ui.title
import com.balanz.core.ui.txnIcon
import com.balanz.core.ui.windowText
import java.time.format.DateTimeFormatter

@Composable
fun InboxRoute(
    bottomPadding: Dp,
    requestedTab: InboxTab?,
    requestedId: Long?,
    onTabConsumed: () -> Unit,
    onTeach: (Long) -> Unit,
    onOpen: (Long) -> Unit,
    onBack: () -> Unit = {},
    onAddAccount: (String, String?) -> Unit = { _, _ -> },
    onAnalyse: (String) -> Unit = {},
    viewModel: InboxViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val suggestion by viewModel.suggestion.collectAsStateWithLifecycle()
    val pick by viewModel.pick.collectAsStateWithLifecycle()
    // a notification can ask for a tab before the screen exists so the request is applied once on arrival
    LaunchedEffect(requestedTab) {
        requestedTab?.let { viewModel.setTab(it); onTabConsumed() }
    }
    var focusId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(requestedId) { if (requestedId != null) focusId = requestedId }
    InboxScreen(
        state = state,
        bottomPadding = bottomPadding,
        actions = InboxActions(
            tab = viewModel::setTab,
            category = viewModel::pickCategory,
            transfer = viewModel::startTransfer,
            link = viewModel::linkTransfer,
            account = viewModel::assignAccount,
            teach = onTeach,
            dismiss = viewModel::dismissUnmatched,
            open = onOpen,
            back = onBack,
            keepOlder = viewModel::keepOlderUncategorised,
            addAccount = onAddAccount,
            ignoreSender = viewModel::ignoreSender,
            analyse = onAnalyse,
            fileRecurring = viewModel::fileRecurring,
            dismissRecurring = viewModel::dismissRecurring,
            keepBoth = viewModel::keepBoth,
            removeDuplicate = viewModel::removeDuplicate,
            cardBill = viewModel::confirmCardBill,
            notCardBill = viewModel::rejectCardBill,
            dismissAll = viewModel::dismissAllUnmatched,
        ),
        focusId = focusId,
        onFocused = { focusId = null },
    )
    pick?.let { p ->
        TransferPickerDialog(p, state.accounts, viewModel::pickTransferAccount, viewModel::linkPicked, viewModel::transferWithoutLink, viewModel::cancelTransfer)
    }
    suggestion?.let { sug ->
        AlertDialog(
            onDismissRequest = viewModel::dismissSuggestion,
            containerColor = Color.White,
            title = { Text("File this automatically?") },
            text = {
                Text("You've filed ${formatLkr(sug.amountCents)} from ${sug.accountName} as ${sug.categoryName} before. Always do this for that exact amount?")
            },
            confirmButton = { TextButton(viewModel::acceptSuggestion) { Text("Always") } },
            dismissButton = { TextButton(viewModel::dismissSuggestion) { Text("Not now") } },
        )
    }
}

class InboxActions(
    val tab: (InboxTab) -> Unit = {},
    val category: (Long, Category) -> Unit = { _, _ -> },
    val transfer: (Long) -> Unit = {},
    val link: (TransferHint) -> Unit = {},
    val account: (Long, Long) -> Unit = { _, _ -> },
    val teach: (Long) -> Unit = {},
    val dismiss: (Long) -> Unit = {},
    val open: (Long) -> Unit = {},
    val back: (() -> Unit)? = null,
    val keepOlder: () -> Unit = {},
    val addAccount: (String, String?) -> Unit = { _, _ -> },
    val ignoreSender: (String) -> Unit = {},
    val analyse: (String) -> Unit = {},
    val fileRecurring: (RecurringGroup, Category) -> Unit = { _, _ -> },
    val dismissRecurring: (RecurringGroup) -> Unit = {},
    val keepBoth: (Long) -> Unit = {},
    val removeDuplicate: (Long) -> Unit = {},
    val cardBill: (CardBill) -> Unit = {},
    val notCardBill: (CardBill) -> Unit = {},
    val dismissAll: () -> Unit = {},
)

@Composable
fun InboxScreen(state: InboxState, bottomPadding: Dp, actions: InboxActions, focusId: Long? = null, onFocused: () -> Unit = {}) {
    val list = rememberLazyListState()
    LaunchedEffect(focusId, state.loading, state.tab) {
        if (focusId == null || state.loading) return@LaunchedEffect
        if (state.tab == InboxTab.PENDING) {
            val row = state.pending.indexOfFirst { it.txn.id == focusId }
            if (row >= 0) list.scrollToItem(state.recurring.size + row)
        }
        onFocused()
    }
    SheetScaffold(header = { BalanzTopBar("Inbox", onBack = actions.back) }) {
        Column(Modifier.fillMaxSize()) {
            SegmentedToggle(
                listOf(
                    "To review" + state.pending.size.takeIf { it > 0 }?.let { " $it" }.orEmpty(),
                    "Unmatched" + (state.unmatched.size + state.newSenders.size).takeIf { it > 0 }?.let { " $it" }.orEmpty(),
                ),
                state.tab.ordinal,
                { actions.tab(InboxTab.entries[it]) },
                Modifier.padding(horizontal = 12.dp),
            )
            if (state.tab == InboxTab.PENDING && state.olderCount > 0) OlderNotice(state, actions.keepOlder)
            if (state.tab == InboxTab.UNMATCHED && state.unmatched.size > 1) DismissAllNotice(state.unmatched.size, actions.dismissAll)
            LazyColumn(
                Modifier.weight(1f),
                state = list,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (state.tab) {
                    InboxTab.PENDING -> {
                        items(state.recurring, key = { "r${it.key}" }) { g ->
                            RecurringCard(g, state.accounts.firstOrNull { it.id == g.accountId }, if (g.type.isOutflow) state.expense else state.income, actions)
                        }
                        if (!state.loading && state.pending.isEmpty() && state.recurring.isEmpty()) {
                            item { EmptyState("You're all caught up", "New payments from your bank SMS wait here until you pick a category.", icon = Icons.Outlined.MarkEmailRead, modifier = Modifier.padding(top = 40.dp)) }
                        }
                        items(state.pending, key = { it.txn.id }) { item ->
                            PendingCard(item, state, actions)
                        }
                    }
                    InboxTab.UNMATCHED -> {
                        items(state.changed, key = { "c${it.sender}" }) { FormatChangedNotice(it) { actions.analyse(it.sender) } }
                        items(state.newSenders, key = { "n${it.sender}" }) { NewSenderCard(it, actions) }
                        if (!state.loading && state.unmatched.isEmpty() && state.newSenders.isEmpty()) {
                            item { EmptyState("Nothing unmatched", "Bank messages that no rule understands show up here so you can teach Balanz.", icon = Icons.Outlined.Inbox, modifier = Modifier.padding(top = 40.dp)) }
                        }
                        items(state.unmatched, key = { "u${it.id}" }) { UnmatchedCard(it, actions) }
                    }
                }
            }
        }
    }
}

private val CARD_INSET = 14.dp
private val monthDay = DateTimeFormatter.ofPattern("d MMM")

@Composable
private fun RecurringCard(group: RecurringGroup, account: Account?, categories: List<Category>, actions: InboxActions) {
    val amount = "LKR ${formatMoney(group.latestCents, alwaysShowCents = false)}"
    BalanzCard(contentPadding = PaddingValues(start = CARD_INSET, end = CARD_INSET, top = 14.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.EventRepeat, tint = Balanz.colors.primary, container = Balanz.colors.primaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    (if (group.minCents == group.maxCents) "" else "About ") + "$amount every month",
                    style = MaterialTheme.typography.titleSmall,
                    color = Balanz.colors.ink,
                )
                val last = java.time.Instant.ofEpochMilli(group.txns.last().occurredAt).atZone(java.time.ZoneId.systemDefault()).format(monthDay)
                Text(
                    listOfNotNull(account?.name, "${group.txns.size} payments", "last $last").joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
                    color = Balanz.colors.muted,
                )
            }
            CircleIconButton(Icons.Rounded.Close, "Not a regular payment", { actions.dismissRecurring(group) }, container = Balanz.colors.surfaceMuted, tint = Balanz.colors.inkSecondary)
        }
        Spacer(Modifier.height(10.dp))
        Text("What is it? Every one of them is filed and the next one too.", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
        Spacer(Modifier.height(8.dp))
        LazyRow(Modifier.bleed(CARD_INSET), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = CARD_INSET)) {
            items(categories, key = { it.id }) { c -> CategoryChip(c, { actions.fileRecurring(group, c) }) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PendingCard(item: PendingItem, state: InboxState, actions: InboxActions) {
    val txn = item.txn
    // money that comes back belongs to what it was spent on
    var refund by rememberSaveable(txn.id, txn.type) { mutableStateOf(txn.type == TxnType.REFUND) }
    val categories = if (txn.type.isOutflow || refund) state.expense else state.income
    val (icon, tint) = txnIcon(txn, null)
    BalanzCard(onClick = { actions.open(txn.id) }, contentPadding = PaddingValues(start = CARD_INSET, end = CARD_INSET, top = 14.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, tint = tint, container = tint.copy(alpha = 0.12f))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(txn.title(null, LocalRuleNames.current[txn.ruleId]), style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(item.account?.name, formatWhen(txn.occurredAt)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
                    color = Balanz.colors.muted,
                )
            }
            if (txn.needsAmount) Text(txn.note.orEmpty(), style = MaterialTheme.typography.titleMedium, color = Balanz.colors.ink)
            else MoneyText(txn.signedCents(), MaterialTheme.typography.titleLarge, prefix = "", showSign = true, color = if (txn.type.isOutflow) Balanz.colors.ink else Balanz.colors.income)
        }

        txn.foreignAmount?.let {
            Spacer(Modifier.height(10.dp))
            Hint(Icons.Rounded.Schedule, if (txn.needsAmount) "The bank didn't give the amount in rupees" else "$it in the SMS. The rupee amount comes from your balance")
        }

        txn.windowText()?.let {
            Spacer(Modifier.height(10.dp))
            Hint(Icons.Rounded.Schedule, it)
        }

        if (txn.isUnansweredRepeat) {
            Spacer(Modifier.height(12.dp))
            RepeatNotice(repeatText(item.duplicateOf), { actions.removeDuplicate(txn.id) }, { actions.keepBoth(txn.id) })
        }

        if (item.account == null) {
            Spacer(Modifier.height(12.dp))
            Text("Which account was this?", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary)
            Spacer(Modifier.height(8.dp))
            LazyRow(Modifier.bleed(CARD_INSET), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = CARD_INSET)) {
                items(state.accounts, key = { it.id }) { a ->
                    SoftChip(a.name, { actions.account(txn.id, a.id) }, icon = BalanzIcons.account(a.iconKey))
                }
            }
        }

        item.transfer?.let { hint ->
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().background(Balanz.colors.primaryContainer, RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.SwapHoriz, null, tint = Balanz.colors.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    transferHintText(txn, hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.ink,
                    modifier = Modifier.weight(1f),
                )
                SoftChip(if (hint.splits) "Split and link" else "Link", { actions.link(hint) }, selected = true)
            }
        }

        item.cardBill?.let { bill ->
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().background(Balanz.colors.primaryContainer, RoundedCornerShape(14.dp)).padding(12.dp)) {
                Text(cardBillText(txn, bill, item.cardName), style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.ink)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftChip("Yes, leave it out", { actions.cardBill(bill) }, icon = Icons.Rounded.Check, selected = true)
                    SoftChip("No", { actions.notCardBill(bill) }, icon = Icons.Rounded.Close, accent = Balanz.colors.inkSecondary)
                }
            }
        }

        // a category would answer the question above by accident
        if (txn.isUnansweredRepeat) return@BalanzCard
        Spacer(Modifier.height(12.dp))
        if (txn.needsAmount) {
            SoftChip("Add the rupee amount", { actions.open(txn.id) }, icon = Icons.Rounded.Edit, selected = true)
            return@BalanzCard
        }
        LazyRow(Modifier.bleed(CARD_INSET), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = CARD_INSET)) {
            item.category?.let { suggested ->
                item(key = "confirm") { SoftChip("Confirm ${suggested.name}", { actions.category(txn.id, suggested) }, icon = Icons.Rounded.Check, selected = true) }
            }
            item(key = "transfer") { SoftChip("Between my accounts", { actions.transfer(txn.id) }, icon = Icons.Rounded.SwapHoriz, accent = Balanz.colors.inkSecondary) }
            if (!txn.type.isOutflow) item(key = "refund") { SoftChip("Refund", { refund = !refund }, icon = Icons.AutoMirrored.Rounded.Undo, selected = refund, accent = Balanz.colors.inkSecondary) }
            items(categories.filter { it.id != item.category?.id }, key = { it.id }) { c -> CategoryChip(c, { actions.category(txn.id, c) }) }
        }
    }
}

private fun cardBillText(txn: Transaction, bill: CardBill, card: String?): String = when {
    !txn.type.isOutflow -> "Is this your card bill being paid? Then it isn't income."
    bill.received != null -> "Is this the bill for ${card ?: "your card"}? What you bought with the card is already counted."
    else -> "Is this a credit card bill? What you bought with the card is already counted."
}

private fun transferHintText(txn: Transaction, hint: TransferHint): String {
    val other = hint.other
    val charge = "The extra ${formatMoney(hint.feeCents)} looks like a bank charge."
    return when {
        hint.feeCents > 0 && other.type.isOutflow -> "LKR ${formatMoney(other.amountCents)} left ${hint.otherAccount}. $charge"
        hint.feeCents > 0 -> "LKR ${formatMoney(other.amountCents)} arrived in ${hint.otherAccount}. $charge"
        !hint.splits && other.type.isOutflow -> "Same amount left ${hint.otherAccount}"
        !hint.splits -> "Same amount arrived in ${hint.otherAccount}"
        txn.amountCents > other.amountCents -> "LKR ${formatMoney(other.amountCents)} of this may be the transfer ${if (other.type.isOutflow) "from" else "to"} ${hint.otherAccount}"
        else -> "May be part of LKR ${formatMoney(other.amountCents)} unexplained in ${hint.otherAccount}"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnmatchedCard(sms: UnmatchedSms, actions: InboxActions) {
    BalanzCard(contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sms.sender, style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink, modifier = Modifier.weight(1f))
            Text(formatWhen(sms.receivedAt), style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            sms.body,
            style = MaterialTheme.typography.bodyMedium,
            color = Balanz.colors.inkSecondary,
            modifier = Modifier.fillMaxWidth().background(Balanz.colors.surfaceMuted, RoundedCornerShape(14.dp)).padding(12.dp),
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftChip("Teach a rule", { actions.teach(sms.id) }, icon = Icons.Rounded.School, selected = true)
            SoftChip("Find all ${sms.sender} types", { actions.analyse(sms.sender) }, icon = Icons.Outlined.AutoAwesome)
            SoftChip("Dismiss", { actions.dismiss(sms.id) }, icon = Icons.Rounded.Close, accent = Balanz.colors.inkSecondary)
        }
    }
}

@Composable
private fun FormatChangedNotice(c: ChangedSender, onAnalyse: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Balanz.colors.tilePeach, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Rounded.WarningAmber, null, tint = Balanz.colors.warning, modifier = Modifier.padding(end = 10.dp))
        Column {
            Text("${c.sender} may have changed its messages", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
            Text(
                "${if (c.count == 1) "A payment message" else "${c.count} payment messages"} since ${formatWhen(c.since)} didn't fit your rules. Teach the new wording so they're tracked again.",
                style = MaterialTheme.typography.bodyMedium,
                color = Balanz.colors.inkSecondary,
            )
            TextButton(onAnalyse, contentPadding = PaddingValues(0.dp)) { Text("Find the new types", style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun NewSenderCard(g: NewSenderGroup, actions: InboxActions) {
    BalanzCard(contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.AccountBalance, tint = Balanz.colors.primary, container = Balanz.colors.primaryContainer)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("New bank: ${g.sender}", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink)
                Text(
                    listOfNotNull(
                        if (g.count == 1) "1 payment message" else "${g.count} payment messages",
                        g.accountDigits?.let { "account ending $it" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Balanz.colors.muted,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            g.latest.body,
            style = MaterialTheme.typography.bodyMedium,
            color = Balanz.colors.inkSecondary,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth().background(Balanz.colors.surfaceMuted, RoundedCornerShape(14.dp)).padding(12.dp),
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftChip("Add account", { actions.addAccount(g.sender, g.accountDigits) }, icon = Icons.Rounded.Add, selected = true)
            SoftChip("Not a bank", { actions.ignoreSender(g.sender) }, icon = Icons.Rounded.Close, accent = Balanz.colors.inkSecondary)
        }
    }
}

@Composable
private fun Hint(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Balanz.colors.muted, modifier = Modifier.padding(end = 6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp), color = Balanz.colors.muted)
    }
}

private val noticeDate = DateTimeFormatter.ofPattern("d MMM")

@Composable
private fun OlderNotice(state: InboxState, onKeep: () -> Unit) {
    val since = state.cycleStart?.format(noticeDate).orEmpty()
    Notice(
        "${state.olderCount} are from before this month", "Clear them", "Clear older payments?",
        "${state.olderCount} payments from before $since leave the inbox without a category. They stay in History and you can still file any of them later.",
        "Clear", onKeep,
    )
}

@Composable
private fun DismissAllNotice(count: Int, onDismissAll: () -> Unit) = Notice(
    "$count messages no rule reads", "Dismiss all", "Dismiss all $count messages?",
    "They leave the inbox and stay away when you import again. Teach a rule instead if any of them is a payment you want counted.",
    "Dismiss all", onDismissAll,
)

@Composable
private fun Notice(text: String, action: String, question: String, explained: String, confirm: String, onConfirm: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Row(
        Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp).fillMaxWidth()
            .background(Balanz.colors.tilePeach, RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = Balanz.colors.ink,
            modifier = Modifier.weight(1f),
        )
        TextButton({ asking = true }) { Text(action, style = MaterialTheme.typography.labelLarge) }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            containerColor = Color.White,
            title = { Text(question) },
            text = { Text(explained) },
            confirmButton = { TextButton({ asking = false; onConfirm() }) { Text(confirm) } },
            dismissButton = { TextButton({ asking = false }) { Text("Cancel") } },
        )
    }
}

