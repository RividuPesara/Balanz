package com.balanz.core.sms

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CardBillFiler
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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File

fun CoroutineScope.stop() {
    val job = coroutineContext.job
    runBlocking { withTimeout(10_000) { job.cancelAndJoin() } }
}

class TestGraph(dir: File) {
    val db = inMemoryDb()
    val clock = FixedClock(5_000)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val screens = mutableListOf<ViewModel>()
    val accounts = AccountRepo(db.accountDao(), clock)
    val rules = RuleRepo(db, clock)
    val transactions = TransactionRepo(db.transactionDao(), DbTransaction(db))
    val unmatched = UnmatchedSmsRepo(db.unmatchedSmsDao())
    val settings = SettingsRepo(SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope) { File(dir, "s.preferences_pb") }))
    val categoryRules = CategoryRuleRepo(db.categoryRuleDao(), clock)
    val goals = com.balanz.core.data.GoalRepo(db, clock)
    val tags = com.balanz.core.data.TagRepo(db, clock)
    val plannedPayments = com.balanz.core.data.PlannedPaymentRepo(db, clock)
    val pots by lazy {
        com.balanz.core.data.PotRepo(goals, com.balanz.core.data.UpcomingRepo(transactions, com.balanz.core.data.CategoryRepo(db, clock), accounts, plannedPayments, settings, clock), plannedPayments, clock)
    }
    val cardBills = CardBillFiler(transactions, accounts, settings, DbTransaction(db))
    val pipeline = SmsPipeline(accounts, transactions, unmatched, rules, settings, DbTransaction(db), categoryRules, cardBills)

    fun reader(inbox: SmsInbox) = NewBankReader(SmsImporter(inbox, accounts, pipeline, settings, clock), scope)

    suspend fun addAccount(name: String, sender: String?, suffix: String? = null, balance: Long? = null): Long =
        accounts.add(Account(name = name, iconKey = null, sender = sender, accountSuffix = suffix, balanceCents = balance, balanceUpdatedAt = null))

    fun <T : ViewModel> screen(vm: T): T = vm.also { screens += it }

    // a query still running when the database closes fails whichever test comes next
    fun close() {
        screens.forEach { it.viewModelScope.stop() }
        scope.stop()
        db.close()
    }
}
