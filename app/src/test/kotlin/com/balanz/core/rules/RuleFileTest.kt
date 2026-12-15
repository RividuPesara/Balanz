package com.balanz.core.rules

import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleFileTest {

    private val food = Category(id = 3, name = "Food", kind = CategoryKind.EXPENSE, iconKey = "food", colorHex = "#000000", sortOrder = 0)
    private val salary = Category(id = 9, name = "Salary", kind = CategoryKind.INCOME, iconKey = "salary", colorHex = "#000000", sortOrder = 0)
    private val template = "POS/ATM Transaction Rs {amount} From A/C No {account}. Balance available Rs {balance}{*}"

    private fun rule(template: String = this.template, direction: Direction = Direction.OUT, categoryId: Long? = food.id, autoConfirm: Boolean = true) =
        SmsRule(name = "Card", sender = "BOC", template = template, direction = direction, defaultCategoryId = categoryId, autoConfirm = autoConfirm, priority = 10)

    private fun roundTrip(vararg rules: SmsRule, names: Map<Long, String> = mapOf(food.id to "Food")) =
        RuleFile.decode(RuleFile.encode(rules.toList(), names)).getOrThrow()

    @Test fun roundTripKeepsEverythingAndMapsCategoryByName() {
        val content = roundTrip(rule())
        val entry = content.rules.single()
        assertEquals("Food", entry.category)
        assertEquals(RuleFileContent.FORMAT, content.format)

        val plan = RuleFile.plan(content, existing = emptyList(), categories = listOf(food.copy(id = 77)))
        val imported = plan.rules.single()
        assertEquals(template, imported.template)
        assertEquals(77L, imported.defaultCategoryId)
        assertTrue(imported.autoConfirm)
        assertEquals(0, imported.id)
    }

    @Test fun missingCategoryIsLeftBlankAndAutoConfirmTurnsOff() {
        val plan = RuleFile.plan(roundTrip(rule()), emptyList(), categories = listOf(salary.copy(name = "Food")))
        assertNull(plan.rules.single().defaultCategoryId)
        assertFalse(plan.rules.single().autoConfirm)
        assertEquals(1, plan.uncategorised)
    }

    @Test fun duplicatesAndInvalidRulesAreSkipped() {
        val content = roundTrip(rule(), rule(template = "Rs {amount}"), rule(template = "Paid {amount} {amount} at the shop today ok"))
        val plan = RuleFile.plan(content, existing = listOf(rule().copy(id = 5, sender = "boc")), categories = listOf(food))
        assertTrue(plan.rules.isEmpty())
        assertEquals(1, plan.duplicates)
        assertEquals(2, plan.invalid)
    }

    @Test fun badFilesAreRefused() {
        fun error(text: String) = (RuleFile.decode(text).exceptionOrNull() as RuleFileException).error
        assertEquals(RuleFileError.NotARuleFile, error("not json"))
        assertEquals(RuleFileError.NotARuleFile, error("""{"format":"other","version":1,"rules":[]}"""))
        assertEquals(RuleFileError.TooNew, error("""{"format":"balanz-rules","version":99,"rules":[]}"""))
        assertEquals(RuleFileError.TooBig, error("x".repeat(RuleFile.MAX_BYTES + 1)))
    }

    @Test fun unknownFieldsFromNewerFilesAreIgnored() {
        val text = """{"format":"balanz-rules","version":1,"extra":true,"rules":[{"name":"Card","sender":"BOC","template":"$template","direction":"OUT","colour":"red"}]}"""
        assertEquals(1, RuleFile.plan(RuleFile.decode(text).getOrThrow(), emptyList(), emptyList()).rules.size)
    }
}
