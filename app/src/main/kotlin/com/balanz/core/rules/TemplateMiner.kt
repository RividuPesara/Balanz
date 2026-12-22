package com.balanz.core.rules

import com.balanz.core.common.normalize
import com.balanz.core.model.Direction

data class MinedType(
    val name: String,
    val template: String,
    val direction: Direction,
    val messages: List<String>,
    val problem: Problem?,
    // false when the wording points both ways and the user has to choose
    val directionClear: Boolean = true,
) {
    enum class Problem { MANY_AMOUNTS, UNSAFE, OVERLAPS }

    val count: Int get() = messages.size
    val sample: String get() = messages.first()
}

// groups a sender's messages by shape and drafts a template per group, in the spirit of spell and drain log parsing
object TemplateMiner {

    enum class Kind { MONEY, ACCOUNT, DATE, TIME, NUMBER }

    data class Tok(val text: String, val kind: Kind?, val space: Boolean) {
        val key: String = kind?.let { "<$it>" } ?: text.lowercase()
    }

    private sealed interface P {
        val space: Boolean
        val key: String?
    }

    private data class Fixed(val text: String, override val space: Boolean) : P {
        override val key: String = text.lowercase()
    }

    // a stretch that changes between messages, text says words changed and empty says it was sometimes missing
    private data class Gap(val kinds: Set<Kind>, val text: Boolean, val empty: Boolean, override val space: Boolean) : P {
        override val key: String? = if (!text && !empty && kinds.size == 1) "<${kinds.single()}>" else null
    }

    private class Cluster(val anchors: Set<String>, var pattern: List<P>, val messages: MutableList<String>)

    private const val MONTHS = "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec"

    // values are masked before comparing so a new amount or date never looks like a new kind of message
    private val MASK = Regex(
        """(\d{1,4}[/.\-]\d{1,2}[/.\-]\d{2,4}|\d{1,2}[ \-](?i:$MONTHS)[a-z]*[ \-,]*\d{2,4})""" +
            """|(\d{1,2}:\d{2}(?::\d{2})?(?:\s?[AaPp][Mm])?)""" +
            """|(\d*[Xx*]{2,}\d{2,4})""" +
            """|(\d[\d,]*\.\d{2}(?!\d)|(?<=(?i:rs|lkr|usd)\.?\s?)\d[\d,]*)""" +
            """|(\d+)""",
    )
    private val GROUP_KINDS = listOf(Kind.DATE, Kind.TIME, Kind.ACCOUNT, Kind.MONEY, Kind.NUMBER)
    private val WORD = Regex("""\S+""")
    private val LETTERS = Regex("""[^a-z]+""")

    // words that change what a message means, two messages that differ in these are never the same type
    private val ANCHORS = setOf(
        "debit", "debited", "credit", "credited", "withdrawal", "withdrawn", "withdraw", "deposit", "deposited",
        "reversal", "reversed", "refund", "refunded", "transfer", "transferred", "payment", "paid", "purchase",
        "pos", "atm", "failed", "declined", "unsuccessful", "otp", "ceft", "slips", "cheque", "interest", "fee",
        "charge", "charges", "salary", "received", "sent", "standing", "loan", "spent",
    )
    private val OUT_WORDS = setOf("debit", "debited", "withdrawal", "withdrawn", "purchase", "paid", "payment", "pos", "atm", "spent", "charged", "sent", "fee", "charges")
    private val IN_WORDS = setOf("credit", "credited", "deposit", "deposited", "received", "salary", "interest", "refund", "refunded", "reversal", "reversed")
    private val LEFT_WORDS = setOf("debit", "debited", "withdrawal", "withdrawn", "purchase", "spent", "charged", "sent")
    private val BALANCE_WORDS = Regex("""bal|avl|available""")
    private val MERCHANT_BEFORE = setOf("at", "to", "from")
    private val ACCOUNT_BEFORE = setOf("ending", "no", "a/c", "account", "acc", "card")

    const val SIMILARITY = 0.6

    fun tokenize(text: String): List<Tok> {
        val out = mutableListOf<Tok>()
        fun spaced(at: Int) = at > 0 && text[at - 1].isWhitespace()
        fun words(from: Int, to: Int) {
            WORD.findAll(text.substring(from, to)).forEach { w -> out += Tok(w.value, null, spaced(from + w.range.first)) }
        }
        var i = 0
        MASK.findAll(text).forEach { m ->
            words(i, m.range.first)
            val found = GROUP_KINDS[(1..GROUP_KINDS.size).first { m.groups[it] != null } - 1]
            // a plain number right after words like ending or account no is the account itself
            val kind = if (found == Kind.NUMBER && out.lastOrNull()?.key?.trim('.', ':', '#') in ACCOUNT_BEFORE) Kind.ACCOUNT else found
            out += Tok(m.value, kind, spaced(m.range.first))
            i = m.range.last + 1
        }
        words(i, text.length)
        return out
    }

    private fun anchors(text: String): Set<String> = text.lowercase().split(LETTERS).filter { it in ANCHORS }.toSet()

