package com.balanz.feature.settings.update

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.update.ApkInstaller
import com.balanz.core.update.AppVersion
import com.balanz.core.update.BundledNotes
import com.balanz.core.update.Release
import com.balanz.core.update.ReleaseNotes
import com.balanz.core.update.UpdateApi
import com.balanz.core.update.UpdateException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val version: String, val progress: Float) : UpdateState
    data class Ready(val version: String) : UpdateState
    data class Failed(val message: String) : UpdateState
}

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val api: UpdateApi,
    private val installer: ApkInstaller,
    private val settings: SettingsRepo,
    private val clock: Clock,
    private val version: AppVersion,
    bundled: BundledNotes,
) : ViewModel() {

    val currentVersion: String = version.name
    val notes: ReleaseNotes = bundled.notes

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var job: Job? = null

    fun check() = run(UpdateState.Checking) {
        val release = api.latest()
        settings.setLastUpdateCheckAt(clock.now())
        _state.value = if (version.isOlderThan(release.version)) UpdateState.Available(release) else UpdateState.UpToDate
    }

    fun download(release: Release) = run(UpdateState.Downloading(release.version, 0f)) {
        api.download(release, installer.file) { progress ->
            // the last chunk can still report after a cancel closed the dialog
            _state.update { if (it is UpdateState.Downloading) it.copy(progress = progress) else it }
        }
        val problem = installer.problem(installer.file)
        if (problem != null) {
            installer.file.delete()
            throw UpdateException(problem)
        }
        _state.value = UpdateState.Ready(release.version)
    }

    fun installIntent(): Intent = installer.intent(installer.file)

    fun installFailed() {
        _state.value = UpdateState.Failed("Android couldn't open the installer.")
    }

    fun dismiss() {
        job?.cancel()
        _state.value = UpdateState.Idle
    }

    private fun run(start: UpdateState, block: suspend () -> Unit) {
        val previous = job
        previous?.cancel()
        _state.value = start
        job = viewModelScope.launch {
            // a cancelled download deletes its file on the way out, which must not hit the next one
            previous?.join()
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateException) {
                _state.value = UpdateState.Failed(e.message.orEmpty())
            } catch (_: IOException) {
                _state.value = UpdateState.Failed("Couldn't reach GitHub. Check your internet connection and try again.")
            }
        }
    }
}
