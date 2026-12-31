package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** test12: regressions from the test10 independent review. */
class Test12ReviewTest {
    private fun t(w: String) = tehranWallToMs(w)!!
    private fun glucose(
        id: String, w: String, v: Double, label: String = "",
        sick: Boolean = false, symptoms: List<String> = emptyList(),
        ketone: String? = null,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(w), glucose = v, label = label,
        sickDay = sick, symptoms = symptoms, ketoneResult = ketone,
    )
    private fun meal(
        id: String, w: String, units: Double = 6.0,
        purpose: String? = null, glucose: Double? = 180.0,
        key: MealKey = MealKey.DINNER,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = "injected", occurredAtMs = t(w), meal = key,
        glucose = glucose, foodUnits = 5.0, actualUnits = units,
        finalUnits = units, dosePurpose = purpose,
    )
    private fun upcoming(now: String, entries: List<LogEntry>) =
        upcomingAlarms(t(now), AlarmSettings(), "11:00", 120, entries)

    @Test fun roundingSweepNearestWithFamilyHalf() {
        // Doctor: nearest step. Exactly half: family rule
        // (glucose > 180 up, otherwise down) — not the doctor.
        for (g in 151..400) {
            val raw = (g - 150) / 100.0 * 1.5
            val whole = kotlin.math.floor(raw + 1e-9)
            val frac = raw - whole
            val expected = when {
                frac > 0.5 + 1e-9 -> whole + 1
                frac < 0.5 - 1e-9 -> whole
                else -> if (g > 180) whole + 1 else whole
            }
            assertEquals(
                "g=$g", expected,
                roundDoctor(raw, 1.0, g.toDouble(), 150.0), 0.001,
            )
        }
        assertEquals(2.0, roundDoctor(2.40, 1.0, 310.0, 150.0), 0.001)
        assertEquals(2.0, roundDoctor(2.5, 1.0, 180.0, 150.0), 0.001)
        assertEquals(3.0, roundDoctor(2.5, 1.0, 181.0, 150.0), 0.001)
        assertEquals(6.0, roundDoctor(5.75, 1.0, 100.0, 150.0), 0.001)
    }

    @Test fun standaloneIllnessAndKetoneGate() {
        val dose = DoseSettings()
        val sick = listOf(
            glucose("s", "2027-01-10T14:00", 300.0,
                symptoms = listOf("nausea")),
        )
        assertEquals(
            PostMealCorrectionOutcome.BLOCKED,
            decideStandaloneCorrection(
                319.0, t("2027-01-10T15:00"), sick, dose, 1.5, "",
            ).outcome,
        )
        assertEquals(
            PostMealCorrectionOutcome.BLOCKED,
            decideStandaloneCorrection(
                319.0, t("2027-01-10T15:00"), emptyList(), dose, 1.5, "",
                illnessNow = true,
            ).outcome,
        )
        assertEquals(
            PostMealCorrectionOutcome.BLOCKED,
            decideStandaloneCorrection(
                319.0, t("2027-01-10T15:00"), emptyList(), dose, 1.5, "",
                ketoneNow = "large",
            ).outcome,
        )
        // Before-meal labels block with the meal message; bedtime
        // blocks with its own message, never the meal message.
        val beforeLunch = decideStandaloneCorrection(
            300.0, t("2027-01-10T12:30"), emptyList(), dose, 1.5,
            "قبل ناهار",
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, beforeLunch.outcome)
        assertTrue(beforeLunch.reasonFa.contains("همان وعده"))
        val bedtime = decideStandaloneCorrection(
            300.0, t("2027-01-10T23:00"), emptyList(), dose, 1.5,
            "قبل خواب",
        )
        // test47: standalone never actionable, bedtime included.
        assertEquals(PostMealCorrectionOutcome.BLOCKED, bedtime.outcome)
        assertEquals(0.0, bedtime.suggestedUnits, 0.001)
        assertTrue(bedtime.reasonFa.contains("خودکار"))
    }

    @Test fun standaloneAntiStackingRealPathAndHonestIob() {
        val dose = DoseSettings()
        val recent = listOf(meal("m", "2027-01-10T14:00", 6.0))
        assertEquals(
            PostMealCorrectionOutcome.BLOCKED,
            decideStandaloneCorrection(
                300.0, t("2027-01-10T15:00"), recent, dose, 1.5, "",
            ).outcome,
        )
        val later = decideStandaloneCorrection(
            300.0, t("2027-01-10T17:20"), recent, dose, 1.5, "",
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, later.outcome)
        assertEquals(0.0, later.suggestedUnits, 0.001)
        assertTrue(later.reasonFa.contains("کم نشد"))
        assertTrue(!later.reasonFa.contains("در نظر گرفته شد"))
    }

