package com.balanz.feature.history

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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class HistoryViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.systemDefault()
    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private val graph by lazy { TestGraph(tmp.root).also { it.clock.time = millis(LocalDate.of(2026, 3, 10)) } }
    private val vm by lazy { graph.screen(HistoryViewModel(graph.transactions, graph.accounts, CategoryRepo(graph.db, graph.clock), graph.settings, graph.tags, graph.clock)) }

    @After fun tearDown() = graph.close()

    private fun txn(type: TxnType, accountId: Long? = 1, categoryId: Long? = null) =
        Transaction(accountId = accountId, type = type, amountCents = 100, categoryId = categoryId, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = 0)

    @Test fun filtersByTypeAccountAndCategory() {
        val f = HistoryFilters()
        assertTrue(HistoryViewModel.matches(txn(TxnType.UNKNOWN_OUT), f.copy(type = TypeFilter.OUT)))
        assertFalse(HistoryViewModel.matches(txn(TxnType.TRANSFER_OUT), f.copy(type = TypeFilter.OUT)))
        assertTrue(HistoryViewModel.matches(txn(TxnType.TRANSFER_IN), f.copy(type = TypeFilter.TRANSFER)))
        assertTrue(HistoryViewModel.matches(txn(TxnType.UNKNOWN_IN), f.copy(type = TypeFilter.IN)))
        assertFalse(HistoryViewModel.matches(txn(TxnType.EXPENSE, accountId = 2), f.copy(accountId = 1)))
        assertFalse(HistoryViewModel.matches(txn(TxnType.EXPENSE, categoryId = 3), f.copy(categoryId = 4)))
    }

    @Test fun stepsBackOneCycleAndGroupsByDay() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        listOf(LocalDate.of(2026, 3, 2), LocalDate.of(2026, 2, 20), LocalDate.of(2026, 2, 20), LocalDate.of(2026, 2, 3)).forEach {
            graph.transactions.insert(txn(TxnType.EXPENSE, accountId = null).copy(occurredAt = millis(it), source = TxnSource.MANUAL))
        }

        val now = withTimeout(5_000) { vm.state.first { !it.loading && it.days.isNotEmpty() } }
        assertTrue(now.isCurrent)
        assertEquals(1, now.days.size)

        vm.previous()
        val before = withTimeout(5_000) { vm.state.first { !it.isCurrent && it.cycle?.start == LocalDate.of(2026, 2, 1) } }
        assertEquals(listOf(LocalDate.of(2026, 2, 20), LocalDate.of(2026, 2, 3)), before.days.map { it.date })
        assertEquals(2, before.days.first().items.size)
        assertEquals(300L, before.outCents)

        vm.next()
        vm.next()
        assertTrue(withTimeout(5_000) { vm.state.first { it.isCurrent } }.isCurrent)
    }

    @Test fun aTransferOverTheLastNightIsNotSpendingInTheMonthItLeft() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val (bank, savings) = graph.addAccount("Bank", "BANK") to graph.addAccount("Savings", "SAVE")
        val midnight = LocalDate.of(2026, 3, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        graph.transactions.insert(txn(TxnType.EXPENSE, bank).copy(amountCents = 5_000_00, status = TxnStatus.PENDING, occurredAt = midnight - 5 * 60_000))
        graph.transactions.insert(txn(TxnType.INCOME, savings).copy(amountCents = 5_000_00, status = TxnStatus.PENDING, occurredAt = midnight + 5 * 60_000))
        graph.transactions.insert(txn(TxnType.EXPENSE, bank).copy(occurredAt = millis(LocalDate.of(2026, 2, 3))))

        vm.previous()
        val feb = withTimeout(5_000) { vm.state.first { !it.isCurrent && it.days.size == 2 } }
        assertEquals(100L, feb.outCents)
        assertEquals(1, feb.likelyTransfers)
    }

    @Test fun tagFilterShowsOnlyTaggedTransactions() {
        val txn = com.balanz.core.model.Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 100, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 1)
        val f = HistoryFilters(tagId = 7)
        assertTrue(HistoryViewModel.matches(txn, f, setOf(7, 8)))
        assertFalse(HistoryViewModel.matches(txn, f, setOf(8)))
        assertTrue(HistoryViewModel.matches(txn, HistoryFilters()))
    }

    @Test fun aNewMonthShowsWithoutLeavingTheScreen() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        graph.clock.time = millis(LocalDate.of(2026, 3, 31))
        val watching = launch { vm.state.collect {} }
        withTimeout(5_000) { vm.state.first { it.cycle?.start == LocalDate.of(2026, 3, 1) } }

        graph.clock.time = millis(LocalDate.of(2026, 4, 1))
        main.passTimeUntil { vm.state.value.cycle?.start == LocalDate.of(2026, 4, 1) }
        watching.cancel()
    }

    @Test fun likelyTransfersAndUnexplainedMoneyStayOutOfInAndOut() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK")
        val savings = graph.addAccount("Savings", "SAVE")
        val at = millis(LocalDate.of(2026, 3, 5))
        listOf(
            Triple(bank, TxnType.EXPENSE, 21_025_00L), Triple(savings, TxnType.INCOME, 21_000_00L),
            Triple(bank, TxnType.EXPENSE, 700_00L), Triple(bank, TxnType.UNKNOWN_IN, 80_000_00L),
        ).forEach { (account, type, cents) ->
            graph.transactions.insert(Transaction(accountId = account, type = type, amountCents = cents, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = at))
        }
        val s = withTimeout(5_000) { vm.state.first { it.days.singleOrNull()?.items?.size == 4 } }
        assertEquals(0L to 700_00L, s.inCents to s.outCents)
        assertEquals(80_000_00L, s.unexplainedInCents)
        assertEquals(1, s.likelyTransfers)

        vm.setAccount(bank)
        val filtered = withTimeout(5_000) { vm.state.first { it.filters.accountId == bank } }
        assertEquals(700_00L, filtered.outCents)
    }

    @Test fun theTransferFilterOffersLikelyOnesToLink() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val a = graph.addAccount("Bank", "BANK")
        val b = graph.addAccount("Savings", "SAVE")
        val at = millis(LocalDate.of(2026, 3, 5))
        val pending = txn(TxnType.EXPENSE, a).copy(status = TxnStatus.PENDING, occurredAt = at)
        val out = graph.transactions.insert(pending.copy(amountCents = 5_025_00))
        val inflow = graph.transactions.insert(pending.copy(type = TxnType.INCOME, accountId = b, amountCents = 5_000_00))
        vm.setType(TypeFilter.TRANSFER)

        val s = withTimeout(5_000) { vm.state.first { it.likely.isNotEmpty() } }
        assertEquals(out to inflow, s.likely.single().let { it.outflow.id to it.inflow.id })

        vm.link(s.likely.single())
        val linked = withTimeout(5_000) { vm.state.first { it.likely.isEmpty() && it.days.isNotEmpty() } }
        assertEquals(setOf(out, inflow), linked.days.flatMap { d -> d.items.map { it.id } }.toSet())
    }

    @Test fun searchLooksThroughEveryMonth() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK")
        suspend fun paid(cents: Long, shop: String?, date: LocalDate, note: String? = null) =
            graph.transactions.insert(txn(TxnType.EXPENSE, bank).copy(amountCents = cents, merchant = shop, note = note, occurredAt = millis(date)))
        val old = paid(1_500_75, "KEELLS 100%", LocalDate.of(2025, 6, 1))
        val new = paid(90_00, "Cargills", LocalDate.of(2026, 3, 2), note = "keells card")
        val cafe = paid(80_00, "Cafe", LocalDate.of(2026, 3, 3))
        suspend fun find(text: String, vararg wanted: Long) {
            vm.setSearch(text)
            withTimeout(5_000) { vm.state.first { s -> s.filters.search == text && s.days.flatMap { it.items }.map { it.id }.toSet() == wanted.toSet() } }
        }
        find("Keells", old, new)
        find("1500", old)
        find("100%", old)
        find("5%0")
        find("", new, cafe)
        find("k", new, cafe)
    }
}
