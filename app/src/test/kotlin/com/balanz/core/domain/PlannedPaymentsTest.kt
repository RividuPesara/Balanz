package com.balanz.core.domain

import com.balanz.core.model.PlannedPayment
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PlannedPaymentsTest {

    private val zone = ZoneId.of("Asia/Colombo")
    private var id = 0L
    private val cards = mapOf(9L to "Visa")

    private fun d(month: Int, day: Int) = LocalDate.of(2026, month, day)

    private fun millis(date: LocalDate) = date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()

    private fun paid(date: LocalDate, rupees: Long, shop: String? = null, category: Long? = null, account: Long = 1, type: TxnType = TxnType.EXPENSE, sms: String? = null) = Transaction(
        id = ++id, accountId = account, type = type, amountCents = rupees * 100, categoryId = category, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = millis(date), merchant = shop, rawSms = sms,
    )

    private fun plan(name: String = "Rent", rupees: Long? = 40_000, day: Int = 5, category: Long? = 1, card: Long? = null, id: Long = 1, added: LocalDate = d(9, 1), through: LocalDate? = null) =
        PlannedPayment(id, name, rupees?.times(100), day, category, card, through, millis(added))

    private fun find(plans: List<PlannedPayment>, today: LocalDate, vararg txns: Transaction, cards: Map<Long, String> = this.cards) =
        PlannedPayments.find(plans, txns.toList(), txns.toList(), cards, today, zone)

    private fun due(p: PlannedPayment, today: LocalDate, vararg txns: Transaction) = find(listOf(p), today, *txns).single().due

    @Test fun aNewPaymentIsDueOnItsNextDay() {
        assertEquals(d(11, 5), due(plan(added = d(10, 20)), d(10, 20)))
        assertEquals(d(10, 5), due(plan(added = d(10, 5)), d(10, 5)))
        assertEquals(LocalDate.of(2027, 2, 28), due(plan(day = 31, added = LocalDate.of(2027, 2, 3)), LocalDate.of(2027, 2, 3)))
    }

    @Test fun theBankMessageMovesItToTheNextMonth() {
        assertEquals(d(11, 5), due(plan(), d(10, 6), paid(d(10, 4), 40_000, category = 1)))
        assertEquals(d(11, 5), due(plan(), d(10, 6), paid(d(10, 4), 40_000)))
        assertEquals(d(11, 5), due(plan(), d(10, 6), paid(d(10, 4), 45_000, category = 1)))
        assertEquals(d(11, 5), due(plan("Netflix", 1500, category = null), d(10, 6), paid(d(10, 4), 1900, "NETFLIX.COM")))
    }

    @Test fun otherPaymentsLeaveItDue() {
        assertEquals(d(10, 5), due(plan(), d(10, 6), paid(d(10, 4), 9_000, category = 1), paid(d(10, 4), 45_000), paid(d(10, 4), 40_000, category = 2)))
        assertEquals(d(10, 5), due(plan("Netflix", 1500, category = 1), d(10, 6), paid(d(10, 4), 1700, "SPOTIFY", 1)))
        assertEquals(d(10, 5), due(plan("Dialog", 2000), d(10, 6), paid(d(10, 4), 100, "DIALOG RELOAD")))
    }

    @Test fun anUnfiledPaymentOfAboutTheSameAmountIsNotTakenForIt() {
        val gym = plan("Gym", 2500, category = null)
        assertEquals(d(10, 5), due(gym, d(10, 6), paid(d(10, 4), 2460)))
        val exact = paid(d(10, 4), 2500)
        assertEquals(listOf(exact), find(listOf(gym), d(10, 6), paid(d(8, 20), 2500), paid(d(9, 11), 2490), exact).single().past)
    }

    @Test fun twoBillsOfOneAmountNeedTwoPayments() {
        val both = listOf(plan("Phone A", 2000, id = 1), plan("Phone B", 2000, id = 2))
        val first = paid(d(10, 4), 2000, category = 1)
        assertEquals(listOf(d(10, 5), d(11, 5)), find(both, d(10, 6), first).map { it.due }.sorted())
        assertEquals(listOf(d(11, 5), d(11, 5)), find(both, d(10, 6), first, paid(d(10, 5), 2000, category = 1)).map { it.due })
    }

    @Test fun aMissedOneWaitsTwoWeeksAndPaidByHandMovesOn() {
        assertEquals(d(10, 5), due(plan(), d(10, 19)))
        assertEquals(d(11, 5), due(plan(), d(10, 20)))
        assertEquals(d(11, 5), due(plan(through = d(10, 5)), d(10, 5)))
    }

    @Test fun aCardBillIsPaidByAnyAmountThatReachesTheCard() {
        val bill = plan("Visa bill", null, day = 25, category = null, card = 9)
        val before = find(listOf(bill), d(10, 20), paid(d(9, 10), 18_000, account = 9, type = TxnType.TRANSFER_IN)).single()
        assertEquals(listOf(d(10, 25), 18_000_00L, true), listOf(before.due, before.amountCents, before.varies))

        assertEquals(d(11, 25), due(bill, d(10, 20), paid(d(10, 8), 7_000, account = 9, type = TxnType.INCOME)))
        assertEquals(d(10, 25), due(bill, d(10, 20), paid(d(10, 8), 7_000, "KEELLS", account = 9)))
        assertTrue(find(listOf(bill), d(10, 20), cards = emptyMap()).isEmpty())
    }

    @Test fun aCardThatSendsNoReceiptIsPaidByThePaymentThatNamesIt() {
        val bill = plan("Visa bill", null, day = 25, category = null, card = 9)
        val sent = paid(d(10, 8), 7_000, type = TxnType.TRANSFER_OUT, sms = "LKR 7,000.00 debited Reason:MB:Card payment")
        assertEquals(d(11, 25), due(bill, d(10, 20), sent))
        assertEquals(d(10, 25), find(listOf(bill), d(10, 20), sent, cards = cards + (8L to "Amex")).single().due)
    }

    @Test fun cardBillsPaidEveryMonthAreFoundOnTheirOwn() {
        val receipts = listOf(paid(d(8, 20), 9_000, account = 9, type = TxnType.TRANSFER_IN), paid(d(9, 21), 14_000, account = 9, type = TxnType.TRANSFER_IN), paid(d(10, 20), 7_000, account = 9, type = TxnType.INCOME))
        val found = UpcomingPayments.cardBills(receipts, cards, d(11, 1), zone).single()
        assertEquals(listOf("Visa bill", d(11, 20), 7_000_00L, true), listOf(found.name, found.due, found.amountCents, found.isCard))

        val added = find(listOf(plan("My card", null, card = 9, category = null)), d(11, 1), *receipts.toTypedArray()).single()
        assertTrue(PlannedPayments.covers(added, found))
    }

    @Test fun onlyTheSameBillIsReplaced() {
        val rent = listOf(9, 10, 11).map { paid(d(it, 5), 40_000, category = 1) }
        val found = UpcomingPayments.find(rent, emptyList(), d(11, 20), zone).single()
        fun covers(p: PlannedPayment) = PlannedPayments.covers(find(listOf(p), d(11, 20)).single(), found)
        assertTrue(covers(plan()))
        assertFalse(covers(plan(day = 20)))
        assertFalse(covers(plan("Gym", 3_000)))
    }
}
