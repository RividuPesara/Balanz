package com.balanz.core.rules

object TemplateCompiler {
    private val TOKEN = Regex("""\{(amount|balance|account|merchant|\*)\}""")
    // cents are optional because some banks send whole amounts like 1,500
    private const val MONEY = """([\d,]+(?:\.\d{1,2})?|\.\d{1,2})"""
    private val WHITESPACE = Regex("""\s+""")

    data class Compiled(val regex: Regex, val tokens: List<String>)

    // positional groups because named groups are unreliable on older android
    fun compile(template: String): Compiled {
        val sb = StringBuilder()
        val tokens = mutableListOf<String>()
        var last = 0
        for (m in TOKEN.findAll(template)) {
            val fixed = template.substring(last, m.range.first)
            sb.append(if (m.groupValues[1] == "amount") beforeAmount(fixed) else afterAmount(fixed, tokens.lastOrNull()))
            when (val t = m.groupValues[1]) {
                "amount" -> { sb.append(MONEY); tokens += t }
                // an overdrawn account is printed with a minus
                "balance" -> { sb.append("(-?" + MONEY.drop(1).replace("|", "|-?")); tokens += t }
                // banks mask with X, x or star depending on the bank
                "account" -> { sb.append("""([\dXx*]+)"""); tokens += t }
                // lazy so the fixed text after a merchant or wildcard still gets to match
                "merchant" -> { sb.append("""(.+?)"""); tokens += t }
                "*" -> { sb.append("""(.*?)"""); tokens += t }
            }
            last = m.range.last + 1
        }
        sb.append(afterAmount(template.substring(last), tokens.lastOrNull()))
        return Compiled(
            Regex(sb.toString(), setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            tokens,
        )
    }

    // any space run in the template matches any space run in the sms
    private fun literal(s: String): String =
        s.split(WHITESPACE).joinToString("""\s+""") { if (it.isEmpty()) "" else Regex.escape(it) }

    private val RUPEES_BEFORE = Regex("""\b(?:LKR|Rs\.?)(\s*)$""", RegexOption.IGNORE_CASE)
    private val RUPEES_AFTER = Regex("""^(\s*)LKR\b""")

    // a rule learned from rupees also reads the same message in another currency
    private fun beforeAmount(fixed: String): String {
        val m = RUPEES_BEFORE.find(fixed) ?: return literal(fixed)
        return literal(fixed.substring(0, m.range.first)) + "(?:${literal(m.value)}|(?:${Currency.CODES})\\s*)"
    }

    private fun afterAmount(fixed: String, token: String?): String {
        val m = RUPEES_AFTER.find(fixed)?.takeIf { token == "amount" } ?: return literal(fixed)
        return "(?:${literal(m.value)}|\\s*(?:${Currency.CODES}))" + literal(fixed.substring(m.range.last + 1))
    }

    private val FEE_LABEL = Regex("""\b(?:fee|charges?|commission|levy|tax|vat)\b[\s:.]*(?:(?:LKR|Rs)\.?\s*)?$""", RegexOption.IGNORE_CASE)
    // a date like 15.11.26 is not money
    private val SHAPE_MONEY = Regex("""(?<![\d.])\d[\d,]*\.\d{2}\b(?!\.\d)|(?<!\S)\.\d{2}\b""")
    private val SHAPE_WORDS = Regex("""\b(debited|credited|withdrawn|withdrawal|deposited|deposit|reversed|reversal|refund(?:ed)?|failed|declined|otp)\b""", RegexOption.IGNORE_CASE)

    // a loose wildcard may only stand in for words, never for another amount or a word that flips the meaning
    fun shapeHolds(template: String, compiled: Compiled, groups: List<String>): Boolean {
        val fixed = TOKEN.replace(template, " ").lowercase()
        val starts = TOKEN.findAll(template).map { it.range.first }.toList()
        return compiled.tokens.withIndex().all { (i, t) ->
            if (t != "*" && t != "merchant") return@all true
            val part = groups[i + 1]
            if (t == "merchant" && ShopName.isName(part)) return@all true
            // a fee named as one cannot be mistaken for the amount
            if (FEE_LABEL.containsMatchIn(template.substring(0, starts[i]))) return@all true
            !SHAPE_MONEY.containsMatchIn(part) && SHAPE_WORDS.findAll(SecretCode.withoutWarning(part)).all { it.value.lowercase() in fixed }
        }
    }

    fun match(template: String, compiled: Compiled, text: String): MatchResult? =
        compiled.regex.matchEntire(text)?.takeIf { shapeHolds(template, compiled, it.groupValues) }

    // low counts mean a template loose enough to swallow unrelated messages
    fun fixedCharCount(template: String): Int =
        TOKEN.replace(template, "").count { !it.isWhitespace() }
}
