package com.balanz.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.Balanz

data class ChartSlice(val color: Color, val value: Float)

// a small gap between slices keeps neighbouring colours apart without a border
@Composable
fun DonutChart(slices: List<ChartSlice>, modifier: Modifier = Modifier, thickness: Dp = 18.dp, description: String = "") {
    val track = Balanz.colors.surfaceMuted
    Canvas(modifier.semantics { contentDescription = description }) {
        val stroke = thickness.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.minDimension - stroke, size.minDimension - stroke)
        val topLeft = Offset(inset + (size.width - size.minDimension) / 2, inset + (size.height - size.minDimension) / 2)
        val total = slices.sumOf { it.value.toDouble() }.toFloat()
        if (total <= 0f) {
            drawArc(track, 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
            return@Canvas
        }
        val visible = slices.filter { it.value > 0f }
        val gap = if (visible.size > 1) 2f else 0f
        var start = -90f
        visible.forEach { slice ->
            val sweep = slice.value / total * 360f
            drawArc(slice.color, start + gap / 2, (sweep - gap).coerceAtLeast(0.5f), useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
            start += sweep
        }
    }
}

@Composable
fun ColumnChart(
    values: List<Float>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    highlight: Int = values.lastIndex,
    height: Dp = 120.dp,
    description: String = "",
) {
    val active = Balanz.colors.primary
    val idle = Balanz.colors.barFill
    Column(modifier.semantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            if (values.isEmpty()) return@Canvas
            val max = values.max().takeIf { it > 0f } ?: 1f
            val slot = size.width / values.size
            val barWidth = slot * 0.56f
            val radius = CornerRadius(barWidth / 4, barWidth / 4)
            values.forEachIndexed { i, v ->
                // a zero cycle still gets a sliver so the gap reads as zero and not missing data
                val h = (v / max * size.height).coerceAtLeast(3.dp.toPx())
                drawRoundRect(
                    color = if (i == highlight) active else idle,
                    topLeft = Offset(i * slot + (slot - barWidth) / 2, size.height - h),
                    size = Size(barWidth, h),
                    cornerRadius = radius,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { i, label ->
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (i == highlight) Balanz.colors.ink else Balanz.colors.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
