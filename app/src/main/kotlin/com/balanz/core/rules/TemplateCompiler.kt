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
            sb.append(literal(template.substring(last, m.range.first)))
            when (val t = m.groupValues[1]) {
                "amount", "balance" -> { sb.append(MONEY); tokens += t }
                // banks mask with X, x or star depending on the bank
                "account" -> { sb.append("""([\dXx*]+)"""); tokens += t }
                // lazy so the fixed text after a merchant or wildcard still gets to match
                "merchant" -> { sb.append("""(.+?)"""); tokens += t }
                "*" -> { sb.append("""(.*?)"""); tokens += t }
            }
            last = m.range.last + 1
        }
        sb.append(literal(template.substring(last)))
        return Compiled(
            Regex(sb.toString(), setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            tokens,
        )
    }

    // any space run in the template matches any space run in the sms
    private fun literal(s: String): String =
        s.split(WHITESPACE).joinToString("""\s+""") { if (it.isEmpty()) "" else Regex.escape(it) }

    private val SHAPE_MONEY = Regex("""\d[\d,]*\.\d{2}\b|(?<!\S)\.\d{2}\b""")
    private val SHAPE_WORDS = Regex("""\b(debited|credited|withdrawn|withdrawal|deposited|deposit|reversed|reversal|refund(?:ed)?|failed|declined|otp)\b""", RegexOption.IGNORE_CASE)

    // a loose wildcard may only stand in for words, never for another amount or a word that flips the meaning
    fun shapeHolds(template: String, compiled: Compiled, groups: List<String>): Boolean {
        val fixed = TOKEN.replace(template, " ").lowercase()
        return compiled.tokens.withIndex().all { (i, t) ->
            if (t != "*" && t != "merchant") return@all true
            val part = groups[i + 1]
            !SHAPE_MONEY.containsMatchIn(part) && SHAPE_WORDS.findAll(part).all { it.value.lowercase() in fixed }
        }
    }

    fun match(template: String, compiled: Compiled, text: String): MatchResult? =
        compiled.regex.matchEntire(text)?.takeIf { shapeHolds(template, compiled, it.groupValues) }

    // low counts mean a template loose enough to swallow unrelated messages
    fun fixedCharCount(template: String): Int =
        TOKEN.replace(template, "").count { !it.isWhitespace() }
}
