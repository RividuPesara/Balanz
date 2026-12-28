package com.balanz.feature.rules.navigation

import android.net.Uri
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.balanz.core.ui.back
import com.balanz.feature.rules.RuleEditorRoute
import com.balanz.feature.rules.SenderAnalysisRoute
import com.balanz.feature.rules.SenderAnalysisViewModel
import com.balanz.feature.rules.RuleEditorViewModel.Companion.RULE_ID_ARG
import com.balanz.feature.rules.RuleEditorViewModel.Companion.SAMPLE_ARG
import com.balanz.feature.rules.RuleEditorViewModel.Companion.SENDER_ARG
import com.balanz.feature.rules.RuleEditorViewModel.Companion.UNMATCHED_ID_ARG
import com.balanz.feature.rules.RuleTesterRoute
import com.balanz.feature.rules.RulesRoute

const val RULES_ROUTE = "rules"
private const val TESTER_ROUTE = "rules/tester"
private const val SETUP_ARG = "setup"
private const val ANALYSIS_ROUTE = "rules/analyse?${SenderAnalysisViewModel.SENDER_ARG}={${SenderAnalysisViewModel.SENDER_ARG}}&$SETUP_ARG={$SETUP_ARG}"

fun NavController.navigateToSenderAnalysis(sender: String, setup: Boolean = false) =
    navigate("rules/analyse?${SenderAnalysisViewModel.SENDER_ARG}=${Uri.encode(sender)}&$SETUP_ARG=$setup")
private const val EDITOR_ROUTE =
    "rules/edit?$RULE_ID_ARG={$RULE_ID_ARG}&$UNMATCHED_ID_ARG={$UNMATCHED_ID_ARG}&$SENDER_ARG={$SENDER_ARG}&$SAMPLE_ARG={$SAMPLE_ARG}"

// a sample can be any sms text so it is encoded before it goes into the route
fun NavController.navigateToRuleEditor(ruleId: Long? = null, unmatchedId: Long? = null, sender: String? = null, sample: String? = null) =
    navigate(
        "rules/edit?$RULE_ID_ARG=${ruleId ?: -1}&$UNMATCHED_ID_ARG=${unmatchedId ?: -1}" +
            "&$SENDER_ARG=${Uri.encode(sender.orEmpty())}&$SAMPLE_ARG=${Uri.encode(sample.orEmpty())}",
    )

fun NavGraphBuilder.rulesScreens(navController: NavController) {
    composable(RULES_ROUTE) { screen ->
        RulesRoute(
            onBack = { navController.back(screen) },
            onOpen = { navController.navigateToRuleEditor(ruleId = it) },
            onTester = { navController.navigate(TESTER_ROUTE) },
        )
    }
    composable(
        EDITOR_ROUTE,
        arguments = listOf(
            navArgument(RULE_ID_ARG) { type = NavType.LongType; defaultValue = -1L },
            navArgument(UNMATCHED_ID_ARG) { type = NavType.LongType; defaultValue = -1L },
            navArgument(SENDER_ARG) { type = NavType.StringType; defaultValue = "" },
            navArgument(SAMPLE_ARG) { type = NavType.StringType; defaultValue = "" },
        ),
    ) { screen ->
        RuleEditorRoute(onDone = { navController.back(screen) })
    }
    composable(
        ANALYSIS_ROUTE,
        arguments = listOf(
            navArgument(SenderAnalysisViewModel.SENDER_ARG) { type = NavType.StringType; defaultValue = "" },
            navArgument(SETUP_ARG) { type = NavType.BoolType; defaultValue = false },
        ),
    ) { entry ->
        SenderAnalysisRoute(
            onBack = { navController.back(entry) },
            onTeach = { sender, body -> navController.navigateToRuleEditor(sender = sender, sample = body) },
            setup = entry.arguments?.getBoolean(SETUP_ARG) == true,
        )
    }
    composable(TESTER_ROUTE) { screen ->
        RuleTesterRoute(
            onBack = { navController.back(screen) },
            onTeach = { sender, body -> navController.navigateToRuleEditor(sender = sender, sample = body) },
        )
    }
}
