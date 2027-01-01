package com.balanz.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

const val DB_VERSION = 11

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        SmsRuleEntity::class,
        TransactionEntity::class,
        UnmatchedSmsEntity::class,
        CategoryRuleEntity::class,
        GoalEntity::class,
        TagEntity::class,
        TransactionTagEntity::class,
        DismissedSmsEntity::class,
        BudgetChangeEntity::class,
        PlannedPaymentEntity::class,
        GoalMoveEntity::class,
    ],
    version = DB_VERSION,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5, spec = FixedBillsSpec::class),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8, spec = BudgetChangesSpec::class),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun ruleDao(): RuleDao
    abstract fun transactionDao(): TransactionDao
    abstract fun unmatchedSmsDao(): UnmatchedSmsDao
    abstract fun categoryRuleDao(): CategoryRuleDao
    abstract fun goalDao(): GoalDao
    abstract fun tagDao(): TagDao
    abstract fun plannedPaymentDao(): PlannedPaymentDao

    companion object {
        const val NAME = "balanz.db"
        val MANUAL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_2_3)
    }
}
