package com.balanz.feature.rules

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.RuleRepo
import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule
import com.balanz.core.rules.MinedType
import com.balanz.core.rules.RuleResult
import com.balanz.core.rules.TemplateCompiler
import com.balanz.core.rules.TemplateMiner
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

data class TypeRow(val type: MinedType, val selected: Boolean, val direction: Direction) {
    val missingAmount: Boolean get() = direction != Direction.IGNORE && "{amount}" !in type.template
    val usable: Boolean get() = type.problem == null && !missingAmount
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
    val chosen: List<TypeRow> get() = rows.filter { it.selected && it.usable }
}

@HiltViewModel
class SenderAnalysisViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val rules: RuleRepo,
    private val past: PastSms,
    private val pipeline: SmsPipeline,
) : ViewModel() {

    private val sender: String = saved.get<String>(SENDER_ARG).orEmpty()

    private val _state = MutableStateFlow(AnalysisState(sender = sender))
    val state: StateFlow<AnalysisState> = _state.asStateFlow()

    init {
        viewModelScope.launch { analyse() }
    }

    // only what no rule reads yet is grouped, so existing rules keep their messages
    private suspend fun analyse() {
        val messages = past.load(listOf(sender)).map { it.body }
        val engine = pipeline.buildEngine()
        val loose = messages.filter { engine.evaluate(sender, it) is RuleResult.NoMatch }
        val types = withContext(Dispatchers.Default) { TemplateMiner.mine(loose) }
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

    fun create() {
        val chosen = _state.value.chosen
        if (chosen.isEmpty()) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            // after every existing rule so packs and hand made rules keep winning
            val start = (rules.forSender(sender).maxOfOrNull { it.priority } ?: 0) + 10
            // more fixed text first so a narrow template is tried before a broad one
            val ordered = chosen.sortedByDescending { TemplateCompiler.fixedCharCount(it.type.template) }
            rules.addAll(ordered.mapIndexed { i, r -> SmsRule(name = r.type.name, sender = sender, template = r.type.template, direction = r.direction, priority = start + i) })
            val read = pipeline.reprocess(sender)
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
