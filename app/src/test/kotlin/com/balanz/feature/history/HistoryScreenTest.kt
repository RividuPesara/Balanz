package com.balanz.feature.history

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.BalanzTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HistoryScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test fun searchAndAddAreSeparateButtons() {
        var adds = 0
        val searches = mutableListOf<String>()
        val state = mutableStateOf(HistoryState(loading = false))
        compose.setContent {
            BalanzTheme {
                HistoryScreen(state.value, 0.dp, HistoryActions(add = { adds++ }, search = { searches += it; state.value = state.value.copy(filters = HistoryFilters(search = it)) }))
            }
        }

        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("uber")
        assertEquals(0, adds)
        assertEquals("uber", searches.last())
        compose.onNodeWithText("0 payments in all months").assertExists()

        compose.onNodeWithContentDescription("Close search").performClick()
        assertEquals("", searches.last())
        compose.onNodeWithContentDescription("Add transaction").performClick()
        assertEquals(1, adds)
    }
}
