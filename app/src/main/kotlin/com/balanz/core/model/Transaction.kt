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
) {
    // the bank only gave another currency, so the user still has to say how many rupees it was
    val needsAmount: Boolean get() = amountCents == 0L && source == TxnSource.SMS

    // still waiting for the user to say whether it was counted before
    val isUnansweredRepeat: Boolean get() = possibleDuplicateOf != null && status == TxnStatus.PENDING

    // money back takes spending away again, so it is never income
    val isSpending: Boolean get() = type == TxnType.EXPENSE || type == TxnType.REFUND

    val spentCents: Long get() = when (type) {
        TxnType.EXPENSE -> amountCents
        TxnType.REFUND -> -amountCents
        else -> 0
    }

    val foreignAmount: String? get() = note?.takeIf { source == TxnSource.SMS && FOREIGN.matches(it) }

    private companion object {
        val FOREIGN = Regex("""[A-Z]{3} [\d,]+\.\d{2}""")
    }
}
