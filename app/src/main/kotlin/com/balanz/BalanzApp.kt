package com.balanz

import android.app.Application
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.notifications.BudgetAlertWatcher
import com.balanz.core.notifications.HandledPaymentWatcher
import com.balanz.core.notifications.PaymentReminderWorker
import com.balanz.core.notifications.TxnNotifier
import com.balanz.feature.widget.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class BalanzApp : Application() {
    @Inject lateinit var databaseOpener: DatabaseOpener
    @Inject lateinit var notifier: TxnNotifier
    @Inject lateinit var budgetAlerts: BudgetAlertWatcher
    @Inject lateinit var handledPayments: HandledPaymentWatcher
    @Inject lateinit var widgets: WidgetUpdater

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        databaseOpener.open()
        budgetAlerts.start()
        handledPayments.start()
        widgets.start()
        PaymentReminderWorker.schedule(this)
    }
}
