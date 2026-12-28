package com.balanz.core.data

import com.balanz.core.database.FixedClock
import com.balanz.core.database.inMemoryDb
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.rules.RulePacks
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RepoTest {

    private val db = inMemoryDb()
    private val clock = FixedClock(5_000)
    private val accounts = AccountRepo(db.accountDao(), clock)
    private val categories = CategoryRepo(db, clock)
    private val rules = RuleRepo(db, clock)
    private val txns = TransactionRepo(db.transactionDao(), DbTransaction(db))

    @After fun close() = db.close()

    private fun account(name: String, sender: String?, suffix: String? = null, balance: Long? = null) =
        Account(name = name, iconKey = null, sender = sender, accountSuffix = suffix, balanceCents = balance, balanceUpdatedAt = null)

    private fun expense(categoryId: Long?, hash: String? = null) = Transaction(
        accountId = 1, type = TxnType.EXPENSE, amountCents = 100, categoryId = categoryId,
        status = TxnStatus.PENDING, source = TxnSource.MANUAL, occurredAt = 1, smsHash = hash,
    )

    private suspend fun categoryId(name: String, kind: CategoryKind = CategoryKind.EXPENSE) =
        categories.findActive(name, kind)!!.id

    @Test fun addAccountCleansInputAndStampsBalance() = runTest {
        val id = accounts.add(account("BOC Main", " BOC ", suffix = "XX345", balance = 245_724))
        val saved = accounts.get(id)!!
        assertEquals("BOC", saved.sender)
        assertEquals("345", saved.accountSuffix)
        assertEquals(5_000L, saved.balanceUpdatedAt)

        val cash = accounts.get(accounts.add(account("Cash", "  ")))!!
        assertNull(cash.sender)
        assertNull(cash.balanceUpdatedAt)
    }

    @Test fun senderLookupIgnoresCaseAndArchived() = runTest {
        accounts.add(account("BOC Main", "BOC", "345"))
        val old = accounts.add(account("BOC Old", "boc", "111"))
        accounts.add(account("Dialog", "DF-Alert", "678"))
        accounts.setArchived(old, true)

        assertEquals(listOf("BOC Main"), accounts.forSender("Boc").map { it.name })
        assertEquals(setOf("BOC", "DF-Alert"), accounts.activeSenders().toSet())
    }

    @Test fun newCategoryGoesLast() = runTest {
        val id = categories.add(Category(name = "Pets", kind = CategoryKind.EXPENSE, iconKey = "misc", colorHex = "#000000", sortOrder = 0))
        assertEquals(8, categories.get(id)!!.sortOrder)
        val income = categories.add(Category(name = "Gifts", kind = CategoryKind.INCOME, iconKey = "misc", colorHex = "#000000", sortOrder = 0))
        assertEquals(3, categories.get(income)!!.sortOrder)
    }

    @Test fun reorderChangesChipOrder() = runTest {
        val ids = categories.observeActive(CategoryKind.INCOME).first().map { it.id }
        categories.reorder(ids.reversed())
        assertEquals(listOf("Other income", "Interest", "Salary"), categories.observeActive(CategoryKind.INCOME).first().map { it.name })
    }

    @Test fun budgetMustBePositive() = runTest {
        val food = categoryId("Food")
        categories.setBudget(food, 2_500_000)
        assertEquals(2_500_000L, categories.get(food)!!.monthlyBudgetCents)
        categories.setBudget(food, null)
        assertNull(categories.get(food)!!.monthlyBudgetCents)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { categories.setBudget(food, 0) } }
    }

    @Test fun deleteUnusedCategory() = runTest {
        val misc = categoryId("Misc")
        categories.delete(misc, moveTransactionsTo = null)
        assertNull(categories.get(misc))
    }

    @Test fun deleteUsedCategoryNeedsTarget() = runTest {
        val food = categoryId("Food")
        txns.insert(expense(food))
        assertThrows(IllegalArgumentException::class.java) { runBlocking { categories.delete(food, moveTransactionsTo = null) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { categories.delete(food, moveTransactionsTo = food) } }
        assertTrue(categories.get(food) != null)
    }

    @Test fun deleteUsedCategoryMovesTransactionsAndRules() = runTest {
        val interest = categoryId("Interest", CategoryKind.INCOME)
        val other = categoryId("Other income", CategoryKind.INCOME)
        val txnId = txns.insert(expense(interest))
        rules.addPack(RulePacks.dialogFinance(interestCategoryId = interest))

        categories.delete(interest, moveTransactionsTo = other)

        assertEquals(other, txns.get(txnId)!!.categoryId)
        val rule = rules.observeAll().first().single { it.name == "Interest" }
        assertEquals(other, rule.defaultCategoryId)
        assertTrue(rule.autoConfirm)
    }

    @Test fun deletingAnUnusedCategoryMakesItsBankRulesAskAgain() = runTest {
        val interest = categoryId("Interest", CategoryKind.INCOME)
        rules.addPack(RulePacks.dialogFinance(interestCategoryId = interest))

        assertTrue(categories.deleteUnused(interest))

        val rule = rules.observeAll().first().single { it.name == "Interest" }
        assertNull(rule.defaultCategoryId)
        assertFalse(rule.autoConfirm)
    }

    @Test fun packIsAddedOncePerSender() = runTest {
        assertEquals(3, rules.addPack(RulePacks.boc("BOC")).size)
        assertTrue(rules.addPack(RulePacks.boc("BOC")).isEmpty())
        assertEquals(listOf(10, 20, 90), rules.forSender("boc").map { it.priority })
    }

    @Test fun dialogPackKeepsInterestAutoConfirm() = runTest {
        val interest = categoryId("Interest", CategoryKind.INCOME)
        rules.addPack(RulePacks.dialogFinance("DF-Alert", interestCategoryId = interest))
        val rule = rules.forSender("DF-Alert").single { it.name == "Interest" }
        assertEquals(interest, rule.defaultCategoryId)
        assertTrue(rule.autoConfirm)
    }

    @Test fun enabledSkipsDisabledRules() = runTest {
        val ids = rules.addPack(RulePacks.boc())
        rules.setEnabled(ids[1], false)
        assertEquals(listOf("Card / ATM", "Other debit"), rules.enabled().map { it.name })
    }

    @Test fun reorderSpacesPrioritiesByTen() = runTest {
        val ids = rules.addPack(RulePacks.boc())
        rules.reorder(ids.reversed())
        assertEquals(listOf("Other debit", "CEFT debit", "Card / ATM"), rules.forSender("BOC").map { it.name })
        assertEquals(listOf(10, 20, 30), rules.forSender("BOC").map { it.priority })
    }

    @Test fun saveInsertsThenUpdates() = runTest {
        val id = rules.save(SmsRule(name = "mine", sender = "Sampath", template = "Debit Rs {amount} from your account", direction = Direction.OUT))
        clock.time = 9_000
        assertEquals(id, rules.save(rules.get(id)!!.copy(name = "renamed")))
        assertEquals("renamed", rules.get(id)!!.name)
        assertEquals(1, rules.observeAll().first().size)
    }

    @Test fun transactionAmountMustBePositive() = runTest {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { txns.insert(expense(null).copy(amountCents = 0)) } }
    }

    @Test fun categorisingConfirms() = runTest {
        val id = txns.insert(expense(null, hash = "h"))
        assertEquals(1, txns.observePendingCount().first())
        txns.setCategory(id, categoryId("Food"), confirm = true)
        assertEquals(0, txns.observePendingCount().first())
        assertEquals(TxnStatus.CONFIRMED, txns.get(id)!!.status)
    }

    private suspend fun side(account: Long, type: TxnType, cents: Long, hash: String) = txns.insert(
        Transaction(accountId = account, type = type, amountCents = cents, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = 1_000, rawSms = hash, smsHash = hash),
    )

    @Test fun linkingATransferWithAChargeKeepsOnlyTheChargeAsSpending() = runTest {
        val out = side(1, TxnType.EXPENSE, 21_025_00, "out")
        val inflow = side(2, TxnType.INCOME, 21_000_00, "in")
        txns.linkTransfer(out, inflow)

        assertEquals(TxnType.TRANSFER_OUT to 21_000_00L, txns.get(out)!!.let { it.type to it.amountCents })
        assertEquals(TxnType.TRANSFER_IN to 21_000_00L, txns.get(inflow)!!.let { it.type to it.amountCents })
        val charge = txns.all().single { it.id != out && it.id != inflow }
        assertEquals(TxnType.EXPENSE to 25_00L, charge.type to charge.amountCents)
        assertEquals(TxnStatus.CONFIRMED, charge.status)
        assertEquals(1L, charge.accountId)
        assertEquals("Bank charge", charge.note)
        assertEquals(inflow, txns.linkedWith(txns.get(out)!!)!!.id)
        assertEquals(out, txns.linkedWith(txns.get(inflow)!!)!!.id)
        assertNull(txns.linkedWith(charge))
    }

    private suspend fun charge(amount: Long, at: Long): Transaction {
        val before = txns.all().map { it.id }.toSet()
        val out = txns.insert(Transaction(accountId = 1, type = TxnType.EXPENSE, amountCents = amount + 25_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = at))
        val inflow = txns.insert(Transaction(accountId = 2, type = TxnType.INCOME, amountCents = amount, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = at + 1))
        txns.linkTransfer(out, inflow)
        return txns.all().single { it.id !in before && it.id != out && it.id != inflow }
    }

    @Test fun aBankChargeFilesItselfAndFollowsTheLastChoice() = runTest {
        val first = charge(6_000_00, 10_000)
        assertEquals(categoryId("Misc"), first.categoryId)

        txns.confirmCategory(first.id, categories.get(categoryId("Phone & Bills"))!!)
        assertEquals(categoryId("Phone & Bills"), charge(7_000_00, 20_000).categoryId)

        categories.setArchived(categoryId("Phone & Bills"), true)
        assertEquals(categoryId("Misc"), charge(8_000_00, 30_000).categoryId)

        categories.setArchived(categoryId("Misc"), true)
        assertNull(charge(9_000_00, 40_000).categoryId)
    }

    @Test fun unlinkingPutsTheChargeBackEvenAfterItWasFiled() = runTest {
        val out = side(1, TxnType.EXPENSE, 21_000_35, "out")
        val inflow = side(2, TxnType.INCOME, 21_000_00, "in")
        txns.linkTransfer(out, inflow)
        val charge = txns.all().single { it.id != out && it.id != inflow }
        txns.confirmCategory(charge.id, categories.get(categoryId("Misc"))!!)

        txns.unlinkTransfer(inflow)
        assertEquals(mapOf(out to 21_000_35L, inflow to 21_000_00L), txns.all().associate { it.id to it.amountCents })
        assertEquals(TxnType.EXPENSE, txns.get(out)!!.type)
    }

    @Test fun deletingTheTransferTakesItsChargeToo() = runTest {
        val out = side(1, TxnType.EXPENSE, 7_025_00, "out")
        val inflow = side(2, TxnType.INCOME, 7_000_00, "in")
        txns.linkTransfer(out, inflow)
        txns.delete(out)
        assertEquals(listOf(inflow), txns.all().map { it.id })
    }
}
