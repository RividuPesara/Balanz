package com.balanz.feature.home

import com.balanz.core.data.CategoryRepo
import com.balanz.core.model.CategoryKind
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
import com.balanz.core.domain.PaceLevel
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class HomeViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.systemDefault()
    private fun millis(date: LocalDate, hour: Int = 12) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private val graph by lazy { TestGraph(tmp.root).also { it.clock.time = millis(LocalDate.of(2026, 3, 10)) } }
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }
    private val vm by lazy { graph.screen(HomeViewModel(graph.accounts, categories, graph.transactions, graph.settings, graph.clock, graph.pots)) }

    @After fun tearDown() = graph.close()

    private suspend fun add(type: TxnType, cents: Long, date: LocalDate, status: TxnStatus = TxnStatus.CONFIRMED, categoryId: Long? = null): Long =
        graph.transactions.insert(
            Transaction(
                accountId = null, type = type, amountCents = cents, categoryId = categoryId,
                status = status, source = TxnSource.MANUAL, occurredAt = millis(date), merchant = "Shop",
            ),
        )

    @Test fun totalsCoverOnlyTheCurrentCycle() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        add(TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 3, 2))
        add(TxnType.EXPENSE, 500_00, LocalDate.of(2026, 3, 9))
        add(TxnType.INCOME, 80_000_00, LocalDate.of(2026, 3, 1))
        add(TxnType.EXPENSE, 9_999_00, LocalDate.of(2026, 2, 27))

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.spentCents == 1_500_00L } }
        assertEquals(80_000_00L, s.inCents)
        assertEquals(LocalDate.of(2026, 3, 1), s.cycle!!.start)
        assertEquals(22, s.daysLeft)
        assertEquals(31, s.cycleDays)
        assertEquals(10, s.cumulative.size)
        assertEquals(1_000_00f, s.cumulative[1])
        assertEquals(1_500_00f, s.cumulative[9])
        assertEquals(80_000_00L - 1_500_00L, s.savedCents)
    }

    @Test fun spendingIsComparedWithTheSameDayLastCycle() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        add(TxnType.EXPENSE, 4_000_00, LocalDate.of(2026, 2, 3))
        add(TxnType.EXPENSE, 7_000_00, LocalDate.of(2026, 2, 20))
        add(TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 3, 2))

        val s = withTimeout(5_000) { vm.state.first { it.spentCents == 1_000_00L && it.previousCumulative.isNotEmpty() } }
        assertEquals(28, s.previousCumulative.size)
        assertEquals(11_000_00f, s.previousCumulative.last())
        assertEquals(-3_000_00L, s.versusLastCents)
    }

    @Test fun leftOutAccountsAreNotInTheTotal() = runBlocking<Unit> {
        graph.addAccount("Spending", sender = "A", balance = 10_000_00)
        val savings = graph.addAccount("Savings", sender = "B", balance = 500_000_00)
        withTimeout(5_000) { vm.state.first { it.accounts.size == 2 } }
        vm.setCounted(savings, false)
        val s = withTimeout(5_000) { vm.state.first { it.excluded.isNotEmpty() } }
        assertEquals(10_000_00L, s.totalBalanceCents)
        assertEquals(1, s.counted.size)
    }

    @Test fun cycleFollowsTheChosenStartDay() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(25)
        val s = withTimeout(5_000) { vm.state.first { it.cycle?.start == LocalDate.of(2026, 2, 25) } }
        assertEquals(15, s.daysLeft)
        assertEquals(28, s.cycleDays)
    }

    @Test fun pendingCountAndBudgetLeftAreShown() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first()
        categories.setBudget(food.id, 10_000_00)
        add(TxnType.EXPENSE, 2_500_00, LocalDate.of(2026, 3, 5), TxnStatus.PENDING, food.id)

        val s = withTimeout(5_000) { vm.state.first { it.pendingCount == 1 && it.budget?.leftThisCycleCents == 7_500_00L } }
        assertEquals(10_000_00L, s.budget!!.totalBudgetCents)
    }

    @Test fun itemsWaitingForReviewCountAndAreMentioned() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        add(TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 3, 2))
        add(TxnType.EXPENSE, 6_500_00, LocalDate.of(2026, 3, 3), TxnStatus.PENDING)
        add(TxnType.INCOME, 9_000_00, LocalDate.of(2026, 3, 3), TxnStatus.PENDING)

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.pendingCount == 2 && it.spentCents > 0 } }
        assertEquals(9_000_00L, s.inCents)
        assertEquals(7_500_00L, s.spentCents)
        assertEquals(7_500_00f, s.cumulative.last())
        assertEquals(2, s.reviewCount)
    }

    @Test fun aLikelyTransferCountsAsNeitherInNorOut() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK")
        val savings = graph.addAccount("Savings", "SAVE")
        add(TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 3, 2))
        addTo(bank, TxnType.EXPENSE, 21_025_00, LocalDate.of(2026, 3, 5))
        addTo(savings, TxnType.INCOME, 21_000_00, LocalDate.of(2026, 3, 5))

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.pendingCount == 2 && it.spentCents > 0 } }
        assertEquals(0L, s.inCents)
        assertEquals(1_000_00L, s.spentCents)
        assertEquals(1, s.likelyTransfers)
        assertEquals(0, s.reviewCount)
    }

    @Test fun unexplainedMoneyIsShownOnItsOwn() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK")
        addTo(bank, TxnType.UNKNOWN_IN, 80_000_00, LocalDate.of(2026, 3, 5))
        addTo(bank, TxnType.UNKNOWN_OUT, 300_00, LocalDate.of(2026, 3, 6))

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.pendingCount == 2 } }
        assertEquals(80_000_00L, s.unexplainedInCents)
        assertEquals(300_00L, s.unexplainedOutCents)
        assertEquals(0L, s.inCents)
    }

    @Test fun anArchivedAccountLeavesEveryFigure() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val old = graph.addAccount("Old card", "OLD")
        add(TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 3, 2))
        graph.transactions.insert(Transaction(accountId = old, type = TxnType.EXPENSE, amountCents = 9_000_00, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, 3, 3))))
        withTimeout(5_000) { vm.state.first { it.spentCents == 10_000_00L } }

        graph.accounts.setArchived(old, true)
        // each part of home refreshes on its own so wait until all of them have dropped the account
        withTimeout(5_000) { vm.state.first { st -> st.spentCents == 1_000_00L && st.accounts.none { it.id == old } && st.recent.none { it.accountId == old } } }

        graph.accounts.setArchived(old, false)
        withTimeout(5_000) { vm.state.first { it.spentCents == 10_000_00L } }
    }

    @Test fun leavingAnAccountOutOfTheTotalLeavesItOutOfTheMonthToo() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val card = graph.addAccount("Card", "CARD")
        add(TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 3, 2))
        graph.transactions.insert(Transaction(accountId = card, type = TxnType.EXPENSE, amountCents = 9_000_00, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, 3, 3))))
        withTimeout(5_000) { vm.state.first { it.spentCents == 10_000_00L && it.accounts.isNotEmpty() } }

        vm.setCounted(card, false)
        val s = withTimeout(5_000) { vm.state.first { st -> st.spentCents == 1_000_00L && st.recent.none { it.accountId == card } } }
        assertEquals(1_000_00f, s.cumulative.last())

        vm.setCounted(card, true)
        withTimeout(5_000) { vm.state.first { it.spentCents == 10_000_00L } }
    }

    @Test fun withBudgetsTheChartFollowsBudgetedSpendingAgainstAnEvenPace() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "food" }
        categories.setBudget(food.id, 31_000_00)
        add(TxnType.EXPENSE, 2_000_00, LocalDate.of(2026, 3, 2), categoryId = food.id)
        add(TxnType.EXPENSE, 50_000_00, LocalDate.of(2026, 3, 2))

        val s = withTimeout(5_000) { vm.state.first { st -> st.pace?.byBudget == true && st.spentCents == 52_000_00L } }
        val pace = s.pace!!
        assertEquals(2_000_00f, pace.line.last())
        assertEquals(10 * 1_000_00L, pace.reference[pace.line.lastIndex].toLong())
        assertEquals(PaceLevel.ON_TRACK, pace.level)
    }

    @Test fun balanceIsUnknownUntilAnAccountReportsOne() = runBlocking<Unit> {
        graph.addAccount("Cash", sender = null)
        val before = withTimeout(5_000) { vm.state.first { it.accounts.size == 1 } }
        assertEquals(false, before.hasBalances)
        assertNull(before.accounts.single().balanceCents)

        graph.addAccount("Bank", sender = "BANK", balance = 12_345_00)
        val after = withTimeout(5_000) { vm.state.first { it.accounts.size == 2 } }
        assertEquals(true, after.hasBalances)
        assertEquals(12_345_00L, after.totalBalanceCents)
    }

    @Test fun aBudgetSetThisCycleHasNothingToCarryOver() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        graph.settings.setRollover(true)
        val (food, transport) = categories.observeActive(CategoryKind.EXPENSE).first().filter { !it.isFixed }
        graph.clock.time = millis(LocalDate.of(2026, 2, 1))
        categories.setBudget(transport.id, 1_000_00)
        graph.clock.time = millis(LocalDate.of(2026, 3, 10))
        categories.setBudget(transport.id, 2_000_00)
        categories.update(categories.get(food.id)!!.copy(monthlyBudgetCents = 20_000_00))
        val s = withTimeout(5_000) { vm.state.first { it.budget?.budgeted?.size == 2 } }
        val carried = s.budget!!.budgeted.associate { it.category.id to it.carriedCents }
        assertEquals(mapOf(food.id to 0L, transport.id to 1_000_00L), carried)
    }

    private suspend fun addTo(accountId: Long, type: TxnType, cents: Long, date: LocalDate) {
        graph.transactions.insert(
            Transaction(accountId = accountId, type = type, amountCents = cents, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = millis(date)),
        )
    }

    @Test fun theFirstCycleCountsWhatTheAccountsHeldWhenItBegan() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK", balance = 100_000_00)
        val savings = graph.addAccount("Savings", "SAVE", balance = 50_000_00)
        addTo(bank, TxnType.EXPENSE, 20_000_00, LocalDate.of(2026, 3, 4))
        addTo(bank, TxnType.INCOME, 5_000_00, LocalDate.of(2026, 3, 5))
        graph.settings.setTotalExcludedAccounts(setOf(savings))

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.startingCents > 0 && it.excluded.isNotEmpty() } }
        assertEquals(115_000_00L, s.startingCents)
        assertEquals(120_000_00L, s.moneyInCents)
        assertEquals(false, s.startingIsYours)
    }

    @Test fun aHalfImportedLastMonthIsNotComparedWith() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        add(TxnType.EXPENSE, 200_00, LocalDate.of(2026, 2, 9))
        add(TxnType.EXPENSE, 9_000_00, LocalDate.of(2026, 3, 5))

        val s = withTimeout(5_000) { vm.state.first { it.spentCents == 9_000_00L } }
        assertNull(s.versusLastCents)
        assertNull(s.pace!!.diffCents)
    }

    @Test fun laterCyclesCountOnlyRealIncome() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK", balance = 100_000_00)
        addTo(bank, TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 2, 20))

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.accounts.isNotEmpty() } }
        assertEquals(0L, s.startingCents)
    }

    @Test fun aStartingBalanceTypedByTheUserWins() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        graph.addAccount("Bank", "BANK", balance = 100_000_00)
        vm.setStartingBalance(60_000_00)

        val s = withTimeout(5_000) { vm.state.first { it.startingIsYours } }
        assertEquals(60_000_00L, s.startingCents)
        vm.setStartingBalance(null)
        assertEquals(100_000_00L, withTimeout(5_000) { vm.state.first { !it.startingIsYours && it.accounts.isNotEmpty() } }.startingCents)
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

    @Test fun aPossibleDuplicateWaitsOutsideTheTotals() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val first = add(TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 3, 2))
        val copy = add(TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 3, 2), TxnStatus.PENDING)
        graph.transactions.update(graph.transactions.get(copy)!!.copy(possibleDuplicateOf = first))
        withTimeout(5_000) { vm.state.first { !it.loading && it.pendingCount == 1 && it.spentCents == 1_000_00L } }

        graph.transactions.clearDuplicate(copy)
        withTimeout(5_000) { vm.state.first { it.spentCents == 2_000_00L } }
    }

    @Test fun spendingLeftOutOfTheBudgetLineIsMentioned() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.name == "Food" }
        categories.setBudget(food.id, 10_000_00)
        add(TxnType.EXPENSE, 1_000_00, LocalDate.of(2026, 3, 2), categoryId = food.id)
        add(TxnType.EXPENSE, 6_500_00, LocalDate.of(2026, 3, 3), TxnStatus.PENDING)
        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.spentCents == 7_500_00L && it.budget != null } }
        assertEquals(6_500_00L, s.unfiledCents)
    }

    @Test fun savedCountsMoneyThatIsNotExplainedYet() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        add(TxnType.EXPENSE, 900_00, LocalDate.of(2026, 2, 27))
        add(TxnType.EXPENSE, 4_000_00, LocalDate.of(2026, 3, 2))
        add(TxnType.UNKNOWN_IN, 10_000_00, LocalDate.of(2026, 3, 3))
        add(TxnType.UNKNOWN_OUT, 500_00, LocalDate.of(2026, 3, 4))

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.unexplainedOutCents == 500_00L } }
        assertEquals(0L, s.moneyInCents)
        assertEquals(5_500_00L, s.savedCents)
    }

    @Test fun creditLeftOnACardIsNotMoneyYouHave() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        graph.addAccount("Bank", "BANK", balance = 10_000_00)
        val card = graph.addAccount("Card", "CARD", balance = 200_000_00)
        graph.accounts.updateDetails(card, "Card", null, "CARD", null, isCredit = true)
        val s = withTimeout(5_000) { vm.state.first { it.accounts.any { a -> a.isCredit } } }
        assertEquals(10_000_00L, s.totalBalanceCents)
        assertEquals(10_000_00L, s.startingCents)
    }

    @Test fun aRepeatWaitingForAnAnswerDoesNotRaiseTheStartingBalance() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK", balance = 9_000_00)
        fun paid(day: Int, of: Long? = null) = Transaction(accountId = bank, type = TxnType.EXPENSE, amountCents = 1_000_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, 3, day)), possibleDuplicateOf = of)
        val first = graph.transactions.insert(paid(5))
        graph.transactions.insert(paid(6, first))
        val s = withTimeout(5_000) { vm.state.first { it.spentCents == 1_000_00L && it.startingCents > 0 } }
        assertEquals(10_000_00L, s.startingCents)
    }

    @Test fun leftToSpendFollowsTheBudgetAccountsOnly() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK", balance = 9_000_00)
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.name == "Food" }
        categories.setBudget(food.id, 10_000_00)
        graph.transactions.insert(Transaction(accountId = bank, type = TxnType.EXPENSE, amountCents = 4_000_00, categoryId = food.id, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, 3, 5))))
        graph.settings.setTotalExcludedAccounts(setOf(bank))
        val s = withTimeout(5_000) { vm.state.first { bank in it.excluded && it.budget?.leftThisCycleCents == 6_000_00L } }
        assertEquals(0L, s.spentCents)
    }
}
