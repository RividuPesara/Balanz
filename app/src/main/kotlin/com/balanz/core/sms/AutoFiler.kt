package com.balanz.core.sms

import com.balanz.core.common.formatMoney
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.CategoryRuleRepo
import com.balanz.core.data.DbTransaction
import com.balanz.core.data.RuleRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.domain.CategoryRuleMatcher
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.RuleField
import com.balanz.core.model.RuleOp
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class AutoFiler @Inject constructor(
    private val rules: CategoryRuleRepo,
    private val transactions: TransactionRepo,
    private val categories: CategoryRepo,
    private val tx: DbTransaction,
    private val smsRules: RuleRepo,
) {
    suspend fun addRule(rule: CategoryRule): Int = tx {
        val id = rules.add(rule)
        fileWaiting(rule.copy(id = id))
    }

    suspend fun updateRule(rule: CategoryRule): Int = tx {
        rules.update(rule)
        fileWaiting(rule)
    }

    // a new or changed rule also files what is already waiting so the inbox empties straight away
    private suspend fun fileWaiting(rule: CategoryRule): Int {
        if (!rule.enabled) return 0
        val category = categories.get(rule.categoryId)?.takeIf { !it.isArchived } ?: return 0
        val type = if (category.kind == CategoryKind.EXPENSE) TxnType.EXPENSE else TxnType.INCOME
        val active = rules.active()
        // same limits as for a new message, a bank rule's own category or transfer prompt wins
        val archived = smsRules.archivedCategories()
        val reserved = smsRules.observeAll().first().filter { it.askTransfer || (it.defaultCategoryId != null && it.defaultCategoryId !in archived) }.map { it.id }.toSet()
        val waiting = transactions.observePending().first()
            // a possible repeat still needs an answer or it would count twice
            .filter { it.type == type && !it.needsAmount && it.possibleDuplicateOf == null && it.ruleId !in reserved && CategoryRuleMatcher.match(active, it)?.rule?.id == rule.id }
        waiting.forEach { transactions.confirmCategory(it.id, category) }
        return waiting.size
    }

    // the second time the same amount on the same account gets the same category it looks like a habit worth a rule
    suspend fun suggestion(txn: Transaction, categoryId: Long): CategoryRule? {
        if (txn.type != TxnType.EXPENSE && txn.type != TxnType.INCOME) return null
        val accountId = txn.accountId ?: return null
        if (CategoryRuleMatcher.match(rules.active(), txn) != null) return null
        if (transactions.countSame(categoryId, accountId, txn.type, txn.amountCents) < SUGGEST_AFTER) return null
        return CategoryRule(
            name = "LKR ${formatMoney(txn.amountCents)} exactly",
            categoryId = categoryId,
            conditions = listOf(
                RuleCondition(RuleField.AMOUNT, RuleOp.EQ, number = txn.amountCents),
                RuleCondition(RuleField.ACCOUNT, RuleOp.IS, number = accountId),
            ),
        )
    }

    private companion object {
        const val SUGGEST_AFTER = 2
    }
}
