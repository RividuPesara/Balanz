package com.balanz.core.rules

import com.balanz.core.common.normalize
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule

sealed interface RuleResult {
    data class Matched(
        val rule: SmsRule,
        val amountCents: Long?,
        val balanceCents: Long?,
        val accountDigits: String?,
        val merchant: String?,
        // the digits after the mask, 009XXXXXX678 gives 678
        val accountTail: String? = accountDigits,
        // set when the amount is not in rupees
        val currency: String? = null,
    ) : RuleResult

    data object Blocked : RuleResult
    data object Ignored : RuleResult
    data class NoMatch(val text: String) : RuleResult
}

class RuleEngine(rules: List<SmsRule>, blockKeywords: List<String>, ignoredSenders: Set<String> = emptySet()) {

    private class Entry(val rule: SmsRule, val compiled: TemplateCompiler.Compiled)

    private val entries = rules
        .filter { it.isEnabled }
        .sortedBy { it.priority }
        .map { Entry(it, TemplateCompiler.compile(it.template)) }

    private val ignored = ignoredSenders.map { it.uppercase() }.toSet()

    private val moneySenders = entries.filter { it.rule.direction != Direction.IGNORE }.map { it.rule.sender.uppercase() }.toSet()

    fun isIgnoredSender(sender: String): Boolean = sender.uppercase() in ignored

    // a sender the user already reads money from whose message fits no rule probably changed its wording
    fun formatChanged(sender: String, text: String): Boolean = sender.uppercase() in moneySenders && BankText.looksLikeMoney(text)

    // whole word so PIN does not block SHOPPING
    private fun words(list: List<String>) = list.map { Regex("""\b${Regex.escape(it.trim())}\b""", RegexOption.IGNORE_CASE) }

    private val codeWords = words(blockKeywords.filter { SecretCode.isAboutCodes(it) })
    private val blockers = words(blockKeywords.filter { it.isNotBlank() && !SecretCode.isAboutCodes(it) })

    private fun isBlocked(text: String): Boolean {
        if (blockers.any { it.containsMatchIn(text) }) return true
        if (codeWords.isEmpty()) return false
        if (SecretCode.isIn(text)) return true
        val rest = SecretCode.withoutWarning(ShopName.mask(text))
        // a warning on its own is only advice, next to a payment it is a footer
        return codeWords.any { it.containsMatchIn(rest) || (it.containsMatchIn(text) && !BankText.looksLikeMoney(text)) }
    }

    // a name with a dash in it can be cut at the dash when the bank prints one after it too
    private fun wholeName(text: String, found: MatchGroup): String {
        val span = ShopName.find(text) ?: return found.value
        return if (span.first == found.range.first && span.last > found.range.last) text.substring(span) else found.value
    }

    fun evaluate(sender: String, body: String): RuleResult {
        val text = normalize(body)
        // checked before any rule so otp messages never reach storage
        if (isBlocked(text)) return RuleResult.Blocked

        for (e in entries) {
            if (!e.rule.sender.equals(sender, ignoreCase = true)) continue
            val m = TemplateCompiler.match(e.rule.template, e.compiled, text) ?: continue
            if (e.rule.direction == Direction.IGNORE) return RuleResult.Ignored

            // group 0 is the whole message so captures start at 1
            fun group(name: String): String? =
                e.compiled.tokens.indexOf(name).takeIf { it >= 0 }?.let { m.groupValues[it + 1] }

            // a broken or endless number is no payment this rule can read, the message is kept to teach instead of lost
            val amount = group("amount")
            if (amount != null && amount.toCentsOrNull() == null) continue

            return RuleResult.Matched(
                rule = e.rule,
                amountCents = amount?.toCentsOrNull(),
                balanceCents = group("balance")?.toCentsOrNull(),
                // only the visible digits can be compared with the account suffix
                accountDigits = group("account")?.filter(Char::isDigit),
                merchant = e.compiled.tokens.indexOf("merchant").takeIf { it >= 0 }?.let { m.groups[it + 1] }?.let { ShopName.tidy(wholeName(text, it)) },
                accountTail = group("account")?.takeLastWhile(Char::isDigit),
                currency = e.compiled.tokens.indexOf("amount").takeIf { it >= 0 }?.let { m.groups[it + 1] }?.let { Currency.beside(text, it.range) },
            )
        }
        return RuleResult.NoMatch(text)
    }
}
