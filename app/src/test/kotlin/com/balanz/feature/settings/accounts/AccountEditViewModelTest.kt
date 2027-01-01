package com.balanz.feature.settings.accounts

import androidx.lifecycle.SavedStateHandle
import com.balanz.core.data.CategoryRepo
import com.balanz.core.sms.InboxSms
import com.balanz.core.model.Account
import com.balanz.core.model.Goal
import com.balanz.core.model.PlannedPayment
import com.balanz.core.model.SenderCount
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.SmsInbox
import com.balanz.core.sms.TestGraph
import com.balanz.core.ui.AccountDraft
import com.balanz.core.ui.SenderScan
import com.balanz.core.sms.PackOffers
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
class AccountEditViewModelTest {

    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val main = MainDispatcherRule()

    private class FakeInbox(var denied: Boolean = false, var broken: Boolean = false) : SmsInbox {
        override suspend fun senderCounts(): List<SenderCount> {
            if (denied) throw SecurityException("no READ_SMS")
            if (broken) throw IllegalStateException("sms storage failed")
            return listOf(SenderCount("BOC", 40), SenderCount("DF-Alert", 3))
        }
        override suspend fun messagesFrom(senders: Collection<String>) = emptyList<InboxSms>()
    }

    private val graph by lazy { TestGraph(tmp.root) }
    private val inbox = FakeInbox()

    @After fun tearDown() = graph.close()

    private fun vm(id: Long? = null) = graph.screen(AccountEditViewModel(
        SavedStateHandle(if (id == null) emptyMap() else mapOf(AccountEditViewModel.ACCOUNT_ID_ARG to id)),
        graph.accounts,
        PackOffers(graph.rules, CategoryRepo(graph.db, graph.clock), graph.pipeline),
        inbox,
        graph.reader(inbox), graph.pots,
    ))

    @Test fun newAccountFromTheInboxStartsWithSenderAndDigits() {
        val vm = graph.screen(AccountEditViewModel(
            SavedStateHandle(mapOf(AccountEditViewModel.SENDER_ARG to "HNB", AccountEditViewModel.SUFFIX_ARG to "4521")),
            graph.accounts, PackOffers(graph.rules, CategoryRepo(graph.db, graph.clock), graph.pipeline), inbox, graph.reader(inbox), graph.pots,
        ))
        val d = vm.state.value.draft
        assertEquals(Triple("HNB", "HNB", "4521"), Triple(d.name, d.sender, d.suffix))
    }

    @Test fun invalidDraftShowsErrorsAndSavesNothing() = runBlocking<Unit> {
        val vm = vm()
        vm.onChange(AccountDraft(name = " ", suffix = "12"))
        vm.save()
        assertTrue(vm.state.value.showErrors)
        assertTrue(graph.accounts.observeAll().first().isEmpty())
    }

    @Test fun newBocAccountOffersThePackAndAcceptingAddsIt() = runBlocking<Unit> {
        val vm = vm()
        vm.onChange(AccountDraft(name = "BOC Main", sender = "BOC", suffix = "345", balance = "12,500.50"))
        vm.save()
        val offer = withTimeout(5_000) { vm.state.first { it.packOffer != null } }.packOffer!!
        assertEquals("BOC", offer.sender)

        vm.acceptPack()
        withTimeout(5_000) { vm.state.first { it.done } }
        val account = graph.accounts.observeAll().first().single()
        assertEquals(1_250_050L, account.balanceCents)
        assertEquals("345", account.accountSuffix)
        assertTrue(graph.rules.forSender("BOC").isNotEmpty())
    }

    @Test fun noOfferWhenThePackIsAlreadyThere() = runBlocking<Unit> {
        graph.rules.addPack(com.balanz.core.rules.RulePacks.boc())
        val vm = vm()
        vm.onChange(AccountDraft(name = "BOC Savings", sender = "boc"))
        vm.save()
        val s = withTimeout(5_000) { vm.state.first { it.done } }
        assertNull(s.packOffer)
        assertEquals("boc", s.learnSender)
    }

    @Test fun cashAccountNeedsNoSenderAndGetsNoOffer() = runBlocking<Unit> {
        val vm = vm()
        vm.onChange(AccountDraft(name = "Cash", iconKey = "wallet"))
        vm.save()
        assertNull(withTimeout(5_000) { vm.state.first { it.done } }.learnSender)
        val cash = graph.accounts.observeAll().first().single()
        assertNull(cash.sender)
        assertEquals("wallet", cash.iconKey)
    }

    @Test fun editingLoadsTheAccountAndStampsAChangedBalance() = runBlocking<Unit> {
        val id = graph.addAccount("BOC Main", "BOC", "345", balance = 1_000_00)
        val vm = vm(id)
        val loaded = withTimeout(5_000) { vm.state.first { it.original != null } }
        assertEquals("1,000.00", loaded.draft.balance)

        graph.clock.time = 77_000
        vm.onChange(loaded.draft.copy(balance = "900"))
        vm.save()
        withTimeout(5_000) { vm.state.first { it.done || it.packOffer != null } }
        val a = graph.accounts.get(id)!!
        assertEquals(900_00L, a.balanceCents)
        assertEquals(77_000L, a.balanceUpdatedAt)
    }

