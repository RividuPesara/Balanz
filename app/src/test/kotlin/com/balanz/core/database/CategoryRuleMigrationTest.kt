package com.balanz.core.database

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.RuleField
import com.balanz.core.model.RuleOp
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// the emulator job checks the full schema, this checks the sql that rewrites old rules
@RunWith(RobolectricTestRunner::class)
class CategoryRuleMigrationTest {

    private fun v2(): SupportSQLiteDatabase {
        val config = SupportSQLiteOpenHelper.Configuration.builder(ApplicationProvider.getApplicationContext())
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE categories (id INTEGER PRIMARY KEY, name TEXT NOT NULL, kind TEXT NOT NULL, isArchived INTEGER NOT NULL)")
                    db.execSQL(
                        "CREATE TABLE category_rules (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, type TEXT NOT NULL, direction TEXT NOT NULL, " +
                            "categoryId INTEGER NOT NULL, accountId INTEGER, amountCents INTEGER, merchantText TEXT, createdAt INTEGER NOT NULL)",
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    @Test fun oldRulesBecomeConditionsAndExamplesAreAddedSwitchedOff() {
        val db = v2()
        db.execSQL("INSERT INTO categories VALUES (1, 'Rent', 'EXPENSE', 0), (2, 'Food', 'EXPENSE', 0)")
        db.execSQL("INSERT INTO category_rules VALUES (5, 'AMOUNT', 'OUT', 1, 9, 4500000, NULL, 111)")
        db.execSQL("INSERT INTO category_rules VALUES (6, 'MERCHANT', 'OUT', 2, NULL, NULL, 'Bob\"s \\ cafe', 222)")

        MIGRATION_2_3.migrate(db)

        val rows = mutableListOf<List<Any?>>()
        db.query("SELECT id, name, categoryId, conditions, enabled, createdAt FROM category_rules ORDER BY sortOrder").use { c ->
            while (c.moveToNext()) rows += listOf(c.getLong(0), c.getString(1), c.getLong(2), c.getString(3), c.getInt(4), c.getLong(5))
        }
        val decode = { s: Any? -> Json.decodeFromString<List<RuleCondition>>(s as String) }

        assertEquals(4, rows.size)
        assertEquals(listOf(5L, "Exact amount", 1L), rows[0].take(3))
        assertEquals(listOf(RuleCondition(RuleField.AMOUNT, RuleOp.EQ, 4_500_000), RuleCondition(RuleField.ACCOUNT, RuleOp.IS, 9)), decode(rows[0][3]))
        assertEquals(111L, rows[0][5])
        assertEquals(listOf(RuleCondition(RuleField.SHOP, RuleOp.CONTAINS, text = "Bob\"s \\ cafe")), decode(rows[1][3]))
        assertEquals(listOf(1, 1, 0, 0), rows.map { it[4] })
        assertEquals(listOf(1L, 2L), rows.drop(2).map { it[2] })
        rows.drop(2).forEach { decode(it[3]) }
    }
}
