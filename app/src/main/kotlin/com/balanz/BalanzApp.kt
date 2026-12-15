package com.balanz

import android.app.Application
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.notifications.TxnNotifier
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class BalanzApp : Application() {
    @Inject lateinit var databaseOpener: DatabaseOpener
    @Inject lateinit var notifier: TxnNotifier

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        databaseOpener.open()
    }
}
