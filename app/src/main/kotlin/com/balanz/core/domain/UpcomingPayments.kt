package com.balanz.core.domain

import com.balanz.core.model.Category
import com.balanz.core.model.PlannedPayment
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToLong

data class UpcomingPayment(
    val key: String,
    val name: String?,
    val categoryId: Long?,
    val accountId: Long?,
    val amountCents: Long,
    // a power bill is a new amount every month, so the last one is only a guess
    val varies: Boolean,
    val due: LocalDate,
    val past: List<Transaction>,
    // set when the user added it by hand
    val plan: PlannedPayment? = null,
    val isCard: Boolean = false,
    // the last due day a payment was found for
    val paidThrough: LocalDate? = null,
)

object UpcomingPayments {
    private const val MONTH_DAYS = 30.44
    private const val RECENT = 6
    private const val LATE_DAYS = 14L
    const val NEAR_DAYS = 10L
    private const val STOPPED_AFTER_DAYS = 66L
    // among this many other payments some land a month apart by chance
    private const val MOST_PER_REPEAT = 3

    fun find(txns: List<Transaction>, categories: List<Category>, today: LocalDate, zone: ZoneId): List<UpcomingPayment> {
        val fixed = categories.filter { it.isFixed }.map { it.id }.toSet()
        val paid = txns.filter { it.type == TxnType.EXPENSE && it.amountCents > 0 }
        val byShop = paid.filter { !it.merchant.isNullOrBlank() }
            .groupBy { it.accountId to it.merchant!!.trim().lowercase() }.values
            .flatMap { repeats(it, sameBill = true) }
        val taken = byShop.flatten().map { it.id }.toSet()
        val byCategory = paid.filter { it.id !in taken && (it.merchant.isNullOrBlank() || it.categoryId in fixed) }
            .groupBy { it.accountId to it.categoryId }
            .flatMap { (key, list) -> repeats(list, sameBill = key.second in fixed) }
        val waiting = (paid - byShop.flatten().toSet() - byCategory.flatten().toSet()).filter { it.categoryId == null && it.merchant.isNullOrBlank() }.toMutableList()
        val current = byCategory.map { s -> latest(s, waiting, zone)?.let { waiting -= it; s + it } ?: s }
        return (byShop + current).mapNotNull { next(it, today, zone) }.sortedWith(compareBy({ it.due }, { -it.amountCents }))
    }

    // an estimate from earlier payments, the bank's own due day can be a little later
    fun cardBills(settled: List<Transaction>, cards: Map<Long, String>, today: LocalDate, zone: ZoneId): List<UpcomingPayment> = cards.flatMap { (id, card) ->
        repeats(PlannedPayments.cardPayments(id, settled, cards.keys), sameBill = true).mapNotNull { next(it, today, zone) }
            .map { it.copy(name = "$card bill", accountId = id, categoryId = null, isCard = true) }
    }

    private fun payer(t: Transaction) = "${t.accountId}:${t.merchant?.trim().orEmpty().lowercase()}"

    // an answer is kept with the amount it was given for, which stays in the history however much is imported or filed later
    fun isSame(key: String, p: UpcomingPayment): Boolean {
        val cents = key.substringAfterLast(':').toLongOrNull() ?: return false
        return p.past.any { payer(it) == key.substringBeforeLast(':') && abs(it.amountCents - cents) <= cents * RecurringFinder.TOLERANCE }
    }

    private fun repeats(group: List<Transaction>, sameBill: Boolean): List<List<Transaction>> {
        val sorted = group.sortedBy { it.occurredAt }
        if (sameBill && RecurringFinder.isMonthly(sorted)) return listOf(sorted)
        return RecurringFinder.series(sorted).filter { s ->
            RecurringFinder.isMonthly(s) && sorted.count { it.occurredAt in s.first().occurredAt..s.last().occurredAt } <= s.size * MOST_PER_REPEAT
        }
    }

    // a bill just paid has no category until it is filed, but it is paid all the same
    private fun latest(series: List<Transaction>, waiting: List<Transaction>, zone: ZoneId): Transaction? {
        val recent = series.takeLast(RECENT)
        val due = expected(series, zone)
        val amounts = (recent.minOf { it.amountCents } * (1 - RecurringFinder.TOLERANCE)).toLong()..(recent.maxOf { it.amountCents } * (1 + RecurringFinder.TOLERANCE)).toLong()
        return waiting.filter { it.accountId == series.last().accountId && it.amountCents in amounts }
            .map { it to abs(day(it, zone).toEpochDay() - due.toEpochDay()) }
            .filter { it.second <= NEAR_DAYS }.minByOrNull { it.second }?.first
    }

    private fun day(t: Transaction, zone: ZoneId): LocalDate = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()

    // every past payment points at a day, the middle one is not moved by a single late month
    private fun expected(series: List<Transaction>, zone: ZoneId): LocalDate {
        val last = day(series.last(), zone).toEpochDay()
        val days = series.takeLast(RECENT).map { t -> day(t, zone).let { it.plusMonths(((last - it.toEpochDay()) / MONTH_DAYS).roundToLong() + 1) } }.sorted()
        return days[days.size / 2]
    }

    private fun next(series: List<Transaction>, today: LocalDate, zone: ZoneId): UpcomingPayment? {
        val last = series.last()
        if (day(last, zone).plusDays(STOPPED_AFTER_DAYS) < today) return null
        val recent = series.takeLast(RECENT)
        var due = expected(series, zone)
        // a month that was skipped is given up on after a while
        while (due.plusDays(LATE_DAYS) < today) due = due.plusMonths(1)
        val amounts = recent.takeLast(3).map { it.amountCents }
        return UpcomingPayment(
            key = "${payer(last)}:${last.amountCents}",
            name = last.merchant?.trim()?.takeIf { it.isNotEmpty() },
            categoryId = series.lastOrNull { it.categoryId != null }?.categoryId,
            accountId = last.accountId,
            amountCents = last.amountCents,
            varies = amounts.max() > amounts.min() * (1 + RecurringFinder.TOLERANCE),
            due = due,
            past = series.reversed(),
        )
    }
}

data class ReminderPlan(val post: List<UpcomingPayment>, val sent: Set<String>)

object PaymentReminderPlanner {
    // today is still in time, the daily check can come late
    fun plan(upcoming: List<UpcomingPayment>, today: LocalDate, sent: Set<String>): ReminderPlan {
        val near = upcoming.filter { it.due == today || it.due == today.plusDays(1) }
        val post = near.filter { p -> sent.none { isFor(it, p) } }
        return ReminderPlan(post, sent.filter { day(it)?.let { due -> due.plusDays(UpcomingPayments.NEAR_DAYS) >= today } == true }.toSet() + post.map(::key))
    }

    private fun day(sent: String): LocalDate? = runCatching { LocalDate.parse(sent.substringAfterLast('/')) }.getOrNull()

    // the due day can shift a little when older messages come in
    private fun isFor(sent: String, p: UpcomingPayment): Boolean =
        sent.substringBeforeLast('/').let { if (p.plan != null) it == p.key else UpcomingPayments.isSame(it, p) } && day(sent)?.let { abs(it.toEpochDay() - p.due.toEpochDay()) <= UpcomingPayments.NEAR_DAYS } == true

    private fun key(p: UpcomingPayment) = "${p.key}/${p.due}"
}
