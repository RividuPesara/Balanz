package com.balanz.core.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.SheetScaffold

@Composable
fun TabPlaceholder(title: String, heading: String, body: String, icon: ImageVector, bottomPadding: Dp) {
    SheetScaffold(header = { BalanzTopBar(title) }) {
        Spacer(Modifier.height(64.dp))
        EmptyState(heading, body, icon = icon, modifier = Modifier.padding(bottom = bottomPadding))
    }
}
