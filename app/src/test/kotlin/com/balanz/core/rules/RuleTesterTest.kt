package com.balanz.core.rules

import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuleTesterTest {

    private val card = SmsRule(
        id = 1, name = "Card", sender = "BOC", priority = 10, direction = Direction.OUT,
        template = "POS/ATM Transaction Rs {amount} From A/C No {account}. Balance available Rs {balance}{*}",
    )
    private val anyDebit = SmsRule(
        id = 2, name = "Other debit", sender = "BOC", priority = 90, direction = Direction.OUT,
        template = "{*} Rs {amount} From A/C No {account}. Balance available Rs {balance}{*}",
    )
    private val promo = SmsRule(
        id = 3, name = "Promo", sender = "BOC", priority = 5, direction = Direction.IGNORE,
        template = "Enjoy great offers with BOC cards{*}",
    )

    private val pos = PastMessage("BOC", "POS/ATM Transaction Rs 500.00 From A/C No XXXXXXXXXX487. Balance available Rs 1,957.24 - Thank you")
    private val ceft = PastMessage("BOC", "CEFT Transfer Debit Rs 2,000.00 From A/C No XXXXXXXXXX487. Balance available Rs 957.24")
    private val offer = PastMessage("BOC", "Enjoy great offers with BOC cards this weekend")
    private val otp = PastMessage("BOC", "Your OTP is 123456")
    private val other = PastMessage("DF-Alert", "POS/ATM Transaction Rs 9.00 From A/C No XXXXXXXXXX487. Balance available Rs 1.00")

    @Test fun draftReportCountsOnlyItsSender() {
        val report = RuleTester.testDraft(card, emptyList(), listOf(pos, ceft, other))
        assertEquals(2, report.checked)
        assertEquals(1, report.matches.size)
        val m = report.matches.single()
        assertEquals(500_00L, m.amountCents)
        assertEquals(1_957_24L, m.balanceCents)
        assertEquals("487", m.accountDigits)
        assertNull(m.merchant)
        assertEquals(0, report.conflicts)
    }

    @Test fun anotherEnabledRuleForTheSenderIsAConflict() {
        val report = RuleTester.testDraft(anyDebit, listOf(card, anyDebit), listOf(pos, ceft))
        assertEquals(2, report.matches.size)
        assertEquals(1, report.conflicts)
    }

    @Test fun switchedOffRulesDoNotConflict() {
        val report = RuleTester.testDraft(anyDebit, listOf(card.copy(isEnabled = false)), listOf(pos, ceft))
        assertEquals(0, report.conflicts)
    }

    @Test fun draftThatIsOffStillShowsWhatItWouldCatch() {
        val report = RuleTester.testDraft(card.copy(isEnabled = false), emptyList(), listOf(pos))
        assertEquals(1, report.matches.size)
    }

    @Test fun libraryCountsEachMessageOnce() {
        val report = RuleTester.testLibrary(listOf(card, anyDebit, promo), listOf("OTP"), listOf(pos, ceft, offer, otp, other))
        assertEquals(5, report.checked)
        assertEquals(1, report.blocked)
        assertEquals(1, report.unmatched)
        assertEquals(1, report.overlaps)
        val counts = report.perRule.associate { it.rule.id to it.matches }
        assertEquals(mapOf(1L to 1, 2L to 1, 3L to 1), counts)
    }

    @Test fun messagesTheEngineRefusesAreNotCountedAsMatches() {
        val loose = card.copy(id = 9, template = "Paid Rs {amount} at the shop today {*}")
        val reversed = PastMessage("BOC", "Paid Rs 5.00 at the shop today and reversed Rs 5.00")
        assertEquals(0, RuleTester.testDraft(loose, emptyList(), listOf(reversed)).matches.size)
        assertEquals(0, RuleTester.testLibrary(listOf(loose, loose.copy(id = 10)), emptyList(), listOf(reversed)).overlaps)
    }
}
