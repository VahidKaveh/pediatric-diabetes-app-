package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.integration.settingsFromMap
import ir.ckar.diabetesapp.platform.isSafetyAlarm
import ir.ckar.diabetesapp.platform.isStaleAdviceNotification
import ir.ckar.diabetesapp.platform.staleAlarmNotificationTags
import ir.ckar.diabetesapp.ui.faNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test26 scenario tests (synthetic data only). One scenario per
 * required fix: C02 manual meal time, C03 basal future stamp,
 * C04 merged-snack gates, K01 locked routine, C11 safety alarms,
 * stale notifications, C05 night standalone, mother copy.
 */
class Test26SafetyFixesTest {

    private fun at(wall: String): Long = tehranWallToMs(wall)!!

    /* ---------- C02: manual meal time + fresh glucose ---------- */

    @Test fun manualMealTimeFreshGlucoseNeverNegativeAge() {
        // Meal eaten 13:00, recorded 15:00 with glucose typed now.
        val mealAt = at("2026-01-12T13:00")
        val typedAt = at("2026-01-12T15:00")
        val measured = mealGlucoseMeasuredAtMs(typedAt, mealAt)
        assertEquals(mealAt, measured)
        assertEquals(0.0, glucoseAgeMinutes(measured, mealAt), 1e-9)
        assertTrue(glucoseAgeMinutes(typedAt, mealAt) >= 0.0)
    }

    @Test fun genuinelyEarlierReadingKeepsRealTime() {
        val mealAt = at("2026-01-12T13:00")
        val earlier = at("2026-01-12T12:40")
        assertEquals(earlier, mealGlucoseMeasuredAtMs(earlier, mealAt))
        assertEquals(20.0, glucoseAgeMinutes(earlier, mealAt), 1e-9)
    }

    /* ---------- C03: basal before schedule ---------- */

    @Test fun basalTappedBeforeScheduleIsNeverFuture() {
        val tap = at("2026-01-12T10:50")
        assertEquals(tap, resolveBasalTimeMs("11:00", null, tap))
        val early = at("2026-01-12T07:00")
        assertEquals(early, resolveBasalTimeMs("11:00", null, early))
    }

    @Test fun basalTappedAfterScheduleKeepsDoctorTime() {
        val tap = at("2026-01-12T13:45")
        assertEquals(
            at("2026-01-12T11:00"),
            resolveBasalTimeMs("11:00", null, tap),
        )
    }

    @Test fun basalManualPickOfScheduledHourBeforeItMeansNow() {
        val tap = at("2026-01-12T10:00")
        assertEquals(tap, resolveBasalTimeMs("11:00", "11:00", tap))
        // A real manual past time is honoured.
        assertEquals(
            at("2026-01-12T09:30"),
            resolveBasalTimeMs("11:00", "09:30", tap),
        )
    }

    /* ---------- C04: merged correction snack gates ---------- */

    private fun mergedSnack(
        glucose: Double = 260.0,
        illness: Boolean = false,
        unknown: Boolean = false,
        pending: Boolean = false,
        trend: Trend? = null,
        foodUnits: Double = 1.0,
    ): DoseResult {
        val entryMs = at("2026-01-12T16:00")
        val rapid = RapidDose(4.0, entryMs - 2 * 3600_000L)
        return calculateDose(
            glucose = glucose, foodUnits = foodUnits,
            meal = MealKey.SNACK, s = DoseSettings(),
            ctx = DoseContext(
                hasUnknownCarbs = unknown, illness = illness,
                trend = trend, lastRapid = rapid,
                recentRapids = listOf(rapid), entryMs = entryMs,
                pendingInsulin = pending, mergedCorrection = true,
            ),
        )
    }

    @Test fun mergedSnackHealthyStillSingleInjection() {
        val r = mergedSnack()
        assertEquals(DoseOutcome.NORMAL, r.outcome)
        // food 1.5 + correction 1.65 = 3.15 -> 3, rounded once.
        assertEquals(3.0, r.suggestedUnits, 1e-9)
        // test42: 2 h after the previous rapid is inside the server
        // duplicate window (3 h), so the merged snack warns and
        // asks the reason; without it the server refused the save.
        assertTrue(r.duplicateWarning)
    }

    @Test fun mergedSnackIllnessAsks() {
        assertEquals(DoseOutcome.ASK, mergedSnack(illness = true).outcome)
    }

