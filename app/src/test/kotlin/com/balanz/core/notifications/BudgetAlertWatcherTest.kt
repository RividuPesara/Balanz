package com.balanz.core.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

@RunWith(RobolectricTestRunner::class)
class BudgetAlertWatcherTest {

    @get:Rule val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val graph by lazy { TestGraph(tmp.root) }

    @After fun tearDown() {
        scope.cancel()
        graph.close()
    }

    private suspend fun spend(accountId: Long, categoryId: Long) = graph.transactions.insert(
        Transaction(accountId = accountId, type = TxnType.EXPENSE, amountCents = 900_00, categoryId = categoryId, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = graph.clock.now()),
    )

    @Test fun spendingFromAnAccountLeftOutOfBudgetsSendsNoAlert() = runBlocking<Unit> {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifier = TxnNotifier(app).also { it.createChannels() }
        val categories = CategoryRepo(graph.db, graph.clock)
        val (first, second) = categories.observeActive(CategoryKind.EXPENSE).first().filter { !it.isFixed }
        listOf(first, second).forEach { categories.setBudget(it.id, 1_000_00) }
        val savings = graph.addAccount("Savings", "SAVE")
        graph.settings.setBudgetAccounts(setOf(savings))
        spend(savings, first.id)
        spend(graph.addAccount("Bank", "BANK"), second.id)

        val store = SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "opener.preferences_pb") })
        val opener = DatabaseOpener({ graph.db }, store, scope, Dispatchers.IO).also { it.open() }
        BudgetAlertWatcher(opener, graph.transactions, categories, graph.settings, graph.clock, notifier, scope).start()

        withTimeout(5_000) { while (graph.settings.budgetAlertsSent().isEmpty()) delay(20) }
        assertEquals(listOf("${second.name} budget almost used"), shadowOf(manager).allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) })
    }
}
