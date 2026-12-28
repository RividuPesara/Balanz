package com.balanz.core.sms

import android.util.Log
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.domain.ImportPeriod
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

sealed interface ImportResult {
    data object NoPermission : ImportResult
    data object Unreadable : ImportResult
    data class Done(
        val read: Int,
        val recorded: Int,
        val unmatched: Int,
        val skipped: Int,
        val failed: Int,
    ) : ImportResult
}

fun ImportResult.summary(): String = when (this) {
    ImportResult.NoPermission -> "Allow SMS access to import past messages."
    ImportResult.Unreadable -> "Your messages could not be read just now. Try again."
    is ImportResult.Done -> buildString {
        append("Read $read messages. ")
        append("$recorded new transactions, $unmatched to teach, $skipped already known or skipped.")
        if (failed > 0) append(" $failed could not be read.")
    }
}

class SmsImporter @Inject constructor(
    private val inbox: SmsInbox,
    private val accounts: AccountRepo,
    private val pipeline: SmsPipeline,
    private val settings: SettingsRepo,
    private val clock: Clock,
) {
    // silent on purpose so an import of years of sms never floods the shade
    // a period lets someone begin fresh instead of pulling in years of old payments
    suspend fun import(period: ImportPeriod = ImportPeriod.ALL, from: LocalDate? = null, reviewOlder: Boolean = true, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): ImportResult {
        val started = clock.now()
        val since = period.since(started, settings.current().cycleStartDay, ZoneId.systemDefault(), from)
        val senders = accounts.activeSenders()
        val messages = try {
            inbox.messagesFrom(senders)
        } catch (_: SecurityException) {
            return ImportResult.NoPermission
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // the phone's sms storage can fail on its own, that must not close the app
            Log.e(TAG, "could not read past messages", e)
            return ImportResult.Unreadable
        }

        val result = read(messages, since, reviewOlder, onProgress)
        settings.setImportSince(since ?: 0)
        settings.setLastImportAt(clock.now())
        settings.setLastReadAt(started)
        return result
    }

    // what arrived while sms access was off or the phone kept the app from waking, everything already known is skipped
    suspend fun catchUp() {
        val s = settings.current()
        if (!s.onboardingDone) return
        val now = clock.now()
        val from = s.lastReadAt ?: s.lastImportAt ?: return settings.setLastReadAt(now)
        val messages = try {
            inbox.messagesSince(accounts.activeSenders(), from - OVERLAP)
        } catch (_: SecurityException) {
            // the date stays, so nothing is lost once access is back
            return
        }
        // checked before any is recorded, two real payments of the same amount only look like copies of each other
        val missed = pipeline.unread(messages.map(::incoming)).toSet()
        val unread = messages.filter { incoming(it) in missed }
        if (unread.isNotEmpty()) read(unread, s.importSince, reviewOlder = true)
        settings.setLastReadAt(now)
    }

    // a bank added after setup is read from the same date as the others, one that was archived from where it stopped
    suspend fun importSender(sender: String, stoppedAt: Long? = null) {
        val s = settings.current()
        // setup ends with its own import
        if (!s.onboardingDone) return
        val messages = try {
            inbox.messagesFrom(listOf(sender))
        } catch (_: SecurityException) {
            return
        }
        val since = s.importSince ?: ImportPeriod.CYCLE.since(clock.now(), s.cycleStartDay, ZoneId.systemDefault())
        read(messages, listOfNotNull(since, stoppedAt).minOrNull(), reviewOlder = false)
    }

    private suspend fun read(messages: List<InboxSms>, since: Long?, reviewOlder: Boolean, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): ImportResult.Done {
        // oldest first so balances move forward and gaps reconcile in order
        // a message that landed before the date stays out even if its sent time claims later
        val sorted = messages.filter { since == null || minOf(it.date, it.sentAt) >= since }.sortedBy { it.sentAt }
        val engine = pipeline.buildEngine()
        val reviewFrom = if (reviewOlder) 0 else ImportPeriod.CYCLE.since(clock.now(), settings.current().cycleStartDay, ZoneId.systemDefault()) ?: 0
        var recorded = 0
        var unmatched = 0
        var skipped = 0
        var failed = 0

        sorted.forEachIndexed { index, sms ->
            val result = runCatching {
                pipeline.process(incoming(sms), engine, reviewFrom)
            }.onFailure { if (it is CancellationException) throw it }
            when (result.getOrNull()) {
                is ProcessResult.Recorded -> recorded++
                is ProcessResult.Unmatched, is ProcessResult.NewSender -> unmatched++
                null -> failed++
                else -> skipped++
            }
            onProgress(index + 1, sorted.size)
        }

        pipeline.fillUnknownBalances(messages.sortedByDescending { it.sentAt }.map(::incoming), engine)
        return ImportResult.Done(sorted.size, recorded, unmatched, skipped, failed)
    }

    private fun incoming(sms: InboxSms) = IncomingSms(sms.address, sms.body, sentAt = sms.sentAt, receivedAt = sms.date, sentAtKnown = sms.sentAtKnown)

    private companion object {
        const val TAG = "SmsImporter"
        // a message can land while the last read was still going
        const val OVERLAP = 10 * 60 * 1000L
    }
}
