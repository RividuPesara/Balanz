package com.balanz.feature.budget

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
    private val vm by lazy { graph.screen(GoalsViewModel(graph.goals)) }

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

    @Test fun goalNeedsANameAndATarget() {
        assertFalse(GoalEdit().valid)
        assertFalse(GoalEdit(name = "Trip", target = "0").valid)
        assertFalse(GoalEdit(name = "Trip", target = "1000", saved = "-5").valid)
        assertTrue(GoalEdit(name = "Trip", target = "1000").valid)
    }
}
