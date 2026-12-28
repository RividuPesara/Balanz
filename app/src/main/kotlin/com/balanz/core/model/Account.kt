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
    // its balance is the credit that is left, which is the bank's money
    val isCredit: Boolean = false,
    // when the user last corrected the balance, everything before that is already in it
    val countedAt: Long? = null,
)
