package com.balanz.core.rules

import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateMinerTest {

    private fun pos(amount: String, bal: String) = "POS/ATM Transaction Rs $amount From A/C No XXXXXXXXXX345. Balance available Rs $bal - Thank you for banking with BOC"
    private fun ceft(amount: String, bal: String) = "CEFT Transfer Debit Rs $amount From A/C No XXXXXXXXXX345. Balance available Rs $bal - Thank you for banking with BOC"
    private fun credit(amount: String, bal: String) = "CEFT Transfer Credit Rs $amount To A/C No XXXXXXXXXX345. Balance available Rs $bal - Thank you for banking with BOC"
    private fun card(amount: String, shop: String, date: String) = "Your card ending 4521 was used for LKR $amount at $shop on $date. Avl Bal LKR 40,000.00"

    private fun engineFor(types: List<MinedType>) = RuleEngine(types.filter { it.problem == null }.mapIndexed { i, t -> SmsRule(name = t.name, sender = "BOC", template = t.template, direction = t.direction, priority = i) }, emptyList())

    @Test fun valuesChangeButEachKindOfMessageIsOneType() {
        val bodies = listOf(
            pos("1,250.00", "48,300.50"), pos("75.00", "48,225.50"), pos("3,000.00", "45,225.50"),
            ceft("6,075.00", "2,673.72"), ceft("10,000.00", "1,000.00"),
            credit("150,000.00", "151,000.00"),
        )
        val types = TemplateMiner.mine(bodies)
        assertEquals(listOf(3, 2, 1), types.map { it.count })
        assertTrue(types.all { it.problem == null })
        assertEquals(
            "POS/ATM Transaction Rs {amount} From A/C No {account}. Balance available Rs {balance} - Thank you for banking with BOC",
            types[0].template,
        )
        assertEquals(listOf(Direction.OUT, Direction.OUT, Direction.IN), types.map { it.direction })

        // a new value it never saw is still read, and by the right type
        val r = engineFor(types).evaluate("BOC", ceft("99.00", "1.00")) as RuleResult.Matched
        assertEquals(types[1].name, r.rule.name)
        assertEquals(9_900L, r.amountCents)
        assertEquals(100L, r.balanceCents)
    }

    @Test fun debitAndCreditNeverShareATemplate() {
        val types = TemplateMiner.mine(listOf(ceft("1.00", "2.00"), credit("1.00", "3.00")))
        assertEquals(2, types.size)
    }

    @Test fun shopNamesOfDifferentLengthsBecomeTheMerchant() {
        val types = TemplateMiner.mine(listOf(card("2,500.00", "KEELLS", "12/12/2026"), card("900.00", "CARGILLS FOOD CITY", "13/12/2026"), card("50.00", "PIZZA HUT", "14/12/2026")))
        val t = types.single()
        assertNull(t.problem)
        assertEquals("Your card ending {account} was used for LKR {amount} at {merchant} on {*}. Avl Bal LKR {balance}", t.template)
        val r = engineFor(types).evaluate("BOC", card("10.00", "UBER EATS COLOMBO", "1/1/2027")) as RuleResult.Matched
        assertEquals("UBER EATS COLOMBO", r.merchant)
    }

    @Test fun messagesWithoutMoneyBecomeIgnoreRules() {
        val types = TemplateMiner.mine(listOf("Your e-statement for November is ready to view online", "Your e-statement for December is ready to view online"))
        assertEquals(Direction.IGNORE, types.single().direction)
        assertEquals("Your e-statement for {*} is ready to view online", types.single().template)
    }

    @Test fun aMessageSeenOnceStillGetsATemplateThatReadsNewValues() {
        val t = TemplateMiner.mine(listOf(pos("1.00", "2.00"))).single()
        assertNull(t.problem)
        assertTrue(engineFor(listOf(t)).evaluate("BOC", pos("5,000.00", "7.00")) is RuleResult.Matched)
    }

    @Test fun declinedAndReminderMessagesAreDraftedAsIgnore() {
        val declined = TemplateMiner.mine(listOf("Transaction of Rs 2,500.00 from A/C No XXXXXXXXXX345 was declined", "Transaction of Rs 90.00 from A/C No XXXXXXXXXX345 was declined"))
        assertEquals(Direction.IGNORE, declined.single().direction)
        val reminder = TemplateMiner.mine(listOf("Your bill of Rs 3,450.00 is due on 20/12/2026. Please pay to avoid disconnection"))
        assertEquals(Direction.IGNORE, reminder.single().direction)
    }

    @Test fun aLooseCreditWordIsNotMoneyIn() {
        val t = TemplateMiner.mine(listOf("Your credit limit is now Rs 5,000.00 on number 0771234567 from today")).single()
        assertEquals(Direction.IGNORE, t.direction)
    }

    @Test fun aBillerReceiptIsMoneyOut() {
        val t = TemplateMiner.mine(listOf("We have received your payment of Rs 3,450.00 for account 0771234567. Thank you")).single()
        assertEquals(Direction.OUT, t.direction)
    }

    @Test fun aBalanceYouArePayingIsTheAmountNotTheAccountBalance() {
        val t = TemplateMiner.mine(listOf("Thank you. Kindly settle the remaining balance of Rs 1,500.00 on your account 0771234567")).single()
        assertTrue(t.template, "{amount}" in t.template)
        assertTrue(t.template, "{balance}" !in t.template)
    }

    @Test fun anUnlabelledSecondAmountIsFlagged() {
        val t = TemplateMiner.mine(listOf("Paid Rs 100.00 plus Rs 5.00 at the counter today for you")).single()
        assertEquals(MinedType.Problem.MANY_AMOUNTS, t.problem)
    }

    @Test fun moneyReceivedIsMoneyInEvenWhenTheMessageSaysPayment() {
        fun direction(s: String) = TemplateMiner.mine(listOf(s)).single().direction
        assertEquals(Direction.IN, direction("Payment of Rs 5,000.00 received to A/C XXXX921. Balance Rs 20,000.00"))
        assertEquals(Direction.IN, direction("Payment of Rs 5,000.00 received from KEELLS to A/C XXXX921. Balance Rs 20,000.00"))
        assertEquals(Direction.OUT, direction("Your payment of Rs 3,450.00 was received to account 0771234567. Thank you"))
        assertEquals(Direction.IN, direction("Interest of Rs 50.00 paid to A/C XXXX921. Balance Rs 20,000.00"))
        assertEquals(Direction.OUT, direction("Interest of Rs 50.00 charged and debited from A/C XXXX921. Balance Rs 20,000.00"))
    }

    @Test fun aBalanceUnderOneRupeeIsTheSameKindOfMessage() {
        val types = TemplateMiner.mine(
            listOf(
                "Purchase of Rs 200.00 from A/C XXXX345. Balance available Rs 1,250.10",
                "Purchase of Rs 450.00 from A/C XXXX345. Balance available Rs .50",
            ),
        )
        assertEquals(1, types.size)
        assertTrue("{balance}" in types.single().template)
    }

    @Test fun aDraftIsNamedAfterWhatItIsNotItsDirection() {
        val body = "Your loan instalment of Rs 8,250.00 for facility 77123 was recovered on 19/12/2026."
        assertEquals("Loan instalment", TemplateMiner.mine(listOf(body)).single().name)
    }
}
