package com.balanz.core.domain

import com.balanz.core.model.BudgetChange
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BudgetCalculatorTest {

    private fun cat(id: Long, name: String, budget: Long? = null, kind: CategoryKind = CategoryKind.EXPENSE, archived: Boolean = false) =
        Category(id = id, name = name, kind = kind, iconKey = "misc", colorHex = "#000000", monthlyBudgetCents = budget, sortOrder = id.toInt(), isArchived = archived)

    private fun txn(categoryId: Long?, amount: Long, type: TxnType = TxnType.EXPENSE, status: TxnStatus = TxnStatus.CONFIRMED) =
        Transaction(accountId = 1, type = type, amountCents = amount, categoryId = categoryId, status = status, source = TxnSource.SMS, occurredAt = 0)

    private val food = cat(1, "Food", budget = 25_000_00)
    private val rent = cat(2, "Rent", budget = 40_000_00)
    private val misc = cat(3, "Misc")
    private val salary = cat(4, "Salary", kind = CategoryKind.INCOME)

    @Test fun unpaidFixedBillsAreSetAsideFromWhatIsLeftToSpend() {
        val bill = rent.copy(isFixed = true)
        val unpaid = BudgetCalculator.summarise(listOf(food, bill), listOf(txn(1, 5_000_00)))
        assertEquals(40_000_00L, unpaid.billsDueCents)
        assertEquals(20_000_00L, unpaid.flexLeftCents)
        assertEquals(25_000_00L, unpaid.flexBudgetCents)

        val paid = BudgetCalculator.summarise(listOf(food, bill), listOf(txn(1, 5_000_00), txn(2, 42_000_00)))
        assertEquals(0L, paid.billsDueCents)
        assertEquals(20_000_00L, paid.flexLeftCents)
    }

    @Test fun onlyFixedBillsLeavesNothingFlexible() {
        val s = BudgetCalculator.summarise(listOf(rent.copy(isFixed = true)), emptyList())
        assertNull(s.flexLeftCents)
        assertEquals(0L, s.flexBudgetCents)
    }

    @Test fun leftThisCycleOnlyCountsBudgetedCategories() {
        val s = BudgetCalculator.summarise(
            listOf(food, rent, misc, salary),
            listOf(txn(1, 10_000_00), txn(1, 5_000_00, status = TxnStatus.PENDING), txn(2, 40_000_00), txn(3, 999_00)),
        )
        assertEquals(65_000_00L, s.totalBudgetCents)
        assertEquals(55_000_00L, s.spentInBudgetedCents)
        assertEquals(10_000_00L, s.leftThisCycleCents)
        assertEquals(listOf("Misc"), s.noBudget.map { it.category.name })
        assertEquals(999_00L, s.noBudget.single().spentCents)
    }

    @Test fun leftoverCarriesOverUpToOneCycleOfBudget() {
        val s = BudgetCalculator.summarise(
            listOf(food, rent, misc),
            listOf(txn(1, 2_000_00)),
            previousCycle = listOf(txn(1, 15_000_00), txn(2, 45_000_00), txn(3, 1_000_00)),
        )
        val byName = s.budgeted.associateBy { it.category.name }
        assertEquals(10_000_00L, byName.getValue("Food").carriedCents)
        assertEquals(35_000_00L, byName.getValue("Food").budgetCents)
        // overspending last cycle carries nothing rather than a debt
        assertEquals(0L, byName.getValue("Rent").carriedCents)
        assertEquals(40_000_00L, byName.getValue("Rent").budgetCents)

        val idle = BudgetCalculator.summarise(listOf(food), emptyList(), previousCycle = emptyList())
        assertEquals(50_000_00L, idle.budgeted.single().budgetCents)
    }

    @Test fun transfersUnknownsAndUncategorisedAreNotSpending() {
        val s = BudgetCalculator.summarise(
            listOf(food),
            listOf(
                txn(1, 100, type = TxnType.TRANSFER_OUT),
                txn(1, 100, type = TxnType.UNKNOWN_OUT),
                txn(null, 100),
                txn(1, 100, type = TxnType.INCOME),
            ),
        )
        assertEquals(0L, s.budgeted.single().spentCents)
    }

    @Test fun levelsUseEightyAndHundredPercent() {
        val s = BudgetCalculator.summarise(
            listOf(cat(1, "A", 100_00), cat(2, "B", 100_00), cat(3, "C", 100_00), cat(4, "D", 100_00)),
            listOf(txn(1, 79_99), txn(2, 80_00), txn(3, 100_00), txn(4, 100_01)),
        )
        assertEquals(
            listOf(BudgetLevel.UNDER, BudgetLevel.NEAR, BudgetLevel.NEAR, BudgetLevel.OVER),
            s.budgeted.map { it.level },
        )
    }

    @Test fun noBudgetsHidesLeftThisCycle() {
        assertNull(BudgetCalculator.summarise(listOf(misc), listOf(txn(3, 100))).leftThisCycleCents)
    }

    @Test fun archivedCategoryIsNeverListedButItsSpendingStillCounts() {
        val old = cat(9, "Old", archived = true)
        val s = BudgetCalculator.summarise(listOf(old), listOf(txn(9, 1)))
        assertEquals(emptyList<String>(), (s.noBudget + s.budgeted).map { it.category.name })
        assertEquals(txn(9, 1).amountCents, s.archivedSpentCents)
    }

    @Test fun aBillALittleUnderItsBudgetIsPaid() {
        val bill = rent.copy(isFixed = true)
        assertEquals(0L, BudgetCalculator.summarise(listOf(bill), listOf(txn(2, 38_750_00))).billsDueCents)
        assertEquals(32_000_00L, BudgetCalculator.summarise(listOf(bill), listOf(txn(2, 8_000_00))).billsDueCents)
    }

    @Test fun aRefundGivesItsBudgetBack() {
        val s = BudgetCalculator.summarise(listOf(food), listOf(txn(1, 5_000_00), txn(1, 2_000_00, type = TxnType.REFUND)))
        assertEquals(3_000_00L, s.spentInBudgetedCents)
        assertEquals(22_000_00L, s.leftThisCycleCents)
    }

    @Test fun carryOverIsWhatWasLeftOfTheBudgetOfThatMonth() {
        fun carried(vararg changes: BudgetChange, fixed: Boolean = false) = BudgetCalculator.summarise(
            listOf(food.copy(isFixed = fixed, budgetChanges = changes.toList())), emptyList(), listOf(txn(1, 8_000_00)), cycleStart = 100, carriesFrom = 50,
        ).budgeted.single().carriedCents
        assertEquals(2_000_00L, carried(BudgetChange(10_000_00, 10), BudgetChange(25_000_00, 110)))
        assertEquals(0L, carried(BudgetChange(25_000_00, 90)))
        assertEquals(17_000_00L, carried(BudgetChange(25_000_00, 10)))
        assertEquals(0L, carried(BudgetChange(25_000_00, 10), fixed = true))
    }
}
