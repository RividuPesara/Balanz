package com.balanz.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.BalanzColors

private fun DrawScope.blob(color: Color, x: Float, y: Float, r: Float) {
    val center = Offset(size.width * x, size.height * y)
    val radius = size.width * r
    drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, radius), radius, center)
}

private fun DrawScope.iridescentEdges(c: BalanzColors) {
    blob(c.auroraTop, 0.15f, 0f, 0.75f)
    blob(c.auroraPink.copy(alpha = 0.8f), 0.55f, -0.02f, 0.45f)
    blob(c.auroraTop, 0.95f, 0.02f, 0.6f)
    blob(c.auroraLilac.copy(alpha = 0.7f), 0.1f, 1.02f, 0.55f)
    blob(c.auroraTop.copy(alpha = 0.8f), 0.85f, 1.02f, 0.6f)
}

@Composable
fun GlowBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = Balanz.colors
    Box(
        modifier.fillMaxSize().background(c.background).drawBehind { iridescentEdges(c) }.sideInsetsPadding(),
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
                blob(c.auroraTop, 0.3f, -0.02f, 0.8f)
                blob(c.auroraPink.copy(alpha = 0.7f), 0.5f, -0.03f, 0.4f)
                blob(c.auroraLilac, 0.0f, 0.62f, 0.7f)
                blob(c.auroraCyan.copy(alpha = 0.9f), 0.55f, 0.47f, 0.55f)
                blob(c.auroraBlue, 0.75f, 0.92f, 0.9f)
                blob(c.auroraDeep.copy(alpha = 0.9f), 0.1f, 1.02f, 0.7f)
                blob(c.auroraLilac.copy(alpha = 0.8f), 0.45f, 1.05f, 0.45f)
            }
            .sideInsetsPadding(),
        content = content,
    )
}

// a pale sheet over the iridescent page like the money movement and card screens
@Composable
fun SheetScaffold(
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    GlowBackground(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(Balanz.colors.sheet.copy(alpha = 0.92f)),
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 32.dp, height = 4.dp).clip(CircleShape).background(Balanz.colors.outline))
            }
            Spacer(Modifier.height(4.dp))
            header()
            content()
        }
    }
}
