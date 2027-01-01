package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test38: overlapping rapid injections (<120 min apart).
 * Synthetic scenario mirroring the family's 2026-12-29 numbers:
 * snack 6u 11:47, lunch 9u 13:16 (89 min later, raw 11.26),
 * glucose 239 at 15:33, coefficient 1.7. The doctor formula
 * alone gives 2u correction; the correct family dose is 1u.
 * Without overlap the doctor formula must stand unchanged.
 */
class Test38ActiveInsulinCorrectionTest {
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

    private fun todayEntries() = listOf(
        injected("snack-1", "2026-01-12T11:47", MealKey.SNACK, 6.0),
        injected("lunch-1", "2026-01-12T13:16", MealKey.LUNCH, 9.0),
    )

    @Test fun todayLunchSubtractsActiveSnackInsulin() {
        val result = calculateDose(
            glucose = 140.0,
            foodUnits = 11.26 / 1.7,
            meal = MealKey.LUNCH,
            s = dose,
            ctx = DoseContext(
                entryMs = t("2026-01-12T13:16"),
                lastRapid = RapidDose(6.0, t("2026-01-12T11:47")),
                recentRapids = listOf(
                    RapidDose(6.0, t("2026-01-12T11:47")),
                ),
            ),
        )
        assertEquals(11.26, result.raw, 0.001)
        // Formula stays visible; final dose drops by active insulin.
        assertEquals(11.0, result.normalFinalUnits, 0.001)
        assertEquals(11.0, result.formulaUnits, 0.001)
        assertEquals(2.375, result.activeInsulin!!, 0.01)
        assertEquals(9.0, result.suggestedUnits, 0.001)
        assertEquals(DoseOutcome.NORMAL, result.outcome)
        assertTrue(result.reasonFa.contains("۹ واحد"))
        assertTrue(result.reasonFa.contains("نه دستور جداگانه پزشک"))
        assertTrue(result.warningsFa.none { it.contains("کم نمی‌کند") })
    }

    @Test fun todayPostMeal239IsOneUnitNotTwo() {
        val dec = decidePostMealCorrection(
            glucose = 239.0,
            nowMs = t("2026-01-12T15:33"),
            entries = todayEntries(),
            dose = dose,
        )
        assertEquals(PostMealCorrectionOutcome.INJECT, dec.outcome)
        assertEquals(1.513, dec.rawCorrection, 0.001)
        assertEquals(2.0, dec.formulaUnits, 0.001)
        assertEquals(1.0, dec.suggestedUnits, 0.001)
        assertEquals(1.0, dec.deductionUnits, 0.001)
        assertEquals(1.68, dec.activeInsulin!!, 0.01)
        assertTrue(dec.shortFa.contains("۱ واحد"))
        assertTrue(dec.reasonFa.contains("فرمول بعد از گرد کردن ۲ واحد"))
        assertTrue(dec.reasonFa.contains("دوز نهایی ۱ واحد"))
        assertTrue(dec.reasonFa.contains("این کم‌کردن دستور پزشک نیست"))
        assertEquals(6.0, dec.overlapRapidUnits!!, 0.001)
        assertEquals(t("2026-01-12T11:47"), dec.overlapRapidAtMs)
    }

    @Test fun postMealWithoutOverlapKeepsDoctorFormula() {
        val lunchOnly = listOf(
            injected("lunch-1", "2026-01-12T13:16", MealKey.LUNCH, 9.0),
        )
        val dec = decidePostMealCorrection(
            239.0, t("2026-01-12T15:33"), lunchOnly, dose,
        )
        assertEquals(PostMealCorrectionOutcome.INJECT, dec.outcome)
        assertEquals(2.0, dec.formulaUnits, 0.001)
        assertEquals(2.0, dec.suggestedUnits, 0.001)
        assertEquals(0.0, dec.deductionUnits, 0.001)
        assertNull(dec.activeInsulin)
        // Higher glucose: formula is never zeroed by active insulin.
        val high = decidePostMealCorrection(
            310.0, t("2026-01-12T15:33"), lunchOnly, dose,
        )
        assertEquals(3.0, high.formulaUnits, 0.001)
        assertEquals(3.0, high.suggestedUnits, 0.001)
        // High glucose WITH overlap drops exactly one step.
        val highOverlap = decidePostMealCorrection(
            400.0, t("2026-01-12T15:33"), todayEntries(), dose,
        )
        assertEquals(4.0, highOverlap.formulaUnits, 0.001)
        assertEquals(3.0, highOverlap.suggestedUnits, 0.001)
        assertEquals(1.0, highOverlap.deductionUnits, 0.001)
    }

