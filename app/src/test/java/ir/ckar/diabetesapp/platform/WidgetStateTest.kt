package ir.ckar.diabetesapp.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetStateTest {

    private val snapshot = WidgetSnapshot(
        dateFa = "۶ دی ۱۴۰۵",
        nextStepTitleFa = "وقت میان‌وعده است",
        lastGlucoseFa = "۱۱۶ — ساعت ۱۲:۳۰",
        nextBasalFa = "امروز ساعت ۱۱:۰۰",
        syncFa = "همگام شد — ۶ دی ساعت ۱۲:۴۰",
    )

    @Test fun glucoseHiddenByDefault() {
        val line = widgetGlucoseLineFa(snapshot, WidgetConfig())
        assertEquals("آخرین قند: پنهان است", line)
        assertFalse(line.contains("۱۱۶"))
    }

    @Test fun glucoseShownOnlyWhenParentTurnsItOn() {
        val line = widgetGlucoseLineFa(
            snapshot, WidgetConfig(showLastGlucose = true),
        )
        assertEquals("آخرین قند: ۱۱۶ — ساعت ۱۲:۳۰", line)
    }

    @Test fun glucoseShownButNothingLogged() {
        val line = widgetGlucoseLineFa(
            snapshot.copy(lastGlucoseFa = null),
            WidgetConfig(showLastGlucose = true),
        )
        assertEquals("آخرین قند: هنوز ثبت نشده", line)
    }

    @Test fun defaultShortcutIsBasal() {
        assertEquals(WidgetShortcut.BASAL, WidgetConfig().shortcut)
        assertEquals("BASAL", WidgetShortcut.BASAL.destination)
    }

    @Test fun layoutChoiceBySize() {
        assertTrue(widgetUseLargeLayout(320, 180))
        assertTrue(widgetUseLargeLayout(250, 110))
        assertTrue(widgetUseLargeLayout(180, 200))
        assertFalse(widgetUseLargeLayout(180, 110))
        assertFalse(widgetUseLargeLayout(150, 150))
        // Wide but short (4x1): compact, never a clipped large layout.
        assertFalse(widgetUseLargeLayout(320, 60))
        assertFalse(widgetUseLargeLayout(250, 40))
    }

    @Test fun glucoseLineWhileFirstSnapshotLoads() {
        val line = widgetGlucoseLineFa(
            snapshot.copy(lastGlucoseFa = null),
            WidgetConfig(showLastGlucose = true),
            glucoseLoaded = false,
        )
        assertEquals("آخرین قند: در حال به‌روزرسانی", line)
    }

    @Test fun staleSnapshotHidesGlucoseValue() {
        val line = widgetGlucoseLineFa(
            snapshot, WidgetConfig(showLastGlucose = true), stale = true,
        )
        assertEquals("آخرین قند: در برنامه ببین", line)
        assertFalse(line.contains("۱۱۶"))
    }

    @Test fun stalenessRules() {
        val day = 24L * 60 * 60 * 1000
        val startToday = 100 * day
        val noon = startToday + 12L * 60 * 60 * 1000
        // Fresh today: not stale.
        assertFalse(widgetIsStale(noon - 60_000, noon, startToday))
        // Older than six hours: stale.
        assertTrue(
            widgetIsStale(noon - WIDGET_STALE_AFTER_MS - 1, noon, startToday)
        )
        // Produced before today (date/«امروز» text wrong): stale.
        assertTrue(widgetIsStale(startToday - 1, startToday + 60_000, startToday))
        // Never produced: stale.
        assertTrue(widgetIsStale(0L, noon, startToday))
    }
}
