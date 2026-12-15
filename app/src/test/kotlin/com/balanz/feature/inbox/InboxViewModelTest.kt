package com.balanz.feature.inbox

import com.balanz.core.data.CategoryRepo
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class InboxViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private val vm by lazy { InboxViewModel(graph.transactions, graph.unmatched, graph.pipeline, graph.accounts, CategoryRepo(graph.db, graph.clock)) }

    @After fun tearDown() = graph.close()

    private suspend fun add(accountId: Long, type: TxnType, at: Long, status: TxnStatus = TxnStatus.PENDING) = graph.transactions.insert(
        Transaction(accountId = accountId, type = type, amountCents = 5_000_00, status = status, source = TxnSource.SMS, occurredAt = at),
    )

    @Test fun pendingPaymentPairsWithAConfirmedArrival() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val b = graph.addAccount("Bank B", "BANKB")
        val out = add(a, TxnType.EXPENSE, 10_000)
        val inn = add(b, TxnType.INCOME, 20_000, TxnStatus.CONFIRMED)

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.pending.isNotEmpty() } }
        val hint = s.pending.single().transfer!!
        assertEquals("Bank B", hint.otherAccount)
        assertEquals(out, hint.outflowId)
        assertEquals(inn, hint.inflowId)

        vm.linkTransfer(hint)
        withTimeout(5_000) { vm.state.first { it.pending.isEmpty() } }
        assertEquals(TxnType.TRANSFER_OUT, graph.transactions.get(out)!!.type)
        assertEquals(TxnType.TRANSFER_IN, graph.transactions.get(inn)!!.type)
    }

    @Test fun pickingACategoryClearsTheItem() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val id = add(a, TxnType.EXPENSE, 10_000)
        val s = withTimeout(5_000) { vm.state.first { it.pending.isNotEmpty() } }
        assertNull(s.pending.single().transfer)

        vm.pickCategory(id, s.expense.first())
        withTimeout(5_000) { vm.state.first { it.pending.isEmpty() } }
        assertEquals(TxnStatus.CONFIRMED, graph.transactions.get(id)!!.status)
    }
}
