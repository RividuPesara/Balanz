package com.balanz.feature.settings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test fun rowsShowSettingsAndOpenTheirScreens() {
        val opened = mutableListOf<String>()
        compose.setContent {
            BalanzTheme {
                SettingsScreen(
                    settings = Settings(cycleStartDay = 25, blockKeywords = listOf("OTP", "PIN")),
                    bottomPadding = 0.dp,
                    onAccounts = { opened += "accounts" },
                    onCategories = { opened += "categories" },
                    onCycle = { opened += "cycle" },
                    onBlockList = { opened += "blocklist" },
                    onImport = { opened += "import" },
                    version = "1.2.3",
                    onUpdates = { opened += "updates" },
                    onReset = { opened += "reset" },
                )
            }
        }
        compose.onNodeWithText("Your budget resets on the 25th of every month.").assertExists()
        compose.onNodeWithText("OTP, PIN").assertExists()

        compose.onNodeWithText("Accounts").performScrollTo().performClick()
        compose.onNodeWithText("Block list").performScrollTo().performClick()
        compose.onNodeWithText("Re-import SMS").performScrollTo().performClick()
        compose.onNodeWithText("Version 1.2.3. Never checked").assertExists()
        compose.onNodeWithText("Check for updates").performScrollTo().performClick()
        compose.onNodeWithText("Reset Balanz").performScrollTo().performClick()
        assertEquals(listOf("accounts", "blocklist", "import", "updates", "reset"), opened)
    }

    @Test fun resetOnlyRunsAfterItIsConfirmed() {
        var resets = 0
        var cancels = 0
        compose.setContent { BalanzTheme { ResetDialog({ resets++ }, { cancels++ }) } }
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0 to 1, resets to cancels)
        compose.onNodeWithText("Delete everything").performClick()
        assertEquals(1, resets)
    }
}
