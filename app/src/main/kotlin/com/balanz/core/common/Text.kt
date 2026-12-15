package com.balanz.core.common

import java.math.BigDecimal

private val WHITESPACE = Regex("""\s+""")

// multipart sms and bank line breaks arrive with uneven spacing
fun normalize(body: String): String = body.replace(WHITESPACE, " ").trim()

// BigDecimal avoids float rounding and throws on more than two decimals instead of guessing
fun String.toCents(): Long =
    BigDecimal(replace(",", "")).movePointRight(2).longValueExact()

fun String.toCentsOrNull(): Long? = trim().takeIf { it.isNotEmpty() }?.let { runCatching { it.toCents() }.getOrNull() }