    fun mine(bodies: List<String>): List<MinedType> {
        val clusters = mutableListOf<Cluster>()
        bodies.map(::normalize).filter { it.isNotEmpty() }.distinct().forEach { text ->
            val toks = tokenize(text)
            val a = anchors(text)
            val best = clusters.filter { it.anchors == a }.maxByOrNull { similarity(it.pattern, toks) }
            if (best != null && similarity(best.pattern, toks) >= SIMILARITY) {
                best.pattern = merge(best.pattern, toks)
                best.messages += text
            } else {
                clusters += Cluster(a, toks.map { if (it.kind == null) Fixed(it.text, it.space) else Gap(setOf(it.kind), false, false, it.space) }, mutableListOf(text))
            }
        }
        val drafts = clusters.map { c ->
            val (template, manyAmounts) = template(c.pattern)
            val hasAmount = "{amount}" in template
            val direction = if (!hasAmount && c.pattern.none { it is Gap && Kind.MONEY in it.kinds }) Direction.IGNORE to true else direction(c.messages.first())
            Triple(c, template, if (manyAmounts) MinedType.Problem.MANY_AMOUNTS else null) to direction
        }
        return drafts.map { (t, side) ->
            val (direction, clear) = side
            val (c, template, early) = t
            val problem = early ?: when {
                !safe(template, direction, c.messages) -> MinedType.Problem.UNSAFE
                drafts.any { (o, _) -> o.first !== c && fitsAny(template, o.first.messages) } -> MinedType.Problem.OVERLAPS
                else -> null
            }
            MinedType(name(c.pattern, direction), template, direction, c.messages.toList(), problem, clear)
        }.sortedByDescending { it.count }
    }

    private fun similarity(pattern: List<P>, toks: List<Tok>): Double {
        val matched = lcs(pattern.map { it.key }, toks.map { it.key }).size
        return matched.toDouble() / maxOf(pattern.count { it.key != null }, toks.size, 1)
    }

    // index pairs of the longest common subsequence, a null key never matches
    private fun lcs(a: List<String?>, b: List<String>): List<Pair<Int, Int>> {
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
            dp[i][j] = if (a[i] != null && a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
        val out = mutableListOf<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < a.size && j < b.size) {
            when {
                a[i] != null && a[i] == b[j] -> { out += i to j; i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        return out
    }

    private fun merge(pattern: List<P>, toks: List<Tok>): List<P> {
        val out = mutableListOf<P>()
        var pi = 0
        var ti = 0
        (lcs(pattern.map { it.key }, toks.map { it.key }) + (pattern.size to toks.size)).forEach { (pk, tk) ->
            val pRun = pattern.subList(pi, pk)
            val tRun = toks.subList(ti, tk)
            if (pRun.isNotEmpty() || tRun.isNotEmpty()) {
                out += Gap(
                    kinds = pRun.filterIsInstance<Gap>().flatMap { it.kinds }.toSet() + tRun.mapNotNull { it.kind },
                    text = pRun.any { it is Fixed || (it is Gap && it.text) } || tRun.any { it.kind == null },
                    empty = pRun.isEmpty() || tRun.isEmpty() || pRun.any { it is Gap && it.empty },
                    space = pRun.firstOrNull()?.space ?: tRun.first().space,
                )
            }
            if (pk < pattern.size) out += pattern[pk]
            pi = pk + 1
            ti = tk + 1
        }
        return out
    }

    // the boolean is true when a second unlabelled amount had to be skipped
    private fun template(pattern: List<P>): Pair<String, Boolean> {
        val sb = StringBuilder()
        val used = mutableSetOf<String>()
        var many = false
        val recent = ArrayDeque<String>()
        pattern.forEachIndexed { i, e ->
            val prev = pattern.getOrNull(i - 1)
            val glued = i == 0 || (e is Gap && e.empty) || (prev is Gap && prev.empty) || !e.space
            if (!glued) sb.append(' ')
            when (e) {
                is Fixed -> {
                    sb.append(e.text)
                    recent.addLast(e.key)
                    if (recent.size > 4) recent.removeFirst()
                }
                is Gap -> {
                    val token = when {
                        e.key == "<MONEY>" -> {
                            val wanted = if (recent.any { BALANCE_WORDS.containsMatchIn(it) }) "balance" else "amount"
                            if (wanted in used) "*".also { many = true } else wanted
                        }
                        e.key == "<ACCOUNT>" && "account" !in used -> "account"
                        e.text && e.kinds.isEmpty() && !e.empty && "merchant" !in used && recent.lastOrNull()?.trim(',', ':') in MERCHANT_BEFORE -> "merchant"
                        else -> "*"
                    }
                    used += token
                    sb.append("{$token}")
                }
            }
        }
        return sb.toString() to many
    }

    private fun direction(text: String): Pair<Direction, Boolean> {
        val words = text.lowercase().replace("credit card", "card").split(LETTERS)
        // payment received and interest paid mean money in although payment and paid alone mean money out
        val arrived = ("payment" in words && "received" in words) || ("interest" in words && "paid" in words)
        if (arrived && words.none { it in LEFT_WORDS }) return Direction.IN to true
        val out = words.count { it in OUT_WORDS }
        val inn = words.count { it in IN_WORDS }
        return (if (inn > out) Direction.IN else Direction.OUT) to (inn != out || inn == 0)
    }

    // the draft must pass the same checks a taught rule does and read every message it came from
    private fun safe(template: String, direction: Direction, messages: List<String>): Boolean {
        if (RuleValidator.validate(template, direction, messages.first()).isNotEmpty()) return false
        val compiled = TemplateCompiler.compile(template)
        return messages.all { m -> TemplateCompiler.match(template, compiled, m) != null }
    }

    private fun fitsAny(template: String, messages: List<String>): Boolean {
        val compiled = runCatching { TemplateCompiler.compile(template) }.getOrNull() ?: return false
        return messages.any { m -> TemplateCompiler.match(template, compiled, m) != null }
    }

    private fun name(pattern: List<P>, direction: Direction): String {
        val words = pattern.filterIsInstance<Fixed>().map { it.text.trim(',', '.', ':', '-') }.filter { it.any(Char::isLetter) }.take(3).joinToString(" ")
        val side = when (direction) {
            Direction.OUT -> "Money out"
            Direction.IN -> "Money in"
            Direction.IGNORE -> "Ignore"
        }
        return if (words.isEmpty()) side else "$side: $words"
    }
}
