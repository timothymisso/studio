package it.studio2.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color

private val Color0 = Color(0xFF05070D)

private val DarkColors = darkColorScheme(
    primary = Blue,
    onPrimary = Color0,
    primaryContainer = SurfaceHi,
    onPrimaryContainer = BlueDim,
    secondary = Cyan,
    onSecondary = Color0,
    secondaryContainer = SurfaceHi,
    onSecondaryContainer = Cyan,
    tertiary = Violet,
    onTertiary = Color0,
    background = Ink900,
    onBackground = TextHi,
    surface = Surface,
    onSurface = TextHi,
    surfaceVariant = SurfaceHi,
    onSurfaceVariant = TextMid,
    outline = Line,
    // Evita la tinta violacea di Material 3 sulle superfici elevate
    surfaceTint = Color.Transparent,
    error = Rose,
    onError = Color0,
    errorContainer = Color(0xFF3A1A1A),
    onErrorContainer = Rose,
)

private val LightColors = lightColorScheme(
    primary = StudioLightColors.primary,
    onPrimary = Color.White,
    primaryContainer = StudioLightColors.surfaceHi,
    onPrimaryContainer = StudioLightColors.primaryDim,
    secondary = StudioLightColors.cyan,
    onSecondary = Color.White,
    secondaryContainer = StudioLightColors.surfaceHi,
    onSecondaryContainer = StudioLightColors.cyan,
    tertiary = StudioLightColors.violet,
    onTertiary = Color.White,
    background = StudioLightColors.background,
    onBackground = StudioLightColors.textHi,
    surface = StudioLightColors.surface,
    onSurface = StudioLightColors.textHi,
    surfaceVariant = StudioLightColors.surfaceHi,
    onSurfaceVariant = StudioLightColors.textMid,
    outline = StudioLightColors.line,
    surfaceTint = Color.Transparent,
    error = StudioLightColors.error,
    onError = Color.White,
    errorContainer = Color(0xFFFDECEC),
    onErrorContainer = StudioLightColors.error,
)

private val StudioTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.4.sp),
)

private val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun StudioTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val studioColors = if (darkTheme) StudioDarkColors else StudioLightColors
    val colorScheme = if (darkTheme) DarkColors else LightColors
    CompositionLocalProvider(LocalStudioColors provides studioColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = StudioTypography,
            shapes = StudioShapes,
            content = content,
        )
    }
}
