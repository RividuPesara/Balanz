package com.balanz.feature.onboarding

import com.balanz.core.data.CategoryRepo
import com.balanz.core.model.CategoryKind
import com.balanz.core.sms.InboxSms
import com.balanz.core.model.SenderCount
import com.balanz.core.sms.SmsImporter
import com.balanz.core.sms.SmsInbox
import com.balanz.core.sms.TestGraph
import com.balanz.feature.MainDispatcherRule
import com.balanz.core.ui.ImportState
import com.balanz.core.sms.PackOffers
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
class OnboardingViewModelTest {

    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val main = MainDispatcherRule()

    private class FakeInbox(var messages: List<InboxSms> = emptyList()) : SmsInbox {
        override suspend fun senderCounts() = listOf(SenderCount("BOC", 2))
        override suspend fun messagesFrom(senders: Collection<String>) =
            messages.filter { m -> senders.any { it.equals(m.address, ignoreCase = true) } }
    }

    private val graph by lazy { TestGraph(tmp.root) }
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }
    private val inbox = FakeInbox()
    private val vm by lazy {
        graph.screen(OnboardingViewModel(
            graph.accounts, categories, graph.settings, PackOffers(graph.rules, categories, graph.pipeline), inbox,
            SmsImporter(inbox, graph.accounts, graph.pipeline, graph.settings, graph.clock),
        ))
    }

    @After fun tearDown() = graph.close()

    @Test fun stepsMoveForwardAndBack() {
        assertFalse(vm.back())
        vm.next(OnboardingStep.WELCOME)
        vm.next(OnboardingStep.WHY_SMS)
        assertEquals(OnboardingStep.PERMISSIONS, vm.state.value.step)
        assertTrue(vm.back())
        assertEquals(OnboardingStep.WHY_SMS, vm.state.value.step)
    }

    @Test fun addingAnAccountOffersItsPack() = runBlocking<Unit> {
        vm.openAccountSheet()
        vm.scanSenders()
        withTimeout(5_000) { vm.state.first { it.accountSheet?.scan is com.balanz.core.ui.SenderScan.Found } }
        vm.pickSender("BOC")
        vm.saveAccount()
        val s = withTimeout(5_000) { vm.state.first { it.packOffer != null } }
        assertNull(s.accountSheet)

        vm.acceptPack()
        // what the pack doesn't cover is offered as drafts straight after
        val after = withTimeout(5_000) { vm.state.first { it.packOffer == null } }
        assertEquals("BOC", after.learnSender)
        vm.doneLearning()
        assertNull(vm.state.value.learnSender)
        assertEquals("BOC", graph.accounts.observeAll().first().single().name)
        assertTrue(graph.rules.forSender("BOC").isNotEmpty())
    }

    private fun goTo(step: OnboardingStep) = OnboardingStep.entries.takeWhile { it < step }.forEach { vm.next(it) }

    @Test fun budgetsAreSavedAndEmptyOnesClearTheLimit() = runBlocking<Unit> {
        goTo(OnboardingStep.BUDGETS)
        val expense = categories.observeActive(CategoryKind.EXPENSE).first()
        val food = expense.first { it.name == "Food" }
        val rent = expense.first { it.name == "Rent" }
        categories.setBudget(rent.id, 5_000_00)

        vm.onBudget(food.id, "25,000")
        vm.onBudget(rent.id, "")
        vm.saveBudgets()
        withTimeout(5_000) { vm.state.first { it.step == OnboardingStep.CYCLE } }
        assertEquals(25_000_00L, categories.get(food.id)!!.monthlyBudgetCents)
        assertNull(categories.get(rent.id)!!.monthlyBudgetCents)
    }

    @Test fun tappingSaveTwiceAddsOneAccount() = runBlocking<Unit> {
        vm.openAccountSheet()
        vm.pickSender("BOC")
        vm.saveAccount()
        vm.saveAccount()
        withTimeout(5_000) { vm.state.first { it.packOffer != null } }
        assertEquals(1, graph.accounts.observeAll().first().size)
    }

    @Test fun tappingContinueTwiceDoesNotSkipAStep() = runBlocking<Unit> {
        goTo(OnboardingStep.BUDGETS)
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first()
        vm.onBudget(food.id, "100")
        vm.saveBudgets()
        vm.saveBudgets()
        withTimeout(5_000) { vm.state.first { it.step == OnboardingStep.CYCLE } }
        // the old screen is still fading out
        vm.saveBudgets()
        vm.next(OnboardingStep.BUDGETS)
        // writes happen in order, so after this one every tap has saved too
        categories.setBudget(food.id, null)
        assertEquals(OnboardingStep.CYCLE, vm.state.value.step)
    }

    @Test fun badBudgetStopsTheStep() {
        goTo(OnboardingStep.BUDGETS)
        val food = runBlocking { categories.observeActive(CategoryKind.EXPENSE).first().first() }
        vm.onBudget(food.id, "-5")
        vm.saveBudgets()
        assertEquals(OnboardingStep.BUDGETS, vm.state.value.step)
    }

    @Test fun cycleDayIsSaved() = runBlocking<Unit> {
        vm.setCycleDay(25)
        vm.saveCycleDay()
        withTimeout(5_000) { graph.settings.settings.first { it.cycleStartDay == 25 } }
    }

    @Test fun importReportsTheResult() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(com.balanz.core.rules.RulePacks.boc())
        inbox.messages = listOf(
            InboxSms(
                "BOC",
                "POS/ATM Transaction Rs 100.00 From A/C No XXXXXXXXXX345. Balance available Rs 900.00 - Thank you for banking with BOC",
                date = 10_000, dateSent = 9_000,
            ),
        )
        vm.runImport()
        val done = withTimeout(5_000) { vm.state.first { it.import is ImportState.Finished } }.import as ImportState.Finished
        assertTrue(done.ok)
        assertTrue(done.summary, done.summary.contains("1 new transactions"))
    }

    @Test fun finishMarksOnboardingDone() = runBlocking<Unit> {
        vm.finish()
        withTimeout(5_000) { graph.settings.settings.first { it.onboardingDone } }
    }

    @Test fun setupKeepsOldPaymentsOutOfTheInboxUnlessAsked() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(com.balanz.core.rules.RulePacks.boc())
        graph.clock.time = 400L * 24 * 3_600_000
        inbox.messages = listOf(InboxSms("BOC", "POS/ATM Transaction Rs 100.00 From A/C No XXXXXXXXXX345. Balance available Rs 900.00 - Thank you for banking with BOC", date = 10_000, dateSent = 9_000))
        vm.setImportPeriod(com.balanz.core.domain.ImportPeriod.ALL, null)
        vm.runImport()
        withTimeout(5_000) { vm.state.first { it.import is ImportState.Finished } }
        assertEquals(1, graph.transactions.all().size)
        assertEquals(0, graph.transactions.observePendingCount().first())
    }
}
