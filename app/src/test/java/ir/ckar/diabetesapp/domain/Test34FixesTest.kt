package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.integration.settingsFromMap
import ir.ckar.diabetesapp.platform.isStaleAlarmNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** test34 review fixes. Synthetic data only. */
class Test34FixesTest {

    private fun tehranMs(isoUtc: String): Long =
        java.time.Instant.parse(isoUtc).toEpochMilli()

    @Test fun doctorTableIgnoresMissedBasalAndNotInjected() {
        // 09:30 Tehran
        val base = tehranMs("2026-01-05T06:00:00Z")
        val logs = listOf(
            LogEntry(id = "b1", kind = EntryKind.BASAL, status = "missed",
                occurredAtMs = base + 3600_000L, basalUnits = 20.0),
            LogEntry(id = "m1", kind = EntryKind.MEAL,
                status = "not_injected", occurredAtMs = base,
                meal = MealKey.BREAKFAST, glucose = 200.0,
                foodUnits = 2.0, finalUnits = 5.0,
                items = listOf(EntryItem(name = "نان"))),
            LogEntry(id = "m2", kind = EntryKind.MEAL,
                status = "pending", occurredAtMs = base + 1800_000L,
                meal = MealKey.BREAKFAST, foodUnits = 1.0,
                finalUnits = 3.0),
        )
        val rows = doctorTableRows(
            logs, base - 86400000L, base + 86400000L)
        assertEquals(1, rows.size)
        assertNull(rows[0].basalMorning)
        assertNull(rows[0].rapidMorning)
        val food = foodReportRows(
            logs, base - 86400000L, base + 86400000L)
        assertTrue(food.all { it.insulinUnits == null })
    }

    @Test fun doctorAfterGlucoseOnlyTwoHourWindow() {
        val base = tehranMs("2026-01-05T06:00:00Z") // breakfast 09:30
        val logs = listOf(
            LogEntry(id = "m", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = base, meal = MealKey.BREAKFAST,
                glucose = 180.0, foodUnits = 2.0, actualUnits = 4.0),
            // 30 min after: too early, must not be the 2h value
            LogEntry(id = "g1", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = base + 30 * 60000L, glucose = 260.0),
            LogEntry(id = "g2", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = base + 120 * 60000L, glucose = 150.0,
                label = "دو ساعت بعد غذا"),
            // S54-06: 75 and 180 min are outside 90..150; they are
            // «قندهای دیگر» in notes, never the two-hour cell.
            LogEntry(id = "g3", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = base + 75 * 60000L, glucose = 255.0),
            LogEntry(id = "g4", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = base + 180 * 60000L, glucose = 240.0),
        )
        val rows = doctorTableRows(
            logs, base - 86400000L, base + 86400000L)
        assertTrue(listOf(150.0) == rows[0].glucoseMorningAfter)
        assertTrue(rows[0].noteFa.contains("قندهای دیگر"))
        assertTrue(rows[0].noteFa.contains("۲۵۵"))
        assertTrue(rows[0].noteFa.contains("۲۴۰"))
    }

