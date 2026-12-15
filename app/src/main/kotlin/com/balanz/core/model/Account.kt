package com.balanz.core.model

data class Account(
    val id: Long = 0,
    val name: String,
    val iconKey: String?,
    val sender: String?,
    val accountSuffix: String?,
    val balanceCents: Long?,
    val balanceUpdatedAt: Long?,
    val isArchived: Boolean = false,
)
