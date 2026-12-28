package com.balanz.feature.transaction

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.DbTransaction
import com.balanz.core.data.ManualLedger
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.TestGraph
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.delay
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class TransactionEditViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.systemDefault()
    private val graph by lazy { TestGraph(tmp.root).also { it.clock.time = LocalDate.of(2026, 3, 10).atTime(9, 30).atZone(zone).toInstant().toEpochMilli() } }
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }

    @After fun tearDown() = graph.close()

    private fun vm(vararg args: Pair<String, Any>) = vm(SavedStateHandle(mapOf(*args)))

    private fun vm(saved: SavedStateHandle) = graph.screen(TransactionEditViewModel(
        saved,
        graph.transactions,
        ManualLedger(graph.transactions, graph.accounts, DbTransaction(graph.db), graph.clock),
        graph.accounts,
        categories,
        graph.rules,
        graph.goals,
        graph.tags,
        graph.pipeline,
        graph.clock,
    ))

    private suspend fun TransactionEditViewModel.ready() = withTimeout(5_000) { state.first { !it.loading } }

    private suspend fun TransactionEditViewModel.finished() = withTimeout(5_000) { state.first { it.done } }

    @Test fun aPaymentShowsItsArchivedCategory() = runBlocking<Unit> {
        val food = categories.findActive("Food", CategoryKind.EXPENSE)!!
        val id = graph.transactions.insert(Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 500_00, categoryId = food.id, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 1))
        categories.setArchived(food.id, true)
        val s = vm(TransactionEditViewModel.TXN_ID_ARG to id).ready()
        assertEquals(food.id, s.draft.categoryId)
        assertTrue(s.categories.any { it.id == food.id })
        assertTrue(vm().ready().categories.none { it.id == food.id })
    }

    @Test fun newEntryIsManualAndConfirmed() = runBlocking<Unit> {
        val cash = graph.addAccount("Cash", sender = null, balance = 1_000_00)
        val v = vm(TransactionEditViewModel.ACCOUNT_ID_ARG to cash)
        assertEquals(cash, v.ready().draft.accountId)
        val food = v.state.value.expense.first()
        v.onAmount("250.50")
        v.onCategory(food.id)
        v.save()
        v.finished()

        val t = graph.transactions.observeRecent(1).first().single()
        assertEquals(TxnSource.MANUAL, t.source)
        assertEquals(TxnStatus.CONFIRMED, t.status)
        assertEquals(TxnType.EXPENSE, t.type)
        assertEquals(250_50L, t.amountCents)
        assertEquals(food.id, t.categoryId)
        assertEquals(749_50L, graph.accounts.get(cash)!!.balanceCents)
    }

    @Test fun tappingSaveTwiceAddsOnePayment() = runBlocking<Unit> {
        val cash = graph.addAccount("Cash", sender = null, balance = 1_000_00)
        val v = vm(TransactionEditViewModel.ACCOUNT_ID_ARG to cash)
        v.ready()
        v.onAmount("100")
        v.save()
        v.save()
        v.finished()
        assertEquals(1, graph.transactions.all().size)
        assertEquals(900_00L, graph.accounts.get(cash)!!.balanceCents)
    }

    @Test fun transferBetweenTwoAccountsRecordsBothSides() = runBlocking<Unit> {
        val cash = graph.addAccount("Cash", sender = null, balance = 1_000_00)
        val wallet = graph.addAccount("Wallet", sender = null, balance = 0)
        val v = vm(TransactionEditViewModel.ACCOUNT_ID_ARG to cash)
        v.ready()
        v.onFlow(MoneyFlow.TRANSFER)
        v.onAmount("400")
        v.onToAccount(wallet)
        v.save()
        v.finished()

        val both = graph.transactions.observeRecent(5).first()
        assertEquals(setOf(TxnType.TRANSFER_OUT, TxnType.TRANSFER_IN), both.map { it.type }.toSet())
        assertEquals(1, both.map { it.transferGroupId }.distinct().size)
        assertEquals(600_00L, graph.accounts.get(cash)!!.balanceCents)
        assertEquals(400_00L, graph.accounts.get(wallet)!!.balanceCents)
    }

    @Test fun aForeignPaymentStartsWithoutAnAmountAndTakesTheRupees() = runBlocking<Unit> {
        val bank = graph.addAccount("Bank", sender = "BANK", balance = 10_000_00)
        val id = graph.transactions.insert(Transaction(accountId = bank, type = TxnType.EXPENSE, amountCents = 0, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = graph.clock.now(), note = "USD 40.00"))
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to id)
        assertEquals("", v.ready().draft.amount)
        v.save()
        assertFalse(v.state.value.done)
        v.onAmount("12000")
        v.save()
        // the first save only asks for a category
        v.save()
        v.finished()

        assertEquals(12_000_00L, graph.transactions.get(id)!!.amountCents)
        assertEquals("USD 40.00", graph.transactions.get(id)!!.note)
    }

    @Test fun badAmountShowsAnErrorAndSavesNothing() = runBlocking<Unit> {
        val v = vm()
        v.ready()
        v.onAmount("12.345")
        v.save()
        assertTrue(v.state.value.showErrors)
        assertFalse(v.state.value.done)
        assertTrue(graph.transactions.observeRecent(1).first().isEmpty())
    }

    @Test fun switchingSidesDropsTheCategory() = runBlocking<Unit> {
        val v = vm()
        v.ready()
        v.onCategory(v.state.value.expense.first().id)
        v.onFlow(MoneyFlow.IN)
        assertNull(v.state.value.draft.categoryId)
    }

    @Test fun editingTheDateKeepsTheTimeOfDay() = runBlocking<Unit> {
        val at = LocalDate.of(2026, 3, 5).atTime(18, 45).atZone(zone).toInstant().toEpochMilli()
        val id = graph.transactions.insert(
            Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 500_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = at, rawSms = "Paid"),
        )
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to id)
        assertEquals(LocalDate.of(2026, 3, 5), v.ready().draft.date)
        v.onDate(LocalDate.of(2026, 3, 4))
        v.save()
        v.save()
        v.finished()

        val t = graph.transactions.get(id)!!
        val local = Instant.ofEpochMilli(t.occurredAt).atZone(zone)
        assertEquals(LocalDate.of(2026, 3, 4), local.toLocalDate())
        assertEquals(18, local.hour)
        assertEquals(TxnStatus.PENDING, t.status)
        assertEquals(TxnSource.SMS, t.source)
    }

    @Test fun gapStaysUnexplainedUntilACategoryIsPicked() = runBlocking<Unit> {
        val id = graph.transactions.insert(
            Transaction(accountId = null, type = TxnType.UNKNOWN_OUT, amountCents = 500_00, status = TxnStatus.PENDING, source = TxnSource.INFERRED, occurredAt = 1_000),
        )
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to id)
        v.ready()
        v.onNote("cash withdrawal")
        v.save()
        v.save()
        v.finished()
        assertEquals(TxnType.UNKNOWN_OUT, graph.transactions.get(id)!!.type)

        val v2 = vm(TransactionEditViewModel.TXN_ID_ARG to id)
        v2.ready()
        v2.onFlow(MoneyFlow.TRANSFER)
        v2.save()
        v2.finished()
        val t = graph.transactions.get(id)!!
        assertEquals(TxnType.TRANSFER_OUT, t.type)
        assertEquals(TxnStatus.CONFIRMED, t.status)
    }

    @Test fun goalAndTagsAreSavedWithTheTransaction() = runBlocking<Unit> {
        val goal = graph.goals.add(com.balanz.core.model.Goal(name = "Trip", targetCents = 100_000_00))
        val vm = vm()
        withTimeout(5_000) { vm.state.first { !it.loading } }
        vm.onAmount("2500")
        vm.onGoal(goal)
        vm.onNewTag("Holiday")
        vm.addTag()
        withTimeout(5_000) { vm.state.first { it.draft.tagIds.isNotEmpty() } }
        vm.save()
        withTimeout(5_000) { vm.state.first { it.done } }

        val txn = graph.transactions.all().single()
        assertEquals(goal, txn.goalId)
        assertEquals(listOf("Holiday"), graph.tags.observeAll().first().map { it.name })
        assertEquals(1, graph.tags.tagIdsFor(txn.id).size)
        assertEquals(2_500_00L, graph.goals.observeProgress().first().single().savedCents)
    }

    @Test fun pickingTheAccountOfAnSmsMovesItsBalance() = runBlocking<Unit> {
        val a = graph.addAccount("A", "BANK", "111", balance = 10_000_00)
        graph.addAccount("B", "BANK", "222")
        val at = graph.clock.now() + 1_000
        val id = graph.transactions.insert(
            Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 1_000_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = at, balanceAfterCents = 9_000_00, rawSms = "Paid"),
        )
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to id)
        v.ready()
        v.onAccount(a)
        v.save()
        v.save()
        v.finished()
        assertEquals(9_000_00L, graph.accounts.get(a)!!.balanceCents)
        assertEquals(a, graph.transactions.get(id)!!.accountId)
    }

    @Test fun moneyInDropsTheGoal() = runBlocking<Unit> {
        val v = vm()
        v.ready()
        v.onGoal(3)
        v.onFlow(MoneyFlow.IN)
        assertNull(v.state.value.draft.goalId)
    }

    @Test fun anExistingPaymentCanBeLinkedThenUnlinkedAndStillSaves() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val b = graph.addAccount("Bank B", "BANKB")
        val at = graph.clock.time
        val out = graph.transactions.insert(Transaction(accountId = a, type = TxnType.EXPENSE, amountCents = 5_000_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = at))
        val inn = graph.transactions.insert(Transaction(accountId = b, type = TxnType.INCOME, amountCents = 5_000_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = at + 60_000))
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to out)
        v.ready()

        v.startLink()
        val pick = withTimeout(5_000) { v.state.first { it.pick?.candidates?.isNotEmpty() == true } }.pick!!
        v.link(pick.candidates.single().txn)
        val linked = withTimeout(5_000) { v.state.first { it.linked != null } }
        assertEquals(inn, linked.linked!!.id)
        assertEquals(MoneyFlow.TRANSFER, linked.draft.flow)

        v.onNote("rent share")
        v.save()
        v.finished()
        assertEquals(graph.transactions.get(out)!!.transferGroupId, graph.transactions.get(inn)!!.transferGroupId)

        val again = vm(TransactionEditViewModel.TXN_ID_ARG to out)
        again.ready()
        again.unlink()
        val after = withTimeout(5_000) { again.state.first { it.linked == null && it.draft.flow == MoneyFlow.OUT } }
        assertEquals(TxnType.EXPENSE, after.original!!.type)
        assertEquals(TxnType.INCOME, graph.transactions.get(inn)!!.type)
    }

    @Test fun anUnexplainedAmountCanBeSplitFromItsScreen() = runBlocking<Unit> {
        val b = graph.addAccount("Bank B", "BANKB")
        val gap = graph.transactions.insert(Transaction(accountId = b, type = TxnType.UNKNOWN_IN, amountCents = 15_000_00, status = TxnStatus.PENDING, source = TxnSource.INFERRED, occurredAt = 9_000, windowStart = 1_000))
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to gap)
        assertTrue(v.ready().canSplit)

        v.askSplit()
        v.split(5_000_00)
        v.split(5_000_00)
        val s = withTimeout(5_000) { v.state.first { it.original?.amountCents == 10_000_00L } }
        assertEquals("10,000.00", s.draft.amount)
        assertEquals(2, graph.transactions.all().size)
    }

    private suspend fun pendingSms(account: Long, cents: Long = 365_00, type: TxnType = TxnType.EXPENSE) = graph.transactions.insert(
        Transaction(accountId = account, type = type, amountCents = cents, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = graph.clock.now(), rawSms = "sms $cents", smsHash = "h$cents"),
    )

    @Test fun savingAWaitingPaymentWithoutACategoryAsksForOneFirst() = runBlocking<Unit> {
        val id = pendingSms(graph.addAccount("Bank", "BANK"))
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to id)
        v.ready()
        v.save()
        assertTrue(v.state.value.needsCategory)
        assertFalse(v.state.value.done)

        v.onCategory(v.state.value.expense.first().id)
        assertFalse(v.state.value.needsCategory)
        v.save()
        v.finished()
        assertEquals(TxnStatus.CONFIRMED, graph.transactions.get(id)!!.status)
    }

    @Test fun savingAgainKeepsThePaymentWaiting() = runBlocking<Unit> {
        val id = pendingSms(graph.addAccount("Bank", "BANK"))
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to id)
        v.ready()
        v.onNote("Fuel")
        v.save()
        v.save()
        v.finished()
        assertEquals(TxnStatus.PENDING to "Fuel", graph.transactions.get(id)!!.let { it.status to it.note })
    }

    @Test fun aHugeAmountIsNotSaved() = runBlocking<Unit> {
        val v = vm()
        v.ready()
        v.onAmount("5000000000000")
        v.save()
        assertTrue(v.state.value.showErrors)
        assertEquals("That amount is too large", v.state.value.draft.amountError)
    }

    @Test fun filingABankChargeKeepsItWithItsTransfer() = runBlocking<Unit> {
        val bank = graph.addAccount("Bank", "BANK")
        val savings = graph.addAccount("Savings", "SAVE")
        val out = pendingSms(bank, 7_025_00)
        val inflow = pendingSms(savings, 7_000_00, TxnType.INCOME)
        graph.transactions.linkTransfer(out, inflow)
        val charge = graph.transactions.all().single { it.amountCents == 25_00L }

        val v = vm(TransactionEditViewModel.TXN_ID_ARG to charge.id)
        v.ready()
        v.onCategory(v.state.value.expense.first().id)
        v.save()
        v.finished()
        assertEquals(TxnType.TRANSFER_IN, graph.transactions.get(inflow)!!.type)
        graph.transactions.unlinkTransfer(out)
        assertEquals(7_025_00L, graph.transactions.get(out)!!.amountCents)
        assertEquals(2, graph.transactions.all().size)
    }

    @Test fun whatWasTypedSurvivesAndroidClosingTheApp() = runBlocking<Unit> {
        val cash = graph.addAccount("Cash", null)
        graph.addAccount("Bank", "BANK")
        val saved = SavedStateHandle()
        val v = vm(saved)
        v.ready()
        v.onAmount("777")
        v.onAccount(cash)
        v.onNote("lunch")
        v.onDate(LocalDate.of(2026, 3, 4))
        v.onCategory(v.state.value.expense.first().id)
        v.onTag(9)
        val typed = v.state.value.draft
        // the draft is written on another thread here, on a phone both take turns on the main one
        withTimeout(5_000) { while (saved.get<Bundle>("draft")?.getLongArray("tags")?.contains(9) != true) delay(5) }
        val restored = SavedStateHandle.createHandle(saved.savedStateProvider().saveState(), null)
        assertEquals(typed, vm(restored).ready().draft)
    }

    @Test fun savingAPossibleRepeatAsksFirst() = runBlocking<Unit> {
        val bank = graph.addAccount("Bank", "BANK")
        fun paid(of: Long? = null) = Transaction(accountId = bank, type = TxnType.EXPENSE, amountCents = 700_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = 1_000, possibleDuplicateOf = of)
        val first = graph.transactions.insert(paid())
        val again = graph.transactions.insert(paid(first))
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to again)
        assertEquals(first, v.ready().repeatOf?.id)
        v.onCategory(v.state.value.expense.first().id)
        v.save()
        assertTrue(v.state.value.askRepeat)
        assertTrue(graph.transactions.get(again)!!.isUnansweredRepeat)
        v.keepBoth()
        v.finished()
        assertNull(graph.transactions.get(again)!!.possibleDuplicateOf)
    }

    @Test fun aTypedTagIsSavedWithoutTheButton() = runBlocking<Unit> {
        val cash = graph.addAccount("Cash", sender = null, balance = 1_000_00)
        val v = vm(TransactionEditViewModel.ACCOUNT_ID_ARG to cash)
        v.ready()
        v.onAmount("10")
        v.onCategory(v.state.value.expense.first().id)
        v.onNewTag(" Trip ")
        v.save()
        v.finished()
        assertEquals(listOf("Trip"), graph.tags.observeAll().first().map { it.name })
    }

    @Test fun aDateAfterTodayIsNotTaken() = runBlocking<Unit> {
        val v = vm()
        v.ready()
        v.onDate(LocalDate.of(2026, 4, 1))
        assertEquals(LocalDate.of(2026, 3, 10), v.state.value.draft.date)
    }

    @Test fun anAmountThatShrankWhileOpenStaysSmaller() = runBlocking<Unit> {
        val bank = graph.addAccount("Bank", "BANK")
        val gap = graph.transactions.insert(Transaction(accountId = bank, type = TxnType.UNKNOWN_OUT, amountCents = 900_00, status = TxnStatus.PENDING, source = TxnSource.INFERRED, occurredAt = 9_000, windowStart = 1_000))
        val v = vm(TransactionEditViewModel.TXN_ID_ARG to gap)
        v.ready()
        v.onCategory(v.state.value.expense.first().id)
        graph.transactions.absorbIntoGap(bank, 5_000, -200_00)
        v.save()
        v.finished()
        assertEquals(700_00L, graph.transactions.get(gap)!!.amountCents)
    }
}
