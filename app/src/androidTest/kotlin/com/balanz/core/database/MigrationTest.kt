package com.balanz.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test
    fun migrate1To2_keepsDataAndAddsCategoryRules() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL("INSERT INTO accounts (id, name, iconKey, sender, accountSuffix, balanceCents, balanceUpdatedAt, isArchived) VALUES (1, 'Cash', NULL, NULL, NULL, 50000, NULL, 0)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 2, true).use { db ->
            db.query("SELECT name, balanceCents FROM accounts").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Cash", c.getString(0))
                assertEquals(50000L, c.getLong(1))
            }
            db.query("SELECT COUNT(*) FROM category_rules").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
        }
    }

    @Test
    fun migrate2To3_rewritesRulesAsConditions() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            db.execSQL("INSERT INTO categories (id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived) VALUES (1, 'Rent', 'EXPENSE', 'rent', '#000000', NULL, 0, 0)")
            db.execSQL("INSERT INTO category_rules (id, type, direction, categoryId, accountId, amountCents, merchantText, createdAt) VALUES (4, 'AMOUNT', 'OUT', 1, NULL, 4500000, NULL, 7)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_2_3).use { db ->
            db.query("SELECT name, conditions, enabled FROM category_rules WHERE id = 4").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Exact amount", c.getString(0))
                assertEquals("[{\"field\":\"AMOUNT\",\"op\":\"EQ\",\"number\":4500000}]", c.getString(1))
                assertEquals(1, c.getInt(2))
            }
            db.query("SELECT COUNT(*) FROM category_rules WHERE enabled = 0").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
        }
    }

    @Test
    fun migrate3To4_addsDraftsGoalsAndTags() {
        helper.createDatabase(TEST_DB, 3).use { db ->
            db.execSQL("INSERT INTO categories (id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived) VALUES (1, 'Rent', 'EXPENSE', 'rent', '#000000', 4000000, 0, 0)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 4, true).use { db ->
            db.query("SELECT monthlyBudgetCents, suggestedBudgetCents FROM categories WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(4000000L, c.getLong(0))
                assertTrue(c.isNull(1))
            }
            db.query("SELECT COUNT(*) FROM goals").use { c -> assertTrue(c.moveToFirst()) }
            db.query("SELECT COUNT(*) FROM transaction_tags").use { c -> assertTrue(c.moveToFirst()) }
        }
    }

    @Test
    fun migrate4To5_marksBuiltInBillsAsFixed() {
        helper.createDatabase(TEST_DB, 4).use { db ->
            db.execSQL("INSERT INTO categories (id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived) VALUES (1, 'Rent', 'EXPENSE', 'rent', '#000000', 4000000, 0, 0)")
            db.execSQL("INSERT INTO categories (id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived) VALUES (2, 'Food', 'EXPENSE', 'food', '#000000', NULL, 1, 0)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 5, true).use { db ->
            db.query("SELECT id, isFixed FROM categories ORDER BY id").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(1))
                assertTrue(c.moveToNext())
                assertEquals(0, c.getInt(1))
            }
        }
    }

    @Test
    fun migrate5To6_keepsBudgetsAndAddsDismissedSms() {
        helper.createDatabase(TEST_DB, 5).use { db ->
            db.execSQL("INSERT INTO categories (id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived, isFixed) VALUES (1, 'Rent', 'EXPENSE', 'rent', '#000000', 4000000, 0, 0, 1)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 6, true).use { db ->
            db.query("SELECT monthlyBudgetCents, budgetSetAt FROM categories WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(4000000L, c.getLong(0))
                assertTrue(c.isNull(1))
            }
            db.query("SELECT COUNT(*) FROM dismissed_sms").use { c -> assertTrue(c.moveToFirst()) }
        }
    }

    @Test
    fun migrate6To7_keepsTransactions() {
        helper.createDatabase(TEST_DB, 6).use { db ->
            db.execSQL("INSERT INTO transactions (id, accountId, type, amountCents, status, source, occurredAt, smsHash, possibleDuplicateOf) VALUES (1, 2, 'EXPENSE', 25000, 'PENDING', 'SMS', 9000, 'h', 5)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 7, true).use { db ->
            db.query("SELECT accountId, amountCents, occurredAt, smsHash, possibleDuplicateOf FROM transactions WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(listOf("2", "25000", "9000", "h", "5"), (0..4).map { c.getString(it) })
            }
        }
    }

    @Test
    fun migrate7To8_startsTheBudgetHistoryFromTheBudgetsThatAreSet() {
        helper.createDatabase(TEST_DB, 7).use { db ->
            db.execSQL("INSERT INTO categories (id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived, budgetSetAt) VALUES (1, 'Rent', 'EXPENSE', 'rent', '#000000', 4000000, 0, 0, 900)")
            db.execSQL("INSERT INTO categories (id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived, budgetSetAt) VALUES (2, 'Food', 'EXPENSE', 'food', '#000000', 2500000, 1, 0, NULL)")
            db.execSQL("INSERT INTO categories (id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived) VALUES (3, 'Misc', 'EXPENSE', 'misc', '#000000', NULL, 2, 0)")
            db.execSQL("INSERT INTO accounts (id, name, sender, balanceCents, balanceUpdatedAt, isArchived) VALUES (1, 'Bank', 'BANK', 5000, 10, 0)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 8, true).use { db ->
            db.query("SELECT categoryId, cents, setAt FROM budget_changes ORDER BY categoryId").use { c ->
                val rows = generateSequence { if (c.moveToNext()) (0..2).map(c::getLong) else null }.toList()
                assertEquals(listOf(listOf(1L, 4000000L, 900L), listOf(2L, 2500000L, 0L)), rows)
            }
            db.query("SELECT balanceCents, isCredit, countedAt FROM accounts WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(5000L to 0, c.getLong(0) to c.getInt(1))
                assertTrue(c.isNull(2))
            }
        }
    }

    @Test
    fun migrate8To9_keepsGoalsWithoutADate() {
        helper.createDatabase(TEST_DB, 8).use { db ->
            db.execSQL("INSERT INTO goals (id, name, targetCents, manualCents, createdAt, isArchived) VALUES (1, 'Trip', 6000000, 500, 9, 0)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 9, true).use { db ->
            db.query("SELECT name, targetCents, manualCents, targetDay FROM goals WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(listOf("Trip", "6000000", "500", null), (0..3).map { c.getString(it) })
            }
        }
    }

    @Test
    fun migrate9To10_addsPlannedPayments() {
        helper.createDatabase(TEST_DB, 9).close()
        helper.runMigrationsAndValidate(TEST_DB, 10, true).use { db ->
            db.query("SELECT COUNT(*) FROM planned_payments").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
        }
    }

    @Test
    fun migrate10To11_keepsGoalsAsPotsOfTheirOwn() {
        helper.createDatabase(TEST_DB, 10).use { db ->
            db.execSQL("INSERT INTO goals (id, name, targetCents, manualCents, createdAt, isArchived) VALUES (1, 'Trip', 6000000, 500, 9, 0)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 11, true).use { db ->
            db.query("SELECT name, manualCents, plannedPaymentId, repeatMonths, linkedAt FROM goals WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(listOf("Trip", "500", null, null, null), (0..4).map { c.getString(it) })
            }
            db.query("SELECT COUNT(*) FROM goal_moves").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
        }
    }

    companion object {
        const val TEST_DB = "migration-test"
    }
}
