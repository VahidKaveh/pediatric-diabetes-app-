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
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F4F8),
    surfaceContainer = Color(0xFFE8EFF5),
    surfaceContainerHigh = Color(0xFFDFE9F1),
    surfaceContainerHighest = Color(0xFFD6E2EC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FC7F2),
    onPrimary = Color(0xFF06283F),
    primaryContainer = Color(0xFF0B3D63),
    onPrimaryContainer = Color(0xFFD6EAF8),
    secondary = Color(0xFF7FD6A8),
    onSecondary = Color(0xFF07301D),
    secondaryContainer = Color(0xFF12402A),
    onSecondaryContainer = Color(0xFFD3EFDF),
    // Explicit dark containers: without these Material fell back to a
    // saturated red card with pale text (real-phone screenshot).
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF5C1A16),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF0E141A),
    onBackground = Color(0xFFE6EEF4),
    surface = Color(0xFF16202A),
    onSurface = Color(0xFFE6EEF4),
    surfaceVariant = Color(0xFF24313D),
    onSurfaceVariant = Color(0xFFC2D2DE),
    outline = Color(0xFF8A9BA8),
    surfaceContainerLowest = Color(0xFF0A0F14),
    surfaceContainerLow = Color(0xFF131C25),
    surfaceContainer = Color(0xFF1A2530),
    surfaceContainerHigh = Color(0xFF212F3D),
    surfaceContainerHighest = Color(0xFF293A4A),
)

/**
 * Readable but not giant base sizes for the mother; the system font
 * scale (accessibility large text) still applies on top of these sp
 * values, and every screen scrolls with a sticky action bar, so large
 * system fonts wrap/scroll instead of trapping buttons.
 * FontFamily.Default until a licensed Persian font (e.g. Vazirmatn) is
 * bundled by the toolchain step — do not ship a font without its license.
 */
private val AppTypography = Typography(
    headlineLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 33.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 26.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 17.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 15.sp, lineHeight = 23.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 23.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp),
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
