package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind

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

    // the median keeps one bonus month from inflating every budget
    fun income(incomes: List<Long>): Long? = incomes.filter { it > 0 }.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }

    fun plan(categories: List<Category>, incomes: List<Long>, spends: List<Map<Long, Long>>): BudgetPlan {
        val income = income(incomes)
        val raw = categories.filter { it.kind == CategoryKind.EXPENSE && !it.isArchived }.sortedBy { it.sortOrder }.mapNotNull { c ->
            val average = if (spends.isEmpty()) 0L else spends.sumOf { it[c.id] ?: 0L } / spends.size
            val benchmark = benchmarks[c.iconKey]
            when {
                average > 0 -> Triple(c, average.toDouble(), true)
                income != null && benchmark != null -> Triple(c, income * benchmark, false)
                else -> null
            }
        }
        // needs are kept as they are and wants shrink so at least a fifth of income is left to save
        val scale = income?.let { i ->
            val needTotal = raw.filter { it.first.iconKey in needs }.sumOf { it.second }
            val wantTotal = raw.filter { it.first.iconKey !in needs }.sumOf { it.second }
            val cap = minOf(i * WANTS_SHARE, (i * (1 - SAVINGS_SHARE) - needTotal).coerceAtLeast(0.0))
            if (wantTotal > cap && wantTotal > 0) cap / wantTotal else 1.0
        } ?: 1.0
        val lines = raw.map { (c, amount, history) ->
            val scaled = if (c.iconKey in needs) amount else amount * scale
            PlanLine(c, roundUp(scaled), history)
        }.filter { it.suggestedCents > 0 }
        return BudgetPlan(income, lines)
    }

    private fun roundUp(cents: Double): Long {
        val c = kotlin.math.ceil(cents).toLong()
        return if (c <= 0) 0 else ((c + STEP - 1) / STEP) * STEP
    }
}
