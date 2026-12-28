package com.balanz.feature.settings.navigation

import android.net.Uri
import androidx.compose.ui.unit.Dp
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.balanz.core.ui.back
import com.balanz.feature.rules.navigation.navigateToSenderAnalysis
import com.balanz.feature.settings.SettingsRoute
import com.balanz.feature.settings.accounts.AccountEditRoute
import com.balanz.feature.settings.accounts.AccountEditViewModel
import com.balanz.feature.settings.accounts.AccountsRoute
import com.balanz.feature.settings.autorules.CategoryRulesRoute
import com.balanz.feature.settings.blocklist.BlockListRoute
import com.balanz.feature.settings.categories.CategoriesRoute

const val SETTINGS_ROUTE = "settings"
const val ACCOUNTS_ROUTE = "settings/accounts"
const val CATEGORIES_ROUTE = "settings/categories"
const val BLOCK_LIST_ROUTE = "settings/blocklist"
const val CATEGORY_RULES_ROUTE = "settings/category-rules"
private const val ACCOUNT_EDIT_ROUTE = "settings/accounts/edit?${AccountEditViewModel.ACCOUNT_ID_ARG}={${AccountEditViewModel.ACCOUNT_ID_ARG}}" +
    "&${AccountEditViewModel.SENDER_ARG}={${AccountEditViewModel.SENDER_ARG}}&${AccountEditViewModel.SUFFIX_ARG}={${AccountEditViewModel.SUFFIX_ARG}}"

fun NavController.navigateToAccountEdit(id: Long?) =
    navigate("settings/accounts/edit?${AccountEditViewModel.ACCOUNT_ID_ARG}=${id ?: -1}")

fun NavController.navigateToNewAccount(sender: String, suffix: String?) =
    navigate("settings/accounts/edit?${AccountEditViewModel.SENDER_ARG}=${Uri.encode(sender)}&${AccountEditViewModel.SUFFIX_ARG}=${Uri.encode(suffix.orEmpty())}")

fun NavGraphBuilder.settingsScreens(navController: NavController, bottomPadding: Dp, onRules: () -> Unit) {
    composable(SETTINGS_ROUTE) {
        SettingsRoute(
            onAccounts = { navController.navigate(ACCOUNTS_ROUTE) },
            onCategories = { navController.navigate(CATEGORIES_ROUTE) },
            onBlockList = { navController.navigate(BLOCK_LIST_ROUTE) },
            onCategoryRules = { navController.navigate(CATEGORY_RULES_ROUTE) },
            onRules = onRules,
            bottomPadding = bottomPadding,
        )
    }
    composable(ACCOUNTS_ROUTE) { screen ->
        AccountsRoute(onBack = { navController.back(screen) }, onOpen = navController::navigateToAccountEdit)
    }
    composable(
        ACCOUNT_EDIT_ROUTE,
        arguments = listOf(
            navArgument(AccountEditViewModel.ACCOUNT_ID_ARG) { type = NavType.LongType; defaultValue = -1L },
            navArgument(AccountEditViewModel.SENDER_ARG) { type = NavType.StringType; defaultValue = "" },
            navArgument(AccountEditViewModel.SUFFIX_ARG) { type = NavType.StringType; defaultValue = "" },
        ),
    ) { screen ->
        AccountEditRoute(
            onDone = { learn -> if (navController.back(screen)) learn?.let { navController.navigateToSenderAnalysis(it, setup = true) } },
        )
    }
    composable(CATEGORIES_ROUTE) { screen -> CategoriesRoute(onBack = { navController.back(screen) }) }
    composable(BLOCK_LIST_ROUTE) { screen -> BlockListRoute(onBack = { navController.back(screen) }) }
    composable(CATEGORY_RULES_ROUTE) { screen -> CategoryRulesRoute(onBack = { navController.back(screen) }) }
}
