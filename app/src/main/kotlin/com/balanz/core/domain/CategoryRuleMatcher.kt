package com.balanz.core.domain

import com.balanz.core.model.CategoryRule
import com.balanz.core.model.CategoryRuleType
import com.balanz.core.model.Direction
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType

object CategoryRuleMatcher {
    const val MIN_MERCHANT_CHARS = 3

    // exact amounts are more specific than merchant text so they are tried first
    fun match(rules: List<CategoryRule>, txn: Transaction): CategoryRule? {
        val direction = when (txn.type) {
            TxnType.EXPENSE -> Direction.OUT
            TxnType.INCOME -> Direction.IN
            else -> return null
        }
        val candidates = rules.filter { it.direction == direction }
        return candidates.firstOrNull { it.type == CategoryRuleType.AMOUNT && amountMatches(it, txn) }
            ?: candidates.firstOrNull { it.type == CategoryRuleType.MERCHANT && merchantMatches(it, txn) }
    }

    private fun amountMatches(rule: CategoryRule, txn: Transaction): Boolean =
        rule.amountCents == txn.amountCents && (rule.accountId == null || rule.accountId == txn.accountId)

    private fun merchantMatches(rule: CategoryRule, txn: Transaction): Boolean {
        val text = rule.merchantText?.trim()?.takeIf { it.length >= MIN_MERCHANT_CHARS } ?: return false
        return txn.merchant?.contains(text, ignoreCase = true) == true
    }
}
