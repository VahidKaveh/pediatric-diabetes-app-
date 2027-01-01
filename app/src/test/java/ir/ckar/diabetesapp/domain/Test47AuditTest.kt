package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/* test47: scenario tests for audit reports 1/2 (dose + food).
   Synthetic data only. */
class Test47AuditTest {
    private fun at(w: String) = tehranWallToMs(w)!!
    private val dose = DoseSettings(
        coefficients = mapOf(
            MealKey.BREAKFAST to 2.0, MealKey.LUNCH to 2.0,
            MealKey.DINNER to 2.0, MealKey.SNACK to 1.5,
        ),
    )

    private fun meal(
        id: String, w: String, key: MealKey = MealKey.LUNCH,
        units: Double = 8.0, glucose: Double = 200.0,
        status: String = "injected",
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        meal = key, status = status, occurredAtMs = at(w),
        glucose = glucose, foodUnits = 4.0,
        actualUnits = units, finalUnits = units,
        items = listOf(EntryItem("غذا", "", "rice", 1.0)),
    )

    @Test fun separateCorrectionCoefficientNeverChangesFormula() {
        val bad = dose.copy(correctionCoefficient = 5.0)
        val r = calculateDose(230.0, 2.0, MealKey.LUNCH, bad,
            DoseContext(entryMs = at("2027-01-10T12:00")))
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.0)
        val post = decidePostMealCorrection(
            210.0, at("2027-01-10T14:00"),
            listOf(meal("l", "2027-01-10T12:00")), bad)
        assertEquals(PostMealCorrectionOutcome.BLOCKED, post.outcome)
        val solo = decideStandaloneCorrection(
            250.0, at("2027-01-10T15:00"), emptyList(), bad, 1.5, "")
        assertEquals(PostMealCorrectionOutcome.BLOCKED, solo.outcome)
    }

    @Test fun mergedCorrectionReusesRawWithMealCoefficient() {
        /* Lunch coeff 2, glucose 210 at 14:00: raw correction 1.2.
           Snack coeff 1.5 + 1 food unit must total raw 2.7 -> 3,
           never rebuild correction as 0.9 -> total 2.4 -> 2. */
        val r = calculateDose(210.0, 1.0, MealKey.SNACK, dose,
            DoseContext(
                entryMs = at("2027-01-10T14:00"),
                mergedCorrection = true,
                mergedCorrectionRawUnits = 1.2,
                mergedCorrectionEntryId = "corr-1",
            ))
        assertEquals(1.2, r.correction, 1e-9)
        assertEquals(3.0, r.suggestedUnits, 0.0)
    }

    @Test fun pendingBlocksMainMealPositiveDose() {
        val r = calculateDose(200.0, 4.0, MealKey.LUNCH, dose,
            DoseContext(
                entryMs = at("2027-01-10T12:00"),
                pendingInsulin = true,
                pendingInsulinAtMs = at("2027-01-10T11:50"),
            ))
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.0)
    }

    @Test fun correctionAlreadyGivenBlocksSnack() {
        val r = calculateDose(210.0, 2.0, MealKey.SNACK, dose,
            DoseContext(
                entryMs = at("2027-01-10T14:02"),
                correctionAlreadyGiven = true,
                lastRapid = RapidDose(1.0, at("2027-01-10T14:00")),
                recentRapids = listOf(
                    RapidDose(1.0, at("2027-01-10T14:00"))),
            ))
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.0)
    }

    @Test fun standaloneNeverActionableEvenBedtimeLabelAtNight() {
        val night = decideStandaloneCorrection(
            250.0, at("2027-01-11T03:00"), emptyList(), dose, 1.5,
            "قبل خواب")
        assertEquals(PostMealCorrectionOutcome.BLOCKED, night.outcome)
        assertEquals(0.0, night.suggestedUnits, 0.0)
        val day = decideStandaloneCorrection(
            250.0, at("2027-01-10T15:00"), emptyList(), dose, 1.5, "")
        assertEquals(PostMealCorrectionOutcome.BLOCKED, day.outcome)
        assertEquals(0.0, day.suggestedUnits, 0.0)
        assertTrue(day.formulaUnits > 0)
        assertTrue(day.reasonFa.contains("خانواده"))
    }

    @Test fun zeroFoodSnackCorrectionNonActionable() {
        val r = calculateDose(250.0, 0.0, MealKey.SNACK, dose,
            DoseContext(entryMs = at("2027-01-10T15:00")))
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.0)
    }

    @Test fun staleManualPostMealBlockedAndIllnessByWallClock() {
        val lunch = meal("l", "2027-01-10T12:00")
        val stale = decidePostMealCorrection(
            250.0, at("2027-01-10T14:00"), listOf(lunch), dose,
            wallNowMs = at("2027-01-10T18:00"))
        assertEquals(PostMealCorrectionOutcome.BLOCKED, stale.outcome)
        val sick = LogEntry(
            id = "s", clientMutationId = "s", kind = EntryKind.GLUCOSE,
            status = "done", occurredAtMs = at("2027-01-10T13:30"),
            glucose = 220.0, sickDay = true)
        val ill = decidePostMealCorrection(
            250.0, at("2027-01-10T14:00"), listOf(lunch, sick), dose,
            wallNowMs = at("2027-01-10T14:05"))
        assertEquals(PostMealCorrectionOutcome.BLOCKED, ill.outcome)
    }

    @Test fun postMealSameMinuteOtherRapidBlocks() {
        val lunch = meal("l", "2027-01-10T12:00")
        val other = meal("o", "2027-01-10T12:00", MealKey.SNACK, 2.0)
        val d = decidePostMealCorrection(
            260.0, at("2027-01-10T14:00"), listOf(lunch, other), dose)
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
    }

    @Test fun unresolvedKetoneStaysActionableBelowThreshold() {
        val d = decideKetone(KetoneDecisionInput(
            glucose = 180.0, nowMs = at("2027-01-10T12:20"),
            threshold = 250.0,
            priorReadings = listOf(KetoneReadingLite(
                300.0, at("2027-01-10T12:00"), "large")),
        ))
        assertTrue(d.level != KetoneLevel.NONE)
        val closed = decideKetone(KetoneDecisionInput(
            glucose = 180.0, nowMs = at("2027-01-10T13:20"),
            threshold = 250.0,
            priorReadings = listOf(
                KetoneReadingLite(300.0, at("2027-01-10T12:00"), "large"),
                KetoneReadingLite(200.0, at("2027-01-10T13:00"), "negative"),
            ),
        ))
        assertEquals(KetoneLevel.NONE, closed.level)
    }

    @Test fun ketoneEpisodeBreaksAcrossDays() {
        val d = decideKetone(KetoneDecisionInput(
            glucose = 280.0, nowMs = at("2027-01-11T12:00"),
            threshold = 250.0,
            priorReadings = listOf(KetoneReadingLite(
                270.0, at("2027-01-10T12:00"))),
        ))
        assertTrue(d.level != KetoneLevel.TEST_NOW &&
            d.level != KetoneLevel.URGENT)
    }

    @Test fun nestedHypoReadingTodayDoesNotLowerBasal() {
        // C54-08: nested hypo readings are not fasting evidence.
        val hypo = LogEntry(
            id = "h", clientMutationId = "h", kind = EntryKind.HYPO,
            status = "done", occurredAtMs = at("2027-01-10T23:50"),
            glucose = 64.0,
            readings = listOf(
                HypoReading(64.0, at("2027-01-10T23:50")),
                HypoReading(75.0, at("2027-01-11T00:05")),
            ),
        )
        val eff = effectiveBasalToday(
            listOf(hypo), dose.copy(basalUnits = 22.0),
            DoctorTitrationSettings(), at("2027-01-11T10:00"))
        assertFalse(eff.reduced)
        assertEquals(22.0, eff.units, 0.0)
    }

    @Test fun coefficientWatchIgnores45MinuteReadings() {
        val entries = mutableListOf<LogEntry>()
        listOf("2027-01-08", "2027-01-09", "2027-01-10").forEachIndexed {
                i, day ->
            entries += meal("m$i", "${day}T12:00")
                .copy(coefficient = 2.0)
            entries += LogEntry(
                id = "g$i", clientMutationId = "g$i",
                kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = at("${day}T12:45"), glucose = 170.0,
                label = "دو ساعت بعد غذا")
        }
        val w = coefficientWatch(
            entries, dose, 2.0, DoctorTitrationSettings(),
            at("2027-01-10T15:00"))
        assertTrue(w == null || w.streak < 3)
    }

    @Test fun foodUnitsFromExactCarbsNoIntermediateRounding() {
        val peanuts = FoodBank.ITEMS.first { it.id == "peanuts" }
        /* 45.3 g = factor 1.51; exact 7.55/15. */
        assertEquals(7.55 / 15, effectiveFoodUnits(peanuts, 1.51), 1e-9)
        val candy = FoodBank.ITEMS.first { it.id == "sugarfree-candy" }
        assertEquals(0.4, effectiveFoodUnits(candy, 1.0), 1e-9)
        val milk = FoodBank.ITEMS.first { it.id == "milk" }
        assertEquals(0.8, effectiveFoodUnits(milk, 1.0), 1e-9)
        assertEquals(1.6, effectiveFoodUnits(milk, 2.0), 1e-9)
    }

    @Test fun dolmehHouseholdAmountIsSixPieces() {
        val dolmeh = FoodBank.ITEMS.first { it.id == "dolmeh" }
        assertEquals("عدد", customaryUnitOf(dolmeh).labelFa)
        assertEquals(1.0 / 6, customaryUnitOf(dolmeh).step, 1e-9)
        assertEquals(6.0, customaryAmountOf(dolmeh, 1.0), 1e-9)
        assertEquals(3.0, customaryAmountOf(dolmeh, 0.5), 1e-9)
    }

    @Test fun pendingClosedOnlyByExplicitIdentity() {
        val pending = LogEntry(
            id = "c1", clientMutationId = "c1", kind = EntryKind.MEAL,
            meal = MealKey.SNACK, status = "pending",
            occurredAtMs = at("2027-01-10T16:00"), glucose = 210.0,
            glucoseMeasuredAtMs = at("2027-01-10T16:00"),
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
            correctionForEntryKey = "lunch")
        val otherTest = meal("s", "2027-01-10T16:10", MealKey.SNACK, 2.0)
            .copy(glucose = 210.0,
                glucoseMeasuredAtMs = at("2027-01-10T16:08"),
                mergedCorrection = true)
        assertTrue(pending.pendingClosedBy(listOf(otherTest)) == null)
        val linked = otherTest.copy(mergedCorrectionEntryId = "c1")
        assertTrue(pending.pendingClosedBy(listOf(linked)) != null)
    }

    @Test fun fatExtraNotDialableAsks() {
        val s = dose.copy(fatProtein = FatProteinSettings(
            enabled = true, doseAdjustmentEnabled = true,
            doctorConfirmed = true, extraInsulinUnits = 0.1))
        val r = calculateDose(140.0, 2.0, MealKey.SNACK, s,
            DoseContext(entryMs = at("2027-01-10T15:00"),
                fatProteinHigh = true))
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.0)
    }

    @Test fun glucoseAgeMessageExactFreshness() {
        val measured = at("2027-01-10T15:00")
        val state = snackFlowState(
            0.0, false, LastGlucoseReading(160.0, measured),
            measured + 30 * 60000L + 24000L, carbsG = 0.0)
        assertTrue(snackFlowMessageFa(state).contains("کهنه"))
    }

    @Test fun mealGuidanceNewerReadingSupersedesTwoHourHigh() {
        val entries = listOf(
            LogEntry(id = "g1", clientMutationId = "g1",
                kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = at("2027-01-10T14:00"), glucose = 200.0,
                label = "دو ساعت بعد غذا"),
            LogEntry(id = "g2", clientMutationId = "g2",
                kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = at("2027-01-10T14:30"), glucose = 120.0,
                label = ""),
        )
        val g = computeMealGuidance(
            at("2027-01-10T14:35"), MealKey.SNACK, entries, dose)
        assertTrue(g == null || g.titleFa != "قند بالاست")
    }

    @Test fun fatProteinNaNAndLateText() {
        val summary = summarizeFatProtein(
            listOf(FatProteinItemInput(
                name = "x", fatPerReferenceG = 30.0,
                proteinPerReferenceG = 10.0, factor = 1.0,
                tipFa = "tip", tipDone = true,
                tipFatReduction = Double.NaN,
                tipProteinReduction = Double.NaN)),
            FatProteinSettings(enabled = true, lateCheckMinutes = 240),
        )
        assertTrue(summary.messageFa.contains("۴"))
    }
}
