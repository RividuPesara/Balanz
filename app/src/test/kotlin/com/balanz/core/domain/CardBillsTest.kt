package com.balanz.core.domain

import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardBillsTest {

    private val day = 24 * 60 * 60 * 1000L
    private val cards = setOf(9L)

    private fun t(id: Long, type: TxnType, account: Long, at: Long, amount: Long = 45_000_00, shop: String? = null, sms: String = "CEFT Transfer Debit") =
        Transaction(id = id, accountId = account, type = type, amountCents = amount, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = at, merchant = shop, rawSms = sms)

    private fun paid(at: Long = 10 * day, amount: Long = 45_000_00, shop: String? = null, sms: String = "CEFT Transfer Debit") = t(1, TxnType.EXPENSE, 1, at, amount, shop, sms)
    private fun received(at: Long = 10 * day, amount: Long = 45_000_00) = t(2, TxnType.INCOME, 9, at, amount, sms = "Card credited")
    private fun find(vararg txns: Transaction, cards: Set<Long> = this.cards, no: Set<String> = emptySet()) =
        CardBills.find(txns.toList(), cards, no).map { it.payment?.id to it.received?.id }

    @Test fun wordingThatNamesACardBill() {
        listOf("LKR 5,000.00 debited to Ac No:01XX33 on 04/09/25 Reason:MB:Card payment Bal:LKR 1.00", "Debit Rs 500.00 for credit card settlement", "Paid Rs 500.00 to your credit card")
            .forEach { assertTrue(it, CardBills.isNamed(paid(sms = it))) }
        listOf("Your debit card payment of Rs 500.00", "POS/ATM Transaction Rs 216.48", "Bill payment of Rs 500.00 to CEB", "Rs 500.00 spent on your credit card")
            .forEach { assertFalse(it, CardBills.isNamed(paid(sms = it))) }
        assertTrue(CardBills.isNamed(paid(shop = "HNB CREDIT CARD")))
        assertFalse(CardBills.isNamed(paid(shop = "KEELLS", sms = "Card payment of Rs 500.00 at KEELLS")))
    }

    @Test fun nothingIsAskedWithoutACreditCardAccount() = assertTrue(find(paid(shop = "CREDIT CARD"), cards = emptySet()).isEmpty())

    @Test fun aNamedBillIsFoundOnItsOwn() = assertEquals(listOf(1L to null), find(paid(shop = "CREDIT CARD")))

    @Test fun anUnnamedPaymentNeedsTheSameAmountOnTheCardWithinFourDays() {
        assertTrue(find(paid()).isEmpty())
        assertEquals(listOf(1L to 2L), find(paid(), received(at = 14 * day)))
        assertEquals(listOf(1L to 2L), find(paid(), received(at = 6 * day)))
        assertEquals(listOf(null to 2L), find(paid(), received(at = 14 * day + 1)))
        assertEquals(listOf(null to 2L), find(paid(), received(amount = 44_000_00)))
    }

    @Test fun theUsualBankChargeMayBeOnTop() {
        assertEquals(listOf(1L to 2L), find(paid(amount = 45_025_00), received()))
        assertEquals(listOf(null to 2L), find(paid(amount = 45_030_00), received()))
        assertEquals(listOf(1L to 2L), find(paid(amount = 45_030_00, shop = "CREDIT CARD"), received()))
    }

    @Test fun aShopPaymentOfTheSameAmountIsNoBill() =
        assertEquals(listOf(null to 2L), find(paid(shop = "KEELLS", sms = "Purchase at KEELLS"), received()))

    @Test fun purchasesOnTheCardAreNoBill() = assertTrue(find(t(3, TxnType.EXPENSE, 9, day, shop = "CREDIT CARD")).isEmpty())

    @Test fun aRejectedPayeeOrPaymentIsNotAskedAgain() {
        val named = paid(shop = "HNB Credit Card")
        assertTrue(find(named, no = setOf(CardBills.answerKey(named))).isEmpty())
        assertTrue(find(paid(), received(), no = setOf("txn:1", "txn:2")).isEmpty())
    }

    @Test fun theKeyStaysTheSameWhileAmountsAndDatesChange() {
        fun sms(rest: String) = CardBills.payeeKey(paid(sms = "LKR $rest Reason:MB:Card payment Bal:LKR 1.00"))
        assertEquals(sms("5,000.00 debited on 04/09/25"), sms("7,250.00 debited on 04/10/25"))
        assertNotEquals(CardBills.payeeKey(paid(shop = "HNB CREDIT CARD")), CardBills.payeeKey(paid(shop = "NTB CREDIT CARD")))
        assertNull(CardBills.payeeKey(paid()))
    }

    @Test fun aPayeeIsTheSameInAnotherMonth() {
        fun key(date: String) = CardBills.payeeKey(paid(sms = "Rs 5,000.00 paid to your credit card on $date Ref AB12CD. Call 011"))

        assertEquals(key("27 June 2026 02:45 PM"), key("3 Dec 2026 09:10 AM"))
        assertEquals(key("27-Jun-2026 14:45"), key("Mon 03-Aug-2026 09:10"))
        assertNotEquals(key("27 June 2026"), CardBills.payeeKey(paid(sms = "Rs 5,000.00 for HNB card payment on 27 June 2026")))
    }
}
