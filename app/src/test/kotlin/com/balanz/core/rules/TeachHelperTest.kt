package com.balanz.core.rules

import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import com.balanz.core.rules.TeachHelper.Mark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TeachHelperTest {

    private val sms = "Debit Rs 1,250.00 from AC XXXX921 bal Rs 48,300.50 ref 99812"

    @Test fun teachBuildsWorkingTemplate() {
        val t = TeachHelper.buildTemplate(
            sms,
            listOf(
                Mark(9..16, "amount"),
                Mark(26..32, "account"),
                Mark(41..49, "balance"),
                Mark(55..59, "*"),
            ),
        )
        assertEquals("Debit Rs {amount} from AC {account} bal Rs {balance} ref {*}", t)
        assertTrue(RuleValidator.validate(t, Direction.OUT, sms).isEmpty())
    }

    @Test fun taughtRuleReadsTheNextMessage() {
        val t = TeachHelper.buildTemplate(
            sms,
            listOf(Mark(41..49, "balance"), Mark(9..16, "amount"), Mark(26..32, "account"), Mark(55..59, "*")),
        )
        val rule = SmsRule(name = "taught", sender = "S", template = t, direction = Direction.OUT)
        val m = RuleEngine(listOf(rule), emptyList())
            .evaluate("S", "Debit Rs 75.00 from AC XXXX921 bal Rs 48,225.50 ref 10001") as RuleResult.Matched
        assertEquals(7500L, m.amountCents)
        assertEquals(4822550L, m.balanceCents)
        assertEquals("921", m.accountDigits)
    }

    // a reference left unmarked becomes fixed text so the next sms fails
    @Test fun unmarkedReferenceStaysFixed() {
        val t = TeachHelper.buildTemplate(sms, listOf(Mark(9..16, "amount"), Mark(26..32, "account"), Mark(41..49, "balance")))
        val rule = SmsRule(name = "taught", sender = "S", template = t, direction = Direction.OUT)
        val r = RuleEngine(listOf(rule), emptyList()).evaluate("S", sms.replace("99812", "10001"))
        assertTrue(r is RuleResult.NoMatch)
    }

    @Test fun suggestFindsMoneyAndMaskedAccounts() {
        val ranges = TeachHelper.suggest(sms)
        assertEquals(listOf(9..16, 26..32, 41..49), ranges)
        assertEquals(listOf("1,250.00", "XXXX921", "48,300.50"), ranges.map { sms.substring(it) })
    }

    @Test fun suggestFindsLeadingDigitMask() {
        val text = "Outward CEFTS of LKR 6,500.00 was performed on your account no 009XXXXXX678."
        assertEquals(listOf("6,500.00", "009XXXXXX678"), TeachHelper.suggest(text).map { text.substring(it) })
    }

    @Test fun suggestSkipsPlainNumbers() {
        assertTrue(TeachHelper.suggest("ref 99812 on 12/05").isEmpty())
    }

    @Test fun overlappingMarksRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            TeachHelper.buildTemplate(sms, listOf(Mark(9..16, "amount"), Mark(15..20, "*")))
        }
    }

    @Test fun unknownTokenRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            TeachHelper.buildTemplate(sms, listOf(Mark(9..16, "price")))
        }
    }

    @Test fun wordAtDropsSentencePunctuation() {
        val text = "Paid at KEELLS SUPER. Balance Rs 2,450.00."
        assertEquals("KEELLS", text.substring(TeachHelper.wordAt(text, 9)!!))
        assertEquals("SUPER", text.substring(TeachHelper.wordAt(text, 16)!!))
        assertEquals("2,450.00", text.substring(TeachHelper.wordAt(text, 36)!!))
        assertEquals(null, TeachHelper.wordAt(text, 4))
        assertEquals(null, TeachHelper.wordAt(text, 400))
    }

    @Test fun spanStretchesAcrossWords() {
        assertEquals(8..19, TeachHelper.span(15..19, 8..13))
    }

    @Test fun placingAMarkReplacesTheOnesItTouches() {
        val marks = listOf(Mark(0..3, "*"), Mark(10..14, "amount"), Mark(20..25, "balance"))
        val placed = TeachHelper.place(marks, Mark(12..21, "merchant"))
        assertEquals(listOf(Mark(0..3, "*"), Mark(12..21, "merchant")), placed)
    }

    @Test fun anAmountThatStartsWithADotIsSuggested() {
        val text = "Balance Rs .50 now"
        assertEquals(listOf(".50"), TeachHelper.suggest(text).map { text.substring(it) })
    }

    @Test fun aDateIsNotTakenForMoney() {
        val text = "Paid Rs 450.00 on 31.07.26 at 10.45.12 bal Rs 1,200.50."
        assertEquals(listOf("450.00", "1,200.50"), TeachHelper.suggest(text).map { text.substring(it) })
    }
}
