package com.balanz.core.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NotificationTextTest {

    @Test fun textsMatchThePrd() {
        assertEquals("LKR 216.48 spent from BOC Main. Tap to categorise", NotificationText.expense(21648, "BOC Main").text)
        assertEquals("LKR 216.48 at KEELLS from BOC Main. Tap to categorise", NotificationText.expense(21648, "BOC Main", "KEELLS").text)
        assertEquals("USD 40.00 at NETFLIX. Tap to add the amount in rupees", NotificationText.needsAmount("USD 40.00", "NETFLIX", moneyIn = false).text)
        assertEquals("LKR 130,000 arrived in BOC Main. What was it?", NotificationText.inferredIn(13_000_000, "BOC Main").text)
        assertEquals("New message from Sampath. Teach Balanz to read it?", NotificationText.unmatched("Sampath").text)
    }

    @Test fun missingAccountAsksForIt() {
        assertEquals("LKR 10 spent. Tap to pick the account and category", NotificationText.expense(1000, null).text)
    }

    @Test fun eachKindHasItsOwnChannel() {
        val alerts = listOf(
            NotificationText.expense(1, "a"),
            NotificationText.income(1, "a"),
            NotificationText.inferredIn(1, "a"),
            NotificationText.transfer(1, "a", "b"),
            NotificationText.unmatched("a"),
        )
        assertEquals(alerts.size, alerts.map { it.channel }.toSet().size)
        assertEquals(AlertChannel.entries.size, AlertChannel.entries.map { it.id }.toSet().size)
    }

    // emoji code points sit above the basic plane, none should appear
    @Test fun noEmojis() {
        val all = listOf(
            NotificationText.expense(1, "a"), NotificationText.income(1, null), NotificationText.inferredIn(1, "a"),
            NotificationText.inferredOut(1, "a"), NotificationText.transfer(1, "a", "b"), NotificationText.unmatched("a"),
        ).flatMap { listOf(it.title, it.text) }
        all.forEach { text -> assertFalse(text, text.codePoints().anyMatch { it > 0xFFFF || it in 0x2600..0x27BF }) }
    }
}
