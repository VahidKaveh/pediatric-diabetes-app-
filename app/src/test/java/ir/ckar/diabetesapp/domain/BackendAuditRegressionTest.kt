package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests from the 2026-01-12 backend/medical logic audit.
 * Synthetic data only — no real patient/family records.
 */
class BackendAuditRegressionTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    private fun glucose(
        id: String,
        w: String,
        v: Double,
        label: String = "",
        sick: Boolean = false,
        symptoms: List<String> = emptyList(),
        ketone: String? = null,
    ) = LogEntry(
        id = id,
        clientMutationId = id,
        kind = EntryKind.GLUCOSE,
        status = "done",
        occurredAtMs = t(w),
        glucose = v,
        label = label,
        sickDay = sick,
        symptoms = symptoms,
        ketoneResult = ketone,
    )

    private fun meal(
        id: String,
        w: String,
        key: MealKey,
        coeff: Double?,
        units: Double = 6.0,
        status: String = "injected",
        sick: Boolean = false,
        fever: Boolean = false,
    ) = LogEntry(
        id = id,
        clientMutationId = id,
        kind = EntryKind.MEAL,
        status = status,
        occurredAtMs = t(w),
        meal = key,
        glucose = 190.0,
        foodUnits = 4.0,
        actualUnits = if (status == "injected") units else null,
        finalUnits = units,
        coefficient = coeff,
        sickDay = sick,
        snackContext = SnackContext(illness = sick, fever = fever),
    )

    @Test
    fun food16PlusGlucose310Is480RoundsTo5SingleInjection() {
        val result = calculateDose(
            glucose = 310.0,
            foodUnits = 1.6,
            meal = MealKey.LUNCH,
            s = DoseSettings(),
            ctx = DoseContext(entryMs = t("2026-01-12T13:00")),
        )
        assertEquals(DoseOutcome.NORMAL, result.outcome)
        assertEquals(2.4, result.foodInsulin, 0.001)
        assertEquals(2.40, result.correction, 0.001)
        assertEquals(4.80, result.raw, 0.001)
        assertEquals(5.0, result.suggestedUnits, 0.001)
        assertTrue(result.roundedUp)

        // Merged correction with snack food also rounds once together to 5.
        val merged = calculateDose(
            glucose = 310.0,
            foodUnits = 1.6,
            meal = MealKey.SNACK,
            s = DoseSettings(),
            ctx = DoseContext(
                entryMs = t("2026-01-12T13:00"),
                lastRapid = RapidDose(4.0, t("2026-01-12T10:30")),
                recentRapids = listOf(RapidDose(4.0, t("2026-01-12T10:30"))),
                mergedCorrection = true,
            ),
        )
        assertEquals(DoseOutcome.NORMAL, merged.outcome)
        assertEquals(4.80, merged.raw, 0.001)
        assertEquals(5.0, merged.suggestedUnits, 0.001)
    }

    @Test
    fun unifiedCorrectionFormulaParityAcrossAllPaths() {
        val dose = DoseSettings()
        val expectedRaw = computeCorrectionRaw(310.0, 150.0, 100.0, 1.5)
        assertEquals(2.40, expectedRaw, 0.001)
        assertEquals(0.0, computeCorrectionRaw(150.0, 150.0, 100.0, 1.5), 0.0)
        assertEquals(0.0, computeCorrectionRaw(120.0, 150.0, 100.0, 1.5), 0.0)
        assertEquals(0.0, computeCorrectionRaw(310.0, 150.0, 0.0, 1.5), 0.0)

        val mealRes = calculateDose(
            310.0, 0.0, MealKey.DINNER, dose,
            DoseContext(entryMs = t("2026-01-12T19:00")),
        )
        val bf = meal("bf-1", "2026-01-12T10:00", MealKey.BREAKFAST, 1.5)
        val postMeal = decidePostMealCorrection(
            310.0, t("2026-01-12T12:00"), listOf(bf), dose,
        )
        val standalone = decideStandaloneCorrection(
            310.0, t("2026-01-12T15:00"), emptyList(), dose, 1.5, "",
        )
        assertEquals(expectedRaw, mealRes.correction, 0.001)
        assertEquals(expectedRaw, postMeal.rawCorrection, 0.001)
        assertEquals(expectedRaw, standalone.rawCorrection, 0.001)
        assertEquals(0.0, mealRes.suggestedUnits, 0.001)
        assertEquals(2.0, postMeal.suggestedUnits, 0.001)
        // test47: standalone is non-actionable; formula shown only.
        assertEquals(0.0, standalone.suggestedUnits, 0.001)
        assertEquals(2.0, standalone.formulaUnits, 0.001)

        // Exact half (family rule, NOT doctor rule): 180 -> down, 181 -> up.
        assertEquals(2.0, roundDoctor(2.5, 1.0, 180.0), 0.001)
        assertEquals(3.0, roundDoctor(2.5, 1.0, 181.0), 0.001)
    }

    @Test
    fun postMealCorrectionBlockedByIllnessSymptomsOrLargeKetone() {
        val bf = meal("bf-ill", "2026-01-12T10:00", MealKey.BREAKFAST, 1.5)
        val now = t("2026-01-12T12:00")
        val dose = DoseSettings()

        // Current symptoms/illness passed directly
        val illNow = decidePostMealCorrection(
            310.0, now, listOf(bf), dose, illnessNow = true,
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, illNow.outcome)
        assertTrue(illNow.reasonFa.contains("تب، بیماری"))

        // Current large ketone passed directly
        val ketoneNow = decidePostMealCorrection(
            310.0, now, listOf(bf), dose, ketoneNow = "large",
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, ketoneNow.outcome)
        assertTrue(ketoneNow.reasonFa.contains("کتون"))

        // Recent fever entry within 12h
        val feverMeal = meal(
            "bf-fev", "2026-01-12T10:00", MealKey.BREAKFAST, 1.5, fever = true,
        )
        val feverRecent = decidePostMealCorrection(
            310.0, now, listOf(feverMeal), dose,
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, feverRecent.outcome)

        // Recent large ketone entry within 4h
        val oldKetone = glucose(
            "ket-1", "2026-01-12T10:30", 290.0, ketone = "large",
        )
        val ketoneRecent = decidePostMealCorrection(
            310.0, now, listOf(bf, oldKetone), dose,
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, ketoneRecent.outcome)
    }

    @Test
    fun coefficientWatchHeldForFeverOnlyOrBasalChangeOnly() {
        val baseEntries = listOf(
            meal("d1", "2026-01-11T19:30", MealKey.DINNER, 1.5),
            glucose("p1", "2026-01-11T21:30", 260.0, "دو ساعت بعد غذا"),
            meal("b1", "2026-01-12T10:00", MealKey.BREAKFAST, 1.5),
            glucose("p2", "2026-01-12T12:00", 280.0, "دو ساعت بعد غذا"),
            meal("l1", "2026-01-12T13:30", MealKey.LUNCH, 1.5),
            glucose("p3", "2026-01-12T15:30", 240.0, "دو ساعت بعد غذا"),
        )
        val now = t("2026-01-12T15:31")
        val rule = DoctorTitrationSettings()

        // Fever ONLY (no basal change today) -> held
        val feverOnly = baseEntries + glucose(
            "sym", "2026-01-12T14:00", 210.0,
            sick = true, symptoms = listOf("fever"),
        )
        val wFever = coefficientWatch(
            feverOnly, DoseSettings(), 1.5, rule, now,
        )!!
        assertEquals(3, wFever.streak)
        assertTrue(wFever.heldForFeverAndBasal)
        assertFalse(wFever.proposalReady)
        assertTrue(wFever.shortFa.contains("تب"))
        assertTrue(
            titrationProposals(feverOnly, DoseSettings(), 1.5, rule, now)
                .none { it.kind == TitrationKind.COEFFICIENT_UP },
        )

        // Basal change ONLY (no fever) -> held
        val basalOnly = baseEntries + listOf(
            LogEntry(
                id = "basal-y", clientMutationId = "basal-y",
                kind = EntryKind.BASAL, status = "done",
                occurredAtMs = t("2026-01-11T11:00"), basalUnits = 21.0,
            ),
            LogEntry(
                id = "basal-t", clientMutationId = "basal-t",
                kind = EntryKind.BASAL, status = "done",
                occurredAtMs = t("2026-01-12T11:00"), basalUnits = 22.0,
            ),
        )
        val dose22 = DoseSettings().copy(basalUnits = 22.0)
        val wBasal = coefficientWatch(basalOnly, dose22, 1.5, rule, now)!!
        assertEquals(3, wBasal.streak)
        assertTrue(wBasal.heldForFeverAndBasal)
        assertFalse(wBasal.proposalReady)
        assertTrue(wBasal.shortFa.contains("لانتوس"))
        assertTrue(
            titrationProposals(basalOnly, dose22, 1.5, rule, now)
                .none { it.kind == TitrationKind.COEFFICIENT_UP },
        )
    }

    @Test
    fun coefficientWatchExcludesLegacyNoMealAndNullCoefficientMeals() {
        // C34-11/12: a legacy two-hour reading with no linked meal
        // is excluded, never counted at the current coefficient.
        val entries = listOf(
            // No linked meal at all (legacy reading)
            glucose("p0", "2026-01-10T21:30", 300.0, "دو ساعت بعد غذا"),
            // Linked meal with null coefficient
            meal("d1", "2026-01-11T19:30", MealKey.DINNER, coeff = null),
            glucose("p1", "2026-01-11T21:30", 290.0, "دو ساعت بعد غذا"),
            // Only ONE reading under current coefficient 1.5
            meal("b1", "2026-01-12T10:00", MealKey.BREAKFAST, coeff = 1.5),
            glucose("p2", "2026-01-12T12:00", 310.0, "دو ساعت بعد غذا"),
        )
        assertNull(
            coefficientWatch(
                entries, DoseSettings(), 1.5,
                DoctorTitrationSettings(), t("2026-01-12T12:01"),
            ),
        )
    }

    @Test
    fun nextStepClearsTwoHourCheckAfterHypoEventReading() {
        val lunch = meal(
            "lunch-1", "2026-01-12T13:00", MealKey.LUNCH, 1.5,
        )
        val hypoAfterLunch = LogEntry(
            id = "hypo-1",
            clientMutationId = "hypo-1",
            kind = EntryKind.HYPO,
            status = "done",
            occurredAtMs = t("2026-01-12T14:40"),
            readings = listOf(
                HypoReading(64.0, t("2026-01-12T14:40")),
                HypoReading(96.0, t("2026-01-12T14:55")),
            ),
        )
        val decision = decideNextStep(
            NextStepInput(
                nowMs = t("2026-01-12T15:10"),
                entries = listOf(lunch, hypoAfterLunch),
                basalTime = "11:00",
                bedtimeTime = "22:00",
                twoHourMinutes = 120,
                nightCheckEnabled = true,
                remindBasal = false,
            ),
        )
        assertFalse(DueKind.TWO_HOUR in decision.due)
    }

    @Test
    fun nextStepSameTimestampMealAndGlucoseDoNotCollide() {
        val sameTime = t("2026-01-12T13:00")
        val lunch1 = meal(
            "meal-a", "2026-01-12T13:00", MealKey.LUNCH, 1.5,
        )
        val mealB = LogEntry(
            id = "meal-b",
            clientMutationId = "meal-b",
            kind = EntryKind.MEAL,
            status = "injected",
            occurredAtMs = sameTime + 2 * 3600000L,
            meal = MealKey.SNACK,
            glucose = 140.0,
            foodUnits = 1.0,
            actualUnits = 1.0,
            finalUnits = 1.0,
        )
        val d = decideNextStep(
            NextStepInput(
                nowMs = sameTime + 125 * 60000L,
                entries = listOf(lunch1, mealB),
                basalTime = "11:00",
                bedtimeTime = "22:00",
                twoHourMinutes = 120,
                nightCheckEnabled = true,
                remindBasal = false,
            ),
        )
        assertFalse(DueKind.TWO_HOUR in d.due)
    }

    @Test
    fun unknownCarbsMainMealNeverDefaultsToZero() {
        val res = calculateDose(
            120.0, 0.0, MealKey.LUNCH, DoseSettings(),
            DoseContext(
                hasUnknownCarbs = true,
                entryMs = t("2026-01-12T13:00"),
            ),
        )
        assertEquals(DoseOutcome.ASK, res.outcome)
        assertEquals(0.0, res.suggestedUnits, 0.0)
        assertTrue(res.reasonFa.contains("صفر"))
    }
}
