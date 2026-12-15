package com.balanz.core.domain

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class Cycle(val start: LocalDate, val endExclusive: LocalDate) {
    fun startMillis(zone: ZoneId): Long = start.atStartOfDay(zone).toInstant().toEpochMilli()
    fun endMillis(zone: ZoneId): Long = endExclusive.atStartOfDay(zone).toInstant().toEpochMilli()
}

class CycleCalculator(private val startDay: Int, private val zone: ZoneId = ZoneId.systemDefault()) {

    init {
        require(startDay in 1..31) { "cycle start day must be 1 to 31" }
    }

    fun cycleAt(millis: Long): Cycle = cycleContaining(Instant.ofEpochMilli(millis).atZone(zone).toLocalDate())

    fun cycleContaining(date: LocalDate): Cycle {
        val month = YearMonth.from(date)
        val start = if (date >= startIn(month)) startIn(month) else startIn(month.minusMonths(1))
        return Cycle(start, startIn(YearMonth.from(start).plusMonths(1)))
    }

    fun next(cycle: Cycle): Cycle = cycleContaining(cycle.endExclusive)

    fun previous(cycle: Cycle): Cycle = cycleContaining(cycle.start.minusDays(1))

    // a 31st start lands on the last day of shorter months
    private fun startIn(month: YearMonth): LocalDate = month.atDay(minOf(startDay, month.lengthOfMonth()))
}
