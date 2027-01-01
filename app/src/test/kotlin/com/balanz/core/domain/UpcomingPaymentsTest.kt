package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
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

class UpcomingPaymentsTest {

    private val zone = ZoneId.of("Asia/Colombo")
    private var id = 0L
    private val today = LocalDate.of(2026, 12, 31)
    private val power = category(1, fixed = true)
    private val food = category(2)

    private fun category(id: Long, fixed: Boolean = false) =
        Category(id = id, name = "C$id", kind = CategoryKind.EXPENSE, iconKey = "misc", colorHex = "#000000", sortOrder = 0, isFixed = fixed)

    private fun paid(date: LocalDate, rupees: Long, shop: String? = null, category: Long? = null, type: TxnType = TxnType.EXPENSE) = Transaction(
        id = ++id, accountId = 1, type = type, amountCents = rupees * 100, categoryId = category, status = TxnStatus.CONFIRMED, source = TxnSource.SMS,
        occurredAt = date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli(), merchant = shop,
    )

    private fun find(vararg txns: Transaction) = UpcomingPayments.find(txns.toList(), listOf(power, food), today, zone)

    private fun d(month: Int, day: Int) = LocalDate.of(2026, month, day)

    @Test fun aSubscriptionIsDueAMonthAfterTheLastOne() {
        val p = find(paid(d(10, 5), 1500, "NETFLIX"), paid(d(11, 5), 1500, "Netflix"), paid(d(12, 5), 1500, "NETFLIX")).single()

        assertEquals(LocalDate.of(2027, 1, 5), p.due)
        assertEquals(1500_00L, p.amountCents)
        assertFalse(p.varies)
    }

    @Test fun oneLatePaymentDoesNotMoveTheDay() {
        val p = find(paid(d(9, 5), 1500, "GYM"), paid(d(10, 5), 1500, "GYM"), paid(d(11, 5), 1500, "GYM"), paid(d(12, 9), 1500, "GYM")).single()

        assertEquals(LocalDate.of(2027, 1, 5), p.due)
    }

    @Test fun aPaymentAroundTheEndOfTheMonthStaysThere() {
        val p = find(paid(d(9, 30), 40_000, "LANDLORD"), paid(d(10, 31), 40_000, "LANDLORD"), paid(d(12, 1), 40_000, "LANDLORD")).single()

        assertEquals(d(12, 31), p.due)
    }

    @Test fun aBillWithANewAmountEachMonthIsFoundAndMarked() {
        val shop = find(paid(d(10, 12), 4200, "CEB"), paid(d(11, 13), 6900, "CEB"), paid(d(12, 12), 5100, "CEB")).single()
        assertTrue(shop.varies)
        assertEquals(5100_00L, shop.amountCents)

        val unnamed = find(paid(d(10, 12), 4200, category = 1), paid(d(11, 13), 6900, category = 1), paid(d(12, 12), 5100, category = 1)).single()
        assertEquals(1L, unnamed.categoryId)
    }

    @Test fun shoppingEveryFewDaysIsNotABill() {
        val shopping = (0..90 step 5).map { paid(d(10, 1).plusDays(it.toLong()), 2000, "KEELLS", 2) }.toTypedArray()

        assertTrue(find(*shopping).isEmpty())
    }

    @Test fun similarAmountsAmongManyVisitsAreNotABill() {
        val visits = (0..88 step 4).map { i -> paid(d(10, 1).plusDays(i.toLong()), if (i % 30 < 4) 2000 else 500L + i * 97, "KEELLS", 2) }.toTypedArray()

        assertTrue(find(*visits).isEmpty())
    }

    @Test fun twoSubscriptionsFromOneShopAreBothFound() {
        val both = listOf(10, 11, 12).flatMap { m -> listOf(paid(d(m, 3), 600, "GOOGLE"), paid(d(m, 20), 2900, "GOOGLE")) }.toTypedArray()

        assertEquals(listOf(600_00L, 2900_00L), find(*both).map { it.amountCents })
    }

    @Test fun aLatePaymentStaysForTwoWeeksThenWaitsForTheNextMonth() {
        val late = arrayOf(paid(d(9, 20), 900, "GYM"), paid(d(10, 20), 900, "GYM"), paid(d(11, 20), 900, "GYM"))
        assertEquals(d(12, 20), find(*late).single().due)

        val missed = arrayOf(paid(d(9, 10), 900, "POOL"), paid(d(10, 10), 900, "POOL"), paid(d(11, 10), 900, "POOL"))
        assertEquals(LocalDate.of(2027, 1, 10), find(*missed).single().due)
    }

    @Test fun stoppedPaymentsMoneyInAndTwoPaymentsAreLeftOut() {
        assertTrue(find(paid(d(7, 5), 900, "GYM"), paid(d(8, 5), 900, "GYM"), paid(d(9, 5), 900, "GYM")).isEmpty())
        assertTrue(find(*listOf(10, 11, 12).map { paid(d(it, 25), 90_000, "SALARY", type = TxnType.INCOME) }.toTypedArray()).isEmpty())
        assertTrue(find(paid(d(11, 5), 900, "GYM"), paid(d(12, 5), 900, "GYM")).isEmpty())
    }

    @Test fun aReminderComesOnceTheDayBeforeOrOnTheDay() {
        val p = find(paid(d(10, 1), 1500, "NETFLIX"), paid(d(11, 1), 1500, "NETFLIX"), paid(d(12, 1), 1500, "NETFLIX")).single()
        assertTrue(PaymentReminderPlanner.plan(listOf(p), p.due.minusDays(2), emptySet()).post.isEmpty())

        val first = PaymentReminderPlanner.plan(listOf(p), p.due.minusDays(1), emptySet())
        assertEquals(listOf(p), first.post)
        assertTrue(PaymentReminderPlanner.plan(listOf(p), p.due, first.sent).post.isEmpty())
        assertEquals(listOf(p), PaymentReminderPlanner.plan(listOf(p), p.due, emptySet()).post)
        assertTrue(PaymentReminderPlanner.plan(emptyList(), p.due.plusDays(11), first.sent).sent.isEmpty())
    }

    private fun rent(month: Int, day: Int = 1, rupees: Long = 40_000, category: Long? = 1) = paid(d(month, day), rupees, category = category)

    @Test fun aBillPaidButNotFiledYetIsNoLongerDue() {
        val p = find(rent(9, 28), rent(10, 28), rent(11, 28), rent(12, 27, category = null)).single()
        assertEquals(LocalDate.of(2027, 1, 28), p.due)
        assertEquals(1L, p.categoryId)
    }

    @Test fun anotherUnfiledPaymentDoesNotCountAsTheBill() {
        assertEquals(d(12, 28), find(rent(9, 28), rent(10, 28), rent(11, 28), rent(12, 27, rupees = 9_000, category = null)).single().due)
        assertEquals(d(12, 28), find(rent(9, 28), rent(10, 28), rent(11, 28), rent(12, 8, category = null)).single().due)
    }
}
