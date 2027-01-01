package com.balanz.core.rules

object SecretCode {
    private const val KEY = """(?:otps?|pin|passwords?|passcode|(?:verification|security|authentication|access|one[- ]time) (?:code|pin|password))"""
    private const val CODE = """(?<![\w*#.,@/-])(?:\d{4,8}|\d{3}[ -]\d{3})(?![\w/.,-]?\d)"""

    // numbers a payment message always has, which must not be taken for a code
    private val KNOWN_NUMBERS = Regex(
        """\d{1,4}[/.-]\d{1,2}[/.-]\d{2,4}|\d{1,2}:\d{2}(?::\d{2})?|\d[\d,]*\.\d{1,2}|\b(?i:rs|lkr|usd)\.?\s*[\d,]+""" +
            """|\b(?i:card|a/?c|account|acc)(?: (?:no|number|ending)(?: with)?)?[.:#]?\s*\d+|\bending\s+(?:with\s+)?#?\d+""" +
            """|\b(?i:call|dial|tel|hotline|hot line|centre|center)\W*\d+|\b(?i:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\W+\d{4}""",
    )
    private val CARRIES = Regex(
        """\b$KEY\s+$CODE|\b$KEY\b.{0,120}?(?:\bis|:|-|=)\s*$CODE|$CODE\s+(?:is|as)\b.{0,60}?\b$KEY\b|$CODE\W+(?:your\s+)?$KEY\b""" +
            """|\b(?:use|enter)\s+(?:the\s+)?(?:code\s+)?$CODE\s+(?:to|as|for)\b""",
        RegexOption.IGNORE_CASE,
    )
    // a bare transaction number is left out, the code for a transaction can be written the same way
    private val REFERENCE = Regex("""\b(?:ref(?:erence)?(?:\s*(?:no|number|id))?|(?:txn|transaction|trace)\s*(?:no|number|id))\b\W{0,3}(?:is\s+)?\d+""", RegexOption.IGNORE_CASE)
    private val SHORT_LIVED = Regex("""\bcode\W+$CODE.*\bvalid\b.*\b(?:min|sec)""", RegexOption.IGNORE_CASE)
    private val WARNING = Regex("""\b(?:do not|don'?t|never|not to|please avoid)\s+(?:share|disclose|reveal|give|tell)\b[^.]{0,30}?\b$KEY\b(?:[^.]{0,20}\b(?:anyone|others|anybody)\b)?""", RegexOption.IGNORE_CASE)
    // the code can come first with only the warning saying what it is
    private val BEFORE_WARNING = Regex("""^\W*$CODE\W+(?:please\s+)?(?:${WARNING.pattern})|\b(?:your|the)\s+code\W{1,3}(?:is\s+)?$CODE.*(?:${WARNING.pattern})""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val WORD = Regex("""\b$KEY\b""", RegexOption.IGNORE_CASE)

    fun isAboutCodes(keyword: String): Boolean = WORD.matches(keyword.trim())

    fun isIn(text: String): Boolean {
        val numbers = KNOWN_NUMBERS.replace(text, " ~ ")
        if (BEFORE_WARNING.containsMatchIn(numbers)) return true
        // a warning at the end of a payment can be followed by its reference number, which is no code
        val rest = WARNING.find(numbers)?.range?.last?.let { end -> numbers.take(end + 1) + REFERENCE.replace(numbers.drop(end + 1), " ~ ") } ?: numbers
        return CARRIES.containsMatchIn(rest) || SHORT_LIVED.containsMatchIn(rest)
    }

    // some banks end every payment with a warning not to share codes
    fun withoutWarning(text: String): String = WARNING.replace(text, " ")
}
