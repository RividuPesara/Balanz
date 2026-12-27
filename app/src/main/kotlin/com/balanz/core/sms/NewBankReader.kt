package com.balanz.core.sms

import android.util.Log
import com.balanz.core.common.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

// runs outside the screen because the account form closes as soon as it is saved
class NewBankReader @Inject constructor(
    private val importer: SmsImporter,
    @ApplicationScope private val scope: CoroutineScope,
) {
    fun read(sender: String, stoppedAt: Long? = null) {
        if (sender.isBlank()) return
        scope.launch {
            runCatching { importer.importSender(sender.trim(), stoppedAt) }.onFailure { Log.e("NewBankReader", "could not read past messages", it) }
        }
    }
}
