package com.balanz.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.CsvExporter
import com.balanz.core.data.SettingsRepo
import com.balanz.core.domain.ImportPeriod
import com.balanz.core.model.Settings
import com.balanz.core.sms.ImportResult
import com.balanz.core.sms.SmsImporter
import com.balanz.core.sms.summary
import com.balanz.core.ui.ImportState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepo,
    private val importer: SmsImporter,
    private val csv: CsvExporter,
) : ViewModel() {

    val current: StateFlow<Settings> = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())

    private val _import = MutableStateFlow<ImportState>(ImportState.Idle)
    val import: StateFlow<ImportState> = _import.asStateFlow()

    fun setRollover(on: Boolean) {
        viewModelScope.launch { settings.setRollover(on) }
    }

    fun setCycleDay(day: Int) {
        viewModelScope.launch { settings.setCycleStartDay(day) }
    }

    fun runImport(period: ImportPeriod, from: LocalDate? = null, reviewOlder: Boolean = false) {
        if (_import.value is ImportState.Running) return
        _import.value = ImportState.Running(0, 0)
        viewModelScope.launch {
            val result = importer.import(period, from, reviewOlder) { done, total -> _import.value = ImportState.Running(done, total) }
            _import.value = ImportState.Finished(result is ImportResult.Done, result.summary())
        }
    }

    fun dismissImport() {
        _import.value = ImportState.Idle
    }

    private val _exportMessage = MutableStateFlow<String?>(null)
    val exportMessage: StateFlow<String?> = _exportMessage.asStateFlow()

    fun exportCsv(target: Uri) {
        viewModelScope.launch {
            _exportMessage.value = runCatching { csv.export(target) }.fold(
                onSuccess = { n -> "Saved $n ${if (n == 1) "transaction" else "transactions"}." },
                onFailure = { "Couldn't save the file. Try another folder." },
            )
        }
    }

    fun dismissExport() {
        _exportMessage.value = null
    }
}
