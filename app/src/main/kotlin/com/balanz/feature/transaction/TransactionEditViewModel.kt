package com.balanz.feature.transaction

import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.amountProblem
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.GoalRepo
import com.balanz.core.data.ManualLedger
import com.balanz.core.data.RuleRepo
import com.balanz.core.data.TagRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.data.isUnexplained
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Goal
import com.balanz.core.model.Tag
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.SmsPipeline
import com.balanz.core.ui.TransferPick
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

enum class MoneyFlow { OUT, IN, TRANSFER }

data class TxnDraft(
    val amount: String = "",
    val flow: MoneyFlow = MoneyFlow.OUT,
    val accountId: Long? = null,
    val toAccountId: Long? = null,
    val categoryId: Long? = null,
    val date: LocalDate = LocalDate.now(),
    val note: String = "",
    val goalId: Long? = null,
    val tagIds: Set<Long> = emptySet(),
    val newTag: String = "",
) {
    val amountCents: Long? get() = amount.takeIf { amountProblem(it) == null }?.toCentsOrNull()
    val amountError: String? get() = amountProblem(amount)
}

data class TxnEditState(
    val loading: Boolean = true,
    val original: Transaction? = null,
    val draft: TxnDraft = TxnDraft(),
    val accounts: List<Account> = emptyList(),
    val expense: List<Category> = emptyList(),
    val income: List<Category> = emptyList(),
    val ruleName: String? = null,
    val goals: List<Goal> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val showErrors: Boolean = false,
    val confirmDelete: Boolean = false,
    val saving: Boolean = false,
    val done: Boolean = false,
    val linked: Transaction? = null,
    val pick: TransferPick? = null,
    val splitting: Boolean = false,
    val askedCategory: Boolean = false,
) {
    val isNew: Boolean get() = original == null
    val needsCategory: Boolean get() = askedCategory && draft.categoryId == null && draft.flow != MoneyFlow.TRANSFER
    val canSplit: Boolean get() = original?.isUnexplained == true && original.amountCents > 1
    val categories: List<Category> get() = when (draft.flow) {
        MoneyFlow.OUT -> expense
        MoneyFlow.IN -> income
        MoneyFlow.TRANSFER -> emptyList()
    }
}

private fun TxnDraft.toBundle() = bundleOf(
    "amount" to amount, "flow" to flow.name, "account" to (accountId ?: NONE), "to" to (toAccountId ?: NONE), "category" to (categoryId ?: NONE),
    "date" to date.toEpochDay(), "note" to note, "goal" to (goalId ?: NONE), "tags" to tagIds.toLongArray(), "newTag" to newTag,
)

private fun Bundle.toDraft(): TxnDraft {
    fun id(key: String) = getLong(key, NONE).takeIf { it != NONE }
    return TxnDraft(
        amount = getString("amount").orEmpty(),
        flow = MoneyFlow.entries.firstOrNull { it.name == getString("flow") } ?: MoneyFlow.OUT,
        accountId = id("account"),
        toAccountId = id("to"),
        categoryId = id("category"),
        date = LocalDate.ofEpochDay(getLong("date")),
        note = getString("note").orEmpty(),
        goalId = id("goal"),
        tagIds = getLongArray("tags")?.toSet().orEmpty(),
        newTag = getString("newTag").orEmpty(),
    )
}

private const val NONE = -1L
private const val DRAFT = "draft"

