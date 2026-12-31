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
)

data class GoalProgress(val goal: Goal, val sentCents: Long) {
    val savedCents: Long get() = goal.manualCents + sentCents
    val ratio: Double get() = if (goal.targetCents <= 0) 0.0 else (savedCents.toDouble() / goal.targetCents).coerceIn(0.0, 1.0)
    val reached: Boolean get() = savedCents >= goal.targetCents
    val leftCents: Long get() = (goal.targetCents - savedCents).coerceAtLeast(0)

    // null without a date to reach, or when less than a month and a half is left and a monthly amount says nothing
    fun perMonthCents(today: LocalDate): Long? {
        val date = goal.targetDate ?: return null
        val months = (ChronoUnit.DAYS.between(today, date) / 30.44).roundToLong()
        return if (reached || months < 2) null else (leftCents + months - 1) / months
    }
}

data class Tag(val id: Long = 0, val name: String)
