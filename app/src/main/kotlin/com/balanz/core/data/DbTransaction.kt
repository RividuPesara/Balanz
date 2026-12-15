package com.balanz.core.data

import androidx.room.withTransaction
import com.balanz.core.database.AppDatabase
import javax.inject.Inject

// lets layers above data run several repo calls atomically without touching room
class DbTransaction @Inject constructor(private val db: AppDatabase) {
    suspend operator fun <T> invoke(block: suspend () -> T): T = db.withTransaction(block)
}
