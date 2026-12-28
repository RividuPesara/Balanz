package com.balanz.core.sms

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.balanz.core.data.CategoryRepo
import com.balanz.core.domain.TransferSuggestion
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.notifications.AlertChannel
import com.balanz.core.notifications.CategoryActionReceiver
import com.balanz.core.notifications.TxnNotifier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SmsAlertsTest {

    @get:Rule val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val graph by lazy { TestGraph(tmp.root) }
    private val notifier = TxnNotifier(app)
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }
    private val alerts by lazy { SmsAlerts(graph.accounts, notifier, categories, graph.transactions, graph.clock) }

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.createChannels()
    }

    @After fun tearDown() = graph.close()

    private fun posted(): List<Notification> = shown().map { it.notification }
    private fun shown() = manager.activeNotifications.filter { it.tag != "summary" }
    private fun Notification.text() = extras.getString(Notification.EXTRA_TEXT)

    private fun txn(id: Long, type: TxnType, account: Long?, amount: Long = 21648, status: TxnStatus = TxnStatus.PENDING, source: TxnSource = TxnSource.SMS) =
        Transaction(id = id, accountId = account, type = type, amountCents = amount, status = status, source = source, occurredAt = 1)

    @Test fun channelsAreCreated() {
        assertEquals(AlertChannel.entries.map { it.id }.toSet(), manager.notificationChannels.map { it.id }.toSet())
    }

    @Test fun pendingExpenseAndInferredGapBothNotify() = runBlocking<Unit> {
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        alerts.announce(
            ProcessResult.Recorded(
                transaction = txn(1, TxnType.EXPENSE, boc, amount = 50000),
                inferred = txn(2, TxnType.UNKNOWN_IN, boc, amount = 13_000_000, source = TxnSource.INFERRED),
                transfer = null,
            ),
        )
        val texts = posted().map { it.text() }.toSet()
        assertEquals(setOf("LKR 500 spent from BOC Main. Tap to categorise", "LKR 130,000 arrived in BOC Main. What was it?"), texts)
        assertEquals(setOf("expenses", "balance_changes"), posted().map { it.channelId }.toSet())
    }

    @Test fun autoConfirmedStaysQuiet() = runBlocking<Unit> {
        val df = graph.addAccount("Dialog", "DF-Alert", "678")
        alerts.announce(ProcessResult.Recorded(txn(1, TxnType.INCOME, df, status = TxnStatus.CONFIRMED), null, null))
        assertTrue(posted().isEmpty())
    }

    @Test fun transferReplacesSeparatePrompts() = runBlocking<Unit> {
        val df = graph.addAccount("Dialog", "DF-Alert", "678")
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        val out = txn(1, TxnType.EXPENSE, df, amount = 650000)
        val inflow = txn(2, TxnType.INCOME, boc, amount = 650000)
        alerts.announce(ProcessResult.Recorded(inflow, null, TransferSuggestion(out, inflow)))
        assertEquals(listOf("LKR 6,500 moved from Dialog to BOC Main. Tap to confirm"), posted().map { it.text() })
    }

    @Test fun aTransferPromptNamesWhatArrivedNotTheCharge() = runBlocking<Unit> {
        val df = graph.addAccount("Dialog", "DF-Alert", "678")
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        val out = txn(1, TxnType.EXPENSE, boc, amount = 7_025_00)
        val inflow = txn(2, TxnType.INCOME, df, amount = 7_000_00)
        alerts.announce(ProcessResult.Recorded(out, null, TransferSuggestion(out, inflow)))
        assertEquals(listOf("LKR 7,000 moved from BOC Main to Dialog. Tap to confirm"), posted().map { it.text() })
    }

    @Test fun unmatchedAsksToTeach() = runBlocking<Unit> {
        alerts.announce(ProcessResult.Unmatched(7, "Sampath"))
        assertEquals("New message from Sampath. Teach Balanz to read it?", posted().single().text())
        assertEquals("unmatched", posted().single().channelId)
    }

    @Test fun nothingWithoutPermission() = runBlocking<Unit> {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        alerts.announce(ProcessResult.Unmatched(7, "Sampath"))
        assertTrue(posted().isEmpty())
    }

    @Test fun skippedResultsStayQuiet() = runBlocking<Unit> {
        listOf(ProcessResult.Duplicate, ProcessResult.Blocked, ProcessResult.Ignored, ProcessResult.UnknownSender).forEach { alerts.announce(it) }
        assertTrue(posted().isEmpty())
    }

    @Test fun tapOpensTheApp() = runBlocking<Unit> {
        alerts.announce(ProcessResult.Unmatched(7, "Sampath"))
        val intent = shadowOf(posted().single().contentIntent).savedIntent
        assertEquals("UNMATCHED", intent.getStringExtra(TxnNotifier.EXTRA_OPEN))
        assertEquals(7L, intent.getLongExtra(TxnNotifier.EXTRA_ID, -1))
    }

    @Test fun expenseNotificationOffersThreeCategories() = runBlocking<Unit> {
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        val expense = categories.observeActive(CategoryKind.EXPENSE).first()
        val food = expense.first { it.name == "Food" }
        repeat(2) {
            graph.transactions.insert(txn(0, TxnType.EXPENSE, boc, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL).copy(categoryId = food.id, occurredAt = graph.clock.now()))
        }
        val suggested = expense.first { it.name == "Health" }
        alerts.announce(ProcessResult.Recorded(transaction = txn(7, TxnType.EXPENSE, boc).copy(categoryId = suggested.id), inferred = null, transfer = null))

        val labels = posted().single().actions.map { it.title.toString() }
        assertEquals(listOf("Health", "Food", "Rent"), labels)
    }

    @Test fun aPossibleRepeatIsOnlyAnsweredInTheInbox() = runBlocking<Unit> {
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        alerts.announce(ProcessResult.Recorded(transaction = txn(7, TxnType.EXPENSE, boc).copy(possibleDuplicateOf = 3), inferred = null, transfer = null))
        assertTrue(posted().single().actions.isNullOrEmpty())
    }

    @Test fun quickPicksSkipArchivedAndDuplicates() {
        val base = com.balanz.core.model.Category(id = 1, name = "A", kind = CategoryKind.EXPENSE, iconKey = "misc", colorHex = "#000000", sortOrder = 0)
        val active = listOf(base, base.copy(id = 2, name = "B", sortOrder = 1), base.copy(id = 3, name = "C", sortOrder = 2), base.copy(id = 4, name = "D", sortOrder = 3))
        assertEquals(listOf(3L, 4L, 1L), SmsAlerts.pickQuick(active, listOf(4, 3, 99), 3).map { it.id })
        assertEquals(listOf(1L, 2L), SmsAlerts.pickQuick(active.take(2), emptyList(), null).map { it.id })
    }

    @Test fun handledPaymentsLoseTheirNotification() = runBlocking<Unit> {
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        listOf(1L, 2L).forEach { alerts.announce(ProcessResult.Recorded(txn(it, TxnType.EXPENSE, boc), null, null)) }
        alerts.announce(ProcessResult.Unmatched(1, "Sampath"))
        notifier.cancelHandled(setOf(2))
        assertEquals(setOf("expenses" to 2, "unmatched" to 1), manager.activeNotifications.map { it.tag to it.id }.toSet())
    }

    @Test fun aTransferTakesDownThePromptItsFirstHalfLeft() = runBlocking<Unit> {
        val df = graph.addAccount("Dialog", "DF-Alert", "678")
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        val out = txn(1, TxnType.EXPENSE, boc, amount = 7_025_00)
        val inflow = txn(2, TxnType.INCOME, df, amount = 7_000_00)
        alerts.announce(ProcessResult.Recorded(out, null, null))
        alerts.announce(ProcessResult.Recorded(txn(3, TxnType.EXPENSE, boc), null, null))
        alerts.announce(ProcessResult.Recorded(inflow, null, TransferSuggestion(out, inflow)))
        assertEquals(setOf("transfers" to 1, "expenses" to 3), shown().map { it.tag to it.id }.toSet())
    }

    @Test fun aHandledTransferLosesItsNotification() = runBlocking<Unit> {
        val df = graph.addAccount("Dialog", "DF-Alert", "678")
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        val out = txn(1, TxnType.EXPENSE, boc)
        val inflow = txn(2, TxnType.INCOME, df)
        alerts.announce(ProcessResult.Recorded(inflow, null, TransferSuggestion(out, inflow)))
        notifier.cancelHandled(setOf(1, 2))
        assertEquals(1, manager.activeNotifications.size)
        notifier.cancelHandled(emptySet())
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test fun severalPaymentsFoldIntoOneEntryThatGoesWithTheLast() = runBlocking<Unit> {
        val boc = graph.addAccount("BOC Main", "BOC", "345")
        fun summary() = manager.activeNotifications.firstOrNull { it.tag == "summary" }?.notification
        alerts.announce(ProcessResult.Recorded(txn(1, TxnType.EXPENSE, boc), null, null))
        assertNull(summary())
        alerts.announce(ProcessResult.Recorded(txn(2, TxnType.EXPENSE, boc), null, null))
        assertEquals("2 payments to review", summary()!!.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(setOf(summary()!!.group), posted().map { it.group }.toSet())
        notifier.cancelPayments(listOf(1, 2))
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test fun everyNotificationButtonIsItsOwn() {
        val first = CategoryActionReceiver.intent(app, "expenses", 1, 33)
        val second = CategoryActionReceiver.intent(app, "expenses", 2, 2)
        assertNotEquals(first, second)
        assertEquals(2L, shadowOf(second).savedIntent.getLongExtra("com.balanz.extra.TXN", -1))
        assertEquals(1L, shadowOf(first).savedIntent.getLongExtra("com.balanz.extra.TXN", -1))
    }
}
