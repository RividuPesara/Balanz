package com.balanz.core.rules

object TemplateCompiler {
    private val TOKEN = Regex("""\{(amount|balance|account|merchant|\*)\}""")
    // cents are optional because some banks send whole amounts like 1,500
    private const val MONEY ="""([\d,]+(?:\.\d{1,2})?)"""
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
                "*" -> sb.append(""".*?""")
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

    // low counts mean a template loose enough to swallow unrelated messages
    fun fixedCharCount(template: String): Int =
        TOKEN.replace(template, "").count { !it.isWhitespace() }
}
