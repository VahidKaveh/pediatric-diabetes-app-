package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-31 16:08 screenshot: pillow cereal 60 g + one glass of
 * milk, glucose 102, coefficient 2 — app said 9 units. Label is
 * 22.3 g carbohydrate per 30 g (44.6 g for 60 g) and milk is about
 * 12 g, total about 3.8 food units, raw about 7.6, and lunch
 * insulin (7 units at 13:04) was still active, so the family
 * calculation is 7 units. Causes fixed: generic cornflakes 25 g
 * per 30 g in the bank, milk counted as a full food unit despite
 * 12 g carbohydrate, and snack active-insulin deduction gated off.
 */
class Test54PillowCerealSnackTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    @Test fun pillowCerealAndMilkBankValuesMatchLabel() {
        val cereal = FoodBank.ITEMS.first { it.id == "cornflakes" }
        assertEquals(22.3, cereal.carbsTypicalG, 0.001)
        assertEquals(1.49, cereal.foodUnitsTypical, 0.001)
        val milk = FoodBank.ITEMS.first { it.id == "milk" }
        assertEquals(12.0, milk.carbsTypicalG, 0.001)
        assertEquals(0.8, milk.foodUnitsTypical, 0.001)
    }

    @Test fun exact20261231SnackIs7Not9() {
        val cereal = FoodBank.ITEMS.first { it.id == "cornflakes" }
        val milk = FoodBank.ITEMS.first { it.id == "milk" }
        val foodUnits = cereal.foodUnitsTypical * 2 + milk.foodUnitsTypical
        assertEquals(3.78, foodUnits, 0.01)
        val raw = foodUnits * 2.0
        val advice = snackAdvice(
            SnackAdviceInput(
                glucose = 102.0,
                foodUnits = foodUnits,
                rawDose = raw,
                normalFinalUnits = roundDoctor(raw, 1.0, 102.0),
                roundingStep = 1.0,
                hasUnknownCarbs = false,
                hypoThreshold = 70.0,
                lastRapid = RapidDose(7.0, t("2026-12-31T13:04")),
                recentRapids = listOf(
                    RapidDose(7.0, t("2026-12-31T10:03")),
                    RapidDose(7.0, t("2026-12-31T11:44")),
                    RapidDose(7.0, t("2026-12-31T13:04")),
                ),
                entryMs = t("2026-12-31T16:08"),
            ),
        )
        assertEquals(SnackOutcome.NORMAL, advice.outcome)
        assertEquals(7.0, advice.suggestedUnits, 0.001)
        assertEquals(8.0, advice.formulaUnits, 0.001)
        assertTrue(advice.reasonFa.contains("قاعده خانواده"))
        assertTrue(advice.reasonFa.contains("نه دستور پزشک"))
    }

    @Test fun smallSnackNeverExemptedByActiveDeduction() {
        val advice = snackAdvice(
            SnackAdviceInput(
                glucose = 120.0,
                foodUnits = 0.5,
                rawDose = 1.0,
                normalFinalUnits = 1.0,
                roundingStep = 1.0,
                hasUnknownCarbs = false,
                hypoThreshold = 70.0,
                lastRapid = RapidDose(7.0, t("2026-12-31T13:04")),
                recentRapids = listOf(
                    RapidDose(7.0, t("2026-12-31T13:04")),
                ),
                entryMs = t("2026-12-31T14:30"),
            ),
        )
        assertEquals(SnackOutcome.NORMAL, advice.outcome)
        assertEquals(1.0, advice.suggestedUnits, 0.001)
    }

    @Test fun duplicateRapidAndNanDurationDoNotChangeDose() {
        val lunch = RapidDose(7.0, t("2026-12-31T13:04"))
        val advice = snackAdvice(
            SnackAdviceInput(
                glucose = 102.0, foodUnits = 3.78, rawDose = 7.56,
                normalFinalUnits = 8.0, roundingStep = 1.0,
                hasUnknownCarbs = false, hypoThreshold = 70.0,
                lastRapid = lunch,
                recentRapids = listOf(lunch, lunch),
                entryMs = t("2026-12-31T16:08"),
                rule = SnackRuleSettings(insulinDurationHours = Double.NaN),
            ),
        )
        assertEquals(7.0, advice.suggestedUnits, 0.001)
    }
}

class Test55CoefSuggestionCopyTest {
    @org.junit.Test fun coefUpTextNamesMealAnd180() {
        val sug = LearningSuggestion(
            id = "coef-up-lunch", textFa = "", evidenceFa = "",
            confidence = Confidence.MEDIUM, sampleCount = 4, patternCount = 3,
        )
        val ev = simpleSuggestionEvidenceFa(sug)
        org.junit.Assert.assertTrue(ev.contains("ناهار"))
        org.junit.Assert.assertTrue(ev.contains("۱۸۰"))
        org.junit.Assert.assertTrue(ev.contains("ضریب فعلی"))
        org.junit.Assert.assertTrue(
            simplifyMotherSuggestion(sug).contains("ناهار"),
        )
    }
}
