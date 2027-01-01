package com.balanz.core.rules

// a shop can be called anything, so its name is found first and never read as part of the message
object ShopName {
    const val PLACEHOLDER = "SHOP"

    private const val INTRO = """(?:(?<![\w/])(?:at|At|AT)\s+|(?<![^\s(])@\s*|\b(?i:location|merchant|shop|store|payee)\s*:\s*|\bAC\s+[*Xx.\d]+\s+for\s+)"""
    private const val NAME = """((?!\p{Ll})[\p{L}\d][^\[\]]{0,160}?)"""
    private const val CURRENCY = """(?:LKR|Rs\.?|${Currency.CODES})"""
    private val SPAN = Regex(
        INTRO + NAME + """(?=""" +
            """\s+(?:on|for|from|has|have|was|is|are|will|with|via|using|through|against|dated)\b""" +
            """|\s+(?:From|To)\s+A/?[Cc]\b""" +
            """|\s+(?:Avl|Avail|Available|AvlBal|Av\.?\s?Bal|Bal|Balance|Enq|Call)\b""" +
            """|\s+(?:Term ID|[A-Z][a-z]+)\s?:""" +
            """|\s+$CURRENCY\s*[\d.]""" +
            """|\s+\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}""" +
            """|\s+-\s+(?=\d|[A-Z][a-z]+\s+[a-z])""" +
            """|\s+-\s*(?:$|Get\b)""" +
            """|\s*,\s*[A-Z][a-z]+\s?[(:.]""" +
            """|\s*\.\s*(?=[A-Z][a-z]|LKR|Rs|ATM\b)""" +
            """|\)?\s*[.,-]?\s*$)""",
    )

    private val NOT_A_NAME = Regex("""^(?:\d{1,2}:\d{2}|\d{1,2}\s?[AaPp][Mm]\b|$CURRENCY\s*[\d.]|[\d.,]+\s?%)""")
    private val STATUS = """declined?|unsuccessful|failed|rejected|cancell?ed|pending|on hold|revers(?:ed|al)|refund(?:ed)?|debited|credited|withdrawn|withdrawal|deposit(?:ed)?"""
    private val SENTENCE = Regex("""\b(?:is|was|has|have|are|will|were|been|be|due|$STATUS)\b""")
    private val ENDS_WITH_STATUS = Regex("""\b(?:$STATUS)\W*$""", RegexOption.IGNORE_CASE)
    // a payment that did not go through is said in capitals too, no shop is called that
    private val NOT_THROUGH = Regex(
        """\b(?:declined?|unsuccessful|rejected|failed|insufficient\s+(?:funds|balance)|(?:pending|awaiting)\s+(?:authori[sz]ation|approval)|pre-?authori[sz]ation|not\s+(?:successful|completed|approved))\b""",
        RegexOption.IGNORE_CASE,
    )
    private val HOLDS_CODE = Regex("""\b(?:otp|pin|code|password)\W*\d{4,8}\b""", RegexOption.IGNORE_CASE)
    private val MONEY = Regex("""\d[\d,]*\.\d{2}\b""")
    private val COUNTRY = Regex("""\s*,?\s+LKA?$""")

    // banks print names in capitals, so a status in small letters or at the end belongs to the bank
    fun isName(text: String): Boolean {
        val name = text.trim()
        if (name.none(Char::isLetter) || NOT_A_NAME.containsMatchIn(name)) return false
        if (SENTENCE.containsMatchIn(name) || ENDS_WITH_STATUS.containsMatchIn(name) || NOT_THROUGH.containsMatchIn(name) || HOLDS_CODE.containsMatchIn(name)) return false
        return MONEY.findAll(name).all { it.range.first == 0 && name.getOrNull(it.range.last + 1) == ' ' }
    }

    fun find(text: String): IntRange? =
        SPAN.findAll(text).mapNotNull { it.groups[1]?.range }.firstOrNull { isName(text.substring(it)) }

    fun mask(text: String): String = find(text)?.let { text.replaceRange(it, PLACEHOLDER) } ?: text

    // the country is only worth keeping when it is another one
    fun tidy(name: String): String = name.trim().replace(COUNTRY, "").ifEmpty { name.trim() }
}
