package ir.ckar.diabetesapp.data

import android.content.Context
import ir.ckar.diabetesapp.ui.theme.Appearance
import ir.ckar.diabetesapp.ui.theme.accentFromWire
import ir.ckar.diabetesapp.ui.theme.themeModeFromWire

/**
 * test50: per-phone look-and-feel choice (light/dark + accent).
 * Non-sensitive, no PIN, never synced: each phone keeps its own.
 * Corrupt or unknown stored values fall back to the defaults, so a
 * bad write can never lock the mother out of a readable screen.
 */
object AppearanceStore {
    private const val PREFS = "appearance"
    private const val KEY_MODE = "theme_mode"
    private const val KEY_ACCENT = "accent"

    fun load(context: Context): Appearance {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Appearance(
            mode = themeModeFromWire(prefs.getString(KEY_MODE, null)),
            accent = accentFromWire(prefs.getString(KEY_ACCENT, null)),
        )
    }

    fun save(context: Context, appearance: Appearance) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, appearance.mode.wire)
            .putString(KEY_ACCENT, appearance.accent.wire)
            .apply()
    }
}
