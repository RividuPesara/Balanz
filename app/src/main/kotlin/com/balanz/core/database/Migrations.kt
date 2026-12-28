package com.balanz.core.database

import androidx.room.migration.AutoMigrationSpec
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private fun exampleRule(name: String, category: String, conditions: String) =
    "INSERT INTO category_rules (name, categoryId, conditions, matchAll, enabled, sortOrder, createdAt) " +
        "SELECT '$name', id, '$conditions', 1, 0, (SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM category_rules), 0 " +
        "FROM categories WHERE name = '$category' AND kind = 'EXPENSE' AND isArchived = 0 LIMIT 1"

// switched off so they only show how rules work until the user turns one on
val EXAMPLE_RULES = listOf(
    exampleRule(
        "Big payment early in the month is rent",
        "Rent",
        """[{"field":"AMOUNT","op":"GTE","number":3000000},{"field":"DAY_OF_MONTH","op":"BETWEEN","number":1,"number2":7}]""",
    ),
    exampleRule(
        "Small card payments are food",
        "Food",
        """[{"field":"SMS_TEXT","op":"CONTAINS","text":"POS/ATM"},{"field":"AMOUNT","op":"LT","number":150000}]""",
    ),
)

// category rules grew from one fixed shape into a list of conditions so old rows are rewritten as conditions
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE `category_rules_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                "`categoryId` INTEGER NOT NULL, `conditions` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, " +
                "`sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        db.execSQL(
            """
            INSERT INTO category_rules_new (id, name, categoryId, conditions, matchAll, enabled, sortOrder, createdAt)
            SELECT id,
                CASE type WHEN 'AMOUNT' THEN 'Exact amount' ELSE 'Shop name' END,
                categoryId,
                CASE type
                    WHEN 'AMOUNT' THEN '[{"field":"AMOUNT","op":"EQ","number":' || COALESCE(amountCents, 0) || '}' ||
                        CASE WHEN accountId IS NOT NULL THEN ',{"field":"ACCOUNT","op":"IS","number":' || accountId || '}' ELSE '' END || ']'
                    ELSE '[{"field":"SHOP","op":"CONTAINS","text":"' ||
                        replace(replace(COALESCE(merchantText, ''), '\', '\\'), '"', '\"') || '"}]'
                END,
                1, 1, id, createdAt
            FROM category_rules
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE category_rules")
        db.execSQL("ALTER TABLE category_rules_new RENAME TO category_rules")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_category_rules_categoryId` ON `category_rules` (`categoryId`)")
        EXAMPLE_RULES.forEach(db::execSQL)
    }
}

// every budget there is starts its history with the amount it has now
class BudgetChangesSpec : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT INTO budget_changes (categoryId, cents, setAt) SELECT id, monthlyBudgetCents, COALESCE(budgetSetAt, 0) FROM categories WHERE monthlyBudgetCents IS NOT NULL")
    }
}

// the built in bill categories start as fixed bills and the user can switch any category later
class FixedBillsSpec : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE categories SET isFixed = 1 WHERE kind = 'EXPENSE' AND iconKey IN ('rent', 'internet', 'phone_bills')")
    }
}
