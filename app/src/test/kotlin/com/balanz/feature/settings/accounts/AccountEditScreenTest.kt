package com.balanz.feature.settings.accounts

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.model.Account
import com.balanz.core.ui.AccountDraft
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AccountEditScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test fun archivingSaysWhatItDoesFirst() {
        val archived = mutableListOf<Boolean>()
        val bank = Account(id = 1, name = "Bank", iconKey = null, sender = "BANK", accountSuffix = null, balanceCents = null, balanceUpdatedAt = null)
        compose.setContent {
            BalanzTheme { AccountEditScreen(AccountEditState(id = 1, original = bank, draft = AccountDraft(name = "Bank")), {}, {}, {}, {}, {}, {}, { archived += it }, {}, {}) }
        }
        compose.onNodeWithText("Archive account").performScrollTo().performClick()
        assertEquals(emptyList<Boolean>(), archived)
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Archive account").performScrollTo().performClick()
        compose.onNodeWithText("Archive").performClick()
        assertEquals(listOf(true), archived)
    }
}
