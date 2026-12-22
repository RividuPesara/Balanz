package com.balanz

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.SettingsRepo
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.update.AppVersion
import com.balanz.core.update.BundledNotes
import com.balanz.core.update.ReleaseNotes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AppState {
    data object Loading : AppState
    data class Recovery(val error: Throwable) : AppState
    data object Onboarding : AppState
    data object Main : AppState
}

@HiltViewModel
class AppViewModel @Inject constructor(opener: DatabaseOpener, private val settings: SettingsRepo, private val version: AppVersion, bundled: BundledNotes) : ViewModel() {
    val state: StateFlow<AppState> = combine(opener.state, settings.settings) { db, s ->
        when (db) {
            DatabaseOpener.State.Opening -> AppState.Loading
            is DatabaseOpener.State.Failed -> AppState.Recovery(db.error)
            DatabaseOpener.State.Ready -> if (s.onboardingDone) AppState.Main else AppState.Onboarding
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AppState.Loading)

    val news: StateFlow<ReleaseNotes?> = settings.settings
        .map { s -> bundled.notes.takeIf { it.showAfterUpdate(version.name, s.onboardingDone, s.seenVersion) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        // someone new has nothing to compare with, so only a later update shows what changed
        viewModelScope.launch { if (!settings.current().onboardingDone) settings.setSeenVersion(version.name) }
    }

    fun newsSeen() {
        viewModelScope.launch { settings.setSeenVersion(version.name) }
    }
}
