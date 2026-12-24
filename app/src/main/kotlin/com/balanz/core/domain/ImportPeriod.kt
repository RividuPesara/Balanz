package com.balanz.core.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class ImportPeriod(val label: String, val months: Long?) {
    TODAY("From today", null),
    CYCLE("This month", null),
    MONTH("1 month", 1),
    THREE_MONTHS("3 months", 3),
    SIX_MONTHS("6 months", 6),
    YEAR("1 year", 12),
    ALL("Everything", null),
    DATE("Pick a date", null);

    val reachesOlder: Boolean get() = this != TODAY && this != CYCLE

    // null means no lower limit, a picked date counts from the start of that day
    fun since(now: Long, cycleStartDay: Int, zone: ZoneId, from: LocalDate? = null): Long? = when (this) {
        ALL -> null
        DATE -> from?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
        TODAY -> Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        CYCLE -> CycleCalculator(cycleStartDay, zone).cycleAt(now).startMillis(zone)
        else -> Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusMonths(requireNotNull(months)).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    companion object {
        val DEFAULT = THREE_MONTHS
    }
}
