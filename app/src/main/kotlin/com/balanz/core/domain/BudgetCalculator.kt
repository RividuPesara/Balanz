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
    // already included in budgetCents
    val carriedCents: Long = 0,
) {
    val ratio: Double? get() = budgetCents?.let { spentCents.toDouble() / it }

    val level: BudgetLevel? get() = ratio?.let(BudgetLevel::of)
}

data class BudgetSummary(
    val budgeted: List<CategorySpend>,
    val noBudget: List<CategorySpend>,
    val archivedSpentCents: Long = 0,
) {
    val totalBudgetCents: Long = budgeted.sumOf { it.budgetCents ?: 0 }
    val spentInBudgetedCents: Long = budgeted.sumOf { it.spentCents }
    val ratio: Double = if (totalBudgetCents > 0) spentInBudgetedCents.toDouble() / totalBudgetCents else 0.0

    // null hides the card on home when no budget is set at all
    val leftThisCycleCents: Long? = if (budgeted.isEmpty()) null else totalBudgetCents - spentInBudgetedCents

    private val flexible = budgeted.filter { !it.category.isFixed }
    val flexBudgetCents: Long = flexible.sumOf { it.budgetCents ?: 0 }
    val flexLeftCents: Long? = if (flexible.isEmpty()) null else flexBudgetCents - flexible.sumOf { it.spentCents }

    // a bill already paid in full owes nothing even when it cost more than the budget
    val billsDueCents: Long = budgeted.filter { it.category.isFixed }.sumOf { ((it.budgetCents ?: 0) - it.spentCents).coerceAtLeast(0) }
}

object BudgetCalculator {
    // a budget only follows the accounts it is for, cash with no account always counts
    fun counted(transactions: List<Transaction>, excludedAccounts: Set<Long>): List<Transaction> =
        MoneyTotals.countable(transactions).filter { it.accountId == null || it.accountId !in excludedAccounts }

    // pending expenses count too so the number does not jump when the user categorises them
    // the previous cycle is only passed when leftover budget carries over
    fun summarise(categories: List<Category>, cycleTransactions: List<Transaction>, previousCycle: List<Transaction>? = null, cycleStart: Long = Long.MAX_VALUE): BudgetSummary {
        val spentByCategory = spent(cycleTransactions)
        val spentBefore = previousCycle?.let(::spent)

        val spends = categories
            .filter { it.kind == CategoryKind.EXPENSE && !it.isArchived }
            .sortedBy { it.sortOrder }
            .map { c ->
                val base = c.monthlyBudgetCents
                // capped at one cycle's budget so a forgotten category cannot pile up months of leftovers
                val existedBefore = c.budgetSetAt == null || c.budgetSetAt < cycleStart
                val carried = if (base == null || spentBefore == null || !existedBefore) 0 else (base - (spentBefore[c.id] ?: 0)).coerceIn(0, base)
                CategorySpend(c, spentByCategory[c.id] ?: 0, base?.plus(carried), carried)
            }

        return BudgetSummary(
            budgeted = spends.filter { it.budgetCents != null },
            noBudget = spends.filter { it.budgetCents == null },
            // an archived category leaves the lists but its old spending still happened
            archivedSpentCents = categories.filter { it.isArchived }.sumOf { spentByCategory[it.id] ?: 0 },
        )
    }

    private fun spent(txns: List<Transaction>): Map<Long, Long> = txns
        .filter { it.type == TxnType.EXPENSE && it.categoryId != null }
        .groupBy { it.categoryId!! }
        .mapValues { (_, list) -> list.sumOf { it.amountCents } }
}
