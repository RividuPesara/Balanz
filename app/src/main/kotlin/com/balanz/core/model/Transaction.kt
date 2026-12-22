package com.balanz.core.model

data class Transaction(
    val id: Long = 0,
    val accountId: Long?,
    val type: TxnType,
    val amountCents: Long,
    val categoryId: Long? = null,
    val status: TxnStatus,
    val source: TxnSource,
    val occurredAt: Long,
    val windowStart: Long? = null,
    val balanceAfterCents: Long? = null,
    val transferGroupId: String? = null,
    val ruleId: Long? = null,
    val merchant: String? = null,
    val note: String? = null,
    val rawSms: String? = null,
    val smsHash: String? = null,
    val goalId: Long? = null,
    val possibleDuplicateOf: Long? = null,
)
