package com.balanz.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

const val DB_VERSION = 3

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        SmsRuleEntity::class,
        TransactionEntity::class,
        UnmatchedSmsEntity::class,
        CategoryRuleEntity::class,
    ],
    version = DB_VERSION,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun ruleDao(): RuleDao
    abstract fun transactionDao(): TransactionDao
    abstract fun unmatchedSmsDao(): UnmatchedSmsDao
    abstract fun categoryRuleDao(): CategoryRuleDao

    companion object {
        const val NAME = "balanz.db"
        val MANUAL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_2_3)
    }
}
