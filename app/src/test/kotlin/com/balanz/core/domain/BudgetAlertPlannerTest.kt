package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BudgetAlertPlannerTest {

    private val march = LocalDate.of(2026, 3, 1)
    private val april = LocalDate.of(2026, 4, 1)
    private val food = Category(id = 3, name = "Food", kind = CategoryKind.EXPENSE, iconKey = "food", colorHex = "#000000", sortOrder = 0)
    private val rent = food.copy(id = 4, name = "Rent")

    private fun summary(vararg spends: Pair<Category, Long>) =
        BudgetSummary(spends.map { (c, spent) -> CategorySpend(c, spent, 100_00) }, emptyList())

    @Test fun aFixedBillPaidInFullSendsNothing() {
        val bill = rent.copy(isFixed = true)
        val plan = BudgetAlertPlanner.plan(march, summary(bill to 100_00), emptySet())
        assertTrue(plan.post.isEmpty())
    }

    @Test fun aFixedBillAlertsOnlyWhenClearlyMoreThanUsual() {
        val bill = rent.copy(isFixed = true)
        assertTrue(BudgetAlertPlanner.plan(march, summary(bill to 104_00), emptySet()).post.isEmpty())
        assertEquals(listOf(AlertStep.FULL), BudgetAlertPlanner.plan(march, summary(bill to 110_00), emptySet()).post.map { it.step })
    }

    @Test fun nothingBelowEightyPercent() {
        val plan = BudgetAlertPlanner.plan(march, summary(food to 79_99), emptySet())
        assertTrue(plan.post.isEmpty())
        assertTrue(plan.sent.isEmpty())
    }

    @Test fun eachStepAlertsOnceACycle() {
        val first = BudgetAlertPlanner.plan(march, summary(food to 85_00), emptySet())
        assertEquals(listOf(AlertStep.NEAR), first.post.map { it.step })

        val again = BudgetAlertPlanner.plan(march, summary(food to 90_00), first.sent)
        assertTrue(again.post.isEmpty())

        val full = BudgetAlertPlanner.plan(march, summary(food to 100_00), again.sent)
        assertEquals(listOf(AlertStep.FULL), full.post.map { it.step })
        assertTrue(BudgetAlertPlanner.plan(march, summary(food to 150_00), full.sent).post.isEmpty())
    }

    @Test fun aJumpPastFullSendsOnlyTheFullAlert() {
        val plan = BudgetAlertPlanner.plan(march, summary(food to 120_00, rent to 10_00), emptySet())
        assertEquals(listOf(food to AlertStep.FULL), plan.post.map { it.spend.category to it.step })
        assertEquals(setOf("2026-03-01/3/80", "2026-03-01/3/100"), plan.sent)
    }

    @Test fun aNewCycleForgetsTheOldOne() {
        val march = BudgetAlertPlanner.plan(march, summary(food to 95_00), emptySet())
        val plan = BudgetAlertPlanner.plan(april, summary(food to 85_00), march.sent)
        assertEquals(listOf(AlertStep.NEAR), plan.post.map { it.step })
        assertEquals(setOf("2026-04-01/3/80"), plan.sent)
    }

    @Test fun aRaisedBudgetWarnsAgainWhenTheNewOneRunsOut() {
        fun at(budget: Long, spent: Long) = BudgetSummary(listOf(CategorySpend(food.copy(monthlyBudgetCents = budget), spent, budget)), emptyList())
        val full = BudgetAlertPlanner.plan(march, at(100_00, 100_00), emptySet())
        assertEquals(listOf(AlertStep.FULL), full.post.map { it.step })
        val raised = BudgetAlertPlanner.plan(march, at(200_00, 100_00), full.sent)
        assertTrue(raised.post.none { it.step == AlertStep.FULL })
        assertEquals(listOf(AlertStep.FULL), BudgetAlertPlanner.plan(march, at(200_00, 200_00), raised.sent).post.map { it.step })
    }

    @Test fun aBudgetChangedWhileStillUsedUpDoesNotWarnTwice() {
        fun at(budget: Long, spent: Long) = BudgetSummary(listOf(CategorySpend(food.copy(monthlyBudgetCents = budget), spent, budget)), emptyList())
        val full = BudgetAlertPlanner.plan(march, at(100_00, 150_00), emptySet())
        assertTrue(BudgetAlertPlanner.plan(march, at(120_00, 150_00), full.sent).post.isEmpty())
    }
}
