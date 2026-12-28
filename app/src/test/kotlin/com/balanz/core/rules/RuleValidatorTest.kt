package com.balanz.core.rules

import com.balanz.core.model.Direction
import com.balanz.core.rules.RuleValidator.Issue
import com.balanz.core.rules.RuleValidator.Warning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleValidatorTest {

    private val good = "Debit Rs {amount} from AC {account} bal Rs {balance} ref {*}"
    private val sample = "Debit Rs 1,250.00 from AC XXXX921 bal Rs 48,300.50 ref 99812"

    @Test fun goodTemplatePasses() {
        assertTrue(RuleValidator.validate(good, Direction.OUT, sample).isEmpty())
    }

    @Test fun missingAmountRejected() {
        val issues = RuleValidator.validate("Your balance is now Rs {balance} thanks", Direction.OUT, null)
        assertTrue(Issue.MissingAmount in issues)
    }

    @Test fun ignoreDoesNotNeedAmount() {
        val issues = RuleValidator.validate("Enjoy great offers with BOC cards{*}", Direction.IGNORE, null)
        assertTrue(issues.isEmpty())
    }

    @Test fun twoAmountsRejected() {
        val issues = RuleValidator.validate("Debit Rs {amount} and fee Rs {amount} from account", Direction.OUT, null)
        assertTrue(Issue.DuplicateToken("amount") in issues)
    }

    @Test fun repeatedWildcardIsAllowed() {
        val issues = RuleValidator.validate("{*} Debit Rs {amount} from your account {*}", Direction.OUT, null)
        assertTrue(issues.isEmpty())
    }

    @Test fun tooGenericRejected() {
        val issues = RuleValidator.validate("{*} Rs {amount} {*}", Direction.OUT, null)
        assertTrue(Issue.TooGeneric in issues)
    }

    @Test fun fixedCharsIgnoreSpacesAndPlaceholders() {
        assertEquals(14, TemplateCompiler.fixedCharCount("Paid Rs {amount} at shop {*} ok"))
        assertTrue(Issue.TooGeneric in RuleValidator.validate("Paid Rs {amount} at shop {*} ok", Direction.OUT, null))
        assertTrue(RuleValidator.validate("Paid Rs {amount} at shops {*} ok", Direction.OUT, null).isEmpty())
    }

    @Test fun sampleMismatchRejected() {
        val issues = RuleValidator.validate(good, Direction.OUT, "Credit Rs 1,250.00 to AC XXXX921")
        assertEquals(listOf(Issue.DoesNotMatchSample), issues)
    }

    @Test fun sampleWhitespaceIsNormalised() {
        assertTrue(RuleValidator.validate(good, Direction.OUT, "  Debit Rs 1,250.00\nfrom AC XXXX921  bal Rs 48,300.50 ref 99812 ").isEmpty())
    }

    @Test fun regexCharactersInTemplateAreLiteral() {
        val t = "Txn (POS) [ok] Rs {amount} + fee? *done* {*}"
        assertTrue(RuleValidator.validate(t, Direction.OUT, "Txn (POS) [ok] Rs 10.00 + fee? *done* now").isEmpty())
    }

    @Test fun wildcardOverAnAmountInTheSampleIsFlagged() {
        val issues = RuleValidator.validate("Paid Rs {amount} at the shop.{*}", Direction.OUT, "Paid Rs 100.00 at the shop. Bal Rs 5,000.00")
        assertTrue(Issue.LooseWildcard in issues)
    }

    @Test fun autoConfirmNeedsCategory() {
        assertTrue(Issue.AutoConfirmNeedsCategory in RuleValidator.validate(good, Direction.OUT, null, autoConfirm = true))
        assertTrue(RuleValidator.validate(good, Direction.OUT, null, autoConfirm = true, defaultCategoryId = 3).isEmpty())
    }

    @Test fun askTransferWithAutoConfirmWarns() {
        assertEquals(listOf(Warning.AskTransferOverridesAutoConfirm), RuleValidator.warnings(askTransfer = true, autoConfirm = true))
        assertTrue(RuleValidator.warnings(askTransfer = true, autoConfirm = false).isEmpty())
    }

    @Test fun aDateLeftAsTextIsFound() {
        fun date(t: String) = RuleValidator.fixedDate(t)
        assertEquals("31.07.26", date("Debit Rs {amount} on 31.07.26 bal Rs {balance}"))
        assertEquals("2026-07-31", date("Debit Rs {amount} on 2026-07-31"))
        assertEquals("31 Jul 2026", date("Debit Rs {amount} on 31 Jul 2026 done"))
        assertEquals("14:05", date("Debit Rs {amount} at 14:05"))
        assertNull(date("Debit Rs {amount} on {*} bal Rs {balance}. Call 011 2 204 444 or 1/2 price"))
        assertNull(date(good))
    }
}
