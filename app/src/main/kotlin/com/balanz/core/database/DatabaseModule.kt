package com.balanz.core.database

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    // never fallbackToDestructiveMigration so a missing migration crashes instead of wiping data
    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        backup: PreMigrationBackup,
    ): AppDatabase {
        backup.runIfNeeded(context, AppDatabase.NAME, targetVersion = DB_VERSION)
        return Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            .addMigrations(*AppDatabase.MANUAL_MIGRATIONS)
            .addCallback(SeedCallback())
            .build()
    }

    @Provides fun accountDao(db: AppDatabase) = db.accountDao()
    @Provides fun categoryDao(db: AppDatabase) = db.categoryDao()
    @Provides fun ruleDao(db: AppDatabase) = db.ruleDao()
    @Provides fun transactionDao(db: AppDatabase) = db.transactionDao()
    @Provides fun unmatchedSmsDao(db: AppDatabase) = db.unmatchedSmsDao()
    @Provides fun categoryRuleDao(db: AppDatabase) = db.categoryRuleDao()
    @Provides fun goalDao(db: AppDatabase) = db.goalDao()
    @Provides fun tagDao(db: AppDatabase) = db.tagDao()
}
