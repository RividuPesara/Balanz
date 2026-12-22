package com.balanz.core.rules

import com.balanz.core.common.normalize
import com.balanz.core.common.toCents
import com.balanz.core.model.SmsRule

data class PastMessage(val sender: String, val body: String)

data class MatchPreview(
    val text: String,
    val amountCents: Long?,
    val balanceCents: Long?,
    val accountDigits: String?,
    val merchant: String?,
)

data class DraftReport(val checked: Int, val matches: List<MatchPreview>, val conflicts: Int)

data class RuleCount(val rule: SmsRule, val matches: Int)

data class LibraryReport(val checked: Int, val perRule: List<RuleCount>, val unmatched: Int, val overlaps: Int, val blocked: Int)

object RuleTester {

    // the draft is tested even when switched off so the user sees what it would catch
    fun testDraft(draft: SmsRule, others: List<SmsRule>, messages: List<PastMessage>): DraftReport {
        val compiled = TemplateCompiler.compile(draft.template)
        val rivals = others
            .filter { it.id != draft.id && it.isEnabled && it.sender.equals(draft.sender, ignoreCase = true) }
            .map { it.template to TemplateCompiler.compile(it.template) }
        val fromSender = messages.filter { it.sender.equals(draft.sender, ignoreCase = true) }

        var conflicts = 0
        val matches = fromSender.mapNotNull { msg ->
            val text = normalize(msg.body)
            val m = TemplateCompiler.match(draft.template, compiled, text) ?: return@mapNotNull null
            if (rivals.any { (template, c) -> TemplateCompiler.match(template, c, text) != null }) conflicts++
            fun group(name: String) = compiled.tokens.indexOf(name).takeIf { it >= 0 }?.let { m.groupValues[it + 1] }
            MatchPreview(
                text = text,
                amountCents = group("amount")?.let(::centsOrNull),
                balanceCents = group("balance")?.let(::centsOrNull),
                accountDigits = group("account")?.filter(Char::isDigit),
                merchant = group("merchant")?.trim(),
            )
        }
        return DraftReport(fromSender.size, matches, conflicts)
    }

    fun testLibrary(rules: List<SmsRule>, blockKeywords: List<String>, messages: List<PastMessage>): LibraryReport {
        val engine = RuleEngine(rules, blockKeywords)
        val compiled = rules.filter { it.isEnabled }.associateWith { TemplateCompiler.compile(it.template) }
        val counts = rules.associate { it.id to 0 }.toMutableMap()
        var unmatched = 0
        var overlaps = 0
        var blocked = 0
        messages.forEach { msg ->
            val text = normalize(msg.body)
            when (val result = engine.evaluate(msg.sender, msg.body)) {
                is RuleResult.Blocked -> {
                    blocked++
                    return@forEach
                }
                is RuleResult.NoMatch -> unmatched++
                is RuleResult.Matched -> counts[result.rule.id] = (counts[result.rule.id] ?: 0) + 1
                is RuleResult.Ignored -> {
                    // ignored hides which rule won so find it the same way the engine does
                    firstMatch(compiled, msg.sender, text)?.let { counts[it.id] = (counts[it.id] ?: 0) + 1 }
                }
            }
            val hits = compiled.count { (rule, c) -> rule.sender.equals(msg.sender, ignoreCase = true) && TemplateCompiler.match(rule.template, c, text) != null }
            if (hits > 1) overlaps++
        }
        return LibraryReport(messages.size, rules.map { RuleCount(it, counts[it.id] ?: 0) }, unmatched, overlaps, blocked)
    }

    private fun firstMatch(compiled: Map<SmsRule, TemplateCompiler.Compiled>, sender: String, text: String): SmsRule? =
        compiled.entries
            .filter { it.key.sender.equals(sender, ignoreCase = true) }
            .sortedBy { it.key.priority }
            .firstOrNull { TemplateCompiler.match(it.key.template, it.value, text) != null }
            ?.key

    private fun centsOrNull(raw: String): Long? = runCatching { raw.toCents() }.getOrNull()
}
