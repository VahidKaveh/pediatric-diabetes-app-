package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** test35: logged glucose/injection cancels its alarm on every phone.
 *  Synthetic data only. Tehran = UTC+03:30. */
class Test35AlarmCancelTest {

    private fun ms(isoUtc: String): Long =
        java.time.Instant.parse(isoUtc).toEpochMilli()

    // Slot 13:06 Tehran; reading logged 12:30 Tehran (36 min early).
    private val slot1306 = ms("2026-01-05T09:36:00Z")
    private val alarms = AlarmSettings(
        beforeLunch = AlarmSlot(true, "13:06"),
    )

    private fun glucose(atMs: Long, label: String) = LogEntry(
        id = "g$atMs", kind = EntryKind.GLUCOSE, status = "done",
        occurredAtMs = atMs, glucose = 140.0, label = label,
    )

    @Test fun preLunchGlucoseLoggedEarlyCancelsDueAndUpcoming() {
        val entries = listOf(glucose(ms("2026-01-05T09:00:00Z"), "قبل ناهار"))
        val due = dueAlarms(slot1306, alarms, "11:00", 120, entries)
        assertFalse(due.any { it.id == "beforeLunch" })
        val up = upcomingAlarms(slot1306 - 60000, alarms, "11:00", 120, entries)
        val lunch = up.firstOrNull { "beforeLunch" in it.id.split("+") }
        assertTrue(lunch == null || lunch.atMs > slot1306 + 3600000)
    }

    @Test fun preLunchGlucoseGenericLabelCancels() {
        val entries = listOf(glucose(ms("2026-01-05T09:15:00Z"), "قبل غذا"))
        val due = dueAlarms(slot1306, alarms, "11:00", 120, entries)
        assertFalse(due.any { it.id == "beforeLunch" })
    }

    @Test fun lunchMealInjectedCancelsPreLunchAlarm() {
        val entries = listOf(
            LogEntry(
                id = "m1", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = ms("2026-01-05T09:10:00Z"),
                meal = MealKey.LUNCH, glucose = 150.0,
                foodUnits = 3.0, actualUnits = 5.0,
            ),
        )
        val due = dueAlarms(slot1306, alarms, "11:00", 120, entries)
        assertFalse(due.any { it.id == "beforeLunch" })
        val up = upcomingAlarms(slot1306 - 60000, alarms, "11:00", 120, entries)
        assertFalse(up.any {
            "beforeLunch" in it.id.split("+") && it.atMs <= slot1306
        })
    }

    @Test fun noReadingStillAlarms() {
        val due = dueAlarms(slot1306, alarms, "11:00", 120, emptyList())
        assertTrue(due.any { it.id == "beforeLunch" })
    }

    @Test fun basalDoneCancelsBasalDue() {
        val entries = listOf(
            LogEntry(
                id = "b1", kind = EntryKind.BASAL, status = "done",
                occurredAtMs = ms("2026-01-05T07:30:00Z"), // 11:00 Tehran
                basalUnits = 22.0,
            ),
        )
        val due = dueAlarms(
            ms("2026-01-05T07:40:00Z"), alarms, "11:00", 120, entries)
        assertFalse(due.any { it.id == "basal" })
    }

    @Test fun confirmedInjectionHasNoConfirmAlarm() {
        val entries = listOf(
            LogEntry(
                id = "m2", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = ms("2026-01-05T09:10:00Z"),
                meal = MealKey.LUNCH, glucose = 150.0,
                foodUnits = 3.0, actualUnits = 5.0,
            ),
        )
        val up = upcomingAlarms(slot1306, alarms, "11:00", 120, entries)
        assertFalse(up.any { it.kind == "confirmInsulin" })
    }
}
