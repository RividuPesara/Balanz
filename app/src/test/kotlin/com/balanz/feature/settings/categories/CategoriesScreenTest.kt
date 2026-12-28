package com.balanz.feature.settings.categories

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.CategoryRepo
import com.balanz.core.database.FixedClock
import com.balanz.core.database.inMemoryDb
import com.balanz.core.database.toEntity
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.stop
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CategoriesScreenTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val compose = createComposeRule()

    private val db = inMemoryDb()
    private val repo = CategoryRepo(db, FixedClock())
    private val vm by lazy { CategoriesViewModel(repo) }

    @After fun tearDown() {
        vm.viewModelScope.stop()
        db.close()
    }

    // more categories than fit on the screen, so the last one has to be scrolled to
    @Test fun aMoveGoesWhereItWasSentAfterTheScreenTurns() {
        val food = runBlocking {
            repeat(20) { repo.add(Category(name = "Extra $it", kind = CategoryKind.EXPENSE, iconKey = "misc", colorHex = "#78909C", sortOrder = 0)) }
            repo.findActive("Food", CategoryKind.EXPENSE)!!.also { repo.setBudget(it.id, 10_000_00) }
        }
        val txnId = runBlocking {
            db.transactionDao().insert(Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 500_00, categoryId = food.id, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 1).toEntity())
        }
        val screen = StateRestorationTester(compose)
        screen.setContent { BalanzTheme { CategoriesRoute(onBack = {}, viewModel = vm) } }
        compose.runOnIdle {
            vm.edit(food)
            vm.requestDelete()
        }
        compose.waitUntil(5_000) { vm.state.value.deleting != null }
        compose.onNodeWithText("Move 1 transaction").assertExists()
        compose.onNodeWithText("Its budget of LKR 10,000 a month", substring = true).assertExists()

        compose.onNodeWithText("Extra 19").performScrollTo().performClick()
        screen.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Extra 19").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Move and delete").performClick()
        compose.waitUntil(5_000) { vm.state.value.deleting == null }

        runBlocking {
            val target = repo.observeAll().first().first { it.name == "Extra 19" }
            assertEquals(target.id, db.transactionDao().getById(txnId)!!.categoryId)
        }
    }
}
