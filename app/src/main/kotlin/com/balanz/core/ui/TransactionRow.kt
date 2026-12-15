package com.balanz.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.StatusPill
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.parseHex
import com.balanz.core.model.Category
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun TxnType.label(): String = when (this) {
    TxnType.EXPENSE -> "Expense"
    TxnType.INCOME -> "Income"
    TxnType.TRANSFER_OUT -> "Transfer out"
    TxnType.TRANSFER_IN -> "Transfer in"
    TxnType.UNKNOWN_IN -> "Unexplained money in"
    TxnType.UNKNOWN_OUT -> "Unexplained money out"
}

val TxnType.isTransfer: Boolean get() = this == TxnType.TRANSFER_IN || this == TxnType.TRANSFER_OUT

fun Transaction.signedCents(): Long = if (type.isOutflow) -amountCents else amountCents

fun Transaction.title(category: Category?): String =
    merchant?.takeIf { it.isNotBlank() } ?: note?.takeIf { it.isNotBlank() } ?: category?.name ?: type.label()

private val dayTime = DateTimeFormatter.ofPattern("d MMM, HH:mm")
private val dayOnly = DateTimeFormatter.ofPattern("EEE d MMM")

fun formatWhen(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String = Instant.ofEpochMilli(millis).atZone(zone).format(dayTime)

fun dayHeading(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> date.format(dayOnly)
}

// an inferred gap only says the money moved some time between two balance messages
fun Transaction.windowText(): String? {
    val start = windowStart ?: return null
    return "Sometime between ${formatWhen(start)} and ${formatWhen(occurredAt)}"
}

@Composable
fun txnIcon(txn: Transaction, category: Category?): Pair<ImageVector, Color> = when {
    category != null && !txn.type.isTransfer -> BalanzIcons.category(category.iconKey) to parseHex(category.colorHex)
    txn.type.isTransfer -> Icons.Rounded.SwapHoriz to Balanz.colors.primary
    txn.type == TxnType.UNKNOWN_IN || txn.type == TxnType.UNKNOWN_OUT -> Icons.Rounded.HelpOutline to Balanz.colors.warning
    txn.type.isOutflow -> Icons.AutoMirrored.Rounded.TrendingDown to Balanz.colors.expense
    else -> Icons.AutoMirrored.Rounded.TrendingUp to Balanz.colors.income
}

@Composable
fun TransactionRow(
    txn: Transaction,
    category: Category?,
    accountName: String?,
    modifier: Modifier = Modifier,
    showDate: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val (icon, tint) = txnIcon(txn, category)
    val time = if (showDate) formatWhen(txn.occurredAt) else formatWhen(txn.occurredAt).substringAfter(", ")
    ListRow(
        title = txn.title(category),
        subtitle = listOfNotNull(accountName, time).joinToString(" · "),
        modifier = modifier,
        leading = { IconBadge(icon, tint = tint, container = tint.copy(alpha = 0.12f)) },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                MoneyText(
                    txn.signedCents(),
                    MaterialTheme.typography.titleSmall,
                    prefix = "",
                    showSign = true,
                    color = if (txn.type.isOutflow) Balanz.colors.ink else Balanz.colors.income,
                )
                if (txn.status == TxnStatus.PENDING) {
                    Spacer(Modifier.height(4.dp))
                    StatusPill("To review", Balanz.colors.warning)
                }
            }
        },
        onClick = onClick,
    )
}
