package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType

data class FixedCosts(val perCategory: Map<Long, Long>, val txnIds: Set<Long>)

data class PlanLine(val category: Category, val suggestedCents: Long, val fromHistory: Boolean)

data class BudgetPlan(val incomeCents: Long?, val lines: List<PlanLine>) {
    val totalCents: Long get() = lines.sumOf { it.suggestedCents }
    val savingsCents: Long? get() = incomeCents?.let { it - totalCents }
}

object BudgetPlanner {

    // typical shares of take home pay from the 50 30 20 guides, used only where there is no history yet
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
    private val needs = setOf("rent", "food", "transport", "internet", "phone_bills", "health")

    const val NEEDS_SHARE = 0.5
    const val WANTS_SHARE = 0.3
    const val SAVINGS_SHARE = 0.2
    private const val STEP = 500_00L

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

    fun plan(categories: List<Category>, incomes: List<Long>, spends: List<Map<Long, Long>>, fixed: Map<Long, Long> = emptyMap()): BudgetPlan {
        val income = income(incomes)
        val raw = categories.filter { it.kind == CategoryKind.EXPENSE && !it.isArchived }.sortedBy { it.sortOrder }.mapNotNull { c ->
            val average = if (spends.isEmpty()) 0L else spends.sumOf { it[c.id] ?: 0L } / spends.size
            val set = fixed[c.id] ?: 0L
            val benchmark = benchmarks[c.iconKey]
            when {
                average > 0 || set > 0 -> Raw(c, average.toDouble(), set, true)
                income != null && benchmark != null -> Raw(c, income * benchmark, 0, false)
                else -> null
            }
        }
        // needs and fixed costs are kept as they are and wants shrink so at least a fifth of income is left to save
        val scale = income?.let { i ->
            val needTotal = raw.sumOf { it.fixed.toDouble() + if (it.category.iconKey in needs) it.variable else 0.0 }
            val wantTotal = raw.filter { it.category.iconKey !in needs }.sumOf { it.variable }
            val cap = minOf(i * WANTS_SHARE, (i * (1 - SAVINGS_SHARE) - needTotal).coerceAtLeast(0.0))
            if (wantTotal > cap && wantTotal > 0) cap / wantTotal else 1.0
        } ?: 1.0
        val lines = raw.map { r ->
            val variable = if (r.category.iconKey in needs) r.variable else r.variable * scale
            PlanLine(r.category, roundUp(r.fixed + variable), r.history)
        }.filter { it.suggestedCents > 0 }
        return BudgetPlan(income, lines)
    }

    private data class Raw(val category: Category, val variable: Double, val fixed: Long, val history: Boolean)

    private fun roundUp(cents: Double): Long {
        val c = kotlin.math.ceil(cents).toLong()
        return if (c <= 0) 0 else ((c + STEP - 1) / STEP) * STEP
    }
}
