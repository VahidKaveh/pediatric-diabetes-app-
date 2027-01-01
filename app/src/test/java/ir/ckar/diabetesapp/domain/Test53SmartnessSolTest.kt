package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sol smartness audit (2026-12-31): valid findings regression. */
class Test53SmartnessSolTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    private fun injected(id: String, w: String, units: Double) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = "injected", occurredAtMs = t(w), meal = MealKey.SNACK,
        actualUnits = units, finalUnits = units,
    )

    @Test fun spacingCardSumsAllActiveRapids() {
        val entries = listOf(
            injected("a", "2026-01-12T10:00", 2.0),
            injected("b", "2026-01-12T10:30", 2.0),
            injected("c", "2026-01-12T11:00", 2.0),
        )
        val s = todaySummary(entries, t("2026-01-12T11:30"))
        // 2*(0.625^2+0.75^2+0.875^2) = 3.44 -> «۳٫۴»
        assertTrue(s.injectionWarningFa!!.contains("۳٫۴"))
    }

    @Test fun duplicateInjectionCountedOnce() {
        val e = injected("a", "2026-01-12T10:00", 2.0)
        val total = activeRapidInsulinUnits(
            listOf(e, e), t("2026-01-12T10:30"),
        )
        assertEquals(1.53, total, 0.01)
    }

    @Test fun multipleOverdueChecksAllVisibleUrgentFirst() {
        val now = t("2026-01-12T14:10")
        val decision = decideNextStep(
            NextStepInput(
                nowMs = now,
                entries = emptyList(),
                basalTime = "11:00",
                bedtimeTime = "23:30",
                twoHourMinutes = 120,
                nightCheckEnabled = true,
                remindBasal = false,
                nextAlarms = listOf(
                    TimedAlarm(
                        "highRecheck:1", "وقت تست قند است.",
                        t("2026-01-12T13:55"),
                    ),
                    TimedAlarm(
                        "ketoneRecheck:2", "وقت تست قند و کتون است.",
                        t("2026-01-12T14:00"), urgent = true,
                    ),
                ),
            ),
        )
        val checks = decision.dueItems.filter { it.kind == DueKind.CHECK }
        assertEquals(2, checks.size)
        assertTrue(checks.all { it.safety })
        assertTrue(checks.first().whyFa.contains("کتون"))
        val plan = homeActionPlan(decision)
        assertEquals(1, plan.safetyExtras.size)
        assertTrue(plan.folded.isEmpty())
    }

    @Test fun learningAppliesOnlyWithDoctorConfirmation() {
        val state = LearningState(
            enabled = true, iobTrust = 0.5, episodes = emptyList(),
            certainEpisodes = 9, certainSnackEpisodes = 9,
            meanAbsError = 10, confidence = Confidence.HIGH,
            mealBias = mapOf(MealKey.SNACK to 50.0),
            carbResponse = emptyMap(), fatProteinBias = 0.0,
            lateFatProteinBias = 0.0, lateEpisodes = 0,
            lateHighCount = 0, tipWithEpisodes = 0,
            tipWithLateHigh = 0, tipWithAvgLateRise = null,
            tipWithoutEpisodes = 0, tipWithoutLateHigh = 0,
            tipWithoutAvgLateRise = null, activityBias = 0.0,
            illnessBias = 0.0, correctionSensitivity = 1.0,
            correctionEpisodes = 0,
            fasting = PatternStats(0, null, 0, 0),
            bedtime = PatternStats(0, null, 0, 0),
            night = PatternStats(0, null, 0, 0),
            similarHigh = null, suggestions = emptyList(),
            foodPatterns = emptyList(),
            dataState = DataState.ENOUGH,
            morningRisePairs = 0, morningRiseRises = 0,
            morningRiseAvg = null, hypoCount14d = 0,
            basalTimingCount = 0, basalTimingSpreadMinutes = null,
        )
        val input = learningDoseInput(
            state,
            LearningSettings(
                enabled = true, applyToDose = true,
                doctorConfirmed = true,
            ),
            correctionDivisor = 100.0, snackCoefficient = 2.0,
        )!!
        // test68: all three legs on -> bounded real values pass.
        assertEquals(1.0, input.biasUnits, 0.0)
        assertEquals(0.5, input.iobTrust, 0.0)
        assertTrue(input.applyToDose)
        assertTrue(input.doctorConfirmed)
        // Without doctor confirmation the flags stay off, so
        // SnackRule keeps learning suggestion-only.
        val unconfirmed = learningDoseInput(
            state,
            LearningSettings(
                enabled = true, applyToDose = true,
                doctorConfirmed = false,
            ),
            correctionDivisor = 100.0, snackCoefficient = 2.0,
        )!!
        assertFalse(unconfirmed.doctorConfirmed)
    }

    /* 2026-12-31 exact scenario: breakfast 10:03 7u, snack 11:44
       7u (glucose 139), pre-lunch glucose 179 at 12:43, lunch
       13:04 7u. At 13:58 the snack check (due 13:44) must NOT
       fire — lunch superseded it; next check is lunch+2h. Active
       insulin then is ~5.6u (0.0 breakfast + 1.4 snack + 4.2
       lunch), so the spacing card number was right. */
    @Test fun snackCheckSupersededByLunch20261231() {
        fun meal(
            id: String, w: String, key: MealKey,
            glucose: Double,
        ) = LogEntry(
            id = id, clientMutationId = id, kind = EntryKind.MEAL,
            status = "injected", occurredAtMs = t(w), meal = key,
            actualUnits = 7.0, finalUnits = 7.0, glucose = glucose,
            foodUnits = 3.0,
        )
        val entries = listOf(
            meal("124", "2026-12-31T10:03", MealKey.BREAKFAST, 125.0),
            LogEntry(
                id = "125", clientMutationId = "125",
                kind = EntryKind.BASAL, status = "done",
                occurredAtMs = t("2026-12-31T11:00"), actualUnits = 22.0,
            ),
            meal("126", "2026-12-31T11:44", MealKey.SNACK, 139.0),
            LogEntry(
                id = "127", clientMutationId = "127",
                kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = t("2026-12-31T12:43"), glucose = 179.0,
                label = "قبل ناهار",
            ),
            meal("128", "2026-12-31T13:04", MealKey.LUNCH, 179.0),
        )
        val now = t("2026-12-31T13:58")
        val alarms = checkAlarms(now, AlarmSettings(), 120, entries)
        assertTrue(
            alarms.none {
                it.kind == CheckAlarmKind.TWO_HOUR &&
                    it.dueAtMs <= now
            },
        )
        val decision = decideNextStep(
            NextStepInput(
                nowMs = now, entries = entries,
                basalTime = "11:00", bedtimeTime = "23:30",
                twoHourMinutes = 120, nightCheckEnabled = true,
            ),
        )
        assertFalse(decision.due.contains(DueKind.TWO_HOUR))
        assertEquals(
            5.6, activeRapidInsulinUnits(entries, now), 0.1,
        )
    }
}
