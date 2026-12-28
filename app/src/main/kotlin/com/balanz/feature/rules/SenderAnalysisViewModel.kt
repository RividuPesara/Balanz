package com.balanz.feature.rules

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.normalize
import com.balanz.core.data.RuleRepo
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import com.balanz.core.rules.MinedType
import com.balanz.core.rules.RuleResult
import com.balanz.core.rules.RuleValidator
import com.balanz.core.rules.TemplateCompiler
import com.balanz.core.rules.TemplateMiner
import com.balanz.core.sms.NewBankReader
import com.balanz.core.sms.PastSms
import com.balanz.core.sms.SmsPipeline
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class TypeRow(
    val type: MinedType,
    val selected: Boolean,
    val direction: Direction,
    val name: String = type.name,
    val template: String = type.template,
) {
    val edited: Boolean get() = template != type.template
    val issue: RuleValidator.Issue? = if (edited) RuleValidator.validate(template, direction, type.sample).firstOrNull() else null
    // an edited draft is checked again against the messages it was mined from
    val reads: Int = if (!edited) type.count else runCatching { TemplateCompiler.compile(template) }.getOrNull()
        ?.let { c -> type.messages.count { m -> TemplateCompiler.match(template, c, normalize(m)) != null } } ?: 0
    val missingAmount: Boolean get() = direction != Direction.IGNORE && "{amount}" !in template
    val usable: Boolean get() = !missingAmount && if (edited) issue == null && reads > 0 else type.problem == null
}

data class AnalysisState(
    val loading: Boolean = true,
    val sender: String = "",
    val read: Int = 0,
    val covered: Int = 0,
    val rows: List<TypeRow> = emptyList(),
    val saving: Boolean = false,
    val result: String? = null,
) {
    // indexes point into rows so an edit always reaches the right one
    val payments: List<Int> get() = rows.indices.filter { rows[it].type.direction != Direction.IGNORE }
    val others: List<Int> get() = rows.indices.filter { rows[it].type.direction == Direction.IGNORE }
    val chosen: List<TypeRow> get() = rows.filter { it.selected && it.usable }
}

@HiltViewModel
class SenderAnalysisViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val rules: RuleRepo,
    private val past: PastSms,
    private val pipeline: SmsPipeline,
    private val reader: NewBankReader,
) : ViewModel() {

    private var sender: String = saved.get<String>(SENDER_ARG).orEmpty()

    private val _state = MutableStateFlow(AnalysisState(sender = sender))
    val state: StateFlow<AnalysisState> = _state.asStateFlow()

    init {
        if (sender.isNotEmpty()) viewModelScope.launch { analyse() }
    }

    // setup screens host this outside navigation so they hand the sender in themselves
    fun start(sender: String) {
        if (sender.isEmpty() || sender == this.sender) return
        this.sender = sender
        _state.value = AnalysisState(sender = sender)
        viewModelScope.launch { analyse() }
    }

    // only what no rule reads yet is grouped, so existing rules keep their messages
    private suspend fun analyse() {
        val messages = past.load(listOf(sender)).map { it.body }
        val engine = pipeline.buildEngine()
        // a big inbox takes a while to match, so it stays off the main thread with the mining
        val (loose, types) = withContext(Dispatchers.Default) {
            val loose = messages.filter { engine.evaluate(sender, it) is RuleResult.NoMatch }
            loose to TemplateMiner.mine(loose)
        }
        _state.update {
            it.copy(
                loading = false,
                read = messages.size,
                covered = messages.size - loose.size,
                rows = types.map { t -> TypeRow(t, t.problem == null && t.directionClear, t.direction) },
            )
        }
    }

    fun toggle(index: Int) = _state.update { s -> s.copy(rows = s.rows.mapIndexed { i, r -> if (i == index && r.usable) r.copy(selected = !r.selected) else r }) }

    fun setDirection(index: Int, direction: Direction) = _state.update { s ->
        s.copy(rows = s.rows.mapIndexed { i, r -> if (i == index) r.copy(direction = direction, selected = r.selected || !r.type.directionClear) else r })
    }

    fun rename(index: Int, name: String) = update(index) { it.copy(name = name) }

    fun editTemplate(index: Int, template: String) = update(index) { r -> r.copy(template = template).let { it.copy(selected = it.usable) } }

    fun resetTemplate(index: Int) = update(index) { it.copy(template = it.type.template, selected = it.type.problem == null && it.type.directionClear) }

    private fun update(index: Int, block: (TypeRow) -> TypeRow) = _state.update { s ->
        s.copy(rows = s.rows.mapIndexed { i, r -> if (i == index) block(r) else r })
    }

    fun create() {
        val chosen = _state.value.chosen
        // a second tap would add every rule again
        if (chosen.isEmpty() || _state.value.saving || _state.value.result != null) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            // after every existing rule so packs and hand made rules keep winning
            val start = (rules.forSender(sender).maxOfOrNull { it.priority } ?: 0) + 10
            // more fixed text first so a narrow template is tried before a broad one
            val ordered = chosen.sortedByDescending { TemplateCompiler.fixedCharCount(it.template) }
            rules.addAll(ordered.mapIndexed { i, r -> SmsRule(name = r.name.trim().ifEmpty { r.type.name }, sender = sender, template = r.template, direction = r.direction, priority = start + i) })
            val read = pipeline.reprocess(sender)
            reader.read(sender)
            _state.update {
                it.copy(
                    saving = false,
                    result = "Added ${if (chosen.size == 1) "1 rule" else "${chosen.size} rules"}." +
                        if (read > 0) " $read waiting ${if (read == 1) "message was" else "messages were"} read." else "",
                )
            }
        }
    }

    companion object {
        const val SENDER_ARG = "sender"
    }
}
