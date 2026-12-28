package com.balanz.core.domain

import kotlin.math.roundToLong

enum class PaceLevel { ON_TRACK, SLIGHTLY_AHEAD, AHEAD }

// running spend up to today against a reference for the whole cycle, either the budget pace or last cycle
data class SpendPace(
    val line: List<Float>,
    val reference: List<Float>,
    val byBudget: Boolean,
) {
    private val referenceToday: Float? =
        if (line.isEmpty() || reference.isEmpty()) null else reference[line.lastIndex.coerceAtMost(reference.lastIndex)].takeIf { it > 0f }

    // floats lose the last cents of large sums
    val diffCents: Long? = referenceToday?.let { ((line.last() - it) / 100).roundToLong() * 100 }

    val level: PaceLevel? = referenceToday?.let { r ->
        val ratio = line.last() / r
        when {
            ratio <= 1f -> PaceLevel.ON_TRACK
            ratio <= SLIGHT -> PaceLevel.SLIGHTLY_AHEAD
            else -> PaceLevel.AHEAD
        }
    }

    companion object {
        const val SLIGHT = 1.10f

        fun budgetLine(totalCents: Long, cycleDays: Int): List<Float> = List(cycleDays) { totalCents.toFloat() * (it + 1) / cycleDays }
    }
}
