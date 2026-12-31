package com.balanz.core.rules

import com.balanz.core.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulePacksTest {

    private val senders = listOf("NationsSMS", "HNB", "PeoplesBank", "PeoplesCard")
    private val engine = RuleEngine(senders.flatMap { RulePacks.forSender(it, interestCategoryId = 10) }, Settings.DEFAULT_BLOCK_KEYWORDS)

    private fun read(sender: String, body: String): RuleResult.Matched {
        val r = engine.evaluate(sender, body)
        assertTrue("$r for $body", r is RuleResult.Matched)
        return r as RuleResult.Matched
    }

    private fun check(sender: String, body: String, rule: String, amount: Long, balance: Long?, tail: String, shop: String? = null) {
        val r = read(sender, body)
        assertEquals(body, listOf(rule, amount, balance, tail, shop), listOf(r.rule.name, r.amountCents, r.balanceCents, r.accountTail, r.merchant))
    }

    private fun ignored(sender: String, body: String) = assertEquals(body, RuleResult.Ignored, engine.evaluate(sender, body))

    @Test fun nationsTrust() {
        val end = "Call 0110000000 for any inquiry."
        check("NationsSMS", "ONLINE FUND TRF VIA CEFTS was performed on your Account No. 2001xxxx4321 for LKR 5000.00 CR. Current Bal LKR 55660.94 $end", "Transfer in", 500_000, 5_566_094, "4321")
        check("NationsSMS", "Other Bank Transfer (CEFTS) was performed on your Account No. 2001xxxx4321 for LKR 500.00 DR. Current Bal LKR 54897.21 $end", "Transfer out", 50_000, 5_489_721, "4321")
        check("NationsSMS", "A TRANSACTION of LKR 595.33 was approved on your A/C No. 200100****321 at KEELLS SUPER - TYRE JU   KELANIY. Current Bal LKR 51160.94", "Debit card", 59_533, 5_116_094, "321", "KEELLS SUPER - TYRE JU KELANIY")
        check("NationsSMS", "Transaction Approved on your Card 123456******1234 for LKR 771.51 at PICKME RIDE Available Bal LKR 16730.45  $end", "Credit card", 77_151, 1_673_045, "1234", "PICKME RIDE")
        check("NationsSMS", "Thank you for your payment of LKR 57,018.67 made to Card # 123456*****1234 on 27-06-2026.", "Card bill received", 5_701_867, null, "1234")
    }

    @Test fun nationsTrustNoticesAreNotPayments() {
        ignored("NationsSMS", "Dear Customer, Funds successfully transferred! 2001XXXXX321 to Bank of Ceylon for LKR 500.00 on 28 December 2026 02:45 PM.")
        ignored("NationsSMS", "Dear Customer,Fixed Deposit Liquidation/Redemption Notice for account number 3001*********** is available on Nations E-Box.Please visit the Nations Trust Bank website and access Nations E-Box.Thank you.")
    }

    @Test fun hnb() {
        val end = "Protect from scams *DO NOT SHARE ACCOUNT DETAILS /OTP* Hotline 0110000000"
        check("HNB", "LKR 10,025.00 debited to Ac No:01111XXXXX33 on 04/09/25 17:20:15 Reason:MB:Nimal Bal:LKR 6,597.54 $end", "Money out", 1_002_500, 659_754, "33")
        check("HNB", "LKR 5,000.00 credited to Ac No:01111XXXXX33 on 04/09/25 17:20:15 Reason:MB:Nimal Bal:LKR 11,597.54 $end", "Money in", 500_000, 1_159_754, "33")
        check("HNB", "LKR .41 credited to Ac No:01111XXXXX33 on 29/07/26 22:20:19 Reason:01111XXXXX33:Int.Pd:01-06 to 01-07 Bal:LKR 276.43 $end", "Interest", 41, 27_643, "33")
        check("HNB", "A Transaction for LKR 25.00 has been debit ed to Ac No:01111XXXXX33 on 05/09/25 05:31:18 .\nRemarks :HNB Alert Charges.Bal: LKR 6,572.54", "Charges", 2_500, 657_254, "33")
        check("HNB", "HNB SMS ALERT: PURCHASE, Debit account:0111***4833,Location:LANKA FILLING STATION, LK,Amount(Approx.):520.00 LKR,Av.Bal:945.00 LKR,Date:28.04.26,Time:00:37, Hot Line:0110000000", "Debit card", 52_000, 94_500, "4833", "LANKA FILLING STATION")
        check("HNB", "TRANSACTION REVERSAL, Credit account:0111***4833,Location:PickMe Ride, LK,Amount:110.00 LKR,Av.Bal:276.02 LKR,Date:09.07.26,Time:14:31, Hot Line:0110000000", "Reversal", 11_000, 27_602, "4833", "PickMe Ride")
        check("HNB", "HNB ATM Withdrawal e-Receipt\nAmt(Approx.):  15000.00 LKR\nA/C: 0111***4833\nTxn Fee: 30.00LKR\nLocation: SOME BANK         , LKA\nTerm ID: 1\nDate: 02.06.25 Time:17:05\nTxn No: 2\nAvl Bal: 4592.86 LKR", "ATM", 1_500_000, 459_286, "4833", "SOME BANK")
        check("HNB", "HNB Credit Card **1234 :KEELLS SUPER (Apprx) LKR 3,450.00 (14-Sep-2026 06:42:10 PM) Av.Bal : LKR 120,550.00", "Credit card", 345_000, 12_055_000, "1234", "KEELLS SUPER")
    }

    @Test fun hnbForeignPaymentIsNotReadAsRupees() {
        val r = read("HNB", "HNB SMS ALERT:INTERNET, Account:0111***4833,Location:Some App, US,Amount(Approx.):53.42 USD,Av.Bal:1791.36 LKR,Date:05.09.25,Time:11:51, Hot Line:0110000000")
        assertEquals(listOf("USD", 5_342L, 179_136L), listOf(r.currency, r.amountCents, r.balanceCents))
    }

    @Test fun hnbNoticesAreNotPayments() {
        ignored("HNB", "HNB SMS ALERT:Transaction for Amt(Approx.):  560.00 LKR declined due to insufficient funds.Please attempt when sufficient funds are available. Account: 0111***4833,Location: PickMe Ride, LK,Avl Bal: 276.02 LKR,Date: 24.07.26, Time:06:54,Hotline:0110000000")
        ignored("HNB", "You received LKR 10,000 from NIMAL\nDo not share OTP & sensitive information with anyone.")
    }

    @Test fun peoplesBank() {
        fun moved(rest: String, rule: String, amount: Long, shop: String? = null) =
            check("PeoplesBank", "Dear Sir/Madam, Your A/C 111-2222****33 has been $rest.[Av_Bal: Rs. 5,852.68 as of SMS]", rule, amount, 585_268, "33", shop)
        moved("debited by Rs. 190.00 (POS @20:30 13/04/2026 at Lakmal Stores)", "Debit card", 19_000, "Lakmal Stores")
        moved("debited by Rs. 6,005.00 (ATM @13:34 07/04/2026 at Kandana)", "ATM", 600_500, "Kandana")
        moved("debited by Rs. 500.25 (LPAY Tfr @08:58 22/04/2026)", "Transfer out", 50_025)
        moved("debited by Rs. 25.00 (SMS charge @08:58 22/04/2026)", "Other debit", 2_500)
        moved("Credited by Rs. 12,087.03(Cash payment @21:23 05/04/2026)", "Other credit", 1_208_703)
        moved("credited by Rs. 700.50 (LPAY Tfr @13:18 05/04/2026)", "Transfer in", 70_050)
        moved("Credited (Reversal) by Rs. 0.99 (Just Pay Transaction @23:00 11/08/2026)", "Reversal", 99)
        check("PeoplesCard", "Peoples Card X-X-X-1234 trxn LKR 3,450.00 @ KEELLS SUPER. [Av.Bal: LKR 120,550.00]", "Peoples Card", 345_000, 12_055_000, "1234", "KEELLS SUPER")
    }

    // the debit message of the same payment is the one that carries the account and balance
    @Test fun peoplesBankConfirmationsAreNotSecondPayments() {
        ignored("PeoplesBank", "Mobile Payment Successful, LKR 385.00 to Dialog  Ref No 9912 on 2026-04-06 20:47:21. Call 1961")
        ignored("PeoplesBank", "Fund transfer  Successful. LKR 5,000.00 to Nimal Perera Account ****7870 on 2026-03-30 18:12:09. Call 1961")
    }

    @Test fun rulesAreValidAndNamedOnceInEveryPack() {
        senders.forEach { sender ->
            val pack = RulePacks.forSender(sender.lowercase(), interestCategoryId = 10)
            assertTrue(sender, pack.isNotEmpty())
            assertEquals(sender, pack.size, pack.map { it.name }.toSet().size)
            pack.forEach { assertEquals("$sender ${it.name}", emptyList<Any>(), RuleValidator.validate(it.template, it.direction, null, it.autoConfirm, it.defaultCategoryId)) }
        }
    }

    @Test fun hnbInterestWaitsWithoutACategory() {
        val interest = RulePacks.hnb().single { it.name == "Interest" }
        assertNull(interest.defaultCategoryId)
        assertTrue(!interest.autoConfirm)
    }

    @Test fun aWarningAboutCodesFitsAWildcardButACodeDoesNot() {
        fun holds(text: String) = TemplateCompiler.compile("Paid Rs {amount} {*}").let { TemplateCompiler.match("Paid Rs {amount} {*}", it, text) != null }
        assertTrue(holds("Paid Rs 50.00 at the shop. Do not share your OTP with anyone"))
        assertTrue(!holds("Paid Rs 50.00 with OTP 4411"))
    }

    @Test fun hnbMoneyInUnderTheCardAlertIsNotSpending() =
        check("HNB", "HNB SMS ALERT: TRANSFER, Credit account:0111***4833,Location:SOME BRANCH, LK,Amount(Approx.):520.00 LKR,Av.Bal:945.00 LKR,Date:28.04.26,Time:00:37, Hot Line:0110000000", "Card alert in", 52_000, 94_500, "4833", "SOME BRANCH")
}
