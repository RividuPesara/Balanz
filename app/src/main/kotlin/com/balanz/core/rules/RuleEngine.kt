package com.balanz.core.rules

import com.balanz.core.common.normalize
import com.balanz.core.common.toCents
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
    private val blockers = blockKeywords
        .filter { it.isNotBlank() }
        .map { Regex("""\b${Regex.escape(it.trim())}\b""", RegexOption.IGNORE_CASE) }

    fun evaluate(sender: String, body: String): RuleResult {
        val text = normalize(body)
        // checked before any rule so otp messages never reach storage
        if (blockers.any { it.containsMatchIn(text) }) return RuleResult.Blocked

        for (e in entries) {
            if (!e.rule.sender.equals(sender, ignoreCase = true)) continue
            val m = TemplateCompiler.match(e.rule.template, e.compiled, text) ?: continue
            if (e.rule.direction == Direction.IGNORE) return RuleResult.Ignored

            // group 0 is the whole message so captures start at 1
            fun group(name: String): String? =
                e.compiled.tokens.indexOf(name).takeIf { it >= 0 }?.let { m.groupValues[it + 1] }

            return RuleResult.Matched(
                rule = e.rule,
                amountCents = group("amount")?.toCents(),
                balanceCents = group("balance")?.toCents(),
                // only the visible digits can be compared with the account suffix
                accountDigits = group("account")?.filter(Char::isDigit),
                merchant = group("merchant")?.trim(),
                accountTail = group("account")?.takeLastWhile(Char::isDigit),
            )
        }
        return RuleResult.NoMatch(text)
    }
}
