package com.balanz.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.domain.ImportPeriod

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportPeriodPicker(selected: ImportPeriod, onSelect: (ImportPeriod) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ImportPeriod.entries.forEach { p -> SoftChip(p.label, { onSelect(p) }, selected = p == selected) }
    }
}
