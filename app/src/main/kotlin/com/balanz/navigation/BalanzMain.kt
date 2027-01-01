package com.balanz.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.balanz.core.designsystem.component.FloatingAddButton
import com.balanz.core.designsystem.component.FloatingNavBar
import com.balanz.core.designsystem.component.HideOnScroll
import com.balanz.core.designsystem.component.NavItem
import com.balanz.core.designsystem.component.sideInsetsPadding
import com.balanz.core.notifications.OpenRequest
import com.balanz.core.notifications.OpenTarget
import com.balanz.core.ui.LocalRuleNames
import com.balanz.core.ui.RuleNamesViewModel
import com.balanz.core.ui.back
import com.balanz.feature.account.AccountDetailRoute
import com.balanz.feature.budget.BudgetRoute
import com.balanz.feature.budget.CategoryRoute
import com.balanz.feature.budget.UpcomingRoute
import com.balanz.feature.history.HistoryRoute
import com.balanz.feature.home.HomeRoute
import com.balanz.feature.inbox.InboxRoute
import com.balanz.feature.inbox.InboxTab
import com.balanz.feature.rules.navigation.RULES_ROUTE
import com.balanz.feature.rules.navigation.navigateToRuleEditor
import com.balanz.feature.rules.navigation.navigateToSenderAnalysis
import com.balanz.feature.rules.navigation.rulesScreens
import com.balanz.feature.settings.navigation.ACCOUNTS_ROUTE
import com.balanz.feature.settings.navigation.SETTINGS_ROUTE
import com.balanz.feature.settings.navigation.navigateToAccountEdit
import com.balanz.feature.settings.navigation.navigateToNewAccount
import com.balanz.feature.settings.navigation.settingsScreens
import com.balanz.feature.transaction.TransactionEditRoute

private const val HOME = "home"
private const val INBOX = "inbox"
private const val BUDGET = "budget"
private const val HISTORY = "history"
private const val TXN = "transaction"
private const val ACCOUNT = "account"
private const val CATEGORY = "category"
private const val UPCOMING = "upcoming"

private val tabs = listOf(
    NavItem(HOME, "Home", Icons.Outlined.Home, Icons.Rounded.Home),
    NavItem(BUDGET, "Budget", Icons.Outlined.PieChart, Icons.Rounded.PieChart),
    NavItem(HISTORY, "History", Icons.AutoMirrored.Outlined.ReceiptLong, Icons.AutoMirrored.Rounded.ReceiptLong),
    NavItem(SETTINGS_ROUTE, "Settings", Icons.Outlined.Settings, Icons.Rounded.Settings),
)

