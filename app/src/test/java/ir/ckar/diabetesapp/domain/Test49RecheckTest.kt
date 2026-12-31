package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.integration.normalizeGlucoseLabel
import ir.ckar.diabetesapp.sync.InMemoryQueueStore
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.TransportOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/* test49: exact scenarios from strong-audit recheck reports. */
class Test49RecheckTest {
    private fun at(w: String) = tehranWallToMs(w)!!
    private val dose2 = DoseSettings(
        coefficients = MealKey.entries.associateWith { 2.0 },
    )

    private fun meal(
        id: String, w: String, key: MealKey = MealKey.LUNCH,
        glucose: Double = 200.0, units: Double = 5.0,
        status: String = "injected",
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        meal = key, status = status, occurredAtMs = at(w),
        glucose = glucose, foodUnits = 2.0,
        actualUnits = units, finalUnits = units, coefficient = 2.0,
    )

    private fun glucose(
        id: String, w: String, value: Double, label: String = "",
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = at(w), glucose = value,
        label = label,
    )

    @Test fun mergedCardOvertakenByOtherRapidAsks() {
        // Card 14:00, other rapid 14:05, merge with snack 14:10.
        val r = calculateDose(
            230.0, 1.0, MealKey.SNACK, dose2,
            DoseContext(
                entryMs = at("2027-01-10T14:10"),
                mergedCorrection = true,
                mergedCorrectionRawUnits = 1.6,
                mergedCorrectionEntryId = "corr-1",
                mergedCorrectionDecidedAtMs = at("2027-01-10T14:00"),
                lastRapid = RapidDose(2.0, at("2027-01-10T14:05")),
                recentRapids = listOf(
                    RapidDose(2.0, at("2027-01-10T14:05"))),
                wallNowMs = at("2027-01-10T14:10"),
            ),
        )
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.001)
        // Same for a main meal merge.
        val m = calculateDose(
            230.0, 2.0, MealKey.DINNER, dose2,
            DoseContext(
                entryMs = at("2027-01-10T14:10"),
                mergedCorrection = true,
                mergedCorrectionRawUnits = 1.6,
                mergedCorrectionEntryId = "corr-1",
                mergedCorrectionDecidedAtMs = at("2027-01-10T14:00"),
                lastRapid = RapidDose(2.0, at("2027-01-10T14:05")),
                recentRapids = listOf(
                    RapidDose(2.0, at("2027-01-10T14:05"))),
                wallNowMs = at("2027-01-10T14:10"),
            ),
        )
        assertEquals(DoseOutcome.ASK, m.outcome)
        // Invalidated flag alone also asks.
        val inv = calculateDose(
            230.0, 1.0, MealKey.SNACK, dose2,
            DoseContext(
                entryMs = at("2027-01-10T14:10"),
                mergedCorrection = true,
                mergedCorrectionRawUnits = 1.6,
                mergedCorrectionEntryId = "corr-1",
                mergedCorrectionInvalidated = true,
            ),
        )
        assertEquals(DoseOutcome.ASK, inv.outcome)
    }

    @Test fun queueFailedCorrectionBlocksSecondCorrection() {
        val lunch = meal("lunch", "2027-01-10T12:00")
        val failedCorr = meal(
            "corr", "2027-01-10T14:00", units = 1.0,
        ).copy(
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
            correctionForEntryKey = "lunch", queueFailed = true,
            foodUnits = 0.0,
        )
        val d = decidePostMealCorrection(
            230.0, at("2027-01-10T14:05"),
            listOf(lunch, failedCorr), dose2,
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
    }

    @Test fun unverifiedImportedRapidAsksAndBlocks() {
        val r = calculateDose(
            230.0, 2.0, MealKey.DINNER, dose2,
            DoseContext(
                entryMs = at("2027-01-10T19:30"),
                unverifiedRecentRapid = true,
            ),
        )
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.001)
        val lunch = meal("lunch", "2027-01-10T12:00")
        val imported = meal("imp", "2027-01-10T13:30", MealKey.SNACK)
            .copy(unverifiedImport = true)
        val d = decidePostMealCorrection(
            230.0, at("2027-01-10T14:00"),
            listOf(lunch, imported), dose2,
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
    }

    @Test fun noInsulinDinnerStillHasTwoHourCorrection() {
        val dinner = meal(
            "dinner", "2027-01-10T19:30", MealKey.DINNER,
            status = "no_insulin", units = 0.0,
        ).copy(actualUnits = null, finalUnits = 0.0)
        val d = decidePostMealCorrection(
            230.0, at("2027-01-10T21:30"), listOf(dinner), dose2,
        )
        assertEquals(PostMealCorrectionOutcome.INJECT, d.outcome)
        assertEquals("dinner", d.mealEntryKey)
    }

    @Test fun explicitMergeLinkClosesLateLegacyValueDoesNot() {
        val pending = meal(
            "corr", "2027-01-10T14:00", status = "pending",
            units = 1.0,
        ).copy(
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
            correctionForEntryKey = "lunch", foodUnits = 0.0,
            glucoseMeasuredAtMs = at("2027-01-10T14:00"),
        )
        // Other phone merged it 6 hours later: explicit id closes.
        val mergedLate = meal(
            "snack", "2027-01-10T20:00", MealKey.SNACK, units = 4.0,
        ).copy(mergedCorrection = true, mergedCorrectionEntryId = "corr")
        assertNotNull(pending.pendingClosedBy(listOf(pending, mergedLate)))
        assertTrue(
            listOf(pending, mergedLate).openPendingMeals().isEmpty())
        // Legacy: same value, measured 10 min apart = other test.
        val legacy = meal(
            "snack2", "2027-01-10T14:12", MealKey.SNACK, units = 4.0,
        ).copy(
            mergedCorrection = true,
            glucoseMeasuredAtMs = at("2027-01-10T14:10"),
        )
        assertNull(pending.pendingClosedBy(listOf(pending, legacy)))
    }

    @Test fun unresolvedLargeKetoneOutranksIllnessAndNoGlucose() {
        val prior = listOf(
            KetoneReadingLite(300.0, at("2027-01-10T10:00"), "large"))
        val sick = decideKetone(KetoneDecisionInput(
            glucose = 180.0, nowMs = at("2027-01-10T11:00"),
            priorReadings = prior, sick = true,
            symptoms = listOf(KetoneSymptom.FEVER),
        ))
        assertEquals(KetoneLevel.URGENT, sick.level)
        val noGlucose = decideKetone(KetoneDecisionInput(
            glucose = null, nowMs = at("2027-01-10T11:00"),
            priorReadings = prior,
        ))
        assertEquals(KetoneLevel.URGENT, noGlucose.level)
    }

    @Test fun normalCheckFromNoInsulinMealBreaksTitrationStreak() {
        fun m(id: String, w: String, key: MealKey, status: String) =
            meal(id, w, key, status = status).copy(coefficient = 1.5)
        val entries = listOf(
            m("d1", "2027-01-10T19:30", MealKey.DINNER, "injected"),
            glucose("p1", "2027-01-10T21:30", 279.0, "دو ساعت بعد غذا"),
            m("b1", "2027-01-11T09:30", MealKey.BREAKFAST, "injected"),
            glucose("p2", "2027-01-11T11:30", 310.0, "دو ساعت بعد غذا"),
            m("l1", "2027-01-11T13:30", MealKey.LUNCH, "no_insulin"),
            glucose("p3", "2027-01-11T15:30", 140.0, "دو ساعت بعد غذا"),
            m("d2", "2027-01-11T19:30", MealKey.DINNER, "injected"),
            glucose("p4", "2027-01-11T21:30", 260.0, "دو ساعت بعد غذا"),
        )
        val watch = coefficientWatch(
            entries, DoseSettings(), 1.5, DoctorTitrationSettings(),
            at("2027-01-11T21:31"),
        )
        assertNull(watch)
        assertTrue(titrationProposals(
            entries, DoseSettings(), 1.5, DoctorTitrationSettings(),
            at("2027-01-11T21:31"),
        ).none { it.kind == TitrationKind.COEFFICIENT_UP })
    }
}
