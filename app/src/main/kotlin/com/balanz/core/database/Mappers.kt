package com.balanz.core.database

import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.SmsRule
import com.balanz.core.model.Transaction
import com.balanz.core.model.UnmatchedSms

fun AccountEntity.toModel() = Account(id, name, iconKey, sender, accountSuffix, balanceCents, balanceUpdatedAt, isArchived)

fun Account.toEntity() = AccountEntity(id, name, iconKey, sender, accountSuffix, balanceCents, balanceUpdatedAt, isArchived)

fun CategoryEntity.toModel() = Category(id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived)

fun Category.toEntity() = CategoryEntity(id, name, kind, iconKey, colorHex, monthlyBudgetCents, sortOrder, isArchived)

fun SmsRuleEntity.toModel() = SmsRule(
    id, name, sender, template, direction, askTransfer, defaultCategoryId, autoConfirm, priority, isEnabled, packId,
)

fun SmsRule.toEntity(updatedAt: Long) = SmsRuleEntity(
    id, name, sender, template, direction, askTransfer, defaultCategoryId, autoConfirm, priority, isEnabled, packId, updatedAt,
)

fun TransactionEntity.toModel() = Transaction(
    id, accountId, type, amountCents, categoryId, status, source, occurredAt, windowStart,
    balanceAfterCents, transferGroupId, ruleId, merchant, note, rawSms, smsHash,
)

fun Transaction.toEntity() = TransactionEntity(
    id, accountId, type, amountCents, categoryId, status, source, occurredAt, windowStart,
    balanceAfterCents, transferGroupId, ruleId, merchant, note, rawSms, smsHash,
)

fun UnmatchedSmsEntity.toModel() = UnmatchedSms(id, sender, body, receivedAt, sentAt, smsHash)

fun UnmatchedSms.toEntity() = UnmatchedSmsEntity(id, sender, body, receivedAt, sentAt, smsHash)

fun CategoryRuleEntity.toModel() = CategoryRule(id, type, direction, categoryId, accountId, amountCents, merchantText)

fun CategoryRule.toEntity(createdAt: Long) = CategoryRuleEntity(id, type, direction, categoryId, accountId, amountCents, merchantText, createdAt)
