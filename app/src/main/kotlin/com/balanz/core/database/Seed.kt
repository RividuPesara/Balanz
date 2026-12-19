package com.balanz.core.database

import android.content.ContentValues
import androidx.room.OnConflictStrategy
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.balanz.core.model.CategoryKind.EXPENSE
import com.balanz.core.model.CategoryKind.INCOME

val DEFAULT_CATEGORIES = listOf(
    CategoryEntity(name = "Rent", kind = EXPENSE, iconKey = "rent", colorHex = "#8D6E63", sortOrder = 0, isFixed = true),
    CategoryEntity(name = "Internet", kind = EXPENSE, iconKey = "internet", colorHex = "#42A5F5", sortOrder = 1, isFixed = true),
    CategoryEntity(name = "Food", kind = EXPENSE, iconKey = "food", colorHex = "#66BB6A", sortOrder = 2),
    CategoryEntity(name = "Transport", kind = EXPENSE, iconKey = "transport", colorHex = "#FFA726", sortOrder = 3),
    CategoryEntity(name = "Phone & Bills", kind = EXPENSE, iconKey = "phone_bills", colorHex = "#26C6DA", sortOrder = 4, isFixed = true),
    CategoryEntity(name = "Personal & Fun", kind = EXPENSE, iconKey = "personal", colorHex = "#EC407A", sortOrder = 5),
    CategoryEntity(name = "Health", kind = EXPENSE, iconKey = "health", colorHex = "#EF5350", sortOrder = 6),
    CategoryEntity(name = "Misc", kind = EXPENSE, iconKey = "misc", colorHex = "#78909C", sortOrder = 7),
    CategoryEntity(name = "Salary", kind = INCOME, iconKey = "salary", colorHex = "#2E7D32", sortOrder = 0),
    CategoryEntity(name = "Interest", kind = INCOME, iconKey = "interest", colorHex = "#00897B", sortOrder = 1),
    CategoryEntity(name = "Other income", kind = INCOME, iconKey = "other_income", colorHex = "#5C6BC0", sortOrder = 2),
)

// runs once when the file is first created so user edits are never overwritten
class SeedCallback : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        DEFAULT_CATEGORIES.forEach { c ->
            val values = ContentValues().apply {
                put("name", c.name)
                put("kind", c.kind.name)
                put("iconKey", c.iconKey)
                put("colorHex", c.colorHex)
                putNull("monthlyBudgetCents")
                put("sortOrder", c.sortOrder)
                put("isArchived", 0)
                put("isFixed", if (c.isFixed) 1 else 0)
            }
            db.insert("categories", OnConflictStrategy.ABORT, values)
        }
        EXAMPLE_RULES.forEach(db::execSQL)
    }
}
