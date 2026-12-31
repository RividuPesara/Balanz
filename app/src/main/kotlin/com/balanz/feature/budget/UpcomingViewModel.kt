package com.balanz.feature.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.UpcomingRepo
import com.balanz.core.domain.UpcomingPayment
import com.balanz.core.model.Category
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class UpcomingState(
    val loading: Boolean = true,
    val payments: List<UpcomingPayment> = emptyList(),
    val categories: Map<Long, Category> = emptyMap(),
    val hiddenCount: Int = 0,
    val reminders: Boolean = true,
    val today: LocalDate = LocalDate.now(),
) {
    private val soon: List<UpcomingPayment> get() = payments.filter { it.due < today.plusDays(DAYS_AHEAD) }
    val soonCents: Long get() = soon.sumOf { it.amountCents }
    val soonCount: Int get() = soon.size

    fun nameOf(p: UpcomingPayment): String = p.name ?: categories[p.categoryId]?.name ?: "Monthly payment"

    companion object {
        const val DAYS_AHEAD = 30L
    }
}

@HiltViewModel
class UpcomingViewModel @Inject constructor(
    upcoming: UpcomingRepo,
    categories: CategoryRepo,
    private val settings: SettingsRepo,
) : ViewModel() {

    val state: StateFlow<UpcomingState> = combine(
        upcoming.observe(),
        categories.observeAll(),
        settings.settings.map { it.paymentReminders }.distinctUntilChanged(),
    ) { u, cats, reminders ->
        UpcomingState(false, u.payments, cats.associateBy { it.id }, u.hiddenCount, reminders, u.today)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UpcomingState())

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
