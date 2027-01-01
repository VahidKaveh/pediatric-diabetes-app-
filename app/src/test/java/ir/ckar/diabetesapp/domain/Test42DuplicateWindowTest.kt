package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test42: one duplicate-window rule in the app and on the server.
 * Synthetic replay of 2026-12-30: lunch 4u 13:23, glucose 200 at
 * 15:29, merged correction+snack (137 g bread = 137/30 food units)
 * 9u at 15:39. The app used the 60-minute snack minimum for the
 * merged snack, asked no reason, and the server (3 h window)
 * refused the save. Dose math is unchanged: coefficient 1.7,
 * correction (200-150)/100*1.7 = 0.85, nearest rounding.
 */
class Test42DuplicateWindowTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    private val dose = DoseSettings(
        coefficients = MealKey.entries.associateWith { 1.7 },
    )

    private fun injected(
        id: String, w: String, meal: MealKey, units: Double,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = "injected", occurredAtMs = t(w), meal = meal,
        actualUnits = units, finalUnits = units,
    )

    @Test fun todayMergedSnackNineUnitsWarnsAndAsksReason() {
        val lunch = RapidDose(4.0, t("2026-01-12T13:23"))
        val r = calculateDose(
            glucose = 200.0, foodUnits = 137.0 / 30.0,
            meal = MealKey.SNACK, s = dose,
            ctx = DoseContext(
                entryMs = t("2026-01-12T15:39"),
                lastRapid = lunch, recentRapids = listOf(lunch),
                mergedCorrection = true,
            ),
        )
        assertEquals(DoseOutcome.NORMAL, r.outcome)
        assertEquals(0.85, r.correction, 0.001)
        assertEquals(9.0, r.suggestedUnits, 0.001)
        // 136 min after lunch: inside the 3 h server window.
        assertTrue(r.duplicateWarning)
        assertTrue(r.reasonFa.contains("اصلاحی جدا نزن"))
    }

    @Test fun todayOfficialCorrectionIsOneUnitAndNotWarned() {
        val entries = listOf(
            injected("lunch-1", "2026-01-12T13:23", MealKey.LUNCH, 4.0),
        )
        val dec = decidePostMealCorrection(
            glucose = 200.0, nowMs = t("2026-01-12T15:29"),
            entries = entries, dose = dose,
        )
        assertEquals(PostMealCorrectionOutcome.INJECT, dec.outcome)
        assertEquals(0.85, dec.rawCorrection, 0.001)
        assertEquals(1.0, dec.suggestedUnits, 0.001)
        // Its pending card must not warn duplicate against lunch:
        // the payload already carries the written reason.
        val pending = LogEntry(
            id = "corr-1", clientMutationId = "corr-1",
            kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = t("2026-01-12T15:29"), meal = MealKey.LUNCH,
            finalUnits = 1.0,
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
            correctionForEntryKey = "lunch-1",
            previousRapidUnits = 4.0,
            previousRapidAtMs = t("2026-01-12T13:23"),
        )
        assertFalse(pendingDuplicateWarning(pending, entries, 3.0))
    }

    @Test fun mergedSnackInjectedNeverReoffersCorrection() {
        // After the merge the separate correction row is closed
        // not_injected (dosePurpose cleared) and the snack carries
        // the single injection; a fresh glucose in the two-hour
        // window must not hand out the correction again.
        val entries = listOf(
            injected("lunch-1", "2026-01-12T13:23", MealKey.LUNCH, 4.0),
            LogEntry(
                id = "corr-1", clientMutationId = "corr-1",
                kind = EntryKind.MEAL, status = "not_injected",
                occurredAtMs = t("2026-01-12T15:29"),
                meal = MealKey.LUNCH, finalUnits = 1.0,
                note = "اصلاحی جدا تزریق نشد؛ با غذای بعدی یکجا حساب شد.",
            ),
            injected("snack-1", "2026-01-12T15:39", MealKey.SNACK, 9.0),
        )
        val dec = decidePostMealCorrection(
            glucose = 220.0, nowMs = t("2026-01-12T15:45"),
            entries = entries, dose = dose,
        )
        // No second dose is offered (NONE here: the closed row is
        // the latest main-meal-shaped record and is not in the
        // two-hour window; later the merged snack blocks it).
        assertTrue(dec.outcome != PostMealCorrectionOutcome.INJECT)
        assertEquals(0.0, dec.suggestedUnits, 0.001)
        val later = decidePostMealCorrection(
            glucose = 260.0, nowMs = t("2026-01-12T17:00"),
            entries = entries, dose = dose,
        )
        assertTrue(later.outcome != PostMealCorrectionOutcome.INJECT)
        assertEquals(0.0, later.suggestedUnits, 0.001)
    }

    @Test fun duplicateBoundariesMergedNormalAndMain() {
        val entryMs = t("2026-01-12T16:00")
        fun doseAt(gapMin: Long, meal: MealKey, merged: Boolean) =
            calculateDose(
                glucose = 200.0, foodUnits = 2.0, meal = meal,
                s = dose,
                ctx = DoseContext(
                    entryMs = entryMs,
                    lastRapid = RapidDose(
                        4.0, entryMs - gapMin * 60000L,
                    ),
                    recentRapids = listOf(
                        RapidDose(4.0, entryMs - gapMin * 60000L),
                    ),
                    mergedCorrection = merged,
                ),
            )
        for (gap in listOf(59L, 60L, 119L, 120L, 179L)) {
            assertTrue(
                "merged snack gap $gap",
                doseAt(gap, MealKey.SNACK, true).duplicateWarning,
            )
            assertTrue(
                "normal snack gap $gap",
                doseAt(gap, MealKey.SNACK, false).duplicateWarning,
            )
            assertTrue(
                "main meal gap $gap",
                doseAt(gap, MealKey.DINNER, false).duplicateWarning,
            )
            assertTrue(
                "merged main gap $gap",
                doseAt(gap, MealKey.DINNER, true).duplicateWarning,
            )
        }
        // Exactly at the window edge the server accepts silently.
        for (meal in listOf(MealKey.SNACK, MealKey.DINNER)) {
            assertFalse(doseAt(180L, meal, true).duplicateWarning)
            assertFalse(doseAt(180L, meal, false).duplicateWarning)
            assertFalse(doseAt(240L, meal, false).duplicateWarning)
        }
        // No prior rapid: never warns.
        val none = calculateDose(
            glucose = 200.0, foodUnits = 2.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(entryMs = entryMs, mergedCorrection = true),
        )
        assertFalse(none.duplicateWarning)
        // Zero suggested dose: nothing to warn about.
        val zero = calculateDose(
            glucose = 120.0, foodUnits = 0.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(
                entryMs = entryMs,
                lastRapid = RapidDose(4.0, entryMs - 30 * 60000L),
                recentRapids = listOf(
                    RapidDose(4.0, entryMs - 30 * 60000L),
                ),
                mergedCorrection = true,
            ),
        )
        assertEquals(0.0, zero.suggestedUnits, 0.001)
        assertFalse(zero.duplicateWarning)
    }

    @Test fun nearestRapidWinsOverOlderLastRapid() {
        // recentRapids holds a nearer dose than lastRapid claims:
        // the warning follows the nearest, like the server.
        val entryMs = t("2026-01-12T16:00")
        val r = calculateDose(
            glucose = 200.0, foodUnits = 2.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(
                entryMs = entryMs,
                lastRapid = RapidDose(4.0, entryMs - 300 * 60000L),
                recentRapids = listOf(
                    RapidDose(4.0, entryMs - 300 * 60000L),
                    RapidDose(2.0, entryMs - 100 * 60000L),
                ),
                mergedCorrection = true,
            ),
        )
        assertTrue(r.duplicateWarning)
    }

    @Test fun pendingWarningUsesAbsoluteWindow() {
        val pending = LogEntry(
            id = "snack-1", clientMutationId = "snack-1",
            kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = t("2026-01-12T15:39"), meal = MealKey.SNACK,
            finalUnits = 9.0,
        )
        // Rapid stamped AFTER the pending dose, inside the window:
        // the server refuses, so the card must warn too.
        val after = injected(
            "later", "2026-01-12T16:30", MealKey.DINNER, 5.0,
        )
        assertTrue(
            pendingDuplicateWarning(pending, listOf(after), 3.0),
        )
        val edge = injected(
            "edge", "2026-01-12T18:39", MealKey.DINNER, 5.0,
        )
        assertFalse(
            pendingDuplicateWarning(pending, listOf(edge), 3.0),
        )
        // test71: a queueFailed injected dose really happened;
        // it must still warn (2027-01-01 breakfast parked, lunch
        // confirm slipped through and parked unsaved instead).
        assertTrue(
            pendingDuplicateWarning(
                pending, listOf(after.copy(queueFailed = true)), 3.0),
        )
        // test71: planned pending lunch 126 min after breakfast
        // is the routine next meal — no duplicate warning.
        val lunch = LogEntry(
            id = "lunch-1", clientMutationId = "lunch-1",
            kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = t("2026-01-12T13:03"), meal = MealKey.LUNCH,
            finalUnits = 5.0,
        )
        val breakfast = injected(
            "breakfast-1", "2026-01-12T10:57", MealKey.BREAKFAST, 7.0,
        )
        assertFalse(
            pendingDuplicateWarning(lunch, listOf(breakfast), 3.0),
        )
    }

    @Test fun standaloneCorrectionSpacingMatchesWindow() {
        val lunch = listOf(
            injected("lunch-1", "2026-01-12T13:23", MealKey.LUNCH, 4.0),
        )
        val at179 = decideStandaloneCorrection(
            250.0, t("2026-01-12T16:22"), lunch, dose, 1.7, "",
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, at179.outcome)
        val at180 = decideStandaloneCorrection(
            250.0, t("2026-01-12T16:23"), lunch, dose, 1.7, "",
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, at180.outcome)
        assertEquals(0.0, at180.suggestedUnits, 0.001)
        assertEquals(2.0, at180.formulaUnits, 0.001)
    }
}
