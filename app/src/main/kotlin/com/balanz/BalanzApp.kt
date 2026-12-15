package com.balanz

import android.app.Application
import com.balanz.core.database.DatabaseOpener
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class BalanzApp : Application() {
    @Inject lateinit var databaseOpener: DatabaseOpener

    override fun onCreate() {
        super.onCreate()
        databaseOpener.open()
    }
}
