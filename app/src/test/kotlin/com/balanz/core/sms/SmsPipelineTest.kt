package com.balanz.core.sms

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CardBillFiler
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.CategoryRuleRepo
import com.balanz.core.data.DbTransaction
import com.balanz.core.data.ManualLedger
import com.balanz.core.data.RuleRepo
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.data.UnmatchedSmsRepo
import com.balanz.core.data.signedCents
import com.balanz.core.database.FixedClock
import com.balanz.core.database.inMemoryDb
import com.balanz.core.datastore.SettingsDataStore
import com.balanz.core.domain.MoneyTotals
import com.balanz.core.model.Account
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.Direction
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.RuleField
import com.balanz.core.model.RuleOp
import com.balanz.core.model.SmsRule
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.rules.RulePacks
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmsPipelineTest {

    @get:Rule val tmp = TemporaryFolder()

    private val db = inMemoryDb()
    private val clock = FixedClock(5_000)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accounts = AccountRepo(db.accountDao(), clock)
    private val categories = CategoryRepo(db, clock)
    private val rules = RuleRepo(db, clock)
    private val txns = TransactionRepo(db.transactionDao(), DbTransaction(db))
    private val unmatched = UnmatchedSmsRepo(db.unmatchedSmsDao())
    private val settings by lazy {
        SettingsRepo(SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "s.preferences_pb") }))
    }
    private val categoryRules = CategoryRuleRepo(db.categoryRuleDao(), clock)
    private val ledger = ManualLedger(txns, accounts, DbTransaction(db), clock)
    private val pipeline by lazy { SmsPipeline(accounts, txns, unmatched, rules, settings, DbTransaction(db), categoryRules, CardBillFiler(txns, accounts, settings, DbTransaction(db))) }

    @After fun tearDown() {
        db.close()
        scope.cancel()
    }

    private fun card(amount: String, balance: String) =
        "POS/ATM Transaction Rs $amount From A/C No XXXXXXXXXX345. Balance available Rs $balance - Thank you for banking with BOC"

    private fun dfOut(amount: String, balance: String) =
        "Outward CEFTS of LKR $amount was performed on your account no 009XXXXXX678. Account Balance - Rs. $balance"

    private suspend fun addAccount(name: String, sender: String?, suffix: String? = null, balance: Long? = null): Long =
        accounts.add(Account(name = name, iconKey = null, sender = sender, accountSuffix = suffix, balanceCents = balance, balanceUpdatedAt = null))

    private suspend fun sms(sender: String, body: String, at: Long) = pipeline.process(IncomingSms(sender, body, sentAt = at, receivedAt = at + 50))

    private suspend fun allTxns() = txns.observeRecent(100).first()

    @Test fun bankMessageFromANewSenderIsKeptToBecomeAnAccount() = runBlocking<Unit> {
        val r = sms("HNB", "Rs 2,500.00 debited from A/C XXXXXX4521 at KEELLS. Avl Bal Rs 40,000.00", 10_000) as ProcessResult.NewSender
        assertEquals("HNB", unmatched.get(r.id)!!.sender)
        assertEquals(ProcessResult.Duplicate, sms("HNB", "Rs 2,500.00 debited from A/C XXXXXX4521 at KEELLS. Avl Bal Rs 40,000.00", 10_000))
    }

    @Test fun messagesFromAnArchivedBankAreSkipped() = runBlocking<Unit> {
        val boc = addAccount("BOC Main", "BOC", "345")
        rules.addPack(RulePacks.boc())
        accounts.setArchived(boc, true)
        assertEquals(ProcessResult.UnknownSender, sms("BOC", card("100.00", "1,900.00"), 1_000))
        assertTrue(allTxns().isEmpty())
    }

    @Test fun otherMessagesFromUnknownSendersAreDropped() = runBlocking<Unit> {
        assertEquals(ProcessResult.UnknownSender, sms("Daraz", "Mega sale, get Rs 500 off your next order", 10_000))
        assertEquals(ProcessResult.UnknownSender, sms("Mom", "Paid Rs 500.00 for the bread", 20_000))
        assertTrue(unmatched.observeAll().first().isEmpty())
    }

    @Test fun ignoredSenderIsNeverKept() = runBlocking<Unit> {
        settings.ignoreSender("hnb")
        assertEquals(ProcessResult.UnknownSender, sms("HNB", "Rs 2,500.00 debited from A/C XXXXXX4521. Avl Bal Rs 40,000.00", 10_000))
    }

    @Test fun cardSmsCreatesPendingExpenseAndSeedsBalance() = runBlocking<Unit> {
        val boc = addAccount("BOC Main", "BOC", "345")
        rules.addPack(RulePacks.boc())

        val r = sms("BOC", card("216.48", "2,457.24"), 10_000) as ProcessResult.Recorded

        with(r.transaction) {
            assertEquals(boc, accountId)
            assertEquals(TxnType.EXPENSE, type)
            assertEquals(TxnStatus.PENDING, status)
            assertEquals(TxnSource.SMS, source)
            assertEquals(21648L, amountCents)
            assertEquals(245724L, balanceAfterCents)
            assertTrue(ruleId!! > 0)
            assertNotNull(smsHash)
        }
        assertNull(r.inferred)
        assertEquals(245724L, accounts.get(boc)!!.balanceCents)
        assertEquals(10_000L, accounts.get(boc)!!.balanceUpdatedAt)
    }

    // acceptance test from F6
    @Test fun hiddenSalaryBecomesInferredInflow() = runBlocking<Unit> {
        val boc = addAccount("BOC Main", "BOC", "345", balance = 245724)
        rules.addPack(RulePacks.boc())

        val r = sms("BOC", card("500.00", "131,957.24"), 10_000) as ProcessResult.Recorded

        val gap = r.inferred!!
        assertEquals(TxnType.UNKNOWN_IN, gap.type)
        assertEquals(TxnSource.INFERRED, gap.source)
        assertEquals(13_000_000L, gap.amountCents)
        assertEquals(5_000L, gap.windowStart)
        assertEquals(9_999L, gap.occurredAt)
        assertEquals(13195724L, accounts.get(boc)!!.balanceCents)
        assertEquals(2, allTxns().size)
    }

    @Test fun hiddenOutflowBecomesUnknownOut() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345", balance = 300000)
        rules.addPack(RulePacks.boc())
        val r = sms("BOC", card("100.00", "2,000.00"), 10_000) as ProcessResult.Recorded
        assertEquals(TxnType.UNKNOWN_OUT, r.inferred!!.type)
        assertEquals(90000L, r.inferred!!.amountCents)
    }

    @Test fun interestAutoConfirmsButTransfersStayPending() = runBlocking<Unit> {
        addAccount("Dialog", "DF-Alert", "678")
        val interest = categories.findActive("Interest", CategoryKind.INCOME)!!.id
        rules.addPack(RulePacks.dialogFinance(interestCategoryId = interest))

        val i = sms("DF-Alert", "Dear Customer, LKR 368.77 Savings Interest was credited to your savings account no 009XXXXXX678 - Dialog Finance. Account Balance - Rs. 93,213.95", 10_000) as ProcessResult.Recorded
        assertEquals(TxnStatus.CONFIRMED, i.transaction.status)
        assertEquals(interest, i.transaction.categoryId)
        assertEquals(TxnType.INCOME, i.transaction.type)

        val out = sms("DF-Alert", dfOut("6,500.00", "86,713.95"), 20_000) as ProcessResult.Recorded
        assertEquals(TxnStatus.PENDING, out.transaction.status)
    }

    @Test fun askTransferBeatsAutoConfirm() = runBlocking<Unit> {
        addAccount("Dialog", "DF-Alert", "678")
        val food = categories.findActive("Food", CategoryKind.EXPENSE)!!.id
        rules.addPack(RulePacks.dialogFinance().map { if (it.name == "CEFTS out") it.copy(defaultCategoryId = food, autoConfirm = true) else it })
        val r = sms("DF-Alert", dfOut("6,500.00", "96,713.95"), 10_000) as ProcessResult.Recorded
        assertEquals(TxnStatus.PENDING, r.transaction.status)
        assertEquals(food, r.transaction.categoryId)
    }

    @Test fun blockedMessageIsNeverStored() = runBlocking<Unit> {
        addAccount("Dialog", "DF-Alert", "678")
        val r = sms("DF-Alert", "Please use OTP 202879 to verify your transaction. Please do not share the OTP with others.", 10_000)
        assertEquals(ProcessResult.Blocked, r)
        assertTrue(unmatched.observeAll().first().isEmpty())
        assertTrue(allTxns().isEmpty())
    }

    @Test fun moneyMessageThatFitsNoRuleFromAKnownBankIsFlagged() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345")
        rules.addPack(RulePacks.boc())
        val r = sms("BOC", "Dear customer, Rs 1,000.00 was debited from your account 345 for a standing order", 10_000) as ProcessResult.Unmatched
        assertTrue(r.formatChanged)
    }

    @Test fun unknownWordingGoesToUnmatched() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345")
        val r = sms("BOC", "Your e-statement for November is ready", 10_000) as ProcessResult.Unmatched
        assertFalse(r.formatChanged)
        val row = unmatched.get(r.id)!!
        assertEquals(10_000L, row.sentAt)
        assertEquals(10_050L, row.receivedAt)
    }

    @Test fun sameMessageLiveThenImportIsSkipped() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345")
        rules.addPack(RulePacks.boc())
        assertTrue(sms("BOC", card("216.48", "2457.24"), 10_000) is ProcessResult.Recorded)

        val imported = IncomingSms("boc", card("216.48", "2457.24").replace(" From", "\nFrom"), sentAt = 10_000, receivedAt = 99_999)
        assertEquals(ProcessResult.Duplicate, pipeline.process(imported))
        assertEquals(1, allTxns().size)
    }

    @Test fun duplicateUnmatchedIsSkipped() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345")
        sms("BOC", "Your e-statement for November is ready", 10_000)
        assertEquals(ProcessResult.Duplicate, sms("BOC", "Your e-statement for November is ready", 10_000))
        assertEquals(1, unmatched.observeAll().first().size)
    }

    @Test fun olderSmsNeverReconcilesOrMovesBalance() = runBlocking<Unit> {
        clock.time = 50_000
        val boc = addAccount("BOC Main", "BOC", "345", balance = 100_000)
        rules.addPack(RulePacks.boc())

        val r = sms("BOC", card("216.48", "2,457.24"), 10_000) as ProcessResult.Recorded

        assertNull(r.inferred)
        assertEquals(100_000L, accounts.get(boc)!!.balanceCents)
        assertEquals(50_000L, accounts.get(boc)!!.balanceUpdatedAt)
        assertEquals(1, allTxns().size)
    }

    @Test fun suffixPicksAccountWhenSenderIsShared() = runBlocking<Unit> {
        addAccount("BOC Savings", "BOC", "111")
        val main = addAccount("BOC Main", "BOC", "345")
        rules.addPack(RulePacks.boc())
        val r = sms("BOC", card("216.48", "2,457.24"), 10_000) as ProcessResult.Recorded
        assertEquals(main, r.transaction.accountId)
    }

    @Test fun ambiguousAccountWaitsThenReconcilesOnAssign() = runBlocking<Unit> {
        val main = addAccount("BOC Main", "BOC", "345", balance = 100_00)
        val savings = addAccount("BOC Savings", "BOC", "111")
        rules.save(SmsRule(name = "no account", sender = "BOC", template = "Debit of Rs {amount} done. Bal Rs {balance}", direction = Direction.OUT))

        val r = sms("BOC", "Debit of Rs 10.00 done. Bal Rs 50.00", 10_000) as ProcessResult.Recorded
        assertNull(r.transaction.accountId)
        assertNull(r.inferred)
        assertEquals(100_00L, accounts.get(main)!!.balanceCents)
        assertNull(accounts.get(savings)!!.balanceCents)

        val inferred = pipeline.assignAccount(r.transaction.id, main)!!
        assertEquals(TxnType.UNKNOWN_OUT, inferred.type)
        assertEquals(40_00L, inferred.amountCents)
        assertEquals(main, txns.get(r.transaction.id)!!.accountId)
        assertEquals(50_00L, accounts.get(main)!!.balanceCents)
        assertEquals(10_000L, accounts.get(main)!!.balanceUpdatedAt)
    }

    @Test fun taughtRuleAutoConfirmsOnlyAfterThreeConfirmedPayments() = runBlocking<Unit> {
        addAccount("Sampath", "Sampath", "921")
        val food = categories.findActive("Food", CategoryKind.EXPENSE)!!.id
        rules.save(SmsRule(name = "debit", sender = "Sampath", template = "Debit Rs {amount} from AC {account} ref {*}", direction = Direction.OUT, defaultCategoryId = food, autoConfirm = true))
        val statuses = (1..4).map { i ->
            val r = sms("Sampath", "Debit Rs $i,000.00 from AC XXXX921 ref $i", i * 10_000L) as ProcessResult.Recorded
            if (r.transaction.status == TxnStatus.PENDING) txns.setCategory(r.transaction.id, food, confirm = true)
            r.transaction.status
        }
        assertEquals(listOf(TxnStatus.PENDING, TxnStatus.PENDING, TxnStatus.PENDING, TxnStatus.CONFIRMED), statuses)
    }

    @Test fun reprocessConsumesMessagesTheNewRuleReads() = runBlocking<Unit> {
        val sampath = addAccount("Sampath", "Sampath", "921")
        sms("Sampath", "Debit Rs 1,250.00 from AC XXXX921 bal Rs 48,300.50 ref 99812", 10_000)
        sms("Sampath", "Debit Rs 75.00 from AC XXXX921 bal Rs 48,225.50 ref 10001", 20_000)
        sms("Sampath", "Your card will expire soon", 30_000)
        assertEquals(3, unmatched.observeAll().first().size)

        rules.save(SmsRule(name = "debit", sender = "Sampath", template = "Debit Rs {amount} from AC {account} bal Rs {balance} ref {*}", direction = Direction.OUT))
        assertEquals(2, pipeline.reprocess("Sampath"))

        assertEquals(listOf("Your card will expire soon"), unmatched.observeAll().first().map { it.body })
        assertEquals(setOf(125000L, 7500L), allTxns().map { it.amountCents }.toSet())
        assertEquals(4822550L, accounts.get(sampath)!!.balanceCents)
        assertEquals(0, pipeline.reprocess("Sampath"))
    }

    @Test fun zeroAmountIsIgnored() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345")
        rules.addPack(RulePacks.boc())
        assertEquals(ProcessResult.Ignored, sms("BOC", card("0.00", "2,457.24"), 10_000))
        assertTrue(allTxns().isEmpty())
    }

    @Test fun transferSuggestedBetweenTwoSmsAccounts() = runBlocking<Unit> {
        addAccount("Dialog", "DF-Alert", "678")
        addAccount("Sampath", "Sampath", "921")
        rules.addPack(RulePacks.dialogFinance())
        rules.save(SmsRule(name = "credit", sender = "Sampath", template = "Credit Rs {amount} to AC {account} bal Rs {balance}", direction = Direction.IN))

        val out = sms("DF-Alert", dfOut("6,500.00", "96,713.95"), 10_000) as ProcessResult.Recorded
        assertNull(out.transfer)
        val inflow = sms("Sampath", "Credit Rs 6,500.00 to AC XXXX921 bal Rs 10,000.00", 10_000 + 10 * 60_000) as ProcessResult.Recorded

        val pair = inflow.transfer!!
        assertEquals(out.transaction.id, pair.outflow.id)
        assertEquals(inflow.transaction.id, pair.inflow.id)

        val group = txns.linkTransfer(pair.outflow.id, pair.inflow.id)
        val linked = allTxns().associateBy { it.id }
        assertEquals(TxnType.TRANSFER_OUT, linked[out.transaction.id]!!.type)
        assertEquals(TxnType.TRANSFER_IN, linked[inflow.transaction.id]!!.type)
        assertTrue(linked.values.all { it.transferGroupId == group && it.status == TxnStatus.CONFIRMED })
    }

    @Test fun transferSuggestedAgainstInferredInflow() = runBlocking<Unit> {
        addAccount("Dialog", "DF-Alert", "678")
        addAccount("BOC Main", "BOC", "345", balance = 1_000_00)
        rules.addPack(RulePacks.dialogFinance())
        rules.addPack(RulePacks.boc())

        val out = sms("DF-Alert", dfOut("6,500.00", "96,713.95"), 20_000) as ProcessResult.Recorded
        val card = sms("BOC", card("100.00", "7,400.00"), 30_000) as ProcessResult.Recorded

        assertEquals(6_500_00L, card.inferred!!.amountCents)
        assertEquals(out.transaction.id, card.transfer!!.outflow.id)
        assertEquals(card.inferred!!.id, card.transfer!!.inflow.id)
    }

    @Test fun resolveAccountRules() {
        fun a(id: Long, suffix: String?) = Account(id = id, name = "$id", iconKey = null, sender = "B", accountSuffix = suffix, balanceCents = null, balanceUpdatedAt = null)
        assertEquals(1L, SmsPipeline.resolveAccount(listOf(a(1, null)), null)!!.id)
        assertEquals(1L, SmsPipeline.resolveAccount(listOf(a(1, null)), "009678")!!.id)
        assertNull(SmsPipeline.resolveAccount(listOf(a(1, "999")), "009678"))
        assertEquals(2L, SmsPipeline.resolveAccount(listOf(a(1, "111"), a(2, "678")), "009678")!!.id)
        assertNull(SmsPipeline.resolveAccount(listOf(a(1, "111"), a(2, "678")), null))
    }

    @Test fun twoVisibleDigitsPickAnAccountOnlyWhenOneFits() {
        fun a(id: Long, suffix: String?) = Account(id = id, name = "$id", iconKey = null, sender = "B", accountSuffix = suffix, balanceCents = null, balanceUpdatedAt = null)
        fun pick(vararg accounts: Account, tail: String = "33") = SmsPipeline.resolveAccount(accounts.toList(), "111222$tail", tail)?.id
        assertEquals(1L, pick(a(1, "4433")))
        assertEquals(2L, pick(a(1, "4455"), a(2, "4433")))
        assertNull(pick(a(1, "4433"), a(2, "5533")))
        assertNull(pick(a(1, "4433"), tail = "3"))
        assertNull(pick(a(1, "4455")))
        assertNull(SmsPipeline.resolveAccount(listOf(a(1, "133"), a(2, "433")), "0111133", "33"))
    }

    @Test fun nationsTrustTransferWithItsConfirmationCountsOnce() = runBlocking<Unit> {
        val ntb = addAccount("NTB", "NationsSMS", "4321")
        rules.addPack(RulePacks.forSender("NationsSMS"))
        sms("NationsSMS", "Other Bank Transfer (CEFTS) was performed on your Account No. 2001xxxx4321 for LKR 500.00 DR. Current Bal LKR 54897.21 Call 0110000000 for any inquiry.", 10_000)
        assertEquals(ProcessResult.Ignored, sms("NationsSMS", "Dear Customer, Funds successfully transferred! 2001XXXXX321 to Bank of Ceylon for LKR 500.00 on 28 December 2026 02:45 PM.", 11_000))
        assertEquals(listOf(ntb to 50_000L), allTxns().map { it.accountId to it.amountCents })
    }

    @Test fun peoplesBankPaymentsReachTheAccountByTwoDigits() = runBlocking<Unit> {
        val main = addAccount("Peoples", "PeoplesBank", "4433")
        rules.addPack(RulePacks.forSender("PeoplesBank"))
        val r = sms("PeoplesBank", "Dear Sir/Madam, Your A/C 111-2222****33 has been debited by Rs. 190.00 (POS @20:30 13/04/2026 at Lakmal Stores).[Av_Bal: Rs. 5,852.68 as of SMS]", 10_000) as ProcessResult.Recorded
        assertEquals(main, r.transaction.accountId)
        assertEquals(585_268L, accounts.get(main)!!.balanceCents)
    }

    @Test fun amountRuleFilesAndConfirmsTheExpense() = runBlocking<Unit> {
        val boc = addAccount("BOC Main", "BOC", "345")
        rules.addPack(RulePacks.boc())
        val rent = categories.observeActive(CategoryKind.EXPENSE).first().first().id
        categoryRules.add(CategoryRule(name = "Rent", categoryId = rent, conditions = listOf(RuleCondition(RuleField.AMOUNT, RuleOp.EQ, 21648), RuleCondition(RuleField.ACCOUNT, RuleOp.IS, boc))))

        val hit = sms("BOC", card("216.48", "2,457.24"), 10_000) as ProcessResult.Recorded
        assertEquals(rent, hit.transaction.categoryId)
        assertEquals(TxnStatus.CONFIRMED, hit.transaction.status)

        val miss = sms("BOC", card("100.00", "2,357.24"), 20_000) as ProcessResult.Recorded
        assertEquals(null, miss.transaction.categoryId)
        assertEquals(TxnStatus.PENDING, miss.transaction.status)
    }

    @Test fun heldPaymentThatFitsABroadRuleWaitsForReview() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345", balance = 2_000_00)
        rules.addPack(RulePacks.boc())
        val r = sms("BOC", "POS/ATM Transaction pending Rs 1,000.00 From A/C No XXXXXXXXXX345. Balance available Rs 2,000.00", 10_000) as ProcessResult.Unmatched
        assertFalse(r.formatChanged)
        assertTrue(allTxns().isEmpty())
    }

    @Test fun categoryRuleWaitsForATaughtRuleToEarnTrust() = runBlocking<Unit> {
        addAccount("Sampath", "Sampath", "921")
        rules.save(SmsRule(name = "debit", sender = "Sampath", template = "Debit Rs {amount} from AC {account} ref {*}", direction = Direction.OUT))
        val food = categories.findActive("Food", CategoryKind.EXPENSE)!!.id
        categoryRules.add(CategoryRule(name = "Food", categoryId = food, conditions = listOf(RuleCondition(RuleField.AMOUNT, RuleOp.EQ, 1_000_00))))
        val r = sms("Sampath", "Debit Rs 1,000.00 from AC XXXX921 ref 1", 10_000) as ProcessResult.Recorded
        assertEquals(food, r.transaction.categoryId)
        assertEquals(TxnStatus.PENDING, r.transaction.status)
    }

    @Test fun autoRulesNeverOverrideATransferPrompt() = runBlocking<Unit> {
        addAccount("DF", "DF-Alert")
        rules.addPack(RulePacks.dialogFinance())
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first().id
        categoryRules.add(CategoryRule(name = "Food", categoryId = food, conditions = listOf(RuleCondition(RuleField.AMOUNT, RuleOp.EQ, 5_000_00))))
        val r = sms("DF-Alert", dfOut("5,000.00", "10,000.00"), 10_000) as ProcessResult.Recorded
        assertEquals(null, r.transaction.categoryId)
        assertEquals(TxnStatus.PENDING, r.transaction.status)
    }

    private suspend fun debitRule(sender: String = "BOC") =
        rules.save(SmsRule(name = "debit", sender = sender, template = "Debit Rs {amount} from AC {account} bal Rs {balance}", direction = Direction.OUT))

    private fun debit(amount: String, balance: String) = "Debit Rs $amount from AC XXXX345 bal Rs $balance"

    @Test fun readingAWaitingMessageRemovesTheGapItLeft() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345", balance = 10_000_00)
        rules.addPack(RulePacks.boc())
        sms("BOC", debit("1,000.00", "9,000.00"), 10_000)
        val later = sms("BOC", card("500.00", "8,500.00"), 20_000) as ProcessResult.Recorded
        assertEquals(1_000_00L, later.inferred!!.amountCents)

        debitRule()
        assertEquals(1, pipeline.reprocess("BOC"))
        assertEquals(listOf(TxnType.EXPENSE to 500_00L, TxnType.EXPENSE to 1_000_00L), allTxns().map { it.type to it.amountCents })
    }

    @Test fun aWaitingMessageThatExplainsPartOfAGapShrinksIt() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345", balance = 10_000_00)
        rules.addPack(RulePacks.boc())
        sms("BOC", debit("1,000.00", "9,000.00"), 10_000)
        sms("BOC", card("500.00", "8,200.00"), 20_000)
        debitRule()
        pipeline.reprocess("BOC")
        val gap = allTxns().single { it.source == TxnSource.INFERRED }
        assertEquals(TxnType.UNKNOWN_OUT to 300_00L, gap.type to gap.amountCents)
    }

    @Test fun twoMessagesInTheSameSecondBothMoveTheBalance() = runBlocking<Unit> {
        val boc = addAccount("BOC Main", "BOC", "345", balance = 10_000_00)
        rules.addPack(RulePacks.boc())
        sms("BOC", card("1,000.00", "9,000.00"), 10_000)
        sms("BOC", card("30.00", "8,970.00"), 10_000)
        assertEquals(8_970_00L, accounts.get(boc)!!.balanceCents)
        assertNull((sms("BOC", card("500.00", "8,470.00"), 20_000) as ProcessResult.Recorded).inferred)
    }

    @Test fun sameSecondMessagesInTheWrongOrderLeaveNoGap() = runBlocking<Unit> {
        val boc = addAccount("BOC Main", "BOC", "345", balance = 10_000_00)
        rules.addPack(RulePacks.boc())
        sms("BOC", card("30.00", "8,970.00"), 10_000)
        sms("BOC", card("1,000.00", "9,000.00"), 10_000)
        assertEquals(8_970_00L, accounts.get(boc)!!.balanceCents)
        assertTrue(allTxns().none { it.source == TxnSource.INFERRED })
    }

    @Test fun fourSavedDigitsMatchABankThatShowsThree() = runBlocking<Unit> {
        val boc = addAccount("BOC Main", "BOC", "1345")
        val df = addAccount("Dialog", "DF-Alert", "9678")
        rules.addPack(RulePacks.boc())
        rules.addPack(RulePacks.dialogFinance())
        assertEquals(boc, (sms("BOC", card("1.00", "2.00"), 10_000) as ProcessResult.Recorded).transaction.accountId)
        assertEquals(df, (sms("DF-Alert", dfOut("1.00", "2.00"), 10_000) as ProcessResult.Recorded).transaction.accountId)
    }

    @Test fun aPaymentThatFitsARuleIsKeptWhenThereIsNoAccountYet() = runBlocking<Unit> {
        rules.addPack(RulePacks.boc())
        assertTrue(sms("BOC", card("100.00", "900.00"), 10_000) is ProcessResult.NewSender)
        assertEquals(1, unmatched.observeAll().first().size)
    }

    @Test fun anArchivedAccountIsNotOfferedAsANewBank() = runBlocking<Unit> {
        rules.addPack(RulePacks.boc())
        accounts.setArchived(addAccount("BOC Main", "BOC", "345"), true)
        assertEquals(ProcessResult.UnknownSender, sms("BOC", card("100.00", "900.00"), 10_000))
    }

    @Test fun transferIsFoundWhenTheGapShowsUpDaysLater() = runBlocking<Unit> {
        addAccount("Dialog", "DF-Alert", "678")
        addAccount("BOC Main", "BOC", "345", balance = 1_000_00)
        rules.addPack(RulePacks.dialogFinance())
        rules.addPack(RulePacks.boc())
        val out = sms("DF-Alert", dfOut("6,500.00", "96,713.95"), 20_000) as ProcessResult.Recorded
        val card = sms("BOC", card("100.00", "7,400.00"), 2 * 24 * 3_600_000L) as ProcessResult.Recorded
        assertEquals(out.transaction.id, card.transfer?.outflow?.id)
    }

    @Test fun deletedAndDismissedMessagesStayGone() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345")
        rules.addPack(RulePacks.boc())
        val r = sms("BOC", card("100.00", "900.00"), 10_000) as ProcessResult.Recorded
        txns.delete(r.transaction.id)
        assertEquals(ProcessResult.Duplicate, sms("BOC", card("100.00", "900.00"), 10_000))
    }

    private suspend fun bocWithCardRule(balance: Long): Long {
        val boc = addAccount("BOC Main", "BOC", "345", balance = balance)
        rules.addPack(RulePacks.boc())
        rules.save(SmsRule(name = "no balance", sender = "BOC", template = "Card payment of Rs {amount} done", direction = Direction.OUT))
        return boc
    }

    @Test fun aPaymentWithNoBalanceIsNotAskedAboutAgain() = runBlocking<Unit> {
        bocWithCardRule(1_000_00)
        sms("BOC", "Card payment of Rs 200.00 done", 6_000)
        val r = sms("BOC", card("300.00", "500.00"), 7_000) as ProcessResult.Recorded
        assertNull(r.inferred)
        assertEquals(2, allTxns().size)
    }

    @Test fun aHandEntryInAnSmsBankIsNotAskedAboutAgain() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        txns.insert(com.balanz.core.model.Transaction(accountId = boc, type = TxnType.TRANSFER_OUT, amountCents = 200_00, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 6_000))
        val r = sms("BOC", card("300.00", "500.00"), 7_000) as ProcessResult.Recorded
        assertNull(r.inferred)
        assertNull(r.transaction.possibleDuplicateOf)
    }

    @Test fun anSmsForAPaymentAlreadyTypedInIsFlagged() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        val hand = txns.insert(com.balanz.core.model.Transaction(accountId = boc, type = TxnType.EXPENSE, amountCents = 300_00, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 6_000))
        val r = sms("BOC", card("300.00", "700.00"), 7_000) as ProcessResult.Recorded
        assertNull(r.inferred)
        assertEquals(hand, r.transaction.possibleDuplicateOf)
        assertEquals(TxnStatus.PENDING, r.transaction.status)
    }

    @Test fun anSmsThatArrivesLateShrinksTheGapItWasPartOf() = runBlocking<Unit> {
        bocWithCardRule(1_000_00)
        val gap = (sms("BOC", card("300.00", "500.00"), 10_000) as ProcessResult.Recorded).inferred!!
        assertEquals(200_00L, gap.amountCents)

        sms("BOC", "Card payment of Rs 150.00 done", 8_000)
        assertEquals(50_00L, txns.get(gap.id)!!.amountCents)
        sms("BOC", "Card payment of Rs 50.00 done", 8_500)
        assertNull(txns.get(gap.id))
        assertEquals(500_00L, accounts.get(txns.all().first().accountId!!)!!.balanceCents)
    }

    @Test fun aLateSmsForAGapAlreadyExplainedIsFlaggedNotCountedTwice() = runBlocking<Unit> {
        bocWithCardRule(1_000_00)
        val gap = (sms("BOC", card("300.00", "500.00"), 10_000) as ProcessResult.Recorded).inferred!!
        txns.confirmCategory(gap.id, categories.findActive("Food", CategoryKind.EXPENSE)!!)

        val late = sms("BOC", "Card payment of Rs 200.00 done", 8_000) as ProcessResult.Recorded
        assertEquals(gap.id, late.transaction.possibleDuplicateOf)
        assertEquals(TxnStatus.PENDING, late.transaction.status)
        assertEquals(200_00L, txns.get(gap.id)!!.amountCents)
    }

    @Test fun aBalanceFromBeforeThePaymentLeavesNoGapsBehind() = runBlocking<Unit> {
        val df = addAccount("Dialog", "DF-Alert", "678", balance = 50_000_00)
        rules.addPack(RulePacks.dialogFinance())
        sms("DF-Alert", dfOut("6,500.00", "50,000.00"), 10_000)
        val next = sms("DF-Alert", dfOut("17,500.00", "26,000.00"), 20_000) as ProcessResult.Recorded

        assertNull(next.inferred)
        assertEquals(listOf(17_500_00L, 6_500_00L), allTxns().map { it.amountCents })
        assertEquals(26_000_00L, accounts.get(df)!!.balanceCents)
    }

    @Test fun moneyInThatEqualsThePaymentIsKeptWhenTheNextBalanceAgrees() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345", balance = 10_000_00)
        rules.addPack(RulePacks.boc())
        sms("BOC", card("7,000.00", "10,000.00"), 10_000)
        sms("BOC", card("100.00", "9,900.00"), 20_000)
        assertEquals(listOf(TxnType.UNKNOWN_IN to 7_000_00L), allTxns().filter { it.source == TxnSource.INFERRED }.map { it.type to it.amountCents })
    }

    @Test fun oppositeGapsThatAreNotAStaleBalanceBothStay() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345", balance = 10_000_00)
        rules.addPack(RulePacks.boc())
        sms("BOC", card("100.00", "12,900.00"), 10_000)
        sms("BOC", card("100.00", "9,800.00"), 20_000)
        assertEquals(2, allTxns().count { it.source == TxnSource.INFERRED })
    }

    @Test fun aTransferWithAChargeIsSuggested() = runBlocking<Unit> {
        addAccount("BOC Main", "BOC", "345")
        addAccount("Dialog", "DF-Alert", "678")
        rules.addPack(RulePacks.boc())
        rules.addPack(RulePacks.dialogFinance())
        val inflow = sms("DF-Alert", "Inward CEFTS of LKR 7,000.00 was performed on your account no 009XXXXXX678. Account Balance - Rs. 60,000.00", 10_000) as ProcessResult.Recorded
        val out = sms("BOC", "CEFT Transfer Debit Rs 7025.00 From A/C No XXXXXXXXXX345. Balance available Rs 1000.00 - Thank you", 10_000 + 16 * 60_000) as ProcessResult.Recorded
        assertEquals(inflow.transaction.id, out.transfer?.inflow?.id)
    }

    @Test fun theSameTextSentTwiceIsAskedAboutAndInventsNothing() = runBlocking<Unit> {
        addAccount("BOC", "BOC", "345")
        rules.addPack(RulePacks.boc())
        val body = card("999.99", "9,000.01")
        val first = pipeline.process(IncomingSms("BOC", body, 100_000, 100_000)) as ProcessResult.Recorded
        val again = pipeline.process(IncomingSms("BOC", body, 160_000, 160_000)) as ProcessResult.Recorded

        assertEquals(first.transaction.id, again.transaction.possibleDuplicateOf)
        assertNull(again.inferred)
        assertEquals(2, txns.all().size)
        val next = pipeline.process(IncomingSms("BOC", card("100.00", "8,900.01"), 200_000, 200_000)) as ProcessResult.Recorded
        assertNull(next.inferred)
    }

    @Test fun anOldMessageSentAgainDoesNotMoveTheBalanceBack() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_100_00)
        sms("BOC", card("100.00", "1,000.00"), 10_000)
        sms("BOC", card("100.00", "900.00"), 20_000)
        sms("BOC", card("100.00", "1,000.00"), 30_000)
        assertEquals(900_00L, accounts.get(boc)!!.balanceCents)
        assertNull((sms("BOC", card("100.00", "800.00"), 40_000) as ProcessResult.Recorded).inferred)
    }

    @Test fun deletingTheFirstOfTwoEqualMessagesLeavesTheOtherInItsPlace() = runBlocking<Unit> {
        bocWithCardRule(1_000_00)
        val first = sms("BOC", card("100.00", "900.00"), 10_000) as ProcessResult.Recorded
        val again = sms("BOC", card("100.00", "900.00"), 20_000) as ProcessResult.Recorded
        val third = sms("BOC", card("100.00", "900.00"), 30_000) as ProcessResult.Recorded
        ledger.delete(first.transaction.id)

        assertNull(txns.get(again.transaction.id)!!.possibleDuplicateOf)
        assertEquals(10_000L, txns.get(again.transaction.id)!!.occurredAt)
        assertEquals(again.transaction.id, txns.get(third.transaction.id)!!.possibleDuplicateOf)
        assertNull((sms("BOC", card("100.00", "800.00"), 40_000) as ProcessResult.Recorded).inferred)
    }

    private suspend fun typedIn(account: Long, cents: Long, at: Long) = ledger.save(
        Transaction(accountId = account, type = TxnType.EXPENSE, amountCents = cents, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = at),
    )

    private suspend fun gaps() = txns.all().filter { it.source == TxnSource.INFERRED }.map { it.signedCents }

    private suspend fun spent() = MoneyTotals.countable(txns.all()).filter { it.type == TxnType.EXPENSE }.sumOf { it.amountCents }

    @Test fun aHandEntryDatedAfterItsSmsIsNotAskedAboutAgain() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        typedIn(boc, 300_00, 12_000)
        sms("BOC", card("300.00", "700.00"), 10_000)
        sms("BOC", card("100.00", "600.00"), 20_000)
        assertEquals(emptyList<Long>(), gaps())
        assertEquals(400_00L, spent())
    }

    @Test fun aHandEntryTheBankWasSlowToReportLeavesNoMoneyInBehind() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        typedIn(boc, 300_00, 10_000)
        sms("BOC", card("100.00", "900.00"), 15_000)
        assertEquals(listOf(300_00L), gaps())
        sms("BOC", card("300.00", "600.00"), 20_000)
        assertEquals(emptyList<Long>(), gaps())
        assertEquals(400_00L, spent())
    }

    @Test fun aLateSmsForAHandEntryDoesNotShrinkTheGapTwice() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        sms("BOC", card("100.00", "500.00"), 20_000)
        typedIn(boc, 250_00, 10_000)
        assertEquals(listOf(-150_00L), gaps())
        sms("BOC", card("250.00", "750.00"), 10_500)
        assertEquals(listOf(-150_00L), gaps())
    }

    @Test fun aSecondPaymentOfTheSameAmountIsNotTakenForTheHandEntryToo() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        val hand = typedIn(boc, 100_00, 9_000)
        val first = sms("BOC", card("100.00", "900.00"), 10_000) as ProcessResult.Recorded
        val second = sms("BOC", card("100.00", "800.00"), 20_000) as ProcessResult.Recorded
        assertEquals(hand, first.transaction.possibleDuplicateOf)
        assertNull(second.transaction.possibleDuplicateOf)
        assertEquals(200_00L, spent())

        ledger.delete(first.transaction.id)
        val third = sms("BOC", card("100.00", "700.00"), 30_000) as ProcessResult.Recorded
        assertNull(third.transaction.possibleDuplicateOf)
        assertEquals(300_00L, spent())
        assertEquals(emptyList<Long>(), gaps())
    }

    @Test fun theClosestPaymentIsTakenForTheHandEntry() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        val hand = typedIn(boc, 100_00, 20_500)
        val first = sms("BOC", card("100.00", "900.00"), 10_000) as ProcessResult.Recorded
        val own = sms("BOC", card("100.00", "800.00"), 20_000) as ProcessResult.Recorded
        assertNull(txns.get(first.transaction.id)!!.possibleDuplicateOf)
        assertEquals(hand, own.transaction.possibleDuplicateOf)
        assertEquals(200_00L, spent())

        // if it was not that one the other is asked about, and after both the hand entry is a payment of its own
        txns.clearDuplicate(own.transaction.id)
        assertEquals(hand, txns.get(first.transaction.id)!!.possibleDuplicateOf)
        assertEquals(200_00L, spent())
        txns.clearDuplicate(first.transaction.id)
        assertTrue(txns.all().none { it.possibleDuplicateOf != null })
        assertEquals(300_00L, spent())
    }

    @Test fun keepingBothExplainsTheGapTheSecondPaymentLeft() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        typedIn(boc, 100_00, 9_000)
        val r = sms("BOC", card("100.00", "800.00"), 10_000) as ProcessResult.Recorded
        assertEquals(listOf(-100_00L), gaps())
        txns.clearDuplicate(r.transaction.id)
        assertEquals(emptyList<Long>(), gaps())
        assertEquals(200_00L, spent())
    }

    @Test fun keepingBothWorksForABankThatPrintsNoBalance() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        typedIn(boc, 100_00, 9_000)
        val r = sms("BOC", "Card payment of Rs 100.00 done", 10_000) as ProcessResult.Recorded
        sms("BOC", card("50.00", "750.00"), 20_000)
        assertEquals(listOf(-100_00L), gaps())
        txns.clearDuplicate(r.transaction.id)
        assertEquals(emptyList<Long>(), gaps())
        assertEquals(250_00L, spent())
    }

    @Test fun deletingTheHandEntryCountsItsSmsInstead() = runBlocking<Unit> {
        val boc = bocWithCardRule(1_000_00)
        val hand = typedIn(boc, 300_00, 9_000)
        val r = sms("BOC", card("300.00", "700.00"), 10_000) as ProcessResult.Recorded
        ledger.delete(hand)
        assertNull(txns.get(r.transaction.id)!!.possibleDuplicateOf)
        assertEquals(300_00L, spent())
        sms("BOC", card("100.00", "600.00"), 20_000)
        assertEquals(emptyList<Long>(), gaps())
    }

    @Test fun lateMessagesForADeletedGapAreNotTakenForEachOther() = runBlocking<Unit> {
        bocWithCardRule(1_000_00)
        val gap = (sms("BOC", card("300.00", "500.00"), 10_000) as ProcessResult.Recorded).inferred!!
        txns.confirmCategory(gap.id, categories.findActive("Food", CategoryKind.EXPENSE)!!)
        val late = listOf("150.00" to 8_000L, "50.00" to 8_500L).map { (amount, at) -> sms("BOC", "Card payment of Rs $amount done", at) as ProcessResult.Recorded }
        ledger.delete(gap.id)
        assertTrue(late.all { txns.get(it.transaction.id)!!.possibleDuplicateOf == null })
    }

    @Test fun theSamePaymentDaysLaterIsItsOwn() = runBlocking<Unit> {
        addAccount("BOC", "BOC", "345")
        rules.addPack(RulePacks.boc())
        val body = card("50.00", "900.00")
        val day = 24 * 3_600_000L
        pipeline.process(IncomingSms("BOC", body, day, day))
        val later = pipeline.process(IncomingSms("BOC", body, 4 * day, 4 * day)) as ProcessResult.Recorded
        assertNull(later.transaction.possibleDuplicateOf)
        assertEquals(TxnType.UNKNOWN_IN, later.inferred!!.type)
    }

    @Test fun aRepeatedMessageIsStillAskedAboutAfterOlderOnesAreKept() = runBlocking<Unit> {
        addAccount("BOC", "BOC", "345")
        rules.addPack(RulePacks.boc())
        val body = card("999.99", "9,000.01")
        val first = pipeline.process(IncomingSms("BOC", body, 100_000, 100_000)) as ProcessResult.Recorded
        val again = pipeline.process(IncomingSms("BOC", body, 160_000, 160_000)) as ProcessResult.Recorded

        txns.keepWithoutReview(listOf(first.transaction.id, again.transaction.id))
        txns.confirmPendingBefore(200_000)

        assertEquals(TxnStatus.CONFIRMED, txns.get(first.transaction.id)!!.status)
        assertEquals(TxnStatus.PENDING, txns.get(again.transaction.id)!!.status)
        assertEquals(999_99L, MoneyTotals.of(MoneyTotals.countable(txns.all())).outCents)
    }

    @Test fun anAdvertFromTheBankIsNotKept() = runBlocking<Unit> {
        addAccount("BOC", "BOC", "345")
        rules.addPack(RulePacks.boc())
        assertEquals(ProcessResult.Ignored, sms("BOC", "Switch to our new app today. Download it from Play Store or App Store", 10_000))
        assertTrue(unmatched.observeAll().first().isEmpty())
    }

    private suspend fun bankRules(sender: String = "Sampath") = listOf(
        SmsRule(name = "debit", sender = sender, template = "Debit Rs {amount} from AC {account} bal Rs {balance}", direction = Direction.OUT),
        SmsRule(name = "shop", sender = sender, template = "Paid Rs {amount} at {merchant} from AC {account} bal Rs {balance}", direction = Direction.OUT),
        SmsRule(name = "refund", sender = sender, template = "Refund Rs {amount} from {merchant} to AC {account} bal Rs {balance}", direction = Direction.IN),
    ).forEach { rules.save(it) }

    @Test fun anAccountPickedLaterStillFindsTheHandEntry() = runBlocking<Unit> {
        addAccount("One", "Sampath", "111", balance = 1_000_00)
        val two = addAccount("Two", "Sampath", "222", balance = 9_000_00)
        rules.save(SmsRule(name = "no digits", sender = "Sampath", template = "Card payment of Rs {amount} done today", direction = Direction.OUT))
        val hand = ledger.save(Transaction(accountId = two, type = TxnType.EXPENSE, amountCents = 700_00, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 20_000))
        val read = (sms("Sampath", "Card payment of Rs 700.00 done today", 21_000) as ProcessResult.Recorded).transaction
        assertNull(read.accountId)
        pipeline.assignAccount(read.id, two)
        val after = txns.get(read.id)!!
        assertEquals(two, after.accountId)
        assertEquals(hand, after.possibleDuplicateOf)
        assertTrue(after.isUnansweredRepeat)
    }

    @Test fun anOlderMessageThatSetTheBalanceIsNoPartOfTheGapAfterIt() = runBlocking<Unit> {
        addAccount("Main", "Sampath", "111")
        bankRules()
        val old = IncomingSms("Sampath", "Debit Rs 1,000.00 from AC XX111 bal Rs 9,000.00", 10_000, 10_000)
        pipeline.fillUnknownBalances(listOf(old), pipeline.buildEngine())
        sms("Sampath", "Debit Rs 500.00 from AC XX111 bal Rs 8,000.00", 20_000)
        suspend fun gap() = allTxns().single { it.source == TxnSource.INFERRED }.signedCents
        assertEquals(-500_00L, gap())
        pipeline.process(old)
        assertEquals(-500_00L, gap())
    }

    @Test fun aRefundGoesWhereThePaymentWasFiled() = runBlocking<Unit> {
        addAccount("Main", "Sampath", "111", balance = 9_000_00)
        bankRules()
        val food = categories.findActive("Food", CategoryKind.EXPENSE)!!
        val paid = (sms("Sampath", "Paid Rs 500.00 at KEELLS from AC XX111 bal Rs 8,500.00", 10_000) as ProcessResult.Recorded).transaction
        txns.confirmCategory(paid.id, food)
        val back = (sms("Sampath", "Refund Rs 500.00 from KEELLS to AC XX111 bal Rs 9,000.00", 20_000) as ProcessResult.Recorded).transaction
        assertEquals(TxnType.REFUND, back.type)
        assertEquals(food.id, back.categoryId)
        assertEquals(0L, allTxns().filter { it.isSpending }.sumOf { it.spentCents })
    }

    @Test fun movingTheLatestPaymentToAnotherDayInventsNoMoney() = runBlocking<Unit> {
        addAccount("Main", "Sampath", "111", balance = 9_000_00)
        bankRules()
        val paid = (sms("Sampath", "Debit Rs 500.00 from AC XX111 bal Rs 8,500.00", 10_000) as ProcessResult.Recorded).transaction
        ledger.save(txns.get(paid.id)!!.copy(occurredAt = 15_000))
        sms("Sampath", "Debit Rs 100.00 from AC XX111 bal Rs 8,400.00", 20_000)
        assertTrue(allTxns().none { it.source == TxnSource.INFERRED })
    }

    @Test fun aMessageWithNoSentTimeIsFiledUnderWhenItCameAndOnlyOnce() = runBlocking<Unit> {
        addAccount("Main", "Sampath", "111")
        bankRules()
        val body = "Debit Rs 500.00 from AC XX111 bal Rs 8,500.00"
        val at = 1_790_000_000_123
        pipeline.process(IncomingSms("Sampath", body, sentAt = 0, receivedAt = at))
        assertEquals(at / 1000 * 1000, allTxns().single().occurredAt)
        val stored = InboxSms("Sampath", body, date = at + 400, dateSent = 0)
        assertEquals(ProcessResult.Duplicate, pipeline.process(IncomingSms("Sampath", body, stored.sentAt, stored.date, stored.sentAtKnown)))
    }

    @Test fun theOnlyAccountWithoutDigitsOwnsWhatTheOthersDoNot() = runBlocking<Unit> {
        val first = addAccount("First", "Sampath")
        val second = addAccount("Second", "Sampath", "222")
        bankRules()
        assertEquals(first, (sms("Sampath", "Debit Rs 1.00 from AC XX111 bal Rs 8.00", 10_000) as ProcessResult.Recorded).transaction.accountId)
        assertEquals(second, (sms("Sampath", "Debit Rs 1.00 from AC XX222 bal Rs 5.00", 11_000) as ProcessResult.Recorded).transaction.accountId)
    }

    @Test fun anArchivedCategoryTakesNothingNew() = runBlocking<Unit> {
        addAccount("Main", "Sampath", "111")
        val food = categories.findActive("Food", CategoryKind.EXPENSE)!!.id
        rules.save(SmsRule(name = "debit", sender = "Sampath", template = "Debit Rs {amount} from AC {account} bal Rs {balance}", direction = Direction.OUT, defaultCategoryId = food, autoConfirm = true, packId = "p"))
        categories.setArchived(food, true)
        val away = (sms("Sampath", "Debit Rs 1.00 from AC XX111 bal Rs 8.00", 10_000) as ProcessResult.Recorded).transaction
        assertEquals(null to TxnStatus.PENDING, away.categoryId to away.status)
        categories.setArchived(food, false)
        val back = (sms("Sampath", "Debit Rs 1.00 from AC XX111 bal Rs 7.00", 11_000) as ProcessResult.Recorded).transaction
        assertEquals(food to TxnStatus.CONFIRMED, back.categoryId to back.status)
    }
}
