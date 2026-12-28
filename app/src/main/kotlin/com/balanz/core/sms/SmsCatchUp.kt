package com.balanz.core.sms

import android.util.Log
import com.balanz.core.common.ApplicationScope
import com.balanz.core.database.DatabaseOpener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import javax.inject.Inject
import javax.inject.Singleton

// opening the app reads whatever arrived while it could not listen
@Singleton
class SmsCatchUp @Inject constructor(
    private val importer: SmsImporter,
    private val opener: DatabaseOpener,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val running = Mutex()

    fun run() {
        scope.launch {
            opener.state.first { it == DatabaseOpener.State.Ready }
            if (!running.tryLock()) return@launch
            try {
                runCatching { importer.catchUp() }.onFailure { Log.e("SmsCatchUp", "could not read missed messages", it) }
            } finally {
                running.unlock()
            }
        }
    }
}
