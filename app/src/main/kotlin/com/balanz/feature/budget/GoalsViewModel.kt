package com.balanz.feature.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.data.GoalRepo
import com.balanz.core.data.PlannedPaymentRepo
import com.balanz.core.data.PotRepo
import com.balanz.core.model.Goal
import com.balanz.core.model.GoalProgress
import com.balanz.core.model.PlannedPayment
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
    val plannedPaymentId: Long? = null,
    val repeatMonths: Int? = null,
    // an amount to put in or take out of a pot that is already there
    val move: String = "",
    // the amount is missing, or more than is in the pot
    val moveError: Boolean = false,
    val showErrors: Boolean = false,
    val confirmDelete: Boolean = false,
) {
    val targetCents: Long? get() = target.toCentsOrNull()?.takeIf { it > 0 }
    val savedCents: Long? get() = if (saved.isBlank()) 0 else saved.toCentsOrNull()?.takeIf { it >= 0 }
    val moveCents: Long? get() = move.toCentsOrNull()?.takeIf { it > 0 }
    val nameError: Boolean get() = name.isBlank()
    val valid: Boolean get() = !nameError && targetCents != null && savedCents != null
}

data class GoalsState(
    val goals: List<GoalProgress> = emptyList(),
    val edit: GoalEdit? = null,
    // upcoming payments added by hand, a pot can be for one of them
    val payments: List<PlannedPayment> = emptyList(),
) {
    val editing: GoalProgress? get() = edit?.original?.let { o -> goals.firstOrNull { it.goal.id == o.id } }
}

@HiltViewModel
class GoalsViewModel @Inject constructor(
    private val goals: GoalRepo,
    pots: PotRepo,
    planned: PlannedPaymentRepo,
) : ViewModel() {

    private val edit = MutableStateFlow<GoalEdit?>(null)

    val state: StateFlow<GoalsState> = combine(pots.observe(), edit, planned.observeAll()) { g, e, p -> GoalsState(g, e, p) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalsState())

    fun startNew() = edit.update { GoalEdit() }

    fun open(goal: Goal) = edit.update {
        GoalEdit(goal, goal.name, formatMoney(goal.targetCents), goal.manualCents.takeIf { it > 0 }?.let { formatMoney(it) }.orEmpty(), goal.targetDate, goal.plannedPaymentId, goal.repeatMonths)
    }

    fun change(block: (GoalEdit) -> GoalEdit) = edit.update { it?.let(block) }

    // a pot for a payment is named after it and fills up to it, both can still be changed
    fun link(payment: PlannedPayment?) = change { e ->
        if (payment == null || e.plannedPaymentId == payment.id) {
            e.copy(plannedPaymentId = null)
        } else {
            e.copy(
                plannedPaymentId = payment.id,
                name = e.name.ifBlank { payment.name },
                target = payment.amountCents?.let { formatMoney(it) } ?: e.target,
                date = null,
                repeatMonths = null,
            )
        }
    }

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
            // what the old payment took stays taken
            val used = state.value.editing?.usedCents ?: 0
            if (old?.plannedPaymentId != null && old.plannedPaymentId != e.plannedPaymentId && used > 0) goals.move(old.id, -used)
            // a pot for a payment takes its dates from the payment
            val date = e.date.takeIf { e.plannedPaymentId == null }
            val repeat = e.repeatMonths.takeIf { e.plannedPaymentId == null && date != null }
            if (old == null) {
                goals.add(Goal(name = e.name.trim(), targetCents = target, manualCents = saved, targetDate = date, plannedPaymentId = e.plannedPaymentId, repeatMonths = repeat))
            } else {
                goals.update(old.copy(name = e.name.trim(), targetCents = target, manualCents = saved, targetDate = date, plannedPaymentId = e.plannedPaymentId, repeatMonths = repeat))
            }
        }
    }

    fun putIn() = move(1)

    fun takeOut() = move(-1)

    private fun move(sign: Long) {
        val e = edit.value ?: return
        val goal = e.original ?: return
        val cents = e.moveCents
        val inPot = state.value.editing?.savedCents ?: 0
        if (cents == null || (sign < 0 && cents > inPot)) {
            edit.update { it?.copy(moveError = true) }
            return
        }
        edit.value = null
        viewModelScope.launch { goals.move(goal.id, sign * cents) }
    }

    // everything in a pot of its own was spent, one that repeats starts again for its next date
    fun used() {
        val e = edit.value ?: return
        val goal = e.original ?: return
        val inPot = state.value.editing?.savedCents ?: 0
        edit.value = null
        viewModelScope.launch { goals.use(goal, inPot.coerceAtLeast(0)) }
    }

    fun askDelete() = change { it.copy(confirmDelete = true) }

    fun cancelDelete() = change { it.copy(confirmDelete = false) }

    fun delete() {
        val id = edit.value?.original?.id ?: return
        edit.value = null
        viewModelScope.launch { goals.delete(id) }
    }
}
