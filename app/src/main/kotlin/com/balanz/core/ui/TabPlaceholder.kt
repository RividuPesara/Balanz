package com.balanz.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.GlowBackground
import com.balanz.core.designsystem.theme.Balanz

@Composable
fun TabPlaceholder(title: String, body: String, icon: ImageVector, bottomPadding: Dp) {
    GlowBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = bottomPadding)) {
            Text(title, style = MaterialTheme.typography.headlineLarge, color = Balanz.colors.ink)
            Spacer(Modifier.height(48.dp))
            EmptyState("Nothing here yet", body, icon = icon)
        }
    }
}
