package com.balanz.core.model

import java.time.LocalDate

data class PlannedPayment(
    val id: Long = 0,
    val name: String,
    // null for a card bill, which is a new amount every month
    val amountCents: Long?,
    val dayOfMonth: Int,
    val categoryId: Long? = null,
    val cardAccountId: Long? = null,
    val paidThrough: LocalDate? = null,
    val createdAt: Long = 0,
)
