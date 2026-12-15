package com.balanz.core.rules

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class RuleFileEntry(
    val name: String,
    val sender: String,
    val template: String,
    val direction: Direction,
    val askTransfer: Boolean = false,
    val category: String? = null,
    val autoConfirm: Boolean = false,
    val priority: Int = 50,
    val enabled: Boolean = true,
)

@Serializable
data class RuleFileContent(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val rules: List<RuleFileEntry>,
) {
    companion object {
        const val FORMAT = "balanz-rules"
        const val VERSION = 1
    }
}

sealed interface RuleFileError {
    data object NotARuleFile : RuleFileError
    data object TooNew : RuleFileError
    data object TooBig : RuleFileError
}

data class ImportPlan(val rules: List<SmsRule>, val duplicates: Int, val invalid: Int, val uncategorised: Int)

object RuleFile {
    const val MAX_BYTES = 512 * 1024
    const val MAX_RULES = 500
    private const val MAX_TEXT = 1_000

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    // categories travel by name because ids mean nothing on another phone
    fun encode(rules: List<SmsRule>, categoryNames: Map<Long, String>): String =
        json.encodeToString(
            RuleFileContent.serializer(),
            RuleFileContent(
                rules = rules.sortedWith(compareBy({ it.sender.lowercase() }, { it.priority })).map { r ->
                    RuleFileEntry(
                        name = r.name,
                        sender = r.sender,
                        template = r.template,
                        direction = r.direction,
                        askTransfer = r.askTransfer,
                        category = r.defaultCategoryId?.let(categoryNames::get),
                        autoConfirm = r.autoConfirm,
                        priority = r.priority,
                        enabled = r.isEnabled,
                    )
                },
            ),
        )

    fun decode(text: String): Result<RuleFileContent> {
        if (text.length > MAX_BYTES) return Result.failure(RuleFileException(RuleFileError.TooBig))
        val content = runCatching { json.decodeFromString(RuleFileContent.serializer(), text) }
            .getOrElse { return Result.failure(RuleFileException(RuleFileError.NotARuleFile)) }
        return when {
            content.format != RuleFileContent.FORMAT -> Result.failure(RuleFileException(RuleFileError.NotARuleFile))
            content.version > RuleFileContent.VERSION -> Result.failure(RuleFileException(RuleFileError.TooNew))
            content.rules.size > MAX_RULES -> Result.failure(RuleFileException(RuleFileError.TooBig))
            else -> Result.success(content)
        }
    }

    // a shared file is untrusted so every rule goes through the same checks as the editor
    fun plan(
        content: RuleFileContent,
        existing: List<SmsRule>,
        categories: List<Category>,
    ): ImportPlan {
        val seen = existing.map { key(it.sender, it.template) }.toMutableSet()
        val byName = categories.filter { !it.isArchived }.associateBy { it.kind to it.name.lowercase() }
        var duplicates = 0
        var invalid = 0
        var uncategorised = 0
        val rules = mutableListOf<SmsRule>()
        for (e in content.rules) {
            if (e.name.isBlank() || e.sender.isBlank() || e.name.length > MAX_TEXT || e.sender.length > MAX_TEXT || e.template.length > MAX_TEXT) {
                invalid++
                continue
            }
            if (RuleValidator.validate(e.template, e.direction, sample = null).isNotEmpty()) {
                invalid++
                continue
            }
            if (!seen.add(key(e.sender, e.template))) {
                duplicates++
                continue
            }
            val kind = if (e.direction == Direction.IN) CategoryKind.INCOME else CategoryKind.EXPENSE
            val categoryId = e.category?.let { byName[kind to it.trim().lowercase()]?.id }
            if (e.category != null && categoryId == null) uncategorised++
            val usable = e.direction != Direction.IGNORE
            rules += SmsRule(
                name = e.name.trim(),
                sender = e.sender.trim(),
                template = e.template,
                direction = e.direction,
                askTransfer = usable && e.askTransfer,
                defaultCategoryId = categoryId.takeIf { usable },
                autoConfirm = usable && e.autoConfirm && categoryId != null,
                priority = e.priority.coerceIn(0, 100_000),
                isEnabled = e.enabled,
            )
        }
        return ImportPlan(rules, duplicates, invalid, uncategorised)
    }

    private fun key(sender: String, template: String) = sender.trim().lowercase() + "\n" + template
}

class RuleFileException(val error: RuleFileError) : Exception(error.toString())
