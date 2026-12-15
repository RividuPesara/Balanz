package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetPlannerTest {

    private fun cat(id: Long, icon: String) = Category(id = id, name = icon, kind = CategoryKind.EXPENSE, iconKey = icon, colorHex = "#000000", sortOrder = id.toInt())

    private val rent = cat(1, "rent")
    private val food = cat(2, "food")
    private val fun_ = cat(3, "personal")
    private val misc = cat(4, "misc")

    @Test fun historyWinsOverBenchmarks() {
        val plan = BudgetPlanner.plan(listOf(rent, food), listOf(200_000_00), listOf(mapOf(1L to 45_000_00L), mapOf(1L to 45_000_00L)))
        assertEquals(45_000_00L, plan.lines.first { it.category == rent }.suggestedCents)
        assertTrue(plan.lines.first { it.category == rent }.fromHistory)
        assertEquals(24_000_00L, plan.lines.first { it.category == food }.suggestedCents)
    }

    @Test fun wantsShrinkSoAFifthIsSaved() {
        val spends = listOf(mapOf(1L to 50_000_00L, 3L to 40_000_00L, 4L to 20_000_00L))
        val plan = BudgetPlanner.plan(listOf(rent, fun_, misc), listOf(100_000_00), spends)
        assertEquals(50_000_00L, plan.lines.first { it.category == rent }.suggestedCents)
        val wants = plan.lines.filter { it.category != rent }.sumOf { it.suggestedCents }
        assertTrue("wants were $wants", wants <= 30_000_00L + 2 * 500_00L)
        assertTrue(plan.savingsCents!! >= 19_000_00L)
    }

    @Test fun withoutIncomeOnlyHistoryIsUsedAndRoundedUp() {
        val plan = BudgetPlanner.plan(listOf(rent, food), emptyList(), listOf(mapOf(2L to 12_340_00L)))
        assertNull(plan.incomeCents)
        assertEquals(listOf(food), plan.lines.map { it.category })
        assertEquals(12_500_00L, plan.lines.single().suggestedCents)
    }

    @Test fun incomeIsTheMiddleCycleNotTheAverage() {
        val plan = BudgetPlanner.plan(listOf(food), listOf(100_000_00, 400_000_00, 110_000_00, 0), emptyList())
        assertEquals(110_000_00L, plan.incomeCents)
    }
}
