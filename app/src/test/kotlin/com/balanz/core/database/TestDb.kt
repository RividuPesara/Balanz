package com.balanz.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.balanz.core.data.Clock

fun inMemoryDb(): AppDatabase =
    Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
        .addCallback(SeedCallback())
        .allowMainThreadQueries()
        .build()

class FixedClock(var time: Long = 1_000L) : Clock() {
    override fun now(): Long = time
}
