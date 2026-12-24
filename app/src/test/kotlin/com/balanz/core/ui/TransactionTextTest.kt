package com.balanz.core.ui

import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class TransactionTextTest {

    private val today = LocalDate.of(2026, 12, 24)

    private fun txn(type: TxnType, merchant: String? = null) =
        Transaction(accountId = 1, type = type, amountCents = 100, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = 0, merchant = merchant, ruleId = 1)

    @Test fun aPaymentWithNoShopIsNamedAfterItsRule() {
        assertEquals("Card / ATM", txn(TxnType.EXPENSE).title(null, "Card / ATM"))
        assertEquals("KEELLS", txn(TxnType.EXPENSE, "KEELLS").title(null, "Card / ATM"))
        assertEquals("Transfer out", txn(TxnType.TRANSFER_OUT).title(null, "CEFT debit"))
        assertEquals("Expense", txn(TxnType.EXPENSE).title(null))
    }

    private fun label(day: Int, at: LocalDate) =
        cycleLabel(CycleCalculator(day, ZoneOffset.UTC).cycleAt(at.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()), today)

    @Test fun onlyPastYearsAreSpelledOut() {
        assertEquals("1 Dec to 31 Dec", label(1, today))
        assertEquals("1 Jul to 31 Jul 2025", label(1, LocalDate.of(2025, 7, 4)))
        assertEquals("25 Dec 2025 to 24 Jan 2026", label(25, LocalDate.of(2026, 1, 3)))
    }

    @Test fun aTimeInAnotherYearSaysWhichOne() {
        fun at(d: LocalDate) = formatWhen(d.atTime(13, 5).toInstant(ZoneOffset.UTC).toEpochMilli(), ZoneOffset.UTC, today)
        assertEquals("3 Jan, 13:05", at(LocalDate.of(2026, 1, 3)))
        assertEquals("3 Jan 2025, 13:05", at(LocalDate.of(2025, 1, 3)))
    }

    @Test fun everyAccountIconHasAName() {
        assertEquals(BalanzIcons.accounts.keys, BalanzIcons.accountLabels.keys)
    }

    @Test fun nothingSpentHasNoMinusSign() {
        assertEquals("0", outText(0))
        assertEquals("-500", outText(500_00))
    }
}
