package com.balanz.core.domain

import java.time.LocalDate

enum class AlertStep(val percent: Int) { NEAR(80), FULL(100) }

data class BudgetCrossing(val spend: CategorySpend, val step: AlertStep)

data class AlertPlan(val post: List<BudgetCrossing>, val sent: Set<String>)

object BudgetAlertPlanner {
    // only the highest new step is posted so a jump from 50% to 120% sends one alert, not two
    fun plan(cycleStart: LocalDate, summary: BudgetSummary, sent: Set<String>): AlertPlan {
        val prefix = "$cycleStart/"
        val kept = sent.filter { it.startsWith(prefix) }.toMutableSet()
        val post = mutableListOf<BudgetCrossing>()
        for (spend in summary.budgeted) {
            val ratio = spend.ratio ?: continue
            val reached = if (spend.category.isFixed) {
                // paying a bill in full is expected so only a clearly higher bill is worth a ping
                if (ratio > 1 + RecurringFinder.TOLERANCE) listOf(AlertStep.FULL) else emptyList()
            } else {
                AlertStep.entries.filter { ratio * 100 >= it.percent }
            }
            val fresh = reached.filter { key(cycleStart, spend, it) !in kept }
            fresh.lastOrNull()?.let { post += BudgetCrossing(spend, it) }
            reached.forEach { kept += key(cycleStart, spend, it) }
        }
        return AlertPlan(post, kept)
    }

    private fun key(cycleStart: LocalDate, spend: CategorySpend, step: AlertStep) = "$cycleStart/${spend.category.id}/${step.percent}"
}
