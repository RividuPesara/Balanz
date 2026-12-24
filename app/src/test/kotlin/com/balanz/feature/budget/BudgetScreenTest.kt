package com.balanz.feature.budget

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.domain.Cycle
import com.balanz.core.domain.SpendGroup
import com.balanz.core.domain.SpendingInsights
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class BudgetScreenTest {

    @get:Rule val compose = createComposeRule()

    private var inbox = 0
    private val opened = mutableListOf<Long>()

    private fun txn(id: Long, status: TxnStatus, note: String) =
        Transaction(id = id, accountId = 1, type = TxnType.EXPENSE, amountCents = 25_00, status = status, source = TxnSource.SMS, occurredAt = id, note = note)

    private fun show(vararg txns: Transaction) {
        val state = BudgetState(loading = false, uncategorisedCount = txns.size, uncategorisedCents = txns.sumOf { it.amountCents }, uncategorised = txns.toList())
        compose.setContent { BalanzTheme { BudgetScreen(state, 0.dp, BudgetActions(inbox = { inbox++ }, open = { opened += it })) } }
    }

    @Test fun aConfirmedPaymentWithoutACategoryCanBeOpened() {
        show(txn(7, TxnStatus.CONFIRMED, "Bank charge"))

        compose.onNodeWithText("1 not filed yet").performClick()

        compose.onNodeWithText("Bank charge").assertIsDisplayed().performClick()
        assertEquals(listOf(7L), opened)
        assertEquals(0, inbox)
    }

    @Test fun paymentsStillInTheInboxAreReviewedThere() {
        show(txn(1, TxnStatus.PENDING, "Shop"), txn(2, TxnStatus.PENDING, "Cafe"))

        compose.onNodeWithText("2 not filed yet").performClick()

        assertEquals(1, inbox)
    }

    @Test fun chartsShowBeforeAnythingHasACategory() {
        val state = BudgetState(loading = false, insights = SpendingInsights(byWeekday = listOf(500_00, 0, 0, 0, 0, 0, 0), byAccount = listOf(SpendGroup("Bank", 500_00)), byShop = listOf(SpendGroup("KEELLS", 500_00))))
        compose.setContent { BalanzTheme { BudgetScreen(state, 0.dp, BudgetActions(), startTab = 1) } }

        compose.onNodeWithText("Nothing spent yet").assertDoesNotExist()
        compose.onNodeWithText("Shop").performClick()

        compose.onNodeWithText("KEELLS").assertIsDisplayed()
    }

    private val dec = CycleSpend(Cycle(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 12, 26)), 4_000_00, 0, 10_000_00, 500_00)

    @Test fun savedCountsMoneyThatIsNotExplainedYet() {
        assertEquals(5_500_00L, dec.savedCents)
    }

    @Test fun aMonthThatStartsLateIsCalledByItsDates() {
        val today = LocalDate.of(2026, 12, 24)
        assertEquals("26 Nov to 25 Dec", monthName(dec.cycle, today))
        assertEquals("December 2026", monthName(Cycle(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1)), today))
    }
}
