package com.balanz.core.model

data class Settings(
    val cycleStartDay: Int = 1,
    val blockKeywords: List<String> = DEFAULT_BLOCK_KEYWORDS,
    val onboardingDone: Boolean = false,
    val lastImportAt: Long? = null,
    // where the last import began, 0 when it read everything
    val importSince: Long? = null,
    // up to when the phone's messages were read, null until the app has opened once after setup
    val lastReadAt: Long? = null,
    val totalExcludedAccounts: Set<Long> = emptySet(),
    val ignoredSenders: Set<String> = emptySet(),
    val rollover: Boolean = false,
    val budgetExcludedAccounts: Set<Long> = emptySet(),
    // stays false until the user says which accounts a budget is for, so the question is asked once
    val budgetAccountsChosen: Boolean = false,
    val dismissedRecurring: Set<String> = emptySet(),
    val cardBillPayees: Set<String> = emptySet(),
    val notCardBills: Set<String> = emptySet(),
    val paymentReminders: Boolean = true,
    val hiddenUpcoming: Set<String> = emptySet(),
    // null means worked out from the account balances
    val startingBalanceCents: Long? = null,
    val lastUpdateCheckAt: Long? = null,
    val seenVersion: String? = null,
) {
    companion object {
        val DEFAULT_BLOCK_KEYWORDS = listOf("OTP", "PIN", "password", "verification code")
    }
}
