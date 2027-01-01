package com.balanz.feature.budget

import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.PlannedPaymentRepo
import com.balanz.core.data.UpcomingRepo
import com.balanz.core.model.Account
import com.balanz.core.model.Goal
import com.balanz.core.model.PlannedPayment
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class UpcomingViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root).also { it.clock.time = LocalDate.of(2026, 12, 20).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() } }
    private val vm by lazy {
        val categories = CategoryRepo(graph.db, graph.clock)
        val planned = PlannedPaymentRepo(graph.db, graph.clock)
        graph.screen(UpcomingViewModel(UpcomingRepo(graph.transactions, categories, graph.accounts, planned, graph.settings, graph.clock), categories, graph.accounts, planned, graph.settings, graph.pots))
    }

    @After fun tearDown() = graph.close()

    private suspend fun until(check: (UpcomingState) -> Boolean) = withTimeout(5_000) { vm.state.first { !it.loading && check(it) } }

    @Test fun aPaymentIsAddedPaidChangedAndDeleted() = runBlocking<Unit> {
        until { true }
        vm.startNew()
        vm.save()
        assertTrue(until { it.edit?.showErrors == true }.payments.isEmpty())
        vm.change { it.copy(name = "Gym", amount = "2,500", day = "25") }
        vm.save()
        val added = until { it.payments.isNotEmpty() }.payments.single()
        assertEquals(LocalDate.of(2026, 12, 25) to 2500_00L, added.due to added.amountCents)

        vm.markPaid(added)
        val next = until { it.payments.single().due.monthValue == 1 }.payments.single()
        vm.startEdit(next.plan!!)
        vm.change { it.copy(day = "28") }
        vm.save()
        until { it.payments.single().due == LocalDate.of(2027, 1, 28) }

        vm.startEdit(vm.state.value.payments.single().plan!!)
        vm.askDelete()
        assertEquals(1, until { it.edit?.confirmDelete == true }.payments.size)
        vm.delete()
        until { it.payments.isEmpty() }
    }

    @Test fun aRenamedPaymentKeepsWhatItTookFromItsPot() = runBlocking<Unit> {
        fun at(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        suspend fun saved() = graph.pots.observe().first().single().savedCents
        suspend fun pay(name: String, date: LocalDate) = graph.transactions.insert(Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 45_000_00, merchant = name, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = at(date)))
        val rent = graph.plannedPayments.add(PlannedPayment(name = "Rent", amountCents = 45_000_00, dayOfMonth = 1))
        graph.goals.add(Goal(name = "Rent", targetCents = 45_000_00, manualCents = 100_000_00, plannedPaymentId = rent))
        graph.clock.time = at(LocalDate.of(2027, 1, 10))
        pay("Rent", LocalDate.of(2027, 1, 1))
        assertEquals(55_000_00L, saved())

        suspend fun rename(name: String) {
            vm.startEdit(until { it.payments.isNotEmpty() }.payments.single().plan!!)
            vm.change { it.copy(name = name) }
            vm.save()
            until { it.payments.single().name == name }
        }
        rename("Flat")
        assertEquals(55_000_00L, saved())
        assertEquals(LocalDate.of(2027, 2, 1), vm.state.value.payments.single().due)
        // back to the old name the same payment matches again and is not taken twice
        rename("Rent")
        assertEquals(55_000_00L, saved())

        pay("Rent", LocalDate.of(2027, 2, 1))
        assertEquals(10_000_00L, saved())
    }

    @Test fun aPaymentMarkedAsPaidTakesFromItsPotOnce() = runBlocking<Unit> {
        fun at(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        suspend fun saved() = graph.pots.observe().first().single().savedCents
        suspend fun pay(date: LocalDate) = graph.transactions.insert(Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 45_000_00, merchant = "Rent", status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = at(date)))
        val rent = graph.plannedPayments.add(PlannedPayment(name = "Rent", amountCents = 45_000_00, dayOfMonth = 1))
        graph.goals.add(Goal(name = "Rent", targetCents = 45_000_00, manualCents = 100_000_00, plannedPaymentId = rent))
        graph.clock.time = at(LocalDate.of(2027, 1, 2))
        vm.markPaid(until { it.payments.isNotEmpty() }.payments.single())
        until { it.payments.single().due == LocalDate.of(2027, 2, 1) }
        assertEquals(55_000_00L, saved())

        // the bank message for the same rent arrives later
        pay(LocalDate.of(2027, 1, 3))
        assertEquals(55_000_00L, saved())
        pay(LocalDate.of(2027, 2, 1))
        assertEquals(10_000_00L, saved())
    }

    @Test fun aCardBillNeedsNoAmountOrName() = runBlocking<Unit> {
        graph.accounts.add(Account(name = "Visa", iconKey = null, sender = "CARD", accountSuffix = null, balanceCents = null, balanceUpdatedAt = null, isCredit = true))
        until { it.cards.isNotEmpty() }
        vm.startNew()
        vm.change { it.copy(isCard = true, day = "15") }
        vm.save()
        val bill = until { it.payments.isNotEmpty() }.payments.single()
        assertEquals(listOf("Visa bill", LocalDate.of(2027, 1, 15), 0L), listOf(bill.name, bill.due, bill.amountCents))
    }

    @Test fun wrongDaysAndAmountsAreNotSaved() {
        val ok = PlannedEdit(name = "Gym", amount = "2500", day = "5")
        assertTrue(ok.valid)
        listOf(ok.copy(day = "32"), ok.copy(day = "0"), ok.copy(amount = ""), ok.copy(amount = "abc"), ok.copy(name = " "), ok.copy(isCard = true), ok.copy(isCard = true, cardId = 1, amount = "abc"))
            .forEach { assertFalse("$it", it.valid) }
    }
}
