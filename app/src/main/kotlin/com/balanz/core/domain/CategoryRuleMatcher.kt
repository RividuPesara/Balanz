package com.balanz.core.domain

import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.RuleField
import com.balanz.core.model.RuleOp
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import java.time.Instant
import java.time.ZoneId

data class ActiveRule(val rule: CategoryRule, val kind: CategoryKind)

object CategoryRuleMatcher {
    const val MIN_TEXT_CHARS = 3

    // rules run in the user's order and the first one that fits wins
    fun match(rules: List<ActiveRule>, txn: Transaction, zone: ZoneId = ZoneId.systemDefault()): ActiveRule? {
        val kind = when (txn.type) {
            TxnType.EXPENSE -> CategoryKind.EXPENSE
            TxnType.INCOME -> CategoryKind.INCOME
            else -> return null
        }
        return rules.firstOrNull { it.kind == kind && it.rule.enabled && matches(it.rule, txn, zone) }
    }

    fun matches(rule: CategoryRule, txn: Transaction, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val usable = rule.conditions.filter(::isComplete)
        if (usable.size != rule.conditions.size) return false
        if (usable.isEmpty()) return true
        val results = usable.map { holds(it, txn, zone) }
        return if (rule.matchAll) results.all { it } else results.any { it }
    }

    fun isComplete(c: RuleCondition): Boolean = when (c.field) {
        RuleField.AMOUNT, RuleField.DAY_OF_MONTH -> c.number != null && (c.op != RuleOp.BETWEEN || c.number2 != null)
        RuleField.ACCOUNT -> c.number != null
        RuleField.SMS_TEXT, RuleField.SHOP -> (c.text?.trim()?.length ?: 0) >= MIN_TEXT_CHARS
    }

    private fun holds(c: RuleCondition, txn: Transaction, zone: ZoneId): Boolean = when (c.field) {
        RuleField.AMOUNT -> compare(txn.amountCents, c)
        RuleField.DAY_OF_MONTH -> Instant.ofEpochMilli(txn.occurredAt).atZone(zone).dayOfMonth.toLong().let { day -> if (c.wrapsMonth) day >= c.number!! || day <= c.number2!! else compare(day, c) }
        RuleField.ACCOUNT -> txn.accountId == c.number
        RuleField.SMS_TEXT -> txn.rawSms?.contains(c.text!!.trim(), ignoreCase = true) == true
        RuleField.SHOP -> txn.merchant?.contains(c.text!!.trim(), ignoreCase = true) == true
    }

    // the 28th to the 3rd runs over the end of the month
    private val RuleCondition.wrapsMonth get() = op == RuleOp.BETWEEN && number != null && number2 != null && number > number2

    private fun compare(value: Long, c: RuleCondition): Boolean {
        val a = c.number ?: return false
        return when (c.op) {
            RuleOp.EQ, RuleOp.IS -> value == a
            RuleOp.GT -> value > a
            RuleOp.GTE -> value >= a
            RuleOp.LT -> value < a
            RuleOp.LTE -> value <= a
            RuleOp.BETWEEN -> c.number2?.let { b -> value in minOf(a, b)..maxOf(a, b) } ?: false
            RuleOp.CONTAINS -> false
        }
    }
}
