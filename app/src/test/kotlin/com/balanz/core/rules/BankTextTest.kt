package com.balanz.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankTextTest {

    @Test fun bankMessagesNeedAnAmountAMoneyWordAndAnAccount() {
        assertTrue(BankText.looksLikeBank("CEFT Transfer Debit Rs 6075.00 From A/C No XXXXXXXXXX345. Balance available Rs 2673.72"))
        assertTrue(BankText.looksLikeBank("LKR 368.77 Savings Interest was credited to your savings account no 009XXXXXX678"))
        assertFalse(BankText.looksLikeBank("Mega sale, get Rs 500 off your next order"))
        assertFalse(BankText.looksLikeBank("Your OTP is 482913"))
        assertFalse(BankText.looksLikeBank("Paid Rs 500.00 for the bread"))
        assertFalse(BankText.looksLikeBank("Payment of Rs 2,000.00 from A/C No XXXXXXXXXX345 was declined"))
    }

    @Test fun accountDigitsComeFromMaskedOrSpelledOutNumbers() {
        assertEquals("345", BankText.accountDigits("From A/C No XXXXXXXXXX345. Balance"))
        assertEquals("678", BankText.accountDigits("savings account no 009XXXXXX678 - Dialog"))
        assertEquals("4521", BankText.accountDigits("debited from Acc No: 1002004521 today"))
        assertNull(BankText.accountDigits("Rs 500.00 paid"))
    }

    @Test fun anAmountThatStartsWithADotIsMoney() {
        assertTrue(BankText.looksLikeBank("Interest of Rs .75 credited to A/C No XXXXXXXXXX345"))
    }

    @Test fun advertsAreToldApartFromBankMessages() {
        assertTrue(BankText.isAdvert("Final Reminder: Old App will be discontinued soon. Download the new one from Play Store or App Store"))
        assertTrue(BankText.isAdvert("Stay tuned tonight to see who wins the Grand Prize, a house worth Rs.30 Mn"))
        assertFalse(BankText.isAdvert("Your e-statement for November is ready"))
        assertFalse(BankText.isAdvert("Rs 500.00 debited from A/C No XXXXXXXXXX345. Download our app from Play Store"))
        assertFalse(BankText.isAdvert("Your card payment was declined. Download our app for details"))
    }
}
