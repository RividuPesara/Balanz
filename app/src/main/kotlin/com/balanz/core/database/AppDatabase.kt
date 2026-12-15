package com.balanz.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

const val DB_VERSION = 1

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        SmsRuleEntity::class,
        TransactionEntity::class,
        UnmatchedSmsEntity::class,
    ],
    version = DB_VERSION,
    exportSchema = true,
    autoMigrations = [],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun ruleDao(): RuleDao
    abstract fun transactionDao(): TransactionDao
    abstract fun unmatchedSmsDao(): UnmatchedSmsDao

    companion object {
        const val NAME = "balanz.db"
        val MANUAL_MIGRATIONS: Array<Migration> = arrayOf()
    }
}
