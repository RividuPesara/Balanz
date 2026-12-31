package com.balanz.feature.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.data.GoalRepo
import com.balanz.core.model.Goal
import com.balanz.core.model.GoalProgress
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class GoalEdit(
    val original: Goal? = null,
    val name: String = "",
    val target: String = "",
    val saved: String = "",
    val date: LocalDate? = null,
    val showErrors: Boolean = false,
    val confirmDelete: Boolean = false,
) {
    val targetCents: Long? get() = target.toCentsOrNull()?.takeIf { it > 0 }
    val savedCents: Long? get() = if (saved.isBlank()) 0 else saved.toCentsOrNull()?.takeIf { it >= 0 }
    val nameError: Boolean get() = name.isBlank()
    val valid: Boolean get() = !nameError && targetCents != null && savedCents != null
}

data class GoalsState(val goals: List<GoalProgress> = emptyList(), val edit: GoalEdit? = null)

@HiltViewModel
class GoalsViewModel @Inject constructor(private val goals: GoalRepo) : ViewModel() {

    private val edit = MutableStateFlow<GoalEdit?>(null)

    val state: StateFlow<GoalsState> = combine(goals.observeProgress(), edit) { g, e -> GoalsState(g, e) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalsState())

    fun startNew() = edit.update { GoalEdit() }

    fun open(goal: Goal) = edit.update {
        GoalEdit(goal, goal.name, formatMoney(goal.targetCents), goal.manualCents.takeIf { it > 0 }?.let { formatMoney(it) }.orEmpty(), goal.targetDate)
    }

    fun change(block: (GoalEdit) -> GoalEdit) = edit.update { it?.let(block) }

    fun cancel() = edit.update { null }

    fun save() {
        val e = edit.value ?: return
        if (!e.valid) {
            edit.update { it?.copy(showErrors = true) }
            return
        }
        edit.value = null
        viewModelScope.launch {
            val target = requireNotNull(e.targetCents)
            val saved = requireNotNull(e.savedCents)
            val old = e.original
            if (old == null) {
                goals.add(Goal(name = e.name.trim(), targetCents = target, manualCents = saved, targetDate = e.date))
            } else {
                goals.update(old.copy(name = e.name.trim(), targetCents = target, manualCents = saved, targetDate = e.date))
            }
        }
    }

    fun askDelete() = change { it.copy(confirmDelete = true) }

    fun cancelDelete() = change { it.copy(confirmDelete = false) }

    fun delete() {
        val id = edit.value?.original?.id ?: return
        edit.value = null
        viewModelScope.launch { goals.delete(id) }
    }
}
