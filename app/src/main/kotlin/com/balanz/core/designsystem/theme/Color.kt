package com.balanz.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class BalanzColors(
    val primary: Color = Color(0xFF305CFF),
    val primaryLight: Color = Color(0xFF88AFFD),
    val primaryContainer: Color = Color(0xFFECF1FF),
    val barFill: Color = Color(0xFFDDE7FF),
    val background: Color = Color(0xFFF8F9FB),
    val sheet: Color = Color(0xFFFAFCFF),
    val auroraTop: Color = Color(0xFFD4EAFE),
    val auroraCyan: Color = Color(0xFF82E4FC),
    val auroraLilac: Color = Color(0xFFEBE1F9),
    val auroraPink: Color = Color(0xFFE9D1F4),
    val auroraBlue: Color = Color(0xFFA2CCFD),
    val auroraDeep: Color = Color(0xFFA0BCEC),
    val surface: Color = Color(0xFFFFFFFF),
    val surfaceMuted: Color = Color(0xFFF5F6F7),
    val ink: Color = Color(0xFF0B0B0B),
    val inkSecondary: Color = Color(0xFF3F484C),
    val muted: Color = Color(0xFF8C8C8C),
    val divider: Color = Color(0xFFF0F1F3),
    val outline: Color = Color(0xFFE6E8EC),
    val income: Color = Color(0xFF2FB87A),
    val expense: Color = Color(0xFFE5484D),
    val warning: Color = Color(0xFFF5A524),
    val tileLilac: Color = Color(0xFFE9E2F6),
    val tileMint: Color = Color(0xFFDDEBDC),
    val tilePeach: Color = Color(0xFFF4E4DD),
    val tileSky: Color = Color(0xFFDCE7F8),
    val onDark: Color = Color(0xFFFFFFFF),
    val onDarkMuted: Color = Color(0xFFA6A6A6),
)

val LocalBalanzColors = staticCompositionLocalOf { BalanzColors() }

fun parseHex(hex: String, fallback: Color = Color(0xFF78909C)): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
