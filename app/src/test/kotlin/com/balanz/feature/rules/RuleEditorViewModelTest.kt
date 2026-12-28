package com.balanz.feature.rules

import androidx.lifecycle.SavedStateHandle
import com.balanz.core.data.CategoryRepo
import com.balanz.core.model.Direction
import com.balanz.core.model.SenderCount
import com.balanz.core.model.SmsRule
import com.balanz.core.model.UnmatchedSms
import com.balanz.core.rules.RuleValidator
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RuleEditorViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private val sms = "Paid Rs 2,450.00 at KEELLS SUPER from AC XXXX345. Bal Rs 10,000.00"

    private val inbox = object : SmsInbox {
        override suspend fun senderCounts() = emptyList<SenderCount>()
        override suspend fun messagesFrom(senders: Collection<String>) = listOf(
            InboxSms("BANK", sms, 1, 1),
            InboxSms("BANK", "Paid Rs 99.00 at CARGILLS from AC XXXX345. Bal Rs 9,901.00", 2, 2),
            InboxSms("BANK", "Your statement is ready", 3, 3),
        )
    }

    private fun vm(vararg args: Pair<String, Any>) = graph.screen(RuleEditorViewModel(
        SavedStateHandle(mapOf(*args)),
        graph.rules, graph.accounts, graph.unmatched,
        PastSms(inbox, graph.unmatched), graph.pipeline,
        CategoryRepo(graph.db, graph.clock),
        graph.transactions,
    ))

    @After fun tearDown() = graph.close()

    private suspend fun loaded(vm: RuleEditorViewModel) = withTimeout(5_000) { vm.state.first { !it.loading } }

    private fun offsetOf(vm: RuleEditorViewModel, word: String) = vm.state.value.draft.text.indexOf(word) + 1

    @Test fun teachingMarksBuildTheTemplate() = runBlocking<Unit> {
        graph.addAccount("Main", "BANK")
        val vm = vm(RuleEditorViewModel.SENDER_ARG to "BANK", RuleEditorViewModel.SAMPLE_ARG to sms)
        loaded(vm)

        vm.tapAt(offsetOf(vm, "2,450.00"))
        assertEquals("2,450.00", vm.state.value.draft.let { it.text.substring(it.selection!!) })
        vm.assign("amount")
        vm.tapAt(offsetOf(vm, "KEELLS"))
        vm.tapAt(offsetOf(vm, "SUPER"))
        assertEquals("KEELLS SUPER", vm.state.value.draft.let { it.text.substring(it.selection!!) })
        vm.assign("merchant")
        vm.tapAt(offsetOf(vm, "XXXX345"))
        vm.assign("account")
        vm.tapAt(offsetOf(vm, "10,000.00"))
        vm.assign("balance")

        val draft = vm.state.value.draft
        assertEquals("Paid Rs {amount} at {merchant} from AC {account}. Bal Rs {balance}", draft.template)
        assertTrue(draft.issues.isEmpty())
        assertNull(draft.selection)
    }

    @Test fun tappingTheSelectionAgainClearsIt() = runBlocking<Unit> {
        val vm = vm(RuleEditorViewModel.SAMPLE_ARG to sms)
        loaded(vm)
        vm.tapAt(offsetOf(vm, "KEELLS"))
        vm.tapAt(offsetOf(vm, "KEELLS"))
        assertNull(vm.state.value.draft.selection)
    }

    @Test fun saveIsBlockedUntilTheAmountIsMarked() = runBlocking<Unit> {
        graph.addAccount("Main", "BANK")
        val vm = vm(RuleEditorViewModel.SENDER_ARG to "BANK", RuleEditorViewModel.SAMPLE_ARG to sms)
        loaded(vm)
        vm.save()
        val s = vm.state.value
        assertTrue(s.showErrors)
        assertTrue(RuleValidator.Issue.MissingAmount in s.draft.issues)
        assertFalse(s.done)
        assertTrue(graph.rules.forSender("BANK").isEmpty())
    }

    @Test fun newRuleGoesAfterTheSendersOtherRules() = runBlocking<Unit> {
        graph.addAccount("Main", "BANK")
        graph.rules.save(SmsRule(name = "Old", sender = "BANK", template = "Old rule text Rs {amount} here", direction = Direction.OUT, priority = 40))
        val vm = vm(RuleEditorViewModel.SENDER_ARG to "BANK", RuleEditorViewModel.SAMPLE_ARG to sms)
        loaded(vm)
        vm.onTemplate("Paid Rs {amount} at {merchant} from AC {account}. Bal Rs {balance}")
        vm.setMode(EditorMode.TEMPLATE)
        vm.save()
        withTimeout(5_000) { vm.state.first { it.done } }
        val saved = graph.rules.forSender("BANK").first { it.name == "Money out" }
        assertEquals(50, saved.priority)
    }

    @Test fun tappingSaveTwiceAddsOneRule() = runBlocking<Unit> {
        graph.addAccount("Main", "BANK")
        val vm = vm(RuleEditorViewModel.SENDER_ARG to "BANK", RuleEditorViewModel.SAMPLE_ARG to sms)
        loaded(vm)
        vm.onTemplate("Paid Rs {amount} at {merchant} from AC {account}. Bal Rs {balance}")
        vm.save()
        vm.save()
        withTimeout(5_000) { vm.state.first { it.done } }
        assertEquals(1, graph.rules.forSender("BANK").size)
    }

    @Test fun savingOffersToCheckWaitingMessagesAndRecordsThem() = runBlocking<Unit> {
        graph.addAccount("Main", "BANK", suffix = "345")
        graph.unmatched.insert(UnmatchedSms(sender = "BANK", body = sms, receivedAt = 10, sentAt = 10, smsHash = "h1"))
        val vm = vm(RuleEditorViewModel.SENDER_ARG to "BANK", RuleEditorViewModel.SAMPLE_ARG to sms)
        loaded(vm)
        vm.onTemplate("Paid Rs {amount} at {merchant} from AC {account}. Bal Rs {balance}")
        vm.save()
        val offer = withTimeout(5_000) { vm.state.first { it.after != null } }.after
        assertEquals(AfterSave.OfferReprocess("BANK", 1), offer)

        vm.reprocess()
        val done = withTimeout(5_000) { vm.state.first { it.after is AfterSave.Reprocessed } }.after
        assertEquals(AfterSave.Reprocessed(1, 1), done)
        assertTrue(graph.unmatched.forSenderOldestFirst("BANK").isEmpty())
    }

    @Test fun testRunReportsMatchesFromPastMessages() = runBlocking<Unit> {
        graph.addAccount("Main", "BANK")
        val vm = vm(RuleEditorViewModel.SENDER_ARG to "BANK", RuleEditorViewModel.SAMPLE_ARG to sms)
        loaded(vm)
        vm.onTemplate("Paid Rs {amount} at {merchant} from AC {account}. Bal Rs {balance}")
        vm.test()
        val report = withTimeout(5_000) { vm.state.first { it.report != null } }.report!!
        assertEquals(3, report.checked)
        assertEquals(2, report.matches.size)
        assertEquals(listOf("KEELLS SUPER", "CARGILLS"), report.matches.map { it.merchant })
    }

    @Test fun existingRuleOpensInTemplateModeAndCanBeDeleted() = runBlocking<Unit> {
        graph.addAccount("Main", "BANK")
        val id = graph.rules.save(SmsRule(name = "Card", sender = "BANK", template = "Card payment of Rs {amount} done{*}", direction = Direction.OUT, priority = 10))
        val vm = vm(RuleEditorViewModel.RULE_ID_ARG to id)
        val s = loaded(vm)
        assertFalse(s.isNew)
        assertEquals(EditorMode.TEMPLATE, s.draft.mode)
        assertEquals("Card", s.draft.name)

        vm.askDelete()
        vm.delete()
        withTimeout(5_000) { vm.state.first { it.done } }
        assertNull(graph.rules.get(id))
    }

    @Test fun ignoreRulesDropCategoryAndAutoConfirm() {
        val draft = RuleDraft(sender = "BANK", template = "Enjoy great offers with our cards{*}", direction = Direction.IGNORE, defaultCategoryId = 3, autoConfirm = true, askTransfer = true)
        val rule = draft.toRule(10)
        assertNull(rule.defaultCategoryId)
        assertFalse(rule.autoConfirm)
        assertFalse(rule.askTransfer)
        assertTrue(draft.issues.isEmpty())
    }

    @Test fun aDateLeftInTheMessageIsPointedOutOnce() = runBlocking<Unit> {
        graph.addAccount("Main", "BANK")
        val vm = vm(RuleEditorViewModel.SENDER_ARG to "BANK", RuleEditorViewModel.SAMPLE_ARG to "Paid Rs 2,450.00 from your account on 31.07.26 thanks")
        loaded(vm)
        vm.tapAt(offsetOf(vm, "2,450.00"))
        vm.assign("amount")
        assertEquals("31.07.26", vm.state.value.draft.fixedDate)
        vm.save()
        assertTrue(vm.state.value.askedDate)
        assertTrue(graph.rules.forSender("BANK").isEmpty())
        vm.save()
        withTimeout(5_000) { vm.state.first { it.done } }
        assertEquals(1, graph.rules.forSender("BANK").size)
    }
}
