package com.balanz.feature.widget

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.balanz.core.data.CategoryRepo
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.datastore.SettingsDataStore
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.TestGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class BudgetSnapshotsTest {

    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.systemDefault()
    private fun millis(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private val graph by lazy { TestGraph(tmp.root).also { it.clock.time = millis(LocalDate.of(2026, 3, 21)) } }

    @After fun tearDown() = graph.close()

    @Test fun snapshotShowsWhatIsLeftAndHowMuchADay() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val categories = CategoryRepo(graph.db, graph.clock)
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "food" }
        categories.setBudget(food.id, 40_000_00)
        graph.transactions.insert(Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 29_000_00, categoryId = food.id, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = millis(LocalDate.of(2026, 3, 2))))

        val snapshots = BudgetSnapshots(readyOpener(), graph.transactions, categories, graph.settings, graph.clock)
        val s = withTimeout(5_000) { snapshots.current() }!!
        assertEquals(11_000_00L, s.leftCents)
        assertEquals(11, s.daysLeft)
        assertEquals(1_000_00L, s.perDayCents)
    }

    @Test fun spendingFromAnAccountLeftOutOfBudgetsIsNotCounted() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val categories = CategoryRepo(graph.db, graph.clock)
        val rent = categories.observeActive(CategoryKind.EXPENSE).first().first()
        categories.setBudget(rent.id, 40_000_00)
        val savings = graph.addAccount("Savings", "SAVE")
        val bank = graph.addAccount("Bank", "BANK")
        graph.settings.setBudgetAccounts(setOf(savings))
        listOf(savings to 9_000_00L, bank to 5_000_00L, null to 1_000_00L).forEach { (account, cents) ->
            graph.transactions.insert(Transaction(accountId = account, type = TxnType.EXPENSE, amountCents = cents, categoryId = rent.id, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, 3, 2))))
        }
        val snapshots = BudgetSnapshots(readyOpener(), graph.transactions, categories, graph.settings, graph.clock)
        assertEquals(34_000_00L, withTimeout(5_000) { snapshots.current() }!!.leftCents)
    }

    @Test fun overBudgetHasNoDailyAmount() {
        assertNull(BudgetSnapshot(leftCents = -500, daysLeft = 4).perDayCents)
        assertNull(BudgetSnapshot(leftCents = null, daysLeft = 4).perDayCents)
    }

    private fun readyOpener(): DatabaseOpener {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "opener.preferences_pb") })
        return DatabaseOpener({ graph.db }, store, scope, Dispatchers.IO).also { it.open() }
    }

    @Test fun aLikelyTransferIsNotSpending() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK")
        val savings = graph.addAccount("Savings", "SAVE")
        listOf(Triple(bank, TxnType.EXPENSE, 7_025_00L), Triple(savings, TxnType.INCOME, 7_000_00L), Triple(bank, TxnType.EXPENSE, 300_00L)).forEach { (account, type, cents) ->
            graph.transactions.insert(Transaction(accountId = account, type = type, amountCents = cents, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, 3, 2))))
        }
        val snapshots = BudgetSnapshots(readyOpener(), graph.transactions, CategoryRepo(graph.db, graph.clock), graph.settings, graph.clock)
        assertEquals(300_00L, withTimeout(5_000) { snapshots.current() }!!.spentCents)
    }

    @Test fun paymentsNotFiledYetAreMentionedNextToWhatIsLeft() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val categories = CategoryRepo(graph.db, graph.clock)
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "food" }
        categories.setBudget(food.id, 40_000_00)
        graph.transactions.insert(Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 7_000_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, 3, 2))))
        val s = withTimeout(5_000) { BudgetSnapshots(readyOpener(), graph.transactions, categories, graph.settings, graph.clock).current() }!!
        assertEquals(40_000_00L to 7_000_00L, s.leftCents to s.unfiledCents)
    }
}
