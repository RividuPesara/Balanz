package com.balanz.core.data

import com.balanz.core.domain.CardBill
import com.balanz.core.domain.CardBills
import com.balanz.core.domain.MoneyTotals
import com.balanz.core.model.Account
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.rules.RulePacks
import com.balanz.core.sms.IncomingSms
import com.balanz.core.sms.ProcessResult
import com.balanz.core.sms.TestGraph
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
class CardBillFilerTest {

    @get:Rule val tmp = TemporaryFolder()
    private val graph by lazy { TestGraph(tmp.root) }
    private val day = 24 * 60 * 60 * 1000L

    @After fun tearDown() = graph.close()

    private suspend fun setUp() {
        graph.addAccount("Savings", "HNB", "1133")
        graph.accounts.add(Account(name = "Card", iconKey = null, sender = "NationsSMS", accountSuffix = "1234", balanceCents = null, balanceUpdatedAt = null, isCredit = true))
        graph.rules.addPack(RulePacks.forSender("HNB"))
        graph.rules.addPack(RulePacks.forSender("NationsSMS"))
    }

    private suspend fun sms(sender: String, body: String, at: Long) =
        (graph.pipeline.process(IncomingSms(sender, body, at, at)) as ProcessResult.Recorded).transaction

    private suspend fun bought(at: Long) = sms("NationsSMS", "Transaction Approved on your Card 123456******1234 for LKR 5,000.00 at KEELLS SUPER Available Bal LKR 95,000.00 Call 1", at)
    private suspend fun paid(at: Long, reason: String = "Card payment", balance: String = "20,000.00") =
        sms("HNB", "LKR 5,000.00 debited to Ac No:01111XXXXX33 on 04/09/25 17:20:15 Reason:MB:$reason Bal:LKR $balance Hotline 1", at)
    private suspend fun arrived(at: Long) = sms("NationsSMS", "Thank you for your payment of LKR 5,000.00 made to Card # 123456*****1234 on 27-06-2026.", at)

    private suspend fun type(id: Long) = graph.transactions.get(id)!!.type
    private suspend fun totals() = MoneyTotals.of(MoneyTotals.countable(graph.transactions.all())).let { it.inCents to it.outCents }

    @Test fun aConfirmedBillLeavesOnlyThePurchaseInTheTotals() = runBlocking<Unit> {
        setUp()
        bought(day)
        val payment = paid(10 * day)
        val received = arrived(12 * day)
        assertEquals(5_000_00L to 10_000_00L, totals())

        graph.cardBills.confirm(CardBill(payment, received))
        assertEquals(0L to 5_000_00L, totals())
        assertEquals(received.id, graph.transactions.linkedWith(graph.transactions.get(payment.id)!!)!!.id)
    }

    @Test fun theNextBillIsFiledWithoutAsking() = runBlocking<Unit> {
        setUp()
        val waiting = paid(day)
        val first = paid(20 * day, balance = "15,000.00")
        graph.cardBills.confirm(CardBill(first, null))
        assertEquals(TxnType.TRANSFER_OUT, type(waiting.id))

        val next = paid(50 * day, balance = "10,000.00")
        assertEquals(TxnType.TRANSFER_OUT to TxnStatus.CONFIRMED, next.type to next.status)
        val received = arrived(52 * day)
        assertEquals(TxnType.TRANSFER_IN, received.type)
        assertEquals(next.id, graph.transactions.linkedWith(received)!!.id)
    }

    @Test fun aBillPaidAfterTheCardReportedItIsLinkedToo() = runBlocking<Unit> {
        setUp()
        graph.cardBills.confirm(CardBill(paid(day), null))
        val received = arrived(50 * day)
        assertEquals(TxnType.INCOME, received.type)
        val payment = paid(50 * day + 1, balance = "15,000.00")
        assertEquals(received.id, graph.transactions.linkedWith(payment)!!.id)
    }

    @Test fun otherPaymentsStillWait() = runBlocking<Unit> {
        setUp()
        graph.cardBills.confirm(CardBill(paid(day), null))
        val other = paid(2 * day, reason = "Nimal", balance = "15,000.00")
        assertEquals(TxnType.EXPENSE to TxnStatus.PENDING, other.type to other.status)
    }

    @Test fun rejectingABillRemembersThePayeeAndUndoesAnEarlierYes() = runBlocking<Unit> {
        setUp()
        val bill = CardBill(paid(day), null)
        graph.cardBills.confirm(bill)
        graph.cardBills.reject(bill)
        val next = paid(30 * day, balance = "15,000.00")
        assertEquals(TxnType.EXPENSE, next.type)
        assertTrue(CardBills.find(listOf(next), setOf(2), graph.settings.current().notCardBills).isEmpty())
    }

    @Test fun nothingIsFiledOnceTheCardIsGone() = runBlocking<Unit> {
        setUp()
        graph.cardBills.confirm(CardBill(paid(day), null))
        graph.accounts.setArchived(graph.accounts.observeActive().first().single { it.isCredit }.id, true)
        val next = paid(30 * day, balance = "15,000.00")
        assertEquals(TxnType.EXPENSE, next.type)
        assertNull(next.transferGroupId)
    }

    private suspend fun paidWithCharge(at: Long, balance: String = "14,975.00") =
        sms("HNB", "LKR 5,025.00 debited to Ac No:01111XXXXX33 on 04/09/25 17:20:15 Reason:MB:Card payment Bal:LKR $balance Hotline 1", at)

    @Test fun aKnownBillPaidWithABankChargeIsLinkedAndTheChargeIsSpending() = runBlocking<Unit> {
        setUp()
        graph.cardBills.confirm(CardBill(paid(day), null))
        val payment = paidWithCharge(30 * day)
        val received = arrived(31 * day)

        assertEquals(TxnType.TRANSFER_IN, received.type)
        assertEquals(payment.id, graph.transactions.linkedWith(received)!!.id)
        assertEquals(5_000_00L, graph.transactions.get(payment.id)!!.amountCents)
        assertEquals(0L to 25_00L, totals())
    }

    @Test fun sayingNoToOneReceiptStillAsksAboutTheNext() = runBlocking<Unit> {
        setUp()
        val june = arrived(day)
        graph.cardBills.reject(CardBill(null, june))
        val july = arrived(31 * day)

        val asked = CardBills.find(listOf(june, july), setOf(2), graph.settings.current().notCardBills)
        assertEquals(listOf(july.id), asked.map { it.received?.id })
    }
}
