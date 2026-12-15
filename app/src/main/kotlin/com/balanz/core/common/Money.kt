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

fun formatLkr(cents: Long): String = "LKR ${formatMoney(cents)}"
