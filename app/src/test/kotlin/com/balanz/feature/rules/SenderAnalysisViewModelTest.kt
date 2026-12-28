package com.balanz.feature.rules

import androidx.lifecycle.SavedStateHandle
import com.balanz.core.model.Direction
import com.balanz.core.model.SenderCount
import com.balanz.core.model.TxnStatus
import com.balanz.core.rules.RulePacks
import com.balanz.core.sms.InboxSms
import com.balanz.core.sms.PastSms
import com.balanz.core.sms.SmsInbox
import com.balanz.core.sms.TestGraph
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SenderAnalysisViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private var messages = emptyList<InboxSms>()
    private val inbox = object : SmsInbox {
        override suspend fun senderCounts() = emptyList<SenderCount>()
        override suspend fun messagesFrom(senders: Collection<String>) = messages
    }

    @After fun tearDown() = graph.close()

    private fun vm() = graph.screen(SenderAnalysisViewModel(SavedStateHandle(mapOf(SenderAnalysisViewModel.SENDER_ARG to "BOC")), graph.rules, PastSms(inbox, graph.unmatched), graph.pipeline, graph.reader(inbox)))

    private fun debit(a: String, b: String) = "Loan installment of LKR $a recovered from your account no 009XXXXXX345 today. Account Balance - Rs. $b"

    @Test fun groupsWhatNoRuleReadsAndAddsRulesThatReadTheWaitingMessages() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(RulePacks.boc())
        val pos = "POS/ATM Transaction Rs 10.00 From A/C No XXXXXXXXXX345. Balance available Rs 90.00 - Thank you for banking with BOC"
        graph.pipeline.process(com.balanz.core.sms.IncomingSms("BOC", debit("1,000.00", "5,000.00"), 10_000, 10_000))
        graph.pipeline.process(com.balanz.core.sms.IncomingSms("BOC", debit("2,000.00", "3,000.00"), 20_000, 20_000))
        messages = listOf(InboxSms("BOC", pos, 5_000, 5_000))

        val vm = vm()
        val s = withTimeout(5_000) { vm.state.first { !it.loading } }
        assertEquals(3, s.read)
        assertEquals(1, s.covered)
        val row = s.rows.single()
        assertEquals(Direction.OUT, row.direction)
        assertTrue(row.selected)

        vm.create()
        val done = withTimeout(5_000) { vm.state.first { it.result != null } }
        assertTrue(done.result!!.contains("2 waiting messages"))
        val added = graph.transactions.all().filter { it.amountCents in setOf(1_000_00L, 2_000_00L) }
        assertEquals(2, added.size)
        assertTrue(added.all { it.status == TxnStatus.PENDING })
        assertTrue(graph.unmatched.forSenderOldestFirst("BOC").isEmpty())
    }

    private suspend fun analysed(vararg bodies: String): SenderAnalysisViewModel {
        messages = bodies.mapIndexed { i, b -> InboxSms("BOC", b, 1_000L + i, 1_000L + i) }
        return vm().also { v -> withTimeout(5_000) { v.state.first { !it.loading } } }
    }

    @Test fun aTypeWithoutAnAmountCanOnlyBeIgnored() = runBlocking<Unit> {
        val vm = analysed("Your e-statement for November is ready to view online")
        assertEquals(1, vm.state.value.chosen.size)
        vm.setDirection(0, Direction.OUT)
        assertTrue(vm.state.value.chosen.isEmpty())
        vm.setDirection(0, Direction.IGNORE)
        assertEquals(1, vm.state.value.chosen.size)
    }

    @Test fun anUnclearDirectionWaitsForTheUser() = runBlocking<Unit> {
        val vm = analysed("Reversed charges of Rs 5,000.00 on A/C XXXX921. Balance Rs 20,000.00")
        assertTrue(vm.state.value.chosen.isEmpty())
        vm.setDirection(0, Direction.IN)
        assertEquals(Direction.IN, vm.state.value.chosen.single().direction)
    }

    @Test fun anEditedDraftIsCheckedAgainstItsMessagesAndSavedAsEdited() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        messages = listOf(
            InboxSms("BOC", debit("1,000.00", "5,000.00"), 10_000, 10_000),
            InboxSms("BOC", debit("2,000.00", "3,000.00"), 20_000, 20_000),
        )
        val vm = graph.screen(SenderAnalysisViewModel(SavedStateHandle(), graph.rules, PastSms(inbox, graph.unmatched), graph.pipeline, graph.reader(inbox)))
        vm.start("BOC")
        val row = withTimeout(5_000) { vm.state.first { !it.loading } }.rows.single()

        vm.editTemplate(0, "Nothing like these messages {amount}")
        val broken = vm.state.value.rows.single()
        assertEquals(false, broken.usable)
        assertEquals(false, broken.selected)

        vm.editTemplate(0, "Loan installment of LKR {amount} recovered from your account no {account} {*}. Account Balance - Rs. {balance}")
        val fixed = vm.state.value.rows.single()
        assertTrue(fixed.edited)
        assertEquals(2, fixed.reads)
        assertTrue(fixed.usable && fixed.selected)
        vm.rename(0, "Loan payment")

        vm.create()
        withTimeout(5_000) { vm.state.first { it.result != null } }
        val saved = graph.rules.forSender("BOC").single()
        assertEquals("Loan payment", saved.name)
        assertEquals(fixed.template, saved.template)
        assertTrue(row.template != saved.template)
    }

    @Test fun advertsAreKeptApartFromPayments() = runBlocking<Unit> {
        val vm = analysed(
            "Your e-statement for November is ready to view online",
            debit("1,000.00", "5,000.00"),
            "Dear customer visit our new branch in Kandy this weekend",
        )
        val s = vm.state.value
        assertEquals(listOf(Direction.OUT), s.payments.map { s.rows[it].direction })
        assertEquals(2, s.others.size)
        // changing one does not make it jump out from under the finger
        vm.setDirection(s.others.first(), Direction.OUT)
        assertEquals(s.others, vm.state.value.others)
    }

    @Test fun tappingAddRulesTwiceAddsThemOnce() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        val vm = analysed(debit("1,000.00", "5,000.00"), debit("2,000.00", "3,000.00"))
        withTimeout(5_000) { vm.state.first { !it.loading } }
        vm.create()
        vm.create()
        withTimeout(5_000) { vm.state.first { it.result != null } }
        vm.create()
        assertEquals(1, graph.rules.forSender("BOC").size)
    }
}
