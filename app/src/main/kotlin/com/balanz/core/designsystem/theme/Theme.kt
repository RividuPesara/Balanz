package com.balanz.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.balanz.R

private val colors = BalanzColors()

private val scheme = lightColorScheme(
    primary = colors.primary,
    onPrimary = Color.White,
    primaryContainer = colors.primaryContainer,
    onPrimaryContainer = colors.primary,
    secondary = colors.ink,
    onSecondary = Color.White,
    secondaryContainer = colors.surfaceMuted,
    onSecondaryContainer = colors.ink,
    background = colors.background,
    onBackground = colors.ink,
    surface = colors.surface,
    onSurface = colors.ink,
    surfaceVariant = colors.surfaceMuted,
    onSurfaceVariant = colors.muted,
    surfaceContainerLowest = colors.surface,
    surfaceContainerLow = colors.surface,
    surfaceContainer = colors.surface,
    surfaceContainerHigh = colors.surface,
    surfaceContainerHighest = colors.surfaceMuted,
    outline = colors.outline,
    outlineVariant = colors.divider,
    error = colors.expense,
    onError = Color.White,
)

@OptIn(ExperimentalTextApi::class)
private fun interTight(weight: Int) =
    Font(R.font.inter_tight, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val InterTight = FontFamily(interTight(400), interTight(500), interTight(600))

private fun style(size: Int, line: Int, weight: Int = 400, tracking: TextUnit = (-0.01).em) = TextStyle(
    fontFamily = InterTight,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = FontWeight(weight),
    letterSpacing = tracking,
)

// the mockups set every size tight and never go bolder than medium
private val typography = Typography(
    displayLarge = style(48, 52, tracking = (-0.04).em),
    displayMedium = style(42, 46, tracking = (-0.04).em),
    displaySmall = style(34, 40, tracking = (-0.03).em),
    headlineLarge = style(32, 38, tracking = (-0.03).em),
    headlineMedium = style(26, 32, tracking = (-0.03).em),
    headlineSmall = style(22, 28, tracking = (-0.02).em),
    titleLarge = style(20, 26, 500, (-0.02).em),
    titleMedium = style(17, 22, 500),
    titleSmall = style(16, 21, 500),
    bodyLarge = style(17, 24),
    bodyMedium = style(15, 21),
    bodySmall = style(13, 18, tracking = 0.em),
    labelLarge = style(16, 20, 500),
    labelMedium = style(13, 17, 500, 0.em),
    labelSmall = style(12, 15, 500, 0.em),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// dynamic colour stays off so the mockup palette is used on every phone
@Composable
fun BalanzTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBalanzColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes, content = content)
    }
}

object Balanz {
    val colors: BalanzColors
        @Composable @ReadOnlyComposable get() = LocalBalanzColors.current
}
