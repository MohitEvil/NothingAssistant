package com.demon.nothingassistant.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class GlyphPalette(
    val bg: Color,
    val fg: Color,
    val dim: Color,
    val muted: Color,
    val red: Color,
    val card: Color,
    val isDark: Boolean,
    /** Hairline around cards and fields. */
    val line: Color = dim,
    /** State colours, the same everywhere: done, waiting for you, failed, thinking. */
    val ok: Color = Color(0xFF38C98B),
    val warn: Color = Color(0xFFFFBB2E),
    val bad: Color = Color(0xFFFF5577),
    val think: Color = Color(0xFF7EAFFF)
)

/** Pure-black background so AMOLED pixels stay off. */
val DarkPalette = GlyphPalette(
    bg = Color(0xFF000000),
    fg = Color(0xFFFFFFFF),
    dim = Color(0xFF3A3A3A),
    muted = Color(0xFF8C8C8C),
    red = Color(0xFFE5232B),
    card = Color(0xFF141414),
    isDark = true
)

/** Soft dark layers instead of flat black: a card sits visibly above the page. */
val GraphitePalette = GlyphPalette(
    bg = Color(0xFF0B0C10),
    fg = Color(0xFFF3F4F7),
    dim = Color(0xFF2A2E39),
    muted = Color(0xFF9095A3),
    red = Color(0xFFE5232B),
    card = Color(0xFF171920),
    isDark = true,
    line = Color(0x1FFFFFFF)
)

val LightPalette = GlyphPalette(
    bg = Color(0xFFF2F0EC),
    fg = Color(0xFF0B0B0B),
    dim = Color(0xFFCDCAC4),
    muted = Color(0xFF6F6D69),
    red = Color(0xFFD71921),
    card = Color(0xFFFFFFFF),
    isDark = false,
    ok = Color(0xFF17875A),
    warn = Color(0xFFB87700),
    bad = Color(0xFFD02A52),
    think = Color(0xFF2F6FE0)
)

/** The palette for the current theme, dark surface and accent. */
fun paletteFor(dark: Boolean, surface: Int, accent: String): GlyphPalette =
    (if (!dark) LightPalette else if (surface == 1) DarkPalette else GraphitePalette).withAccent(accent)

/** Accent colour choices for the Appearance page. */
val AccentChoices = listOf("red" to Color(0xFFE5232B), "amber" to Color(0xFFFFB000), "mint" to Color(0xFF2DD4A4), "blue" to Color(0xFF4C8DFF), "white" to Color(0xFFEDEDED), "ember" to Color(0xFFFF6A3D), "violet" to Color(0xFFA78BFA))

fun GlyphPalette.withAccent(name: String): GlyphPalette {
    val c = AccentChoices.firstOrNull { it.first == name }?.second ?: return this
    return if (name == "red") this else copy(red = c)
}
