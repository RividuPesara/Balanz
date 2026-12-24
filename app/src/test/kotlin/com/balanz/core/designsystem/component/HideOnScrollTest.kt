package com.balanz.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HideOnScrollTest {

    @get:Rule val compose = createComposeRule()

    @Test fun hidesWhileReadingDownAndComesBackEvenAfterThePageChanges() {
        var page by mutableStateOf<String?>(null)
        compose.setContent {
            val hide = remember(page) { HideOnScroll() }
            Box(Modifier.fillMaxSize().nestedScroll(hide)) {
                LazyColumn(Modifier.fillMaxSize().testTag("list")) { items(200) { Text("row $it") } }
                if (hide.shown) Text("add", Modifier.testTag("add"))
            }
        }
        compose.runOnIdle { page = "home" }
        compose.onNodeWithTag("add").assertExists()
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.onNodeWithTag("add").assertDoesNotExist()
        compose.onNodeWithTag("list").performTouchInput { swipeDown() }
        compose.onNodeWithTag("add").assertExists()
    }
}
