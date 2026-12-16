package com.balanz.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankTextTest {

    @Test fun bankMessagesNeedAnAmountAMoneyWordAndAnAccount() {
        assertTrue(BankText.looksLikeBank("CEFT Transfer Debit Rs 6075.00 From A/C No XXXXXXXXXX487. Balance available Rs 2673.72"))
        assertTrue(BankText.looksLikeBank("LKR 368.77 Savings Interest was credited to your savings account no 001XXXXXX132"))
        assertFalse(BankText.looksLikeBank("Mega sale, get Rs 500 off your next order"))
        assertFalse(BankText.looksLikeBank("Your OTP is 482913"))
        assertFalse(BankText.looksLikeBank("Paid Rs 500.00 for the bread"))
        assertFalse(BankText.looksLikeBank("Payment of Rs 2,000.00 from A/C No XXXXXXXXXX487 was declined"))
    }

    @Test fun accountDigitsComeFromMaskedOrSpelledOutNumbers() {
        assertEquals("487", BankText.accountDigits("From A/C No XXXXXXXXXX487. Balance"))
        assertEquals("132", BankText.accountDigits("savings account no 001XXXXXX132 - Dialog"))
        assertEquals("4521", BankText.accountDigits("debited from Acc No: 1002004521 today"))
        assertNull(BankText.accountDigits("Rs 500.00 paid"))
    }
}
