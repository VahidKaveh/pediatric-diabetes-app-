package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** test39: fresh glucose shortly before bedtime slot, any label,
 *  must not re-prompt bedtime glucose. Synthetic data only.
 *  Tehran = UTC+03:30. */
class Test39BedtimeFreshTest {

    private fun ms(isoUtc: String): Long =
        java.time.Instant.parse(isoUtc).toEpochMilli()

    private val alarms = AlarmSettings(
        bedtime = AlarmSlot(true, "23:30"),
        night = AlarmSlot(true, "03:00"),
    )

    private fun glucose(atMs: Long, label: String, value: Double = 245.0) =
        LogEntry(
            id = "g$atMs", kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = atMs, glucose = value, label = label,
        )

    @Test fun tonightCaseNoBedtimeDueOrCard() {
        // 245 at 22:47 Tehran, labelled two-hour post-dinner.
        val entries = listOf(
            glucose(ms("2026-12-29T19:17:00Z"), "دو ساعت بعد غذا"),
        )
        val now = ms("2026-12-29T20:11:00Z") // 23:41 Tehran
        val due = dueAlarms(now, alarms, "11:00", 120, entries)
        assertFalse(due.any { it.id == "bedtime" })
        val step = decideNextStep(
            NextStepInput(
                nowMs = now, entries = entries, basalTime = "11:00",
                bedtimeTime = "23:30", twoHourMinutes = 120,
                nightCheckEnabled = true,
            ),
        )
        assertFalse(DueKind.BEDTIME in step.due)
        assertTrue(
            staleBedtimePromptSatisfied(
                entries, now, 23 * 60 + 30,
                "قبل خواب قند را بگیر و ثبت کن.",
            ),
        )
    }

    @Test fun upcomingBedtimeMovesToTomorrow() {
        val entries = listOf(
            glucose(ms("2026-12-29T19:17:00Z"), "دو ساعت بعد غذا"),
        )
        val now = ms("2026-12-29T19:30:00Z") // 23:00 Tehran
        val up = upcomingAlarms(now, alarms, "11:00", 120, entries)
        assertFalse(up.any {
            "bedtime" in it.id.split("+") &&
                it.atMs <= ms("2026-12-29T20:00:00Z")
        })
    }

    @Test fun oldReadingDoesNotClearBedtime() {
        // 21:00 Tehran: 150 min before slot.
        val entries = listOf(
            glucose(ms("2026-12-29T17:30:00Z"), "دو ساعت بعد غذا"),
        )
        val now = ms("2026-12-29T20:11:00Z")
        val due = dueAlarms(now, alarms, "11:00", 120, entries)
        assertTrue(due.any { it.id == "bedtime" })
    }

    @Test fun boundarySixtyMinutesClearsSixtyOneDoesNot() {
        val slot = ms("2026-12-29T20:00:00Z")
        assertTrue(
            bedtimeSlotSatisfiedByFreshReading(
                listOf(glucose(slot - 60 * 60000, "دیگر")),
                slot, slot,
            ),
        )
        assertFalse(
            bedtimeSlotSatisfiedByFreshReading(
                listOf(glucose(slot - 61 * 60000, "دیگر")),
                slot, slot,
            ),
        )
    }

    @Test fun mealAttachedReadingClears() {
        val entries = listOf(
            LogEntry(
                id = "m1", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = ms("2026-12-29T19:27:00Z"),
                meal = MealKey.SNACK, glucose = 245.0,
                glucoseMeasuredAtMs = ms("2026-12-29T19:17:00Z"),
                foodUnits = 3.0, actualUnits = 6.0,
            ),
        )
        val now = ms("2026-12-29T20:11:00Z")
        val due = dueAlarms(now, alarms, "11:00", 120, entries)
        assertFalse(due.any { it.id == "bedtime" })
    }

    @Test fun nightCheckStillUpcoming() {
        val entries = listOf(
            glucose(ms("2026-12-29T19:17:00Z"), "دو ساعت بعد غذا"),
        )
        val now = ms("2026-12-29T20:11:00Z")
        val up = upcomingAlarms(now, alarms, "11:00", 120, entries)
        assertTrue(up.any { "night" in it.id.split("+") })
    }
}
