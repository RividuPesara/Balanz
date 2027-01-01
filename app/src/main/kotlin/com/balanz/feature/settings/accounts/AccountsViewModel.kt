package com.balanz.feature.settings.accounts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.formatMoney
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.PotRepo
import com.balanz.core.model.Account
import com.balanz.core.sms.NewBankReader
import com.balanz.core.sms.PackOffer
import com.balanz.core.sms.PackOffers
import com.balanz.core.sms.SmsInbox
import com.balanz.core.ui.AccountDraft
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
import javax.inject.Inject

@HiltViewModel
class AccountsViewModel @Inject constructor(accounts: AccountRepo) : ViewModel() {
    val accounts: StateFlow<List<Account>?> =
        accounts.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

data class AccountEditState(
    val id: Long? = null,
    val draft: AccountDraft = AccountDraft(),
    val original: Account? = null,
    val showErrors: Boolean = false,
    val scan: SenderScan = SenderScan.Idle,
    val packOffer: PackOffer? = null,
    val learnSender: String? = null,
    val saving: Boolean = false,
    val done: Boolean = false,
)

@HiltViewModel
class AccountEditViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val accounts: AccountRepo,
    private val packs: PackOffers,
    private val inbox: SmsInbox,
    private val reader: NewBankReader,
    private val pots: PotRepo,
) : ViewModel() {

    private val accountId: Long? = savedState.get<Long>(ACCOUNT_ID_ARG)?.takeIf { it > 0 }

    private val _state = MutableStateFlow(AccountEditState(id = accountId))
    val state: StateFlow<AccountEditState> = _state.asStateFlow()

    init {
        val sender = savedState.get<String>(SENDER_ARG).orEmpty()
        if (accountId == null && sender.isNotBlank()) {
            _state.update { it.copy(draft = it.draft.copy(name = sender, sender = sender, suffix = savedState.get<String>(SUFFIX_ARG).orEmpty())) }
        }
        viewModelScope.launch {
            val others = accounts.observeActive().first().filter { it.id != accountId }
            _state.update { it.copy(draft = it.draft.copy(others = others)) }
        }
        if (accountId != null) {
            viewModelScope.launch {
                val a = accounts.get(accountId) ?: return@launch
                _state.update {
                    it.copy(
                        original = a,
                        draft = AccountDraft(
                            others = it.draft.others,
                            isCredit = a.isCredit,
                            name = a.name,
                            iconKey = a.iconKey ?: "bank",
                            sender = a.sender.orEmpty(),
                            suffix = a.accountSuffix.orEmpty(),
                            balance = a.balanceCents?.let { c -> formatMoney(c, alwaysShowCents = true) }.orEmpty(),
                        ),
                    )
                }
            }
        }
    }

    fun onChange(draft: AccountDraft) = _state.update { it.copy(draft = draft) }

    fun scanSenders() {
        _state.update { it.copy(scan = SenderScan.Loading) }
        viewModelScope.launch {
            val scan = inbox.scanSenders()
            _state.update { it.copy(scan = scan) }
        }
    }

    fun pickSender(sender: String) = _state.update { s ->
        val name = s.draft.name.ifBlank { sender }
        s.copy(draft = s.draft.copy(sender = sender, name = name), scan = SenderScan.Idle)
    }

    fun dismissScan() = _state.update { it.copy(scan = SenderScan.Idle) }

    fun save() {
        val s = _state.value
        if (s.saving) return
        if (!s.draft.isValid) {
            _state.update { it.copy(showErrors = true) }
            return
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val d = s.draft
            val original = s.original
            if (original == null) {
                accounts.add(
                    Account(
                        name = d.name.trim(), iconKey = d.iconKey, sender = d.sender, accountSuffix = d.suffix,
                        balanceCents = d.balanceCents, balanceUpdatedAt = null, isCredit = d.isCredit,
                    ),
                )
            } else {
                // a typed balance replaces the known one and counts as current from now
                val balanceChanged = d.balanceCents != original.balanceCents
                if (original.isCredit != d.isCredit) pots.keepWhatWasPaid()
                accounts.updateDetails(original.id, d.name.trim(), d.iconKey, d.sender.trim().ifEmpty { null }, d.suffix.ifEmpty { null }, d.isCredit)
                if (balanceChanged) d.balanceCents?.let { accounts.countBalance(original.id, it) } ?: accounts.updateBalance(original.id, null, null)
            }
            val offer = packs.accountSaved(d.sender)
            // a new sender gets its messages sorted into draft rules right after saving
            val learn = d.sender.trim().takeIf { it.isNotEmpty() && !it.equals(original?.sender, ignoreCase = true) }
            val unknown = original != null && original.balanceCents == null && d.balanceCents == null
            // with an offer open the messages wait for its rules
            if (offer == null && (learn != null || unknown)) reader.read(d.sender)
            _state.update { it.copy(packOffer = offer, learnSender = learn, done = offer == null) }
        }
    }

    fun acceptPack() {
        val offer = _state.value.packOffer ?: return
        viewModelScope.launch {
            packs.accept(offer)
            reader.read(offer.sender)
            _state.update { it.copy(packOffer = null, done = true) }
        }
    }

    fun declinePack() {
        _state.value.packOffer?.let { reader.read(it.sender) }
        _state.update { it.copy(packOffer = null, done = true) }
    }

    fun setArchived(archived: Boolean) {
        val id = accountId ?: return
        viewModelScope.launch {
            if (archived) pots.keepWhatWasPaid()
            accounts.setArchived(id, archived)
            // the bank kept sending while it was away
            _state.value.original?.takeIf { !archived }?.let { a -> a.sender?.let { reader.read(it, a.balanceUpdatedAt) } }
            _state.update { it.copy(done = true) }
        }
    }

    companion object {
        const val ACCOUNT_ID_ARG = "accountId"
        const val SENDER_ARG = "sender"
        const val SUFFIX_ARG = "suffix"
    }
}
