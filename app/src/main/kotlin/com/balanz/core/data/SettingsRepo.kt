package com.balanz.core.data

import com.balanz.core.datastore.SettingsDataStore
import com.balanz.core.model.Settings
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class SettingsRepo @Inject constructor(private val store: SettingsDataStore) {
    val settings: Flow<Settings> = store.settings

    suspend fun current(): Settings = store.current()

    suspend fun setCycleStartDay(day: Int) = store.setCycleStartDay(day)

    suspend fun setBlockKeywords(keywords: List<String>) = store.setBlockKeywords(keywords)

    suspend fun setOnboardingDone(done: Boolean) = store.setOnboardingDone(done)

    suspend fun setLastImportAt(at: Long) = store.setLastImportAt(at)

    suspend fun setImportSince(at: Long) = store.setImportSince(at)

    suspend fun setLastReadAt(at: Long) = store.setLastReadAt(at)
    suspend fun setLastUpdateCheckAt(at: Long) = store.setLastUpdateCheckAt(at)

    suspend fun setSeenVersion(version: String) = store.setSeenVersion(version)

    suspend fun setTotalExcludedAccounts(ids: Set<Long>) = store.setTotalExcludedAccounts(ids)

    suspend fun ignoreSender(sender: String) = store.ignoreSender(sender)

    suspend fun setRollover(on: Boolean) = store.setRollover(on)

    suspend fun setStartingBalance(cents: Long?) = store.setStartingBalance(cents)

    suspend fun setBudgetAccounts(excluded: Set<Long>) = store.setBudgetAccounts(excluded)

    suspend fun dismissRecurring(key: String) = store.dismissRecurring(key)

    suspend fun answerCardBill(key: String, isBill: Boolean) = store.answerCardBill(key, isBill)

    suspend fun setPaymentReminders(on: Boolean) = store.setPaymentReminders(on)

    suspend fun hideUpcoming(key: String) = store.hideUpcoming(key)

    suspend fun showAllUpcoming() = store.showAllUpcoming()

    suspend fun remindersSent(): Set<String> = store.remindersSent()

    suspend fun setRemindersSent(keys: Set<String>) = store.setRemindersSent(keys)

    suspend fun budgetAlertsSent(): Set<String> = store.budgetAlertsSent()

    suspend fun setBudgetAlertsSent(keys: Set<String>) = store.setBudgetAlertsSent(keys)
}
