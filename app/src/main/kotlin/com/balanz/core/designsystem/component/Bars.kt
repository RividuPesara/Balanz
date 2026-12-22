package com.balanz.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.Balanz

data class NavItem(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector = icon)

@Composable
fun FloatingAddButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Balanz.colors.ink,
        modifier = modifier.size(56.dp).shadow(16.dp, CircleShape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, "Add transaction", tint = Color.White, modifier = Modifier.size(26.dp))
        }
    }
}

// dark floating pill where only the active tab shows its label
@Composable
fun FloatingNavBar(items: List<NavItem>, selectedRoute: String?, onSelect: (NavItem) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = Balanz.colors.ink,
        modifier = modifier.shadow(16.dp, CircleShape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000)),
    ) {
        Row(
            Modifier.padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val active = item.route == selectedRoute
                val bg by animateColorAsState(if (active) Balanz.colors.primary else Color.Transparent, label = "nav")
                Surface(onClick = { onSelect(item) }, shape = CircleShape, color = bg) {
                    Row(
                        Modifier.height(46.dp).padding(horizontal = if (active) 18.dp else 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (active) item.selectedIcon else item.icon,
                            item.label,
                            tint = if (active) Color.White else Balanz.colors.onDarkMuted,
                            modifier = Modifier.size(20.dp),
                        )
                        AnimatedVisibility(active, enter = expandHorizontally(), exit = shrinkHorizontally()) {
                            Row {
                                Spacer(Modifier.width(8.dp))
                                Text(item.label, style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 1)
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
    Box(modifier.fillMaxWidth().height(52.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
        if (onBack != null) {
            CircleIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, Modifier.align(Alignment.CenterStart))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = Balanz.colors.ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 52.dp),
        )
        Box(Modifier.align(Alignment.CenterEnd)) { actions() }
    }
}

// archived rows stay folded away under one quiet row until asked for
@Composable
fun ArchivedRow(count: Int, showing: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).clickable(onClickLabel = if (showing) "Hide archived" else "Show archived", onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (showing) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, null, tint = Balanz.colors.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text("$count archived", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted, modifier = Modifier.weight(1f))
        Icon(if (showing) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Balanz.colors.muted)
    }
}
