package com.balanz.core.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.parseHex
import com.balanz.core.model.Category

@Composable
fun CategoryChip(category: Category, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false) {
    val tint = parseHex(category.colorHex)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) tint else tint.copy(alpha = 0.12f),
        modifier = modifier,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(BalanzIcons.category(category.iconKey), null, tint = if (selected) Color.White else tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(category.name, style = MaterialTheme.typography.labelLarge, color = if (selected) Color.White else Balanz.colors.ink)
        }
    }
}
