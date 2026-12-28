package com.balanz.core.domain

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset

class SpendingInsightsTest {

    private val zone = ZoneOffset.UTC

    private fun txn(cents: Long, date: LocalDate, account: Long? = 1, merchant: String? = null, type: TxnType = TxnType.EXPENSE) = Transaction(
        accountId = account, type = type, amountCents = cents, status = TxnStatus.CONFIRMED, source = TxnSource.SMS,
        occurredAt = date.atTime(12, 0).toInstant(zone).toEpochMilli(), merchant = merchant,
    )

    // 12 december 2026 is a saturday
    private val saturday = LocalDate.of(2026, 12, 12)

    @Test fun aPaymentWaitingForItsAmountIsLeftOut() {
        assertEquals(emptyList<SpendGroup>(), SpendingInsights.of(listOf(txn(0, saturday, merchant = "NETFLIX")), emptyMap(), zone).byShop)
    }

    @Test fun spendingIsGroupedByWeekdayAccountAndShop() {
        val i = SpendingInsights.of(
            listOf(
                txn(5_000_00, saturday, merchant = "Keells  super"),
                txn(1_000_00, saturday.plusDays(2), account = 2, merchant = "KEELLS SUPER"),
                txn(700_00, saturday.plusDays(3), account = null),
                txn(90_000_00, saturday, type = TxnType.INCOME),
                txn(3_000_00, saturday, type = TxnType.TRANSFER_OUT),
            ),
            mapOf(1L to "BOC", 2L to "Dialog"),
            zone,
        )
        assertEquals(listOf(1_000_00L, 700_00L, 0L, 0L, 0L, 5_000_00L, 0L), i.byWeekday)
        assertEquals(DayOfWeek.SATURDAY, i.busiestDay)
        assertEquals(listOf(SpendGroup("BOC", 5_000_00), SpendGroup("Dialog", 1_000_00), SpendGroup(SpendingInsights.NO_ACCOUNT, 700_00)), i.byAccount)
        assertEquals(listOf(SpendGroup("KEELLS SUPER", 6_000_00), SpendGroup(SpendingInsights.NO_SHOP, 700_00)), i.byShop)
    }

    @Test fun nothingSpentHasNoBusiestDay() {
        assertNull(SpendingInsights.of(emptyList(), emptyMap(), zone).busiestDay)
    }
}
