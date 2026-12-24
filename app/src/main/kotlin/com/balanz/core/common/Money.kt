package com.balanz.core.common

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

// fixed symbols so a phone set to another locale never swaps the comma and the dot
private val SYMBOLS = DecimalFormatSymbols(Locale.US)

fun formatMoney(cents: Long, alwaysShowCents: Boolean = false): String {
    val value = BigDecimal.valueOf(cents, 2)
    val pattern = if (alwaysShowCents || cents % 100 != 0L) "#,##0.00" else "#,##0"
    return DecimalFormat(pattern, SYMBOLS).format(value)
}

const val MAX_AMOUNT_CENTS = 1_000_000_000_000_00L

// what is wrong with a typed amount, null when it can be used
fun amountProblem(text: String): String? {
    val value = text.replace(",", "").trim().toBigDecimalOrNull()
    return when {
        value == null || value.signum() <= 0 -> "Enter an amount above zero"
        value > BigDecimal.valueOf(MAX_AMOUNT_CENTS, 2) -> "That amount is too large"
        value.stripTrailingZeros().scale() > 2 -> "Use at most two decimal places"
        else -> null
    }
}

fun formatLkr(cents: Long): String = "LKR ${formatMoney(cents)}"
