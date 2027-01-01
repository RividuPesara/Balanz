package com.balanz.core.rules

import com.balanz.core.rules.NotPayment.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotPaymentTest {

    @Test fun messagesThatMoveNoMoneyAreNamed() {
        assertEquals(Reason.DECLINED, NotPayment.reason("Your transaction of Rs 2,500.00 at KEELLS was declined due to insufficient funds"))
        assertEquals(Reason.DECLINED, NotPayment.reason("CEFT Transfer of Rs 10,000.00 From A/C No XXXX345 failed"))
        assertEquals(Reason.PENDING, NotPayment.reason("Rs 1,200.00 is on hold on your card ending 4521 for a pre-authorization"))
        assertEquals(Reason.REMINDER, NotPayment.reason("Dear customer, your Dialog bill of Rs 3,450.00 is due on 20/12/2026. Please pay to avoid disconnection"))
        assertEquals(Reason.REMINDER, NotPayment.reason("Your connection is barred. Please pay the balance of Rs 1,500.00 to reconnect"))
        assertEquals(Reason.REMINDER, NotPayment.reason("Rs 999.00 will be debited from your account on 01/01/2027 for your subscription"))
        assertEquals(Reason.PROMOTION, NotPayment.reason("Congratulations! Spend Rs 5,000 with your card and win a trip"))
        assertEquals(Reason.BALANCE_ONLY, NotPayment.reason("Your available balance is Rs 12,000.00 as at 16/12/2026"))
        assertEquals(Reason.OTP, NotPayment.reason("Use OTP 482913 to confirm Rs 2,000.00"))
    }

    @Test fun aStatusInCapitalsAfterTheShopIsNotPartOfItsName() {
        assertEquals(Reason.DECLINED, NotPayment.reason("Purchase at KEELLS SUPER DECLINED - INSUFFICIENT FUNDS Rs 500.00 card ending 1234"))
        assertEquals(Reason.DECLINED, NotPayment.reason("Txn at PICKME FOOD UNSUCCESSFUL Rs 1,200.00 card ending 1234"))
        assertEquals(Reason.PENDING, NotPayment.reason("Payment Rs 1,000.00 at ABC STORE PENDING AUTHORISATION card 1234"))
    }

    @Test fun aReferenceAfterACodeWarningIsNoCode() {
        assertNull(NotPayment.reason("Rs 2,500.00 debited from A/C XXXX1234 at KEELLS SUPER on 01/01/27. Never share your OTP. Ref: 458712"))
        assertNull(NotPayment.reason("LKR 900.00 debited from A/C XXXX1234. Do not share your PIN with anyone. Ref-458712"))
        assertEquals(Reason.OTP, NotPayment.reason("Never share this OTP: 458712 for LKR 900.00 from A/C XXXX1234"))
    }

    @Test fun aReferenceBeforeACodeWarningIsNoCode() {
        assertNull(NotPayment.reason("LKR 900.00 debited from A/C XXXX1234 at DARAZ. Ref 458712. Do not share your OTP with anyone"))
        assertNull(NotPayment.reason("LKR 900.00 debited from A/C XXXX1234 at BRANCH CODE 4587. Never share your OTP"))
    }

    @Test fun aCodeNextToAWarningIsStillACode() {
        listOf(
            "458712 is your code for LKR 900.00 at DARAZ. Do not share this OTP with anyone",
            "Never share your OTP with anyone: 458712 for LKR 900.00 at DARAZ",
            "Do not share this OTP with anyone. It is: 458712 for LKR 900.00 at DARAZ",
            "Do not share the OTP sent to you - 458712. Purchase LKR 900.00 at DARAZ",
            "Do not share the OTP for this transaction: 458712. LKR 900.00 at DARAZ",
            "458712. Do not share your OTP with anyone. LKR 900.00 at DARAZ",
            "458712 - please do not share this OTP. LKR 900.00 at DARAZ",
            "Your code: 458712. Never share this OTP. LKR 900.00 at DARAZ",
            "Do not share this OTP. Ref: 112233. Your OTP is 458712 for LKR 900.00",
        ).forEach { assertEquals(it, Reason.OTP, NotPayment.reason(it)) }
    }

    @Test fun realPaymentsPassEvenWhenTheyMentionADueDate() {
        assertNull(NotPayment.reason("POS/ATM Transaction Rs 1,250.00 From A/C No XXXXXXXXXX345. Balance available Rs 48,300.50 - Thank you for banking with BOC"))
        assertNull(NotPayment.reason("LKR 368.77 Savings Interest was credited to your savings account no 009XXXXXX678"))
        assertNull(NotPayment.reason("Rs 3,450.00 paid for your Dialog bill due on 20/12/2026. Thank you"))
        assertNull(NotPayment.reason("Your card ending 4521 was used for LKR 900.00 at CARGILLS FOOD CITY. Avl Bal LKR 40,000.00"))
    }
}
