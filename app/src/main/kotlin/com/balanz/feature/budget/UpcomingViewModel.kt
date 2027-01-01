package com.balanz.feature.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.amountProblem
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.PlannedPaymentRepo
import com.balanz.core.data.PotRepo
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.UpcomingRepo
import com.balanz.core.domain.UpcomingPayment
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.PlannedPayment
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class PlannedEdit(
    val original: PlannedPayment? = null,
    val isCard: Boolean = false,
    val name: String = "",
    val amount: String = "",
    val day: String = "",
    val categoryId: Long? = null,
    val cardId: Long? = null,
    val showErrors: Boolean = false,
    val confirmDelete: Boolean = false,
) {
    val dayOfMonth: Int? get() = day.trim().toIntOrNull()?.takeIf { it in 1..31 }
    val amountCents: Long? get() = amount.takeIf { amountProblem(it) == null }?.toCentsOrNull()

    // a card bill can leave the amount out, a typo in it is still asked about
    val amountError: Boolean get() = amountCents == null && !(isCard && amount.isBlank())
    val valid: Boolean get() = dayOfMonth != null && !amountError && if (isCard) cardId != null else name.isNotBlank()
}

data class UpcomingState(
    val loading: Boolean = true,
    val payments: List<UpcomingPayment> = emptyList(),
    val categories: Map<Long, Category> = emptyMap(),
    val hiddenCount: Int = 0,
    val reminders: Boolean = true,
    val today: LocalDate = LocalDate.now(),
    val cards: List<Account> = emptyList(),
    val edit: PlannedEdit? = null,
) {
    private val soon: List<UpcomingPayment> get() = payments.filter { it.due < today.plusDays(DAYS_AHEAD) }
    val soonCents: Long get() = soon.sumOf { it.amountCents }
    val soonCount: Int get() = soon.size

    val pickable: List<Category> get() = categories.values.filter { it.kind == CategoryKind.EXPENSE && !it.isArchived }.sortedBy { it.sortOrder }

    fun nameOf(p: UpcomingPayment): String = p.name ?: categories[p.categoryId]?.name ?: "Monthly payment"

    companion object {
        const val DAYS_AHEAD = 30L
    }
}

@HiltViewModel
class UpcomingViewModel @Inject constructor(
    upcoming: UpcomingRepo,
    categories: CategoryRepo,
    accounts: AccountRepo,
    private val planned: PlannedPaymentRepo,
    private val settings: SettingsRepo,
    private val pots: PotRepo,
) : ViewModel() {

    private val edit = MutableStateFlow<PlannedEdit?>(null)

    val state: StateFlow<UpcomingState> = combine(
        upcoming.observe(),
        categories.observeAll(),
        accounts.observeActive(),
        settings.settings.map { it.paymentReminders }.distinctUntilChanged(),
        edit,
    ) { u, cats, accountList, reminders, e ->
        UpcomingState(false, u.payments, cats.associateBy { it.id }, u.hiddenCount, reminders, u.today, accountList.filter { it.isCredit }, e)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UpcomingState())

    fun startNew() = edit.update { PlannedEdit(cardId = state.value.cards.singleOrNull()?.id) }

    fun startEdit(p: PlannedPayment) = edit.update {
        PlannedEdit(p, p.cardAccountId != null, p.name, p.amountCents?.let { formatMoney(it) }.orEmpty(), "${p.dayOfMonth}", p.categoryId, p.cardAccountId)
    }

    fun change(block: (PlannedEdit) -> PlannedEdit) = edit.update { it?.let(block) }

    fun cancelEdit() = edit.update { null }

    fun save() {
        val e = edit.value ?: return
        if (!e.valid) {
            change { it.copy(showErrors = true) }
            return
        }
        edit.value = null
        val card = if (e.isCard) state.value.cards.firstOrNull { it.id == e.cardId } else null
        val base = e.original ?: PlannedPayment(name = "", amountCents = null, dayOfMonth = 1)
        val payment = base.copy(
            name = card?.let { "${it.name} bill" } ?: e.name.trim(),
            amountCents = e.amountCents,
            dayOfMonth = requireNotNull(e.dayOfMonth),
            categoryId = e.categoryId.takeIf { !e.isCard },
            cardAccountId = card?.id,
        )
        viewModelScope.launch {
            if (e.original == null) {
                planned.add(payment)
            } else {
                pots.keepWhatWasUsed(payment.id)
                planned.update(payment)
            }
        }
    }

    fun askDelete() = change { it.copy(confirmDelete = true) }

    fun cancelDelete() = change { it.copy(confirmDelete = false) }

    fun delete() {
        val id = edit.value?.original?.id ?: return
        edit.value = null
        viewModelScope.launch {
            pots.keepWhatWasUsed(id)
            planned.delete(id)
        }
    }

    fun markPaid(p: UpcomingPayment) {
        val plan = p.plan ?: return
        viewModelScope.launch { planned.markPaid(plan.id, p.due) }
    }

    fun hide(payment: UpcomingPayment) {
        viewModelScope.launch { settings.hideUpcoming(payment.key) }
    }

    fun showHidden() {
        viewModelScope.launch { settings.showAllUpcoming() }
    }

    fun setReminders(on: Boolean) {
        viewModelScope.launch { settings.setPaymentReminders(on) }
    }
}