    @Test fun highBedtimeEarlyKeepsRecheckX3() {
        val entries = listOf(
            meal("dinner", "2027-01-10T18:00"),
            glucose("bed", "2027-01-10T21:00", 319.0, "قبل خواب"),
        )
        val alarms = upcoming("2027-01-10T21:01", entries)
        assertTrue(
            "highRecheck 23:00 kept: $alarms",
            alarms.any {
                it.id.startsWith("highRecheck:") &&
                    it.atMs == t("2027-01-10T23:00")
            },
        )
    }

    @Test fun lateDinnerTwoHourKeptX4() {
        val entries = listOf(
            meal("dinner", "2027-01-10T21:15"),
            glucose("bed", "2027-01-10T21:45", 160.0, "قبل خواب"),
        )
        val alarms = upcoming("2027-01-10T21:46", entries)
        assertTrue(
            "twoHour 23:15 kept: $alarms",
            alarms.any {
                it.id.startsWith("twoHour:") &&
                    it.atMs == t("2027-01-10T23:15")
            },
        )
    }

    @Test fun labelledEveningReadingIsNotAnchorX6() {
        val entries = listOf(
            glucose("pre", "2027-01-10T21:30", 300.0, "قبل شام"),
        )
        val anchor = bedtimeAnchorEntry(
            entries, t("2027-01-10T21:31"), 22 * 60,
        )
        assertEquals(null, anchor)
        val daytime = listOf(
            glucose("day", "2027-01-10T09:00", 140.0, "قبل خواب"),
            meal("bfast", "2027-01-10T08:30", 2.0,
                key = MealKey.BREAKFAST),
        )
        val alarms = upcoming("2027-01-10T09:01", daytime)
        assertTrue(
            "daytime twoHour kept: $alarms",
            alarms.any { it.id.startsWith("twoHour:") },
        )
    }

    @Test fun nextStepShowsRealEarlierAlarmX5() {
        val entries = listOf(
            LogEntry(id = "basal", clientMutationId = "basal",
                kind = EntryKind.BASAL, status = "done",
                occurredAtMs = t("2027-01-10T11:00"), basalUnits = 21.0),
            glucose("bed", "2027-01-10T22:30", 140.0, "قبل خواب"),
            // test40: a calm night snack folds into 03:00, so this
            // fixture uses a ketone-threshold high snack glucose:
            // its two-hour check is a real earlier alarm and the
            // next-step card must show it, not hide it.
            meal(
                "snack", "2027-01-10T23:00", 1.0, key = MealKey.SNACK,
                glucose = 300.0,
            ),
        )
        val alarms = upcoming("2027-01-10T23:05", entries)
        val decision = decideNextStep(
            NextStepInput(
                nowMs = t("2027-01-10T23:05"), entries = entries,
                basalTime = "11:00", bedtimeTime = "22:00",
                twoHourMinutes = 120, nightCheckEnabled = true,
                nextAlarms = alarms,
            ),
        )
        assertEquals(t("2027-01-11T01:00"), decision.futureAtMs)
    }

    @Test fun todaySummaryDedupeAndOrderedCorrectionX9X10() {
        val entries = listOf(
            meal("dinner", "2027-01-10T20:17", 6.0),
            glucose("g", "2027-01-10T21:50", 279.0, "دو ساعت بعد غذا"),
            meal(
                "corr", "2027-01-10T21:52", 2.0,
                LogEntry.POST_MEAL_CORRECTION_PURPOSE, glucose = 279.0,
            ),
        )
        val s = todaySummary(entries, t("2027-01-10T22:30"))
        assertEquals(
            1, s.glucoseLinesFa.count { it.contains("۲۷۹") },
        )
        assertTrue(s.glucoseLinesFa.any {
            it.contains("دو ساعت بعد غذا")
        })
        // 95-min ordered correction: no close-injection warning.
        assertEquals(null, s.injectionWarningFa)
    }

    @Test fun injectionWarningCrossesMidnight() {
        val entries = listOf(
            meal("a", "2027-01-10T23:30", 8.0),
            meal("b", "2027-01-11T00:30", 2.0),
        )
        val s = todaySummary(entries, t("2027-01-11T01:00"))
        assertTrue(s.injectionWarningFa!!.contains("۶۰"))
    }

