package com.balanz.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class BalanzColors(
    val primary: Color = Color(0xFF305CFF),
    val primaryLight: Color = Color(0xFF88AFFD),
    val primaryContainer: Color = Color(0xFFE7F2FF),
    val barFill: Color = Color(0xFFDDE7FF),
    val background: Color = Color(0xFFF5F7F9),
    val gradientTop: Color = Color(0xFFD3E1FA),
    val gradientTopEnd: Color = Color(0xFFF5F3FD),
    val auroraCyan: Color = Color(0xFF93E2F9),
    val auroraLilac: Color = Color(0xFFEAE2F5),
    val auroraBlue: Color = Color(0xFF9DCEFD),
    val surface: Color = Color(0xFFFFFFFF),
    val surfaceMuted: Color = Color(0xFFF2F4F7),
    val ink: Color = Color(0xFF171717),
    val muted: Color = Color(0xFF8C8C8C),
    val divider: Color = Color(0xFFEEF0F3),
    val income: Color = Color(0xFF2FB87A),
    val expense: Color = Color(0xFFE5484D),
    val warning: Color = Color(0xFFF5A524),
    val onDark: Color = Color(0xFFFFFFFF),
    val onDarkMuted: Color = Color(0xFFB8B8B8),
)

val LocalBalanzColors = staticCompositionLocalOf { BalanzColors() }

fun parseHex(hex: String, fallback: Color = Color(0xFF78909C)): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
