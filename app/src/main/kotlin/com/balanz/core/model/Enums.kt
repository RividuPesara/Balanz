package com.balanz.core.model

enum class Direction { OUT, IN, IGNORE }

enum class TxnType {
    EXPENSE, INCOME, TRANSFER_OUT, TRANSFER_IN, UNKNOWN_IN, UNKNOWN_OUT, REFUND;

    val isOutflow: Boolean get() = this == EXPENSE || this == TRANSFER_OUT || this == UNKNOWN_OUT

    val isTransfer: Boolean get() = this == TRANSFER_IN || this == TRANSFER_OUT
}

enum class TxnStatus { PENDING, CONFIRMED }

enum class TxnSource { SMS, INFERRED, MANUAL }

enum class CategoryKind { EXPENSE, INCOME }