    @Test fun mergedSnackUnknownCarbsAsks() {
        assertEquals(DoseOutcome.ASK, mergedSnack(unknown = true).outcome)
    }

    @Test fun mergedSnackPendingInsulinAsks() {
        assertEquals(DoseOutcome.ASK, mergedSnack(pending = true).outcome)
    }

    @Test fun mergedSnackLowGlucoseRechecks() {
        val r = mergedSnack(glucose = 80.0)
        assertEquals(DoseOutcome.RECHECK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 1e-9)
    }

    @Test fun mergedSnackFallingTrendRechecks() {
        val r = mergedSnack(glucose = 110.0, trend = Trend.FALLING)
        assertEquals(DoseOutcome.RECHECK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 1e-9)
    }

    @Test fun mergedZeroFoodSnackLowStillRechecks() {
        val r = mergedSnack(glucose = 85.0, foodUnits = 0.0)
        assertEquals(DoseOutcome.RECHECK, r.outcome)
    }

    /* ---------- K01: routine never moves basal / night ---------- */

    @Test fun routineLearningLocksBasalAndNightEvenWhenUnpinned() {
        val now = at("2026-01-12T12:00")
        // Ten days of night checks logged at 04:00 and basal at 12:00:
        // learning must still not move either doctor time.
        val entries = (1..10).flatMap { d ->
            val day = "2026-12-${28 - d}"
            listOf(
                LogEntry(
                    id = "n$d", kind = EntryKind.GLUCOSE, status = "done",
                    occurredAtMs = at("${day}T04:00"),
                    label = "۳ بامداد", glucose = 180.0,
                ),
                LogEntry(
                    id = "b$d", kind = EntryKind.BASAL, status = "done",
                    occurredAtMs = at("${day}T12:00"), basalUnits = 21.0,
                ),
            )
        }
        val result = computeRoutineSchedule(
            nowMs = now, entries = entries, alarms = AlarmSettings(),
            basalTime = "11:00",
            routineSettings = RoutineSettings(
                enabled = true, pinnedEvents = emptySet(),
            ),
        )
        assertEquals(
            "03:00",
            result.plans.getValue(RoutineEvent.NIGHT).appliedTime,
        )
        assertEquals(
            "11:00",
            result.plans.getValue(RoutineEvent.BASAL).appliedTime,
        )
        assertTrue(result.plans.getValue(RoutineEvent.NIGHT).pinned)
        assertTrue(result.plans.getValue(RoutineEvent.BASAL).pinned)
        assertTrue(
            "night" in result.updatedSettings.pinnedEvents &&
                "basal" in result.updatedSettings.pinnedEvents,
        )
    }

    @Test fun learnedMapCannotMoveNightOrBasal() {
        val (alarms, basal) = applyLearnedRoutineTimes(
            AlarmSettings(), "11:00",
            mapOf("night" to "04:00", "basal" to "12:00",
                "beforeLunch" to "13:00"),
        )
        assertEquals("03:00", alarms.night.time)
        assertEquals("11:00", basal)
        assertEquals("13:00", alarms.beforeLunch.time)
    }

    @Test fun storedUnpinnedSetCannotUnlockBasalNight() {
        val settings = settingsFromMap(
            mapOf(
                "routineLearning" to mapOf(
                    "enabled" to true,
                    "pinnedEvents" to emptyList<String>(),
                ),
            ),
        )
        assertTrue("basal" in settings.routineLearning.pinnedEvents)
        assertTrue("night" in settings.routineLearning.pinnedEvents)
    }

    /* ---------- C11: safety alarms fire immediately ---------- */

    @Test fun safetyAlarmClassification() {
        assertTrue(isSafetyAlarm("hypoRetest"))
        assertTrue(isSafetyAlarm("ketoneRecheck"))
        assertTrue(isSafetyAlarm("confirmInsulin"))
        assertTrue(isSafetyAlarm("check", actionKinds = listOf("hypoRetest")))
        assertFalse(isSafetyAlarm("beforeLunch"))
        assertFalse(isSafetyAlarm("night"))
        assertFalse(isSafetyAlarm("test", urgent = true))
    }

    /* ---------- stale notifications ---------- */

