package com.balanz.core.sms

import com.balanz.core.model.Direction
import com.balanz.core.model.SenderCount
import com.balanz.core.model.SmsRule
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.rules.RulePacks
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmsImporterTest {

    @get:Rule val tmp = TemporaryFolder()

    private class FakeInbox(var messages: List<InboxSms>, var denied: Boolean = false, var broken: Boolean = false) : SmsInbox {
        var askedFor: Collection<String> = emptyList()
        override suspend fun senderCounts() = emptyList<SenderCount>()
        override suspend fun messagesFrom(senders: Collection<String>): List<InboxSms> {
            if (denied) throw SecurityException("no READ_SMS")
            if (broken) throw IllegalStateException("sms storage failed")
            askedFor = senders
            return messages.filter { m -> senders.any { it.equals(m.address, ignoreCase = true) } }
        }
    }

    private val graph by lazy { TestGraph(tmp.root) }
    private val inbox = FakeInbox(emptyList())
    private val importer by lazy { SmsImporter(inbox, graph.accounts, graph.pipeline, graph.settings, graph.clock) }

    @After fun tearDown() = graph.close()

    private fun card(amount: String, balance: String) =
        "POS/ATM Transaction Rs $amount From A/C No XXXXXXXXXX345. Balance available Rs $balance - Thank you for banking with BOC"

    @Test fun importsOldestFirstSoBalancesEndCurrent() = runBlocking<Unit> {
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(RulePacks.boc())
        inbox.messages = listOf(
            InboxSms("BOC", card("100.00", "1,900.00"), date = 30_000, dateSent = 29_000),
            InboxSms("BOC", card("100.00", "2,000.00"), date = 20_000, dateSent = 19_000),
            InboxSms("BOC", card("100.00", "2,100.00"), date = 10_000, dateSent = 0),
        )

        val r = importer.import() as ImportResult.Done

        assertEquals(ImportResult.Done(read = 3, recorded = 3, unmatched = 0, skipped = 0, failed = 0), r)
        assertEquals(1_900_00L, graph.accounts.get(boc)!!.balanceCents)
        assertEquals(29_000L, graph.accounts.get(boc)!!.balanceUpdatedAt)
        assertTrue(graph.transactions.observeRecent(10).first().none { it.type == TxnType.UNKNOWN_IN || it.type == TxnType.UNKNOWN_OUT })
    }

    @Test fun periodLeavesOlderMessagesOut() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(RulePacks.boc())
        val zone = java.time.ZoneId.systemDefault()
        fun at(d: java.time.LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        graph.clock.time = at(java.time.LocalDate.of(2026, 12, 16))
        inbox.messages = listOf(
            InboxSms("BOC", card("100.00", "1,900.00"), date = at(java.time.LocalDate.of(2026, 1, 5)), dateSent = 0),
            InboxSms("BOC", card("100.00", "1,800.00"), date = at(java.time.LocalDate.of(2026, 11, 20)), dateSent = 0),
            InboxSms("BOC", card("100.00", "1,700.00"), date = at(java.time.LocalDate.of(2026, 12, 3)), dateSent = 0),
        )
        assertEquals(2, (importer.import(com.balanz.core.domain.ImportPeriod.MONTH) as ImportResult.Done).read)
        graph.settings.setCycleStartDay(1)
        assertEquals(1, (importer.import(com.balanz.core.domain.ImportPeriod.CYCLE) as ImportResult.Done).read)
        assertEquals(0, (importer.import(com.balanz.core.domain.ImportPeriod.TODAY) as ImportResult.Done).read)
        assertEquals(3, (importer.import(com.balanz.core.domain.ImportPeriod.ALL) as ImportResult.Done).read)
        assertEquals(2, (importer.import(com.balanz.core.domain.ImportPeriod.DATE, java.time.LocalDate.of(2026, 11, 20)) as ImportResult.Done).read)
        assertEquals(1, (importer.import(com.balanz.core.domain.ImportPeriod.DATE, java.time.LocalDate.of(2026, 11, 21)) as ImportResult.Done).read)
    }

    @Test fun aMessageThatLandedBeforeThePickedDateStaysOutWhateverItsSentTimeSays() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(RulePacks.boc())
        val zone = java.time.ZoneId.systemDefault()
        fun at(d: java.time.LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        graph.clock.time = at(java.time.LocalDate.of(2026, 12, 17))
        inbox.messages = listOf(
            InboxSms("BOC", card("100.00", "1,900.00"), date = at(java.time.LocalDate.of(2026, 11, 20)), dateSent = at(java.time.LocalDate.of(2026, 12, 16))),
            InboxSms("BOC", "Your e-statement is ready", date = at(java.time.LocalDate.of(2026, 11, 22)), dateSent = at(java.time.LocalDate.of(2026, 12, 16))),
            InboxSms("BOC", card("100.00", "1,800.00"), date = at(java.time.LocalDate.of(2026, 12, 16)), dateSent = at(java.time.LocalDate.of(2026, 12, 16)) - 2_000),
        )

        val r = importer.import(com.balanz.core.domain.ImportPeriod.DATE, java.time.LocalDate.of(2026, 12, 16)) as ImportResult.Done

        assertEquals(1, r.read)
        assertTrue(graph.unmatched.forSenderOldestFirst("BOC").isEmpty())
    }

    @Test fun rerunSkipsEverythingAlreadyStored() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(RulePacks.boc())
        inbox.messages = listOf(
            InboxSms("BOC", card("100.00", "2,000.00"), date = 20_000, dateSent = 19_000),
            InboxSms("BOC", "Your e-statement is ready", date = 25_000, dateSent = 24_000),
        )
        importer.import()

        assertEquals(ImportResult.Done(read = 2, recorded = 0, unmatched = 0, skipped = 2, failed = 0), importer.import())
        assertEquals(1, graph.transactions.observeRecent(10).first().size)
        assertEquals(1, graph.unmatched.observeAll().first().size)
    }

    @Test fun onlyAccountSendersAreRead() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.addAccount("Cash", null)
        inbox.messages = listOf(InboxSms("Mom", "call me", date = 1, dateSent = 1))
        importer.import()
        assertEquals(listOf("BOC"), inbox.askedFor.toList())
        assertTrue(graph.unmatched.observeAll().first().isEmpty())
    }

    @Test fun missingPermissionIsReported() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        inbox.denied = true
        assertEquals(ImportResult.NoPermission, importer.import())
        assertNull(graph.settings.current().lastImportAt)
    }

    @Test fun progressAndLastImportTime() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        inbox.messages = listOf(InboxSms("BOC", "a statement", 1, 1), InboxSms("BOC", "another statement", 2, 2))
        graph.clock.time = 77_000
        val seen = mutableListOf<Pair<Int, Int>>()
        importer.import { done, total -> seen += done to total }
        assertEquals(listOf(1 to 2, 2 to 2), seen)
        assertEquals(77_000L, graph.settings.current().lastImportAt)
    }

    @Test fun aMessageWithAnUnreadableAmountIsKeptAndImportContinues() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.save(SmsRule(name = "huge", sender = "BOC", template = "Debit of Rs {amount} from your account", direction = Direction.OUT))
        inbox.messages = listOf(
            InboxSms("BOC", "Debit of Rs 99999999999999999999.00 from your account", 1, 1),
            InboxSms("BOC", "Debit of Rs 10.00 from your account", 2, 2),
        )
        val r = importer.import() as ImportResult.Done
        assertEquals(ImportResult.Done(read = 2, recorded = 1, unmatched = 1, skipped = 0, failed = 0), r)
    }

    @Test fun aPhoneThatFailsToReadItsMessagesIsReported() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        inbox.broken = true
        assertEquals(ImportResult.Unreadable, importer.import())
        assertNull(graph.settings.current().lastImportAt)
    }

    @Test fun moneyWithNoSmsIsFoundEvenWhenTheBalanceWasTypedIn() = runBlocking<Unit> {
        graph.clock.time = 100_000
        val boc = graph.addAccount("BOC Main", "BOC", "345", balance = 50_700_00)
        graph.rules.addPack(RulePacks.boc())
        inbox.messages = listOf(
            InboxSms("BOC", card("100.00", "900.00"), date = 10_000, dateSent = 9_000),
            InboxSms("BOC", card("100.00", "50,800.00"), date = 20_000, dateSent = 19_000),
            InboxSms("BOC", card("100.00", "50,700.00"), date = 30_000, dateSent = 29_000),
        )
        importer.import()
        val gap = graph.transactions.all().single { it.source == TxnSource.INFERRED }
        assertEquals(TxnType.UNKNOWN_IN to 50_000_00L, gap.type to gap.amountCents)
        assertEquals(50_700_00L to 100_000L, graph.accounts.get(boc)!!.let { it.balanceCents to it.balanceUpdatedAt })
    }

    @Test fun anImportCutShortLeavesNoOlderPaymentsWaiting() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(RulePacks.boc())
        graph.clock.time = 400L * 24 * 3_600_000
        inbox.messages = listOf(
            InboxSms("BOC", card("100.00", "900.00"), date = 10_000, dateSent = 9_000),
            InboxSms("BOC", card("100.00", "700.00"), date = 20_000, dateSent = 19_000),
        )
        val stopped = runCatching { importer.import(reviewOlder = false) { done, _ -> if (done == 2) throw CancellationException("closed") } }
        assertTrue(stopped.exceptionOrNull() is CancellationException)
        assertEquals(3, graph.transactions.all().size)
        assertEquals(0, graph.transactions.observePendingCount().first())
    }

    @Test fun aPhoneWithoutSentTimesDoesNotImportLiveMessagesAgain() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(RulePacks.boc())
        graph.pipeline.process(IncomingSms("BOC", card("100.00", "900.00"), sentAt = 100_000, receivedAt = 104_200))
        graph.pipeline.process(IncomingSms("BOC", "Your e-statement is ready", sentAt = 200_000, receivedAt = 203_100))
        inbox.messages = listOf(
            InboxSms("BOC", card("100.00", "900.00"), date = 104_200, dateSent = 0),
            InboxSms("BOC", "Your e-statement is ready", date = 203_100, dateSent = 0),
        )
        val r = importer.import() as ImportResult.Done
        assertEquals(0 to 2, r.recorded + r.unmatched to r.skipped)
    }

    @Test fun onlyThisMonthWaitsForReviewWhenAsked() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(RulePacks.boc())
        graph.settings.setCycleStartDay(1)
        val zone = java.time.ZoneId.systemDefault()
        fun at(month: Int, day: Int) = java.time.LocalDate.of(2026, month, day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        graph.clock.time = at(12, 16)
        // one already waiting before the import stays waiting
        graph.pipeline.process(IncomingSms("BOC", card("70.00", "2,000.00"), sentAt = at(10, 1), receivedAt = at(10, 1)))
        inbox.messages = listOf(
            InboxSms("BOC", card("100.00", "1,900.00"), date = at(11, 5), dateSent = 0),
            InboxSms("BOC", card("100.00", "1,300.00"), date = at(11, 20), dateSent = 0),
            InboxSms("BOC", card("100.00", "1,200.00"), date = at(12, 3), dateSent = 0),
        )
        importer.import(com.balanz.core.domain.ImportPeriod.ALL, reviewOlder = false)
        assertEquals(setOf(at(10, 1), at(12, 3)), graph.transactions.observePending().first().map { it.occurredAt }.toSet())
        assertEquals(5, graph.transactions.all().size)
    }

    private suspend fun setUp(vararg messages: InboxSms) {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(RulePacks.boc())
        graph.settings.setOnboardingDone(true)
        inbox.messages = messages.toList()
    }

    @Test fun openingTheAppReadsWhatArrivedWhileItCouldNot() = runBlocking<Unit> {
        setUp()
        graph.clock.time = 1_000_000
        importer.catchUp()
        inbox.messages = listOf(InboxSms("BOC", card("100.00", "900.00"), 2_000_000, 2_000_000))
        graph.clock.time = 3_000_000
        inbox.denied = true
        importer.catchUp()
        assertEquals(1_000_000L, graph.settings.current().lastReadAt)
        inbox.denied = false
        importer.catchUp()
        importer.catchUp()
        val t = graph.transactions.all().single()
        assertEquals(100_00L to TxnStatus.PENDING, t.amountCents to t.status)
    }

    @Test fun messagesFromBeforeTheAppWasSetUpAreLeftAlone() = runBlocking<Unit> {
        setUp(InboxSms("BOC", card("100.00", "900.00"), 1_000_000, 1_000_000))
        graph.clock.time = 5_000_000
        importer.catchUp()
        importer.catchUp()
        assertTrue(graph.transactions.all().isEmpty())
    }

    @Test fun aPhoneThatNotesAnotherSentTimeDoesNotDoubleItsMessages() = runBlocking<Unit> {
        setUp()
        graph.clock.time = 1_000_000
        importer.catchUp()
        val body = "Card payment of Rs 50.00 done today"
        graph.rules.save(SmsRule(name = "no balance", sender = "BOC", template = "Card payment of Rs {amount} done today", direction = Direction.OUT))
        graph.pipeline.process(IncomingSms("BOC", body, sentAt = 2_000_000, receivedAt = 2_003_000))
        // the phone kept 2_001_500 for the first one and never showed the app the other two
        inbox.messages = listOf(InboxSms("BOC", body, 2_003_100, 2_001_500))
        graph.clock.time = 3_000_000
        importer.catchUp()
        assertEquals(1, graph.transactions.all().size)
    }

    @Test fun twoEqualPaymentsThatWereBothMissedAreBothRead() = runBlocking<Unit> {
        setUp()
        graph.rules.save(SmsRule(name = "no balance", sender = "BOC", template = "Card payment of Rs {amount} done today", direction = Direction.OUT))
        graph.clock.time = 1_000_000
        importer.catchUp()
        val body = "Card payment of Rs 50.00 done today"
        inbox.messages = listOf(InboxSms("BOC", body, 2_000_000, 2_000_000), InboxSms("BOC", body, 2_060_000, 2_060_000))
        graph.clock.time = 3_000_000
        importer.catchUp()
        assertEquals(2, graph.transactions.all().size)
    }

    @Test fun aRestoredBankIsReadFromWhereItStopped() = runBlocking<Unit> {
        setUp()
        val id = graph.accounts.forSender("BOC").single().id
        graph.pipeline.process(IncomingSms("BOC", card("100.00", "900.00"), 1_000_000, 1_000_000))
        graph.accounts.setArchived(id, true)
        graph.settings.setImportSince(9_000_000)
        inbox.messages = listOf(
            InboxSms("BOC", card("100.00", "900.00"), 1_000_000, 1_000_000),
            InboxSms("BOC", card("200.00", "700.00"), 2_000_000, 2_000_000),
            InboxSms("BOC", card("300.00", "400.00"), 3_000_000, 3_000_000),
        )
        val stoppedAt = graph.accounts.get(id)!!.balanceUpdatedAt
        graph.accounts.setArchived(id, false)
        importer.importSender("BOC", stoppedAt)
        val all = graph.transactions.all()
        assertEquals(listOf(100_00L, 200_00L, 300_00L), all.map { it.amountCents }.sorted())
        assertTrue(all.none { it.source == TxnSource.INFERRED })
        assertEquals(400_00L, graph.accounts.get(id)!!.balanceCents)
    }
}
