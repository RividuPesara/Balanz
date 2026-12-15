package com.balanz.core.model

data class SmsRule(
    val id: Long = 0,
    val name: String,
    val sender: String,
    val template: String,
    val direction: Direction,
    val askTransfer: Boolean = false,
    val defaultCategoryId: Long? = null,
    val autoConfirm: Boolean = false,
    val priority: Int = 50,
    val isEnabled: Boolean = true,
    val packId: String? = null,
)