    @Test fun overlapBoundaryIs120Minutes() {
        // Exactly 120 min before lunch: no overlap, formula stands.
        val at120 = decidePostMealCorrection(
            239.0, t("2026-01-12T15:33"),
            listOf(
                injected("s", "2026-01-12T11:16", MealKey.SNACK, 6.0),
                injected("l", "2026-01-12T13:16", MealKey.LUNCH, 9.0),
            ),
            dose,
        )
        assertEquals(2.0, at120.suggestedUnits, 0.001)
        assertEquals(0.0, at120.deductionUnits, 0.001)
        // 119 min before lunch: overlap, one step less.
        val at119 = decidePostMealCorrection(
            239.0, t("2026-01-12T15:33"),
            listOf(
                injected("s", "2026-01-12T11:17", MealKey.SNACK, 6.0),
                injected("l", "2026-01-12T13:16", MealKey.LUNCH, 9.0),
            ),
            dose,
        )
        assertEquals(1.0, at119.suggestedUnits, 0.001)
        assertEquals(1.0, at119.deductionUnits, 0.001)
    }

    @Test fun mainMealAtOrAfter120MinutesIsUnchanged() {
        fun lunchWithPrior(priorAt: String) = calculateDose(
            glucose = 140.0, foodUnits = 11.26 / 1.7,
            meal = MealKey.LUNCH, s = dose,
            ctx = DoseContext(
                entryMs = t("2026-01-12T13:16"),
                lastRapid = RapidDose(6.0, t(priorAt)),
                recentRapids = listOf(RapidDose(6.0, t(priorAt))),
            ),
        )
        val at120 = lunchWithPrior("2026-01-12T11:16")
        assertEquals(11.0, at120.suggestedUnits, 0.001)
        assertNull(at120.activeInsulin)
        val at150 = lunchWithPrior("2026-01-12T10:46")
        assertEquals(11.0, at150.suggestedUnits, 0.001)
        assertNull(at150.activeInsulin)
        // 119 min: active part comes off the raw dose.
        val at119 = lunchWithPrior("2026-01-12T11:17")
        assertEquals(10.0, at119.suggestedUnits, 0.001)
        assertTrue((at119.activeInsulin ?: 0.0) > 0.0)
    }

    @Test fun overlapCorrectionNeverDropsBelowOneStep() {
        // Formula 1u with overlap: floor keeps 1u.
        val one = decidePostMealCorrection(
            200.0, t("2026-01-12T15:33"), todayEntries(), dose,
        )
        assertEquals(1.0, one.formulaUnits, 0.001)
        assertEquals(1.0, one.suggestedUnits, 0.001)
        assertEquals(0.0, one.deductionUnits, 0.001)
        assertEquals(PostMealCorrectionOutcome.INJECT, one.outcome)
        // Formula rounds to zero: stays zero, never raised to 1u.
        val zero = decidePostMealCorrection(
            170.0, t("2026-01-12T15:33"), todayEntries(), dose,
        )
        assertEquals(0.0, zero.formulaUnits, 0.001)
        assertEquals(0.0, zero.suggestedUnits, 0.001)
        assertEquals(
            PostMealCorrectionOutcome.NO_INJECT_ROUNDED_ZERO, zero.outcome,
        )
    }

