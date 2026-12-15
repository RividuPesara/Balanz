package com.balanz

import android.app.Application
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.notifications.BudgetAlertWatcher
import com.balanz.core.notifications.TxnNotifier
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class BalanzApp : Application() {
    @Inject lateinit var databaseOpener: DatabaseOpener
    @Inject lateinit var notifier: TxnNotifier
    @Inject lateinit var budgetAlerts: BudgetAlertWatcher

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        databaseOpener.open()
        budgetAlerts.start()
    }
}
