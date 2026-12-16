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

val InterTight = FontFamily(interTight(400), interTight(500), interTight(600), interTight(700))

private fun style(size: Int, line: Int, weight: Int = 400, tracking: TextUnit = (-0.01).em) = TextStyle(
    fontFamily = InterTight,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = FontWeight(weight),
    letterSpacing = tracking,
)

// bold carries headings and key numbers while body text stays regular and a step smaller
private val typography = Typography(
    displayLarge = style(44, 48, 700, (-0.04).em),
    displayMedium = style(38, 42, 700, (-0.04).em),
    displaySmall = style(32, 38, 700, (-0.03).em),
    headlineLarge = style(28, 34, 700, (-0.03).em),
    headlineMedium = style(24, 30, 700, (-0.02).em),
    headlineSmall = style(21, 27, 700, (-0.02).em),
    titleLarge = style(19, 25, 700, (-0.01).em),
    titleMedium = style(16, 21, 700),
    titleSmall = style(15, 20, 600),
    bodyLarge = style(16, 22),
    bodyMedium = style(14, 20),
    bodySmall = style(12, 16, tracking = 0.em),
    labelLarge = style(15, 19, 600),
    labelMedium = style(13, 17, 600, 0.em),
    labelSmall = style(11, 14, 600, 0.em),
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
