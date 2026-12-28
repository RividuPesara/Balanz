package com.balanz.core.rules

object TeachHelper {
    data class Mark(val range: IntRange, val token: String)

    val TOKENS = setOf("amount", "balance", "account", "merchant", "*")

    // 31.07.26 is a date, its first half only looks like an amount
    private val money = Regex("""(?<!\d)(?<!\d[./:-])\d[\d,]*\.\d{2}(?![./:-]?\d)|(?<!\S)\.\d{2}(?!\d)""")
    private val masked = Regex("""\d*[Xx*]{3,}\d{3,4}""")

    // ranges index into the normalised sample shown on the teach screen
    fun suggest(text: String): List<IntRange> =
        (money.findAll(text) + masked.findAll(text))
            .map { it.range }
            .sortedBy { it.first }
            .toList()

    // the word under a tap, without the punctuation that usually ends a sentence or wraps a value
    fun wordAt(text: String, offset: Int): IntRange? {
        if (offset !in text.indices || text[offset].isWhitespace()) return null
        var start = offset
        var end = offset
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        while (end < text.lastIndex && !text[end + 1].isWhitespace()) end++
        while (start < end && text[start] in LEADING) start++
        while (end > start && text[end] in TRAILING) end--
        return start..end
    }

    // the smallest span that covers both so tapping a second word extends the selection
    fun span(a: IntRange, b: IntRange): IntRange = minOf(a.first, b.first)..maxOf(a.last, b.last)

    // a new mark replaces any mark it touches
    fun place(marks: List<Mark>, mark: Mark): List<Mark> =
        (marks.filter { it.range.last < mark.range.first || it.range.first > mark.range.last } + mark).sortedBy { it.range.first }

    private const val LEADING = "(\"'"
    private const val TRAILING = ".,;:!?)\"'"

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
