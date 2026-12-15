package com.balanz.core.model

enum class CategoryRuleType { AMOUNT, MERCHANT }

data class CategoryRule(
    val id: Long = 0,
    val type: CategoryRuleType,
    val direction: Direction,
    val categoryId: Long,
    val accountId: Long? = null,
    val amountCents: Long? = null,
    val merchantText: String? = null,
)
