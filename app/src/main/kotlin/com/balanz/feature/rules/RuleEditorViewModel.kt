package com.balanz.feature.rules

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.normalize
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.RuleRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.data.UnmatchedSmsRepo
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import com.balanz.core.rules.DraftReport
import com.balanz.core.rules.RuleTester
import com.balanz.core.rules.RuleValidator
import com.balanz.core.rules.TeachHelper
import com.balanz.core.sms.PastSms
import com.balanz.core.sms.SmsPipeline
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

enum class EditorMode { TEACH, TEMPLATE }

sealed interface AfterSave {
    data class OfferReprocess(val sender: String, val waiting: Int) : AfterSave
    data object Working : AfterSave
    data class Reprocessed(val recorded: Int, val waiting: Int) : AfterSave
}

data class RuleDraft(
    val id: Long = 0,
    val name: String = "",
    val sender: String = "",
    val mode: EditorMode = EditorMode.TEACH,
    val sample: String = "",
    val marks: List<TeachHelper.Mark> = emptyList(),
    val selection: IntRange? = null,
    val template: String = "",
    val direction: Direction = Direction.OUT,
    val askTransfer: Boolean = false,
    val defaultCategoryId: Long? = null,
    val autoConfirm: Boolean = false,
    val isEnabled: Boolean = true,
    val priority: Int? = null,
    val packId: String? = null,
) {
    // the engine and the highlights both work on normalised text
    val text: String = normalize(sample)
    val suggestions: List<IntRange> = TeachHelper.suggest(text)
    private val capturesMoney = direction != Direction.IGNORE

    val issues: List<RuleValidator.Issue>
        get() = if (template.isBlank()) emptyList() else RuleValidator.validate(
            template,
            direction,
            sample.ifBlank { null },
            autoConfirm = autoConfirm && capturesMoney,
            defaultCategoryId = defaultCategoryId,
        )

    val warnings: List<RuleValidator.Warning> get() = RuleValidator.warnings(askTransfer && capturesMoney, autoConfirm && capturesMoney)

    val fixedDate: String? get() = RuleValidator.fixedDate(template).takeIf { "{" in template }
    val canSave: Boolean get() = template.isNotBlank() && sender.isNotBlank() && issues.isEmpty()

    val defaultName: String get() = when (direction) {
        Direction.OUT -> "Money out"
        Direction.IN -> "Money in"
        Direction.IGNORE -> "Ignore"
    }

    fun toRule(priority: Int) = SmsRule(
        id = id,
        name = name.trim().ifEmpty { defaultName },
        sender = sender.trim(),
        template = template.trim(),
        direction = direction,
        askTransfer = askTransfer && capturesMoney,
        defaultCategoryId = defaultCategoryId.takeIf { capturesMoney },
        autoConfirm = autoConfirm && capturesMoney,
        priority = priority,
        isEnabled = isEnabled,
        packId = packId,
    )

    fun withMarks(marks: List<TeachHelper.Mark>) = copy(marks = marks, selection = null, template = TeachHelper.buildTemplate(text, marks))
}

data class EditorState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val draft: RuleDraft = RuleDraft(),
    val senders: List<String> = emptyList(),
    val showErrors: Boolean = false,
    val testing: Boolean = false,
    val report: DraftReport? = null,
    val saving: Boolean = false,
    val after: AfterSave? = null,
    val confirmDelete: Boolean = false,
    val confirmedCount: Int = 0,
    val askedDate: Boolean = false,
    val done: Boolean = false,
)

