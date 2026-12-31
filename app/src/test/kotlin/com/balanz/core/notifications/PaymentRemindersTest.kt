package com.balanz.core.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.PlannedPaymentRepo
import com.balanz.core.data.UpcomingRepo
import com.balanz.core.model.Account
import com.balanz.core.model.PlannedPayment
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.TestGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class PaymentRemindersTest {

    @get:Rule val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val zone = ZoneId.systemDefault()
    private val graph by lazy { TestGraph(tmp.root) }
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }
    private val planned by lazy { PlannedPaymentRepo(graph.db, graph.clock) }
    private val upcoming by lazy { UpcomingRepo(graph.transactions, categories, graph.accounts, planned, graph.settings, graph.clock) }
    private val reminders by lazy { PaymentReminders(upcoming, categories, graph.settings, TxnNotifier(app).also { it.createChannels() }) }

    @After fun tearDown() = graph.close()

    private fun millis(date: LocalDate) = date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

    private fun titles() = shadowOf(manager).allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }

    private suspend fun netflix() {
        val bank = graph.addAccount("Bank", "BANK")
        (9..11).forEach { m ->
            graph.transactions.insert(Transaction(accountId = bank, type = TxnType.EXPENSE, amountCents = 1500_00, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, m, 5)), merchant = "NETFLIX"))
        }
        graph.clock.time = millis(LocalDate.of(2026, 12, 4))
    }

    @Test fun aPaymentDueTomorrowIsRemindedOnce() = runBlocking<Unit> {
        netflix()
        reminders.check()
        assertTrue(titles().isEmpty())

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        reminders.check()
        assertEquals(listOf("NETFLIX is due tomorrow"), titles())

        manager.cancelAll()
        reminders.check()
        assertTrue(titles().isEmpty())
    }

    @Test fun nothingIsSentWhenSwitchedOffOrHidden() = runBlocking<Unit> {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        netflix()
        graph.settings.setPaymentReminders(false)
        reminders.check()
        graph.settings.setPaymentReminders(true)
        graph.settings.hideUpcoming(upcoming.observe().first().payments.single().key)
        reminders.check()

        assertTrue(titles().isEmpty())
        assertEquals(1, upcoming.observe().first().hiddenCount)
        graph.settings.showAllUpcoming()
        assertEquals(1, upcoming.observe().first().payments.size)
    }

    @Test fun theDailyCheckStartsAtTheNextNine() {
        val at = { h: Int -> ZonedDateTime.of(2026, 12, 4, h, 0, 0, 0, zone) }
        assertEquals(Duration.ofHours(1), PaymentReminderWorker.untilNext(at(8)))
        assertEquals(Duration.ofHours(24), PaymentReminderWorker.untilNext(at(9)))
        assertEquals(Duration.ofHours(23), PaymentReminderWorker.untilNext(at(10)))
    }

    @Test fun olderMessagesImportedLaterChangeNothing() = runBlocking<Unit> {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        netflix()
        reminders.check()
        assertEquals(1, titles().size)
        manager.cancelAll()

        val older = graph.transactions.all().first().copy(id = 0, occurredAt = millis(LocalDate.of(2026, 8, 5)))
        graph.transactions.insert(older)
        reminders.check()
        assertTrue(titles().isEmpty())

        graph.settings.hideUpcoming(upcoming.observe().first().payments.single().key)
        graph.transactions.insert(older.copy(occurredAt = millis(LocalDate.of(2026, 7, 5))))
        assertTrue(upcoming.observe().first().payments.isEmpty())
    }

    @Test fun aHiddenPaymentStaysHiddenOnceItIsFiled() = runBlocking<Unit> {
        val bank = graph.addAccount("Bank", "BANK")
        val ids = (9..11).map { m ->
            graph.transactions.insert(Transaction(accountId = bank, type = TxnType.EXPENSE, amountCents = 1500_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, m, 5))))
        }
        graph.clock.time = millis(LocalDate.of(2026, 12, 4))
        graph.settings.hideUpcoming(upcoming.observe().first().payments.single().key)

        val category = categories.observeAll().first().first { !it.isFixed }
        ids.forEach { graph.transactions.setCategory(it, category.id, confirm = true) }
        assertTrue(upcoming.observe().first().payments.isEmpty())
    }

    @Test fun aPaymentAddedByHandIsRemindedAndReplacesTheOneFound() = runBlocking<Unit> {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        netflix()
        planned.add(PlannedPayment(name = "Netflix", amountCents = 1500_00, dayOfMonth = 5))

        assertEquals("Netflix", upcoming.observe().first().payments.single().name)
        reminders.check()
        reminders.check()
        assertEquals(listOf("Netflix is due tomorrow"), titles())
    }

    @Test fun aCardBillWithNoAmountIsReminded() = runBlocking<Unit> {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        graph.clock.time = millis(LocalDate.of(2026, 12, 4))
        val card = graph.accounts.add(Account(name = "Visa", iconKey = null, sender = "CARD", accountSuffix = null, balanceCents = null, balanceUpdatedAt = null, isCredit = true))
        planned.add(PlannedPayment(name = "Visa bill", amountCents = null, dayOfMonth = 5, cardAccountId = card))
        reminders.check()

        val sent = shadowOf(manager).allNotifications.single().extras
        assertEquals("Visa bill is due tomorrow" to "Check the bill for the amount", sent.getString(Notification.EXTRA_TITLE) to sent.getString(Notification.EXTRA_TEXT))
    }

    @Test fun deletingACategoryKeepsThePlannedPayment() = runBlocking<Unit> {
        val (a, b) = categories.observeAll().first()
        planned.add(PlannedPayment(name = "Gym", amountCents = 900_00, dayOfMonth = 5, categoryId = a.id))
        categories.delete(a.id, moveTransactionsTo = b.id)
        assertEquals(b.id, planned.observeAll().first().single().categoryId)
        categories.delete(b.id, moveTransactionsTo = null)
        assertEquals(null, planned.observeAll().first().single().categoryId)
    }
}
