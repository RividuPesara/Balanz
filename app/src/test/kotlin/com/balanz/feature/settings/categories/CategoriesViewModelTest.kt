package com.balanz.feature.settings.categories

import androidx.lifecycle.viewModelScope
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.CategoryRuleRepo
import com.balanz.core.data.RuleRepo
import com.balanz.core.database.FixedClock
import com.balanz.core.database.inMemoryDb
import com.balanz.core.database.toEntity
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.stop
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CategoriesViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val db = inMemoryDb()
    private val repo = CategoryRepo(db, FixedClock())
    private val vm by lazy { CategoriesViewModel(repo) }

    @After fun tearDown() {
        vm.viewModelScope.stop()
        db.close()
    }

    private suspend fun loaded() = withTimeout(5_000) { vm.state.first { it.active.isNotEmpty() } }

    @Test fun showsOnlyTheSelectedKind() = runBlocking<Unit> {
        assertTrue(loaded().active.all { it.kind == CategoryKind.EXPENSE })
        vm.setKind(CategoryKind.INCOME)
        val income = withTimeout(5_000) { vm.state.first { s -> s.active.isNotEmpty() && s.active.all { it.kind == CategoryKind.INCOME } } }
        assertTrue(income.active.any { it.name == "Salary" })
    }

    @Test fun reorderIsSaved() = runBlocking<Unit> {
        val ids = loaded().active.map { it.id }
        vm.reorder(ids.reversed())
        val after = withTimeout(5_000) { vm.state.first { it.active.map { c -> c.id } == ids.reversed() } }
        assertEquals(ids.reversed(), after.active.map { it.id })
    }

    @Test fun newCategoryWithBudgetIsAdded() = runBlocking<Unit> {
        loaded()
        vm.startNew()
        // state is combined with the Room flow, so it can lag a moment behind startNew
        val draft = withTimeout(5_000) { vm.state.first { it.editing != null } }.editing!!
        vm.onDraft(draft.copy(name = "Groceries", iconKey = "groceries", budget = "25,000"))
        vm.saveDraft()
        // the new row can reach the list before saveDraft clears the editor, so wait for both
        val s = withTimeout(5_000) { vm.state.first { st -> st.editing == null && st.active.any { it.name == "Groceries" } } }
        assertNull(s.editing)
        assertEquals(25_000_00L, s.active.first { it.name == "Groceries" }.monthlyBudgetCents)
    }

    @Test fun tappingSaveTwiceAddsOneCategory() = runBlocking<Unit> {
        loaded()
        vm.startNew()
        val draft = withTimeout(5_000) { vm.state.first { it.editing != null } }.editing!!
        vm.onDraft(draft.copy(name = "Groceries", iconKey = "groceries"))
        vm.saveDraft()
        vm.saveDraft()
        withTimeout(5_000) { vm.state.first { st -> st.active.any { it.name == "Groceries" } } }
        assertEquals(1, repo.observeActive(CategoryKind.EXPENSE).first().count { it.name == "Groceries" })
    }

    @Test fun badBudgetBlocksSaving() {
        val d = CategoryDraft(kind = CategoryKind.EXPENSE, name = "Food", budget = "abc")
        assertFalse(d.isValid)
        assertFalse(d.copy(budget = "0").isValid)
        assertTrue(d.copy(budget = "").isValid)
        assertTrue(d.copy(budget = "1,500.50").isValid)
    }

    @Test fun unusedCategoryIsDeletedStraightAway() = runBlocking<Unit> {
        val health = loaded().active.first { it.name == "Health" }
        vm.edit(health)
        vm.requestDelete()
        val s = withTimeout(5_000) { vm.state.first { st -> st.active.none { it.id == health.id } } }
        assertNull(s.deleting)
    }

    @Test fun usedCategoryAsksWhereToMoveTransactions() = runBlocking<Unit> {
        val active = loaded().active
        val food = active.first { it.name == "Food" }
        val misc = active.first { it.name == "Misc" }
        val txnId = db.transactionDao().insert(
            Transaction(
                accountId = null, type = TxnType.EXPENSE, amountCents = 500_00, categoryId = food.id,
                status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 1, merchant = "Keells",
            ).toEntity(),
        )

        vm.edit(food)
        vm.requestDelete()
        val req = withTimeout(5_000) { vm.state.first { it.deleting != null } }.deleting!!
        assertEquals(1, req.used)
        assertTrue(req.targets.none { it.id == food.id })

        vm.confirmDelete(misc.id)
        withTimeout(5_000) { vm.state.first { st -> st.deleting == null && st.active.none { it.id == food.id } } }
        assertEquals(misc.id, db.transactionDao().getById(txnId)!!.categoryId)
    }

    @Test fun deletingACategoryWithRulesAsksFirst() = runBlocking<Unit> {
        val health = loaded().active.first { it.name == "Health" }
        val rules = CategoryRuleRepo(db.categoryRuleDao(), FixedClock())
        rules.add(CategoryRule(name = "Pharmacy", categoryId = health.id, conditions = emptyList()))
        RuleRepo(db, FixedClock()).save(SmsRule(name = "Clinic", sender = "S", template = "Paid Rs {amount} to the clinic", direction = Direction.OUT, defaultCategoryId = health.id))
        vm.edit(health)
        vm.requestDelete()
        val asked = withTimeout(5_000) { vm.state.first { it.deleting != null } }.deleting!!
        assertEquals(listOf("Pharmacy") to listOf("Clinic"), asked.rules.category to asked.rules.bank)
        assertTrue(rules.all().any { it.name == "Pharmacy" })
        vm.confirmDelete(null)
        withTimeout(5_000) { vm.state.first { st -> st.deleting == null && st.active.none { it.id == health.id } } }
        assertTrue(rules.all().none { it.name == "Pharmacy" })
    }

    @Test fun aNameAlreadyInUseIsRefused() = runBlocking<Unit> {
        val health = loaded().active.first { it.name == "Health" }
        repo.setArchived(health.id, true)
        withTimeout(5_000) { vm.state.first { it.archived.isNotEmpty() } }
        suspend fun taken(draft: CategoryDraft): String? {
            vm.onDraft(draft)
            return withTimeout(5_000) { vm.state.first { it.editing == draft } }.nameTaken
        }
        val new = CategoryDraft(kind = CategoryKind.EXPENSE)
        assertEquals("You already have a category called Food", taken(new.copy(name = " food ")))
        vm.saveDraft()
        assertEquals(1, repo.observeActive(CategoryKind.EXPENSE).first().count { it.name.trim().equals("food", ignoreCase = true) })
        assertTrue(taken(new.copy(name = "Health"))!!.contains("restore it"))
        assertNull(taken(new.copy(name = "Pets")))
        assertNull(taken(CategoryDraft.from(vm.state.value.active.first { it.name == "Food" })))
    }

    private suspend fun ask(name: String): DeleteRequest {
        vm.edit(repo.observeAll().first().first { it.name == name })
        vm.requestDelete()
        return withTimeout(5_000) { vm.state.first { it.deleting != null } }.deleting!!
    }

    private suspend fun pay(categoryId: Long) = db.transactionDao().insert(
        Transaction(accountId = null, type = TxnType.EXPENSE, amountCents = 500_00, categoryId = categoryId, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL, occurredAt = 1).toEntity(),
    )

    @Test fun aPaymentFiledWhileAskingIsMovedInsteadOfCrashing() = runBlocking<Unit> {
        val active = loaded().active
        val health = active.first { it.name == "Health" }
        RuleRepo(db, FixedClock()).save(SmsRule(name = "Clinic", sender = "S", template = "Paid Rs {amount} to the clinic", direction = Direction.OUT, defaultCategoryId = health.id))
        assertEquals(0, ask("Health").used)
        val txnId = pay(health.id)

        vm.confirmDelete(null)
        val again = withTimeout(5_000) { vm.state.first { it.deleting?.used == 1 } }.deleting!!
        assertEquals(health.id, repo.get(health.id)?.id)

        val misc = again.targets.first { it.name == "Misc" }
        vm.confirmDelete(misc.id)
        withTimeout(5_000) { vm.state.first { st -> st.deleting == null && st.active.none { it.id == health.id } } }
        assertEquals(misc.id, db.transactionDao().getById(txnId)!!.categoryId)
    }

    @Test fun aBudgetIsNotDeletedWithoutAsking() = runBlocking<Unit> {
        val health = loaded().active.first { it.name == "Health" }
        repo.setBudget(health.id, 10_000_00)
        val asked = ask("Health")
        assertEquals(0 to 10_000_00L, asked.used to asked.category.monthlyBudgetCents)
        vm.cancelDelete()
        assertEquals(10_000_00L, repo.get(health.id)!!.monthlyBudgetCents)
    }

    @Test fun theLastCategoryOfItsKindStays() = runBlocking<Unit> {
        loaded()
        listOf("Interest", "Other income").forEach { n -> repo.delete(repo.findActive(n, CategoryKind.INCOME)!!.id, moveTransactionsTo = null) }
        val salary = repo.findActive("Salary", CategoryKind.INCOME)!!
        listOf<() -> Unit>(vm::requestDelete, { vm.setArchived(true) }).forEach { remove ->
            vm.edit(salary)
            remove()
            assertEquals("Salary", withTimeout(5_000) { vm.state.first { it.onlyOne != null } }.onlyOne!!.name)
            vm.dismissOnlyOne()
            withTimeout(5_000) { vm.state.first { it.onlyOne == null } }
        }
        assertEquals(listOf(salary.id), repo.observeActive(CategoryKind.INCOME).first().map { it.id })
    }
}
