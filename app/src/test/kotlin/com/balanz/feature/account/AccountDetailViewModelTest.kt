package com.balanz.feature.account

import androidx.lifecycle.SavedStateHandle
import com.balanz.core.data.CategoryRepo
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.TestGraph
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class AccountDetailViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @After fun tearDown() = graph.close()

    @Test fun aNewMonthShowsWithoutLeavingTheScreen() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        graph.clock.time = millis(LocalDate.of(2026, 3, 31))
        val cash = graph.addAccount("Cash", sender = null)
        graph.transactions.insert(Transaction(accountId = cash, type = TxnType.EXPENSE, amountCents = 500_00, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = graph.clock.now()))
        val vm = AccountDetailViewModel(SavedStateHandle(mapOf(AccountDetailViewModel.ACCOUNT_ID_ARG to cash)), graph.accounts, graph.transactions, CategoryRepo(graph.db, graph.clock), graph.settings, graph.clock)
        val watching = launch { vm.state.collect {} }
        withTimeout(5_000) { vm.state.first { it.outThisCycle == 500_00L } }

        graph.clock.time = millis(LocalDate.of(2026, 4, 1))
        main.passTimeUntil { vm.state.value.outThisCycle == 0L }
        watching.cancel()
    }
}
