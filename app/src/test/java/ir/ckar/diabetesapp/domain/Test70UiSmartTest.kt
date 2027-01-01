package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.ui.sanitizeNumberInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/* test70 (U54-05, S54-04, S54-18): synthetic data only. */
class Test70UiSmartTest {

    @Test fun trailingDotIsTransientNotSevenHundred() {
        // «70.» stays as typed; the next 0 makes «70.0» -> 70.
        assertEquals("70.", sanitizeNumberInput("70.", false))
        assertEquals("70", sanitizeNumberInput("70.0", false))
        assertEquals("70.", sanitizeNumberInput("۷۰٫", false))
        assertEquals("70.0", sanitizeNumberInput("70.0", true))
    }

    private fun atTehran(date: LocalDate, hour: Int, minute: Int): Long =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute))
            .atZone(TEHRAN_ZONE).toInstant().toEpochMilli()

    @Test fun routineSmallMoveHeldUntilRepeatedNextDay() {
        val monday = LocalDate.of(2026, 12, 28)
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
        // Lunch eaten 13:00 on 7 prior weekdays -> check target
        // 12:45; manager 12:30; previously applied 12:37, so the
        // remaining move is 8 min (inside the stable deadband).
        val dates = mutableListOf<LocalDate>()
        var d = monday.minusDays(1)
        while (dates.size < 7) {
            if (d.dayOfWeek != DayOfWeek.THURSDAY &&
                d.dayOfWeek != DayOfWeek.FRIDAY
            ) dates += d
            d = d.minusDays(1)
        }
        val entries = dates.mapIndexed { i, date ->
            LogEntry(
                id = "lunch-$i", kind = EntryKind.MEAL,
                status = "injected",
                occurredAtMs = atTehran(date, 13, 0),
                meal = MealKey.LUNCH, glucose = 120.0, foodUnits = 3.0,
            )
        }
        val alarms = AlarmSettings(beforeLunch = AlarmSlot(true, "12:30"))
        val start = RoutineSettings(
            enabled = true,
            lastAppliedMinutes = mapOf("beforeLunch:weekday" to 757),
            lastAppliedDayKey = "2026-12-27",
        )
        val day1 = computeRoutineSchedule(
            nowMs = atTehran(monday, 8, 0), entries = entries,
            alarms = alarms, basalTime = "11:00",
            routineSettings = start,
        )
        val plan1 = day1.plans.getValue(RoutineEvent.LUNCH)
        assertEquals("12:45", plan1.targetTime)
        // Held: one small move alone never shifts the alarm.
        assertEquals("12:37", plan1.appliedTime)
        val day2 = computeRoutineSchedule(
            nowMs = atTehran(monday.plusDays(1), 8, 0),
            entries = entries, alarms = alarms, basalTime = "11:00",
            routineSettings = day1.updatedSettings,
        )
        // Same-direction target repeated: now it moves.
        assertEquals(
            "12:45",
            day2.plans.getValue(RoutineEvent.LUNCH).appliedTime,
        )
    }

    private fun rapid(id: String, atMs: Long) = LogEntry(
        id = id, kind = EntryKind.MEAL, status = "injected",
        occurredAtMs = atMs, meal = MealKey.LUNCH,
        glucose = 150.0, foodUnits = 3.0, finalUnits = 5.0,
        actualUnits = 5.0,
    )

    @Test fun spacingWarningBoundaryIncludesExactly120Minutes() {
        val day = LocalDate.of(2026, 12, 28)
        val first = atTehran(day, 12, 0)
        val at120 = todaySummary(
            listOf(rapid("a", first), rapid("b", first + 120 * 60000L)),
            nowMs = first + 130 * 60000L,
        )
        assertNotNull(at120.injectionWarningFa)
        val at119 = todaySummary(
            listOf(rapid("a", first), rapid("b", first + 119 * 60000L)),
            nowMs = first + 129 * 60000L,
        )
        assertNotNull(at119.injectionWarningFa)
        assertTrue(
            at119.injectionWarningFa!!.contains("انسولین‌های سریع"),
        )
    }

    @Test fun pendingWarningAsksTheQuestion() {
        val day = LocalDate.of(2026, 12, 28)
        val pending = LogEntry(
            id = "p", kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = atTehran(day, 12, 0), meal = MealKey.LUNCH,
            glucose = 150.0, foodUnits = 3.0, finalUnits = 5.0,
        )
        val summary = todaySummary(
            listOf(pending), nowMs = atTehran(day, 12, 10),
        )
        assertTrue(
            summary.injectionWarningFa!!.startsWith(
                "انسولین زده شده یا نه؟",
            ),
        )
    }
}
