package com.balanz.core.model

data class Settings(
    val cycleStartDay: Int = 1,
    val blockKeywords: List<String> = DEFAULT_BLOCK_KEYWORDS,
    val onboardingDone: Boolean = false,
    val lastImportAt: Long? = null,
    val totalExcludedAccounts: Set<Long> = emptySet(),
    val ignoredSenders: Set<String> = emptySet(),
    val rollover: Boolean = false,
) {
    companion object {
        val DEFAULT_BLOCK_KEYWORDS = listOf("OTP", "PIN", "password", "verification code")
    }
}
