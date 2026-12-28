package com.balanz.core.rules

object BankText {
    private val AMOUNT = Regex("""(?:rs|lkr|usd)\.?\s*(?:\d[\d,]*(?:\.\d{1,2})?|\.\d{1,2})|\d[\d,]*\.\d{2}\b""", RegexOption.IGNORE_CASE)
    private val ACTION = Regex("""\b(debit(?:ed)?|credit(?:ed)?|withdr[ae]wa?l?n?|deposit(?:ed)?|purchase|payment|paid|transfer(?:red)?|txn|transaction|spent|received|charged|pmt|trf)\b""", RegexOption.IGNORE_CASE)
    private val MASKED = Regex("""\d*[Xx*]{2,}(\d{3,4})\b""")
    private val NUMBERED = Regex("""\b(?:a/?c|acc(?:ount)?|card)\.?\s*(?:no\.?|number|ending(?:\s+with)?)?\s*[:#-]?\s*(\d{6,})""", RegexOption.IGNORE_CASE)
    private val ACCOUNT_WORD = Regex("""\b(a/?c|account|card)\b""", RegexOption.IGNORE_CASE)

    private val ADVERT = Regex("""\b(play store|app store|app ?gallery|download (?:it|the|our|now|via)|stay tuned|grand prize|special offer|offer valid|win (?:up to|a|an)|t&cs? apply)\b""", RegexOption.IGNORE_CASE)

    private val REFUND = Regex("""\b(?:refund(?:ed)?|revers(?:ed|al)|charge\s?back)\b""", RegexOption.IGNORE_CASE)

    fun isRefund(text: String): Boolean = REFUND.containsMatchIn(text)

    // an amount alone is too loose since offers quote prices, so a word that moves money must be there too
    // a declined payment or a reminder quotes money too but is never one
    fun looksLikeMoney(text: String): Boolean = AMOUNT.containsMatchIn(text) && ACTION.containsMatchIn(text) && NotPayment.reason(text) == null

    fun looksLikeBank(text: String): Boolean = looksLikeMoney(text) && (accountDigits(text) != null || ACCOUNT_WORD.containsMatchIn(text))

    fun isAdvert(text: String): Boolean =
        ADVERT.containsMatchIn(text) && !looksLikeMoney(text) && accountDigits(text) == null && NotPayment.reason(text).let { it == null || it == NotPayment.Reason.PROMOTION }

    // only the last few digits are compared with an account suffix
    fun accountDigits(text: String): String? =
        MASKED.find(text)?.groupValues?.get(1) ?: NUMBERED.find(text)?.groupValues?.get(1)?.takeLast(4)
}
