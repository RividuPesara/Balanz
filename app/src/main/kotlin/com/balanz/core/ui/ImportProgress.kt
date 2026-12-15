package com.balanz.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.Balanz

sealed interface ImportState {
    data object Idle : ImportState
    data class Running(val done: Int, val total: Int) : ImportState
    data class Finished(val ok: Boolean, val summary: String) : ImportState
}

@Composable
fun ImportProgress(state: ImportState.Running, modifier: Modifier = Modifier) {
    Column(modifier) {
        if (state.total > 0) {
            LinearProgressIndicator(progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Text("${state.done} of ${state.total}", color = Balanz.colors.muted)
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}
