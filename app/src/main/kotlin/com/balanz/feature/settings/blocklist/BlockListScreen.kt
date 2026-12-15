package com.balanz.feature.settings.blocklist

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.SettingsRepo
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.GlowBackground
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.QuietButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.Settings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BlockListViewModel @Inject constructor(private val settings: SettingsRepo) : ViewModel() {
    val keywords: StateFlow<List<String>> = settings.settings.map { it.blockKeywords }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun add(keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        viewModelScope.launch { settings.setBlockKeywords(keywords.value + k) }
    }

    fun remove(keyword: String) {
        viewModelScope.launch { settings.setBlockKeywords(keywords.value - keyword) }
    }

    fun restoreDefaults() {
        viewModelScope.launch { settings.setBlockKeywords(Settings.DEFAULT_BLOCK_KEYWORDS) }
    }
}

@Composable
fun BlockListRoute(onBack: () -> Unit, viewModel: BlockListViewModel = hiltViewModel()) {
    val keywords by viewModel.keywords.collectAsStateWithLifecycle()
    BlockListScreen(keywords, onBack, viewModel::add, viewModel::remove, viewModel::restoreDefaults)
}

@Composable
fun BlockListScreen(
    keywords: List<String>,
    onBack: () -> Unit,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRestoreDefaults: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    GlowBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            BalanzTopBar("Block list", onBack = onBack)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text(
                    "Messages containing any of these words are dropped before any rule runs and are never stored. Words match whole, so PIN does not block SHOPPING.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.muted,
                )
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BalanzTextField(input, { input = it }, "Add a word", modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    CircleIconButton(Icons.Rounded.Add, "Add", {
                        onAdd(input)
                        input = ""
                    }, container = Balanz.colors.primary, tint = Balanz.colors.onDark)
                }
                Spacer(Modifier.height(16.dp))
                if (keywords.isEmpty()) {
                    Text(
                        "The list is empty, so OTP and PIN messages from your banks can be stored as unmatched messages.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Balanz.colors.expense,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                BalanzCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                    keywords.forEachIndexed { i, k ->
                        if (i > 0) RowDivider()
                        ListRow(k, trailing = {
                            IconButton({ onRemove(k) }) { Icon(Icons.Rounded.Close, "Remove $k", tint = Balanz.colors.muted) }
                        })
                    }
                }
                Spacer(Modifier.height(8.dp))
                QuietButton("Restore defaults", onRestoreDefaults)
            }
        }
    }
}
