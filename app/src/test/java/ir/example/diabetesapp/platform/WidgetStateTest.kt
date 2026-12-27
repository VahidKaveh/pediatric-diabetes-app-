package ir.example.diabetesapp.platform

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
    }
}
