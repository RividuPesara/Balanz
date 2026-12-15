package com.balanz.core.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.balanz.core.common.formatMoney
import com.balanz.core.designsystem.theme.Balanz

// the cents are greyed out like the 5,980.98 balance in the mockups
@Composable
fun MoneyText(
    cents: Long,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Balanz.colors.ink,
    prefix: String = "LKR ",
    showSign: Boolean = false,
) {
    val formatted = formatMoney(kotlin.math.abs(cents), alwaysShowCents = true)
    val whole = formatted.substringBefore('.')
    val decimals = formatted.substringAfter('.')
    val sign = when {
        !showSign -> if (cents < 0) "-" else ""
        cents < 0 -> "-"
        else -> "+"
    }
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = Balanz.colors.muted, fontSize = style.fontSize * 0.55f)) { append(prefix) }
            append(sign)
            append(whole)
            withStyle(SpanStyle(color = Balanz.colors.muted)) { append(".$decimals") }
        },
        style = style,
        color = color,
        modifier = modifier,
        maxLines = 1,
    )
}
