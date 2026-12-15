package com.balanz.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.balanz.core.designsystem.theme.Balanz

@Composable
fun GlowBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = Balanz.colors
    Box(
        modifier
            .fillMaxSize()
            .background(c.background)
            .drawBehind {
                val glowHeight = size.height * 0.32f
                drawRect(
                    Brush.verticalGradient(
                        0f to c.gradientTop,
                        0.55f to c.gradientTopEnd,
                        1f to c.background,
                        endY = glowHeight,
                    ),
                )
                drawCircle(
                    Brush.radialGradient(
                        listOf(c.auroraLilac.copy(alpha = 0.9f), Color.Transparent),
                        center = Offset(size.width * 0.78f, 0f),
                        radius = size.width * 0.6f,
                    ),
                    radius = size.width * 0.6f,
                    center = Offset(size.width * 0.78f, 0f),
                )
            },
        content = content,
    )
}

@Composable
fun AuroraBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = Balanz.colors
    Box(
        modifier
            .fillMaxSize()
            .background(Color.White)
            .drawBehind {
                fun blob(color: Color, x: Float, y: Float, r: Float) {
                    val center = Offset(size.width * x, size.height * y)
                    drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, size.width * r), size.width * r, center)
                }
                blob(c.gradientTop, 0.2f, 0.0f, 0.9f)
                blob(c.auroraCyan.copy(alpha = 0.85f), 0.55f, 0.52f, 0.62f)
                blob(c.auroraLilac, 0.1f, 0.7f, 0.7f)
                blob(c.auroraBlue.copy(alpha = 0.9f), 0.75f, 0.98f, 0.85f)
                blob(c.primaryLight.copy(alpha = 0.55f), 0.2f, 1.0f, 0.6f)
            },
        content = content,
    )
}
