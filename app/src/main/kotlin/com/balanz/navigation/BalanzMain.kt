package com.balanz.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.balanz.core.designsystem.component.FloatingNavBar
import com.balanz.core.designsystem.component.NavItem
import com.balanz.core.ui.TabPlaceholder
import com.balanz.feature.home.HomeRoute
import com.balanz.feature.rules.navigation.RULES_ROUTE
import com.balanz.feature.rules.navigation.rulesScreens
import com.balanz.feature.settings.navigation.ACCOUNTS_ROUTE
import com.balanz.feature.settings.navigation.SETTINGS_ROUTE
import com.balanz.feature.settings.navigation.settingsScreens

private const val HOME = "home"
private const val INBOX = "inbox"
private const val BUDGET = "budget"
private const val HISTORY = "history"

private val tabs = listOf(
    NavItem(HOME, "Home", Icons.Outlined.Home, Icons.Rounded.Home),
    NavItem(INBOX, "Inbox", Icons.Outlined.Inbox, Icons.Rounded.Inbox),
    NavItem(BUDGET, "Budget", Icons.Outlined.PieChart, Icons.Rounded.PieChart),
    NavItem(HISTORY, "History", Icons.AutoMirrored.Outlined.ReceiptLong, Icons.AutoMirrored.Rounded.ReceiptLong),
    NavItem(SETTINGS_ROUTE, "Settings", Icons.Outlined.Settings, Icons.Rounded.Settings),
)

@Composable
fun BalanzMain() {
    val navController = rememberNavController()
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = tabs.any { it.route == route }
    // tab content scrolls under the floating bar so it needs room to clear it
    val bottomPadding = 96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize()) {
        NavHost(navController, startDestination = HOME, modifier = Modifier.fillMaxSize()) {
            composable(HOME) {
                HomeRoute(
                    bottomPadding,
                    onInbox = { navController.navigate(INBOX) { launchSingleTop = true } },
                    onBudget = { navController.navigate(BUDGET) { launchSingleTop = true } },
                    onAccounts = { navController.navigate(ACCOUNTS_ROUTE) },
                )
            }
            composable(INBOX) { TabPlaceholder("Inbox", "You're all caught up", "New payments from your bank SMS wait here until you pick a category.", Icons.Rounded.Inbox, bottomPadding) }
            composable(BUDGET) { TabPlaceholder("Budget", "No budgets to show yet", "Set a limit on a category and its spending shows up here every cycle.", Icons.Rounded.PieChart, bottomPadding) }
            composable(HISTORY) { TabPlaceholder("History", "Nothing confirmed yet", "Every payment you confirm is listed here, newest first.", Icons.AutoMirrored.Rounded.ReceiptLong, bottomPadding) }
            settingsScreens(navController, bottomPadding, onRules = { navController.navigate(RULES_ROUTE) })
            rulesScreens(navController)
        }
        if (showBar) {
            FloatingNavBar(
                items = tabs,
                selectedRoute = route,
                onSelect = { item ->
                    navController.navigate(item.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp),
            )
        }
    }
}
