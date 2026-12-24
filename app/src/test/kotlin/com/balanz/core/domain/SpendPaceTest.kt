package com.balanz.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpendPaceTest {

    private fun pace(today: Float, reference: Float, days: Int = 10) = SpendPace(List(days) { today }, List(30) { reference }, true)

    @Test fun underOrAtTheReferenceIsOnTrack() {
        assertEquals(PaceLevel.ON_TRACK, pace(900f, 1_000f).level)
        assertEquals(PaceLevel.ON_TRACK, pace(1_000f, 1_000f).level)
    }

    @Test fun upToATenthOverIsSlightlyAheadAndMoreIsAhead() {
        assertEquals(PaceLevel.SLIGHTLY_AHEAD, pace(1_100f, 1_000f).level)
        assertEquals(PaceLevel.AHEAD, pace(1_101f, 1_000f).level)
    }

    @Test fun nothingToCompareWithGivesNoLevel() {
        assertNull(pace(500f, 0f).level)
        assertNull(SpendPace(listOf(500f), emptyList(), false).diffCents)
    }

    @Test fun budgetLineRisesEvenlyToTheTotal() {
        val line = SpendPace.budgetLine(30_000_00, 30)
        assertEquals(1_000_00f, line.first())
        assertEquals(30_000_00f, line.last())
    }

    @Test fun theDifferenceIsInWholeRupees() {
        assertEquals(457_00L, SpendPace(listOf(423_456_78f), listOf(423_000_00f), false).diffCents)
    }
}