    @Test fun staleNotificationSweepKeepsWantedAndTest() {
        val stale = staleAlarmNotificationTags(
            listOf("old-1435", "old-1739", "wanted-1", "test-alarm", null),
            setOf("wanted-1"),
        )
        assertEquals(listOf("old-1435", "old-1739"), stale)
    }

    @Test fun adviceNotificationExpires() {
        val posted = at("2026-01-12T14:35")
        assertFalse(isStaleAdviceNotification(posted, posted + 60_000L))
        assertTrue(
            isStaleAdviceNotification(posted, at("2026-01-12T19:41")),
        )
    }

    /* ---------- C05: unlabelled night standalone ---------- */

    @Test fun standaloneCorrectionBlockedAllNightUnlabelled() {
        for (wall in listOf(
            "2026-01-12T00:00", "2026-01-12T00:30",
            "2026-01-12T04:45", "2026-01-12T04:59",
        )) {
            val d = decideStandaloneCorrection(
                glucose = 300.0, nowMs = at(wall),
                entries = emptyList(), dose = DoseSettings(),
                coefficient = 1.5, labelFa = "",
            )
            assertEquals(
                wall, PostMealCorrectionOutcome.BLOCKED, d.outcome,
            )
            assertEquals(0.0, d.suggestedUnits, 1e-9)
        }
    }

    @Test fun standaloneCorrectionDaytimeNonActionable() {
        val d = decideStandaloneCorrection(
            glucose = 300.0, nowMs = at("2026-01-12T16:00"),
            entries = emptyList(), dose = DoseSettings(),
            coefficient = 1.5, labelFa = "",
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
        assertEquals(0.0, d.suggestedUnits, 0.001)
    }

    /* ---------- mother copy / guidance ---------- */

    @Test fun mealGuidanceUsesQuadraticIobAndFreshGlucoseOnly() {
        val now = at("2026-01-12T16:00")
        // 4 units 2 h ago over 4 h: quadratic remaining = 1.0,
        // linear would claim 2.0.
        val meal = LogEntry(
            id = "m1", kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = now - 2 * 3600_000L, meal = MealKey.LUNCH,
            foodUnits = 2.0, finalUnits = 4.0, actualUnits = 4.0,
        )
        assertEquals(
            1.0, activeRapidInsulinUnits(listOf(meal), now), 1e-9,
        )
        // A high reading from 3 h ago is not "still high" now.
        val staleHigh = LogEntry(
            id = "g1", kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = now - 3 * 3600_000L, glucose = 280.0,
            label = "دو ساعت بعد غذا",
        )
        val g = computeMealGuidance(
            now, MealKey.SNACK, listOf(staleHigh), DoseSettings(),
        )
        assertTrue(g == null || !g.messageFa.contains("بالاست"))
    }

    @Test fun motherCopyShortAndJargonFree() {
        val note = formatLearningNoteFa(
            LearningSuggestion(
                id = "coef-up-lunch", textFa = "", evidenceFa = "",
                confidence = Confidence.LOW, sampleCount = 3,
                patternCount = 3,
            ),
        )
        assertFalse(note.contains("ضریب"))
        assertFalse(note.contains("CKAR"))
        assertTrue(note.length < 90)
        assertEquals("۱٫۵", faNumber(1.5, 1))
    }

    /* ---------- basal-up key carries the date ---------- */

    @Test fun basalUpKeyHasDateAndLegacyKeyStillHonoured() {
        fun fasting(id: String, wall: String) = LogEntry(
            id = id, kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = at(wall), glucose = 220.0,
            label = "ناشتا / قبل صبحانه",
        )
        val entries = listOf(
            fasting("f1", "2026-01-11T09:00"),
            fasting("f2", "2026-01-12T09:00"),
        )
        val now = at("2026-01-12T10:00")
        val proposals = titrationProposals(
            entries, DoseSettings(), 1.5, DoctorTitrationSettings(), now,
        )
        val up = proposals.first { it.kind == TitrationKind.BASAL_UP }
        assertTrue(up.key.contains("2026-01-12"))
        val applied = titrationProposals(
            entries, DoseSettings(), 1.5,
            DoctorTitrationSettings(
                appliedKeys = listOf("basal-up:f1:f2"),
            ),
            now,
        )
        assertTrue(applied.none { it.kind == TitrationKind.BASAL_UP })
    }
}
