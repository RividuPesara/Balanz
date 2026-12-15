package com.balanz.feature.rules

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.RuleRepo
import com.balanz.core.model.SmsRule
import com.balanz.core.rules.ImportPlan
import com.balanz.core.rules.RuleFileError
import com.balanz.core.rules.RuleFileException
import com.balanz.core.sms.RuleTransfer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RuleGroup(val sender: String, val rules: List<SmsRule>)

data class RulesState(
    val loading: Boolean = true,
    val groups: List<RuleGroup> = emptyList(),
    val categoryNames: Map<Long, String> = emptyMap(),
)

@HiltViewModel
class RulesViewModel @Inject constructor(
    private val rules: RuleRepo,
    categories: CategoryRepo,
    private val transfer: RuleTransfer,
) : ViewModel() {

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val state: StateFlow<RulesState> = combine(rules.observeAll(), categories.observeAll()) { all, cats ->
        RulesState(
            loading = false,
            groups = group(all),
            categoryNames = cats.associate { it.id to it.name },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RulesState())

    fun setEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch { rules.setEnabled(id, enabled) }
    }

    // priorities only compete within one sender so each group is renumbered on its own
    fun reorder(orderedIds: List<Long>) {
        viewModelScope.launch { rules.reorder(orderedIds) }
    }

    fun export(target: Uri) {
        viewModelScope.launch {
            _message.value = runCatching { transfer.export(target) }.fold(
                onSuccess = { n -> "Saved ${plural(n, "rule")}. Share the file with someone who uses the same bank." },
                onFailure = { "Couldn't save the file. Try another folder." },
            )
        }
    }

    fun import(source: Uri) {
        viewModelScope.launch {
            _message.value = runCatching { transfer.import(source).getOrThrow() }.fold(
                onSuccess = ::importSummary,
                onFailure = { e ->
                    when ((e as? RuleFileException)?.error) {
                        RuleFileError.TooNew -> "This file was made by a newer version of Balanz."
                        RuleFileError.TooBig -> "This file is too big to be a rules file."
                        else -> "This isn't a Balanz rules file."
                    }
                },
            )
        }
    }

    fun dismissMessage() {
        _message.value = null
    }

    companion object {
        fun importSummary(plan: ImportPlan): String = buildList {
            add(if (plan.rules.isEmpty()) "No new rules to add." else "Added ${plural(plan.rules.size, "rule")}.")
            if (plan.duplicates > 0) add("Skipped ${plural(plan.duplicates, "rule")} you already have.")
            if (plan.invalid > 0) add("Skipped ${plural(plan.invalid, "rule")} that couldn't be read.")
            if (plan.uncategorised > 0) add("${plural(plan.uncategorised, "rule")} had a category you don't have, so it was left blank.")
        }.joinToString(" ")

        private fun plural(n: Int, word: String) = "$n ${if (n == 1) word else word + "s"}"

        fun group(all: List<SmsRule>): List<RuleGroup> =
            all.groupBy { it.sender.uppercase() }
                .map { (_, list) -> RuleGroup(list.first().sender, list.sortedWith(compareBy({ it.priority }, { it.id }))) }
                .sortedBy { it.sender.uppercase() }
    }
}
