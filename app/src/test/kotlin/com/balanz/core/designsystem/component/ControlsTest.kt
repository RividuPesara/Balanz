package com.balanz.core.designsystem.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.BalanzTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ControlsTest {

    @get:Rule val compose = createComposeRule()

    @Test fun aSwitchSaysWhatItSwitches() {
        var on by mutableStateOf(false)
        compose.setContent { BalanzTheme { ToggleRow("Carry over", on, { on = it }) } }
        val row = compose.onNode(hasText("Carry over") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        row.assertIsOff().performClick()
        row.assertIsOn()
    }

    @Test fun choicesAreReadableAtTheLargestTextSize() {
        val labels = listOf("Money out", "Money in", "Transfer")
        atTheLargestTextSize { SegmentedToggle(labels, 0, {}) }
        labels.forEach { assertReadable(it) }
    }

    @Test fun aSwitchExplainsItselfInFullAtTheLargestTextSize() {
        val why = "Its balance is credit you can still use, so it stays out of your total"
        atTheLargestTextSize { ToggleRow("Credit card", false, {}, subtitle = why) }
        assertReadable(why)
    }

    private fun atTheLargestTextSize(content: @Composable () -> Unit) = compose.setContent {
        BalanzTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                Column(Modifier.width(320.dp)) { content() }
            }
        }
    }

    private fun assertReadable(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        assertFalse(text, layouts.single().hasVisualOverflow)
    }
}
