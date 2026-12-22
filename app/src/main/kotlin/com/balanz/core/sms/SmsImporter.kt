package com.balanz.core.sms

import com.balanz.core.data.AccountRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.domain.ImportPeriod
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

sealed interface ImportResult {
    data object NoPermission : ImportResult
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
    suspend fun import(period: ImportPeriod = ImportPeriod.ALL, from: LocalDate? = null, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): ImportResult {
        val since = period.since(clock.now(), settings.current().cycleStartDay, ZoneId.systemDefault(), from)
        val senders = accounts.activeSenders()
        val messages = try {
            inbox.messagesFrom(senders)
        } catch (_: SecurityException) {
            return ImportResult.NoPermission
        }

        // oldest first so balances move forward and gaps reconcile in order
        // a message that landed before the date stays out even if its sent time claims later
        val sorted = messages.filter { since == null || minOf(it.date, it.sentAt) >= since }.sortedBy { it.sentAt }
        val engine = pipeline.buildEngine()
        var recorded = 0
        var unmatched = 0
        var skipped = 0
        var failed = 0

        sorted.forEachIndexed { index, sms ->
            val result = runCatching {
                pipeline.process(IncomingSms(sms.address, sms.body, sentAt = sms.sentAt, receivedAt = sms.date, sentAtKnown = sms.sentAtKnown), engine)
            }
            when (result.getOrNull()) {
                is ProcessResult.Recorded -> recorded++
                is ProcessResult.Unmatched, is ProcessResult.NewSender -> unmatched++
                null -> failed++
                else -> skipped++
            }
            onProgress(index + 1, sorted.size)
        }

        settings.setLastImportAt(clock.now())
        return ImportResult.Done(sorted.size, recorded, unmatched, skipped, failed)
    }
}
