package com.balanz.feature.account

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId
import javax.inject.Inject

data class AccountDetailState(
    val loading: Boolean = true,
    val account: Account? = null,
    val transactions: List<Transaction> = emptyList(),
    val categories: Map<Long, Category> = emptyMap(),
    val inThisCycle: Long = 0,
    val outThisCycle: Long = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AccountDetailViewModel @Inject constructor(
    saved: SavedStateHandle,
    accounts: AccountRepo,
    transactions: TransactionRepo,
    categories: CategoryRepo,
    settings: SettingsRepo,
    clock: Clock,
) : ViewModel() {

    val accountId: Long = saved.get<Long>(ACCOUNT_ID_ARG) ?: -1L
    private val zone = ZoneId.systemDefault()

    val state: StateFlow<AccountDetailState> = combine(
        accounts.observeAll().map { list -> list.firstOrNull { it.id == accountId } },
        transactions.observeForAccount(accountId),
        categories.observeAll(),
        settings.settings.map { it.cycleStartDay }.distinctUntilChanged().flatMapLatest { CycleCalculator(it, zone).cycles(clock::now) },
    ) { account, txns, cats, cycle ->
        val inCycle = txns.filter { it.occurredAt >= cycle.startMillis(zone) && it.occurredAt < cycle.endMillis(zone) }
        AccountDetailState(
            loading = false,
            account = account,
            transactions = txns,
            categories = cats.associateBy { it.id },
            inThisCycle = inCycle.filter { it.type == TxnType.INCOME }.sumOf { it.amountCents },
            outThisCycle = inCycle.filter { it.type == TxnType.EXPENSE }.sumOf { it.amountCents },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountDetailState())

    companion object {
        const val ACCOUNT_ID_ARG = "accountId"
    }
}
