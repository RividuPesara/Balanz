package com.balanz.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.balanz.core.common.toCents
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz

@Immutable
data class AccountDraft(
    val name: String = "",
    val iconKey: String = "bank",
    val sender: String = "",
    val suffix: String = "",
    val balance: String = "",
) {
    val nameError: String? get() = if (name.isBlank()) "Give the account a name" else null

    val suffixError: String?
        get() = if (suffix.isNotEmpty() && (suffix.length !in 3..4 || !suffix.all(Char::isDigit))) "Use the last 3 or 4 digits" else null

    val balanceCents: Long? get() = balance.trim().takeIf { it.isNotEmpty() }?.let { runCatching { it.toCents() }.getOrNull() }

    val balanceError: String? get() = if (balance.isNotBlank() && balanceCents == null) "Enter an amount like 12,500.00" else null

    val isValid: Boolean get() = nameError == null && suffixError == null && balanceError == null
}

@Composable
fun AccountForm(
    draft: AccountDraft,
    onChange: (AccountDraft) -> Unit,
    modifier: Modifier = Modifier,
    showErrors: Boolean = false,
    showBalance: Boolean = true,
    senderTrailing: @Composable (() -> Unit)? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BalanzIcons.accounts.forEach { (key, icon) ->
                val active = key == draft.iconKey
                Surface(
                    selected = active,
                    onClick = { onChange(draft.copy(iconKey = key)) },
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier.semantics { contentDescription = BalanzIcons.accountLabels[key].orEmpty() },
                ) {
                    IconBadge(
                        icon,
                        size = 48.dp,
                        tint = if (active) Color.White else Balanz.colors.ink,
                        container = if (active) Balanz.colors.primary else Balanz.colors.surfaceMuted,
                    )
                }
            }
        }
        BalanzTextField(
            draft.name, { onChange(draft.copy(name = it)) }, "Name",
            placeholder = "BOC Main",
            isError = showErrors && draft.nameError != null,
            supporting = if (showErrors) draft.nameError else null,
        )
        BalanzTextField(
            draft.sender, { onChange(draft.copy(sender = it)) }, "SMS sender",
            placeholder = "BOC",
            supporting = "Leave empty for cash or accounts with no SMS",
        )
        senderTrailing?.invoke()
        BalanzTextField(
            draft.suffix, { onChange(draft.copy(suffix = it.filter(Char::isDigit).take(4))) }, "Account number ending",
            placeholder = "345",
            keyboardType = KeyboardType.Number,
            isError = draft.suffixError != null,
            supporting = draft.suffixError ?: "Needed when one bank sends SMS for several accounts",
        )
        if (showBalance) {
            BalanzTextField(
                draft.balance, { onChange(draft.copy(balance = it)) }, "Current balance",
                placeholder = "Optional",
                prefix = "LKR ",
                keyboardType = KeyboardType.Decimal,
                isError = draft.balanceError != null,
                supporting = draft.balanceError ?: "The next SMS with a balance fills this in anyway",
            )
        }
        Text(
            "Balanz records payments from the senders you add here. A message that looks like it's from another bank is kept in the inbox so you can add that bank too.",
            style = MaterialTheme.typography.bodySmall,
            color = Balanz.colors.muted,
        )
    }
}
