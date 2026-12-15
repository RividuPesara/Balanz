package com.balanz.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.SettingsRepo
import com.balanz.core.model.Settings
import com.balanz.core.sms.ImportResult
import com.balanz.core.sms.summary
import com.balanz.core.ui.ImportState
import com.balanz.core.sms.SmsImporter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepo,
    private val importer: SmsImporter,
) : ViewModel() {

    val current: StateFlow<Settings> = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())

    private val _import = MutableStateFlow<ImportState>(ImportState.Idle)
    val import: StateFlow<ImportState> = _import.asStateFlow()

    fun setCycleDay(day: Int) {
        viewModelScope.launch { settings.setCycleStartDay(day) }
    }

    fun runImport() {
        if (_import.value is ImportState.Running) return
        _import.value = ImportState.Running(0, 0)
        viewModelScope.launch {
            val result = importer.import { done, total -> _import.value = ImportState.Running(done, total) }
            _import.value = ImportState.Finished(result is ImportResult.Done, result.summary())
        }
    }

    fun dismissImport() {
        _import.value = ImportState.Idle
    }
}
