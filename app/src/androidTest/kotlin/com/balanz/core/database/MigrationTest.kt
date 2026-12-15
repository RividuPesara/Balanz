package com.balanz.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    // fails as soon as a version step has no migration
    @Test
    fun migrateAll_fromV1ToLatest() {
        helper.createDatabase(TEST_DB, 1).close()
        Room.databaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java, TEST_DB)
            .addMigrations(*AppDatabase.MANUAL_MIGRATIONS)
            .build()
            .apply { openHelper.writableDatabase.close() }
    }

    companion object {
        const val TEST_DB = "migration-test"
    }
}
