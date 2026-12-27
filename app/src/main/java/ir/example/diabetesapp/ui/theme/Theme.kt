package ir.example.diabetesapp.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp

// Calm, high-contrast palette. Danger/warning are never the only signal:
// every colored state also carries a plain Persian sentence.
private val LightColors = lightColorScheme(
    primary = Color(0xFF0B5FA5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6EAF8),
    onPrimaryContainer = Color(0xFF06283F),
    secondary = Color(0xFF1B7A4D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3EFDF),
    onSecondaryContainer = Color(0xFF07301D),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF7F9FB),
    onBackground = Color(0xFF10181F),
    surface = Color.White,
    onSurface = Color(0xFF10181F),
    surfaceVariant = Color(0xFFE3EAF0),
    onSurfaceVariant = Color(0xFF33424F),
    outline = Color(0xFF5B6B78),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FC7F2),
    onPrimary = Color(0xFF06283F),
    primaryContainer = Color(0xFF0B3D63),
    onPrimaryContainer = Color(0xFFD6EAF8),
    secondary = Color(0xFF7FD6A8),
    onSecondary = Color(0xFF07301D),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    background = Color(0xFF0E141A),
    onBackground = Color(0xFFE6EEF4),
    surface = Color(0xFF16202A),
    onSurface = Color(0xFFE6EEF4),
    surfaceVariant = Color(0xFF24313D),
    onSurfaceVariant = Color(0xFFC2D2DE),
    outline = Color(0xFF8A9BA8),
)

/**
 * Large base sizes for the mother; system font scale still applies on top.
 * FontFamily.Default until a licensed Persian font (e.g. Vazirmatn) is
 * bundled by the toolchain step — do not ship a font without its license.
 */
private val AppTypography = Typography(
    headlineLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 44.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 38.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 34.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 30.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 20.sp, lineHeight = 30.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 18.sp, lineHeight = 27.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
)

@Composable
fun DiabetesTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AppTypography,
            content = content,
        )
    }
}
