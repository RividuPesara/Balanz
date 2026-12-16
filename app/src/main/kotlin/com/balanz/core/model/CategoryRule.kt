package com.balanz.core.model

import kotlinx.serialization.Serializable

enum class RuleField { AMOUNT, ACCOUNT, DAY_OF_MONTH, SMS_TEXT, SHOP }

enum class RuleOp { EQ, GT, GTE, LT, LTE, BETWEEN, IS, CONTAINS }

@Serializable
data class RuleCondition(
    val field: RuleField,
    val op: RuleOp,
    val number: Long? = null,
    val number2: Long? = null,
    val text: String? = null,
)

// the category decides whether a rule looks at money out or money in
data class CategoryRule(
    val id: Long = 0,
    val name: String,
    val categoryId: Long,
    val conditions: List<RuleCondition> = emptyList(),
    val matchAll: Boolean = true,
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
)
