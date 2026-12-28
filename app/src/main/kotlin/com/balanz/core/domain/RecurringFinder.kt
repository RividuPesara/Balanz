package com.balanz.core.domain

import com.balanz.core.common.formatMoney
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.RuleField
import com.balanz.core.model.RuleOp
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

data class RecurringGroup(val accountId: Long, val type: TxnType, val txns: List<Transaction>) {
    val latestCents: Long get() = txns.maxBy { it.occurredAt }.amountCents
    val minCents: Long get() = txns.minOf { it.amountCents }
    val maxCents: Long get() = txns.maxOf { it.amountCents }

    // groups never overlap in amount, so the smallest is unique and a rise in rent keeps the same key
    val key: String get() = "$accountId:$type:$minCents"
}

object RecurringFinder {
    const val MIN_PAYMENTS = 3
    const val TOLERANCE = 0.05
    private const val DAY = 24 * 60 * 60 * 1000L
    private val MONTHLY_GAP = 25L * DAY..35L * DAY
    private const val MONTH = 30.44 * DAY
    private const val SLACK = 5L * DAY
    private const val STEADY = 2.0 / 3
    private const val RISE = 0.3
    private const val LONGEST = 31
    // a weekend moves a payment by a few days
    private const val DAYS_AROUND = 3
    // days spread over most of a month say nothing about it
    private const val MOST_DAYS = 20

    // long enough to miss one month
    private const val STOPPED_AFTER = 66L * DAY

    // about the same amount about once a month from the same account
    fun find(txns: List<Transaction>, now: Long = txns.maxOfOrNull { it.occurredAt } ?: 0): List<RecurringGroup> =
        txns.filter { it.accountId != null && it.amountCents > 0 && (it.type == TxnType.EXPENSE || it.type == TxnType.INCOME) }
            .groupBy { it.accountId!! to it.type }
            .flatMap { (key, list) -> clusters(list).filter { isMonthly(it) && now - it.maxOf { t -> t.occurredAt } <= STOPPED_AFTER }.map { RecurringGroup(key.first, key.second, it.sortedBy { t -> t.occurredAt }) } }
            .sortedByDescending { it.latestCents }

    // the range is widened by the same tolerance so next month's small change still matches
    // the amount alone also fits any other payment that size, so the shop or the time of the month has to fit too
    fun ruleFor(group: RecurringGroup, categoryId: Long, zone: ZoneId = ZoneId.systemDefault()) = CategoryRule(
        name = "About LKR ${formatMoney(group.latestCents, alwaysShowCents = false)} every month",
        categoryId = categoryId,
        conditions = listOfNotNull(
            RuleCondition(RuleField.AMOUNT, RuleOp.BETWEEN, number = (group.minCents * (1 - TOLERANCE)).toLong(), number2 = (group.maxCents * (1 + TOLERANCE)).toLong()),
            RuleCondition(RuleField.ACCOUNT, RuleOp.IS, number = group.accountId),
            shop(group)?.let { RuleCondition(RuleField.SHOP, RuleOp.CONTAINS, text = it) } ?: days(group, zone)?.let { (from, to) -> RuleCondition(RuleField.DAY_OF_MONTH, RuleOp.BETWEEN, number = from, number2 = to) },
        ),
    )

    private fun shop(group: RecurringGroup): String? =
        group.txns.map { it.merchant?.trim().orEmpty() }.distinctBy { it.lowercase() }.singleOrNull()?.takeIf { it.length >= CategoryRuleMatcher.MIN_TEXT_CHARS }

    // from the first to the last day it came on, going round the end of the month when it falls there
    private fun days(group: RecurringGroup, zone: ZoneId): Pair<Long, Long>? {
        val days = group.txns.map { Instant.ofEpochMilli(it.occurredAt).atZone(zone).dayOfMonth }.distinct().sorted()
        val (first, quiet) = days.indices.map { i -> days[(i + 1) % days.size] to (days[(i + 1) % days.size] - days[i] - 1 + LONGEST) % LONGEST }.maxBy { it.second }
        if (LONGEST - quiet + 2 * DAYS_AROUND > MOST_DAYS) return null
        val last = first + LONGEST - quiet - 1
        return dayOfMonth(first - DAYS_AROUND) to dayOfMonth(last + DAYS_AROUND)
    }

    private fun dayOfMonth(day: Int): Long = ((day - 1 + LONGEST) % LONGEST + 1).toLong()

    fun clusters(txns: List<Transaction>): List<List<Transaction>> {
        val out = mutableListOf<MutableList<Transaction>>()
        txns.sortedBy { it.amountCents }.forEach { t ->
            val last = out.lastOrNull()
            if (last != null && t.amountCents <= last.first().amountCents * (1 + TOLERANCE)) last += t else out += mutableListOf(t)
        }
        return out
    }

    // a rent that went up lands in the next cluster, but it is the same payment going on a month later
    fun series(txns: List<Transaction>): List<List<Transaction>> {
        val out = mutableListOf<MutableList<Transaction>>()
        clusters(txns).map { c -> c.sortedBy { it.occurredAt } }.sortedBy { it.first().occurredAt }.forEach { next ->
            val before = out.filter { s ->
                next.first().occurredAt - s.last().occurredAt in MONTHLY_GAP && abs(next.first().amountCents - s.last().amountCents) <= s.last().amountCents * RISE
            }.minByOrNull { abs(next.first().amountCents - it.last().amountCents) }
            if (before != null) before += next else out += next.toMutableList()
        }
        return out
    }

    // the median gap so one late or skipped month does not hide the pattern
    fun isMonthly(txns: List<Transaction>): Boolean {
        if (txns.size < MIN_PAYMENTS) return false
        val gaps = txns.map { it.occurredAt }.sorted().zipWithNext { a, b -> b - a }.sorted()
        return gaps[gaps.size / 2] in MONTHLY_GAP && gaps.count(::isWholeMonths) >= gaps.size * STEADY
    }

    // everyday shopping can have a monthly median by chance, but its gaps land anywhere
    private fun isWholeMonths(gap: Long): Boolean {
        val months = (gap / MONTH).roundToInt()
        return months >= 1 && abs(gap - months * MONTH) <= SLACK + DAY / 2
    }
}
