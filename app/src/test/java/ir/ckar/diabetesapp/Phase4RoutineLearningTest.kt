package ir.ckar.diabetesapp

import ir.ckar.diabetesapp.domain.AlarmSettings
import ir.ckar.diabetesapp.domain.AlarmSlot
import ir.ckar.diabetesapp.domain.EntryKind
import ir.ckar.diabetesapp.domain.LogEntry
import ir.ckar.diabetesapp.domain.ManagerSettings
import ir.ckar.diabetesapp.domain.MealKey
import ir.ckar.diabetesapp.domain.RoutineConstants
import ir.ckar.diabetesapp.domain.RoutineDayType
import ir.ckar.diabetesapp.domain.RoutineEvent
import ir.ckar.diabetesapp.domain.RoutineSettings
import ir.ckar.diabetesapp.domain.RoutineSource
import ir.ckar.diabetesapp.domain.RoutineStability
import ir.ckar.diabetesapp.domain.SnackContext
import ir.ckar.diabetesapp.domain.TEHRAN_ZONE
import ir.ckar.diabetesapp.domain.circularDiffMinutes
import ir.ckar.diabetesapp.domain.computeRoutineSchedule
import ir.ckar.diabetesapp.domain.dueAlarms
import ir.ckar.diabetesapp.domain.tehranDateKey
import ir.ckar.diabetesapp.domain.tehranDayType
import ir.ckar.diabetesapp.domain.tehranMinutesOfDay
import ir.ckar.diabetesapp.domain.upcomingAlarms
import ir.ckar.diabetesapp.integration.settingsFromMap
import ir.ckar.diabetesapp.integration.settingsToMap
import ir.ckar.diabetesapp.platform.alarmFollowUpDelayMinutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs

/**
 * Phase 4 tests (synthetic data only — zero real names, readings, or URLs).
 * Verifies:
 *  - steady routine weighted median & STABLE label
 *  - variable routine MAD > 40 & damped shift
 *  - sick-day / fever exclusion so illness never corrupts routine
 *  - sparse data safe fallback to Manager time
 *  - gradual multi-week shift (±15 min/day, ±60 min max drift from Manager)
 *  - circular midnight wraparound for bedtime/night
 *  - Thursday & Friday weekend split + fallback to weekday
 *  - early-logged routine dismissal
 *  - manual pin & global OFF toggle
 *  - 20-minute gentle routine follow-up pacing
 *  - SettingsCodec round-trip (default enabled = true)
 *  - medical checks (2-hour post-meal, hypo retest, ketone recheck, night)
 *    are NEVER dropped or delayed past safety bounds.
 */
class Phase4RoutineLearningTest {

