package com.balanz.core.rules

import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleEngineTest {

    private val bocPack = RulePacks.boc(sender = "BOC")
    private val dfPack = RulePacks.dialogFinance(sender = "DF-Alert", interestCategoryId = 10)
    private val engine = RuleEngine(bocPack + dfPack, listOf("OTP", "PIN", "password", "verification code"))

    private fun match(sender: String, body: String) = engine.evaluate(sender, body) as RuleResult.Matched

    @Test fun bocCardAtm() {
        val r = match("BOC", "POS/ATM Transaction Rs 216.48 From A/C No XXXXXXXXXX345. Balance available Rs 2457.24 - Thank you for banking with BOC")
        assertEquals("Card / ATM", r.rule.name)
        assertEquals(21648L, r.amountCents)
        assertEquals(245724L, r.balanceCents)
        assertTrue(r.accountDigits!!.endsWith("345"))
    }

    @Test fun bocCeftHitsCeftRuleNotGeneric() {
        val r = match("BOC", "CEFT Transfer Debit Rs 6075.00 From A/C No XXXXXXXXXX345. Balance available Rs 2673.72 - Thank you for banking with BOC")
        assertEquals("CEFT debit", r.rule.name)
        assertTrue(r.rule.askTransfer)
    }

    // standing order has no rule of its own so priority 90 picks it up
    @Test fun bocUnknownDebitFallsToGeneric() {
        val r = match("BOC", "Standing Order Debit Rs 1,500.00 From A/C No XXXXXXXXXX345. Balance available Rs 1,173.72 - Thank you for banking with BOC")
        assertEquals("Other debit", r.rule.name)
        assertEquals(150000L, r.amountCents)
        assertEquals(117372L, r.balanceCents)
    }

    @Test fun dfOutwardWithComma() {
        val r = match("DF-Alert", "Outward CEFTS of LKR 6,500.00 was performed on your account no 009XXXXXX678. Account Balance - Rs. 96,713.95")
        assertEquals("CEFTS out", r.rule.name)
        assertEquals(650000L, r.amountCents)
        assertEquals(9671395L, r.balanceCents)
        assertEquals("009678", r.accountDigits)
    }

    @Test fun dfInward() {
        val r = match("DF-Alert", "Inward CEFTS of LKR 100,000.00 was performed on your account no 009XXXXXX678. Account Balance - Rs. 196,713.95")
        assertEquals("CEFTS in", r.rule.name)
        assertEquals(Direction.IN, r.rule.direction)
        assertEquals(10000000L, r.amountCents)
    }

    @Test fun dfInterest() {
        val r = match("DF-Alert", "Dear Customer, LKR 368.77 Savings Interest was credited to your savings account no 009XXXXXX678 - Dialog Finance. Account Balance - Rs. 93,213.95")
        assertEquals("Interest", r.rule.name)
        assertEquals(36877L, r.amountCents)
        assertEquals(9321395L, r.balanceCents)
        assertEquals(10L, r.rule.defaultCategoryId)
        assertTrue(r.rule.autoConfirm)
    }

    @Test fun otpBlocked() {
        assertEquals(
            RuleResult.Blocked,
            engine.evaluate("DF-Alert", "Please use OTP 202879 to verify your transaction. Please do not share the OTP with others."),
        )
    }

    @Test fun multiWordKeywordBlocked() {
        assertEquals(RuleResult.Blocked, engine.evaluate("BOC", "Your Verification Code is 4411"))
    }

    @Test fun pinDoesNotBlockShopping() {
        val e = RuleEngine(emptyList(), listOf("PIN"))
        assertTrue(e.evaluate("X", "SHOPPING at store") is RuleResult.NoMatch)
    }

    // a valid card sms still gets dropped once it mentions a blocked word
    @Test fun blockRunsBeforeRules() {
        val r = engine.evaluate("BOC", "POS/ATM Transaction Rs 216.48 From A/C No XXXXXXXXXX345. Balance available Rs 2457.24 - PIN reset done")
        assertEquals(RuleResult.Blocked, r)
    }

    @Test fun whitespaceAndCaseAreTolerated() {
        val r = match("boc", "pos/atm   transaction Rs 216.48\nFrom A/C No XXXXXXXXXX345.  Balance available Rs 2457.24")
        assertEquals("Card / ATM", r.rule.name)
    }

    @Test fun otherSenderNeverMatches() {
        val r = engine.evaluate("Sampath", "POS/ATM Transaction Rs 216.48 From A/C No XXXXXXXXXX345. Balance available Rs 2457.24")
        assertTrue(r is RuleResult.NoMatch)
    }

    @Test fun noMatchReturnsNormalisedText() {
        val r = engine.evaluate("BOC", "  Hello   there \n friend ") as RuleResult.NoMatch
        assertEquals("Hello there friend", r.text)
    }

    @Test fun disabledRuleIsSkipped() {
        val rules = bocPack.map { if (it.name == "CEFT debit") it.copy(isEnabled = false) else it }
        val r = RuleEngine(rules, emptyList()).evaluate(
            "BOC",
            "CEFT Transfer Debit Rs 6075.00 From A/C No XXXXXXXXXX345. Balance available Rs 2673.72",
        ) as RuleResult.Matched
        assertEquals("Other debit", r.rule.name)
    }

    // both rules match the message so only priority decides
    @Test fun lowerPriorityNumberWins() {
        val generic = SmsRule(name = "generic", sender = "S", template = "Paid Rs {amount} at {*}", direction = Direction.OUT, priority = 1)
        val specific = SmsRule(name = "specific", sender = "S", template = "Paid Rs {amount} at {merchant}", direction = Direction.OUT, priority = 2)
        val r = RuleEngine(listOf(specific, generic), emptyList()).evaluate("S", "Paid Rs 50.00 at Keells") as RuleResult.Matched
        assertEquals("generic", r.rule.name)
    }

    @Test fun looseWildcardCannotSwallowAnotherAmountOrMeaning() {
        val loose = SmsRule(name = "loose", sender = "S", template = "Rs {amount} {*} from your account", direction = Direction.OUT)
        val engine = RuleEngine(listOf(loose), emptyList())
        assertTrue(engine.evaluate("S", "Rs 500.00 paid at the shop from your account") is RuleResult.Matched)
        assertTrue(engine.evaluate("S", "Rs 500.00 credited back from your account") is RuleResult.NoMatch)
        assertTrue(engine.evaluate("S", "Rs 500.00 and Rs 200.00 fee taken from your account") is RuleResult.NoMatch)
    }

    @Test fun wordsInTheFixedTextMayAlsoSitInsideAWildcard() {
        val rule = SmsRule(name = "debit", sender = "S", template = "Your account was debited Rs {amount} {*}", direction = Direction.OUT)
        assertTrue(RuleEngine(listOf(rule), emptyList()).evaluate("S", "Your account was debited Rs 50.00 debited again by card") is RuleResult.Matched)
    }

    @Test fun ignoreDirectionStoresNothing() {
        val promo = SmsRule(name = "promo", sender = "BOC", template = "Enjoy great offers with BOC cards{*}", direction = Direction.IGNORE, priority = 1)
        assertEquals(RuleResult.Ignored, RuleEngine(listOf(promo), emptyList()).evaluate("BOC", "Enjoy great offers with BOC cards this December"))
    }

    @Test fun merchantIsCapturedAndTrimmed() {
        val rule = SmsRule(name = "card", sender = "S", template = "Card purchase of Rs {amount} at {merchant}. Avl bal Rs {balance}", direction = Direction.OUT)
        val r = RuleEngine(listOf(rule), emptyList()).evaluate("S", "Card purchase of Rs 1,200.00 at  Keells Super . Avl bal Rs 5,000.00") as RuleResult.Matched
        assertEquals("Keells Super", r.merchant)
        assertNull(r.accountDigits)
    }

    @Test fun wholeMessageMustMatch() {
        val rule = SmsRule(name = "strict", sender = "S", template = "Debit of Rs {amount} from your account", direction = Direction.OUT)
        val r = RuleEngine(listOf(rule), emptyList()).evaluate("S", "Debit of Rs 10.00 from your account today")
        assertTrue(r is RuleResult.NoMatch)
    }

    @Test fun amountWithoutDecimals() {
        val rule = SmsRule(name = "int", sender = "S", template = "Debit of Rs {amount} from your account", direction = Direction.OUT)
        val r = RuleEngine(listOf(rule), emptyList()).evaluate("S", "Debit of Rs 1,500 from your account") as RuleResult.Matched
        assertEquals(150000L, r.amountCents)
    }

    @Test fun dialogFinanceWithoutInterestCategoryDoesNotAutoConfirm() {
        val interest = RulePacks.dialogFinance().single { it.name == "Interest" }
        assertNull(interest.defaultCategoryId)
        assertTrue(!interest.autoConfirm)
    }

    @Test fun packForSenderIgnoresCase() {
        assertEquals(3, RulePacks.forSender("boc").size)
        assertEquals(3, RulePacks.forSender("df-alert").size)
        assertTrue(RulePacks.forSender("Sampath").isEmpty())
    }

    @Test fun builtInPacksPassValidation() {
        (RulePacks.boc() + RulePacks.dialogFinance(interestCategoryId = 1)).forEach { rule ->
            val issues = RuleValidator.validate(rule.template, rule.direction, null, rule.autoConfirm, rule.defaultCategoryId)
            assertTrue("${rule.name} $issues", issues.isEmpty())
        }
    }

    @Test fun aNumberThatCannotBeReadIsNoPayment() {
        listOf(",", "99999999999999999999.00").forEach { odd ->
            val r = engine.evaluate("BOC", "POS/ATM Transaction Rs $odd From A/C No XXXXXXXXXX345. Balance available Rs 500.00 - Thank you for banking with BOC")
            assertTrue(odd, r is RuleResult.NoMatch)
        }
        val r = match("BOC", "POS/ATM Transaction Rs 200.00 From A/C No XXXXXXXXXX345. Balance available Rs 99999999999999999999.00 - Thank you for banking with BOC")
        assertEquals(200_00L, r.amountCents)
        assertNull(r.balanceCents)
    }

    @Test fun amountsUnderOneRupeeWithNoLeadingZeroAreRead() {
        val r = match("BOC", "POS/ATM Transaction Rs 200.00 From A/C No XXXXXXXXXX345. Balance available Rs .50 - Thank you for banking with BOC")
        assertEquals(200_00L, r.amountCents)
        assertEquals(50L, r.balanceCents)
    }
}
