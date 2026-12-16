package com.balanz.feature.rules

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Direction
import com.balanz.core.rules.RuleValidator

fun Direction.label(): String = when (this) {
    Direction.OUT -> "Money out"
    Direction.IN -> "Money in"
    Direction.IGNORE -> "Ignore"
}

fun Direction.icon(): ImageVector = when (this) {
    Direction.OUT -> Icons.AutoMirrored.Rounded.TrendingDown
    Direction.IN -> Icons.AutoMirrored.Rounded.TrendingUp
    Direction.IGNORE -> Icons.Rounded.VisibilityOff
}

@Composable
fun Direction.tint(): Color = when (this) {
    Direction.OUT -> Balanz.colors.expense
    Direction.IN -> Balanz.colors.income
    Direction.IGNORE -> Balanz.colors.muted
}

fun RuleValidator.Issue.message(): String = when (this) {
    RuleValidator.Issue.MissingAmount -> "Mark the amount in the message"
    is RuleValidator.Issue.DuplicateToken -> "The ${tokenLabel(token).lowercase()} is marked more than once"
    RuleValidator.Issue.TooGeneric -> "Too little fixed text, so it could match almost anything. Mark fewer parts"
    RuleValidator.Issue.DoesNotMatchSample -> "The template no longer matches the sample message"
    RuleValidator.Issue.InvalidPattern -> "The template can't be read"
    RuleValidator.Issue.LooseWildcard -> "A skipped part hides an amount or a word like credited. Mark it instead of skipping it"
    RuleValidator.Issue.AutoConfirmNeedsCategory -> "Auto-confirm needs a default category"
}

val TOKEN_ORDER = listOf("amount", "balance", "account", "merchant", "*")

fun tokenLabel(token: String): String = when (token) {
    "amount" -> "Amount"
    "balance" -> "Balance"
    "account" -> "Account"
    "merchant" -> "Merchant"
    else -> "Changes"
}

@Composable
fun tokenColor(token: String): Color = when (token) {
    "amount" -> Balanz.colors.primary
    "balance" -> Balanz.colors.income
    "account" -> Balanz.colors.warning
    "merchant" -> Color(0xFF8B5CF6)
    else -> Balanz.colors.muted
}
