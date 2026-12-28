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
    private val LINKS = setOf("of", "for", "on", "at", "to", "from", "in", "was", "is")
    private val OPENERS = setOf("your", "the", "a", "an", "dear", "customer")

    enum class Kind { MONEY, ACCOUNT, DATE, TIME, NUMBER, SHOP }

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
            """|((?<=[\sRr.])-\d[\d,]*\.\d{2}(?!\d)|\d[\d,]*\.\d{2}(?!\d)|(?<!\S)\.\d{2}(?!\d)|(?<=(?i:rs|lkr|usd)\.?\s?)\d[\d,]*)""" +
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
        "charge", "charges", "salary", "received", "sent", "standing", "loan", "spent", "trf",
    )
    // only a phrase that says money moved decides the side, a loose word like credit also turns up in credit limit
    private val OUT_PHRASES = Regex(
        """\b(?:debited|deducted|recovered|withdrawn|withdrawal|spent|charged|paid|purchased?|sent|outward|pos|atm|fee|charges|installment|instalment)\b""" +
            """|\bdebit\s+(?:rs|lkr|usd|from)\b|\bused\s+for\b""",
    )
    private val IN_PHRASES = Regex(
        """\b(?:credited|deposited|received|refunded|refund|reversed|reversal|inward|salary|interest)\b""" +
            """|\bcredit\s+(?:for\s+|of\s+)?(?:rs|lkr|usd|to)\b|\bdeposit\b.*\bto\s+(?:your\s+)?(?:a/?c|acc|account)\b""",
    )
    // bank words that say a payment happened without saying which way, read as money out when nothing stronger is there
    private val PAYMENT_WORDS = Regex("""\b(?:transfer|trf|transaction|txn|payment|pmt)\b""")
    // settling a card moves money that was counted when it was spent
    private val CARD_BILL = Regex("""\bpayment\b.*\b(?:made\s+(?:to|towards)|received\s+(?:to|for|on|towards))\s+(?:your\s+)?(?:credit\s+)?card\b""")
    // a biller saying it received your payment is money going out, not coming in
    private val PAYMENT_RECEIPT = Regex("""received your payment|payment (?:of \S+ \S+ )?(?:has been |was )?received|thank you for (?:your|the) payment""")
    // money that names the account it landed in came in, even when the bank calls it a payment
    private val ARRIVED = Regex("""\b(?:payment\b.*\breceived|interest\b.*\bpaid)\b.*\b(?:in)?to (?:your )?(?:a/c|acc|account)(?: no)?[.:]?\s*\d*[x*]{2,}""")
    private val BALANCE_WORDS = Regex("""bal|avl|available""")
    // a balance you are asked to pay is an amount owed, not what the account holds
    private val OWED_WORDS = setOf("pay", "settle", "due", "outstanding", "owe", "owed", "arrears", "overdue", "payable")
    private val MERCHANT_BEFORE = setOf("at", "to", "from")
    private val FEE_WORDS = setOf("fee", "charge", "charges", "commission", "levy", "tax", "vat")
    private val ACCOUNT_BEFORE = setOf("ending", "no", "a/c", "account", "acc", "card")

    const val SIMILARITY = 0.6

    fun tokenize(text: String): List<Tok> {
        val out = mutableListOf<Tok>()
        fun spaced(at: Int) = at > 0 && text[at - 1].isWhitespace()
        fun words(from: Int, to: Int) {
            WORD.findAll(text.substring(from, to)).forEach { w -> out += Tok(w.value, null, spaced(from + w.range.first)) }
        }
        val shop = ShopName.find(text)
        var i = 0
        fun shopUpTo(end: Int) {
            if (shop == null || shop.first < i || shop.first >= end) return
            words(i, shop.first)
            out += Tok(text.substring(shop), Kind.SHOP, spaced(shop.first))
            i = shop.last + 1
        }
        MASK.findAll(text).forEach { m ->
            shopUpTo(m.range.first + 1)
            // numbers inside the name belong to the name
            if (m.range.first < i) return@forEach
            words(i, m.range.first)
            val found = GROUP_KINDS[(1..GROUP_KINDS.size).first { m.groups[it] != null } - 1]
            // a plain number right after words like ending or account no is the account itself
            val kind = if (found == Kind.NUMBER && out.lastOrNull()?.key?.trim('.', ':', '#') in ACCOUNT_BEFORE) Kind.ACCOUNT else found
            out += Tok(m.value, kind, spaced(m.range.first))
            i = m.range.last + 1
        }
        shopUpTo(text.length)
        words(i, text.length)
        return out
    }

    private fun anchors(text: String): Set<String> = ShopName.mask(text).lowercase().split(LETTERS).filter { it in ANCHORS }.toSet() + setOfNotNull(Currency.foreignIn(text))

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
            val noMoney = !hasAmount && c.pattern.none { it is Gap && Kind.MONEY in it.kinds }
            val direction = if (noMoney || NotPayment.reason(c.messages.first()) != null) Direction.IGNORE to true else direction(c.messages.first())
            Triple(c, template, if (manyAmounts) MinedType.Problem.MANY_AMOUNTS else null) to direction
        }
        return drafts.map { (t, side) ->
            val (direction, clear) = side
            val (c, template, early) = t
            val problem = early ?: when {
                !safe(template, direction, c.messages) -> MinedType.Problem.UNSAFE
                drafts.any { (o, _) -> o.first !== c && !isForeignTwin(c, o.first) && fitsAny(template, o.first.messages) } -> MinedType.Problem.OVERLAPS
                else -> null
            }
            MinedType(name(c.pattern, direction), template, direction, c.messages.toList(), problem, clear)
        }.sortedByDescending { it.count }
    }

    // reading the same message in dollars is wanted, the engine sees the currency
    private fun isForeignTwin(c: Cluster, other: Cluster): Boolean =
        Currency.foreignIn(c.messages.first()) == null && Currency.foreignIn(other.messages.first()) != null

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
                    if (recent.size > 6) recent.removeFirst()
                }
                is Gap -> {
                    val token = when {
                        e.key == "<MONEY>" && recent.takeLast(2).any { it.trim('.', ':') in FEE_WORDS } -> "*"
                        e.key == "<MONEY>" -> {
                            val isBalance = recent.takeLast(4).any { BALANCE_WORDS.containsMatchIn(it) } &&
                                recent.none { it.trim(',', '.', ':') in OWED_WORDS }
                            val wanted = if (isBalance) "balance" else "amount"
                            if (wanted in used) "*".also { many = true } else wanted
                        }
                        e.key == "<SHOP>" && "merchant" !in used -> "merchant"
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

    // no phrase that moves money means the draft only sets the message aside
    private fun direction(text: String): Pair<Direction, Boolean> {
        val shop = ShopName.find(text)
        val lower = ShopName.mask(text).lowercase().replace("credit card", "card")
        if (shop == null && CARD_BILL.containsMatchIn(lower)) return Direction.IGNORE to true
        if (ARRIVED.containsMatchIn(lower)) return Direction.IN to true
        if (PAYMENT_RECEIPT.containsMatchIn(lower)) return Direction.OUT to true
        val out = OUT_PHRASES.findAll(lower).count()
        val inn = IN_PHRASES.findAll(lower).count()
        return when {
            out == 0 && inn == 0 -> if (shop != null || PAYMENT_WORDS.containsMatchIn(lower)) Direction.OUT to true else Direction.IGNORE to true
            inn > out -> Direction.IN to true
            else -> Direction.OUT to (inn != out)
        }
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
        val words = pattern.filterIsInstance<Fixed>().map { it.text.trim(',', '.', ':', '-') }.filter { it.any(Char::isLetter) }
            .dropWhile { it.lowercase() in OPENERS }.take(3).dropLastWhile { it.lowercase() in LINKS }.joinToString(" ").replaceFirstChar(Char::uppercase)
        val side = when (direction) {
            Direction.OUT -> "Money out"
            Direction.IN -> "Money in"
            Direction.IGNORE -> "Ignore"
        }
        return words.ifEmpty { side }
    }
}
