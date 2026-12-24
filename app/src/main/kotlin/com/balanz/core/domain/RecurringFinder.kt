package com.balanz.core.domain

import com.balanz.core.common.formatMoney
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.RuleField
import com.balanz.core.model.RuleOp
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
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

    // long enough to miss one month
    private const val STOPPED_AFTER = 66L * DAY

    // about the same amount about once a month from the same account
    fun find(txns: List<Transaction>, now: Long = txns.maxOfOrNull { it.occurredAt } ?: 0): List<RecurringGroup> =
        txns.filter { it.accountId != null && it.amountCents > 0 && (it.type == TxnType.EXPENSE || it.type == TxnType.INCOME) }
            .groupBy { it.accountId!! to it.type }
            .flatMap { (key, list) -> clusters(list).filter { isMonthly(it) && now - it.maxOf { t -> t.occurredAt } <= STOPPED_AFTER }.map { RecurringGroup(key.first, key.second, it.sortedBy { t -> t.occurredAt }) } }
            .sortedByDescending { it.latestCents }

    // the range is widened by the same tolerance so next month's small change still matches
    fun ruleFor(group: RecurringGroup, categoryId: Long) = CategoryRule(
        name = "About LKR ${formatMoney(group.latestCents, alwaysShowCents = false)} every month",
        categoryId = categoryId,
        conditions = listOf(
            RuleCondition(RuleField.AMOUNT, RuleOp.BETWEEN, number = (group.minCents * (1 - TOLERANCE)).toLong(), number2 = (group.maxCents * (1 + TOLERANCE)).toLong()),
            RuleCondition(RuleField.ACCOUNT, RuleOp.IS, number = group.accountId),
        ),
    )

    fun clusters(txns: List<Transaction>): List<List<Transaction>> {
        val out = mutableListOf<MutableList<Transaction>>()
        txns.sortedBy { it.amountCents }.forEach { t ->
            val last = out.lastOrNull()
            if (last != null && t.amountCents <= last.first().amountCents * (1 + TOLERANCE)) last += t else out += mutableListOf(t)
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
