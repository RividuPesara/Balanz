package com.balanz.feature.budget

import androidx.lifecycle.SavedStateHandle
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
import org.junit.Assert.assertFalse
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
class CategoryViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }

    @After fun tearDown() = graph.close()

    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private suspend fun spend(date: LocalDate, rupees: Long, category: Long, type: TxnType = TxnType.EXPENSE) = graph.transactions.insert(
        Transaction(accountId = null, type = type, amountCents = rupees * 100, categoryId = category, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = millis(date)),
    )

    private fun open(id: Long, day: LocalDate? = null) = graph.screen(
        CategoryViewModel(SavedStateHandle(mapOf("categoryId" to id, "day" to (day?.toEpochDay() ?: -1L))), categories, graph.transactions, graph.accounts, graph.settings, graph.clock),
    )

    private suspend fun CategoryViewModel.until(check: (CategoryState) -> Boolean) = withTimeout(5_000) { state.first { !it.loading && check(it) } }

    @Test fun showsOnlyThisCategoryAndWhatIsLeft() = runBlocking<Unit> {
        graph.clock.time = millis(LocalDate.of(2026, 12, 22))
        val (food, other) = categories.observeActive(CategoryKind.EXPENSE).first().filter { !it.isFixed }
        categories.setBudget(food.id, 10_000_00)
        spend(LocalDate.of(2026, 12, 3), 3000, food.id)
        spend(LocalDate.of(2026, 12, 5), 1000, food.id, TxnType.REFUND)
        spend(LocalDate.of(2026, 12, 4), 700, other.id)
        spend(LocalDate.of(2026, 11, 4), 4000, food.id)

        val s = open(food.id).until { it.spend != null }

        assertEquals(2000_00L, s.spend!!.spentCents)
        assertEquals(8000_00L, s.leftCents)
        assertEquals(800_00L, s.perDayCents)
        assertEquals(2, s.transactions.size)
        assertEquals(listOf(4000_00L, 2000_00L), s.trend.takeLast(2).map { it.second })
    }

    @Test fun opensOnTheMonthThatWasOnScreenAndStepsBackToToday() = runBlocking<Unit> {
        graph.clock.time = millis(LocalDate.of(2026, 12, 22))
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first()
        spend(LocalDate.of(2026, 11, 4), 4000, food.id)
        val vm = open(food.id, LocalDate.of(2026, 11, 1))

        val november = vm.until { it.spend != null }
        assertFalse(november.isCurrent)
        assertEquals(4000_00L, november.spend!!.spentCents)
        assertNull(november.perDayCents)

        vm.next()
        assertEquals(LocalDate.of(2026, 12, 1), vm.until { it.isCurrent }.cycle!!.start)
        vm.previous()
        assertEquals(LocalDate.of(2026, 11, 1), vm.until { !it.isCurrent }.cycle!!.start)
    }

    @Test fun aBudgetIsSetAndRemovedHere() = runBlocking<Unit> {
        graph.clock.time = millis(LocalDate.of(2026, 12, 22))
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first()
        val vm = open(food.id)
        vm.until { it.spend != null }
        vm.startEdit()
        vm.saveEdit()
        assertTrue(vm.until { it.edit?.showError == true }.edit!!.showError)

        vm.onEditText("5,000")
        vm.saveEdit()
        assertEquals(5000_00L, vm.until { it.edit == null && it.leftCents != null }.leftCents)

        vm.startEdit()
        vm.removeBudget()
        vm.until { it.edit == null && it.leftCents == null }
    }
}
