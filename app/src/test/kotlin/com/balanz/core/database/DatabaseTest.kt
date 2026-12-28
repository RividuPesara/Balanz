package com.balanz.core.database

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Direction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DatabaseTest {

    private val db = inMemoryDb()

    @After fun close() = db.close()

    private fun txn(hash: String?, accountId: Long? = 1) = TransactionEntity(
        accountId = accountId,
        type = TxnType.EXPENSE,
        amountCents = 500,
        status = TxnStatus.PENDING,
        source = if (hash == null) TxnSource.MANUAL else TxnSource.SMS,
        occurredAt = 10,
        smsHash = hash,
    )

    @Test fun seedsDefaultCategoriesWithoutBudgets() = runTest {
        val all = db.categoryDao().observeAll().first()
        assertEquals(11, all.size)
        assertEquals(8, all.count { it.kind == CategoryKind.EXPENSE })
        assertEquals(listOf("Salary", "Interest", "Other income"), db.categoryDao().observeActive(CategoryKind.INCOME).first().map { it.name })
        assertTrue(all.all { it.monthlyBudgetCents == null })
    }

    @Test fun seedRunsOnlyOnce() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase("seed-once.db")
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, "seed-once.db")
            .addCallback(SeedCallback())
            .allowMainThreadQueries()
            .build()

        open().apply {
            categoryDao().setBudget(categoryDao().findActive("Food", CategoryKind.EXPENSE)!!.id, 2_500_000, at = 1)
            close()
        }
        open().apply {
            val all = categoryDao().observeAll().first()
            assertEquals(11, all.size)
            assertEquals(2_500_000L, all.single { it.name == "Food" }.monthlyBudgetCents)
            close()
        }
        context.deleteDatabase("seed-once.db")
    }

    @Test fun duplicateSmsHashRejected() = runTest {
        db.transactionDao().insert(txn("abc"))
        assertThrows(SQLiteConstraintException::class.java) {
            kotlinx.coroutines.runBlocking { db.transactionDao().insert(txn("abc")) }
        }
        assertTrue(db.transactionDao().hashExists("abc"))
    }

    @Test fun manualEntriesWithoutHashCoexist() = runTest {
        db.transactionDao().insert(txn(null))
        db.transactionDao().insert(txn(null))
        assertEquals(2, db.transactionDao().observeRecent(10).first().size)
    }

    @Test fun transactionWithoutAccountIsStored() = runTest {
        val id = db.transactionDao().insert(txn("h1", accountId = null))
        assertNull(db.transactionDao().getById(id)!!.accountId)
        db.transactionDao().setAccount(id, 7)
        assertEquals(7L, db.transactionDao().getById(id)!!.accountId)
    }

    @Test fun unmatchedDuplicateHashRejected() = runTest {
        val sms = UnmatchedSmsEntity(sender = "BOC", body = "x", receivedAt = 2, sentAt = 1, smsHash = "u1")
        db.unmatchedSmsDao().insert(sms)
        assertThrows(SQLiteConstraintException::class.java) {
            kotlinx.coroutines.runBlocking { db.unmatchedSmsDao().insert(sms) }
        }
    }

    @Test fun enumsRoundTrip() = runTest {
        val id = db.ruleDao().insert(
            SmsRuleEntity(name = "r", sender = "BOC", template = "t", direction = Direction.IGNORE, updatedAt = 1),
        )
        assertEquals(Direction.IGNORE, db.ruleDao().getById(id)!!.direction)
    }

    @Test fun pendingCountFollowsStatus() = runTest {
        val id = db.transactionDao().insert(txn("p1"))
        assertEquals(1, db.transactionDao().observeCount(TxnStatus.PENDING).first())
        db.transactionDao().setCategory(id, 3, TxnStatus.CONFIRMED)
        assertEquals(0, db.transactionDao().observeCount(TxnStatus.PENDING).first())
    }

    @Test fun clearingOlderPaymentsLeavesArchivedAccountsAlone() = runTest {
        fun account(archived: Boolean) = AccountEntity(name = "a", iconKey = null, sender = "S", accountSuffix = null, balanceCents = null, balanceUpdatedAt = null, isArchived = archived)
        val open = db.accountDao().insert(account(false))
        val away = db.accountDao().insert(account(true))
        val a = db.transactionDao().insert(txn("a", open))
        val b = db.transactionDao().insert(txn("b", away))
        db.transactionDao().confirmPendingBefore(100)
        assertEquals(TxnStatus.CONFIRMED, db.transactionDao().getById(a)!!.status)
        assertEquals(TxnStatus.PENDING, db.transactionDao().getById(b)!!.status)
    }
}
