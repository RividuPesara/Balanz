package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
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

    private val day = 24 * 60 * 60 * 1000L
    private fun paid(id: Long, category: Long?, cents: Long, onDay: Long) =
        Transaction(id = id, accountId = 1, type = TxnType.EXPENSE, amountCents = cents, categoryId = category, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = onDay * day)

    @Test fun rentThatWentUpIsSuggestedAtItsLatestAmount() {
        val fixed = BudgetPlanner.fixedCosts(listOf(
            paid(1, 1, 40_000_00, 0), paid(2, 1, 40_000_00, 30), paid(3, 1, 42_000_00, 61),
            paid(4, 2, 900_00, 3), paid(5, 2, 900_00, 4), paid(6, 2, 900_00, 5),
        ))
        assertEquals(mapOf(1L to 42_000_00L), fixed.perCategory)
        assertEquals(setOf(1L, 2L, 3L), fixed.txnIds)

        val plan = BudgetPlanner.plan(listOf(rent), emptyList(), emptyList(), fixed.perCategory)
        assertEquals(42_000_00L, plan.lines.single().suggestedCents)
    }

    @Test fun fixedCostsAreNeverShrunkToSave() {
        val plan = BudgetPlanner.plan(listOf(fun_), listOf(100_000_00), listOf(mapOf(3L to 10_000_00L)), mapOf(3L to 60_000_00L))
        assertTrue(plan.lines.single().suggestedCents >= 60_000_00L)
    }

    @Test fun ofTwoMonthsTheLowerIncomeIsPlannedWith() {
        assertEquals(100_000_00L, BudgetPlanner.plan(listOf(food), listOf(180_000_00, 100_000_00), emptyList()).incomeCents)
    }

    @Test fun rentThatWentUpALotIsNotCountedTwice() {
        val rents = listOf(0L, 30, 61).mapIndexed { i, d -> paid(i + 1L, 1, 40_000_00, d) } + listOf(91L, 122, 152).mapIndexed { i, d -> paid(i + 10L, 1, 48_000_00, d) }
        assertEquals(mapOf(1L to 48_000_00L), BudgetPlanner.fixedCosts(rents).perCategory)
    }
}
