package com.balanz.core.rules

// messages that quote an amount but move no money, checked before any rule can book them
object NotPayment {
    enum class Reason { DECLINED, PENDING, REMINDER, PROMOTION, BALANCE_ONLY, OTP }

    private fun words(vararg p: String) = Regex(p.joinToString("|"), RegexOption.IGNORE_CASE)

    private val OTP = words("""\botps?\b""", """one[- ]?time (?:password|pin)""", """verification code""")
    private val DECLINED = words(
        """\bdeclined?\b""", """\bunsuccessful\b""", """\bfailed\b""", """\brejected\b""",
        """insufficient (?:funds|balance)""", """could not be (?:completed|processed)""", """was not (?:successful|completed)""",
    )
    private val PENDING = words("""\bpending\b""", """\bon hold\b""", """pre-?authori[sz]ation""", """temporarily (?:held|blocked|reserved)""")

    // a due date alone can sit inside a real payment, so these only count when nothing says money moved
    private val DUE = words(
        """\b(?:is|are) due\b""", """\bdue (?:on|date|by)\b""", """please (?:pay|settle)""", """kindly (?:pay|settle)""",
        """pay (?:the|your) (?:outstanding|balance|bill|dues)""",
    )
    private val REMINDER = words(
        """\boverdue\b""", """\bin arrears\b""", """minimum (?:amount|payment) due""", """ignore if (?:already )?paid""",
        """will be (?:auto[- ]?)?(?:debited|deducted|charged|renewed)""", """statement is ready""",
        """\bdisconnect""", """\breconnect""", """\bbarred\b""", """to avoid (?:disconnection|suspension|interruption)""",
    )
    private val PROMOTION = words("""\bpromo(?:tion|tional)?\b""", """special offer""", """\boffer valid\b""", """congratulations""", """\bwin (?:up to|a|an)\b""")
    private val BALANCE_ONLY = words("""(?:available|current|avl\.?) bal(?:ance)? (?:is|:)""", """balance enquiry""")

    private val MOVED = words(
        """\b(?:debited|deducted|credited|deposited|withdrawn|spent|received|transferred|sent|charged|refunded|reversed|paid|purchased)\b""",
    )
    private val MONEY_WORD = words("""\b(?:debit|credit|purchase|payment|withdraw\w*|deposit\w*|transfer\w*|txn|transaction)\b""")

    fun reason(message: String): Reason? {
        if (SecretCode.isIn(message)) return Reason.OTP
        return said(SecretCode.withoutWarning(ShopName.mask(message)))
    }

    private fun said(text: String): Reason? = when {
        OTP.containsMatchIn(text) -> Reason.OTP
        DECLINED.containsMatchIn(text) -> Reason.DECLINED
        PENDING.containsMatchIn(text) -> Reason.PENDING
        REMINDER.containsMatchIn(text) -> Reason.REMINDER
        DUE.containsMatchIn(text) && !MOVED.containsMatchIn(text) -> Reason.REMINDER
        PROMOTION.containsMatchIn(text) -> Reason.PROMOTION
        BALANCE_ONLY.containsMatchIn(text) && !MONEY_WORD.containsMatchIn(text) && !MOVED.containsMatchIn(text) -> Reason.BALANCE_ONLY
        else -> null
    }
}
