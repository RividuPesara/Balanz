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

    private suspend fun transfer(): Triple<Long, Long, Long> {
        val cash = graph.addAccount("Cash", sender = null, balance = 10_000_00)
        val wallet = graph.addAccount("Wallet", sender = null, balance = 0)
        return Triple(cash, wallet, ledger.saveTransfer(txn(cash, TxnType.EXPENSE, 5_000_00), wallet))
    }

    private suspend fun balances(vararg ids: Long) = ids.map { graph.accounts.get(it)!!.balanceCents }

    @Test fun deletingOneSideOfAHandMadeTransferRemovesBoth() = runBlocking<Unit> {
        val (cash, wallet, id) = transfer()
        ledger.delete(id)
        assertEquals(listOf(10_000_00L, 0L), balances(cash, wallet))
        assertEquals(0, graph.transactions.all().size)
    }

    @Test fun editingOneSideOfAHandMadeTransferEditsBoth() = runBlocking<Unit> {
        val (cash, wallet, id) = transfer()
        ledger.save(graph.transactions.get(id)!!.copy(amountCents = 2_000_00, occurredAt = 9_000))
        assertEquals(listOf(8_000_00L, 2_000_00L), balances(cash, wallet))
        assertEquals(setOf(9_000L), graph.transactions.all().map { it.occurredAt }.toSet())
    }

    @Test fun turningATransferIntoSpendingRemovesTheHandMadeOtherSide() = runBlocking<Unit> {
        val (cash, wallet, id) = transfer()
        ledger.save(graph.transactions.get(id)!!.copy(type = TxnType.EXPENSE, transferGroupId = null))
        assertEquals(listOf(5_000_00L, 0L), balances(cash, wallet))
    }

    @Test fun turningABankTransferIntoSpendingSendsTheOtherSideBackToTheInbox() = runBlocking<Unit> {
        val out = graph.transactions.insert(txn(null, TxnType.EXPENSE, 500_00).copy(source = TxnSource.SMS))
        val inn = graph.transactions.insert(txn(null, TxnType.INCOME, 500_00).copy(source = TxnSource.SMS))
        graph.transactions.linkTransfer(out, inn)
        ledger.save(graph.transactions.get(out)!!.copy(type = TxnType.EXPENSE, transferGroupId = null))
        val other = graph.transactions.get(inn)!!
        assertEquals(listOf(TxnType.INCOME, TxnStatus.PENDING, null), listOf(other.type, other.status, other.transferGroupId))
    }

    @Test fun cashAccountWithoutAStartingBalanceCountsFromZero() = runBlocking<Unit> {
        val cash = graph.addAccount("Cash", sender = null)
        graph.transactions.insert(txn(cash, TxnType.INCOME, 100_00))
        ledger.save(txn(cash, TxnType.INCOME, 5_000_00))
        val id = ledger.save(txn(cash, TxnType.EXPENSE, 1_200_00))
        assertEquals(listOf(3_900_00L), balances(cash))
        ledger.delete(id)
        assertEquals(listOf(5_100_00L), balances(cash))
    }

    @Test fun aNotificationCannotChangeAPaymentThatIsAlreadyHandled() = runBlocking<Unit> {
        val food = CategoryRepo(graph.db, graph.clock).observeActive(CategoryKind.EXPENSE).first().first()
        val handled = graph.transactions.insert(txn(null, TxnType.EXPENSE, 500_00).copy(status = TxnStatus.PENDING))
        val waiting = graph.transactions.insert(txn(null, TxnType.EXPENSE, 500_00).copy(status = TxnStatus.PENDING))
        graph.transactions.markTransfer(handled)
        graph.transactions.confirmIfPending(handled, food)
        graph.transactions.confirmIfPending(waiting, food)
        assertEquals(TxnType.TRANSFER_OUT, graph.transactions.get(handled)!!.type)
        assertEquals(food.id, graph.transactions.get(waiting)!!.categoryId)
    }

    @Test fun clearingOlderPaymentsLeavesThemWithoutACategory() = runBlocking<Unit> {
        val id = graph.transactions.insert(txn(null, TxnType.EXPENSE, 500_00).copy(status = TxnStatus.PENDING, categoryId = 1, ruleId = 7))
        graph.transactions.confirmPendingBefore(2_000)
        assertNull(graph.transactions.get(id)!!.categoryId)
        assertEquals(0, graph.transactions.confirmedFromRule(7))
    }
}
