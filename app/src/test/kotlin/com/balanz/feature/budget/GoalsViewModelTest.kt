package com.balanz.feature.budget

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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class GoalsViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private val vm by lazy { graph.screen(GoalsViewModel(graph.goals, graph.pots, graph.plannedPayments)) }

    @After fun tearDown() = graph.close()

    @Test fun goalCountsMoneyPutAsideAndPaymentsSentToIt() = runBlocking<Unit> {
        vm.startNew()
        vm.change { it.copy(name = "Laptop", target = "300,000", saved = "50000") }
        vm.save()
        val goal = withTimeout(5_000) { vm.state.first { it.goals.isNotEmpty() } }.goals.single().goal

        val id = graph.transactions.insert(Transaction(accountId = null, type = TxnType.TRANSFER_OUT, amountCents = 25_000_00, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 1))
        graph.transactions.setGoal(id, goal.id)
        val p = withTimeout(5_000) { vm.state.first { it.goals.single().sentCents > 0 } }.goals.single()
        assertEquals(75_000_00L, p.savedCents)
        assertEquals(0.25, p.ratio, 0.001)

        vm.open(goal)
        vm.askDelete()
        assertTrue(withTimeout(5_000) { vm.state.first { it.edit?.confirmDelete == true } }.goals.isNotEmpty())
        vm.cancelDelete()
        assertFalse(withTimeout(5_000) { vm.state.first { it.edit?.confirmDelete == false } }.goals.isEmpty())
        vm.delete()
        withTimeout(5_000) { vm.state.first { it.goals.isEmpty() } }
        assertNull(graph.transactions.get(id)!!.goalId)
    }

    @Test fun theDateOfAGoalIsKeptAndCanBeCleared() = runBlocking<Unit> {
        val date = LocalDate.of(2027, 6, 1)
        vm.startNew()
        vm.change { it.copy(name = "Trip", target = "60,000", date = date) }
        vm.save()
        val goal = withTimeout(5_000) { vm.state.first { it.goals.isNotEmpty() } }.goals.single().goal
        assertEquals(date, goal.targetDate)

        vm.open(goal)
        assertEquals(date, withTimeout(5_000) { vm.state.first { it.edit != null } }.edit!!.date)
        vm.change { it.copy(date = null) }
        vm.save()
        withTimeout(5_000) { vm.state.first { it.goals.single().goal.targetDate == null } }
    }

    @Test fun aPotForRentFillsUpAndTheRentTakesItsShare() = runBlocking<Unit> {
        val zone = java.time.ZoneId.systemDefault()
        fun at(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        graph.clock.time = at(LocalDate.of(2026, 3, 10))
        val rent = graph.plannedPayments.add(PlannedPayment(name = "Rent", amountCents = 45_000_00, dayOfMonth = 1))
        val payment = withTimeout(5_000) { vm.state.first { it.payments.isNotEmpty() } }.payments.single()
        assertEquals(rent, payment.id)

        vm.startNew()
        vm.link(payment)
        val draft = withTimeout(5_000) { vm.state.first { it.edit?.plannedPaymentId == rent } }.edit!!
        assertEquals("Rent", draft.name)
        assertEquals(45_000_00L, draft.targetCents)
        vm.save()
        val pot = withTimeout(5_000) { vm.state.first { it.goals.isNotEmpty() } }.goals.single()
        assertEquals(LocalDate.of(2026, 4, 1), pot.due)

        listOf("30000", "20000").forEach { amount ->
            vm.open(pot.goal)
            vm.change { it.copy(move = amount) }
            vm.putIn()
        }
        assertTrue(withTimeout(5_000) { vm.state.first { it.goals.single().savedCents == 50_000_00L } }.goals.single().reached)

        // the rent goes out and takes what it costs from the pot, the rest stays for next month
        graph.clock.time = at(LocalDate.of(2026, 4, 2))
        graph.transactions.insert(Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 45_000_00, merchant = "Rent for April", status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = at(LocalDate.of(2026, 4, 1))))
        val after = withTimeout(5_000) { vm.state.first { it.goals.single().usedCents > 0 } }.goals.single()
        assertEquals(5_000_00L, after.savedCents)
        assertEquals(LocalDate.of(2026, 5, 1), after.due)

        vm.open(after.goal)
        vm.change { it.copy(move = "2000") }
        vm.takeOut()
        withTimeout(5_000) { vm.state.first { it.goals.single().savedCents == 3_000_00L } }
    }

    @Test fun aPotOfYourOwnThatRepeatsStartsAgainWhenItIsSpent() = runBlocking<Unit> {
        graph.clock.time = LocalDate.of(2026, 3, 10).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val date = LocalDate.now().plusDays(20)
        vm.startNew()
        vm.change { it.copy(name = "Insurance", target = "12,000", saved = "12000", date = date, repeatMonths = 3) }
        vm.save()
        val pot = withTimeout(5_000) { vm.state.first { it.goals.isNotEmpty() } }.goals.single()
        assertEquals(3, pot.goal.repeatMonths)

        vm.open(pot.goal)
        withTimeout(5_000) { vm.state.first { it.editing != null } }
        vm.used()
        // the pot and its date are two tables, so either can show first
        val next = withTimeout(5_000) { vm.state.first { it.goals.single().let { g -> g.savedCents == 0L && g.goal.targetDate != date } } }.goals.single()
        assertEquals(date.plusMonths(3), next.goal.targetDate)
    }

    @Test fun aPotTiedToAPaymentLaterKeepsWhatEarlierPaymentsWouldHaveTaken() = runBlocking<Unit> {
        val zone = java.time.ZoneId.systemDefault()
        fun at(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        graph.clock.time = at(LocalDate.of(2026, 1, 5))
        vm.startNew()
        vm.change { it.copy(name = "House", target = "45,000", saved = "40000") }
        vm.save()
        val pot = withTimeout(5_000) { vm.state.first { it.goals.isNotEmpty() } }.goals.single()
        val rent = graph.plannedPayments.add(PlannedPayment(name = "Rent", amountCents = 45_000_00, dayOfMonth = 1))
        graph.transactions.insert(Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 45_000_00, merchant = "Rent", status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = at(LocalDate.of(2026, 2, 1))))

        graph.clock.time = at(LocalDate.of(2026, 2, 10))
        vm.open(pot.goal)
        vm.change { it.copy(plannedPaymentId = rent) }
        vm.save()
        val linked = withTimeout(5_000) { vm.state.first { it.goals.single().paymentName == "Rent" } }.goals.single()
        assertEquals(40_000_00L, linked.savedCents)
        assertEquals(0L, linked.usedCents)
    }

    @Test fun whatARemovedPaymentTookStaysTaken() = runBlocking<Unit> {
        val zone = java.time.ZoneId.systemDefault()
        fun at(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        graph.clock.time = at(LocalDate.of(2026, 3, 10))
        val rent = graph.plannedPayments.add(PlannedPayment(name = "Rent", amountCents = 45_000_00, dayOfMonth = 1))
        graph.goals.add(com.balanz.core.model.Goal(name = "Rent", targetCents = 45_000_00, manualCents = 50_000_00, plannedPaymentId = rent))
        graph.clock.time = at(LocalDate.of(2026, 4, 2))
        graph.transactions.insert(Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 45_000_00, merchant = "Rent", status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = at(LocalDate.of(2026, 4, 1))))
        withTimeout(5_000) { vm.state.first { it.goals.singleOrNull()?.savedCents == 5_000_00L } }

        graph.pots.keepWhatWasUsed(rent)
        graph.plannedPayments.delete(rent)
        val own = withTimeout(5_000) { vm.state.first { it.goals.single().goal.plannedPaymentId == null } }.goals.single()
        assertEquals(5_000_00L, own.savedCents)
    }

    @Test fun aCardBillSeenOnlyOnTheCardEmptiesItsPot() = runBlocking<Unit> {
        val zone = java.time.ZoneId.systemDefault()
        fun at(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        graph.clock.time = at(LocalDate.of(2026, 3, 10))
        val card = graph.accounts.add(com.balanz.core.model.Account(name = "Visa", iconKey = null, sender = "CARD", accountSuffix = null, balanceCents = null, balanceUpdatedAt = null, isCredit = true))
        val bill = graph.plannedPayments.add(PlannedPayment(name = "Visa bill", amountCents = null, dayOfMonth = 1, cardAccountId = card))
        graph.goals.add(com.balanz.core.model.Goal(name = "Visa", targetCents = 45_000_00, manualCents = 50_000_00, plannedPaymentId = bill))
        graph.clock.time = at(LocalDate.of(2026, 4, 2))
        listOf(TxnType.TRANSFER_IN to 45_000_00L, TxnType.REFUND to 2_000_00L).forEach { (type, cents) ->
            graph.transactions.insert(Transaction(accountId = card, type = type, amountCents = cents, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = at(LocalDate.of(2026, 4, 1))))
        }
        val pot = withTimeout(5_000) { vm.state.first { (it.goals.singleOrNull()?.usedCents ?: 0) > 0 } }.goals.single()
        assertEquals(5_000_00L, pot.savedCents)
        assertEquals(LocalDate.of(2026, 5, 1), pot.due)
    }

    @Test fun moreThanIsInAPotCannotBeTakenOut() = runBlocking<Unit> {
        vm.startNew()
        vm.change { it.copy(name = "Trip", target = "60,000", saved = "10000") }
        vm.save()
        val pot = withTimeout(5_000) { vm.state.first { it.goals.isNotEmpty() } }.goals.single()
        vm.open(pot.goal)
        withTimeout(5_000) { vm.state.first { it.editing != null } }
        vm.change { it.copy(move = "15000") }
        vm.takeOut()
        assertTrue(withTimeout(5_000) { vm.state.first { it.edit?.moveError == true } }.edit != null)
        assertEquals(10_000_00L, vm.state.value.goals.single().savedCents)
    }

    @Test fun goalNeedsANameAndATarget() {
        assertFalse(GoalEdit().valid)
        assertFalse(GoalEdit(name = "Trip", target = "0").valid)
        assertFalse(GoalEdit(name = "Trip", target = "1000", saved = "-5").valid)
        assertTrue(GoalEdit(name = "Trip", target = "1000").valid)
    }
}
