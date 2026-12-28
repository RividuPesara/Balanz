package com.balanz.core.domain

import com.balanz.core.model.RuleField
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringFinderTest {

    private val day = 24 * 60 * 60 * 1000L
    private var nextId = 1L

    private fun paid(cents: Long, onDay: Long, account: Long = 1, type: TxnType = TxnType.EXPENSE) =
        Transaction(id = nextId++, accountId = account, type = type, amountCents = cents, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = onDay * day)

    @Test fun sameAmountEachMonthIsFound() {
        val groups = RecurringFinder.find(listOf(paid(45_000_00, 1), paid(45_000_00, 31), paid(45_500_00, 62), paid(1_200_00, 10)))
        val g = groups.single()
        assertEquals(3, g.txns.size)
        assertEquals(45_500_00L, g.latestCents)
    }

    @Test fun twoPaymentsAreNotEnough() {
        assertTrue(RecurringFinder.find(listOf(paid(45_000_00, 1), paid(45_000_00, 31))).isEmpty())
    }

    @Test fun dailyCoffeeIsNotMonthly() {
        assertTrue(RecurringFinder.find((1L..10L).map { paid(450_00, it) }).isEmpty())
    }

    @Test fun differentAccountsAndIncomeAreKeptApart() {
        val txns = listOf(1L, 31L, 61L).flatMap { d -> listOf(paid(10_000_00, d, account = 1), paid(10_000_00, d, account = 2), paid(10_000_00, d, type = TxnType.INCOME)) }
        assertEquals(3, RecurringFinder.find(txns).size)
    }

    @Test fun oneSkippedMonthStillCounts() {
        assertEquals(1, RecurringFinder.find(listOf(paid(8_000_00, 1), paid(8_000_00, 31), paid(8_000_00, 92), paid(8_000_00, 122))).size)
    }

    @Test fun ruleCoversTheAccountAndALittleMoreThanTheRange() {
        val g = RecurringFinder.find(listOf(paid(40_000_00, 1), paid(40_000_00, 31), paid(42_000_00, 61))).single()
        val rule = RecurringFinder.ruleFor(g, 7)
        val amount = rule.conditions.single { it.field == RuleField.AMOUNT }
        assertEquals(38_000_00L, amount.number)
        assertEquals(44_100_00L, amount.number2)
        assertEquals(1L, rule.conditions.single { it.field == RuleField.ACCOUNT }.number)
    }

    @Test fun closeMonthlyAmountsHaveTheirOwnKeys() {
        val txns = listOf(1L, 31L, 61L).flatMap { d -> listOf(paid(1_025_00, d), paid(1_500_00, d)) }
        assertEquals(2, RecurringFinder.find(txns).map { it.key }.distinct().size)
    }

    @Test fun aSmallRiseKeepsTheSameKey() {
        val before = listOf(paid(45_000_00, 1), paid(45_000_00, 31), paid(45_000_00, 61))
        val after = before + paid(46_900_00, 91)
        assertEquals(RecurringFinder.find(before).single().key, RecurringFinder.find(after).single().key)
    }

    @Test fun shoppingThatHappensToCostTheSameIsNotMonthly() {
        val days = listOf(1L, 12L, 40L, 43L, 71L, 90L, 117L, 160L, 188L)
        assertTrue(RecurringFinder.find(days.map { paid(3_600_00, it) }).isEmpty())
    }

    @Test fun aPaymentThatStoppedIsNotOffered() {
        val txns = listOf(1L, 31L, 61L).map { paid(1_200_00, it) }
        assertEquals(1, RecurringFinder.find(txns, now = 100 * day).size)
        assertTrue(RecurringFinder.find(txns, now = 140 * day).isEmpty())
    }

    @Test fun ruleAlsoNeedsTheShopWhenAllPaymentsHaveTheSame() {
        val g = RecurringFinder.find(listOf(1L, 31, 61).map { paid(4_000_00, it).copy(merchant = "GYM ONE") }).single()
        assertEquals("GYM ONE", RecurringFinder.ruleFor(g, 7).conditions.single { it.field == RuleField.SHOP }.text)
    }

    @Test fun ruleWithoutAShopOnlyFitsThatTimeOfTheMonth() {
        // 30 jan, 1 mar and 31 mar 1970
        val g = RecurringFinder.find(listOf(29L, 59, 89).map { paid(4_000_00, it) }).single()
        val days = RecurringFinder.ruleFor(g, 7, ZoneOffset.UTC).conditions.single { it.field == RuleField.DAY_OF_MONTH }
        assertEquals(27L to 4L, days.number to days.number2)
    }
}
