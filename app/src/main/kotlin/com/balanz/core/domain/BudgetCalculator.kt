package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType

enum class BudgetLevel {
    UNDER, NEAR, OVER;

    companion object {
        fun of(ratio: Double): BudgetLevel = when {
            ratio > 1.0 -> OVER
            ratio >= 0.8 -> NEAR
            else -> UNDER
        }
    }
}

data class CategorySpend(
    val category: Category,
    val spentCents: Long,
    val budgetCents: Long?,
) {
    val ratio: Double? get() = budgetCents?.let { spentCents.toDouble() / it }

    val level: BudgetLevel? get() = ratio?.let(BudgetLevel::of)
}

data class BudgetSummary(
    val budgeted: List<CategorySpend>,
    val noBudget: List<CategorySpend>,
) {
    val totalBudgetCents: Long = budgeted.sumOf { it.budgetCents ?: 0 }
    val spentInBudgetedCents: Long = budgeted.sumOf { it.spentCents }
    val ratio: Double = if (totalBudgetCents > 0) spentInBudgetedCents.toDouble() / totalBudgetCents else 0.0

    // null hides the card on home when no budget is set at all
    val leftThisCycleCents: Long? = if (budgeted.isEmpty()) null else totalBudgetCents - spentInBudgetedCents
}

object BudgetCalculator {
    // pending expenses count too so the number does not jump when the user categorises them
    fun summarise(categories: List<Category>, cycleTransactions: List<Transaction>): BudgetSummary {
        val spentByCategory = cycleTransactions
            .filter { it.type == TxnType.EXPENSE && it.categoryId != null }
            .groupBy { it.categoryId!! }
            .mapValues { (_, txns) -> txns.sumOf { it.amountCents } }

        val spends = categories
            .filter { it.kind == CategoryKind.EXPENSE && (!it.isArchived || it.id in spentByCategory) }
            .sortedBy { it.sortOrder }
            .map { CategorySpend(it, spentByCategory[it.id] ?: 0, it.monthlyBudgetCents) }

        return BudgetSummary(
            budgeted = spends.filter { it.budgetCents != null },
            noBudget = spends.filter { it.budgetCents == null },
        )
    }
}
