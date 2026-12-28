package com.balanz.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.toCents
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.SettingsRepo
import com.balanz.core.domain.ImportPeriod
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.sms.ImportResult
import com.balanz.core.sms.PackOffer
import com.balanz.core.sms.PackOffers
import com.balanz.core.sms.SmsImporter
import com.balanz.core.sms.SmsInbox
import com.balanz.core.sms.summary
import com.balanz.core.ui.AccountDraft
import com.balanz.core.ui.ImportState
import com.balanz.core.ui.SenderScan
import com.balanz.core.ui.scanSenders
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

enum class OnboardingStep { WELCOME, WHY_SMS, PERMISSIONS, BATTERY, ACCOUNTS, BUDGETS, CYCLE, IMPORT }

data class AccountSheet(
    val draft: AccountDraft = AccountDraft(),
    val showErrors: Boolean = false,
    val scan: SenderScan = SenderScan.Idle,
)

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val accountSheet: AccountSheet? = null,
    val packOffer: PackOffer? = null,
    val learnSender: String? = null,
    val budgets: Map<Long, String> = emptyMap(),
    val cycleDay: Int = 1,
    val import: ImportState = ImportState.Idle,
    val importPeriod: ImportPeriod = ImportPeriod.DEFAULT,
    val importFrom: LocalDate? = null,
    val reviewOlder: Boolean = false,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val accountRepo: AccountRepo,
    private val categoryRepo: CategoryRepo,
    private val settings: SettingsRepo,
    private val packs: PackOffers,
    private val inbox: SmsInbox,
    private val importer: SmsImporter,
) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = _state.asStateFlow()

    val accounts: StateFlow<List<Account>> =
        accountRepo.observeActive().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val expenseCategories: StateFlow<List<Category>> =
        categoryRepo.observeActive(CategoryKind.EXPENSE).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // a step can still be tapped while it fades out, so a second tap must not skip the one after it
    fun next(from: OnboardingStep) = _state.update { s ->
        val steps = OnboardingStep.entries
        if (s.step == from) s.copy(step = steps[(from.ordinal + 1).coerceAtMost(steps.lastIndex)]) else s
    }

    fun back(): Boolean {
        val s = _state.value
        if (s.step == OnboardingStep.WELCOME) return false
        _state.update { it.copy(step = OnboardingStep.entries[it.step.ordinal - 1]) }
        return true
    }

    fun openAccountSheet() {
        _state.update { it.copy(accountSheet = AccountSheet()) }
        viewModelScope.launch {
            val others = accountRepo.observeActive().first()
            _state.update { s -> s.copy(accountSheet = s.accountSheet?.let { it.copy(draft = it.draft.copy(others = others)) }) }
        }
    }

    fun closeAccountSheet() = _state.update { it.copy(accountSheet = null) }

    fun onAccountDraft(draft: AccountDraft) = _state.update { s -> s.copy(accountSheet = s.accountSheet?.copy(draft = draft)) }

    fun scanSenders() {
        _state.update { s -> s.copy(accountSheet = s.accountSheet?.copy(scan = SenderScan.Loading)) }
        viewModelScope.launch {
            val scan = inbox.scanSenders()
            _state.update { s -> s.copy(accountSheet = s.accountSheet?.copy(scan = scan)) }
        }
    }

    fun pickSender(sender: String) = _state.update { s ->
        val sheet = s.accountSheet ?: return@update s
        val draft = sheet.draft.copy(sender = sender, name = sheet.draft.name.ifBlank { sender })
        s.copy(accountSheet = sheet.copy(draft = draft, scan = SenderScan.Idle))
    }

    fun dismissScan() = _state.update { s -> s.copy(accountSheet = s.accountSheet?.copy(scan = SenderScan.Idle)) }

    fun saveAccount() {
        val sheet = _state.value.accountSheet ?: return
        val d = sheet.draft
        if (!d.isValid) {
            _state.update { it.copy(accountSheet = sheet.copy(showErrors = true)) }
            return
        }
        // closed before saving so a second tap has nothing left to save
        closeAccountSheet()
        viewModelScope.launch {
            accountRepo.add(
                Account(
                    name = d.name.trim(), iconKey = d.iconKey, sender = d.sender, accountSuffix = d.suffix,
                    balanceCents = d.balanceCents, balanceUpdatedAt = null, isCredit = d.isCredit,
                ),
            )
            val offer = packs.accountSaved(d.sender)
            _state.update { it.copy(packOffer = offer, learnSender = d.sender.trim().takeIf { s -> offer == null && s.isNotEmpty() }) }
        }
    }

    fun acceptPack() {
        val offer = _state.value.packOffer ?: return
        viewModelScope.launch {
            packs.accept(offer)
            // the pack may not know every kind of message this bank sends, the rest still get drafted
            _state.update { it.copy(packOffer = null, learnSender = offer.sender) }
        }
    }

    fun declinePack() = _state.update { it.copy(packOffer = null, learnSender = it.packOffer?.sender) }

    fun doneLearning() = _state.update { it.copy(learnSender = null) }

    fun onBudget(categoryId: Long, text: String) = _state.update { it.copy(budgets = it.budgets + (categoryId to text)) }

    fun budgetError(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val cents = runCatching { text.trim().toCents() }.getOrNull()
        return cents == null || cents <= 0
    }

    fun saveBudgets() {
        val budgets = _state.value.budgets
        if (budgets.values.any(::budgetError)) return
        viewModelScope.launch {
            budgets.forEach { (id, text) ->
                categoryRepo.setBudget(id, text.trim().takeIf { it.isNotEmpty() }?.toCents())
            }
            next(OnboardingStep.BUDGETS)
        }
    }

    fun setCycleDay(day: Int) = _state.update { it.copy(cycleDay = day) }

    fun saveCycleDay() {
        viewModelScope.launch {
            settings.setCycleStartDay(_state.value.cycleDay)
            next(OnboardingStep.CYCLE)
        }
    }

    fun setImportPeriod(period: ImportPeriod, from: LocalDate?) = _state.update { it.copy(importPeriod = period, importFrom = from) }

    fun setReviewOlder(on: Boolean) = _state.update { it.copy(reviewOlder = on) }

    fun runImport() {
        if (_state.value.import is ImportState.Running) return
        _state.update { it.copy(import = ImportState.Running(0, 0)) }
        viewModelScope.launch {
            val result = importer.import(_state.value.importPeriod, _state.value.importFrom, _state.value.reviewOlder) { done, total -> _state.update { it.copy(import = ImportState.Running(done, total)) } }
            _state.update { it.copy(import = ImportState.Finished(result is ImportResult.Done, result.summary())) }
        }
    }

    fun finish() {
        viewModelScope.launch { settings.setOnboardingDone(true) }
    }
}
