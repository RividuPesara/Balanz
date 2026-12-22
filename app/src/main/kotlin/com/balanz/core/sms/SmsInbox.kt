package com.balanz.core.sms

import android.content.Context
import android.provider.Telephony
import com.balanz.core.common.IoDispatcher
import com.balanz.core.model.SenderCount
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class InboxSms(val address: String, val body: String, val date: Long, val dateSent: Long) {
    // a sent time of 0 or one after the message landed is a broken clock, so the receive time wins
    val sentAtKnown: Boolean get() = dateSent in 1..date + CLOCK_SKEW
    val sentAt: Long get() = if (sentAtKnown) dateSent else date

    private companion object {
        const val CLOCK_SKEW = 5 * 60_000L
    }
}

interface SmsInbox {
    suspend fun senderCounts(): List<SenderCount>
    suspend fun messagesFrom(senders: Collection<String>): List<InboxSms>
}

// throws SecurityException without READ_SMS
class ContentResolverSmsInbox @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) : SmsInbox {

    override suspend fun senderCounts(): List<SenderCount> = withContext(io) {
        val counts = mutableMapOf<String, Int>()
        context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS), null, null, null)?.use { c ->
            val address = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            while (c.moveToNext()) {
                val sender = c.getString(address)?.trim().orEmpty()
                if (sender.isNotEmpty()) counts[sender] = (counts[sender] ?: 0) + 1
            }
        }
        counts.map { SenderCount(it.key, it.value) }.sortedByDescending { it.count }
    }

    // filtered here instead of in the selection because the provider compares addresses case sensitively
    override suspend fun messagesFrom(senders: Collection<String>): List<InboxSms> = withContext(io) {
        val wanted = senders.map { it.uppercase() }.toSet()
        if (wanted.isEmpty()) return@withContext emptyList()
        val projection = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.DATE_SENT)
        val out = mutableListOf<InboxSms>()
        context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, projection, null, null, "${Telephony.Sms.DATE} ASC")?.use { c ->
            val address = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val body = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val date = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val dateSent = c.getColumnIndexOrThrow(Telephony.Sms.DATE_SENT)
            while (c.moveToNext()) {
                val sender = c.getString(address)?.trim() ?: continue
                if (sender.uppercase() !in wanted) continue
                out += InboxSms(sender, c.getString(body).orEmpty(), c.getLong(date), c.getLong(dateSent))
            }
        }
        out
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SmsModule {
    @Binds abstract fun bindInbox(impl: ContentResolverSmsInbox): SmsInbox
}
