package com.balanz.core.sms

import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.rules.MinedType
import com.balanz.core.rules.RuleResult
import com.balanz.core.rules.TemplateMiner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// wording seen from sri lankan banks with invented values, set up the way a new bank is
@RunWith(RobolectricTestRunner::class)
class BankWordingTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var g: TestGraph
    private var at = 1_000_000L

    @Before fun setUp() {
        g = TestGraph(tmp.root)
    }

    @After fun tearDown() = g.close()

    private val shops = listOf("KEELLS SUPER", "KFC 0421", "SPICE ASIA - DELIVERY", "COLOMBAY COLOMBO 2", "P&S", "DARAZ.LK")

    private suspend fun send(body: String) = g.pipeline.process(IncomingSms("BANK", body, ++at * 1000, at * 1000))

    private suspend fun setUpBank(bodies: List<String>): List<MinedType> {
        g.addAccount("Bank", "BANK", null, null)
        val engine = g.pipeline.buildEngine()
        val types = TemplateMiner.mine(bodies.filter { engine.evaluate("BANK", it) is RuleResult.NoMatch })
        g.rules.addAll(types.filter { it.problem == null && it.directionClear }.mapIndexed { i, t -> SmsRule(name = t.name, sender = "BANK", template = t.template, direction = t.direction, priority = i) })
        return types
    }

    private fun paid(r: ProcessResult): Transaction {
        assertTrue("$r", r is ProcessResult.Recorded)
        return (r as ProcessResult.Recorded).transaction
    }

    private fun checkShops(body: (String) -> String) = runBlocking<Unit> {
        setUpBank(shops.map(body))
        (shops + listOf("ARPICO 77 KANDY", "REFUND STORE", "SALARY MART")).forEach { shop ->
            val t = paid(send(body(shop)))
            assertEquals(shop, t.merchant)
            assertEquals(TxnType.EXPENSE, t.type)
            assertEquals(1_250_50L, t.amountCents)
        }
    }

    @Test fun sampathAccount() = checkShops { "LKR 1,250.50 debited from AC **8758 via POS at $it - \n24/12/2026 10:15:00\nTo Inq Call 0112303050\nGet protected -Do not Share OTP" }

    @Test fun sampathCard() = checkShops { "Cr Crd no..**0282 Auth Pmt LKR 1,250.50 at $it Avl Bal LKR 250,000.00 Enq Call 0112300604\n- Sampath Bank 23-MAY" }

    @Test fun hnbPurchase() = checkShops { "HNB SMS ALERT: PURCHASE, Debit account:0123***4567,Location:$it, LK,Amount(Approx.):1250.50 LKR,Av.Bal:85472.75 LKR,Date:15.11.26,Time:15:43, Hot Line:0112462462" }

    @Test fun hnbOnline() = checkShops { "HNB SMS ALERT:INTERNET, Account:0123***4567,Location:$it, LK,Amount(Approx.):1250.50 LKR,Av.Bal:80609.42 LKR,Date:15.11.26,Time:19:14, Hot Line:0112462462" }

    @Test fun commercialBank() = checkShops { "Dear Cardholder, Purchase at $it LK for LKR 1,250.50 on 27/09/26 09:32 PM has been authorised on your debit card ending #5555." }

    @Test fun nationsTrust() = checkShops { "Transaction Approved on your Card 123456******5678 for LKR 1250.50 at $it Available Bal LKR 16730.45  Call 0114315315 for any inquiry." }

    @Test fun ndb() = checkShops { "LKR 1,250.50 debited from AC XXXXXXXX7497 as POS TXN on 30 Jul 2026 22:28 at $it. Avl Bal 2,582.08 Call 94112448888 for info" }

    @Test fun nsb() = checkShops { "Dear Customer,LKR 1,250.50 Debited from your A/c XXXXXXXX3344 on 24/07/2026 at 14:20. AvlBal LKR 9,437.61. @ $it. ATM POS Transaction.Thank you for banking with us.Call Centre 1972." }

    @Test fun peoplesBank() = checkShops { "LKR 1,250.50 debited from A/C ...5566 at $it on 24/07/2026. Bal LKR 44,500.00" }

    @Test fun hsbc() = checkShops { "Txn auth amt LKR1,250.50 on card ending 7788 at $it on 24/07/26" }

    @Test fun merchantLabel() = checkShops { "Txn approved. Amount: LKR 1,250.50 Merchant: $it Card: XXXX1234 Avl Bal: LKR 5,100.00" }

    @Test fun moneyComingInIsMoneyIn() = runBlocking<Unit> {
        val credit = "Credit for Rs. 25,000.00 to A/C #1234 on 03/10/26."
        val deposit = "We wish to confirm a CRM Deposit at 14:20 for LKR. 10,000.00 through COLOMBO BRANCH to your account ********1234"
        val sampath = "LKR 5,000.00 credited to AC **8758 for PICKME - 37419306\n22/05/2026 23:36:52\nTo Inq Call 0112303050\nGet protected -Do not Share OTP"
        setUpBank(listOf(credit, deposit, sampath))
        assertEquals(listOf(25_000_00L, 10_000_00L, 5_000_00L), listOf(credit, deposit, sampath).map { b -> paid(send(b)).also { assertEquals(TxnType.INCOME, it.type) }.amountCents })
    }

    @Test fun aTransferShortenedToTrfIsMoneyOut() = runBlocking<Unit> {
        val body = "CEFTS trf of LKR 5,000.00 from account ...1234 Ref TXN00002"
        setUpBank(listOf(body))
        assertEquals(TxnType.EXPENSE, paid(send(body)).type)
    }

    @Test fun aWithdrawalReceiptWithAFeeIsRead() = runBlocking<Unit> {
        fun receipt(amount: String, branch: String, fee: String) = "HNB ATM Withdrawal e-Receipt\nAmt(Approx.):  $amount LKR\nA/C: 0123***4567\nTxn Fee: ${fee}LKR\nLocation: $branch, LKA\nTerm ID: 001234\nDate: 15.11.26 Time:14:29\nTxn No: 1234567890\nAvl Bal: 91518.75 LKR\nHotline:94112462462"
        setUpBank(listOf(receipt("1000.00", "HNB BRANCH 01", "5.00"), receipt("5000.00", "HNB KANDY", "5.00")))
        val t = paid(send(receipt("2000.00", "HNB GALLE", "30.00")))
        assertEquals(2_000_00L, t.amountCents)
        assertEquals(91_518_75L, t.balanceAfterCents)
    }

    @Test fun anOverdrawnBalanceIsBelowZero() = runBlocking<Unit> {
        fun body(amount: String, balance: String) = "LKR $amount debited from A/C ...5566 at KEELLS on 24/07/2026. Bal LKR $balance"
        val types = setUpBank(listOf(body("100.00", "50.00"), body("250.00", "-200.00")))
        assertEquals(1, types.size)
        assertEquals(50_00L, paid(send(body("100.00", "50.00"))).balanceAfterCents)
        val r = send(body("250.00", "-200.00")) as ProcessResult.Recorded
        assertEquals(-200_00L, r.transaction.balanceAfterCents)
        assertNull(r.inferred)
    }

    @Test fun aMessageDatedInTheFutureDoesNotFreezeTheBalance() = runBlocking<Unit> {
        g.addAccount("Bank", "BANK", null, null)
        cardRule()
        val now = 1_000_000_000L
        val year = 365 * 24 * 60 * 60_000L
        g.pipeline.process(IncomingSms("BANK", card("KEELLS", balance = "900.00"), now + year, now))
        g.pipeline.process(IncomingSms("BANK", card("ODEL", balance = "800.00"), now + 60_000, now + 60_000))
        assertEquals(800_00L, g.accounts.forSender("BANK").single().balanceCents)
        assertEquals(2, g.transactions.observeRecent(9).first().size)
    }

    @Test fun payingACardBillIsNotSpending() = runBlocking<Unit> {
        val body = "Thank you for your payment of LKR 57,018.67 made to Card # 123456*****1234 on 27-06-2026."
        assertEquals(Direction.IGNORE, setUpBank(listOf(body)).single().direction)
        assertEquals(ProcessResult.Ignored, send(body))
    }

    @Test fun codesAreBlockedHoweverTheyAreWorded() = runBlocking<Unit> {
        val codes = listOf(
            "Your OTP for online purchase of LKR 99,999.00 at DARAZ.LK is 445566. Do not share this code.",
            "445566 is your one time password for the transaction of LKR 8,500.00 at KEELLS on card ending 1234. Do not share.",
            "Your security code for the LKR 8,500.00 card verification is 445566. Never share this code.",
            "Use 789123 to authorise your purchase of LKR 8,999.00 at DARAZ.LK with card ending 1234. Valid 10 min.",
            "PaySecure: Verify LKR 8,999.00 purchase at DARAZ.LK with card ending 1234. Code: 789123. Valid 10 min.",
            "OTP 445566 for card 1234 transaction LKR 25,000.00. Never share this code.",
            "LKR 5,000.00 will be debited from A/C XXXX1234. OTP is 445566. Do not share OTP",
            "445566 - your OTP to pay LKR 900.00 from A/C XXXX1234",
            "Your verification code is 445 566 for the payment of LKR 900.00 from A/C XXXX1234",
        )
        setUpBank(codes)
        codes.forEach { assertEquals(it, ProcessResult.Blocked, send(it)) }
        assertTrue(g.unmatched.forSenderOldestFirst("BANK").isEmpty())
    }

    @Test fun aPaymentWithAReferenceAfterTheCodeWarningIsKept() = runBlocking<Unit> {
        g.addAccount("Bank", "BANK", null, null)
        g.rules.save(SmsRule(sender = "BANK", name = "Debit", template = "LKR {amount} debited from A/C {account} at {merchant} on {*}. Never share your OTP. Ref: {*}", direction = Direction.OUT))
        val t = paid(send("LKR 2,500.00 debited from A/C XXXX1234 at KEELLS SUPER on 01/01/27. Never share your OTP. Ref: 458712"))
        assertEquals(2_500_00L, t.amountCents)
        assertEquals("KEELLS SUPER", t.merchant)
        assertEquals(ProcessResult.Blocked, send("Never share this OTP: 458712 for LKR 2,500.00 from A/C XXXX1234"))
    }

    @Test fun aNewBankThatWarnsAboutCodesIsStillNoticed() = runBlocking<Unit> {
        assertTrue(send("LKR 4,025.00 debited from AC **8758 via POS at KEELLS - Get protected -Do not Share OTP") is ProcessResult.NewSender)
        assertTrue(send("Cr Crd no..**0282 Auth Pmt LKR 2,100.00 at PROMO CITY Avl Bal LKR 250,000.00") is ProcessResult.NewSender)
    }

    private suspend fun cardRule() {
        g.rules.save(SmsRule(sender = "BANK", name = "Card", template = "Card purchase alert: LKR {amount} at {merchant} from A/C {account}. Balance LKR {balance}", direction = Direction.OUT))
    }

    private fun card(shop: String, amount: String = "LKR 100.00", balance: String = "900.00") = "Card purchase alert: $amount at $shop from A/C XXXX4821. Balance LKR $balance"

    @Test fun wordsInsideAShopNameDoNotStopAPayment() = runBlocking<Unit> {
        g.addAccount("Bank", "BANK", null, null)
        cardRule()
        listOf("BOWLING PIN CLUB", "OTP CAFE", "PASSWORD BOOKS", "PROMO CITY", "THE PENDING SHOP", "ON HOLD RECORDS", "RECONNECT MOBILE", "REFUND STORE", "DEPOSIT BOTTLES", "24.99 STORE", "WIN A CAR WASH", "CONGRATULATIONS CARDS")
            .forEach { assertEquals(it, paid(send(card(it))).merchant) }
    }

    @Test fun aStatusAfterTheShopStillStopsThePayment() = runBlocking<Unit> {
        g.addAccount("Bank", "BANK", null, null)
        g.rules.save(SmsRule(sender = "BANK", name = "Card", template = "Purchase of LKR {amount} on card {account} at {merchant}", direction = Direction.OUT))
        listOf("KEELLS was declined", "KEELLS DECLINED", "KEELLS is pending", "KEELLS reversed", "KEELLS REVERSAL", "KEELLS pending approval", "KEELLS SUPER DECLINED - INSUFFICIENT FUNDS", "ABC STORE PENDING AUTHORISATION").forEach {
            assertTrue(it, send("Purchase of LKR 100.00 on card XXXX4821 at $it") is ProcessResult.Unmatched)
        }
    }

    @Test fun foreignMoneyWaitsForTheRupeeAmount() = runBlocking<Unit> {
        g.addAccount("Bank", "BANK", null, null)
        cardRule()
        val t = paid(send(card("NETFLIX.COM", "USD 40.00")))
        assertEquals(0L, t.amountCents)
        assertEquals("USD 40.00", t.note)
        assertEquals(TxnStatus.PENDING, t.status)
        g.transactions.keepWithoutReview(listOf(t.id))
        assertEquals(0, g.transactions.confirmPendingBefore(Long.MAX_VALUE))
        assertEquals(TxnStatus.PENDING, g.transactions.get(t.id)!!.status)
    }

    @Test fun foreignMoneyIsWorkedOutFromTheBalance() = runBlocking<Unit> {
        g.addAccount("Bank", "BANK", null, null)
        cardRule()
        send(card("KEELLS", balance = "20,000.00"))
        val r = send(card("NETFLIX.COM", "USD 12.50", "16,000.00")) as ProcessResult.Recorded
        assertEquals(4_000_00L, r.transaction.amountCents)
        assertEquals("USD 12.50", r.transaction.note)
        assertEquals(TxnStatus.PENDING, r.transaction.status)
        assertNull(r.inferred)
        assertEquals(2, g.transactions.observeRecent(9).first().size)
    }

    @Test fun aCurrencyWrittenAfterTheAmountIsNoticed() = runBlocking<Unit> {
        fun body(amount: String) = "HNB SMS ALERT:INTERNET, Account:0123***4567,Location:Demo Online Store, US,Amount(Approx.):$amount,Date:16.11.26,Time:17:39, Hot Line:0112462462"
        setUpBank(listOf(body("550.00 LKR"), body("900.00 LKR")))
        // a foreign message among the samples must not spoil the rupee ones
        assertTrue(TemplateMiner.mine(listOf(body("550.00 LKR"), body("900.00 LKR"), body("12.50 USD"))).all { it.problem == null })
        val t = paid(send(body("12.50 USD")))
        assertEquals(0L, t.amountCents)
        assertEquals("USD 12.50", t.note)
    }
}
