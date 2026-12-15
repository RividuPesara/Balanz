package com.balanz.core.rules

object TeachHelper {
    data class Mark(val range: IntRange, val token: String)

    val TOKENS = setOf("amount", "balance", "account", "merchant", "*")

    private val money = Regex("""\d[\d,]*\.\d{2}""")
    private val masked = Regex("""\d*[Xx*]{3,}\d{3,4}""")

    // ranges index into the normalised sample shown on the teach screen
    fun suggest(text: String): List<IntRange> =
        (money.findAll(text) + masked.findAll(text))
            .map { it.range }
            .sortedBy { it.first }
            .toList()

    fun buildTemplate(sample: String, marks: List<Mark>): String {
        val sorted = marks.sortedBy { it.range.first }
        sorted.forEach { require(it.token in TOKENS) { "unknown token ${it.token}" } }
        // overlapping marks would cut the same text twice and corrupt the template
        sorted.zipWithNext().forEach { (a, b) ->
            require(a.range.last < b.range.first) { "marks overlap at ${b.range.first}" }
        }

        val sb = StringBuilder()
        var last = 0
        sorted.forEach { mk ->
            sb.append(sample, last, mk.range.first)
            sb.append("{${mk.token}}")
            last = mk.range.last + 1
        }
        sb.append(sample.substring(last))
        return sb.toString()
    }
}
