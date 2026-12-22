package com.balanz.core.sms

import androidx.lifecycle.SavedStateHandle
import com.balanz.core.data.CategoryRepo
import com.balanz.core.model.SenderCount
import com.balanz.core.rules.RulePacks
import com.balanz.core.ui.AccountDraft
import com.balanz.feature.MainDispatcherRule
import com.balanz.feature.settings.accounts.AccountEditViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LaterBankTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private val inbox = object : SmsInbox {
        var all = listOf(
            InboxSms("BOC", "POS/ATM Transaction Rs 889.54 From A/C No XXXXXXXXXX345. Balance available Rs 4289.03 - Thank you for banking with BOC", 50_000_000, 50_000_000),
            InboxSms("DF-Alert", "Outward CEFTS of LKR 17,500.00 was performed on your account no 009XXXXXX678. Account Balance - Rs. 70,713.95", 40_000_000, 40_000_000),
        )
        override suspend fun senderCounts() = emptyList<SenderCount>()
        override suspend fun messagesFrom(senders: Collection<String>) = all.filter { it.address in senders }
    }
    private val importer by lazy { SmsImporter(inbox, graph.accounts, graph.pipeline, graph.settings, graph.clock) }

    @After fun tearDown() = graph.close()

    @Test fun aBankAddedAfterSetupShowsItsBalance() = runBlocking<Unit> {
        graph.addAccount("BOC", "BOC")
        graph.rules.addPack(RulePacks.boc())
        importer.import()
        graph.settings.setOnboardingDone(true)

        val vm = AccountEditViewModel(SavedStateHandle(), graph.accounts, PackOffers(graph.rules, CategoryRepo(graph.db, graph.clock), graph.pipeline), inbox, graph.reader(inbox), graph.clock)
        vm.onChange(AccountDraft(name = "DF-Alert", sender = "DF-Alert"))
        vm.save()
        withTimeout(5_000) { vm.state.first { it.packOffer != null } }
        vm.acceptPack()
        withTimeout(5_000) { vm.state.first { it.done } }
        assertBothBalances()
        assertEquals(setOf(889_54L, 17_500_00L), graph.transactions.all().map { it.amountCents }.toSet())
    }

    private suspend fun assertBothBalances() {
        val wanted = mapOf<String, Long?>("BOC" to 4_289_03L, "DF-Alert" to 70_713_95L)
        withTimeout(5_000) { graph.accounts.observeActive().first { list -> list.associate { it.name to it.balanceCents } == wanted } }
    }

    @Test fun savingAnAccountWithNoBalanceReadsItsMessages() = runBlocking<Unit> {
        graph.addAccount("BOC", "BOC")
        graph.rules.addPack(RulePacks.boc())
        importer.import()
        graph.settings.setOnboardingDone(true)
        graph.rules.addPack(RulePacks.dialogFinance())
        val id = graph.addAccount("DF-Alert", "DF-Alert")
        val vm = AccountEditViewModel(SavedStateHandle(mapOf(AccountEditViewModel.ACCOUNT_ID_ARG to id)), graph.accounts, PackOffers(graph.rules, CategoryRepo(graph.db, graph.clock), graph.pipeline), inbox, graph.reader(inbox), graph.clock)
        withTimeout(5_000) { vm.state.first { it.original != null } }
        vm.save()
        assertBothBalances()
    }

    @Test fun aBalanceOlderThanTheImportPeriodIsShownWithoutItsPayment() = runBlocking<Unit> {
        graph.addAccount("BOC", "BOC")
        graph.addAccount("DF-Alert", "DF-Alert")
        graph.rules.addPack(RulePacks.boc())
        graph.rules.addPack(RulePacks.dialogFinance())
        val day = 24 * 3_600_000L
        graph.clock.time = 400 * day
        inbox.all = inbox.all.map { it.copy(date = if (it.address == "BOC") 400 * day else 300 * day, dateSent = 0) }
        importer.import(com.balanz.core.domain.ImportPeriod.MONTH)
        assertBothBalances()
        assertEquals(listOf(889_54L), graph.transactions.all().map { it.amountCents })
    }
}
