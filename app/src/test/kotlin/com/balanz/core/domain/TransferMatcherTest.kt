package com.balanz.core.domain

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferMatcherTest {

    private val min = 60_000L

    private fun t(
        id: Long, type: TxnType, account: Long?, at: Long, amount: Long = 6_500_00,
        source: TxnSource = TxnSource.SMS, windowStart: Long? = null, group: String? = null,
    ) = Transaction(
        id = id, accountId = account, type = type, amountCents = amount, status = TxnStatus.PENDING,
        source = source, occurredAt = at, windowStart = windowStart, transferGroupId = group,
    )

    private val out = t(1, TxnType.EXPENSE, account = 1, at = 100 * min)

    @Test fun smsPairWithinThirtyMinutes() {
        assertTrue(TransferMatcher.matches(out, t(2, TxnType.INCOME, account = 2, at = 130 * min)))
        assertTrue(TransferMatcher.matches(out, t(2, TxnType.INCOME, account = 2, at = 70 * min)))
    }

    @Test fun pastThirtyMinutesNoMatch() {
        assertFalse(TransferMatcher.matches(out, t(2, TxnType.INCOME, account = 2, at = 130 * min + 1)))
    }

    @Test fun sameAccountOrDifferentAmountNoMatch() {
        assertFalse(TransferMatcher.matches(out, t(2, TxnType.INCOME, account = 1, at = 101 * min)))
        assertFalse(TransferMatcher.matches(out, t(2, TxnType.INCOME, account = 2, at = 101 * min, amount = 1)))
    }

    @Test fun missingAccountOrExistingGroupNoMatch() {
        assertFalse(TransferMatcher.matches(out, t(2, TxnType.INCOME, account = null, at = 101 * min)))
        assertFalse(TransferMatcher.matches(out, t(2, TxnType.INCOME, account = 2, at = 101 * min, group = "g")))
    }

    @Test fun manualEntriesAreNotPaired() {
        assertFalse(TransferMatcher.matches(out, t(2, TxnType.INCOME, account = 2, at = 101 * min, source = TxnSource.MANUAL)))
    }

    @Test fun outflowInsideInferredWindow() {
        val gap = t(2, TxnType.UNKNOWN_IN, account = 2, at = 500 * min, source = TxnSource.INFERRED, windowStart = 50 * min)
        assertTrue(TransferMatcher.matches(out, gap))
        assertFalse(TransferMatcher.matches(out, gap.copy(windowStart = 101 * min)))
    }

    @Test fun suggestForPicksClosestAndEitherDirection() {
        val near = t(2, TxnType.INCOME, account = 2, at = 105 * min)
        val far = t(3, TxnType.INCOME, account = 3, at = 125 * min)
        assertEquals(TransferSuggestion(out, near), TransferMatcher.suggestFor(out, listOf(far, near, out)))
        assertEquals(TransferSuggestion(out, near), TransferMatcher.suggestFor(near, listOf(out)))
        assertNull(TransferMatcher.suggestFor(out, listOf(out)))
    }

    @Test fun suggestAllUsesEachTransactionOnce() {
        val in1 = t(2, TxnType.INCOME, account = 2, at = 101 * min)
        val in2 = t(3, TxnType.INCOME, account = 3, at = 110 * min)
        val pairs = TransferMatcher.suggestAll(listOf(out, in1, in2))
        assertEquals(listOf(TransferSuggestion(out, in1)), pairs)
    }

    @Test fun aTransferInsideABiggerGapIsAPart() {
        val gap = t(2, TxnType.UNKNOWN_IN, account = 2, at = 200 * min, amount = 9_000_00, source = TxnSource.INFERRED, windowStart = 50 * min)
        assertTrue(TransferMatcher.isPart(out, gap))
        assertFalse(TransferMatcher.matches(out, gap))
        assertTrue(TransferMatcher.suggestAll(listOf(out, gap)).single().splits)
        assertFalse(TransferMatcher.isPart(out, gap.copy(windowStart = 150 * min)))
        assertFalse(TransferMatcher.isPart(out, gap.copy(amountCents = 6_000_00)))
    }

    @Test fun candidatesAreTheOtherAccountOppositeWayAndNearInTime() {
        val day = 24 * 60 * min
        val pool = listOf(
            t(2, TxnType.INCOME, account = 2, at = 100 * min + day),
            t(3, TxnType.INCOME, account = 2, at = 100 * min + 4 * day),
            t(4, TxnType.EXPENSE, account = 2, at = 101 * min),
            t(5, TxnType.INCOME, account = 3, at = 101 * min),
            t(6, TxnType.INCOME, account = 2, at = 101 * min, amount = 1_00),
            t(7, TxnType.UNKNOWN_IN, account = 2, at = 300 * min, amount = 9_000_00, source = TxnSource.INFERRED, windowStart = 90 * min),
            t(8, TxnType.INCOME, account = 2, at = 102 * min, group = "g"),
        )
        val found = TransferMatcher.candidates(out, 2, pool)
        assertEquals(listOf(2L, 7L), found.map { it.txn.id })
        assertEquals(listOf(false, true), found.map { it.splits })
    }

    @Test fun aSmallBankChargeStillMatches() {
        val inflow = t(2, TxnType.INCOME, account = 2, at = 101 * min)
        assertTrue(TransferMatcher.matches(out.copy(amountCents = 6_525_00), inflow))
        assertTrue(TransferMatcher.matches(out.copy(amountCents = 6_500_35), inflow))
        assertFalse(TransferMatcher.suggestFor(inflow, listOf(out.copy(amountCents = 6_525_00)))!!.splits)
    }

    @Test fun aBigDifferenceOrMoneyGainedIsNotACharge() {
        val inflow = t(2, TxnType.INCOME, account = 2, at = 101 * min)
        assertFalse(TransferMatcher.matches(out.copy(amountCents = 7_000_00), inflow))
        assertFalse(TransferMatcher.matches(out.copy(amountCents = 6_475_00), inflow))
        assertFalse(TransferMatcher.matches(out.copy(amountCents = 80_00), inflow.copy(amountCents = 20_00)))
    }

    @Test fun theExactAmountWinsOverACloserOneWithACharge() {
        val exact = t(2, TxnType.INCOME, account = 2, at = 120 * min)
        val charged = t(3, TxnType.INCOME, account = 2, at = 101 * min, amount = 6_475_00)
        assertEquals(exact, TransferMatcher.suggestFor(out, listOf(charged, exact))!!.inflow)
        assertEquals(exact, TransferMatcher.suggestAll(listOf(out, charged, exact)).single().inflow)
    }

    @Test fun aTransferWithAChargeCanBePickedByHand() {
        val inflow = t(2, TxnType.INCOME, account = 2, at = 101 * min, amount = 6_475_00)
        val found = TransferMatcher.candidates(out, 2, listOf(inflow)).single()
        assertFalse(found.splits)
        assertEquals(out.id, TransferMatcher.candidates(inflow, 1, listOf(out)).single().txn.id)
    }

    @Test fun theUsualTransferChargeAllowsMoreTimeBetweenTheMessages() {
        val charged = out.copy(amountCents = 6_525_00)
        assertTrue(TransferMatcher.matches(charged, t(2, TxnType.INCOME, account = 2, at = 12 * min)))
        assertFalse(TransferMatcher.matches(charged, t(2, TxnType.INCOME, account = 2, at = 341 * min)))
        assertFalse(TransferMatcher.matches(out.copy(amountCents = 6_510_00), t(2, TxnType.INCOME, account = 2, at = 12 * min)))
    }

    private val both = t(9, TxnType.UNKNOWN_IN, account = 2, at = 300 * min, amount = 10_000_00, source = TxnSource.INFERRED, windowStart = 50 * min)

    @Test fun twoTransfersThatAddUpToOneGapAreBothLikely() {
        val second = t(2, TxnType.EXPENSE, account = 1, at = 200 * min, amount = 3_500_00)
        val pairs = TransferMatcher.likely(listOf(out, second, both))
        assertEquals(listOf(1L to 9L, 2L to 9L), pairs.map { it.outflow.id to it.inflow.id })
        assertEquals(2, TransferMatcher.suggestAll(listOf(out, second, both)).size)
        assertTrue(MoneyTotals.countable(listOf(out, second, both)).isEmpty())
    }

    @Test fun transfersThatDoNotAddUpToTheGapStayCounted() {
        val second = t(2, TxnType.EXPENSE, account = 1, at = 200 * min, amount = 3_000_00)
        assertTrue(TransferMatcher.likely(listOf(out, second, both)).isEmpty())
    }

    @Test fun aGapThatCouldBeMadeUpInTwoWaysIsNotGuessed() {
        val second = t(2, TxnType.EXPENSE, account = 1, at = 200 * min, amount = 3_500_00)
        assertTrue(TransferMatcher.likely(listOf(out, second, second.copy(id = 3), both)).isEmpty())
    }

    @Test fun aShopPaymentStaysSpendingEvenNextToAnEqualDeposit() {
        val shop = out.copy(merchant = "KEELLS SUPER", rawSms = "Purchase of Rs 6,500.00 at KEELLS SUPER")
        val deposit = t(2, TxnType.INCOME, account = 2, at = 101 * min)
        assertTrue(TransferMatcher.likely(listOf(shop, deposit)).isEmpty())
        assertEquals(1, TransferMatcher.likely(listOf(out.copy(rawSms = "CEFT Transfer Debit Rs 6,500.00"), deposit)).size)
    }

    @Test fun aFiledShopPaymentIsNotOfferedAsATransferOrAsPartOfOne() {
        val shop = out.copy(merchant = "KEELLS SUPER", categoryId = 3, status = TxnStatus.CONFIRMED)
        val gap = t(2, TxnType.UNKNOWN_IN, account = 2, at = 500 * min, amount = 9_000_00, source = TxnSource.INFERRED, windowStart = 50 * min)
        assertTrue(TransferMatcher.suggestAll(listOf(shop, t(3, TxnType.INCOME, account = 2, at = 101 * min))).isEmpty())
        assertTrue(TransferMatcher.suggestAll(listOf(shop, gap)).isEmpty())
    }
}
