package com.balanz.core.database

import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.Tag
import com.balanz.core.model.Goal
import com.balanz.core.model.GoalMove
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.PlannedPayment
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.SmsRule
import com.balanz.core.model.Transaction
import com.balanz.core.model.UnmatchedSms
import kotlinx.serialization.json.Json
import java.time.LocalDate

fun AccountEntity.toModel() = Account(id, name, iconKey, sender, accountSuffix, balanceCents, balanceUpdatedAt, isArchived, isCredit, countedAt)

fun Account.toEntity() = AccountEntity(id, name, iconKey, sender, accountSuffix, balanceCents, balanceUpdatedAt, isArchived, isCredit, countedAt)

fun CategoryEntity.toModel() = Category(id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived, suggestedBudgetCents, isFixed, budgetSetAt)

fun Category.toEntity() = CategoryEntity(id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived, suggestedBudgetCents, isFixed, budgetSetAt)

fun SmsRuleEntity.toModel() = SmsRule(
    id, name, sender, template, direction, askTransfer, defaultCategoryId, autoConfirm, priority, isEnabled, packId,
)

fun SmsRule.toEntity(updatedAt: Long) = SmsRuleEntity(
    id, name, sender, template, direction, askTransfer, defaultCategoryId, autoConfirm, priority, isEnabled, packId, updatedAt,
)

fun TransactionEntity.toModel() = Transaction(
    id, accountId, type, amountCents, categoryId, status, source, occurredAt, windowStart,
    balanceAfterCents, transferGroupId, ruleId, merchant, note, rawSms, smsHash, goalId, possibleDuplicateOf,
)

fun Transaction.toEntity() = TransactionEntity(
    id, accountId, type, amountCents, categoryId, status, source, occurredAt, windowStart,
    balanceAfterCents, transferGroupId, ruleId, merchant, note, rawSms, smsHash, goalId, possibleDuplicateOf,
)

fun UnmatchedSmsEntity.toModel() = UnmatchedSms(id, sender, body, receivedAt, sentAt, smsHash)

fun UnmatchedSms.toEntity() = UnmatchedSmsEntity(id, sender, body, receivedAt, sentAt, smsHash)

private val ruleJson = Json { ignoreUnknownKeys = true }

// a condition this version cannot read is dropped rather than failing the whole list
fun CategoryRuleEntity.toModel() = CategoryRule(
    id = id,
    name = name,
    categoryId = categoryId,
    conditions = runCatching { ruleJson.decodeFromString<List<RuleCondition>>(conditions) }.getOrDefault(emptyList()),
    matchAll = matchAll,
    enabled = enabled,
    sortOrder = sortOrder,
)

fun CategoryRule.toEntity(createdAt: Long) =
    CategoryRuleEntity(id, name, categoryId, ruleJson.encodeToString(conditions), matchAll, enabled, sortOrder, createdAt)

fun GoalEntity.toModel() = Goal(id, name, targetCents, manualCents, createdAt, isArchived, targetDay?.let(LocalDate::ofEpochDay), plannedPaymentId, repeatMonths, linkedAt)

fun Goal.toEntity() = GoalEntity(id, name, targetCents, manualCents, createdAt, isArchived, targetDate?.toEpochDay(), plannedPaymentId, repeatMonths, linkedAt)

fun GoalMoveEntity.toModel() = GoalMove(id, goalId, cents, at)

fun PlannedPaymentEntity.toModel() = PlannedPayment(id, name, amountCents, dayOfMonth, categoryId, cardAccountId, paidThroughDay?.let(LocalDate::ofEpochDay), createdAt)

fun PlannedPayment.toEntity() = PlannedPaymentEntity(id, name, amountCents, dayOfMonth, categoryId, cardAccountId, paidThrough?.toEpochDay(), createdAt)

fun TagEntity.toModel() = Tag(id, name)
