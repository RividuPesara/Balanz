package com.balanz.core.domain

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class Cycle(val start: LocalDate, val endExclusive: LocalDate) {
    fun startMillis(zone: ZoneId): Long = start.atStartOfDay(zone).toInstant().toEpochMilli()
    fun endMillis(zone: ZoneId): Long = endExclusive.atStartOfDay(zone).toInstant().toEpochMilli()

    // the first import often starts in the middle of a month, which is no month to compare with
    fun isWhole(earliest: Long?, zone: ZoneId): Boolean = earliest != null && earliest < settledMillis(zone)

    fun settledMillis(zone: ZoneId): Long = start.plusDays(SETTLING_DAYS).atStartOfDay(zone).toInstant().toEpochMilli()

    private companion object {
        const val SETTLING_DAYS = 5L
    }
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

    // the same cycle comes again on each new day so days left never goes stale
    fun cycles(now: () -> Long): Flow<Cycle> = flow {
        while (true) {
            val today = Instant.ofEpochMilli(now()).atZone(zone).toLocalDate()
            emit(today)
            // delay stands still while the phone sleeps so the clock is checked again well before the end
            delay((today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - now()).coerceIn(1_000, RECHECK_MILLIS))
        }
    }.distinctUntilChanged().map(::cycleContaining)

    // a 31st start lands on the last day of shorter months
    private fun startIn(month: YearMonth): LocalDate = month.atDay(minOf(startDay, month.lengthOfMonth()))

    private companion object {
        const val RECHECK_MILLIS = 15 * 60 * 1000L
    }
}
