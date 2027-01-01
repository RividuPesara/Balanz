package com.balanz.core.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PotsTest {

    @Test fun aPaymentTakesWhatItCostsFromThePot() {
        assertEquals(45_000_00L, Pots.used(listOf(1L to 30_000_00L, 2L to 20_000_00L), listOf(3L to 45_000_00L)))
    }

    @Test fun aPaymentBiggerThanThePotTakesOnlyWhatIsThere() {
        assertEquals(20_000_00L, Pots.used(listOf(1L to 20_000_00L), listOf(2L to 45_000_00L)))
    }

    @Test fun moneyPutInAfterAPaymentIsKeptForTheNextOne() {
        val added = listOf(1L to 45_000_00L, 5L to 10_000_00L)
        assertEquals(45_000_00L, Pots.used(added, listOf(3L to 45_000_00L)))
        assertEquals(55_000_00L, Pots.used(added, listOf(3L to 45_000_00L, 9L to 45_000_00L)))
    }

    @Test fun takingOutLeavesLessForThePayment() {
        assertEquals(25_000_00L, Pots.used(listOf(1L to 30_000_00L, 2L to -5_000_00L), listOf(3L to 45_000_00L)))
    }
}
