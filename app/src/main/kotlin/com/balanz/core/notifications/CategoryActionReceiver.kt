package com.balanz.core.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.balanz.core.common.ApplicationScope
import com.balanz.core.common.HiltBroadcastReceiver
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.TransactionRepo
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class CategoryActionReceiver : HiltBroadcastReceiver() {

    @Inject lateinit var transactions: TransactionRepo
    @Inject lateinit var categories: CategoryRepo
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val txnId = intent.getLongExtra(EXTRA_TXN, -1)
        val categoryId = intent.getLongExtra(EXTRA_CATEGORY, -1)
        val tag = intent.getStringExtra(EXTRA_TAG) ?: return
        if (txnId < 0 || categoryId < 0) return
        val pending = goAsync()
        scope.launch {
            try {
                runCatching {
                    categories.get(categoryId)?.let { transactions.confirmIfPending(txnId, it) }
                }.onFailure { Log.e(TAG, "could not set category from notification", it) }
                NotificationManagerCompat.from(context).cancel(tag, txnId.toInt())
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "CategoryAction"
        private const val EXTRA_TXN = "com.balanz.extra.TXN"
        private const val EXTRA_CATEGORY = "com.balanz.extra.CATEGORY"
        private const val EXTRA_TAG = "com.balanz.extra.TAG"

        fun intent(context: Context, tag: String, txnId: Long, categoryId: Long): PendingIntent {
            val intent = Intent(context, CategoryActionReceiver::class.java)
                // extras do not tell two intents apart and a number made from both ids can repeat, android then hands back another button's intent
                .setData(Uri.fromParts("balanz", "category/$tag/$txnId/$categoryId", null))
                .putExtra(EXTRA_TXN, txnId)
                .putExtra(EXTRA_CATEGORY, categoryId)
                .putExtra(EXTRA_TAG, tag)
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
