package com.balanz.core.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.RuleRepo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

// many screens list payments, so the names are handed down instead of through every view model
val LocalRuleNames = compositionLocalOf<Map<Long, String>> { emptyMap() }

@HiltViewModel
class RuleNamesViewModel @Inject constructor(rules: RuleRepo) : ViewModel() {
    val names: StateFlow<Map<Long, String>> = rules.observeAll().map { list -> list.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
}
