package ir.ckar.diabetesapp.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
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

/**
 * test50 appearance choices, picked by the mother in «بیشتر ← رنگ و
 * ظاهر برنامه» WITHOUT the manager PIN. They only change how the
 * app looks on this phone: no dose, alarm or sync logic reads them,
 * and the semantic colors (error red, glucose status) never change
 * with the accent, so a warning always means the same thing.
 */
enum class ThemeMode(val wire: String, val labelFa: String) {
    SYSTEM("system", "مثل گوشی"),
    LIGHT("light", "روشن"),
    DARK("dark", "تیره"),
}

enum class AccentChoice(val wire: String, val labelFa: String) {
    TEAL("teal", "فیروزه‌ای"),
    GREEN("green", "سبز"),
    BLUE("blue", "آبی"),
    PURPLE("purple", "بنفش"),
    ROSE("rose", "صورتی"),
}

data class Appearance(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentChoice = AccentChoice.TEAL,
)

/** Unknown/corrupt stored values fall back to the safe default. */
fun themeModeFromWire(wire: String?): ThemeMode =
    ThemeMode.entries.firstOrNull { it.wire == wire } ?: ThemeMode.SYSTEM

fun accentFromWire(wire: String?): AccentChoice =
    AccentChoice.entries.firstOrNull { it.wire == wire } ?: AccentChoice.TEAL

fun resolveDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Accent swatch shown in the picker; same hue family as the scheme. */
fun accentSwatch(accent: AccentChoice): Color = when (accent) {
    AccentChoice.TEAL -> Color(0xFF00838A)
    AccentChoice.GREEN -> Color(0xFF1B7A4D)
    AccentChoice.BLUE -> Color(0xFF1D5FBF)
    AccentChoice.PURPLE -> Color(0xFF6A3FBF)
    AccentChoice.ROSE -> Color(0xFFB03A5B)
}

/**
 * Full color scheme for one accent. Only primary/secondary/
 * background tints move; error and the glucose colors stay fixed.
 * Contrast: every primary is dark enough for white text in light
 * mode and light enough for near-black text in dark mode.
 */
fun colorSchemeFor(accent: AccentChoice, dark: Boolean) =
    if (dark) darkSchemeFor(accent) else lightSchemeFor(accent)

private fun lightSchemeFor(accent: AccentChoice) = when (accent) {
    AccentChoice.TEAL -> LightColors
    AccentChoice.GREEN -> LightColors.copy(
        primary = Color(0xFF14663F), primaryContainer = Color(0xFFC9ECD6),
        onPrimaryContainer = Color(0xFF06301B),
        background = Color(0xFFF3F8F4),
        surfaceVariant = Color(0xFFDCE9DE), onSurfaceVariant = Color(0xFF33473A),
        outline = Color(0xFF55705E), outlineVariant = Color(0xFFB9CFC0),
        surfaceContainerLow = Color(0xFFEDF4EE),
        surfaceContainer = Color(0xFFE2EDE3),
        surfaceContainerHigh = Color(0xFFD7E6D8),
        surfaceContainerHighest = Color(0xFFCBDECC),
    )
    AccentChoice.BLUE -> LightColors.copy(
        primary = Color(0xFF1D5FBF), primaryContainer = Color(0xFFD3E3FC),
        onPrimaryContainer = Color(0xFF0A2A5C),
        secondary = Color(0xFF00696D), secondaryContainer = Color(0xFFBFEFF0),
        onSecondaryContainer = Color(0xFF00282A),
        background = Color(0xFFF3F6FB),
        surfaceVariant = Color(0xFFDCE5F2), onSurfaceVariant = Color(0xFF33455E),
        outline = Color(0xFF556A85), outlineVariant = Color(0xFFB9C8DD),
        surfaceContainerLow = Color(0xFFEDF1F8),
        surfaceContainer = Color(0xFFE2EAF5),
        surfaceContainerHigh = Color(0xFFD7E2F0),
        surfaceContainerHighest = Color(0xFFCBD9EC),
    )
    AccentChoice.PURPLE -> LightColors.copy(
        primary = Color(0xFF5E35B1), primaryContainer = Color(0xFFE3D9FA),
        onPrimaryContainer = Color(0xFF2A145E),
        secondary = Color(0xFF00696D), secondaryContainer = Color(0xFFBFEFF0),
        onSecondaryContainer = Color(0xFF00282A),
        background = Color(0xFFF6F4FB),
        surfaceVariant = Color(0xFFE4DEF2), onSurfaceVariant = Color(0xFF413A5E),
        outline = Color(0xFF655A85), outlineVariant = Color(0xFFC8BDDD),
        surfaceContainerLow = Color(0xFFF0EDF8),
        surfaceContainer = Color(0xFFE9E4F5),
        surfaceContainerHigh = Color(0xFFDFD7F0),
        surfaceContainerHighest = Color(0xFFD4C9EC),
    )
    AccentChoice.ROSE -> LightColors.copy(
        primary = Color(0xFFA83254), primaryContainer = Color(0xFFFADCE4),
        onPrimaryContainer = Color(0xFF5C0F28),
        secondary = Color(0xFF00696D), secondaryContainer = Color(0xFFBFEFF0),
        onSecondaryContainer = Color(0xFF00282A),
        background = Color(0xFFFBF4F6),
        surfaceVariant = Color(0xFFF2DCE2), onSurfaceVariant = Color(0xFF5E3A44),
        outline = Color(0xFF855A66), outlineVariant = Color(0xFFDDB9C2),
        surfaceContainerLow = Color(0xFFF8EDF0),
        surfaceContainer = Color(0xFFF5E2E8),
        surfaceContainerHigh = Color(0xFFF0D7DE),
        surfaceContainerHighest = Color(0xFFECCBD4),
    )
}

