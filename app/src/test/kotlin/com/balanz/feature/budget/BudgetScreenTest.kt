package com.balanz.feature.budget

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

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
}
