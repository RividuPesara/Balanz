package com.balanz.feature.budget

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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class BudgetViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.systemDefault()
    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private val graph by lazy { TestGraph(tmp.root).also { it.clock.time = millis(LocalDate.of(2026, 3, 21)) } }
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }
    private val vm by lazy { graph.screen(BudgetViewModel(graph.transactions, categories, graph.accounts, graph.settings, graph.clock)) }

    @After fun tearDown() = graph.close()

    private suspend fun spend(cents: Long, date: LocalDate, categoryId: Long?) = graph.transactions.insert(
        Transaction(
            accountId = null, type = TxnType.EXPENSE, amountCents = cents, categoryId = categoryId,
            status = if (categoryId == null) TxnStatus.PENDING else TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = millis(date),
        ),
    )

    private suspend fun income(cents: Long, date: LocalDate) = graph.transactions.insert(
        Transaction(accountId = null, type = TxnType.INCOME, amountCents = cents, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = millis(date)),
    )

    @Test fun summaryCoversTheCycleAndSplitsBudgeted() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val (food, transport) = categories.observeActive(CategoryKind.EXPENSE).first().let { it[2] to it[3] }
        categories.setBudget(food.id, 10_000_00)
        spend(4_000_00, LocalDate.of(2026, 3, 5), food.id)
        spend(1_500_00, LocalDate.of(2026, 3, 6), transport.id)
        spend(700_00, LocalDate.of(2026, 3, 7), null)
        spend(9_999_00, LocalDate.of(2026, 2, 27), food.id)

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.summary.budgeted.isNotEmpty() && it.uncategorisedCount == 1 } }
        assertEquals(6_000_00L, s.summary.leftThisCycleCents)
        assertEquals(1_500_00L, s.noBudgetSpentCents)
        assertEquals(700_00L, s.uncategorisedCents)
        assertEquals(11, s.daysLeft)
        assertEquals(6_000_00L / 11, s.perDayCents)

        vm.previous()
        val before = withTimeout(5_000) { vm.state.first { !it.isCurrent } }
        assertEquals(LocalDate.of(2026, 2, 1), before.cycle!!.start)
        assertEquals(9_999_00L, before.summary.spentInBudgetedCents)
        assertNull(before.perDayCents)
    }

    @Test fun editSetsChangesAndRemovesABudget() = runBlocking<Unit> {
        val food = categories.observeActive(CategoryKind.EXPENSE).first()[2]
        withTimeout(5_000) { vm.state.first { !it.loading } }

        vm.startEdit(food)
        vm.onEditText("abc")
        vm.saveEdit()
        assertTrue(withTimeout(5_000) { vm.state.first { it.edit?.showError == true } }.edit!!.showError)

        vm.onEditText("25,000")
        vm.saveEdit()
        withTimeout(5_000) { vm.state.first { it.edit == null && it.summary.budgeted.isNotEmpty() } }
        assertEquals(25_000_00L, categories.observeAll().first().first { it.id == food.id }.monthlyBudgetCents)

        val withBudget = categories.observeAll().first().first { it.id == food.id }
        vm.startEdit(withBudget)
        assertEquals("25,000", withTimeout(5_000) { vm.state.first { it.edit != null } }.edit!!.text)
        vm.removeBudget()
        withTimeout(5_000) { vm.state.first { it.edit == null && it.summary.budgeted.isEmpty() } }
        assertNull(categories.observeAll().first().first { it.id == food.id }.monthlyBudgetCents)
    }

    @Test fun trendTotalsTheLastSixCycles() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val food = categories.observeActive(CategoryKind.EXPENSE).first()[2]
        spend(1_000_00, LocalDate.of(2026, 3, 2), food.id)
        spend(500_00, LocalDate.of(2026, 3, 3), null)
        spend(2_000_00, LocalDate.of(2026, 1, 15), food.id)
        spend(9_000_00, LocalDate.of(2025, 9, 15), food.id)

        val s = withTimeout(5_000) { vm.state.first { it.trend.lastOrNull()?.spentCents == 1_500_00L } }
        assertEquals((5L downTo 0L).map { LocalDate.of(2026, 3, 1).minusMonths(it) }, s.trend.map { it.start })
        assertEquals(listOf(0L, 0L, 0L, 2_000_00L, 0L, 1_500_00L), s.trend.map { it.spentCents })
        assertEquals(1_000_00L, s.summary.budgeted.sumOf { it.spentCents } + s.noBudgetSpentCents)
    }

    @Test fun suggestionsAreDraftsUntilAccepted() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val expense = categories.observeActive(CategoryKind.EXPENSE).first()
        val rent = expense.first { it.iconKey == "rent" }
        val food = expense.first { it.iconKey == "food" }
        val transport = expense.first { it.iconKey == "transport" }
        listOf(1L, 2L, 3L).forEach { back ->
            val month = LocalDate.of(2026, 3, 1).minusMonths(back)
            income(150_000_00, month.plusDays(1))
            spend(40_000_00, month.plusDays(2), rent.id)
            spend(12_000_00, month.plusDays(9), food.id)
            spend(5_000_00, month.plusDays(15), transport.id)
        }
        graph.settings.setBudgetAccounts(emptySet())
        withTimeout(5_000) { vm.state.first { !it.loading && it.accountsChosen } }
        vm.suggest()
        val s = withTimeout(5_000) { vm.state.first { it.suggestions.size == 3 } }
        assertEquals(150_000_00L, s.incomeCents)
        assertEquals(12_000_00L, s.suggestions.first { it.id == food.id }.suggestedBudgetCents)
        assertFalse(s.draftsGuessed)
        assertEquals(40_000_00L, s.suggestions.first { it.id == rent.id }.suggestedBudgetCents)
        assertTrue(s.summary.budgeted.isEmpty())

        vm.acceptSuggestion(s.suggestions.first { it.id == rent.id })
        withTimeout(5_000) { vm.state.first { st -> st.summary.budgeted.any { it.category.id == rent.id && it.budgetCents == 40_000_00L } } }

        vm.startEdit(s.suggestions.first { it.id == food.id })
        vm.onEditText("9000")
        vm.saveEdit()
        withTimeout(5_000) { vm.state.first { st -> st.summary.budgeted.any { it.category.id == food.id && it.budgetCents == 9_000_00L } && st.suggestions.none { it.id == food.id } } }

        val left = vm.state.value.suggestions
        vm.removeSuggestion(left.first())
        withTimeout(5_000) { vm.state.first { it.suggestions.size == left.size - 1 } }
        vm.dismissAllSuggestions()
        val end = withTimeout(5_000) { vm.state.first { it.suggestions.isEmpty() } }
        assertEquals(setOf(rent.id, food.id), end.summary.budgeted.map { it.category.id }.toSet())
    }

    @Test fun acceptAllTurnsEveryDraftIntoABudget() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val rent = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "rent" }
        income(150_000_00, LocalDate.of(2026, 2, 2))
        spend(40_000_00, LocalDate.of(2026, 2, 3), rent.id)
        graph.settings.setBudgetAccounts(emptySet())
        withTimeout(5_000) { vm.state.first { !it.loading && it.accountsChosen } }
        vm.suggest()
        val drafts = withTimeout(5_000) { vm.state.first { it.suggestions.isNotEmpty() } }.suggestions
        vm.acceptAllSuggestions()
        val s = withTimeout(5_000) { vm.state.first { it.suggestions.isEmpty() && it.summary.budgeted.size == drafts.size } }
        assertEquals(drafts.map { it.suggestedBudgetCents }.toSet(), s.summary.budgeted.map { it.budgetCents }.toSet())
    }

    @Test fun firstSuggestAsksWhichAccountsThenSuggestsFromThoseOnly() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val spending = graph.addAccount("BOC Main", "BOC", "345")
        val savings = graph.addAccount("Savings", "DF-Alert", "678")
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "food" }
        listOf(1L, 2L, 3L).forEach { back ->
            val day = LocalDate.of(2026, 3, 1).minusMonths(back).plusDays(4)
            graph.transactions.insert(Transaction(accountId = spending, type = TxnType.EXPENSE, amountCents = 10_000_00, categoryId = food.id, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = millis(day)))
            graph.transactions.insert(Transaction(accountId = savings, type = TxnType.EXPENSE, amountCents = 90_000_00, categoryId = food.id, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = millis(day)))
        }
        withTimeout(5_000) { vm.state.first { !it.loading && it.accounts.size == 2 } }

        vm.suggest()
        withTimeout(5_000) { vm.state.first { it.choosingAccounts == emptySet<Long>() } }
        vm.toggleAccount(savings, false)
        vm.saveAccounts()

        val s = withTimeout(5_000) { vm.state.first { it.accountsChosen && it.suggestions.isNotEmpty() } }
        assertEquals(null, s.choosingAccounts)
        assertEquals(setOf(savings), s.excludedAccounts)
        assertEquals(10_000_00L, s.suggestions.single { it.id == food.id }.suggestedBudgetCents)
    }

    @Test fun leftOutAccountsAreNotInTheBudget() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val spending = graph.addAccount("BOC Main", "BOC", "345")
        val savings = graph.addAccount("Savings", "DF-Alert", "678")
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "food" }
        categories.setBudget(food.id, 20_000_00)
        graph.settings.setBudgetAccounts(setOf(savings))
        listOf(spending to 5_000_00L, savings to 50_000_00L).forEach { (acc, cents) ->
            graph.transactions.insert(Transaction(accountId = acc, type = TxnType.EXPENSE, amountCents = cents, categoryId = food.id, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = millis(LocalDate.of(2026, 3, 5))))
        }
        val s = withTimeout(5_000) { vm.state.first { st -> st.summary.budgeted.any { it.spentCents > 0 } } }
        assertEquals(5_000_00L, s.summary.budgeted.single().spentCents)
        assertEquals(1, s.countedAccounts)
    }

    @Test fun rolloverAddsLastCyclesLeftoverOnlyWhenSwitchedOn() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "food" }
        val now = graph.clock.time
        graph.clock.time = LocalDate.of(2026, 2, 1).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        categories.setBudget(food.id, 40_000_00)
        graph.clock.time = now
        spend(30_000_00, LocalDate.of(2026, 2, 3), food.id)
        val off = withTimeout(5_000) { vm.state.first { it.summary.budgeted.isNotEmpty() } }
        assertEquals(40_000_00L, off.summary.budgeted.single().budgetCents)

        graph.settings.setRollover(true)
        val on = withTimeout(5_000) { vm.state.first { it.summary.budgeted.singleOrNull()?.carriedCents == 10_000_00L } }
        assertEquals(50_000_00L, on.summary.budgeted.single().budgetCents)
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

    @Test fun aTransferOverTheLastNightIsNotSpendingInTheMonthItLeft() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val (bank, savings) = graph.addAccount("Bank", "BANK") to graph.addAccount("Savings", "SAVE")
        val midnight = LocalDate.of(2026, 3, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        listOf(Triple(bank, TxnType.EXPENSE, -5), Triple(savings, TxnType.INCOME, 5)).forEach { (account, type, minutes) ->
            graph.transactions.insert(Transaction(accountId = account, type = type, amountCents = 5_000_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = midnight + minutes * 60_000))
        }
        spend(300_00, LocalDate.of(2026, 2, 3), null)

        vm.previous()
        val feb = withTimeout(5_000) { vm.state.first { !it.loading && !it.isCurrent && it.uncategorisedCount > 0 } }
        assertEquals(300_00L, feb.uncategorisedCents)
        assertEquals(300_00L, feb.trend.last().spentCents)
    }

    @Test fun aMonthThatWasOnlyPartlyImportedDoesNotLowerTheSuggestions() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        graph.settings.setBudgetAccounts(emptySet())
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "food" }
        spend(400_00, LocalDate.of(2025, 12, 28), food.id)
        listOf(LocalDate.of(2026, 1, 5) to 4_000_00L, LocalDate.of(2026, 1, 19) to 6_000_00L, LocalDate.of(2026, 2, 9) to 3_000_00L, LocalDate.of(2026, 2, 22) to 7_000_00L)
            .forEach { (day, cents) -> spend(cents, day, food.id) }
        withTimeout(5_000) { vm.state.first { !it.loading && it.accountsChosen } }

        vm.suggest()
        val s = withTimeout(5_000) { vm.state.first { it.suggestions.isNotEmpty() } }
        assertEquals(10_000_00L, s.suggestions.single { it.id == food.id }.suggestedBudgetCents)
    }

    @Test fun aHalfImportedMonthIsLeftOutOfTheAverage() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        spend(400_00, LocalDate.of(2025, 12, 28), null)
        spend(6_000_00, LocalDate.of(2026, 1, 5), null)
        spend(8_000_00, LocalDate.of(2026, 2, 5), null)
        spend(1_000_00, LocalDate.of(2026, 3, 5), null)

        val s = withTimeout(5_000) { vm.state.first { it.uncategorisedCount == 1 } }
        assertEquals(7_000_00L, s.averageBeforeCents)
    }

    @Test fun aNewDayMovesTheDaysLeftWithoutLeavingTheScreen() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val watching = launch { vm.state.collect {} }
        withTimeout(5_000) { vm.state.first { it.daysLeft == 11 } }

        graph.clock.time = millis(LocalDate.of(2026, 3, 22))
        main.passTimeUntil { vm.state.value.daysLeft == 10 }
        watching.cancel()
    }

    private suspend fun bankMoney(account: Long, type: TxnType, cents: Long, date: LocalDate) = graph.transactions.insert(
        Transaction(accountId = account, type = type, amountCents = cents, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = millis(date)),
    )

    @Test fun likelyTransfersAreNotSpendingOrIncome() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK")
        val savings = graph.addAccount("Savings", "SAVE")
        bankMoney(bank, TxnType.EXPENSE, 21_025_00, LocalDate.of(2026, 3, 5))
        bankMoney(savings, TxnType.INCOME, 21_000_00, LocalDate.of(2026, 3, 5))
        bankMoney(bank, TxnType.EXPENSE, 700_00, LocalDate.of(2026, 3, 6))

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.uncategorisedCount > 0 } }
        assertEquals(700_00L, s.uncategorisedCents)
        assertEquals(700_00L to 0L, s.trend.last().let { it.spentCents to it.inCents })
    }

    @Test fun suggestionsLeaveIncomeOutWhileMuchOfItIsUnexplained() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val bank = graph.addAccount("Bank", "BANK")
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "food" }
        listOf(1L, 2L, 3L).forEach { back ->
            val month = LocalDate.of(2026, 3, 1).minusMonths(back)
            income(10_000_00, month.plusDays(1))
            bankMoney(bank, TxnType.UNKNOWN_IN, 150_000_00, month.plusDays(2))
            spend(30_000_00 + back * 5_000_00, month.plusDays(3), food.id)
        }
        graph.settings.setBudgetAccounts(emptySet())
        withTimeout(5_000) { vm.state.first { !it.loading && it.accountsChosen } }
        vm.suggest()
        val s = withTimeout(5_000) { vm.state.first { it.suggestions.isNotEmpty() } }
        assertTrue(s.incomeUnclear)
        assertNull(s.incomeCents)
        assertEquals(450_000_00L, s.unexplainedInCents)
        // only what was really spent, nothing worked out from an income that is mostly missing
        assertEquals(listOf(food.id), s.suggestions.map { it.id })
    }

    @Test fun noBillIsGuessedOnceThereIsSpending() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val expense = categories.observeActive(CategoryKind.EXPENSE).first()
        val food = expense.first { it.iconKey == "food" }
        listOf(1L, 2L, 3L).forEach { back ->
            val month = LocalDate.of(2026, 3, 1).minusMonths(back)
            income(150_000_00, month.plusDays(1))
            spend(30_000_00, month.plusDays(4), food.id)
        }
        graph.settings.setBudgetAccounts(emptySet())
        withTimeout(5_000) { vm.state.first { !it.loading && it.accountsChosen } }
        vm.suggest()
        val s = withTimeout(5_000) { vm.state.first { it.suggestions.isNotEmpty() } }
        // living at home there is no rent, internet or health bill to set aside for
        assertEquals(listOf(food.id), s.suggestions.map { it.id })
        assertEquals(30_000_00L, s.suggestions.single().suggestedBudgetCents)
    }

    @Test fun spendingWithNoCategoryYetAsksToFileItInsteadOfGuessing() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        listOf(1L, 2L, 3L).forEach { back ->
            val month = LocalDate.of(2026, 3, 1).minusMonths(back)
            income(150_000_00, month.plusDays(1))
            spend(60_000_00, month.plusDays(4), null)
        }
        graph.settings.setBudgetAccounts(emptySet())
        withTimeout(5_000) { vm.state.first { !it.loading && it.accountsChosen } }
        vm.suggest()
        val s = withTimeout(5_000) { vm.state.first { it.noHistory } }
        assertTrue(s.suggestions.isEmpty())
        assertFalse(s.draftsGuessed)
    }

    @Test fun spendingWithoutACategoryIsCountedAgainstWhatIsLeftToSave() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.iconKey == "food" }
        listOf(1L, 2L, 3L).forEach { back ->
            val month = LocalDate.of(2026, 3, 1).minusMonths(back)
            income(150_000_00, month.plusDays(1))
            spend(30_000_00, month.plusDays(4), food.id)
            spend(20_000_00 * back, month.plusDays(6), null)
        }
        spend(99_000_00, LocalDate.of(2026, 3, 6), null)
        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.unfiledCents > 0 } }
        assertEquals(40_000_00L, s.unfiledCents)
    }

    @Test fun spendingWithoutACategoryStillShowsAsSpent() = runBlocking<Unit> {
        graph.settings.setCycleStartDay(1)
        spend(1_500_00, LocalDate.of(2026, 3, 6), categories.observeActive(CategoryKind.EXPENSE).first().first().id)
        spend(700_00, LocalDate.of(2026, 3, 7), null)
        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.uncategorisedCount == 1 } }
        assertEquals(2_200_00L, s.spentCents)
        assertEquals(listOf(700_00L), s.uncategorised.map { it.amountCents })
    }
}