@HiltViewModel
class TransactionEditViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val transactions: TransactionRepo,
    private val ledger: ManualLedger,
    private val accounts: AccountRepo,
    private val categories: CategoryRepo,
    private val rules: RuleRepo,
    private val goals: GoalRepo,
    private val tags: TagRepo,
    private val pipeline: SmsPipeline,
    private val clock: Clock,
) : ViewModel() {

    private val zone = ZoneId.systemDefault()
    private val _state = MutableStateFlow(TxnEditState())
    val state: StateFlow<TxnEditState> = _state.asStateFlow()

    init {
        val id = saved.get<Long>(TXN_ID_ARG)?.takeIf { it > 0 }
        val accountId = saved.get<Long>(ACCOUNT_ID_ARG)?.takeIf { it > 0 }
        viewModelScope.launch {
            load(id, accountId)
            state.map { it.draft }.distinctUntilChanged().collect { saved[DRAFT] = it.toBundle() }
        }
    }

    private suspend fun load(id: Long?, accountId: Long?) {
        val txn = id?.let { transactions.get(it) }
        val expense = categories.observeActive(CategoryKind.EXPENSE).first()
        val income = categories.observeActive(CategoryKind.INCOME).first()
        val accountList = accounts.observeActive().first()
        val draft = txn?.let {
            TxnDraft(
                amount = if (it.needsAmount) "" else formatMoney(it.amountCents, alwaysShowCents = true),
                flow = when {
                    it.type.isTransfer -> MoneyFlow.TRANSFER
                    it.type.isOutflow -> MoneyFlow.OUT
                    else -> MoneyFlow.IN
                },
                accountId = it.accountId,
                categoryId = it.categoryId,
                date = Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate(),
                note = it.note.orEmpty(),
                goalId = it.goalId,
                tagIds = tags.tagIdsFor(it.id),
            )
        } ?: TxnDraft(accountId = accountId ?: accountList.singleOrNull()?.id, date = Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate())
        _state.update {
            it.copy(
                loading = false,
                original = txn,
                draft = saved.get<Bundle>(DRAFT)?.toDraft() ?: draft,
                accounts = accountList,
                expense = expense,
                income = income,
                ruleName = txn?.ruleId?.let { r -> rules.get(r)?.name },
                goals = goals.observeProgress().first().map { g -> g.goal },
                tags = tags.observeAll().first(),
                linked = txn?.let { t -> transactions.linkedWith(t) },
            )
        }
    }

    // the stored row changed under the draft so its link and amount are read again
    private suspend fun refresh(flow: MoneyFlow? = null) {
        val txn = _state.value.original?.id?.let { transactions.get(it) } ?: return
        _state.update { s ->
            s.copy(
                original = txn,
                linked = transactions.linkedWith(txn),
                draft = s.draft.copy(
                    amount = formatMoney(txn.amountCents, alwaysShowCents = true),
                    flow = flow ?: s.draft.flow,
                    categoryId = if (flow == MoneyFlow.TRANSFER) null else s.draft.categoryId,
                ),
            )
        }
    }

    fun startLink() {
        val txn = _state.value.original ?: return
        val others = _state.value.accounts.filter { it.id != txn.accountId }
        _state.update { it.copy(pick = TransferPick(txn)) }
        others.singleOrNull()?.let { pickLinkAccount(it.id) }
    }

    fun pickLinkAccount(accountId: Long) {
        val txn = _state.value.pick?.txn ?: return
        viewModelScope.launch {
            val found = transactions.transferCandidates(txn, accountId)
            _state.update { s -> s.copy(pick = s.pick?.copy(accountId = accountId, candidates = found)) }
        }
    }

    fun link(other: Transaction) {
        val txn = _state.value.original ?: return
        _state.update { it.copy(pick = null) }
        viewModelScope.launch {
            if (txn.type.isOutflow) transactions.linkTransfer(txn.id, other.id) else transactions.linkTransfer(other.id, txn.id)
            refresh(MoneyFlow.TRANSFER)
        }
    }

    fun cancelLink() = _state.update { it.copy(pick = null) }

    fun unlink() {
        val txn = _state.value.original ?: return
        viewModelScope.launch {
            transactions.unlinkTransfer(txn.id)
            refresh(if (txn.type.isOutflow) MoneyFlow.OUT else MoneyFlow.IN)
        }
    }

    fun askSplit() = _state.update { it.copy(splitting = true) }

    fun cancelSplit() = _state.update { it.copy(splitting = false) }

    fun split(partCents: Long) {
        if (!_state.value.splitting) return
        val txn = _state.value.original ?: return
        if (partCents !in 1 until txn.amountCents) return
        _state.update { it.copy(splitting = false) }
        viewModelScope.launch {
            transactions.splitUnexplained(txn.id, partCents)
            refresh()
        }
    }

    private fun edit(block: (TxnDraft) -> TxnDraft) = _state.update { it.copy(draft = block(it.draft)) }

    fun onAmount(text: String) = edit { it.copy(amount = text) }

    // a category only fits one side so switching sides drops it
    fun onFlow(flow: MoneyFlow) = edit { if (it.flow == flow) it else it.copy(flow = flow, categoryId = null, goalId = it.goalId.takeIf { flow != MoneyFlow.IN }) }

    fun onAccount(id: Long?) = edit { it.copy(accountId = id, toAccountId = it.toAccountId.takeIf { to -> to != id }) }

    fun onToAccount(id: Long?) = edit { it.copy(toAccountId = id) }

    fun onCategory(id: Long?) = edit { it.copy(categoryId = if (it.categoryId == id) null else id) }

    fun onDate(date: LocalDate) = edit { it.copy(date = date) }

    fun onNote(text: String) = edit { it.copy(note = text) }

    fun onGoal(id: Long?) = edit { it.copy(goalId = if (it.goalId == id) null else id) }

    fun onTag(id: Long) = edit { it.copy(tagIds = if (id in it.tagIds) it.tagIds - id else it.tagIds + id) }

    fun onNewTag(text: String) = edit { it.copy(newTag = text) }

    fun addTag() {
        val name = _state.value.draft.newTag.trim()
        if (name.isEmpty()) return
        viewModelScope.launch {
            val tag = tags.findOrCreate(name)
            _state.update { s ->
                s.copy(
                    tags = (s.tags + tag).distinctBy { it.id }.sortedBy { it.name.lowercase() },
                    draft = s.draft.copy(tagIds = s.draft.tagIds + tag.id, newTag = ""),
                )
            }
        }
    }

    fun save() {
        val s = _state.value
        if (s.saving) return
        val cents = s.draft.amountCents
        if (cents == null) {
            _state.update { it.copy(showErrors = true) }
            return
        }
        // without this the payment stays in the inbox and saving looks like it did nothing
        if (!s.askedCategory && build(s, cents).status == TxnStatus.PENDING) {
            _state.update { it.copy(askedCategory = true) }
            return
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val txn = build(s, cents)
            val to = s.draft.toAccountId
            val picked = txn.accountId?.takeIf { s.original?.source == TxnSource.SMS && s.original.accountId == null }
            // the sms carries a bank balance that only the pipeline can apply to the account
            if (picked != null && accounts.get(picked)?.sender != null) pipeline.assignAccount(txn.id, picked)
            val id = if (s.isNew && s.draft.flow == MoneyFlow.TRANSFER && to != null && to != s.draft.accountId) ledger.saveTransfer(txn, to) else ledger.save(txn)
            tags.setTags(id, s.draft.tagIds)
            _state.update { it.copy(done = true) }
        }
    }

    private fun build(s: TxnEditState, cents: Long): Transaction {
        val d = s.draft
        val old = s.original
        val type = typeFor(d, old)
        val categoryId = d.categoryId.takeIf { !type.isTransfer }
        val explained = type.isTransfer || categoryId != null
        val status = when {
            old == null || old.source == TxnSource.MANUAL -> TxnStatus.CONFIRMED
            explained -> TxnStatus.CONFIRMED
            else -> old.status
        }
        val base = old ?: Transaction(accountId = null, type = type, amountCents = cents, status = status, source = TxnSource.MANUAL, occurredAt = 0)
        return base.copy(
            accountId = d.accountId,
            type = type,
            amountCents = cents,
            categoryId = categoryId,
            status = status,
            occurredAt = occurredAt(d.date, old),
            note = d.note.trim().ifEmpty { null },
            goalId = d.goalId.takeIf { d.flow != MoneyFlow.IN },
            // leaving a transfer breaks the pair so the other side is not left pointing at it
            transferGroupId = old?.transferGroupId.takeIf { type.isTransfer == old?.type?.isTransfer },
        )
    }

    private fun typeFor(d: TxnDraft, old: Transaction?): TxnType {
        val wasOut = old?.type?.isOutflow ?: true
        return when (d.flow) {
            MoneyFlow.TRANSFER -> if (old != null && !wasOut) TxnType.TRANSFER_IN else TxnType.TRANSFER_OUT
            // an unexplained gap stays unexplained until a category says what it was
            MoneyFlow.OUT -> if (old?.type == TxnType.UNKNOWN_OUT && d.categoryId == null) TxnType.UNKNOWN_OUT else TxnType.EXPENSE
            MoneyFlow.IN -> if (old?.type == TxnType.UNKNOWN_IN && d.categoryId == null) TxnType.UNKNOWN_IN else TxnType.INCOME
        }
    }

    // keep the time of day so editing the date of an sms does not move it to midnight
    private fun occurredAt(date: LocalDate, old: Transaction?): Long {
        val time = Instant.ofEpochMilli(old?.occurredAt ?: clock.now()).atZone(zone).toLocalTime()
        return date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    fun askDelete() = _state.update { it.copy(confirmDelete = true) }

    fun cancelDelete() = _state.update { it.copy(confirmDelete = false) }

    fun delete() {
        val id = _state.value.original?.id ?: return
        viewModelScope.launch {
            ledger.delete(id)
            _state.update { it.copy(confirmDelete = false, done = true) }
        }
    }

    companion object {
        const val TXN_ID_ARG = "txnId"
        const val ACCOUNT_ID_ARG = "accountId"
    }
}
