package com.balanz.core.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NavBackTest {

    @get:Rule val compose = createComposeRule()

    @Test fun aSecondTapOnBackDoesNotCloseTheScreenBehind() {
        lateinit var nav: NavHostController
        lateinit var inbox: NavBackStackEntry
        lateinit var home: NavBackStackEntry
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = "home") {
                composable("home") { home = it; Text("Home") }
                composable("inbox") { inbox = it; Text("Inbox") }
            }
        }
        compose.runOnIdle { nav.navigate("inbox") }
        compose.onNodeWithText("Inbox").assertExists()
        compose.runOnIdle {
            assertTrue(nav.back(inbox))
            assertFalse(nav.back(inbox))
        }
        compose.onNodeWithText("Home").assertExists()
        compose.runOnIdle {
            assertFalse(nav.back(home))
            assertEquals("home", nav.currentDestination?.route)
        }
    }
}
