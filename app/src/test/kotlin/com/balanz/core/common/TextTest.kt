package com.balanz.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class TextTest {

    @Test fun toCentsHandlesCommasAndDecimals() {
        assertEquals(650000L, "6,500.00".toCents())
        assertEquals(21648L, "216.48".toCents())
        assertEquals(150L, "1.5".toCents())
        assertEquals(1500000L, "15,000".toCents())
    }

    @Test fun normalizeCollapsesWhitespace() {
        assertEquals("a b c", normalize("  a\n\tb   c "))
    }
}