    @Test fun standaloneCorrectionBlockedAtNightUnlabelled() {
        // 23:00 Tehran = 19:30Z
        val night = tehranMs("2026-01-05T19:30:00Z")
        val d = decideStandaloneCorrection(
            glucose = 300.0, nowMs = night, entries = emptyList(),
            dose = DoseSettings(), coefficient = 1.5, labelFa = "",
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
        assertEquals(0.0, d.suggestedUnits, 0.001)
    }

    @Test fun standaloneCorrectionBlockedDuringHypo() {
        // 15:00 Tehran = 11:30Z
        val day = tehranMs("2026-01-05T11:30:00Z")
        val d = decideStandaloneCorrection(
            glucose = 300.0, nowMs = day, entries = emptyList(),
            dose = DoseSettings(), coefficient = 1.5, labelFa = "",
            hypoInProgress = true,
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
    }

    @Test fun adviceNotificationNotSweptAsStaleAlarm() {
        val now = 10_000_000_000L
        assertFalse(isStaleAlarmNotification(
            id = 1002, tag = "advice-1", channelId = "alarms_dnd",
            wantedIds = emptySet(), notificationId = 1001,
            postTimeMs = now - 60_000L, nowMs = now,
        ))
        assertTrue(isStaleAlarmNotification(
            id = 1002, tag = "advice-1", channelId = "alarms_dnd",
            wantedIds = emptySet(), notificationId = 1001,
            postTimeMs = now - 48 * 3600_000L, nowMs = now,
        ))
    }

    @Test fun fixedCoefficientOnlyWhenUseFixed() {
        val map = mapOf<String, Any?>(
            "fixedCoefficient" to 1.2,
            "useFixedCoefficient" to false,
            "dose" to mapOf(
                "coefficients" to mapOf(
                    "breakfast" to 1.7, "lunch" to 1.5,
                    "dinner" to 1.5, "snack" to 1.5,
                ),
            ),
        )
        val s = settingsFromMap(map)
        assertEquals(1.7, s.dose.coefficients[MealKey.BREAKFAST]!!, 0.001)
        assertFalse(s.useFixedCoefficient)
    }

    @Test fun ownFamilyMessageHasNoUnreadCard() {
        val msg = FamilyMessage(
            id = "m1", targetRole = FamilyDeviceRole.ALL,
            bodyFa = "test", createdAtMs = 1000, senderDeviceId = "dev1",
        )
        assertNull(nextUnreadMessageFor(
            listOf(msg), FamilyDeviceRole.MOTHER, "dev1"))
    }

    @Test fun nightLowDoesNotReduceTodayBasal() {
        // C54-08: only a fasting low reduces basal.
        // 03:00 Tehran = 23:30Z previous day; now 10:00 Tehran.
        val low = LogEntry(
            id = "g", kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = tehranMs("2026-01-04T23:30:00Z"),
            glucose = 64.0, label = "۳ بامداد",
        )
        val now = tehranMs("2026-01-05T06:30:00Z")
        val eff = effectiveBasalToday(
            listOf(low), DoseSettings(basalUnits = 22.0),
            DoctorTitrationSettings(), now,
        )
        assertFalse(eff.reduced)
        assertEquals(22.0, eff.units, 0.001)
        // Already recorded today: no retroactive change.
        val done = LogEntry(
            id = "b", kind = EntryKind.BASAL, status = "done",
            occurredAtMs = tehranMs("2026-01-05T07:30:00Z"),
            basalUnits = 22.0,
        )
        assertFalse(effectiveBasalToday(
            listOf(low, done), DoseSettings(basalUnits = 22.0),
            DoctorTitrationSettings(),
            tehranMs("2026-01-05T08:30:00Z"),
        ).reduced)
        // No basal-down proposal for a night low either.
        val proposals = titrationProposals(
            listOf(low), DoseSettings(basalUnits = 22.0), 1.5,
            DoctorTitrationSettings(), now,
        )
        assertFalse(proposals.any {
            it.kind == TitrationKind.BASAL_DOWN
        })
    }

    @Test fun syntheticNightLowDoesNotReduceBasalAndRoundsRapidCorrection() {
        // Synthetic test case: 68 at 03:20 Tehran, 94 at 03:38,
        // basal due 11:00, configured basal 18.
        // 03:20 Tehran = 23:50Z prev; 03:38 = 00:08Z; 11:00 = 07:30Z.
        val low = LogEntry(
            id = "g1", kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = tehranMs("2026-01-04T23:50:00Z"),
            glucose = 68.0, label = "۳ بامداد",
        )
        val recovered = LogEntry(
            id = "g2", kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = tehranMs("2026-01-05T00:08:00Z"),
            glucose = 94.0, label = "۳ بامداد",
        )
        val now = tehranMs("2026-01-05T07:30:00Z")
        val eff = effectiveBasalToday(
            listOf(low, recovered),
            DoseSettings(basalUnits = 18.0),
            DoctorTitrationSettings(), now,
        )
        assertFalse(eff.reduced)
        assertEquals(18.0, eff.units, 0.001)
        // Rapid check: glucose 250, coefficient 1.6, correction
        // (250-150)/100*1.6 = 1.60 -> nearest pen step 2 units.
        val dose = calculateDose(
            250.0, 0.0, MealKey.LUNCH,
            DoseSettings(
                coefficients = MealKey.entries
                    .associateWith { 1.6 },
                basalUnits = 18.0),
            DoseContext(entryMs = now),
        )
        assertEquals(1.60, dose.correction, 0.001)
        assertEquals(2.0, dose.normalFinalUnits, 0.001)
    }

    @Test fun alternatingRoutineIsVariable() {
        // Lunch samples alternating 12:00 / 13:00 Tehran, 10 days.
        val entries = (0 until 10).map { i ->
            val day = tehranMs("2026-01-05T00:00:00Z") +
                i * 86400000L
            // 12:00 Tehran = 08:30Z, 13:00 = 09:30Z
            val at = day + if (i % 2 == 0) {
                8 * 3600_000L + 1800_000L
            } else {
                9 * 3600_000L + 1800_000L
            }
            LogEntry(
                id = "l$i", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = at, meal = MealKey.LUNCH,
                foodUnits = 2.0, actualUnits = 3.0,
            )
        }
        val now = tehranMs("2026-01-15T06:00:00Z")
        val result = computeRoutineSchedule(
            nowMs = now, entries = entries,
            alarms = AlarmSettings(), basalTime = "11:00",
            routineSettings = RoutineSettings(enabled = true),
        )
        val lunch = result.plans[RoutineEvent.LUNCH]!!
        assertEquals(
            RoutineStability.VARIABLE,
            lunch.weekdayEstimate.stability,
        )
    }

    @Test fun postMealCorrectionOfficialAtNightStillInjects() {
        // test35: doctor order gives official 2h correction at night;
        // night block is only standalone/snack.
        // Dinner 21:30 Tehran (18:00Z), reading 23:30 Tehran (20:00Z)
        val dinnerLate = LogEntry(
            id = "d1", kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = tehranMs("2026-01-12T18:00:00Z"),
            meal = MealKey.DINNER, foodUnits = 3.0, actualUnits = 4.0,
        )
        val lateDec = decidePostMealCorrection(
            glucose = 310.0,
            nowMs = tehranMs("2026-01-12T20:00:00Z"),
            entries = listOf(dinnerLate),
            dose = DoseSettings(),
        )
        assertEquals(PostMealCorrectionOutcome.INJECT, lateDec.outcome)
        assertTrue(lateDec.suggestedUnits > 0.0)

        // Dinner 19:30 Tehran (16:00Z), reading 21:30 Tehran (18:00Z) still injects
        val dinnerEarly = LogEntry(
            id = "d2", kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = tehranMs("2026-01-12T16:00:00Z"),
            meal = MealKey.DINNER, foodUnits = 3.0, actualUnits = 4.0,
        )
        val earlyDec = decidePostMealCorrection(
            glucose = 310.0,
            nowMs = tehranMs("2026-01-12T18:00:00Z"),
            entries = listOf(dinnerEarly),
            dose = DoseSettings(),
        )
        assertEquals(PostMealCorrectionOutcome.INJECT, earlyDec.outcome)
        assertEquals(2.0, earlyDec.suggestedUnits, 0.001)
    }

    @Test fun pendingDraftDoesNotFeedLearningOrAlarmsOrReport() {
        val base = tehranMs("2026-01-12T09:00:00Z") // 12:30 Tehran
        val draft = LogEntry(
            id = "draft-1", kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = base, meal = MealKey.LUNCH,
            glucose = 210.0, foodUnits = 2.0, finalUnits = 4.0,
            unconfirmedDraft = true,
            items = listOf(EntryItem(name = "نان")),
        )
        // Must NOT satisfy upcoming meal check
        assertTrue(nextMealUnlogged(listOf(draft), base - 15 * 60_000L))
        // Must NOT satisfy pre-meal alarm
        val alarms = upcomingAlarms(
            nowMs = base + 5 * 60_000L,
            alarms = AlarmSettings(),
            basalTime = "11:00",
            twoHourMinutes = 120,
            entries = listOf(draft),
            nightCheckEnabled = true,
        )
        assertTrue(alarms.none { it.kind == "beforeLunch" && it.atMs > base + 12 * 3600_000L })
        // Must NOT appear as food/glucose/warning in TodaySummary (test44)
        val summary = todaySummary(listOf(draft), base + 10 * 60_000L)
        assertTrue(summary.foodLinesFa.isEmpty())
        assertTrue(summary.glucoseLinesFa.isEmpty())
        assertTrue(summary.injectionWarningFa == null)
        // Must NOT create a row in DoctorReport
        val rows = doctorTableRows(
            listOf(draft), base - 86400_000L, base + 86400_000L)
        assertTrue(rows.isEmpty())
        // Must NOT feed RoutineLearning
        val manyDrafts = (0 until 7).map { i ->
            draft.copy(
                id = "draft-$i",
                occurredAtMs = tehranMs("2026-01-05T08:00:00Z") + i * 86400_000L,
            )
        }
        val routine = computeRoutineSchedule(
            nowMs = tehranMs("2026-01-13T06:00:00Z"),
            entries = manyDrafts,
            alarms = AlarmSettings(),
            basalTime = "11:00",
            routineSettings = RoutineSettings(enabled = true),
        )
        assertEquals(0, routine.plans[RoutineEvent.LUNCH]!!.sampleCount)
    }

    @Test fun glucoseBeforeFallbackOnlyPreMealLabels() {
        val mealAt = tehranMs("2026-01-12T09:30:00Z") // 13:00 Tehran
        val unlabelled = LogEntry(
            id = "g-raw", kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = mealAt - 20 * 60_000L, glucose = 240.0,
            label = "دو ساعت بعد غذا",
        )
        val lunch = LogEntry(
            id = "l1", kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = mealAt, meal = MealKey.LUNCH,
            foodUnits = 2.0, actualUnits = 3.0,
        )
        val rows = doctorTableRows(
            listOf(unlabelled, lunch),
            mealAt - 86400_000L, mealAt + 86400_000L,
        )
        assertTrue(rows[0].glucoseNoonBefore.isEmpty())
        val preMeal = unlabelled.copy(id = "g-pre", glucose = 135.0, label = "قبل ناهار")
        val rows2 = doctorTableRows(
            listOf(preMeal, lunch),
            mealAt - 86400_000L, mealAt + 86400_000L,
        )
        assertTrue(listOf(135.0) == rows2[0].glucoseNoonBefore)
    }

    @Test fun basalStepMessageUsesConfiguredStep() {
        val low = LogEntry(
            id = "g", kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = tehranMs("2026-01-12T04:00:00Z"),
            glucose = 70.0, label = "ناشتا",
        )
        val proposals = titrationProposals(
            listOf(low),
            DoseSettings(basalUnits = 20.0),
            1.5,
            DoctorTitrationSettings(basalStepUnits = 2.0),
            tehranMs("2026-01-12T06:30:00Z"),
        )
        val down = proposals.first { it.kind == TitrationKind.BASAL_DOWN }
        assertTrue(down.reasonFa.contains("۲ واحد کمتر"))
        assertFalse(down.reasonFa.contains("یک واحد کمتر"))
    }

    @Test fun fastingLearnsUpPast0900WithoutPhantomBreakfastConstraint() {
        // 7 weekday fasting samples at 10:00 Tehran (06:30Z); no breakfast logs
        val entries = (0 until 7).map { i ->
            val at = tehranMs("2026-01-04T06:30:00Z") + i * 86400_000L
            LogEntry(
                id = "f$i", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = at, glucose = 110.0,
                label = "ناشتا / قبل صبحانه",
            )
        }
        val res = computeRoutineSchedule(
            nowMs = tehranMs("2026-01-12T06:00:00Z"),
            entries = entries,
            alarms = AlarmSettings(fasting = AlarmSlot(true, "09:00")),
            basalTime = "11:00",
            routineSettings = RoutineSettings(enabled = true),
        )
        val fasting = res.plans[RoutineEvent.FASTING]!!
        assertTrue(
            "expected fasting to move later than 09:00, got ${fasting.appliedTime}",
            fasting.appliedMinutes > 9 * 60,
        )
    }

    @Test fun routineGapConstraintRespectsBedtimeNightAndBounds() {
        // 7 weekday bedtime samples at 01:30 Tehran (22:00Z prev day)
        val entries = (0 until 7).map { i ->
            val at = tehranMs("2026-01-04T22:00:00Z") + i * 86400_000L
            LogEntry(
                id = "bt$i", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = at, glucose = 120.0, label = "قبل خواب",
            )
        }
        val res = computeRoutineSchedule(
            nowMs = tehranMs("2026-01-12T06:00:00Z"),
            entries = entries,
            alarms = AlarmSettings(
                bedtime = AlarmSlot(true, "00:30"),
                night = AlarmSlot(true, "03:00"),
            ),
            basalTime = "11:00",
            routineSettings = RoutineSettings(
                enabled = true,
                lastAppliedDayKey = "2026-01-11",
                lastAppliedMinutes = mapOf("bedtime:weekday" to 60), // 01:00
            ),
        )
        val bedtime = res.plans[RoutineEvent.BEDTIME]!!
        val night = res.plans[RoutineEvent.NIGHT]!!
        // Must preserve >= 120 min gap before 03:00 night check and match target/shift bounds
        assertTrue(circularDiffMinutes(bedtime.appliedMinutes, night.appliedMinutes) >= 120)
        assertTrue(kotlin.math.abs(bedtime.shiftFromManagerMinutes) <= RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES)
        assertEquals(bedtime.appliedMinutes, bedtime.targetMinutes)
        assertEquals(bedtime.appliedTime, bedtime.targetTime)
    }

    @Test fun variableRoutineHysteresisPreventsPingPong() {
        // Bimodal lunch samples alternating 12:00/13:00 Tehran (VARIABLE)
        val entries = (0 until 10).map { i ->
            val day = tehranMs("2026-01-03T00:00:00Z") + i * 86400_000L
            val at = day + if (i % 2 == 0) 8 * 3600_000L + 1800_000L else 9 * 3600_000L + 1800_000L
            LogEntry(
                id = "lh$i", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = at, meal = MealKey.LUNCH,
                foodUnits = 2.0, actualUnits = 3.0,
            )
        }
        val res = computeRoutineSchedule(
            nowMs = tehranMs("2026-01-13T06:00:00Z"),
            entries = entries,
            alarms = AlarmSettings(beforeLunch = AlarmSlot(true, "12:30")),
            basalTime = "11:00",
            routineSettings = RoutineSettings(
                enabled = true,
                lastAppliedDayKey = "2026-01-12",
                // Within 12 min of damped target (758): hysteresis holds prevApplied
                lastAppliedMinutes = mapOf("beforeLunch:weekday" to 12 * 60 + 30),
            ),
        )
        val lunch = res.plans[RoutineEvent.LUNCH]!!
        assertEquals(RoutineStability.VARIABLE, lunch.weekdayEstimate.stability)
        assertEquals(12 * 60 + 30, lunch.appliedMinutes)
    }

    @Test fun fasting0730SurvivesFlaggedPull() {
        val map = mapOf<String, Any?>(
            "fastingWindowMigrated" to true,
            "alarms" to mapOf(
                "fasting" to mapOf("enabled" to true, "time" to "07:30"),
            ),
        )
        val s = settingsFromMap(map)
        assertEquals("07:30", s.alarms.fasting.time)
    }
}
