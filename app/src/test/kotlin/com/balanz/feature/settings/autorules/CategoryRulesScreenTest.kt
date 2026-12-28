package com.balanz.feature.settings.autorules

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.DbTransaction
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.sms.AutoFiler
import com.balanz.core.sms.TestGraph
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CategoryRulesScreenTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }
    private val vm by lazy {
        graph.screen(CategoryRulesViewModel(graph.categoryRules, AutoFiler(graph.categoryRules, graph.transactions, categories, DbTransaction(graph.db), graph.rules), categories, graph.accounts))
    }

    @After fun tearDown() = graph.close()

    private fun ruleExists() = runBlocking { graph.categoryRules.all().any { it.name == "Pharmacy" } }

    @Test fun aRuleShowsItsArchivedCategoryAndAsksBeforeItIsDeleted() {
        runBlocking {
            val health = categories.findActive("Health", CategoryKind.EXPENSE)!!
            graph.categoryRules.add(CategoryRule(name = "Pharmacy", categoryId = health.id, conditions = emptyList()))
            categories.setArchived(health.id, true)
        }
        compose.setContent { BalanzTheme { CategoryRulesRoute(onBack = {}, viewModel = vm) } }
        compose.waitUntil(5_000) { vm.state.value.rules.any { it.name == "Pharmacy" } }
        compose.onNodeWithText("Pharmacy").performScrollTo().performClick()
        compose.onNodeWithText("Health").performScrollTo().assertIsDisplayed()

        compose.onNodeWithContentDescription("Delete rule").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(ruleExists())
        compose.onNodeWithContentDescription("Delete rule").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil(5_000) { !ruleExists() }
    }
}
