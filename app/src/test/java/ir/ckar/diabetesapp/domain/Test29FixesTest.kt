package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/* test29 scenario tests for defects 1, 3, 4, 5 (synthetic only). */
class Test29FixesTest {
    private fun at(wall: String): Long = tehranWallToMs(wall)!!
    private val dose = DoseSettings()

    private fun mealEntry(
        id: String, wall: String, status: String, units: Double,
        meal: MealKey = MealKey.SNACK,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        meal = meal, status = status, occurredAtMs = at(wall),
        actualUnits = units, finalUnits = units, foodUnits = 1.0,
    )

    /* 1: manual past time must not blind the prior-injection gate. */
    @Test fun manualPastMealRapidAfterManualAsks() {
        val r = calculateDose(
            glucose = 200.0, foodUnits = 2.0, meal = MealKey.LUNCH,
            s = dose,
            ctx = DoseContext(
                entryMs = at("2027-01-10T13:00"),
                wallNowMs = at("2027-01-10T15:00"),
                recentRapids = listOf(
                    RapidDose(3.0, at("2027-01-10T14:00"))),
                lastRapid = RapidDose(3.0, at("2027-01-10T14:00")),
            ),
        )
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.0)
        assertEquals(60.0, r.minutesSinceRapid!!, 0.0)
    }

    @Test fun manualPastMealPendingAfterManualAsks() {
        val r = calculateDose(
            glucose = 200.0, foodUnits = 2.0, meal = MealKey.LUNCH,
            s = dose,
            ctx = DoseContext(
                entryMs = at("2027-01-10T13:00"),
                wallNowMs = at("2027-01-10T15:00"),
                pendingInsulin = true,
                pendingInsulinAtMs = at("2027-01-10T14:30"),
            ),
        )
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.0)
    }

    @Test fun manualPastStandaloneRapidAfterManualBlocked() {
        val d = decideStandaloneCorrection(
            glucose = 300.0, nowMs = at("2027-01-10T13:00"),
            entries = listOf(
                mealEntry("r", "2027-01-10T14:00", "injected", 3.0)),
            dose = dose, coefficient = 1.5, labelFa = "",
            wallNowMs = at("2027-01-10T16:00"),
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
        assertEquals(0.0, d.suggestedUnits, 0.0)
    }

    @Test fun manualPastStandalonePendingAfterManualBlocked() {
        val d = decideStandaloneCorrection(
            glucose = 300.0, nowMs = at("2027-01-10T13:00"),
            entries = listOf(
                mealEntry("p", "2027-01-10T14:00", "pending", 3.0)),
            dose = dose, coefficient = 1.5, labelFa = "",
            wallNowMs = at("2027-01-10T16:00"),
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
    }

    @Test fun manualPastPostMealRapidAfterManualBlocked() {
        val d = decidePostMealCorrection(
            glucose = 300.0, nowMs = at("2027-01-10T14:00"),
            entries = listOf(
                mealEntry(
                    "lunch", "2027-01-10T12:00", "injected", 4.0,
                    MealKey.LUNCH),
                mealEntry("r", "2027-01-10T14:30", "injected", 2.0),
            ),
            dose = dose,
            wallNowMs = at("2027-01-10T15:00"),
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
        assertEquals(0.0, d.suggestedUnits, 0.0)
    }

    /* 3: zero-unit snack correction gates like standalone. */
    @Test fun zeroSnackCorrectionSpacingAsks() {
        val r = calculateDose(
            glucose = 300.0, foodUnits = 0.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(
                entryMs = at("2027-01-10T15:00"),
                lastRapid = RapidDose(3.0, at("2027-01-10T14:00")),
                recentRapids = listOf(
                    RapidDose(3.0, at("2027-01-10T14:00"))),
            ),
        )
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.0)
        assertEquals(60.0, r.minutesSinceRapid!!, 0.0)
    }

    @Test fun zeroSnackCorrectionNightAsks() {
        val r = calculateDose(
            glucose = 300.0, foodUnits = 0.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(entryMs = at("2027-01-10T02:00")),
        )
        assertEquals(DoseOutcome.ASK, r.outcome)
        assertEquals(0.0, r.suggestedUnits, 0.0)
    }

    @Test fun zeroSnackCorrectionSpacingOkInjectsWithRealMinutes() {
        val r = calculateDose(
            glucose = 300.0, foodUnits = 0.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(
                entryMs = at("2027-01-10T15:00"),
                lastRapid = RapidDose(3.0, at("2027-01-10T11:00")),
                recentRapids = listOf(
                    RapidDose(3.0, at("2027-01-10T11:00"))),
            ),
        )
        assertEquals(DoseOutcome.NORMAL, r.outcome)
        assertEquals(2.0, r.suggestedUnits, 0.0)
        assertEquals(240.0, r.minutesSinceRapid!!, 0.0)
    }

    @Test fun mergedZeroSnackNotReblockedBySpacing() {
        // Post-meal correction decided at 2 h, merged into zero-food
        // snack: already gated, single injection stands.
        val r = calculateDose(
            glucose = 300.0, foodUnits = 0.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(
                entryMs = at("2027-01-10T14:00"),
                mergedCorrection = true,
                lastRapid = RapidDose(4.0, at("2027-01-10T12:00")),
                recentRapids = listOf(
                    RapidDose(4.0, at("2027-01-10T12:00"))),
            ),
        )
        assertEquals(DoseOutcome.NORMAL, r.outcome)
        assertEquals(2.0, r.suggestedUnits, 0.0)
    }

    /* 4: hypo in progress blocks any positive dose. */
    @Test fun hypoInProgressRechecksBeforePositiveDose() {
        val meal = calculateDose(
            glucose = 200.0, foodUnits = 2.0, meal = MealKey.LUNCH,
            s = dose,
            ctx = DoseContext(
                entryMs = at("2027-01-10T13:00"),
                hypoInProgress = true,
            ),
        )
        assertEquals(DoseOutcome.RECHECK, meal.outcome)
        assertEquals(0.0, meal.suggestedUnits, 0.0)
        val snack = calculateDose(
            glucose = 300.0, foodUnits = 0.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(
                entryMs = at("2027-01-10T15:00"),
                hypoInProgress = true,
            ),
        )
        assertEquals(DoseOutcome.RECHECK, snack.outcome)
        assertEquals(0.0, snack.suggestedUnits, 0.0)
    }

    /* 5: ketone text never instructs a correction by itself. */
    @Test fun ketoneSingleHighTextNeutral() {
        val d = decideKetone(
            KetoneDecisionInput(
                glucose = 300.0, nowMs = at("2027-01-10T15:00"),
                correctionGiven = false,
            ),
        )
        assertEquals(KetoneLevel.WATCH, d.level)
        assertFalse(d.messageFa.contains("اصلاحی"))
    }

    @Test fun doseKetoneWarningNeutral() {
        val r = calculateDose(
            glucose = 300.0, foodUnits = 2.0, meal = MealKey.LUNCH,
            s = dose,
            ctx = DoseContext(entryMs = at("2027-01-10T13:00")),
        )
        assertTrue(r.ketoneAlert)
        assertTrue(r.warningsFa.none { it.contains("اصلاحی طبق دستور") })
    }

    @Test fun blockedCorrectionPlusKetoneTextNoGiveSentence() {
        // Night: correction blocked; ketone watch text must not
        // contradict it with a give-correction sentence.
        val correction = decideStandaloneCorrection(
            glucose = 300.0, nowMs = at("2027-01-10T02:00"),
            entries = emptyList(), dose = dose, coefficient = 1.5,
            labelFa = "",
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, correction.outcome)
        val ketone = decideKetone(
            KetoneDecisionInput(
                glucose = 300.0, nowMs = at("2027-01-10T02:00"),
            ),
        )
        assertFalse(ketone.messageFa.contains("اصلاحی"))
        assertFalse(correction.reasonFa.contains("واحد بزن"))
    }
}
