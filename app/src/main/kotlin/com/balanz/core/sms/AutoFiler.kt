package com.balanz.core.sms

import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.CategoryRuleRepo
import com.balanz.core.data.DbTransaction
import com.balanz.core.data.TransactionRepo
import com.balanz.core.domain.CategoryRuleMatcher
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.CategoryRuleType
import com.balanz.core.model.Direction
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class AutoFiler @Inject constructor(
    private val rules: CategoryRuleRepo,
    private val transactions: TransactionRepo,
    private val categories: CategoryRepo,
    private val tx: DbTransaction,
) {
    // a new rule also files what is already waiting so the inbox empties straight away
    suspend fun addRule(rule: CategoryRule): Int = tx {
        val id = rules.add(rule)
        val category = categories.get(rule.categoryId) ?: return@tx 0
        val waiting = transactions.observePending().first().filter { CategoryRuleMatcher.match(listOf(rule.copy(id = id)), it) != null }
        waiting.forEach { transactions.confirmCategory(it.id, category) }
        waiting.size
    }

    // the second time the same amount on the same account gets the same category it looks like a habit worth a rule
    suspend fun suggestion(txn: Transaction, categoryId: Long): CategoryRule? {
        val direction = when (txn.type) {
            TxnType.EXPENSE -> Direction.OUT
            TxnType.INCOME -> Direction.IN
            else -> return null
        }
        val accountId = txn.accountId ?: return null
        if (CategoryRuleMatcher.match(rules.all(), txn) != null) return null
        if (transactions.countSame(categoryId, accountId, txn.type, txn.amountCents) < SUGGEST_AFTER) return null
        return CategoryRule(type = CategoryRuleType.AMOUNT, direction = direction, categoryId = categoryId, accountId = accountId, amountCents = txn.amountCents)
    }

    private companion object {
        const val SUGGEST_AFTER = 2
    }
}
