package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sol review 2026-12-31: coefficient message + stale card/alarm. */
class Test56SolCoefStaleTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    private fun lunch(
        id: String, day: Int, coeff: Double?,
        start: Double, end: Double, status: String = "injected",
    ): List<LogEntry> {
        val at = t("2026-01-${day.toString().padStart(2, '0')}T12:00")
        return listOf(
            LogEntry(
                id = id, clientMutationId = id, kind = EntryKind.MEAL,
                status = status, occurredAtMs = at, meal = MealKey.LUNCH,
                glucose = start, foodUnits = 3.0,
                actualUnits = if (status == "injected") 6.0 else 0.0,
                finalUnits = 6.0, coefficient = coeff,
            ),
            LogEntry(
                id = "$id-end", clientMutationId = "$id-end",
                kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = at + 120 * 60000, glucose = end,
                label = "دو ساعت بعد غذا",
            ),
        )
    }

    private fun learning(entries: List<LogEntry>) = computeLearning(
        entries,
        LearningOptions(
            beforeMs = t("2026-01-20T12:00"),
            coefficients = MealKey.entries.associateWith { 2.0 },
        ),
    )

    @Test fun coefMessageCountsLiteral180CurrentMeal() {
        val entries = lunch("a", 10, 2.0, 120.0, 200.0) +
            lunch("b", 11, 2.0, 120.0, 200.0) +
            lunch("c", 12, 2.0, 120.0, 200.0) +
            lunch("d", 13, 2.0, 175.0, 190.0)
        val s = learning(entries).suggestions
            .first { it.id == "coef-up-lunch" }
        assertEquals(4, s.sampleCount)
        assertEquals(4, s.patternCount)
        assertTrue(s.textFa.contains("ناهار"))
        assertTrue(s.textFa.contains("ضریب فعلی"))
        assertTrue(s.evidenceFa.contains("بررسی‌شده با ضریب فعلی"))
        val mother = simpleSuggestionEvidenceFa(s)
        assertTrue(mother.contains("ناهار بررسی‌شده با ضریب فعلی"))
        assertTrue(mother.contains("بالای ۱۸۰"))
        assertFalse(mother.contains("دو ساعت بعد"))
    }

    @Test fun coefSampleDoesNotPoolOldEraOrUninjected() {
        val pooled = lunch("a", 5, 2.0, 120.0, 220.0) +
            lunch("b", 6, 2.0, 120.0, 220.0) +
            lunch("c", 7, 2.0, 120.0, 220.0) +
            lunch("d", 8, 1.7, 120.0, 220.0) +
            lunch("e", 9, 2.0, 120.0, 220.0) +
            lunch("f", 10, 2.0, 120.0, 220.0)
        assertTrue(
            learning(pooled).suggestions
                .none { it.id == "coef-up-lunch" },
        )
        val uninjected = lunch("a", 10, 2.0, 120.0, 220.0, "no_insulin") +
            lunch("b", 11, 2.0, 120.0, 220.0, "no_insulin") +
            lunch("c", 12, 2.0, 120.0, 220.0, "no_insulin")
        assertTrue(
            learning(uninjected).suggestions
                .none { it.id == "coef-up-lunch" },
        )
        val unrecorded = lunch("a", 10, null, 120.0, 220.0) +
            lunch("b", 11, null, 120.0, 220.0) +
            lunch("c", 12, null, 120.0, 220.0)
        assertTrue(
            learning(unrecorded).suggestions
                .none { it.id == "coef-up-lunch" },
        )
    }

    @Test fun feedbackReopensOnlyOnNewEpisodes() {
        val base = LearningSuggestion(
            id = "coef-up-lunch", textFa = "", evidenceFa = "",
            confidence = Confidence.MEDIUM, sampleCount = 6,
            patternCount = 6,
            patternAtMs = listOf(1000L, 2000L, 3000L),
        )
        val fb = SuggestionFeedback(
            "coef-up-lunch", SuggestionFeedbackAction.HIDE_FOR_NOW,
            atMs = 10000L, patternCount = 3, sampleCount = 4,
        )
        // Older episodes synced late: still hidden.
        assertTrue(isSuggestionHidden(base, fb, 20000L))
        // Three genuinely new episodes, net count unchanged.
        val renewed = base.copy(
            patternAtMs = listOf(11000L, 12000L, 13000L),
        )
        assertFalse(isSuggestionHidden(renewed, fb, 20000L))
        // Newest feedback wins regardless of list order.
        val newer = fb.copy(atMs = 15000L)
        val visible = visibleSuggestions(
            listOf(renewed), listOf(newer, fb), 20000L,
        )
        assertTrue(visible.isEmpty())
    }

    private fun nextStep(
        now: String, entries: List<LogEntry>,
        alarms: List<TimedAlarm> = emptyList(),
    ) = decideNextStep(
        NextStepInput(
            nowMs = t(now), entries = entries, basalTime = "11:00",
            bedtimeTime = "23:30", twoHourMinutes = 120,
            nightCheckEnabled = true, nextAlarms = alarms,
        ),
    )

    @Test fun staleSafetyCardClosedBySyncedReadingAndExpiry() {
        val reading = LogEntry(
            id = "r", clientMutationId = "r", kind = EntryKind.GLUCOSE,
            status = "done", occurredAtMs = t("2026-01-12T14:30"),
            glucose = 160.0,
        )
        val done = nextStep(
            "2026-01-12T14:31", listOf(reading),
            listOf(
                TimedAlarm(
                    "highRecheck:x", "چک دوباره",
                    t("2026-01-12T14:30"),
                ),
            ),
        )
        assertTrue(done.due.none { it == DueKind.CHECK })
        val expired = nextStep(
            "2026-01-12T14:31", emptyList(),
            listOf(
                TimedAlarm(
                    "hypoRetest:x", "تست دوباره افت",
                    t("2026-01-12T10:00"), urgent = true,
                ),
            ),
        )
        assertTrue(expired.due.none { it == DueKind.CHECK })
    }

    @Test fun futureBasalCardDroppedWhenBasalDoneToday() {
        val basal = LogEntry(
            id = "b", clientMutationId = "b", kind = EntryKind.BASAL,
            status = "done", occurredAtMs = t("2026-01-12T10:50"),
            basalUnits = 10.0,
        )
        val d = nextStep(
            "2026-01-12T11:00", listOf(basal),
            listOf(
                TimedAlarm(
                    "basal", "وقت انسولین پایه است.",
                    t("2026-01-12T11:15"),
                ),
            ),
        )
        assertEquals(null, d.futureAtMs)
    }

    @Test fun pendingNestedReadingDoesNotClearTwoHourCard() {
        val meal = LogEntry(
            id = "m", clientMutationId = "m", kind = EntryKind.MEAL,
            status = "injected", occurredAtMs = t("2026-01-12T12:00"),
            meal = MealKey.LUNCH, glucose = 150.0, foodUnits = 3.0,
            actualUnits = 6.0, finalUnits = 6.0,
        )
        val pending = LogEntry(
            id = "p", clientMutationId = "p", kind = EntryKind.HYPO,
            status = "pending", occurredAtMs = t("2026-01-12T13:55"),
            readings = listOf(
                HypoReading(160.0, t("2026-01-12T13:55")),
            ),
        )
        val d = nextStep("2026-01-12T14:05", listOf(meal, pending))
        assertTrue(d.due.contains(DueKind.TWO_HOUR))
    }

    @Test fun mergedZeroFoodCorrectionBlockedByNewerRapid() {
        val advice = snackAdvice(
            SnackAdviceInput(
                glucose = 220.0, foodUnits = 0.0, rawDose = 1.0,
                normalFinalUnits = 1.0, roundingStep = 1.0,
                hasUnknownCarbs = false, hypoThreshold = 70.0,
                lastRapid = RapidDose(2.0, t("2026-01-12T14:05")),
                entryMs = t("2026-01-12T14:10"),
                mergedCorrection = true,
                mergedCorrectionDecidedAtMs = t("2026-01-12T14:00"),
            ),
        )
        assertEquals(SnackOutcome.ASK, advice.outcome)
        assertEquals(0.0, advice.suggestedUnits, 0.0)
    }

    @Test fun learnedTomorrowNeverMovesNightOrBasal() {
        val alarms = upcomingAlarms(
            t("2026-01-12T12:00"), AlarmSettings(), "11:00", 120,
            emptyList(),
            learnedTimesTomorrow = mapOf(
                "night" to "05:00", "basal" to "15:00",
            ),
        )
        val night = alarms.first { it.id.split("+").contains("night") }
        assertEquals(t("2026-01-13T03:00"), night.atMs)
        val basal = alarms.first { it.id == "basal" }
        assertEquals(t("2026-01-13T11:00"), basal.atMs)
    }

    @Test fun urgentBetweenDoesNotBreakCoalescing() {
        val merged = mergeNearbyAlarms(
            listOf(
                TimedAlarm(
                    "twoHour:d", "دو ساعت بعد شام",
                    t("2026-01-13T02:50"), kind = "twoHour",
                ),
                TimedAlarm(
                    "hypoRetest:h", "تست دوباره افت",
                    t("2026-01-13T02:55"), urgent = true,
                    kind = "hypoRetest",
                ),
                TimedAlarm(
                    "night", "چک شب", t("2026-01-13T03:00"),
                    kind = "night",
                ),
            ),
        )
        assertEquals(2, merged.size)
        assertTrue(
            merged.any {
                it.id == "twoHour:d+night" &&
                    it.atMs == t("2026-01-13T02:50")
            },
        )
    }

    @Test fun nightSnackNotFoldedWhenMealReadingDidNightCheck() {
        val meal = LogEntry(
            id = "m", clientMutationId = "m", kind = EntryKind.MEAL,
            status = "injected", occurredAtMs = t("2026-01-13T02:20"),
            meal = MealKey.DINNER, glucose = 120.0, foodUnits = 2.0,
            actualUnits = 4.0, finalUnits = 4.0,
        )
        val snack = LogEntry(
            id = "s", clientMutationId = "s", kind = EntryKind.MEAL,
            status = "injected", occurredAtMs = t("2026-01-13T02:30"),
            meal = MealKey.SNACK, glucose = 120.0, foodUnits = 1.0,
            actualUnits = 2.0, finalUnits = 2.0,
        )
        val merged = nightSnackTwoHourMerged(
            snack, t("2026-01-13T04:30"), listOf(meal, snack),
            t("2026-01-13T02:35"), bedtimeMinutes = 23 * 60 + 30,
            nightCheckEnabled = true, nightMinutes = 180,
            fastingMinutes = 540, hypoThreshold = 70.0,
            ketoneThreshold = 250.0,
        )
        assertFalse(merged)
    }

    @Test fun dueNightUsesMeasuredTimeNotLoggedTime() {
        val row = LogEntry(
            id = "n", clientMutationId = "n", kind = EntryKind.GLUCOSE,
            status = "done", occurredAtMs = t("2026-01-13T02:50"),
            glucose = 130.0, label = "۳ بامداد",
            glucoseMeasuredAtMs = t("2026-01-13T01:35"),
            glucoseContextOnly = true,
        )
        val due = dueAlarms(
            t("2026-01-13T03:05"), AlarmSettings(), "11:00", 120,
            listOf(row),
        )
        assertTrue(due.any { it.id.split("+").contains("night") })
    }
}