@Composable
fun BalanzMain(openRequest: OpenRequest? = null, onOpened: () -> Unit = {}) {
    val navController = rememberNavController()
    var inboxTab by remember { mutableStateOf<InboxTab?>(null) }
    var inboxId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(openRequest) {
        val target = openRequest?.target ?: return@LaunchedEffect
        inboxId = openRequest.id.takeIf { target == OpenTarget.INBOX }
        val route = when (target) {
            OpenTarget.BUDGET -> BUDGET
            OpenTarget.UPCOMING -> UPCOMING
            else -> INBOX
        }
        if (route == INBOX) inboxTab = if (target == OpenTarget.UNMATCHED) InboxTab.UNMATCHED else InboxTab.PENDING
        if (route == BUDGET) navController.navigateToTab(BUDGET) else navController.navigate(route) { launchSingleTop = true }
        onOpened()
    }
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = tabs.any { it.route == route }
    // tab content scrolls under the floating bar so it needs room to clear it
    val bottomPadding = 96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pagePadding = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val ruleNames by hiltViewModel<RuleNamesViewModel>().names.collectAsStateWithLifecycle()
    // the button covers whatever row is under it, so it steps aside while the list is being read
    val add = remember(route) { HideOnScroll() }

    CompositionLocalProvider(LocalRuleNames provides ruleNames) {
        Box(Modifier.fillMaxSize().nestedScroll(add)) {
            NavHost(
                navController,
                startDestination = HOME,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None },
            ) {
                composable(HOME) {
                    HomeRoute(
                        bottomPadding + ADD_CLEARANCE,
                        onInbox = { navController.navigate(INBOX) { launchSingleTop = true } },
                        onBudget = { navController.navigateToTab(BUDGET) },
                        onAccounts = { navController.navigate(ACCOUNTS_ROUTE) },
                        onAccount = { navController.navigate("$ACCOUNT/$it") },
                        onHistory = { navController.navigateToTab(HISTORY) },
                        onOpen = { navController.navigate("$TXN?txnId=$it") },
                    )
                }
                composable(INBOX) { screen ->
                    InboxRoute(
                        pagePadding,
                        requestedTab = inboxTab,
                        requestedId = inboxId,
                        onTabConsumed = { inboxTab = null; inboxId = null },
                        onTeach = { navController.navigateToRuleEditor(unmatchedId = it) },
                        onOpen = { navController.navigate("$TXN?txnId=$it") },
                        onBack = { navController.back(screen) },
                        onAddAccount = navController::navigateToNewAccount,
                        onAnalyse = navController::navigateToSenderAnalysis,
                    )
                }
                composable(BUDGET) {
                    BudgetRoute(
                        bottomPadding,
                        onInbox = { navController.navigate(INBOX) { launchSingleTop = true } },
                        onOpen = { navController.navigate("$TXN?txnId=$it") },
                        onCategory = { id, day -> navController.navigate("$CATEGORY/$id?day=${day?.toEpochDay() ?: -1}") },
                        onUpcoming = { navController.navigate(UPCOMING) },
                    )
                }
                composable(UPCOMING) { screen -> UpcomingRoute(pagePadding, onBack = { navController.back(screen) }) }
                composable(
                    "$CATEGORY/{categoryId}?day={day}",
                    arguments = listOf(
                        navArgument("categoryId") { type = NavType.LongType },
                        navArgument("day") { type = NavType.LongType; defaultValue = -1L },
                    ),
                ) { screen ->
                    CategoryRoute(pagePadding, onBack = { navController.back(screen) }, onOpen = { navController.navigate("$TXN?txnId=$it") })
                }
                composable(HISTORY) {
                    HistoryRoute(bottomPadding, onOpen = { navController.navigate("$TXN?txnId=$it") }, onAdd = { navController.navigate(TXN) })
                }
                composable(
                    "$TXN?txnId={txnId}&accountId={accountId}",
                    arguments = listOf(
                        navArgument("txnId") { type = NavType.LongType; defaultValue = -1L },
                        navArgument("accountId") { type = NavType.LongType; defaultValue = -1L },
                    ),
                ) { screen -> TransactionEditRoute(onDone = { navController.back(screen) }) }
                composable("$ACCOUNT/{accountId}", arguments = listOf(navArgument("accountId") { type = NavType.LongType })) { screen ->
                    AccountDetailRoute(
                        onBack = { navController.back(screen) },
                        onEdit = { navController.navigateToAccountEdit(it) },
                        onOpen = { navController.navigate("$TXN?txnId=$it") },
                        onAdd = { navController.navigate("$TXN?accountId=$it") },
                    )
                }
                settingsScreens(navController, bottomPadding, onRules = { navController.navigate(RULES_ROUTE) })
                rulesScreens(navController)
            }
            if (showBar) {
                FloatingNavBar(
                    items = tabs,
                    selectedRoute = route,
                    onSelect = { item -> navController.navigateToTab(item.route) },
                    modifier = Modifier.align(Alignment.BottomCenter).sideInsetsPadding().navigationBarsPadding().padding(bottom = 12.dp),
                )
            }
            // stacked above the bar on the right where a thumb rests, not beside it
            AnimatedVisibility(
                route == HOME && add.shown,
                Modifier.align(Alignment.BottomEnd).sideInsetsPadding().navigationBarsPadding().padding(end = 16.dp, bottom = 84.dp),
                enter = scaleIn(),
                exit = scaleOut(),
            ) { FloatingAddButton({ navController.navigate(TXN) }) }
        }
    }
}

// each tab opens fresh at its top, and home is the root every other tab sits on
private fun NavController.navigateToTab(route: String) {
    if (route == HOME) {
        popBackStack(HOME, inclusive = false)
        return
    }
    navigate(route) {
        popUpTo(HOME)
        launchSingleTop = true
    }
}

private val ADD_CLEARANCE = 72.dp
