package com.balanz.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.balanz.core.model.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsDataStore @Inject constructor(
    private val store: DataStore<Preferences>,
) {
    private object Keys {
        val cycleStartDay = intPreferencesKey("cycleStartDay")
        val blockKeywords = stringPreferencesKey("blockKeywords")
        val onboardingDone = booleanPreferencesKey("onboardingDone")
        val lastImportAt = longPreferencesKey("lastImportAt")
        val importSince = longPreferencesKey("importSince")
        val lastReadAt = longPreferencesKey("lastReadAt")
        val lastDbVersion = intPreferencesKey("lastDbVersion")
        val budgetAlertsSent = stringSetPreferencesKey("budgetAlertsSent")
        val totalExcludedAccounts = stringSetPreferencesKey("totalExcludedAccounts")
        val ignoredSenders = stringSetPreferencesKey("ignoredSenders")
        val rollover = booleanPreferencesKey("rollover")
        val budgetExcludedAccounts = stringSetPreferencesKey("budgetExcludedAccounts")
        val budgetAccountsChosen = booleanPreferencesKey("budgetAccountsChosen")
        val dismissedRecurring = stringSetPreferencesKey("dismissedRecurring")
        val cardBillPayees = stringSetPreferencesKey("cardBillPayees")
        val notCardBills = stringSetPreferencesKey("notCardBills")
        val paymentReminders = booleanPreferencesKey("paymentReminders")
        val hiddenUpcoming = stringSetPreferencesKey("hiddenUpcoming")
        val remindersSent = stringSetPreferencesKey("remindersSent")
        val startingBalance = longPreferencesKey("startingBalance")
        val lastUpdateCheckAt = longPreferencesKey("lastUpdateCheckAt")
        val seenVersion = stringPreferencesKey("seenVersion")
    }

    val settings: Flow<Settings> = store.data.map { p ->
        Settings(
            cycleStartDay = p[Keys.cycleStartDay] ?: 1,
            blockKeywords = p[Keys.blockKeywords]?.let(::decode) ?: Settings.DEFAULT_BLOCK_KEYWORDS,
            onboardingDone = p[Keys.onboardingDone] ?: false,
            lastImportAt = p[Keys.lastImportAt],
            importSince = p[Keys.importSince],
            lastReadAt = p[Keys.lastReadAt],
            totalExcludedAccounts = p[Keys.totalExcludedAccounts].orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
            ignoredSenders = p[Keys.ignoredSenders].orEmpty(),
            rollover = p[Keys.rollover] ?: false,
            budgetExcludedAccounts = p[Keys.budgetExcludedAccounts].orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
            budgetAccountsChosen = p[Keys.budgetAccountsChosen] ?: false,
            dismissedRecurring = p[Keys.dismissedRecurring].orEmpty(),
            cardBillPayees = p[Keys.cardBillPayees].orEmpty(),
            notCardBills = p[Keys.notCardBills].orEmpty(),
            paymentReminders = p[Keys.paymentReminders] ?: true,
            hiddenUpcoming = p[Keys.hiddenUpcoming].orEmpty(),
            startingBalanceCents = p[Keys.startingBalance],
            lastUpdateCheckAt = p[Keys.lastUpdateCheckAt],
            seenVersion = p[Keys.seenVersion],
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun setCycleStartDay(day: Int) {
        require(day in 1..31) { "cycle start day must be 1 to 31" }
        store.edit { it[Keys.cycleStartDay] = day }
    }

    suspend fun setBlockKeywords(keywords: List<String>) {
        store.edit { it[Keys.blockKeywords] = encode(keywords) }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        store.edit { it[Keys.onboardingDone] = done }
    }

    suspend fun setLastImportAt(at: Long) {
        store.edit { it[Keys.lastImportAt] = at }
    }

    suspend fun setImportSince(at: Long) {
        store.edit { it[Keys.importSince] = at }
    }

    suspend fun setLastReadAt(at: Long) {
        store.edit { it[Keys.lastReadAt] = at }
    }

    suspend fun setLastUpdateCheckAt(at: Long) {
        store.edit { it[Keys.lastUpdateCheckAt] = at }
    }

    suspend fun setSeenVersion(version: String) {
        store.edit { it[Keys.seenVersion] = version }
    }

    suspend fun lastDbVersion(): Int? = store.data.first()[Keys.lastDbVersion]

    suspend fun setLastDbVersion(version: Int) {
        store.edit { it[Keys.lastDbVersion] = version }
    }

    suspend fun setTotalExcludedAccounts(ids: Set<Long>) {
        store.edit { it[Keys.totalExcludedAccounts] = ids.map { id -> id.toString() }.toSet() }
    }

    suspend fun setBudgetAccounts(excluded: Set<Long>) {
        store.edit {
            it[Keys.budgetExcludedAccounts] = excluded.map { id -> id.toString() }.toSet()
            it[Keys.budgetAccountsChosen] = true
        }
    }

    suspend fun dismissRecurring(key: String) {
        store.edit { it[Keys.dismissedRecurring] = it[Keys.dismissedRecurring].orEmpty() + key }
    }

    suspend fun answerCardBill(key: String, isBill: Boolean) {
        store.edit {
            val (yes, no) = if (isBill) Keys.cardBillPayees to Keys.notCardBills else Keys.notCardBills to Keys.cardBillPayees
            it[yes] = it[yes].orEmpty() + key
            it[no] = it[no].orEmpty() - key
        }
    }

    suspend fun setStartingBalance(cents: Long?) {
        store.edit { if (cents == null) it.remove(Keys.startingBalance) else it[Keys.startingBalance] = cents }
    }

    suspend fun setRollover(on: Boolean) {
        store.edit { it[Keys.rollover] = on }
    }

    suspend fun ignoreSender(sender: String) {
        store.edit { it[Keys.ignoredSenders] = it[Keys.ignoredSenders].orEmpty() + sender.uppercase() }
    }

    suspend fun setPaymentReminders(on: Boolean) {
        store.edit { it[Keys.paymentReminders] = on }
    }

    suspend fun hideUpcoming(key: String) {
        store.edit { it[Keys.hiddenUpcoming] = it[Keys.hiddenUpcoming].orEmpty() + key }
    }

    suspend fun showAllUpcoming() {
        store.edit { it.remove(Keys.hiddenUpcoming) }
    }

    suspend fun remindersSent(): Set<String> = store.data.first()[Keys.remindersSent].orEmpty()

    suspend fun setRemindersSent(keys: Set<String>) {
        store.edit { it[Keys.remindersSent] = keys }
    }

    suspend fun budgetAlertsSent(): Set<String> = store.data.first()[Keys.budgetAlertsSent].orEmpty()

    suspend fun setBudgetAlertsSent(keys: Set<String>) {
        store.edit { it[Keys.budgetAlertsSent] = keys }
    }

    // a string set would lose the order the user sees in settings
    private fun encode(keywords: List<String>): String =
        keywords.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.joinToString("\n")

    private fun decode(raw: String): List<String> = if (raw.isEmpty()) emptyList() else raw.split("\n")
}
