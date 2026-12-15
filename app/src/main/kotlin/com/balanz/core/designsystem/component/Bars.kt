package com.balanz.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.Balanz

data class NavItem(val route: String, val label: String, val icon: ImageVector)

// dark floating pill where only the active tab shows its label
@Composable
fun FloatingNavBar(items: List<NavItem>, selectedRoute: String?, onSelect: (NavItem) -> Unit, modifier: Modifier = Modifier) {
    Surface(shape = CircleShape, color = Balanz.colors.ink, shadowElevation = 12.dp, modifier = modifier) {
        Row(
            Modifier.padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val active = item.route == selectedRoute
                val bg by animateColorAsState(if (active) Balanz.colors.primary else Color.Transparent, label = "nav")
                Surface(onClick = { onSelect(item) }, shape = CircleShape, color = bg) {
                    Row(
                        Modifier.height(48.dp).padding(horizontal = if (active) 18.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(item.icon, item.label, tint = if (active) Color.White else Balanz.colors.onDarkMuted, modifier = Modifier.size(22.dp))
                        AnimatedVisibility(active, enter = expandHorizontally(), exit = shrinkHorizontally()) {
                            Row {
                                Spacer(Modifier.width(8.dp))
                                Text(item.label, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BalanzTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        if (onBack != null) {
            CircleIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, Modifier.align(Alignment.CenterStart))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = Balanz.colors.ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 56.dp),
        )
        Box(Modifier.align(Alignment.CenterEnd)) { actions() }
    }
}
