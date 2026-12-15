package com.balanz.feature.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.RuleRepo
import com.balanz.core.model.SmsRule
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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
) : ViewModel() {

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

    companion object {
        fun group(all: List<SmsRule>): List<RuleGroup> =
            all.groupBy { it.sender.uppercase() }
                .map { (_, list) -> RuleGroup(list.first().sender, list.sortedWith(compareBy({ it.priority }, { it.id }))) }
                .sortedBy { it.sender.uppercase() }
    }
}
