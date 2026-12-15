package com.balanz.core.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import androidx.annotation.CallSuper
import com.balanz.core.common.ApplicationScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

// gives hilt a concrete onReceive to inject from since the framework one is abstract
abstract class HiltBroadcastReceiver : BroadcastReceiver() {
    @CallSuper
    override fun onReceive(context: Context, intent: Intent) = Unit
}

@AndroidEntryPoint
class SmsReceiver : HiltBroadcastReceiver() {

    @Inject lateinit var pipeline: SmsPipeline
    @Inject lateinit var alerts: SmsAlerts
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    // hilt injects inside the generated super.onReceive so it must run first
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return

        // long messages arrive split into parts that share a sender
        val bySender = parts.filterNotNull().groupBy { it.originatingAddress.orEmpty() }
        val pending = goAsync()
        scope.launch {
            try {
                bySender.forEach { (sender, msgs) ->
                    runCatching {
                        val sms = IncomingSms(
                            sender = sender,
                            body = msgs.joinToString("") { it.messageBody.orEmpty() },
                            sentAt = msgs.first().timestampMillis,
                            receivedAt = System.currentTimeMillis(),
                        )
                        alerts.announce(pipeline.process(sms))
                    }.onFailure { Log.e(TAG, "could not process sms from $sender", it) }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "SmsReceiver"
    }
}
