package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction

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
    // more can come back than was spent, a refund often belongs to an earlier month
    val ratio: Double? get() = budgetCents?.let { spentCents.coerceAtLeast(0).toDouble() / it }

    val level: BudgetLevel? get() = ratio?.let(BudgetLevel::of)
}

data class BudgetSummary(
    val budgeted: List<CategorySpend>,
    val noBudget: List<CategorySpend>,
    val archivedSpentCents: Long = 0,
) {
    val totalBudgetCents: Long = budgeted.sumOf { it.budgetCents ?: 0 }
    val spentInBudgetedCents: Long = budgeted.sumOf { it.spentCents }
    val ratio: Double = if (totalBudgetCents > 0) spentInBudgetedCents.coerceAtLeast(0).toDouble() / totalBudgetCents else 0.0

    // null hides the card on home when no budget is set at all
    val leftThisCycleCents: Long? = if (budgeted.isEmpty()) null else totalBudgetCents - spentInBudgetedCents

    private val flexible = budgeted.filter { !it.category.isFixed }
    val flexBudgetCents: Long = flexible.sumOf { it.budgetCents ?: 0 }
    val flexLeftCents: Long? = if (flexible.isEmpty()) null else flexBudgetCents - flexible.sumOf { it.spentCents }

    val billsDueCents: Long = budgeted.filter { it.category.isFixed }.sumOf(::due)

    // a budget is rounded up, so a bill that comes in a little under it is paid and owes nothing more
    private fun due(bill: CategorySpend): Long {
        val budget = bill.budgetCents ?: 0
        val left = (budget - bill.spentCents).coerceAtLeast(0)
        return if (bill.spentCents > 0 && left <= maxOf(ROUNDING_CENTS, budget / 5)) 0 else left
    }

    private companion object {
        const val ROUNDING_CENTS = 500_00L
    }
}

object BudgetCalculator {
    // a budget only follows the accounts it is for, cash with no account always counts
    fun counted(transactions: List<Transaction>, excludedAccounts: Set<Long>, transfers: List<TransferSuggestion> = TransferMatcher.likely(MoneyTotals.settled(transactions))): List<Transaction> =
        MoneyTotals.countable(transactions, transfers).filter { it.accountId == null || it.accountId !in excludedAccounts }

    // pending expenses count too so the number does not jump when the user categorises them
    // the previous cycle is only passed when leftover budget carries over
    // a budget has to be there by carriesFrom, one set late in a month has no month's leftovers
    fun summarise(
        categories: List<Category>,
        cycleTransactions: List<Transaction>,
        previousCycle: List<Transaction>? = null,
        cycleStart: Long = Long.MAX_VALUE,
        carriesFrom: Long = cycleStart,
    ): BudgetSummary {
        val spentByCategory = spent(cycleTransactions)
        val spentBefore = previousCycle?.let(::spent)

        val spends = categories
            .filter { it.kind == CategoryKind.EXPENSE && !it.isArchived }
            .sortedBy { it.sortOrder }
            .map { c ->
                val base = c.monthlyBudgetCents
                // what was left is left of the budget that month had, also when it is a different one now
                val before = c.budgetAt(cycleStart)?.takeIf { c.budgetAt(carriesFrom) != null }
                // capped at one cycle's budget so a forgotten category cannot pile up months of leftovers
                // a bill is paid or it is not, there is nothing to save up
                val carried = if (base == null || spentBefore == null || before == null || c.isFixed) 0 else (before - (spentBefore[c.id] ?: 0)).coerceIn(0, base)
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
        .filter { it.isSpending && it.categoryId != null }
        .groupBy { it.categoryId!! }
        .mapValues { (_, list) -> list.sumOf { it.spentCents } }
}
