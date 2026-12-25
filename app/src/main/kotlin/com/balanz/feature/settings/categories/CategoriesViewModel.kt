package com.balanz.feature.settings.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCents
import com.balanz.core.data.CategoryRepo
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

val CATEGORY_COLORS = listOf(
    "#8D6E63", "#42A5F5", "#66BB6A", "#FFA726", "#26C6DA", "#EC407A",
    "#EF5350", "#78909C", "#2E7D32", "#00897B", "#5C6BC0", "#AB47BC",
    "#305CFF", "#FFCA28", "#8BC34A", "#FF7043",
)

data class CategoryDraft(
    val id: Long = 0,
    val kind: CategoryKind,
    val name: String = "",
    val iconKey: String = "misc",
    val colorHex: String = CATEGORY_COLORS.first(),
    val budget: String = "",
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val isFixed: Boolean = false,
    val suggestedBudgetCents: Long? = null,
) {
    val budgetCents: Long? get() = budget.trim().takeIf { it.isNotEmpty() }?.let { runCatching { it.toCents() }.getOrNull() }
    val budgetError: String?
        get() = when {
            budget.isBlank() -> null
            budgetCents == null -> "Enter an amount like 25,000"
            budgetCents!! <= 0 -> "Budget must be more than 0"
            else -> null
        }
    val isValid: Boolean get() = name.isNotBlank() && budgetError == null

    companion object {
        fun from(c: Category) = CategoryDraft(
            id = c.id, kind = c.kind, name = c.name, iconKey = c.iconKey, colorHex = c.colorHex,
            budget = c.monthlyBudgetCents?.let { formatMoney(it) }.orEmpty(), isArchived = c.isArchived, sortOrder = c.sortOrder,
            isFixed = c.isFixed, suggestedBudgetCents = c.suggestedBudgetCents,
        )
    }
}

data class DeleteRequest(val category: Category, val used: Int, val targets: List<Category>)

data class CategoriesState(
    val kind: CategoryKind = CategoryKind.EXPENSE,
    val active: List<Category> = emptyList(),
    val archived: List<Category> = emptyList(),
    val editing: CategoryDraft? = null,
    val deleting: DeleteRequest? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CategoriesViewModel @Inject constructor(private val repo: CategoryRepo) : ViewModel() {

    private val ui = MutableStateFlow(CategoriesState())

    val state: StateFlow<CategoriesState> = combine(ui, repo.observeAll()) { s, all ->
        val ofKind = all.filter { it.kind == s.kind }.sortedBy { it.sortOrder }
        s.copy(active = ofKind.filter { !it.isArchived }, archived = ofKind.filter { it.isArchived })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesState())

    fun setKind(kind: CategoryKind) = ui.update { it.copy(kind = kind) }

    fun reorder(orderedIds: List<Long>) {
        viewModelScope.launch { repo.reorder(orderedIds) }
    }

    fun startNew() = ui.update { it.copy(editing = CategoryDraft(kind = it.kind)) }

    fun edit(category: Category) = ui.update { it.copy(editing = CategoryDraft.from(category)) }

    fun onDraft(draft: CategoryDraft) = ui.update { it.copy(editing = draft) }

    fun dismissEdit() = ui.update { it.copy(editing = null) }

    fun saveDraft() {
        val d = ui.value.editing ?: return
        if (!d.isValid) return
        // closed before saving so a second tap has nothing left to save
        dismissEdit()
        viewModelScope.launch {
            val category = Category(
                id = d.id, name = d.name.trim(), kind = d.kind, iconKey = d.iconKey, colorHex = d.colorHex,
                monthlyBudgetCents = if (d.kind == CategoryKind.EXPENSE) d.budgetCents else null,
                sortOrder = d.sortOrder, isArchived = d.isArchived,
                suggestedBudgetCents = d.suggestedBudgetCents.takeIf { d.kind == CategoryKind.EXPENSE },
                isFixed = d.isFixed && d.kind == CategoryKind.EXPENSE,
            )
            if (d.id == 0L) repo.add(category) else repo.update(category)
        }
    }

    fun setArchived(archived: Boolean) {
        val d = ui.value.editing ?: return
        viewModelScope.launch {
            repo.setArchived(d.id, archived)
            ui.update { it.copy(editing = null) }
        }
    }

    fun requestDelete() {
        val d = ui.value.editing ?: return
        viewModelScope.launch {
            val category = repo.get(d.id) ?: return@launch
            val used = repo.transactionCount(d.id)
            if (used == 0) {
                repo.delete(d.id, moveTransactionsTo = null)
                ui.update { it.copy(editing = null) }
            } else {
                val targets = state.value.active.filter { it.id != d.id }
                ui.update { it.copy(editing = null, deleting = DeleteRequest(category, used, targets)) }
            }
        }
    }

    fun confirmDelete(moveTo: Long) {
        val req = ui.value.deleting ?: return
        viewModelScope.launch {
            repo.delete(req.category.id, moveTransactionsTo = moveTo)
            ui.update { it.copy(deleting = null) }
        }
    }

    fun cancelDelete() = ui.update { it.copy(deleting = null) }
}
