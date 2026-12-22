package com.balanz.core.rules

import com.balanz.core.rules.NotPayment.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotPaymentTest {

    @Test fun messagesThatMoveNoMoneyAreNamed() {
        assertEquals(Reason.DECLINED, NotPayment.reason("Your transaction of Rs 2,500.00 at KEELLS was declined due to insufficient funds"))
        assertEquals(Reason.DECLINED, NotPayment.reason("CEFT Transfer of Rs 10,000.00 From A/C No XXXX487 failed"))
        assertEquals(Reason.PENDING, NotPayment.reason("Rs 1,200.00 is on hold on your card ending 4521 for a pre-authorization"))
        assertEquals(Reason.REMINDER, NotPayment.reason("Dear customer, your Dialog bill of Rs 3,450.00 is due on 20/12/2026. Please pay to avoid disconnection"))
        assertEquals(Reason.REMINDER, NotPayment.reason("Your connection is barred. Please pay the balance of Rs 1,500.00 to reconnect"))
        assertEquals(Reason.REMINDER, NotPayment.reason("Rs 999.00 will be debited from your account on 01/01/2027 for your subscription"))
        assertEquals(Reason.PROMOTION, NotPayment.reason("Congratulations! Spend Rs 5,000 with your card and win a trip"))
        assertEquals(Reason.BALANCE_ONLY, NotPayment.reason("Your available balance is Rs 12,000.00 as at 16/12/2026"))
        assertEquals(Reason.OTP, NotPayment.reason("Use OTP 482913 to confirm Rs 2,000.00"))
    }

    @Test fun realPaymentsPassEvenWhenTheyMentionADueDate() {
        assertNull(NotPayment.reason("POS/ATM Transaction Rs 1,250.00 From A/C No XXXXXXXXXX487. Balance available Rs 48,300.50 - Thank you for banking with BOC"))
        assertNull(NotPayment.reason("LKR 368.77 Savings Interest was credited to your savings account no 001XXXXXX132"))
        assertNull(NotPayment.reason("Rs 3,450.00 paid for your Dialog bill due on 20/12/2026. Thank you"))
        assertNull(NotPayment.reason("Your card ending 4521 was used for LKR 900.00 at CARGILLS FOOD CITY. Avl Bal LKR 40,000.00"))
    }
}
