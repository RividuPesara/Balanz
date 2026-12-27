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
    val budgetChanges: List<BudgetChange> = emptyList(),
) {
    // the budget there was at a moment in the past, null when there was none yet
    fun budgetAt(millis: Long): Long? =
        if (budgetChanges.isEmpty()) monthlyBudgetCents.takeIf { budgetSetAt == null || budgetSetAt < millis }
        else budgetChanges.filter { it.setAt < millis }.maxByOrNull { it.setAt }?.cents
}

data class BudgetChange(val cents: Long?, val setAt: Long)