private fun darkSchemeFor(accent: AccentChoice) = when (accent) {
    AccentChoice.TEAL -> DarkColors
    AccentChoice.GREEN -> DarkColors.copy(
        primary = Color(0xFF7FD6A8), onPrimary = Color(0xFF06301B),
        primaryContainer = Color(0xFF12402A),
        onPrimaryContainer = Color(0xFFC9ECD6),
        background = Color(0xFF0C1710), surface = Color(0xFF15241A),
        onBackground = Color(0xFFE2F0E6), onSurface = Color(0xFFE2F0E6),
        surfaceVariant = Color(0xFF24382A), onSurfaceVariant = Color(0xFFBFD5C4),
        outline = Color(0xFF7E9A86), outlineVariant = Color(0xFF3A5040),
        surfaceContainerLowest = Color(0xFF08100B),
        surfaceContainerLow = Color(0xFF111F15),
        surfaceContainer = Color(0xFF182A1D),
        surfaceContainerHigh = Color(0xFF1F3626),
        surfaceContainerHighest = Color(0xFF27422E),
    )
    AccentChoice.BLUE -> DarkColors.copy(
        primary = Color(0xFF9CC2F5), onPrimary = Color(0xFF0A2A5C),
        primaryContainer = Color(0xFF1B4076),
        onPrimaryContainer = Color(0xFFD3E3FC),
        secondary = Color(0xFF7FD8DB), onSecondary = Color(0xFF00282A),
        secondaryContainer = Color(0xFF004F52),
        onSecondaryContainer = Color(0xFFBFEFF0),
        background = Color(0xFF0C121C), surface = Color(0xFF15202E),
        onBackground = Color(0xFFE2EAF6), onSurface = Color(0xFFE2EAF6),
        surfaceVariant = Color(0xFF24344A), onSurfaceVariant = Color(0xFFBFCFDF),
        outline = Color(0xFF7E92AA), outlineVariant = Color(0xFF3A4A5E),
        surfaceContainerLowest = Color(0xFF080D14),
        surfaceContainerLow = Color(0xFF111A26),
        surfaceContainer = Color(0xFF182636),
        surfaceContainerHigh = Color(0xFF1F3247),
        surfaceContainerHighest = Color(0xFF273F59),
    )
    AccentChoice.PURPLE -> DarkColors.copy(
        primary = Color(0xFFC4AFF5), onPrimary = Color(0xFF2A145E),
        primaryContainer = Color(0xFF402A7A),
        onPrimaryContainer = Color(0xFFE3D9FA),
        secondary = Color(0xFF7FD8DB), onSecondary = Color(0xFF00282A),
        secondaryContainer = Color(0xFF004F52),
        onSecondaryContainer = Color(0xFFBFEFF0),
        background = Color(0xFF120E1C), surface = Color(0xFF1E1830),
        onBackground = Color(0xFFECE6F8), onSurface = Color(0xFFECE6F8),
        surfaceVariant = Color(0xFF332A4A), onSurfaceVariant = Color(0xFFCFC4E4),
        outline = Color(0xFF9385B3), outlineVariant = Color(0xFF4A4066),
        surfaceContainerLowest = Color(0xFF0C0914),
        surfaceContainerLow = Color(0xFF171226),
        surfaceContainer = Color(0xFF201A36),
        surfaceContainerHigh = Color(0xFF2A2247),
        surfaceContainerHighest = Color(0xFF352B59),
    )
    AccentChoice.ROSE -> DarkColors.copy(
        primary = Color(0xFFF2A9BC), onPrimary = Color(0xFF5C0F28),
        primaryContainer = Color(0xFF7A2440),
        onPrimaryContainer = Color(0xFFFADCE4),
        secondary = Color(0xFF7FD8DB), onSecondary = Color(0xFF00282A),
        secondaryContainer = Color(0xFF004F52),
        onSecondaryContainer = Color(0xFFBFEFF0),
        background = Color(0xFF1C0E13), surface = Color(0xFF2E1820),
        onBackground = Color(0xFFF8E6EC), onSurface = Color(0xFFF8E6EC),
        surfaceVariant = Color(0xFF4A2A36), onSurfaceVariant = Color(0xFFE4C4CE),
        outline = Color(0xFFB38594), outlineVariant = Color(0xFF66404E),
        surfaceContainerLowest = Color(0xFF14090D),
        surfaceContainerLow = Color(0xFF261218),
        surfaceContainer = Color(0xFF361C26),
        surfaceContainerHigh = Color(0xFF472633),
        surfaceContainerHighest = Color(0xFF593140),
    )
}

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
fun DiabetesTheme(
    appearance: Appearance = Appearance(),
    content: @Composable () -> Unit,
) {
    val darkTheme = resolveDark(appearance.mode, isSystemInDarkTheme())
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
            ) == 0f
        }.getOrDefault(false)
    }
    // test50: the mother's own accent choice wins over wallpaper
    // dynamic color — what she picked is exactly what she sees.
    // Error/glucose semantic colors are identical in every scheme.
    val colors = colorSchemeFor(appearance.accent, darkTheme)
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
