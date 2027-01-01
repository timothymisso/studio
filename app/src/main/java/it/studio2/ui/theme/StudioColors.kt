package it.studio2.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Token semantici dei colori, separati dalla palette concreta.
 * Le schermate usano [LocalStudioColors] invece delle costanti dark,
 * così il tema chiaro/scuro funziona senza toccare la logica.
 */
@Immutable
data class StudioColors(
    val background: Color,
    val surfaceElevated: Color,
    val surface: Color,
    val surfaceHi: Color,
    val surfaceXl: Color,
    val textHi: Color,
    val textMid: Color,
    val textLo: Color,
    val line: Color,
    val primary: Color,
    val primaryDim: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val violet: Color,
    val cyan: Color,
    val teal: Color,
    val lime: Color,
    val orange: Color,
    val pink: Color,
    val onAccent: Color,
    val gradTop: Color,
    val gradBottom: Color,
    val alphaPrimary: Color,
)

val StudioDarkColors = StudioColors(
    background = Ink900,
    surfaceElevated = Ink800,
    surface = Surface,
    surfaceHi = SurfaceHi,
    surfaceXl = SurfaceXl,
    textHi = TextHi,
    textMid = TextMid,
    textLo = TextLo,
    line = Line,
    primary = Blue,
    primaryDim = BlueDim,
    success = Emerald,
    warning = Amber,
    error = Rose,
    violet = Violet,
    cyan = Cyan,
    teal = Teal,
    lime = Lime,
    orange = Orange,
    pink = Pink,
    onAccent = Color(0xFF05070D),
    gradTop = GradTop,
    gradBottom = GradBottom,
    alphaPrimary = AlphaToken,
)

val StudioLightColors = StudioColors(
    background = Color(0xFFF6F8FB),
    surfaceElevated = Color(0xFFEFF2F7),
    surface = Color(0xFFFFFFFF),
    surfaceHi = Color(0xFFE8EDF4),
    surfaceXl = Color(0xFFDCE4EE),
    textHi = Color(0xFF141A26),
    textMid = Color(0xFF3F4A5E),
    textLo = Color(0xFF64708A),
    line = Color(0xFFD3DBE6),
    primary = Color(0xFF3B6BDB),
    primaryDim = Color(0xFF274B9E),
    success = Color(0xFF0E9F6E),
    warning = Color(0xFFB45309),
    error = Color(0xFFDC2626),
    violet = Color(0xFF7C3AED),
    cyan = Color(0xFF0891B2),
    teal = Color(0xFF0D9488),
    lime = Color(0xFF65A30D),
    orange = Color(0xFFEA580C),
    pink = Color(0xFFDB2777),
    onAccent = Color(0xFFFFFFFF),
    gradTop = Color(0xFFE4EBF5),
    gradBottom = Color(0xFFF6F8FB),
    alphaPrimary = Color(0x1A3B6BDB),
)

val LocalStudioColors = staticCompositionLocalOf { StudioDarkColors }
