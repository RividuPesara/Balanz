package com.balanz.core.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TransactionRowTest {

    @get:Rule val compose = createComposeRule()

    @Test fun aPaymentWithoutRupeesShowsWhatTheBankPrinted() {
        val txn = Transaction(id = 1, accountId = 1, type = TxnType.EXPENSE, amountCents = 0, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = 1, merchant = "NETFLIX", note = "USD 9.99")
        compose.setContent { BalanzTheme { TransactionRow(txn, null, "Bank") } }
        compose.onNodeWithText("USD 9.99").assertIsDisplayed()
        compose.onNodeWithText("0.00", substring = true).assertDoesNotExist()
    }
}
