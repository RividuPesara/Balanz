package com.balanz.core.model

data class Goal(
    val id: Long = 0,
    val name: String,
    val targetCents: Long,
    val manualCents: Long = 0,
    val createdAt: Long = 0,
    val isArchived: Boolean = false,
)

data class GoalProgress(val goal: Goal, val sentCents: Long) {
    val savedCents: Long get() = goal.manualCents + sentCents
    val ratio: Double get() = if (goal.targetCents <= 0) 0.0 else (savedCents.toDouble() / goal.targetCents).coerceIn(0.0, 1.0)
    val reached: Boolean get() = savedCents >= goal.targetCents
}

data class Tag(val id: Long = 0, val name: String)
