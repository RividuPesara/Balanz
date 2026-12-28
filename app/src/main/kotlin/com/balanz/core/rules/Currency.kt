package com.balanz.core.rules

object Currency {
    const val CODES = "USD|EUR|GBP|AUD|CAD|NZD|SGD|INR|AED|SAR|QAR|KWD|OMR|BHD|JPY|CNY|HKD|KRW|MYR|THB|MVR|CHF|SEK|NOK|DKK|PKR|BDT"

    private val BEFORE = Regex("""\b($CODES)\s*$""")
    private val AFTER = Regex("""^\s*($CODES)\b""")

    private val AMOUNT = Regex("""\b($CODES)\s*\d|\d\.\d{2}\s*($CODES)\b""")

    fun foreignIn(text: String): String? = AMOUNT.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }

    // the code printed next to an amount when it is not rupees
    fun beside(text: String, amount: IntRange): String? =
        (BEFORE.find(text.substring(0, amount.first)) ?: AFTER.find(text.substring(amount.last + 1)))?.groupValues?.get(1)
}
