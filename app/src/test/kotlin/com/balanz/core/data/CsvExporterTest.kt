package com.balanz.core.data

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class CsvExporterTest {

    private val at = LocalDate.of(2026, 12, 15).atTime(18, 42).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun txn(type: TxnType, cents: Long, merchant: String? = null, note: String? = null) = Transaction(
        accountId = 1, type = type, amountCents = cents, categoryId = 2, status = TxnStatus.CONFIRMED,
        source = TxnSource.SMS, occurredAt = at, merchant = merchant, note = note,
    )

    private fun csv(vararg txns: Transaction) =
        CsvExporter.toCsv(txns.toList(), mapOf(1L to "BOC Main"), mapOf(2L to "Food"), ZoneOffset.UTC).split("\r\n")

    @Test fun headerAndSignedAmounts() {
        val lines = csv(txn(TxnType.EXPENSE, 4_250_50, "KEELLS"), txn(TxnType.INCOME, 285_000_00))
        assertEquals("Date,Time,Type,Amount,Account,Category,Merchant,Note,Status,Source,Possible repeat", lines[0])
        assertEquals("2026-12-15,18:42,EXPENSE,-4250.50,BOC Main,Food,KEELLS,,CONFIRMED,SMS,", lines[1])
        assertEquals("2026-12-15,18:42,INCOME,285000.00,BOC Main,Food,,,CONFIRMED,SMS,", lines[2])
        assertEquals("", lines.last())
    }

    @Test fun quotesCommasQuotesAndLineBreaks() {
        val line = csv(txn(TxnType.EXPENSE, 100, "Cafe, Colombo", "said \"hi\"\nthen left"))[1]
        assertEquals("2026-12-15,18:42,EXPENSE,-1.00,BOC Main,Food,\"Cafe, Colombo\",\"said \"\"hi\"\"\nthen left\",CONFIRMED,SMS,", line)
    }

    @Test fun formulaTextIsNeutralised() {
        val line = csv(txn(TxnType.EXPENSE, 100, "=HYPERLINK(\"x\")", "@SUM(1)"))[1]
        assertEquals("2026-12-15,18:42,EXPENSE,-1.00,BOC Main,Food,\"'=HYPERLINK(\"\"x\"\")\",'@SUM(1),CONFIRMED,SMS,", line)
    }

    @Test fun anUnansweredRepeatIsMarked() {
        val line = csv(txn(TxnType.EXPENSE, 100).copy(status = TxnStatus.PENDING, possibleDuplicateOf = 7))[1]
        assertEquals("2026-12-15,18:42,EXPENSE,-1.00,BOC Main,Food,,,PENDING,SMS,yes", line)
    }
}
