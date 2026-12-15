package com.balanz.core.data

import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.TestGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ManualLedgerTest {

    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private val ledger by lazy { ManualLedger(graph.transactions, graph.accounts, DbTransaction(graph.db), graph.clock) }

    @After fun tearDown() = graph.close()

    private fun txn(accountId: Long?, type: TxnType, cents: Long) =
        Transaction(accountId = accountId, type = type, amountCents = cents, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 1_000)

    @Test fun cashBalanceFollowsAddEditAndDelete() = runBlocking<Unit> {
        val cash = graph.addAccount("Cash", sender = null, balance = 5_000_00)
        val id = ledger.save(txn(cash, TxnType.EXPENSE, 1_200_00))
        assertEquals(3_800_00L, graph.accounts.get(cash)!!.balanceCents)

        ledger.save(graph.transactions.get(id)!!.copy(amountCents = 200_00))
        assertEquals(4_800_00L, graph.accounts.get(cash)!!.balanceCents)

        ledger.save(graph.transactions.get(id)!!.copy(type = TxnType.INCOME))
        assertEquals(5_200_00L, graph.accounts.get(cash)!!.balanceCents)

        ledger.delete(id)
        assertEquals(5_000_00L, graph.accounts.get(cash)!!.balanceCents)
        assertNull(graph.transactions.get(id))
    }

    @Test fun movingBetweenAccountsUndoesTheOldOne() = runBlocking<Unit> {
        val cash = graph.addAccount("Cash", sender = null, balance = 1_000_00)
        val wallet = graph.addAccount("Wallet", sender = null, balance = 1_000_00)
        val id = ledger.save(txn(cash, TxnType.EXPENSE, 300_00))
        ledger.save(graph.transactions.get(id)!!.copy(accountId = wallet))
        assertEquals(1_000_00L, graph.accounts.get(cash)!!.balanceCents)
        assertEquals(700_00L, graph.accounts.get(wallet)!!.balanceCents)
    }

    @Test fun bankAccountsKeepTheBankBalance() = runBlocking<Unit> {
        val bank = graph.addAccount("Bank", sender = "BANK", balance = 9_000_00)
        ledger.save(txn(bank, TxnType.EXPENSE, 1_000_00))
        assertEquals(9_000_00L, graph.accounts.get(bank)!!.balanceCents)
    }

    @Test fun confirmingACategoryExplainsAGap() = runBlocking<Unit> {
        val id = graph.transactions.insert(txn(null, TxnType.UNKNOWN_OUT, 500_00).copy(status = TxnStatus.PENDING, source = TxnSource.INFERRED))
        val food = CategoryRepo(graph.db, graph.clock).observeActive(CategoryKind.EXPENSE).first().first()
        graph.transactions.confirmCategory(id, food)
        val t = graph.transactions.get(id)!!
        assertEquals(TxnType.EXPENSE, t.type)
        assertEquals(TxnStatus.CONFIRMED, t.status)
        assertEquals(food.id, t.categoryId)
    }

    @Test fun markingATransferKeepsTheSide() = runBlocking<Unit> {
        val out = graph.transactions.insert(txn(null, TxnType.EXPENSE, 500_00).copy(status = TxnStatus.PENDING))
        val inn = graph.transactions.insert(txn(null, TxnType.UNKNOWN_IN, 500_00).copy(status = TxnStatus.PENDING))
        graph.transactions.markTransfer(out)
        graph.transactions.markTransfer(inn)
        assertEquals(TxnType.TRANSFER_OUT, graph.transactions.get(out)!!.type)
        assertEquals(TxnType.TRANSFER_IN, graph.transactions.get(inn)!!.type)
        assertNotNull(graph.transactions.get(out)!!.transferGroupId)
    }
}
