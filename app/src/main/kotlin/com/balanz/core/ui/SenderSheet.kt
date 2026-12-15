package com.balanz.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Account
import com.balanz.core.model.SenderCount

sealed interface SenderScan {
    data object Idle : SenderScan
    data object Loading : SenderScan
    data object NoPermission : SenderScan
    data class Found(val senders: List<SenderCount>) : SenderScan
}

@Composable
fun SenderSheet(scan: SenderScan, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Text("Senders in your inbox", style = MaterialTheme.typography.titleLarge, color = Balanz.colors.ink)
        Spacer(Modifier.height(12.dp))
        when (scan) {
            SenderScan.Loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            SenderScan.NoPermission -> Text("Allow SMS access in Settings to see the senders on this phone.", color = Balanz.colors.muted)
            is SenderScan.Found -> if (scan.senders.isEmpty()) {
                Text("No messages found.", color = Balanz.colors.muted)
            } else {
                BalanzCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                    LazyColumn(Modifier.height(420.dp)) {
                        items(scan.senders, key = { it.sender }) { s ->
                            ListRow(
                                title = s.sender,
                                trailing = { Text("${s.count}", color = Balanz.colors.muted) },
                                onClick = { onPick(s.sender) },
                            )
                        }
                    }
                }
            }
            SenderScan.Idle -> Unit
        }
    }
}

fun accountSubtitle(a: Account): String = when {
    a.sender == null -> "Manual only"
    a.accountSuffix != null -> "${a.sender}, ending ${a.accountSuffix}"
    else -> "SMS from ${a.sender}"
}