    @Test fun scanListsSendersAndPickingFillsTheName() = runBlocking<Unit> {
        val vm = vm()
        vm.scanSenders()
        val found = withTimeout(5_000) { vm.state.first { it.scan is SenderScan.Found } }.scan as SenderScan.Found
        assertEquals("BOC", found.senders.first().sender)

        vm.pickSender("DF-Alert")
        assertEquals("DF-Alert", vm.state.value.draft.sender)
        assertEquals("DF-Alert", vm.state.value.draft.name)
        assertEquals(SenderScan.Idle, vm.state.value.scan)
    }

    @Test fun scanWithoutPermissionSaysSo() = runBlocking<Unit> {
        inbox.denied = true
        val vm = vm()
        vm.scanSenders()
        assertEquals(SenderScan.NoPermission, withTimeout(5_000) { vm.state.first { it.scan != SenderScan.Loading } }.scan)
    }

    private val waiting = "POS/ATM Transaction Rs 100.00 From A/C No XXXXXXXXXX345. Balance available Rs 900.00 - Thank you for banking with BOC"

    @Test fun aPhoneThatFailsToListItsSendersSaysSo() = runBlocking<Unit> {
        inbox.broken = true
        val vm = vm()
        vm.scanSenders()
        withTimeout(5_000) { vm.state.first { it.scan == SenderScan.Unreadable } }
    }

    @Test fun tappingSaveTwiceAddsOneAccount() = runBlocking<Unit> {
        val vm = vm()
        vm.onChange(AccountDraft(name = "Cash"))
        vm.save()
        vm.save()
        withTimeout(5_000) { vm.state.first { it.done } }
        assertEquals(1, graph.accounts.observeAll().first().size)
    }

    @Test fun acceptingThePackReadsWaitingMessages() = runBlocking<Unit> {
        graph.pipeline.process(com.balanz.core.sms.IncomingSms("BOC", waiting, 1_000, 1_000))
        val vm = vm()
        vm.onChange(AccountDraft(name = "BOC Main", sender = "BOC", suffix = "345"))
        vm.save()
        withTimeout(5_000) { vm.state.first { it.packOffer != null } }
        vm.acceptPack()
        withTimeout(5_000) { vm.state.first { it.done } }
        assertEquals(1, graph.transactions.all().size)
    }

    @Test fun savingAnAccountWhoseBankHasRulesReadsWaitingMessages() = runBlocking<Unit> {
        graph.pipeline.process(com.balanz.core.sms.IncomingSms("BOC", waiting, 1_000, 1_000))
        graph.rules.addPack(com.balanz.core.rules.RulePacks.boc())
        val vm = vm()
        vm.onChange(AccountDraft(name = "BOC Main", sender = "BOC", suffix = "345"))
        vm.save()
        withTimeout(5_000) { vm.state.first { it.done } }
        assertEquals(1, graph.transactions.all().size)
    }

    @Test fun renamingKeepsABalanceThatArrivedMeanwhile() = runBlocking<Unit> {
        val id = graph.addAccount("Old name", "X", balance = 10_000_00)
        val vm = vm(id)
        val loaded = withTimeout(5_000) { vm.state.first { it.original != null } }
        graph.accounts.updateBalance(id, 9_000_00, 50_000)
        vm.onChange(loaded.draft.copy(name = "New name"))
        vm.save()
        withTimeout(5_000) { vm.state.first { it.done } }
        val a = graph.accounts.get(id)!!
        assertEquals(Triple("New name", 9_000_00L, 50_000L), Triple(a.name, a.balanceCents, a.balanceUpdatedAt))
    }

    @Test fun archivingAnAccountLeavesItsPaidBillsPaidAndTheirPotsAlone() = runBlocking<Unit> {
        fun at(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        graph.clock.time = at(LocalDate.of(2026, 3, 10))
        val card = graph.accounts.add(Account(name = "Visa", iconKey = null, sender = null, accountSuffix = null, balanceCents = null, balanceUpdatedAt = null, isCredit = true))
        val bank = graph.addAccount("Bank", null)
        val bill = graph.plannedPayments.add(PlannedPayment(name = "Visa bill", amountCents = null, dayOfMonth = 1, cardAccountId = card))
        val rent = graph.plannedPayments.add(PlannedPayment(name = "Rent", amountCents = 45_000_00, dayOfMonth = 1))
        listOf(bill, rent).forEach { graph.goals.add(Goal(name = "Pot $it", targetCents = 45_000_00, manualCents = 50_000_00, plannedPaymentId = it)) }
        graph.clock.time = at(LocalDate.of(2026, 4, 2))
        listOf(Triple(card, TxnType.TRANSFER_IN, null), Triple(bank, TxnType.EXPENSE, "Rent")).forEach { (account, type, name) ->
            graph.transactions.insert(Transaction(accountId = account, type = type, amountCents = 45_000_00, merchant = name, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = at(LocalDate.of(2026, 4, 1))))
        }
        suspend fun saved() = graph.pots.observe().first().map { it.savedCents }
        assertEquals(listOf(5_000_00L, 5_000_00L), saved())

        listOf(card, bank).forEach { id ->
            val vm = vm(id)
            vm.setArchived(true)
            withTimeout(5_000) { vm.state.first { it.done } }
            assertEquals(listOf(5_000_00L, 5_000_00L), saved())
        }
        assertEquals(LocalDate.of(2026, 5, 1), graph.pots.observe().first().last().due)

        listOf(card, bank).forEach { graph.accounts.setArchived(it, false) }
        assertEquals(listOf(5_000_00L, 5_000_00L), saved())
    }
}
