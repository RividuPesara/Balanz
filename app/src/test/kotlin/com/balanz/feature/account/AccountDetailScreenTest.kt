package com.balanz.feature.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.model.Account
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import org.junit.Assert.assertTrue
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

    @Test fun aLongHistoryOnlyDrawsTheRowsNearTheScreen() {
        val state = AccountDetailState(
            loading = false,
            transactions = (1L..400L).map { Transaction(id = it, accountId = 1, type = TxnType.EXPENSE, amountCents = 100, merchant = "Shop $it", status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = it) },
        )
        compose.setContent { BalanzTheme { AccountDetailScreen(state, {}, {}, {}, {}) } }

        compose.onNodeWithText("Shop 1").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Shop ", substring = true).fetchSemanticsNodes().size < 60)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Shop 400"))
        compose.onNodeWithText("Shop 400").assertIsDisplayed()
    }
}
