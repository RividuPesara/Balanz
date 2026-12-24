package com.balanz.feature.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.model.Account
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AccountDetailScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test fun theBalanceIsOnScreenOnceTheAccountLoads() {
        var state by mutableStateOf(AccountDetailState())
        compose.setContent { BalanzTheme { AccountDetailScreen(state, {}, {}, {}, {}) } }
        compose.waitForIdle()

        state = AccountDetailState(
            loading = false,
            account = Account(id = 1, name = "Bank", iconKey = null, sender = "BANK", accountSuffix = null, balanceCents = 500_00, balanceUpdatedAt = null),
            transactions = (1L..30L).map { Transaction(id = it, accountId = 1, type = TxnType.EXPENSE, amountCents = 100, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = it) },
        )
        compose.onNodeWithText("Balance").assertIsDisplayed()
    }
}
