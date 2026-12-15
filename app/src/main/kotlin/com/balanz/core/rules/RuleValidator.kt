package com.balanz.core.rules

import com.balanz.core.common.normalize
import com.balanz.core.model.Direction

object RuleValidator {
    const val MIN_FIXED_CHARS = 15

    sealed interface Issue {
        data object MissingAmount : Issue
        data class DuplicateToken(val token: String) : Issue
        data object TooGeneric : Issue
        data object DoesNotMatchSample : Issue
        data object InvalidPattern : Issue
        data object AutoConfirmNeedsCategory : Issue
    }

    sealed interface Warning {
        data object AskTransferOverridesAutoConfirm : Warning
    }

    // wildcards may repeat so they stay out of the duplicate check
    private val CAPTURE =Regex("""\{(amount|balance|account|merchant)\}""")

    fun validate(
        template: String,
        direction: Direction,
        sample: String?,
        autoConfirm: Boolean = false,
        defaultCategoryId: Long? = null,
    ): List<Issue> {
        val issues = mutableListOf<Issue>()
        val tokens = CAPTURE.findAll(template).map { it.groupValues[1] }.toList()

        if (direction != Direction.IGNORE && "amount" !in tokens) issues += Issue.MissingAmount
        tokens.groupingBy { it }.eachCount()
            .filter { it.value > 1 }
            .forEach { issues += Issue.DuplicateToken(it.key) }
        if (TemplateCompiler.fixedCharCount(template) < MIN_FIXED_CHARS) issues += Issue.TooGeneric
        if (autoConfirm && defaultCategoryId == null) issues += Issue.AutoConfirmNeedsCategory

        val compiled = runCatching { TemplateCompiler.compile(template) }.getOrNull()
        // the engine matches normalised text so the sample must be checked the same way
        if (compiled == null) {
            issues += Issue.InvalidPattern
        } else if (sample != null && compiled.regex.matchEntire(normalize(sample)) == null) {
            issues += Issue.DoesNotMatchSample
        }
        return issues
    }

    fun warnings(askTransfer: Boolean, autoConfirm: Boolean): List<Warning> =
        if (askTransfer && autoConfirm) listOf(Warning.AskTransferOverridesAutoConfirm) else emptyList()
}