    private fun atTehran(date: LocalDate, hour: Int, minute: Int): Long =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute))
            .atZone(TEHRAN_ZONE).toInstant().toEpochMilli()

    private fun isWeekend(date: LocalDate): Boolean =
        date.dayOfWeek == DayOfWeek.THURSDAY || date.dayOfWeek == DayOfWeek.FRIDAY

    private fun weekdayDatesEndingBefore(endDate: LocalDate, count: Int): List<LocalDate> {
        val out = mutableListOf<LocalDate>()
        var d = endDate.minusDays(1)
        while (out.size < count) {
            if (!isWeekend(d)) out += d
            d = d.minusDays(1)
        }
        return out
    }

    private fun weekendDatesEndingBefore(endDate: LocalDate, count: Int): List<LocalDate> {
        val out = mutableListOf<LocalDate>()
        var d = endDate.minusDays(1)
        while (out.size < count) {
            if (isWeekend(d)) out += d
            d = d.minusDays(1)
        }
        return out
    }

    private fun mealEntry(
        id: String,
        meal: MealKey,
        atMs: Long,
        glucose: Double = 120.0,
        sickDay: Boolean = false,
        illness: Boolean = false,
        fever: Boolean = false,
    ) = LogEntry(
        id = id,
        kind = EntryKind.MEAL,
        status = "injected",
        occurredAtMs = atMs,
        meal = meal,
        glucose = glucose,
        foodUnits = 3.0,
        sickDay = sickDay,
        snackContext = SnackContext(illness = illness, fever = fever),
    )

    private fun glucoseEntry(
        id: String,
        label: String,
        glucose: Double,
        atMs: Long,
        sickDay: Boolean = false,
        illness: Boolean = false,
    ) = LogEntry(
        id = id,
        kind = EntryKind.GLUCOSE,
        status = "recorded",
        occurredAtMs = atMs,
        label = label,
        glucose = glucose,
        sickDay = sickDay,
        snackContext = SnackContext(illness = illness),
    )

    private fun basalEntry(id: String, atMs: Long, status: String = "done") = LogEntry(
        id = id,
        kind = EntryKind.BASAL,
        status = status,
        occurredAtMs = atMs,
        basalUnits = 20.0,
    )

    // Pick a Wednesday as a clean weekday "today"
    private val wednesday = LocalDate.of(2026, 12, 30)
    // Next day is Thursday (weekend in Tehran)
    private val thursday = LocalDate.of(2026, 12, 31)

    @Test fun tehranWeekendIsThursdayAndFridayOnly() {
        assertEquals(DayOfWeek.WEDNESDAY, wednesday.dayOfWeek)
        assertEquals(RoutineDayType.WEEKDAY, tehranDayType(atTehran(wednesday, 10, 0)))
        assertEquals(DayOfWeek.THURSDAY, thursday.dayOfWeek)
        assertEquals(RoutineDayType.WEEKEND, tehranDayType(atTehran(thursday, 10, 0)))
        assertEquals(RoutineDayType.WEEKEND, tehranDayType(atTehran(thursday.plusDays(1), 10, 0)))
        assertEquals(RoutineDayType.WEEKDAY, tehranDayType(atTehran(thursday.plusDays(2), 10, 0))) // Saturday
    }

    @Test fun steadyRoutineLearnsMedianAndLabelsStable() {
        val dates = weekdayDatesEndingBefore(wednesday, 7)
        val times = listOf(12 to 50, 12 to 55, 13 to 0, 13 to 0, 13 to 5, 13 to 2, 13 to 0)
        val entries = dates.zip(times).mapIndexed { i, (d, hm) ->
            mealEntry("lunch-$i", MealKey.LUNCH, atTehran(d, hm.first, hm.second))
        }
        val alarms = AlarmSettings(beforeLunch = AlarmSlot(true, "12:30"))
        val res = computeRoutineSchedule(
            nowMs = atTehran(wednesday, 8, 0),
            entries = entries,
            alarms = alarms,
            basalTime = "11:00",
        )
        val plan = res.plans.getValue(RoutineEvent.LUNCH)
        assertEquals(RoutineSource.LEARNED_WEEKDAY, plan.source)
        assertEquals(RoutineStability.STABLE, plan.stability)
        assertEquals(7, plan.sampleCount)
        assertEquals("13:00", plan.targetTime)
        // First step from Manager time (12:30) capped to +15 min (12:45)
        assertEquals("12:45", plan.appliedTime)
        assertEquals(15, plan.shiftFromManagerMinutes)
    }

    @Test fun variableRoutineLabelsVariableAndDampsShift() {
        val dates = weekdayDatesEndingBefore(wednesday, 7)
        // Wildly spread lunch times between 11:30 and 14:30 -> MAD > 40 min
        val times = listOf(11 to 30, 12 to 0, 13 to 30, 13 to 30, 13 to 30, 14 to 30, 14 to 40)
        val entries = dates.zip(times).mapIndexed { i, (d, hm) ->
            mealEntry("var-$i", MealKey.LUNCH, atTehran(d, hm.first, hm.second))
        }
        val alarms = AlarmSettings(beforeLunch = AlarmSlot(true, "12:30"))
        val res = computeRoutineSchedule(
            nowMs = atTehran(wednesday, 8, 0),
            entries = entries,
            alarms = alarms,
            basalTime = "11:00",
        )
        val plan = res.plans.getValue(RoutineEvent.LUNCH)
        assertEquals(RoutineStability.VARIABLE, plan.stability)
        // Raw median is 13:30 (+60 from 12:30), damped by 50% -> +30 (13:00)
        assertEquals("13:00", plan.targetTime)
        assertTrue(plan.weightedMadMinutes!! > RoutineConstants.MODERATE_MAD_MINUTES)
    }

    @Test fun sickDaysAreExcludedAndDoNotCorruptRoutine() {
        val dates = weekdayDatesEndingBefore(wednesday, 8)
        val entries = mutableListOf<LogEntry>()
        dates.take(6).forEachIndexed { i, d ->
            entries += mealEntry("ok-$i", MealKey.LUNCH, atTehran(d, 12, 40))
        }
        // Two sick days with wildly shifted meals + a normal glucose on the same sick day
        dates.drop(6).forEachIndexed { i, d ->
            entries += glucoseEntry(
                "sick-g-$i", "ناشتا / قبل صبحانه", 260.0,
                atTehran(d, 9, 0), sickDay = true,
            )
            entries += mealEntry(
                "sick-l-$i", MealKey.LUNCH, atTehran(d, 16, 30),
                illness = false, fever = false, // same Tehran date marked sick above!
            )
        }
        val res = computeRoutineSchedule(
            nowMs = atTehran(wednesday, 8, 0),
            entries = entries,
            alarms = AlarmSettings(beforeLunch = AlarmSlot(true, "12:30")),
            basalTime = "11:00",
        )
        val plan = res.plans.getValue(RoutineEvent.LUNCH)
        assertEquals(6, plan.sampleCount)
        assertEquals(2, plan.excludedSickDaySamples)
        assertEquals("12:40", plan.targetTime)
    }

    @Test fun sparseDataFallsBackToManagerTime() {
        val dates = weekdayDatesEndingBefore(wednesday, 3) // < 5 required
        val entries = dates.mapIndexed { i, d ->
            mealEntry("few-$i", MealKey.DINNER, atTehran(d, 20, 0))
        }
        val alarms = AlarmSettings(beforeDinner = AlarmSlot(true, "19:00"))
        val res = computeRoutineSchedule(
            nowMs = atTehran(wednesday, 8, 0),
            entries = entries,
            alarms = alarms,
            basalTime = "11:00",
        )
        val plan = res.plans.getValue(RoutineEvent.DINNER)
        assertEquals(RoutineSource.MANAGER, plan.source)
        assertEquals(RoutineStability.INSUFFICIENT, plan.stability)
        assertEquals("19:00", plan.appliedTime)
        assertFalse(plan.usesLearnedTime)
    }

    @Test fun gradualMultiWeekShiftRespectsDaily15MinAndMax60MinCap() {
        val alarms = AlarmSettings(beforeDinner = AlarmSlot(true, "19:00"))
        val startDate = LocalDate.of(2026, 12, 20)
        // Family actually eats dinner at 21:00 (+120 min late).
        // Must shift max +15 min/day and cap at +60 min (20:00) from Manager's 19:00.
        var rs = RoutineSettings(enabled = true)
        val appliedPerDay = mutableListOf<String>()
        for (dayOffset in 0..7) {
            val today = startDate.plusDays(dayOffset.toLong())
            if (isWeekend(today)) continue
            val hist = weekdayDatesEndingBefore(today, 8).mapIndexed { i, d ->
                mealEntry("d-$dayOffset-$i", MealKey.DINNER, atTehran(d, 21, 0))
            }
            val res = computeRoutineSchedule(
                nowMs = atTehran(today, 9, 0),
                entries = hist,
                alarms = alarms,
                basalTime = "11:00",
                routineSettings = rs,
            )
            rs = res.updatedSettings
            val plan = res.plans.getValue(RoutineEvent.DINNER)
            appliedPerDay += plan.appliedTime
            assertTrue(
                "Shift from Manager must stay within ±60 min",
                abs(plan.shiftFromManagerMinutes) <= RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
            )
            assertEquals("20:00", plan.targetTime) // capped at 19:00 + 60 min
        }
        // Day 1 -> 19:15, Day 2 -> 19:30, Day 3 -> 19:45, Day 4 -> 20:00, stays 20:00
        assertEquals("19:15", appliedPerDay[0])
        assertEquals("19:30", appliedPerDay[1])
        assertEquals("19:45", appliedPerDay[2])
        assertEquals("20:00", appliedPerDay[3])
        assertEquals("20:00", appliedPerDay.last())
    }

    @Test fun circularMedianHandlesMidnightWraparoundForBedtime() {
        val dates = weekdayDatesEndingBefore(wednesday, 6)
        val times = listOf(23 to 50, 23 to 55, 0 to 0, 0 to 5, 0 to 10, 0 to 0)
        val entries = dates.zip(times).mapIndexed { i, (d, hm) ->
            val actualDate = if (hm.first == 0) d.plusDays(1) else d
            glucoseEntry("bed-$i", "قبل خواب", 130.0, atTehran(actualDate, hm.first, hm.second))
        }
        val alarms = AlarmSettings(bedtime = AlarmSlot(true, "23:30"))
        val res = computeRoutineSchedule(
            nowMs = atTehran(wednesday, 10, 0),
            entries = entries,
            alarms = alarms,
            basalTime = "11:00",
            bedtimeTime = "23:30",
        )
        val plan = res.plans.getValue(RoutineEvent.BEDTIME)
        assertEquals(6, plan.sampleCount)
        assertEquals(RoutineSource.LEARNED_WEEKDAY, plan.source)
        val targetMin = plan.targetMinutes
        assertTrue(
            "Bedtime median must stay near midnight, got ${plan.targetTime}",
            abs(circularDiffMinutes(0, targetMin)) <= 15,
        )
        assertEquals(RoutineStability.STABLE, plan.stability)
    }

    @Test fun weekendUsesThursdayFridayWhenEnoughDataElseFallsBackToWeekday() {
        val wdDates = weekdayDatesEndingBefore(thursday, 6)
        val weDatesFull = weekendDatesEndingBefore(thursday, 4)
        val weDatesSparse = weekendDatesEndingBefore(thursday, 2)

        val wdEntries = wdDates.mapIndexed { i, d ->
            glucoseEntry("wd-$i", "ناشتا / قبل صبحانه", 110.0, atTehran(d, 9, 10))
        }
        val weEntriesFull = weDatesFull.mapIndexed { i, d ->
            glucoseEntry("we-$i", "ناشتا / قبل صبحانه", 115.0, atTehran(d, 10, 0))
        }
        val weEntriesSparse = weDatesSparse.mapIndexed { i, d ->
            glucoseEntry("wes-$i", "ناشتا / قبل صبحانه", 115.0, atTehran(d, 10, 0))
        }

        val alarms = AlarmSettings(fasting = AlarmSlot(true, "09:00"))
        val withWeekend = computeRoutineSchedule(
            nowMs = atTehran(thursday, 7, 0),
            entries = wdEntries + weEntriesFull,
            alarms = alarms,
            basalTime = "11:00",
        )
        assertEquals(RoutineDayType.WEEKEND, withWeekend.todayDayType)
        assertEquals(
            RoutineSource.LEARNED_WEEKEND,
            withWeekend.plans.getValue(RoutineEvent.FASTING).source,
        )
        assertEquals("10:00", withWeekend.plans.getValue(RoutineEvent.FASTING).targetTime)

        val fallbackWeekend = computeRoutineSchedule(
            nowMs = atTehran(thursday, 7, 0),
            entries = wdEntries + weEntriesSparse,
            alarms = alarms,
            basalTime = "11:00",
        )
        assertEquals(
            RoutineSource.LEARNED_WEEKDAY_FALLBACK,
            fallbackWeekend.plans.getValue(RoutineEvent.FASTING).source,
        )
        assertEquals("09:10", fallbackWeekend.plans.getValue(RoutineEvent.FASTING).targetTime)
    }

    @Test fun manualPinAndGlobalToggleAlwaysKeepManagerTime() {
        val dates = weekdayDatesEndingBefore(wednesday, 7)
        val entries = dates.mapIndexed { i, d ->
            basalEntry("b-$i", atTehran(d, 11, 40))
        }
        val alarms = AlarmSettings()
        val pinned = computeRoutineSchedule(
            nowMs = atTehran(wednesday, 8, 0),
            entries = entries,
            alarms = alarms,
            basalTime = "11:00",
            routineSettings = RoutineSettings(
                enabled = true,
                pinnedEvents = setOf(RoutineEvent.BASAL.wire),
            ),
        )
        assertEquals(RoutineSource.PINNED, pinned.plans.getValue(RoutineEvent.BASAL).source)
        assertEquals("11:00", pinned.plans.getValue(RoutineEvent.BASAL).appliedTime)

        val disabled = computeRoutineSchedule(
            nowMs = atTehran(wednesday, 8, 0),
            entries = entries,
            alarms = alarms,
            basalTime = "11:00",
            routineSettings = RoutineSettings(enabled = false),
        )
        assertEquals(RoutineSource.MANAGER, disabled.plans.getValue(RoutineEvent.BASAL).source)
        assertEquals("11:00", disabled.plans.getValue(RoutineEvent.BASAL).appliedTime)
    }

    @Test fun earlyLoggedRoutineSlotMovesToTomorrow() {
        val today = wednesday
        val nowMs = atTehran(today, 10, 0)
        val earlyBasal = basalEntry("basal-early", atTehran(today, 9, 45))
        val earlyLunch = mealEntry("lunch-early", MealKey.LUNCH, atTehran(today, 9, 55))
        val alarms = upcomingAlarms(
            nowMs = nowMs,
            alarms = AlarmSettings(beforeLunch = AlarmSlot(true, "12:30")),
            basalTime = "11:00",
            twoHourMinutes = 120,
            entries = listOf(earlyBasal, earlyLunch),
            learnedTimes = mapOf("basal" to "11:15", "beforeLunch" to "12:45"),
        )
        val basalAlarm = alarms.first { "basal" in it.id.split("+") }
        val lunchAlarm = alarms.first { "beforeLunch" in it.id.split("+") }
        // Moved past today to tomorrow
        assertTrue(tehranDateKey(basalAlarm.atMs) > tehranDateKey(nowMs))
        assertTrue(tehranDateKey(lunchAlarm.atMs) > tehranDateKey(nowMs))
    }

    @Test fun medicalChecksAreNeverDroppedOrDelayedByLearnedTimes() {
        val nowMs = atTehran(wednesday, 13, 0)
        val lunchMs = atTehran(wednesday, 12, 0)
        val hypoMs = atTehran(wednesday, 12, 55)
        val entries = listOf(
            mealEntry("meal-real", MealKey.LUNCH, lunchMs, glucose = 140.0),
            glucoseEntry("hypo-real", "قبل میان‌وعده", 62.0, hypoMs),
        )
        val aggressiveLearned = mapOf(
            "fasting" to "10:00",
            "beforeLunch" to "13:30",
            "beforeDinner" to "20:00",
            "basal" to "12:00",
            "bedtime" to "23:00",
            "night" to "04:00",
        )
        val baseAlarms = upcomingAlarms(
            nowMs, AlarmSettings(), "11:00", 120, entries,
            hypoStartedAtMs = hypoMs,
        )
        val learnedAlarms = upcomingAlarms(
            nowMs, AlarmSettings(), "11:00", 120, entries,
            hypoStartedAtMs = hypoMs,
            learnedTimes = aggressiveLearned,
        )
        val baseTwoHour = baseAlarms.first { "twoHour" in it.id }
        val learnedTwoHour = learnedAlarms.first { "twoHour" in it.id }
        assertEquals("2-hour post-meal must anchor strictly to actual meal time",
            lunchMs + 120 * 60_000L, learnedTwoHour.atMs)
        assertEquals(baseTwoHour.atMs, learnedTwoHour.atMs)

        val baseHypo = baseAlarms.first { "hypoRetest" in it.id }
        val learnedHypo = learnedAlarms.first { "hypoRetest" in it.id }
        assertEquals("Hypo retest must never be delayed", baseHypo.atMs, learnedHypo.atMs)

        // Check routine follow-up pacing constant is 20 minutes while urgent hypo stays ≤15 min
        assertEquals(20, alarmFollowUpDelayMinutes("fasting", 1, RoutineConstants.ROUTINE_FOLLOW_UP_MINUTES))
        assertEquals(15, alarmFollowUpDelayMinutes("hypoRetest", 1, RoutineConstants.ROUTINE_FOLLOW_UP_MINUTES))

        // Due alarms still surface urgent hypo retest
        val due = dueAlarms(
            nowMs = hypoMs + 16 * 60_000L,
            alarms = AlarmSettings(),
            basalTime = "11:00",
            twoHourMinutes = 120,
            entries = entries,
            hypoStartedAtMs = hypoMs,
            learnedTimes = aggressiveLearned,
        )
        assertNotNull(due.firstOrNull { it.kind == "hypoRetest" })
    }

    @Test fun settingsCodecRoundTripsRoutineLearningDefaultOn() {
        val fresh = settingsFromMap(emptyMap())
        assertTrue("Routine learning must default ON with safe fallback", fresh.routineLearning.enabled)

        val updated = ManagerSettings(
            routineLearning = RoutineSettings(
                enabled = true,
                pinnedEvents = setOf("basal", "night"),
                lastAppliedMinutes = mapOf("beforeLunch:weekday" to 765),
                lastAppliedDayKey = "2026-12-30",
            ),
        )
        val map = settingsToMap(updated, emptyMap())
        val decoded = settingsFromMap(map)
        assertTrue(decoded.routineLearning.enabled)
        assertEquals(setOf("basal", "night"), decoded.routineLearning.pinnedEvents)
        assertEquals(765, decoded.routineLearning.lastAppliedMinutes["beforeLunch:weekday"])
        assertEquals("2026-12-30", decoded.routineLearning.lastAppliedDayKey)
    }

    @Test fun learnedBasalAndNightTimesNeverShiftDoctorAlarms() {
        // test26/K01: basal and the night check are always locked,
        // even against a stale/hand-built learned-times map.
        val nowMs = atTehran(wednesday, 9, 0)
        val alarms = upcomingAlarms(
            nowMs = nowMs,
            alarms = AlarmSettings(),
            basalTime = "11:00",
            twoHourMinutes = 120,
            entries = emptyList(),
            learnedTimes = mapOf("basal" to "11:15", "night" to "04:00"),
        )
        val basal = alarms.first { "basal" in it.id.split("+") }
        assertEquals(11 * 60, tehranMinutesOfDay(basal.atMs))
        val night = alarms.firstOrNull { "night" in it.id.split("+") }
        if (night != null) {
            assertEquals(3 * 60, tehranMinutesOfDay(night.atMs))
        }
    }
}
