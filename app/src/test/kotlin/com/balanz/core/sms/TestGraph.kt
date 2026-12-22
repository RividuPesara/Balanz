package com.balanz.core.sms

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRuleRepo
import com.balanz.core.data.DbTransaction
import com.balanz.core.data.RuleRepo
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.data.UnmatchedSmsRepo
import com.balanz.core.database.FixedClock
import com.balanz.core.database.inMemoryDb
import com.balanz.core.datastore.SettingsDataStore
import com.balanz.core.model.Account
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File

class TestGraph(dir: File) {
    val db = inMemoryDb()
    val clock = FixedClock(5_000)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val accounts = AccountRepo(db.accountDao(), clock)
    val rules = RuleRepo(db, clock)
    val transactions = TransactionRepo(db.transactionDao(), DbTransaction(db))
    val unmatched = UnmatchedSmsRepo(db.unmatchedSmsDao())
    val settings = SettingsRepo(SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope) { File(dir, "s.preferences_pb") }))
    val categoryRules = CategoryRuleRepo(db.categoryRuleDao(), clock)
    val goals = com.balanz.core.data.GoalRepo(db, clock)
    val tags = com.balanz.core.data.TagRepo(db, clock)
    val pipeline = SmsPipeline(accounts, transactions, unmatched, rules, settings, DbTransaction(db), categoryRules)

    fun reader(inbox: SmsInbox) = NewBankReader(SmsImporter(inbox, accounts, pipeline, settings, clock), scope)

    suspend fun addAccount(name: String, sender: String?, suffix: String? = null, balance: Long? = null): Long =
        accounts.add(Account(name = name, iconKey = null, sender = sender, accountSuffix = suffix, balanceCents = balance, balanceUpdatedAt = null))

    fun close() {
        db.close()
        scope.cancel()
    }
}
