package com.balanz.core.domain

import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.RuleField
import com.balanz.core.model.RuleOp
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class CategoryRuleMatcherTest {

    private val zone = ZoneOffset.UTC
    private fun on(day: Int) = LocalDate.of(2026, 3, day).atTime(12, 0).toInstant(zone).toEpochMilli()

    private fun txn(type: TxnType = TxnType.EXPENSE, cents: Long = 45_000_00, account: Long? = 1, day: Int = 2, sms: String? = null, merchant: String? = null) =
        Transaction(accountId = account, type = type, amountCents = cents, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = on(day), rawSms = sms, merchant = merchant)

    private fun rule(vararg c: RuleCondition, all: Boolean = true, category: Long = 10, enabled: Boolean = true) =
        CategoryRule(name = "r", categoryId = category, conditions = c.toList(), matchAll = all, enabled = enabled)

    private fun out(r: CategoryRule) = ActiveRule(r, CategoryKind.EXPENSE)

    private val rent = rule(RuleCondition(RuleField.AMOUNT, RuleOp.GTE, 30_000_00), RuleCondition(RuleField.DAY_OF_MONTH, RuleOp.BETWEEN, 1, 7))

    @Test fun allConditionsMustHoldForAnAndRule() {
        assertTrue(CategoryRuleMatcher.matches(rent, txn(), zone))
        assertFalse(CategoryRuleMatcher.matches(rent, txn(day = 15), zone))
        assertFalse(CategoryRuleMatcher.matches(rent, txn(cents = 29_999_99), zone))
    }

    @Test fun anyConditionIsEnoughForAnOrRule() {
        val either = rule(RuleCondition(RuleField.AMOUNT, RuleOp.LT, 1_000_00), RuleCondition(RuleField.SMS_TEXT, RuleOp.CONTAINS, text = "pos/atm"), all = false)
        assertTrue(CategoryRuleMatcher.matches(either, txn(cents = 500_00), zone))
        assertTrue(CategoryRuleMatcher.matches(either, txn(sms = "POS/ATM Transaction Rs 45,000"), zone))
        assertFalse(CategoryRuleMatcher.matches(either, txn(sms = "CEFT Transfer"), zone))
    }

    @Test fun comparisonsCoverEveryOperator() {
        fun amount(op: RuleOp, a: Long, b: Long? = null) = CategoryRuleMatcher.matches(rule(RuleCondition(RuleField.AMOUNT, op, a, b)), txn(cents = 100), zone)
        assertTrue(amount(RuleOp.EQ, 100))
        assertTrue(amount(RuleOp.GT, 99))
        assertFalse(amount(RuleOp.GT, 100))
        assertTrue(amount(RuleOp.GTE, 100))
        assertTrue(amount(RuleOp.LT, 101))
        assertTrue(amount(RuleOp.LTE, 100))
        assertTrue(amount(RuleOp.BETWEEN, 200, 50))
        assertFalse(amount(RuleOp.BETWEEN, 101, 200))
    }

    @Test fun noConditionsCatchesEverythingOnItsSideOnly() {
        val all = out(rule())
        assertEquals(all, CategoryRuleMatcher.match(listOf(all), txn(), zone))
        assertNull(CategoryRuleMatcher.match(listOf(all), txn(type = TxnType.INCOME), zone))
        assertNull(CategoryRuleMatcher.match(listOf(all), txn(type = TxnType.TRANSFER_OUT), zone))
    }

    @Test fun firstEnabledRuleInOrderWins() {
        val off = out(rule(category = 1, enabled = false))
        val first = out(rent.copy(categoryId = 2))
        val second = out(rule(category = 3))
        assertEquals(2L, CategoryRuleMatcher.match(listOf(off, first, second), txn(), zone)?.rule?.categoryId)
        assertEquals(3L, CategoryRuleMatcher.match(listOf(off, first, second), txn(day = 20), zone)?.rule?.categoryId)
    }

    @Test fun halfFilledConditionsNeverMatch() {
        assertFalse(CategoryRuleMatcher.matches(rule(RuleCondition(RuleField.SHOP, RuleOp.CONTAINS, text = "ke")), txn(merchant = "KEELLS"), zone))
        assertFalse(CategoryRuleMatcher.matches(rule(RuleCondition(RuleField.AMOUNT, RuleOp.BETWEEN, 1)), txn(), zone))
        assertTrue(CategoryRuleMatcher.matches(rule(RuleCondition(RuleField.ACCOUNT, RuleOp.IS, 1)), txn(), zone))
        assertFalse(CategoryRuleMatcher.matches(rule(RuleCondition(RuleField.ACCOUNT, RuleOp.IS, 1)), txn(account = 2), zone))
    }

    @Test fun daysCanGoRoundTheEndOfTheMonth() {
        val days = rule(RuleCondition(RuleField.DAY_OF_MONTH, RuleOp.BETWEEN, 28, 3))
        assertEquals(listOf(1, 2, 3, 28, 29, 30, 31), (1..31).filter { CategoryRuleMatcher.matches(days, txn(day = it), zone) })
    }
}