    @Test fun fastingWakeWindow0900To0930() {
        assertEquals("09:00", AlarmSettings().fasting.time)
        val entries = listOf(
            glucose("bed", "2027-01-10T23:00", 140.0, "قبل خواب"),
        )
        // 08:00: nothing fasting due, no breakfast card, alarm 09:30.
        val early = upcoming("2027-01-11T08:00", entries)
        assertEquals(
            t("2027-01-11T09:30"),
            early.first { it.id == "fasting" }.atMs,
        )
        val dueEarly = dueAlarms(
            t("2027-01-11T08:00"), AlarmSettings(), "11:00", 120, entries,
        )
        assertTrue(dueEarly.none { it.id == "fasting" })
        val stepEarly = decideNextStep(
            NextStepInput(
                nowMs = t("2027-01-11T08:00"), entries = entries,
                basalTime = "11:00", bedtimeTime = "22:00",
                twoHourMinutes = 120, nightCheckEnabled = true,
                nextAlarms = early,
            ),
        )
        assertEquals(null, stepEarly.mealStart)
        // 09:15 inside window: breakfast step, still no alarm due.
        val inWindow = decideNextStep(
            NextStepInput(
                nowMs = t("2027-01-11T09:15"), entries = entries,
                basalTime = "11:00", bedtimeTime = "22:00",
                twoHourMinutes = 120, nightCheckEnabled = true,
                nextAlarms = upcoming("2027-01-11T09:15", entries),
            ),
        )
        assertEquals(MealKey.BREAKFAST, inWindow.mealStart)
        assertTrue(
            dueAlarms(
                t("2027-01-11T09:15"), AlarmSettings(), "11:00", 120,
                entries,
            ).none { it.id == "fasting" },
        )
        // 09:35 window over, no reading: fasting due.
        assertTrue(
            dueAlarms(
                t("2027-01-11T09:35"), AlarmSettings(), "11:00", 120,
                entries,
            ).any { it.id == "fasting" },
        )
        // Reading inside window satisfies it.
        val done = entries + glucose(
            "fast", "2027-01-11T09:10", 150.0, "ناشتا / قبل صبحانه",
        )
        assertTrue(
            dueAlarms(
                t("2027-01-11T09:35"), AlarmSettings(), "11:00", 120,
                done,
            ).none { it.id == "fasting" },
        )
    }

    @Test fun nightHigh317CorrectionRecheck0500KeptWithReason() {
        val entries = listOf(
            glucose("night", "2027-01-11T03:00", 317.0, "۳ بامداد"),
            meal(
                "corr", "2027-01-11T03:09", 3.0,
                LogEntry.STANDALONE_CORRECTION_PURPOSE, glucose = 317.0,
                key = MealKey.SNACK,
            ),
        )
        val alarms = upcoming("2027-01-11T03:10", entries)
        val recheck = alarms.first { it.id.startsWith("highRecheck:") }
        assertEquals(t("2027-01-11T05:00"), recheck.atMs)
        assertTrue(recheck.titleFa.contains("۳۱۷"))
        assertTrue(recheck.titleFa.contains("کتون"))
        assertTrue(recheck.titleFa.contains("ناشتای صبح یکی نمی‌شود"))
        // Fasting window still exists after it, not merged away.
        assertEquals(
            t("2027-01-11T09:30"),
            alarms.first { it.id == "fasting" }.atMs,
        )
    }

    @Test fun educationOrderedAndTipsRotateByImportance() {
        assertEquals("hypo", EDUCATION_LESSONS_FA.first().id)
        assertEquals("ketone-sick", EDUCATION_LESSONS_FA[1].id)
        assertTrue(EDUCATION_LESSONS_FA.all { it.bodyFa.isNotBlank() })
        val d1 = dailyTipFa("2027-01-10", null)
        val d2 = dailyTipFa("2027-01-11", null)
        assertTrue(d1 != null && d2 != null && d1 != d2)
        assertEquals(null, dailyTipFa("2027-01-10", "2027-01-10"))
        // Importance order: hypo tips come before bedtime tip.
        assertTrue(
            DAILY_TIPS_FA.indexOfFirst { it.contains("افت قند") } <
                DAILY_TIPS_FA.indexOfFirst { it.contains("قبل خواب") },
        )
    }

    @Test fun tipReadAdvancesAndNextShowsLaterOrNextEntry() {
        assertTrue(tipAtIndex(0).contains("افت قند"))
        assertTrue(tipAtIndex(1) != tipAtIndex(0))
        assertEquals(tipAtIndex(0), tipAtIndex(DAILY_TIPS_FA.size))
        val readAt = 1_000_000L
        val nextAt = readAt + TIP_NEXT_DELAY_MS
        assertTrue(!tipVisible(nextAt, readAt + 60_000, newSession = false))
        assertTrue(tipVisible(nextAt, nextAt, newSession = false))
        assertTrue(tipVisible(nextAt, readAt + 60_000, newSession = true))
    }

    @Test fun titrationFutureReadingIgnoredN11() {
        val entries = listOf(
            glucose("f1", "2027-01-09T07:30", 200.0,
                "ناشتا / قبل صبحانه"),
            glucose("f2", "2027-01-10T07:30", 200.0,
                "ناشتا / قبل صبحانه"),
            glucose("future", "2027-01-10T23:00", 100.0,
                "ناشتا / قبل صبحانه"),
        )
        val proposals = titrationProposals(
            entries, DoseSettings(), 1.5, DoctorTitrationSettings(),
            t("2027-01-10T12:00"),
        )
        assertTrue(proposals.any { it.kind == TitrationKind.BASAL_UP })
    }
}
