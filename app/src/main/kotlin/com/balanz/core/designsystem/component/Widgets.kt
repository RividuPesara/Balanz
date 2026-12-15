package com.balanz.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.Balanz

@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    caption: String? = null,
    icon: ImageVector? = null,
    container: Color = Balanz.colors.surface,
    onClick: (() -> Unit)? = null,
    footer: @Composable (ColumnScope.() -> Unit)? = null,
) {
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(14.dp).heightIn(min = 92.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.inkSecondary, modifier = Modifier.weight(1f))
                if (icon != null) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = Balanz.colors.ink, modifier = Modifier.size(15.dp))
                    }
                }
            }
            Spacer(Modifier.weight(1f, fill = false).height(14.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.headlineMedium, color = Balanz.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (unit != null) {
                    Spacer(Modifier.width(4.dp))
                    Text(unit, style = MaterialTheme.typography.bodySmall, color = Balanz.colors.inkSecondary, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            if (caption != null) {
                Spacer(Modifier.height(2.dp))
                Text(caption, style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            footer?.invoke(this)
        }
    }
    if (onClick != null) {
        Surface(onClick = onClick, shape = CardShape, color = container, modifier = modifier, content = body)
    } else {
        Surface(shape = CardShape, color = container, modifier = modifier, content = body)
    }
}

@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        modifier.clip(CircleShape).background(color.copy(alpha = 0.12f)).padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

// thin bars like the balance chart, days before the highlight index are drawn dark and the rest stay grey
@Composable
fun BarSpark(
    values: List<Float>,
    modifier: Modifier = Modifier,
    activeUntil: Int = values.size,
    active: Color = Balanz.colors.ink,
    idle: Color = Color(0xFFE4E4E4),
) {
    Canvas(modifier.fillMaxWidth().height(72.dp)) {
        if (values.isEmpty()) return@Canvas
        val max = values.maxOrNull()?.takeIf { it > 0f } ?: 1f
        val slot = size.width / values.size
        val barWidth = (slot * 0.38f).coerceIn(1.5f, 6f)
        values.forEachIndexed { i, v ->
            val h = (size.height * (v / max)).coerceAtLeast(size.height * 0.12f)
            drawRoundRect(
                color = if (i < activeUntil && v > 0f) active else idle,
                topLeft = Offset(i * slot + (slot - barWidth) / 2, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2),
            )
        }
    }
}

@Composable
fun ProportionBar(parts: List<Pair<Color, Float>>, modifier: Modifier = Modifier) {
    val total = parts.sumOf { it.second.toDouble() }.toFloat().takeIf { it > 0f } ?: return
    Row(modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        parts.filter { it.second > 0f }.forEach { (color, value) ->
            Box(Modifier.weight(value / total).height(10.dp).background(color))
        }
    }
}
