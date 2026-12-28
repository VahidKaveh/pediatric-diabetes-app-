package ir.ckar.diabetesapp.ui.theme

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import ir.ckar.diabetesapp.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Phase 9 design system: calm teal-blue brand, warm amber tertiary,
// fixed semantic glucose colors. Danger/warning are never the only
// signal: every colored state also carries a plain Persian sentence
// and an icon. Dynamic color (Android 12+) only tints surfaces and
// secondary accents; primary/error/semantic colors stay brand-fixed
// so the mother always sees the same meaning for the same color.
private val LightColors = lightColorScheme(
    primary = Color(0xFF00696D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFBFEFF0),
    onPrimaryContainer = Color(0xFF00282A),
    secondary = Color(0xFF1B7A4D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3EFDF),
    onSecondaryContainer = Color(0xFF07301D),
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE3B3),
    onTertiaryContainer = Color(0xFF3A2700),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF4F8F7),
    onBackground = Color(0xFF0F1B1C),
    surface = Color.White,
    onSurface = Color(0xFF0F1B1C),
    surfaceVariant = Color(0xFFDCE9E8),
    onSurfaceVariant = Color(0xFF33474A),
    outline = Color(0xFF55706F),
    outlineVariant = Color(0xFFB9CFCE),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEDF4F3),
    surfaceContainer = Color(0xFFE2EDEB),
    surfaceContainerHigh = Color(0xFFD7E6E4),
    surfaceContainerHighest = Color(0xFFCBDEDC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FD8DB),
    onPrimary = Color(0xFF00282A),
    primaryContainer = Color(0xFF004F52),
    onPrimaryContainer = Color(0xFFBFEFF0),
    secondary = Color(0xFF7FD6A8),
    onSecondary = Color(0xFF07301D),
    secondaryContainer = Color(0xFF12402A),
    onSecondaryContainer = Color(0xFFD3EFDF),
    tertiary = Color(0xFFFFC46B),
    onTertiary = Color(0xFF3A2700),
    tertiaryContainer = Color(0xFF5C3D00),
    onTertiaryContainer = Color(0xFFFFE3B3),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF5C1A16),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF0C1517),
    onBackground = Color(0xFFE2EFEF),
    surface = Color(0xFF152224),
    onSurface = Color(0xFFE2EFEF),
    surfaceVariant = Color(0xFF24383A),
    onSurfaceVariant = Color(0xFFBFD5D4),
    outline = Color(0xFF7E9A99),
    outlineVariant = Color(0xFF3A5052),
    surfaceContainerLowest = Color(0xFF081012),
    surfaceContainerLow = Color(0xFF111D1F),
    surfaceContainer = Color(0xFF18282A),
    surfaceContainerHigh = Color(0xFF1F3336),
    surfaceContainerHighest = Color(0xFF273F42),
)

/** Fixed glucose-status colors; same meaning in light and dark. */
object GlucoseColors {
    val inRange = Color(0xFF1B7A4D)
    val low = Color(0xFFB3261E)
    val high = Color(0xFFB26A00)
    val veryHigh = Color(0xFFB3261E)
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * Readable but not giant base sizes for the mother; the system font
 * scale still applies on top of these sp values, and every screen
 * scrolls with a sticky action bar, so large system fonts wrap and
 * scroll instead of trapping buttons. Glucose/dose numbers use
 * display styles so they are readable at a glance.
 */
val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_medium, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 56.sp, lineHeight = 64.sp),
    displayMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 44.sp, lineHeight = 52.sp),
    headlineLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 33.sp),
    titleLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 26.sp),
    titleSmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontFamily = Vazirmatn, fontSize = 17.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontFamily = Vazirmatn, fontSize = 15.sp, lineHeight = 23.sp),
    bodySmall = TextStyle(fontFamily = Vazirmatn, fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 23.sp),
    labelMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp),
)

/** True when the system animator scale is off (reduce motion). */
val LocalReduceMotion = compositionLocalOf { false }

@Composable
fun DiabetesTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val base = if (darkTheme) DarkColors else LightColors
    // Dynamic color tints only neutral surfaces; brand and semantic
    // colors are pinned so meaning never changes with the wallpaper.
    val colors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dynamic = if (darkTheme) dynamicDarkColorScheme(context)
        else dynamicLightColorScheme(context)
        base.copy(
            surfaceContainerLow = dynamic.surfaceContainerLow,
            surfaceContainer = dynamic.surfaceContainer,
            surfaceContainerHigh = dynamic.surfaceContainerHigh,
        )
    } else base
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalReduceMotion provides reduceMotion,
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
