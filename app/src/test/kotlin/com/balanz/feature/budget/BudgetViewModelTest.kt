package com.balanz.feature.budget

import com.balanz.core.data.CategoryRepo
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.TestGraph
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class BudgetViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.systemDefault()
    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private val graph by lazy { TestGraph(tmp.root).also { it.clock.time = millis(LocalDate.of(2026, 3, 21)) } }
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }
    private val vm by lazy { BudgetViewModel(graph.transactions, categories, graph.settings, graph.clock) }

    @After fun tearDown() = graph.close()

    private suspend fun spend(cents: Long, date: LocalDate, categoryId: Long?) = graph.transactions.insert(
        Transaction(
            accountId = null, type = TxnType.EXPENSE, amountCents = cents, categoryId = categoryId,
            status = if (categoryId == null) TxnStatus.PENDING else TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = millis(date),
        ),
    )

    private suspend fun income(cents: Long, date: LocalDate) = graph.transactions.insert(
        Transaction(accountId = null, type = TxnType.INCOME, amountCents = cents, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = millis(date)),
    )

    @Test fun summaryCoversTheCycleAndSplitsBudgeted() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val (food, transport) = categories.observeActive(CategoryKind.EXPENSE).first().let { it[2] to it[3] }
        categories.setBudget(food.id, 10_000_00)
        spend(4_000_00, LocalDate.of(2026, 3, 5), food.id)
        spend(1_500_00, LocalDate.of(2026, 3, 6), transport.id)
        spend(700_00, LocalDate.of(2026, 3, 7), null)
        spend(9_999_00, LocalDate.of(2026, 2, 27), food.id)

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.summary.budgeted.isNotEmpty() && it.uncategorisedCount == 1 } }
        assertEquals(6_000_00L, s.summary.leftThisCycleCents)
        assertEquals(1_500_00L, s.noBudgetSpentCents)
        assertEquals(700_00L, s.uncategorisedCents)
        assertEquals(11, s.daysLeft)
        assertEquals(6_000_00L / 11, s.perDayCents)

        vm.previous()
        val before = withTimeout(5_000) { vm.state.first { !it.isCurrent } }
        assertEquals(LocalDate.of(2026, 2, 1), before.cycle!!.start)
        assertEquals(9_999_00L, before.summary.spentInBudgetedCents)
        assertNull(before.perDayCents)
    }

    @Test fun editSetsChangesAndRemovesABudget() = runBlocking<Unit> {
        val food = categories.observeActive(CategoryKind.EXPENSE).first()[2]
        withTimeout(5_000) { vm.state.first { !it.loading } }

        vm.startEdit(food)
        vm.onEditText("abc")
        vm.saveEdit()
        assertTrue(withTimeout(5_000) { vm.state.first { it.edit?.showError == true } }.edit!!.showError)

        vm.onEditText("25,000")
        vm.saveEdit()
        withTimeout(5_000) { vm.state.first { it.edit == null && it.summary.budgeted.isNotEmpty() } }
        assertEquals(25_000_00L, categories.observeAll().first().first { it.id == food.id }.monthlyBudgetCents)

        val withBudget = categories.observeAll().first().first { it.id == food.id }
        vm.startEdit(withBudget)
        assertEquals("25,000", withTimeout(5_000) { vm.state.first { it.edit != null } }.edit!!.text)
        vm.removeBudget()
        withTimeout(5_000) { vm.state.first { it.edit == null && it.summary.budgeted.isEmpty() } }
        assertNull(categories.observeAll().first().first { it.id == food.id }.monthlyBudgetCents)
    }

    @Test fun trendTotalsTheLastSixCycles() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val food = categories.observeActive(CategoryKind.EXPENSE).first()[2]
        spend(1_000_00, LocalDate.of(2026, 3, 2), food.id)
        spend(500_00, LocalDate.of(2026, 3, 3), null)
        spend(2_000_00, LocalDate.of(2026, 1, 15), food.id)
        spend(9_000_00, LocalDate.of(2025, 9, 15), food.id)

        val s = withTimeout(5_000) { vm.state.first { it.trend.lastOrNull()?.spentCents == 1_500_00L } }
        assertEquals((5L downTo 0L).map { LocalDate.of(2026, 3, 1).minusMonths(it) }, s.trend.map { it.start })
        assertEquals(listOf(0L, 0L, 0L, 2_000_00L, 0L, 1_500_00L), s.trend.map { it.spentCents })
        assertEquals(1_000_00L, s.summary.budgeted.sumOf { it.spentCents } + s.noBudgetSpentCents)
    }

    @Test fun suggestedBudgetsCanBeEditedAndApplied() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val rent = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "rent" }
        listOf(1L, 2L, 3L).forEach { back ->
            val month = LocalDate.of(2026, 3, 1).minusMonths(back)
            income(150_000_00, month.plusDays(1))
            spend(40_000_00, month.plusDays(2), rent.id)
        }
        withTimeout(5_000) { vm.state.first { !it.loading } }
        vm.suggest()
        val plan = withTimeout(5_000) { vm.state.first { it.plan != null } }.plan!!
        assertEquals(150_000_00L, plan.plan.incomeCents)
        assertEquals("40,000", plan.amounts[rent.id])

        vm.onPlanAmount(rent.id, "42000")
        vm.applyPlan()
        val done = withTimeout(5_000) { vm.state.first { s -> s.summary.budgeted.size == plan.included.size } }
        assertEquals(42_000_00L, done.summary.budgeted.first { it.category.id == rent.id }.budgetCents)
    }
}
