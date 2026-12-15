package com.balanz.core.sms

import com.balanz.core.common.normalize
import com.balanz.core.data.UnmatchedSmsRepo
import com.balanz.core.rules.PastMessage
import javax.inject.Inject

class PastSms @Inject constructor(
    private val inbox: SmsInbox,
    private val unmatched: UnmatchedSmsRepo,
) {
    // without sms access only the stored unmatched messages are left to test against
    suspend fun load(senders: Collection<String>): List<PastMessage> {
        val fromInbox = runCatching { inbox.messagesFrom(senders) }.getOrDefault(emptyList())
            .map { PastMessage(it.address, it.body) }
        val stored = senders.flatMap { unmatched.forSenderOldestFirst(it) }.map { PastMessage(it.sender, it.body) }
        return (fromInbox + stored).distinctBy { it.sender.uppercase() to normalize(it.body) }
    }

    suspend fun unmatchedCount(sender: String): Int = unmatched.forSenderOldestFirst(sender).size
}
