package com.balanz.core.domain

import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CycleCalculatorTest {

    private val colombo = ZoneId.of("Asia/Colombo")
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    @Test fun firstOfMonth() {
        val c = CycleCalculator(1, colombo).cycleContaining(d(2026, 12, 15))
        assertEquals(Cycle(d(2026, 12, 1), d(2027, 1, 1)), c)
    }

    @Test fun paydayBeforeAndAfter() {
        val calc = CycleCalculator(25, colombo)
        assertEquals(Cycle(d(2026, 11, 25), d(2026, 12, 25)), calc.cycleContaining(d(2026, 12, 15)))
        assertEquals(Cycle(d(2026, 12, 25), d(2027, 1, 25)), calc.cycleContaining(d(2026, 12, 25)))
    }

    @Test fun day31ClampsInFebruary() {
        val calc = CycleCalculator(31, colombo)
        assertEquals(Cycle(d(2027, 1, 31), d(2027, 2, 28)), calc.cycleContaining(d(2027, 2, 10)))
        assertEquals(Cycle(d(2027, 2, 28), d(2027, 3, 31)), calc.cycleContaining(d(2027, 3, 1)))
        assertEquals(Cycle(d(2028, 2, 29), d(2028, 3, 31)), calc.cycleContaining(d(2028, 2, 29)))
    }

    @Test fun day30InApril() {
        assertEquals(Cycle(d(2027, 3, 30), d(2027, 4, 30)), CycleCalculator(30, colombo).cycleContaining(d(2027, 4, 29)))
    }

    @Test fun nextAndPreviousChain() {
        val calc = CycleCalculator(31, colombo)
        val jan = calc.cycleContaining(d(2027, 1, 31))
        val feb = calc.next(jan)
        assertEquals(d(2027, 2, 28), feb.start)
        assertEquals(jan, calc.previous(feb))
    }

    @Test fun millisUseTheZone() {
        val calc = CycleCalculator(1, colombo)
        val justAfterMidnight = d(2027, 1, 1).atStartOfDay(colombo).toInstant().toEpochMilli() + 1
        val c = calc.cycleAt(justAfterMidnight)
        assertEquals(d(2027, 1, 1), c.start)
        assertEquals(justAfterMidnight - 1, c.startMillis(colombo))
    }

    @Test fun invalidDayRejected() {
        assertThrows(IllegalArgumentException::class.java) { CycleCalculator(0) }
        assertThrows(IllegalArgumentException::class.java) { CycleCalculator(32) }
    }

    @Test fun aNewCycleIsEmittedWhenTheOldOneEnds() = runTest {
        val utc = java.time.ZoneId.of("UTC")
        val begin = java.time.Instant.parse("2026-01-31T20:00:00Z").toEpochMilli()
        val seen = kotlinx.coroutines.withTimeoutOrNull(24 * 3_600_000L) {
            CycleCalculator(1, utc).cycles { begin + testScheduler.currentTime }.take(2).toList()
        }
        assertEquals(listOf("2026-01-01", "2026-02-01"), seen?.map { it.start.toString() })
    }
}
