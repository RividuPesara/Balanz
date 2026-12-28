package com.balanz.core.data

import android.content.Context
import android.net.Uri
import com.balanz.core.common.IoDispatcher
import com.balanz.core.common.openForReplace
import com.balanz.core.model.Transaction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

class CsvExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val transactions: TransactionRepo,
    private val accounts: AccountRepo,
    private val categories: CategoryRepo,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun export(target: Uri): Int = withContext(io) {
        val txns = transactions.all()
        val accountNames = accounts.observeAll().first().associate { it.id to it.name }
        val categoryNames = categories.observeAll().first().associate { it.id to it.name }
        val out = context.openForReplace(target)
        out.bufferedWriter().use { it.write(toCsv(txns, accountNames, categoryNames, ZoneId.systemDefault())) }
        txns.size
    }

    companion object {
        private val HEADER = listOf("Date", "Time", "Type", "Amount", "Account", "Category", "Merchant", "Note", "Status", "Source", "Possible repeat")
        private val DATE = DateTimeFormatter.ISO_LOCAL_DATE
        private val TIME = DateTimeFormatter.ofPattern("HH:mm")

        fun toCsv(txns: List<Transaction>, accountNames: Map<Long, String>, categoryNames: Map<Long, String>, zone: ZoneId): String {
            val rows = txns.map { t ->
                val at = Instant.ofEpochMilli(t.occurredAt).atZone(zone)
                val signed = if (t.type.isOutflow) -t.amountCents else t.amountCents
                listOf(
                    at.format(DATE),
                    at.format(TIME),
                    t.type.name,
                    BigDecimal.valueOf(signed, 2).toPlainString(),
                    text(t.accountId?.let(accountNames::get)),
                    text(t.categoryId?.let(categoryNames::get)),
                    text(t.merchant),
                    text(t.note),
                    t.status.name,
                    t.source.name,
                    // the totals leave these out until the user answers, so a sum over the file can too
                    if (t.isUnansweredRepeat) "yes" else "",
                )
            }
            return (listOf(HEADER) + rows).joinToString("\r\n", postfix = "\r\n") { row -> row.joinToString(",") { quote(it) } }
        }

        // merchant names come from sms so a leading formula character is neutralised before a spreadsheet can run it
        private fun text(value: String?): String {
            val v = value.orEmpty()
            return if (v.isNotEmpty() && v[0] in "=+-@\t\r") "'$v" else v
        }

        private fun quote(field: String): String =
            if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + field.replace("\"", "\"\"") + "\"" else field
    }
}
