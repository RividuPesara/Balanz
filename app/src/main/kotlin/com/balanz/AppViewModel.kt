package com.balanz

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.SettingsRepo
import com.balanz.core.database.DatabaseOpener
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface AppState {
    data object Loading : AppState
    data class Recovery(val error: Throwable) : AppState
    data object Onboarding : AppState
    data object Main : AppState
}

@HiltViewModel
class AppViewModel @Inject constructor(opener: DatabaseOpener, settings: SettingsRepo) : ViewModel() {
    val state: StateFlow<AppState> = combine(opener.state, settings.settings) { db, s ->
        when (db) {
            DatabaseOpener.State.Opening -> AppState.Loading
            is DatabaseOpener.State.Failed -> AppState.Recovery(db.error)
            DatabaseOpener.State.Ready -> if (s.onboardingDone) AppState.Main else AppState.Onboarding
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AppState.Loading)
}
