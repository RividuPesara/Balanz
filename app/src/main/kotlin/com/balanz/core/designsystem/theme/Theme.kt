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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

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
    outline = colors.divider,
    outlineVariant = colors.divider,
    error = colors.expense,
    onError = Color.White,
)

private val tight = (-0.02).em

private val typography = Typography().run {
    copy(
        displayMedium = displayMedium.copy(fontWeight = FontWeight.Normal, letterSpacing = tight),
        displaySmall = displaySmall.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Normal, letterSpacing = tight),
        headlineLarge = headlineLarge.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Normal, letterSpacing = tight),
        headlineMedium = headlineMedium.copy(fontSize = 26.sp, fontWeight = FontWeight.Normal, letterSpacing = tight),
        headlineSmall = headlineSmall.copy(fontSize = 22.sp, fontWeight = FontWeight.Normal, letterSpacing = tight),
        titleLarge = titleLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium),
        titleMedium = titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
        titleSmall = titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
        bodyLarge = bodyLarge.copy(fontSize = 15.sp),
        bodyMedium = bodyMedium.copy(fontSize = 13.sp),
        bodySmall = bodySmall.copy(fontSize = 12.sp),
        labelLarge = labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
        labelMedium = labelMedium.copy(fontSize = 12.sp),
        labelSmall = labelSmall.copy(fontSize = 11.sp),
    )
}

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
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

    val moneyLarge: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.displaySmall
}
