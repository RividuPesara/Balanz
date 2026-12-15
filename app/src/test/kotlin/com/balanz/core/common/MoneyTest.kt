package com.balanz.core.common

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class MoneyTest {

    @Test fun wholeAmountsDropCents() {
        assertEquals("LKR 130,000", formatLkr(13_000_000))
        assertEquals("LKR 0", formatLkr(0))
    }

    @Test fun centsShownWhenPresent() {
        assertEquals("LKR 216.48", formatLkr(21648))
        assertEquals("LKR 1,250.50", formatLkr(125050))
        assertEquals("6,500.00", formatMoney(650000, alwaysShowCents = true))
    }

    // german locale uses a comma for decimals, the format must not follow it
    @Test fun ignoresPhoneLocale() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("LKR 1,250.50", formatLkr(125050))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun negativeAmounts() {
        assertEquals("-2.55", formatMoney(-255))
    }
}
