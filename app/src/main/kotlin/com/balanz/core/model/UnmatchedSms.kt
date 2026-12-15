package com.balanz.core.model

data class UnmatchedSms(
    val id: Long = 0,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    val sentAt: Long,
    val smsHash: String,
)
