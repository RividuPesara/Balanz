package com.balanz.core.sms

import com.balanz.core.model.SenderCount
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

class FakeSmsProvider : ContentProvider() {
    companion object {
        val rows = mutableListOf<Array<Any?>>()
    }

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val all = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.DATE_SENT)
        val cols = projection ?: all
        return MatrixCursor(cols).apply {
            rows.forEach { row -> addRow(cols.map { row[all.indexOf(it)] }) }
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
class SmsInboxTest {

    private val inbox = ContentResolverSmsInbox(ApplicationProvider.getApplicationContext(), Dispatchers.Unconfined)

    @Before fun setUp() {
        FakeSmsProvider.rows.clear()
        FakeSmsProvider.rows += arrayOf<Any?>("BOC", "card one", 2_000L, 1_900L)
        FakeSmsProvider.rows += arrayOf<Any?>("DF-Alert", "transfer", 3_000L, 0L)
        FakeSmsProvider.rows += arrayOf<Any?>("boc ", "card two", 4_000L, 3_950L)
        FakeSmsProvider.rows += arrayOf<Any?>("Mom", "call me", 5_000L, 4_990L)
        Robolectric.setupContentProvider(FakeSmsProvider::class.java, "sms")
    }

    @Test fun senderCountsAreSortedByCount() = runBlocking<Unit> {
        val counts = inbox.senderCounts()
        assertEquals(SenderCount("BOC", 1), counts.first { it.sender == "BOC" })
        assertEquals(4, counts.sumOf { it.count })
    }

    @Test fun messagesFromMatchesSendersIgnoringCase() = runBlocking<Unit> {
        val msgs = inbox.messagesFrom(listOf("BOC", "DF-Alert"))
        assertEquals(listOf("card one", "transfer", "card two"), msgs.map { it.body })
        assertEquals("boc", msgs[2].address)
    }

    @Test fun zeroDateSentFallsBackToReceiveTime() = runBlocking<Unit> {
        val df = inbox.messagesFrom(listOf("DF-Alert")).single()
        assertEquals(3_000L, df.sentAt)
        assertEquals(1_900L, inbox.messagesFrom(listOf("BOC")).first().sentAt)
    }

    @Test fun aSentTimeAfterArrivalIsNotTrusted() {
        assertEquals(1_000_000L, InboxSms("BOC", "x", date = 1_000_000, dateSent = 90_000_000).sentAt)
        assertEquals(999_000L, InboxSms("BOC", "x", date = 1_000_000, dateSent = 999_000).sentAt)
    }

    @Test fun noSendersReadsNothing() = runBlocking<Unit> {
        assertEquals(emptyList<InboxSms>(), inbox.messagesFrom(emptyList()))
    }
}
