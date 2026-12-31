package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.ui.Destination
import ir.ckar.diabetesapp.ui.theme.AccentChoice
import ir.ckar.diabetesapp.ui.theme.Appearance
import ir.ckar.diabetesapp.ui.theme.GlucoseColors
import ir.ckar.diabetesapp.ui.theme.ThemeMode
import ir.ckar.diabetesapp.ui.theme.accentFromWire
import ir.ckar.diabetesapp.ui.theme.accentSwatch
import ir.ckar.diabetesapp.ui.theme.colorSchemeFor
import ir.ckar.diabetesapp.ui.theme.resolveDark
import ir.ckar.diabetesapp.ui.theme.themeModeFromWire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test50 appearance: light/dark + accent, no PIN. The look may
 * change; warning meaning must not. These tests pin that contract.
 */
class Test50AppearanceTest {

    @Test
    fun themeModeResolvesAgainstSystem() {
        assertTrue(resolveDark(ThemeMode.SYSTEM, systemDark = true))
        assertFalse(resolveDark(ThemeMode.SYSTEM, systemDark = false))
        assertFalse(resolveDark(ThemeMode.LIGHT, systemDark = true))
        assertTrue(resolveDark(ThemeMode.DARK, systemDark = false))
    }

    @Test
    fun storedValuesRoundTripAndCorruptFallsBack() {
        for (mode in ThemeMode.entries) {
            assertEquals(mode, themeModeFromWire(mode.wire))
        }
        for (accent in AccentChoice.entries) {
            assertEquals(accent, accentFromWire(accent.wire))
        }
        assertEquals(ThemeMode.SYSTEM, themeModeFromWire(null))
        assertEquals(ThemeMode.SYSTEM, themeModeFromWire("garbage"))
        assertEquals(AccentChoice.TEAL, accentFromWire(null))
        assertEquals(AccentChoice.TEAL, accentFromWire(""))
        assertEquals(Appearance(), Appearance(themeModeFromWire(null), accentFromWire(null)))
    }

    @Test
    fun everyAccentHasDistinctPrimaryAndSwatch() {
        val primaries = AccentChoice.entries.map { colorSchemeFor(it, dark = false).primary }
        assertEquals(primaries.size, primaries.toSet().size)
        val swatches = AccentChoice.entries.map { accentSwatch(it) }
        assertEquals(swatches.size, swatches.toSet().size)
        for (accent in AccentChoice.entries) {
            assertNotEquals(
                colorSchemeFor(accent, dark = false).background,
                colorSchemeFor(accent, dark = true).background,
            )
        }
    }

    @Test
    fun warningColorsNeverChangeWithAccent() {
        val lightError = colorSchemeFor(AccentChoice.TEAL, dark = false).error
        val darkError = colorSchemeFor(AccentChoice.TEAL, dark = true).error
        for (accent in AccentChoice.entries) {
            assertEquals(lightError, colorSchemeFor(accent, dark = false).error)
            assertEquals(darkError, colorSchemeFor(accent, dark = true).error)
            assertEquals(
                colorSchemeFor(AccentChoice.TEAL, dark = false).errorContainer,
                colorSchemeFor(accent, dark = false).errorContainer,
            )
        }
        // Glucose status colors are fixed constants, accent-independent.
        assertNotEquals(GlucoseColors.inRange, GlucoseColors.low)
        assertNotEquals(GlucoseColors.high, GlucoseColors.inRange)
    }

    @Test
    fun appearanceDestinationExistsForOpenSettings() {
        // Reachable from «بیشتر» without the manager PIN: it is a
        // plain destination, and AppController's manager set does
        // not contain it (checked by the controller tests' flow).
        assertTrue(Destination.entries.contains(Destination.APPEARANCE))
        assertNotEquals(Destination.APPEARANCE, Destination.MANAGER_PIN)
    }
}
