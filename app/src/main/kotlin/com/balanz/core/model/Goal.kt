package com.balanz.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

data class Goal(
    val id: Long = 0,
    val name: String,
    val targetCents: Long,
    val manualCents: Long = 0,
    val createdAt: Long = 0,
    val isArchived: Boolean = false,
    val targetDate: LocalDate? = null,
    // a pot for an upcoming payment fills up to that payment and is emptied when it is paid
    val plannedPaymentId: Long? = null,
    // a pot of its own that starts again this many months on once its money is used, null when it is for once
    val repeatMonths: Int? = null,
    // payments before the pot was tied to the payment are not taken from it
    val linkedAt: Long? = null,
)

// money put in or taken out of a pot by hand, taking out is negative
data class GoalMove(val id: Long = 0, val goalId: Long, val cents: Long, val at: Long)

data class GoalProgress(
    val goal: Goal,
    val sentCents: Long,
    // put in minus taken out by hand
    val movedCents: Long = 0,
    // what the payment it is for has taken from it
    val usedCents: Long = 0,
    val lastPaidAt: Long? = null,
    // for a pot tied to an upcoming payment, what that payment is and when it is next due
    val paymentName: String? = null,
    val paymentCents: Long? = null,
    val due: LocalDate? = null,
) {
    val savedCents: Long get() = goal.manualCents + sentCents + movedCents - usedCents

    // what is kept inside the accounts, a payment sent to the pot has already left them
    val heldCents: Long get() = (savedCents - sentCents).coerceIn(0, savedCents.coerceAtLeast(0))
    val targetCents: Long get() = paymentCents?.takeIf { it > 0 } ?: goal.targetCents
    val ratio: Double get() = if (targetCents <= 0) 0.0 else (savedCents.toDouble() / targetCents).coerceIn(0.0, 1.0)
    val reached: Boolean get() = savedCents >= targetCents
    val leftCents: Long get() = (targetCents - savedCents).coerceAtLeast(0)
    val date: LocalDate? get() = due ?: goal.targetDate

    // null without a date to reach, or when less than a month and a half is left and a monthly amount says nothing
    fun perMonthCents(today: LocalDate): Long? {
        val date = date ?: return null
        val months = (ChronoUnit.DAYS.between(today, date) / 30.44).roundToLong()
        return if (reached || months < 2) null else (leftCents + months - 1) / months
    }
}

data class Tag(val id: Long = 0, val name: String)
