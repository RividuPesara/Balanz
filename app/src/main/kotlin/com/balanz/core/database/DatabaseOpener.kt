package com.balanz.core.database

import com.balanz.core.common.ApplicationScope
import com.balanz.core.common.IoDispatcher
import com.balanz.core.datastore.SettingsDataStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DatabaseOpener @Inject constructor(
    private val database: dagger.Lazy<AppDatabase>,
    private val settings: SettingsDataStore,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    sealed interface State {
        data object Opening : State
        data object Ready : State
        data class Failed(val error: Throwable) : State
    }

    private val _state = MutableStateFlow<State>(State.Opening)
    val state: StateFlow<State> = _state.asStateFlow()

    // opening forces migrations to run now on io instead of on the first query from the ui
    fun open() {
        scope.launch(io) {
            _state.value = runCatching {
                database.get().openHelper.writableDatabase
                settings.setLastDbVersion(DB_VERSION)
            }.fold(onSuccess = { State.Ready }, onFailure = { State.Failed(it) })
        }
    }
}
