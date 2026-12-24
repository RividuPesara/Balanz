package com.balanz.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.balanz.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class OpenTarget { INBOX, UNMATCHED, BUDGET }

data class OpenRequest(val target: OpenTarget, val id: Long)

data class QuickAction(val label: String, val categoryId: Long)

@Singleton
class TxnNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    companion object {
        const val EXTRA_OPEN = "com.balanz.extra.OPEN"
        const val EXTRA_ID = "com.balanz.extra.ID"
        private val PAYMENT_TAGS = setOf(AlertChannel.EXPENSE.id, AlertChannel.INCOME.id, AlertChannel.UNKNOWN.id, AlertChannel.TRANSFER.id)
    }

    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        val channels = AlertChannel.entries.map { c ->
            NotificationChannel(c.id, c.title, NotificationManager.IMPORTANCE_DEFAULT).apply { description = c.description }
        }
        manager.createNotificationChannels(channels)
    }

    fun canPost(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && manager.areNotificationsEnabled()
    }

    // the tag keeps a transaction id and an unmatched id from replacing each other
    fun post(alert: Alert, target: OpenTarget, id: Long, actions: List<QuickAction> = emptyList()) {
        if (!canPost()) return
        val notification = NotificationCompat.Builder(context, alert.channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title)
            .setContentText(alert.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.text))
            .setContentIntent(openIntent(target, id))
            .setAutoCancel(true)
            .apply { actions.forEach { addAction(0, it.label, CategoryActionReceiver.intent(context, alert.channel.id, id, it.categoryId)) } }
            .build()
        try {
            manager.notify(alert.channel.id, id.toInt(), notification)
        } catch (_: SecurityException) {
            // permission revoked between the check and the post
        }
    }

    fun cancelPayments(ids: List<Long>) = PAYMENT_TAGS.forEach { tag -> ids.forEach { manager.cancel(tag, it.toInt()) } }

    // only payment tags, other notifications use ids from different tables
    fun cancelHandled(pendingIds: Set<Long>) {
        val pending = pendingIds.map { it.toInt() }.toSet()
        manager.activeNotifications.filter { it.tag in PAYMENT_TAGS && it.id !in pending }.forEach { manager.cancel(it.tag, it.id) }
    }

    private fun openIntent(target: OpenTarget, id: Long): PendingIntent {
        // core code cannot see the activity class so it goes through the launcher intent
        val intent = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent())
            .setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_OPEN, target.name)
            .putExtra(EXTRA_ID, id)
        val requestCode = (target.ordinal.toLong() * 1_000_003L + id).toInt()
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
