package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import kotlin.math.roundToLong

data class FixedCosts(val perCategory: Map<Long, Long>, val txnIds: Set<Long>)

data class PlanLine(val category: Category, val suggestedCents: Long, val fromHistory: Boolean)

data class BudgetPlan(val incomeCents: Long?, val lines: List<PlanLine>) {
    val totalCents: Long get() = lines.sumOf { it.suggestedCents }
    val savingsCents: Long? get() = incomeCents?.let { it - totalCents }
}

object BudgetPlanner {

    // typical shares of take home pay, only used before anything has been spent, once there is history a category with none needs no budget
    private val benchmarks = mapOf(
        "rent" to 0.28,
        "food" to 0.12,
        "transport" to 0.10,
        "internet" to 0.04,
        "phone_bills" to 0.04,
        "health" to 0.04,
        "personal" to 0.10,
        "misc" to 0.05,
    )

    const val SAVINGS_SHARE = 0.2
    private const val STEP = 500_00L
    // from this many months the middle one is used, so one big bill does not set the budget for every month after it
    private const val MIDDLE_FROM = 3

    fun incomeUnclear(knownCents: Long, unexplainedCents: Long): Boolean = unexplainedCents > knownCents / 2

    // the median keeps one bonus month from inflating every budget, of two months the lower one is the safe guess
    fun income(incomes: List<Long>): Long? = incomes.filter { it > 0 }.sorted().let { if (it.isEmpty()) null else it[(it.size - 1) / 2] }

    // a payment that repeats every month is a fixed cost and its latest amount beats an average that lags a price rise
    fun fixedCosts(txns: List<Transaction>): FixedCosts {
        val groups = txns.filter { it.type == TxnType.EXPENSE && it.categoryId != null }.groupBy { it.categoryId!! }
            .mapValues { (_, list) -> RecurringFinder.series(list).filter { RecurringFinder.isMonthly(it) } }
            .filterValues { it.isNotEmpty() }
        return FixedCosts(
            groups.mapValues { (_, gs) -> gs.sumOf { g -> g.maxBy { it.occurredAt }.amountCents } },
            groups.values.flatten().flatten().map { it.id }.toSet(),
        )
    }

    // a usual month for the category, a month with nothing in it counts as nothing spent
    fun usual(months: List<Long>): Long = when {
        months.isEmpty() -> 0
        months.size >= MIDDLE_FROM -> months.sorted()[months.size / 2]
        else -> months.sum() / months.size
    }

    // drafts are what is usually spent, nothing is cut to make savings look bigger, the user decides what to trim
    // spentAnything is also true when what was spent has no category yet, shares of income would then count it twice
    fun plan(
        categories: List<Category>,
        incomes: List<Long>,
        spends: List<Map<Long, Long>>,
        fixed: Map<Long, Long> = emptyMap(),
        spentAnything: Boolean = false,
    ): BudgetPlan {
        val income = income(incomes)
        val spentBefore = spentAnything || fixed.isNotEmpty() || spends.any { month -> month.values.any { it > 0 } }
        val lines = categories.filter { it.kind == CategoryKind.EXPENSE && !it.isArchived }.sortedBy { it.sortOrder }.mapNotNull { c ->
            val variable = usual(spends.map { it[c.id] ?: 0L })
            val set = fixed[c.id] ?: 0L
            val benchmark = benchmarks[c.iconKey]
            when {
                variable > 0 || set > 0 -> PlanLine(c, roundUp(set + variable), true)
                !spentBefore && income != null && benchmark != null -> PlanLine(c, roundUp((income * benchmark).roundToLong()), false)
                else -> null
            }
        }.filter { it.suggestedCents > 0 }
        return BudgetPlan(income, lines)
    }

    // a share of income is rounded to the cent first, 28% of 200,000 is not a cent over 56,000
    private fun roundUp(cents: Long): Long = if (cents <= 0) 0 else ((cents + STEP - 1) / STEP) * STEP
}
