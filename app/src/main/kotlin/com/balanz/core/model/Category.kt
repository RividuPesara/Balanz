package com.balanz.core.model

data class Category(
    val id: Long = 0,
    val name: String,
    val kind: CategoryKind,
    val iconKey: String,
    val colorHex: String,
    val monthlyBudgetCents: Long? = null,
    val sortOrder: Int,
    val isArchived: Boolean = false,
    val suggestedBudgetCents: Long? = null,
    val isFixed: Boolean = false,
    val budgetSetAt: Long? = null,
)