    @Test fun mergedCorrectionKeepsOverlapReduction() {
        // Correction card said formula 2 -> final 1; merging into
        // snack food (raw food+correction rounds to 3) must give 2,
        // not resurrect the full correction as 3.
        val snack = calculateDose(
            glucose = 239.0, foodUnits = 1.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(
                entryMs = t("2026-01-12T15:33"),
                lastRapid = RapidDose(9.0, t("2026-01-12T13:16")),
                recentRapids = listOf(
                    RapidDose(9.0, t("2026-01-12T13:16")),
                    RapidDose(6.0, t("2026-01-12T11:47")),
                ),
                mergedCorrection = true,
                mergedCorrectionDeductionUnits = 1.0,
                mergedCorrectionActiveInsulin = 1.68,
            ),
        )
        assertEquals(3.0, snack.normalFinalUnits, 0.001)
        assertEquals(3.0, snack.formulaUnits, 0.001)
        assertEquals(2.0, snack.suggestedUnits, 0.001)
        assertEquals(1.68, snack.activeInsulin!!, 0.001)
        assertTrue(snack.reasonFa.contains("دستور پزشک نیست"))
        // Same for a merged main meal.
        val lunch = calculateDose(
            glucose = 239.0, foodUnits = 1.0, meal = MealKey.LUNCH,
            s = dose,
            ctx = DoseContext(
                entryMs = t("2026-01-12T15:33"),
                lastRapid = RapidDose(9.0, t("2026-01-12T13:16")),
                recentRapids = listOf(
                    RapidDose(9.0, t("2026-01-12T13:16")),
                ),
                mergedCorrection = true,
                mergedCorrectionDeductionUnits = 1.0,
                mergedCorrectionActiveInsulin = 1.68,
            ),
        )
        assertEquals(2.0, lunch.suggestedUnits, 0.001)
        // Merged without overlap deduction is unchanged.
        val plain = calculateDose(
            glucose = 239.0, foodUnits = 1.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(
                entryMs = t("2026-01-12T15:33"),
                lastRapid = RapidDose(9.0, t("2026-01-12T13:16")),
                recentRapids = listOf(
                    RapidDose(9.0, t("2026-01-12T13:16")),
                ),
                mergedCorrection = true,
            ),
        )
        assertEquals(3.0, plain.suggestedUnits, 0.001)
    }

    @Test fun standaloneCorrectionFormulaShownNotActionable() {
        val dec = decideStandaloneCorrection(
            239.0, t("2026-01-12T15:33"), emptyList(), dose, 1.7, "",
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, dec.outcome)
        assertEquals(2.0, dec.formulaUnits, 0.001)
        assertEquals(0.0, dec.suggestedUnits, 0.001)
        assertEquals(0.0, dec.deductionUnits, 0.001)
    }

    @Test fun spacingWarningTimelyThenStale() {
        // Right after lunch the overlap still matters: card shows.
        val timely = todaySummary(
            todayEntries(), t("2026-01-12T13:30"),
        ).injectionWarningFa
        assertTrue(timely != null)
        assertTrue(timely!!.contains("۸۹"))
        assertTrue(timely.contains("خودش پاک می‌شود"))
        // 15:34 witness: first dose has ~0.02u left and over 2 h
        // passed since lunch — the card must be gone.
        assertNull(todaySummary(
            todayEntries(), t("2026-01-12T15:34"),
        ).injectionWarningFa)
        // Even inside 2 h, a correction decision after the pair
        // supersedes the spacing card (no duplicate cards).
        val correction = LogEntry(
            id = "corr-1", clientMutationId = "corr-1",
            kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = t("2026-01-12T15:33"), meal = MealKey.LUNCH,
            finalUnits = 1.0,
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
            correctionForEntryKey = "lunch-1",
            previousRapidUnits = 9.0,
            previousRapidAtMs = t("2026-01-12T13:16"),
        )
        assertNull(todaySummary(
            todayEntries() + correction, t("2026-01-12T15:34"),
        ).injectionWarningFa)
        val earlyCorrection = correction.copy(
            occurredAtMs = t("2026-01-12T14:30"),
        )
        assertNull(todaySummary(
            todayEntries() + earlyCorrection, t("2026-01-12T14:35"),
        ).injectionWarningFa)
    }

