package com.balanz.core.domain

import com.balanz.core.model.CategoryRule
import com.balanz.core.model.CategoryRuleType
import com.balanz.core.model.Direction
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategoryRuleMatcherTest {

    private fun txn(type: TxnType = TxnType.EXPENSE, cents: Long = 12_000_00, account: Long? = 1, merchant: String? = null) =
        Transaction(accountId = account, type = type, amountCents = cents, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = 0, merchant = merchant)

    private val rentByAmount = CategoryRule(id = 1, type = CategoryRuleType.AMOUNT, direction = Direction.OUT, categoryId = 10, accountId = 1, amountCents = 12_000_00)
    private val foodByShop = CategoryRule(id = 2, type = CategoryRuleType.MERCHANT, direction = Direction.OUT, categoryId = 20, merchantText = "keells")
    private val salary = CategoryRule(id = 3, type = CategoryRuleType.AMOUNT, direction = Direction.IN, categoryId = 30, amountCents = 12_000_00)

    @Test fun amountNeedsSameAmountSideAndAccount() {
        val rules = listOf(rentByAmount, salary)
        assertEquals(10L, CategoryRuleMatcher.match(rules, txn())?.categoryId)
        assertNull(CategoryRuleMatcher.match(listOf(rentByAmount), txn(account = 2)))
        assertNull(CategoryRuleMatcher.match(listOf(rentByAmount), txn(cents = 12_000_01)))
        assertEquals(30L, CategoryRuleMatcher.match(rules, txn(type = TxnType.INCOME, account = 7))?.categoryId)
    }

    @Test fun merchantIsCaseInsensitiveContains() {
        assertEquals(20L, CategoryRuleMatcher.match(listOf(foodByShop), txn(cents = 5, merchant = "KEELLS SUPER KANDY"))?.categoryId)
        assertNull(CategoryRuleMatcher.match(listOf(foodByShop), txn(cents = 5, merchant = "CARGILLS")))
        assertNull(CategoryRuleMatcher.match(listOf(foodByShop), txn(cents = 5, merchant = null)))
        assertNull(CategoryRuleMatcher.match(listOf(foodByShop.copy(merchantText = "ke")), txn(cents = 5, merchant = "KEELLS")))
    }

    @Test fun amountBeatsMerchantAndGapsAreNeverFiled() {
        val both = txn(merchant = "KEELLS")
        assertEquals(10L, CategoryRuleMatcher.match(listOf(foodByShop, rentByAmount), both)?.categoryId)
        assertNull(CategoryRuleMatcher.match(listOf(rentByAmount), txn(type = TxnType.UNKNOWN_OUT)))
        assertNull(CategoryRuleMatcher.match(listOf(rentByAmount), txn(type = TxnType.TRANSFER_OUT)))
    }
}
