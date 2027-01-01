package com.balanz.core.data

import androidx.room.withTransaction
import com.balanz.core.database.AppDatabase
import com.balanz.core.database.CategoryEntity
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.BudgetChange
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject

// what goes with a category no payment uses, a bank rule stays but asks again
data class FilingRules(val category: List<String> = emptyList(), val bank: List<String> = emptyList()) {
    val isEmpty: Boolean get() = category.isEmpty() && bank.isEmpty()
}

class CategoryRepo @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    private val dao = db.categoryDao()

    fun observeActive(kind: CategoryKind): Flow<List<Category>> =
        dao.observeActive(kind).withBudgets()

    fun observeAll(): Flow<List<Category>> = dao.observeAll().withBudgets()

    private fun Flow<List<CategoryEntity>>.withBudgets(): Flow<List<Category>> = combine(dao.observeBudgetChanges()) { list, changes ->
        val byId = changes.groupBy({ it.categoryId }, { BudgetChange(it.cents, it.setAt) })
        list.map { it.toModel().copy(budgetChanges = byId[it.id].orEmpty()) }
    }

    suspend fun get(id: Long): Category? = dao.getById(id)?.toModel()

    suspend fun findActive(name: String, kind: CategoryKind): Category? = dao.findActive(name, kind)?.toModel()

    suspend fun add(category: Category): Long = db.withTransaction {
        val at = clock.now()
        val id = dao.insert(category.copy(id = 0, sortOrder = dao.nextSortOrder(category.kind), budgetSetAt = category.monthlyBudgetCents?.let { at }).toEntity())
        category.monthlyBudgetCents?.let { dao.addBudgetChange(id, it, at) }
        id
    }

    suspend fun update(category: Category) = db.withTransaction {
        val old = dao.getById(category.id)
        val setAt = when {
            category.monthlyBudgetCents == null -> null
            old?.monthlyBudgetCents == null -> clock.now()
            else -> old.budgetSetAt
        }
        dao.update(category.copy(budgetSetAt = setAt).toEntity())
        if (old?.monthlyBudgetCents != category.monthlyBudgetCents) dao.addBudgetChange(category.id, category.monthlyBudgetCents, clock.now())
    }

    suspend fun setBudget(id: Long, cents: Long?) {
        require(cents == null || cents > 0) { "budget must be positive" }
        db.withTransaction {
            val at = clock.now()
            dao.setBudget(id, cents, at)
            dao.addBudgetChange(id, cents, at)
        }
    }

    // a new round of suggestions replaces the old drafts
    suspend fun setSuggestions(cents: Map<Long, Long>) = db.withTransaction {
        dao.clearSuggestions()
        cents.forEach { (id, c) -> if (c > 0) dao.setSuggestion(id, c) }
    }

    suspend fun clearSuggestion(id: Long) = dao.setSuggestion(id, null)

    suspend fun clearSuggestions() = dao.clearSuggestions()

    suspend fun acceptSuggestion(id: Long) = accept(id)

    suspend fun acceptAllSuggestions() = accept(null)

    private suspend fun accept(id: Long?) = db.withTransaction {
        val at = clock.now()
        dao.addSuggestedChanges(id, at)
        dao.acceptSuggestions(id, at)
    }

    suspend fun setArchived(id: Long, archived: Boolean) = dao.setArchived(id, archived)

    suspend fun reorder(orderedIds: List<Long>) = db.withTransaction {
        orderedIds.forEachIndexed { index, id -> dao.setSortOrder(id, index) }
    }

    suspend fun transactionCount(id: Long): Int = db.transactionDao().countForCategory(id)

    suspend fun rulesFiling(id: Long) = FilingRules(
        category = db.categoryRuleDao().getAll().filter { it.categoryId == id }.map { it.name },
        bank = db.ruleDao().namesForCategory(id),
    )

    suspend fun delete(id: Long, moveTransactionsTo: Long?) = db.withTransaction {
        val used = db.transactionDao().countForCategory(id)
        require(used == 0 || moveTransactionsTo != null) { "category has $used transactions, pick where to move them" }
        require(moveTransactionsTo != id) { "cannot move transactions into the category being deleted" }
        if (used > 0) db.transactionDao().moveCategory(from = id, to = moveTransactionsTo!!)
        // rules follow their transactions so a merge keeps filing the same payments
        if (moveTransactionsTo != null) {
            db.categoryRuleDao().moveCategory(from = id, to = moveTransactionsTo)
            db.ruleDao().moveCategory(from = id, to = moveTransactionsTo, at = clock.now())
        } else {
            db.categoryRuleDao().deleteForCategory(id)
            db.ruleDao().clearCategory(id, clock.now())
        }
        db.plannedPaymentDao().moveCategory(from = id, to = moveTransactionsTo)
        dao.deleteBudgetChanges(id)
        dao.delete(id)
    }

    // false when a payment was filed into it since the user was asked
    suspend fun deleteUnused(id: Long): Boolean = db.withTransaction {
        (db.transactionDao().countForCategory(id) == 0).also { if (it) delete(id, moveTransactionsTo = null) }
    }
}
