package com.balanz.feature.inbox

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.domain.RecurringGroup
import com.balanz.core.model.Account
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
class InboxScreenTest {

    @get:Rule val compose = createComposeRule()

    private val bank = Account(id = 1, name = "Bank", iconKey = null, sender = "BANK", accountSuffix = null, balanceCents = null, balanceUpdatedAt = null)

    private fun paid(id: Long) = Transaction(
        id = id, accountId = 1, type = TxnType.EXPENSE, amountCents = 100, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = id, merchant = "Shop $id",
    )

    @Test fun aTappedNotificationShowsItsOwnPayment() {
        var focused = 0
        val state = InboxState(
            loading = false,
            pending = (1L..30L).map { PendingItem(paid(it), bank, null, null) },
            recurring = listOf(RecurringGroup(1, TxnType.EXPENSE, listOf(paid(41), paid(42), paid(43)))),
            accounts = listOf(bank),
        )
        compose.setContent { BalanzTheme { InboxScreen(state, 0.dp, InboxActions(), focusId = 25, onFocused = { focused++ }) } }
        compose.onNodeWithText("Shop 25").assertIsDisplayed()
        assertEquals(1, focused)
    }

    @Test fun aForeignPaymentAsksForItsRupeeAmount() {
        val opened = mutableListOf<Long>()
        val txn = paid(7).copy(amountCents = 0, note = "USD 40.00")
        val state = InboxState(loading = false, pending = listOf(PendingItem(txn, bank, null, null)), accounts = listOf(bank))
        compose.setContent { BalanzTheme { InboxScreen(state, 0.dp, InboxActions(open = { opened += it })) } }
        compose.onNodeWithText("USD 40.00").assertIsDisplayed()
        compose.onNodeWithText("Add the rupee amount").performClick()
        assertEquals(listOf(7L), opened)
    }
}
