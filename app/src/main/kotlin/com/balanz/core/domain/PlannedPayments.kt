package com.balanz.core.domain

import com.balanz.core.model.PlannedPayment
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

object PlannedPayments {
    private const val MONTHS_AHEAD = 4
    private const val MIN_NAME = 3
    private const val GUESS = 2
    // a raised rent is still the rent when nothing else says what it was
    private const val RAISED = 0.3
    private val NOT_NAME = Regex("""[^\p{L}\p{N}]+""")

    // how many days around the due day a payment still counts for it, a card bill is often paid soon after the statement
    private data class Reach(val early: Long, val late: Long)

    private fun reach(p: PlannedPayment) = if (p.cardAccountId != null) Reach(20, 8) else Reach(14, 14)

    private data class Claim(val plan: PlannedPayment, val due: LocalDate, val txn: Transaction, val rank: Int, val days: Long)

    fun find(planned: List<PlannedPayment>, spent: List<Transaction>, settled: List<Transaction>, cards: Map<Long, String>, today: LocalDate, zone: ZoneId): List<UpcomingPayment> {
        val plans = planned.filter { it.cardAccountId == null || it.cardAccountId in cards }
        val dues = plans.associateWith { dues(it, today, zone) }
        val fitting = plans.associateWith { p ->
            if (p.cardAccountId != null) cardPayments(p.cardAccountId, settled, cards.keys).map { it to 0 } else spent.mapNotNull { t -> rank(p, t)?.let { t to it } }
        }
        val claims = plans.flatMap { p ->
            fitting.getValue(p).flatMap { (t, rank) ->
                val day = day(t, zone)
                dues.getValue(p).filter { due -> day in due.minusDays(reach(p).early)..due.plusDays(reach(p).late) }.map { Claim(p, it, t, rank, abs(ChronoUnit.DAYS.between(it, day))) }
            }
        }.sortedWith(compareBy({ it.rank }, { it.days }))
        // one payment settles one bill, two bills of the same amount need two
        val used = mutableSetOf<Long>()
        val paid = mutableSetOf<Pair<Long, LocalDate>>()
        val guessed = mutableMapOf<Long, Set<Long>>()
        claims.forEach { c ->
            if (c.txn.id !in used && (c.plan.id to c.due) !in paid) {
                used += c.txn.id
                paid += c.plan.id to c.due
                if (c.rank == GUESS) guessed[c.plan.id] = guessed[c.plan.id].orEmpty() + c.txn.id
            }
        }
        return plans.map { p ->
            // the month counts and not the day, which can be moved after it was paid
            val open = dues.getValue(p).filter { p.paidThrough == null || YearMonth.from(it) > YearMonth.from(p.paidThrough) }
            val past = fitting.getValue(p).filter { (t, rank) -> rank < GUESS || t.id in guessed[p.id].orEmpty() }.map { it.first }.sortedByDescending { it.occurredAt }
            val due = open.firstOrNull { (p.id to it) !in paid } ?: open.lastOrNull() ?: p.paidThrough!!.plusMonths(1)
            UpcomingPayment(
                key = "plan:${p.id}",
                name = p.name,
                categoryId = p.categoryId,
                accountId = p.cardAccountId,
                amountCents = p.amountCents ?: past.firstOrNull()?.amountCents ?: 0,
                varies = p.amountCents == null,
                due = due,
                past = past,
                plan = p,
                isCard = p.cardAccountId != null,
                paidThrough = dues.getValue(p).filter { it < due && (p.id to it) in paid }.maxOrNull(),
            )
        }
    }

    // a payment after this day is for the next due day
    fun lastDay(p: PlannedPayment, due: LocalDate): LocalDate = due.plusDays(reach(p).late)

    // the same bill found from the messages is listed once, as the user wrote it
    fun covers(planned: UpcomingPayment, found: UpcomingPayment): Boolean {
        val plan = planned.plan ?: return false
        if (plan.cardAccountId != null) return found.isCard && found.accountId == plan.cardAccountId
        if (found.isCard) return false
        val apart = abs(plan.dayOfMonth - found.due.dayOfMonth)
        return rank(plan, found.past.first()) != null && minOf(apart, 31 - apart) <= UpcomingPayments.NEAR_DAYS
    }

    // some cards send nothing when they are paid, then with one card a payment that names a card bill can only be for it
    fun cardPayments(card: Long, settled: List<Transaction>, cards: Set<Long>): List<Transaction> {
        val received = settled.filter { it.accountId == card && it.amountCents > 0 && (it.type == TxnType.INCOME || it.type == TxnType.TRANSFER_IN) }
        if (received.isNotEmpty() || cards.size > 1) return received
        return settled.filter { it.type == TxnType.TRANSFER_OUT && it.accountId !in cards && CardBills.isNamed(it) }
    }

    private fun day(t: Transaction, zone: ZoneId): LocalDate = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()

    private fun dues(p: PlannedPayment, today: LocalDate, zone: ZoneId): List<LocalDate> {
        val added = Instant.ofEpochMilli(p.createdAt).atZone(zone).toLocalDate()
        val from = maxOf(today.minusDays(reach(p).late), added)
        return generateSequence(YearMonth.from(from)) { it.plusMonths(1) }.map { it.atDay(minOf(p.dayOfMonth, it.lengthOfMonth())) }.filter { it >= from }.take(MONTHS_AHEAD).toList()
    }

    private fun rank(p: PlannedPayment, t: Transaction): Int? {
        val amount = p.amountCents ?: return null
        fun within(share: Double) = abs(t.amountCents - amount) <= amount * share
        val unnamed = t.merchant.isNullOrBlank()
        return when {
            !unnamed && sameName(p.name, t.merchant!!) && t.amountCents in amount / 2..amount * 2 -> 0
            t.categoryId != null && t.categoryId == p.categoryId && within(if (unnamed) RAISED else RecurringFinder.TOLERANCE) -> 1
            // nothing but the amount to go by, a near one would hide a bill that is still due
            t.categoryId == null && unnamed && t.amountCents == amount -> GUESS
            else -> null
        }
    }

    private fun sameName(a: String, b: String): Boolean {
        val (short, long) = listOf(a, b).map { it.lowercase().replace(NOT_NAME, "") }.sortedBy { it.length }
        return short.length >= MIN_NAME && short in long
    }
}