    @Test fun pendingCorrectionHasNoDuplicateWarning() {
        val correction = LogEntry(
            id = "corr-1", clientMutationId = "corr-1",
            kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = t("2026-01-12T15:33"), meal = MealKey.LUNCH,
            finalUnits = 1.0,
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
            correctionForEntryKey = "lunch-1",
            previousRapidUnits = 9.0,
            previousRapidAtMs = t("2026-01-12T13:16"),
        )
        // Meal dose 137 min earlier is inside the 3 h duplicate
        // window, yet no duplicate alarm for its own correction.
        assertEquals(
            false,
            pendingDuplicateWarning(correction, todayEntries(), 3.0),
        )
        // Another rapid AFTER the meal does warn.
        val extra = injected(
            "extra", "2026-01-12T14:30", MealKey.SNACK, 2.0,
        )
        assertEquals(
            true,
            pendingDuplicateWarning(
                correction, todayEntries() + extra, 3.0,
            ),
        )
        // test71: a planned pending MAIN meal 90+ min after a
        // different meal is the routine next meal (lunch 13:03
        // after breakfast 11:00 parked unsaved on 2027-01-01);
        // no duplicate warning for its proposed-dose confirm.
        val plainMeal = LogEntry(
            id = "dinner-1", clientMutationId = "dinner-1",
            kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = t("2026-01-12T15:33"), meal = MealKey.DINNER,
            finalUnits = 5.0,
        )
        assertEquals(
            false,
            pendingDuplicateWarning(plainMeal, todayEntries(), 3.0),
        )
        // Same meal kind inside the window still warns.
        val sameMeal = plainMeal.copy(meal = MealKey.LUNCH)
        assertEquals(
            true,
            pendingDuplicateWarning(sameMeal, todayEntries(), 3.0),
        )
    }

    @Test fun spacingWarningShowsPairTotalNotFirstDoseOnly() {
        // 2026-12-31 witness: 7u breakfast 10:03, 7u snack
        // 11:44 (server occurred time; confirmation 11:47),
        // glucose 179 at 12:43, card seen 12:46. Quadratic 4 h
        // model: first 7x(77/240)^2=0.72, second
        // 7x(178/240)^2=3.85, total 4.57. The old card printed
        // only 0.7 as if that were all active insulin.
        val pair = listOf(
            injected("bf", "2026-01-12T10:03", MealKey.BREAKFAST, 7.0),
            injected("sn", "2026-01-12T11:44", MealKey.SNACK, 7.0),
        )
        val warning = todaySummary(
            pair, t("2026-01-12T12:46"),
        ).injectionWarningFa!!
        assertTrue(warning.contains("۱۰۱"))
        assertTrue(warning.contains("مجموع اثرشان"))
        assertTrue(warning.contains("۴٫۶"))
        // Correction arithmetic for the same moment stays plain:
        // (179-150)/100x2 = 0.58 -> 1u, merged with lunch, and
        // no separate correction is suggested by this card.
        assertEquals(
            1.0,
            roundDoctor(0.58, 1.0, 179.0, 150.0),
            0.001,
        )
    }

    @Test fun notInjectedCorrectionDoesNotHidePairTotal() {
        val pair = listOf(
            injected("bf", "2026-01-12T10:03", MealKey.BREAKFAST, 7.0),
            injected("sn", "2026-01-12T11:44", MealKey.SNACK, 7.0),
            LogEntry(
                id = "corr", clientMutationId = "corr",
                kind = EntryKind.MEAL, status = "not_injected",
                occurredAtMs = t("2026-01-12T12:10"),
                meal = MealKey.BREAKFAST, finalUnits = 1.0,
                dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
                correctionForEntryKey = "bf",
            ),
        )
        val warning = todaySummary(
            pair, t("2026-01-12T12:46"),
        ).injectionWarningFa
        assertTrue(warning != null && warning.contains("۴٫۶"))
    }

    @Test fun spacingWarningAtExactly120Gap() {
        // DeepSeek review: at exactly 120 min the first dose still
        // has a quarter of its effect; the warning shows while it
        // is fresh, then ends by the same lifecycle rules.
        val pair = listOf(
            injected("a", "2026-01-12T11:16", MealKey.SNACK, 6.0),
            injected("b", "2026-01-12T13:16", MealKey.LUNCH, 9.0),
        )
        assertTrue(todaySummary(
            pair, t("2026-01-12T13:30"),
        ).injectionWarningFa != null)
        assertNull(todaySummary(
            pair, t("2026-01-12T15:34"),
        ).injectionWarningFa)
    }
}