@HiltViewModel
class RuleEditorViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val rules: RuleRepo,
    private val accounts: AccountRepo,
    private val unmatched: UnmatchedSmsRepo,
    private val past: PastSms,
    private val pipeline: SmsPipeline,
    categories: CategoryRepo,
    private val transactions: TransactionRepo,
) : ViewModel() {

    private val _state = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = _state.asStateFlow()

    val categories: StateFlow<List<Category>> = categories.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        val ruleId = saved.get<Long>(RULE_ID_ARG)?.takeIf { it > 0 }
        val unmatchedId = saved.get<Long>(UNMATCHED_ID_ARG)?.takeIf { it > 0 }
        val sample = saved.get<String>(SAMPLE_ARG).orEmpty()
        val sender = saved.get<String>(SENDER_ARG).orEmpty()
        viewModelScope.launch { load(ruleId, unmatchedId, sample, sender) }
    }

    private suspend fun load(ruleId: Long?, unmatchedId: Long?, sample: String, sender: String) {
        val senders = accounts.observeActive().first().mapNotNull { it.sender }.distinctBy { it.uppercase() }
        val rule = ruleId?.let { rules.get(it) }
        val draft = when {
            rule != null -> RuleDraft(
                id = rule.id, name = rule.name, sender = rule.sender, mode = EditorMode.TEMPLATE,
                template = rule.template, direction = rule.direction, askTransfer = rule.askTransfer,
                defaultCategoryId = rule.defaultCategoryId, autoConfirm = rule.autoConfirm,
                isEnabled = rule.isEnabled, priority = rule.priority, packId = rule.packId,
            )
            else -> {
                val row = unmatchedId?.let { unmatched.get(it) }
                val body = row?.body ?: sample
                RuleDraft(sender = row?.sender ?: sender.ifBlank { senders.firstOrNull().orEmpty() }, sample = body)
                    .let { it.copy(template = it.text) }
            }
        }
        val allSenders = (senders + listOfNotNull(draft.sender.takeIf { it.isNotBlank() })).distinctBy { it.uppercase() }
        val confirmed = rule?.let { transactions.confirmedFromRule(it.id) } ?: 0
        _state.update { it.copy(loading = false, isNew = rule == null, draft = draft, senders = allSenders, confirmedCount = confirmed) }
    }

    private fun edit(block: (RuleDraft) -> RuleDraft) = _state.update { it.copy(draft = block(it.draft), report = null, askedDate = false) }

    fun setMode(mode: EditorMode) = edit { it.copy(mode = mode, selection = null) }

    // in teach mode a new sample starts the highlights over since the old ranges point into different text
    fun onSample(text: String) = edit {
        if (it.mode == EditorMode.TEMPLATE) it.copy(sample = text)
        else it.copy(sample = text, marks = emptyList(), selection = null).let { d -> d.copy(template = d.text) }
    }

    fun onTemplate(text: String) = edit { it.copy(template = text) }

    fun onName(text: String) = edit { it.copy(name = text) }

    fun onSender(sender: String) = edit { it.copy(sender = sender) }

    fun onDirection(direction: Direction) = edit {
        val keep = it.defaultCategoryId.takeIf { _ -> direction == it.direction }
        it.copy(direction = direction, defaultCategoryId = keep, autoConfirm = it.autoConfirm && keep != null)
    }

    fun onAskTransfer(on: Boolean) = edit { it.copy(askTransfer = on) }

    fun onAutoConfirm(on: Boolean) = edit { it.copy(autoConfirm = on) }

    fun onCategory(id: Long?) = edit { it.copy(defaultCategoryId = id, autoConfirm = it.autoConfirm && id != null) }

    fun onEnabled(on: Boolean) = edit { it.copy(isEnabled = on) }

    fun tapAt(offset: Int) = edit { d ->
        val mark = d.marks.firstOrNull { offset in it.range }
        val suggestion = d.suggestions.firstOrNull { offset in it }
        val word = TeachHelper.wordAt(d.text, offset)
        val current = d.selection
        when {
            current != null && offset in current -> d.copy(selection = null)
            mark != null -> d.copy(selection = mark.range)
            current != null && word != null -> d.copy(selection = TeachHelper.span(current, suggestion ?: word))
            else -> d.copy(selection = suggestion ?: word)
        }
    }

    fun assign(token: String) = edit { d ->
        val range = d.selection ?: return@edit d
        d.withMarks(TeachHelper.place(d.marks, TeachHelper.Mark(range, token)))
    }

    fun clearSelection() = edit { d ->
        val range = d.selection ?: return@edit d
        d.withMarks(d.marks.filter { it.range.last < range.first || it.range.first > range.last })
    }

    fun test() {
        val draft = _state.value.draft
        if (draft.template.isBlank() || draft.sender.isBlank()) return
        if (RuleValidator.Issue.InvalidPattern in draft.issues) return
        _state.update { it.copy(testing = true) }
        viewModelScope.launch {
            val messages = past.load(listOf(draft.sender))
            val report = RuleTester.testDraft(draft.toRule(draft.priority ?: 0), rules.forSender(draft.sender), messages)
            _state.update { it.copy(testing = false, report = report) }
        }
    }

    fun save() {
        if (_state.value.saving) return
        val draft = _state.value.draft
        if (!draft.canSave) {
            _state.update { it.copy(showErrors = true) }
            return
        }
        // the message that is being taught still fits, so nobody would notice until the next one does not
        if (draft.fixedDate != null && !_state.value.askedDate) {
            _state.update { it.copy(askedDate = true) }
            return
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            // a new rule goes last for its sender so packs and earlier rules keep winning
            val priority = draft.priority ?: ((rules.forSender(draft.sender).maxOfOrNull { it.priority } ?: 0) + 10)
            rules.save(draft.toRule(priority))
            val waiting = past.unmatchedCount(draft.sender)
            _state.update {
                if (waiting > 0 && draft.isEnabled) it.copy(after = AfterSave.OfferReprocess(draft.sender, waiting)) else it.copy(done = true)
            }
        }
    }

    fun reprocess() {
        val offer = _state.value.after as? AfterSave.OfferReprocess ?: return
        _state.update { it.copy(after = AfterSave.Working) }
        viewModelScope.launch {
            val recorded = pipeline.reprocess(offer.sender)
            _state.update { it.copy(after = AfterSave.Reprocessed(recorded, offer.waiting)) }
        }
    }

    fun finish() = _state.update { it.copy(after = null, done = true) }

    fun askDelete() = _state.update { it.copy(confirmDelete = true) }

    fun cancelDelete() = _state.update { it.copy(confirmDelete = false) }

    fun delete() {
        val id = _state.value.draft.id
        if (id == 0L) return
        viewModelScope.launch {
            rules.delete(id)
            _state.update { it.copy(confirmDelete = false, done = true) }
        }
    }

    // an archived category is only listed while this rule still has it
    fun categoriesFor(draft: RuleDraft, all: List<Category>): List<Category> {
        val kind = when (draft.direction) {
            Direction.OUT -> CategoryKind.EXPENSE
            Direction.IN -> CategoryKind.INCOME
            Direction.IGNORE -> return emptyList()
        }
        return all.filter { it.kind == kind && (!it.isArchived || it.id == draft.defaultCategoryId) }
    }

    companion object {
        const val RULE_ID_ARG = "ruleId"
        const val UNMATCHED_ID_ARG = "unmatchedId"
        const val SAMPLE_ARG = "sample"
        const val SENDER_ARG = "sender"
    }
}
