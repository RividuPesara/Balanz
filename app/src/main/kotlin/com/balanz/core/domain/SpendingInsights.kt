package com.balanz.core.domain

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

data class SpendGroup(val label: String, val cents: Long)

data class SpendingInsights(
    val byWeekday: List<Long> = List(7) { 0L },
    val byAccount: List<SpendGroup> = emptyList(),
    val byShop: List<SpendGroup> = emptyList(),
) {
    val busiestDay: DayOfWeek? get() = byWeekday.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }?.let { DayOfWeek.of(it.index + 1) }

    companion object {
        const val NO_SHOP = "No shop in the SMS"
        const val NO_ACCOUNT = "No account"

        fun of(txns: List<Transaction>, accountNames: Map<Long, String>, zone: ZoneId): SpendingInsights {
            val spending = txns.filter { it.type == TxnType.EXPENSE && it.amountCents > 0 }
            val weekday = LongArray(7)
            spending.forEach { weekday[Instant.ofEpochMilli(it.occurredAt).atZone(zone).dayOfWeek.value - 1] += it.amountCents }
            return SpendingInsights(
                byWeekday = weekday.toList(),
                byAccount = ranked(spending) { t -> t.accountId?.let(accountNames::get) ?: NO_ACCOUNT },
                // banks spell the same shop with different spacing and case
                byShop = ranked(spending) { t -> t.merchant?.trim()?.replace(Regex("""\s+"""), " ")?.uppercase()?.takeIf { it.isNotEmpty() } ?: NO_SHOP },
            )
        }

        private fun ranked(txns: List<Transaction>, key: (Transaction) -> String): List<SpendGroup> =
            txns.groupBy(key).map { (k, list) -> SpendGroup(k, list.sumOf { it.amountCents }) }.sortedByDescending { it.cents }
    }
}
