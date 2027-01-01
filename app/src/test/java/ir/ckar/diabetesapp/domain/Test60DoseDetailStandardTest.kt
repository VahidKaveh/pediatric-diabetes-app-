package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-31 21:11 screenshot: 8 g carbohydrate, glucose 180,
 * coefficient 2, raw 0.73, dinner rapid about 52 minutes earlier.
 * test76: calculable overlap no longer dead-ends at ASK. This small
 * snack (raw below 2) keeps the normal formula dose of 1, and the
 * detail must print rounding as 1, never as an actionable zero.
 */
class Test60DoseDetailStandardTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    private fun settings() = DoseSettings(
        coefficients = MealKey.entries.associateWith { 2.0 },
    )

    @Test fun exactScreenshotRecentOverlapKeepsFormulaRoundingAtOne() {
        val result = calculateDose(
            glucose = 180.0,
            foodUnits = 1.0 / 15.0,
            meal = MealKey.SNACK,
            s = settings(),
            ctx = DoseContext(
                entryMs = t("2026-12-31T21:11"),
                lastRapid = RapidDose(2.0, t("2026-12-31T20:19")),
                recentRapids = listOf(
                    RapidDose(4.0, t("2026-12-31T18:41")),
                    RapidDose(2.0, t("2026-12-31T20:19")),
                ),
            ),
        )
        assertEquals(DoseOutcome.NORMAL, result.outcome)
        assertEquals(0.7333, result.raw, 0.001)
        assertEquals(1.0, result.normalFinalUnits, 0.001)
        assertEquals(1.0, result.suggestedUnits, 0.001)
        assertFalse(result.reasonFa.contains("از مدیر بپرس"))
        val detail = doseCalculationDetailFa(
            result, carbsG = 8.0, foodUnits = 1.0 / 15.0,
            glucose = 180.0, roundingStep = 1.0,
        )
        assertTrue(detail.contains("جمع خام ۰٫۷۳ واحد"))
        assertTrue(detail.contains("بعد از گرد کردن ۱ واحد"))
        assertFalse(detail.contains("بعد از گرد کردن ۰ واحد"))
        assertFalse(detail.contains("صفرِ اقدام"))
        assertTrue(detail.contains("اصلاحی داخل همین عدد است"))
    }

    @Test fun sameFormulaWithoutRecentRapidIsActionableOne() {
        val result = calculateDose(
            glucose = 180.0, foodUnits = 1.0 / 15.0,
            meal = MealKey.SNACK, s = settings(),
            ctx = DoseContext(entryMs = t("2026-12-31T21:11")),
        )
        assertEquals(DoseOutcome.NORMAL, result.outcome)
        assertEquals(1.0, result.suggestedUnits, 0.001)
        val detail = doseCalculationDetailFa(
            result, 8.0, 1.0 / 15.0, 180.0, 1.0,
        )
        assertTrue(detail.contains("بعد از گرد کردن ۱ واحد"))
        assertFalse(detail.contains("صفرِ اقدام"))
    }

    /* test67 screenshot: glucose 50 test, 66.9 g carbohydrate.
       Food math is right (4.46 units x2 = 8.92 -> 9) but hypo
       means zero action and treat first; the card must say so
       and never present 9 as an injection instruction. */
    @Test fun hypoScreenshotTreatsFirstAndZeroAction() {
        val result = calculateDose(
            glucose = 50.0, foodUnits = 66.9 / 15.0,
            meal = MealKey.SNACK, s = settings(),
            ctx = DoseContext(entryMs = t("2027-01-01T01:40")),
        )
        assertEquals(DoseOutcome.HYPO, result.outcome)
        assertEquals(0.0, result.suggestedUnits, 0.001)
        assertEquals(8.92, result.raw, 0.001)
        assertEquals(9.0, result.normalFinalUnits, 0.001)
        assertEquals(0.0, result.correction, 0.001)
        assertTrue(result.reasonFa.contains("انسولین نزن"))
        assertTrue(result.reasonFa.contains("۱۵ گرم"))
        assertTrue(result.reasonFa.contains("۱۵ دقیقه"))
        val detail = doseCalculationDetailFa(
            result, 66.9, 66.9 / 15.0, 50.0, 1.0)
        assertTrue(detail.contains("دستور تزریق نیست"))
        assertTrue(detail.contains("هیچ واحدی نزن"))
    }

    /* test67 screenshot test: pillow cereal + 12 glasses of milk,
       glucose 850. Critical block is CORRECT (>=600), suggested
       stays 0, but the card must show the real formula evidence:
       food 12.33 units x2 = 24.66, correction 14, raw 38.66 -> 39,
       with glucose+food+dose safety reasons. */
    @Test fun glucose850HardBlockShowsRealFormulaEvidence() {
        val foodUnits = 55.0 * 22.3 / 30.0 / 15.0 + 12 * 0.8
        val result = calculateDose(
            glucose = 850.0, foodUnits = foodUnits,
            meal = MealKey.SNACK, s = settings(),
            ctx = DoseContext(entryMs = t("2027-01-01T01:56")),
        )
        assertEquals(DoseOutcome.ASK, result.outcome)
        assertEquals(DoseSafetyLevel.HARD, result.safetyLevel)
        assertEquals(0.0, result.suggestedUnits, 0.001)
        assertEquals(14.0, result.correction, 0.001)
        assertTrue(result.raw > 35.0)
        assertTrue(result.normalFinalUnits > 35.0)
        assertTrue(DoseSafetyReason.GLUCOSE in result.safetyReasons)
        assertTrue(DoseSafetyReason.DOSE in result.safetyReasons)
        assertTrue(result.ketoneAlert)
        assertTrue(result.reasonFa.contains("دوباره بگیر"))
        assertTrue(result.reasonFa.contains("کتون"))
        val detail = doseCalculationDetailFa(
            result, foodUnits * 15, foodUnits, 850.0, 1.0)
        assertTrue(detail.contains("اصلاحی ۱۴"))
        assertTrue(detail.contains("دستور تزریق نیست"))
        assertTrue(detail.contains("هیچ واحدی نزن"))
    }

    private fun manual(
        outcome: DoseOutcome,
        raw: Double,
        normal: Double,
        suggested: Double,
        active: Double? = null,
        fat: Double = 0.0,
    ) = DoseResult(
        outcome = outcome, suggestedUnits = suggested,
        formulaUnits = normal, learningSuggestion = null,
        normalFinalUnits = normal, foodInsulin = raw,
        correction = 0.0, fatProteinExtraUnits = fat, raw = raw,
        roundedUp = normal > raw, exactThreshold = false,
        reasonFa = "", activeInsulin = active,
        minutesSinceRapid = null, duplicateWarning = false,
        iobTrust = 1.0, ketoneAlert = false, warningsFa = emptyList(),
    )

    @Test fun roundingBoundariesAndHalfFamilyRuleStayExact() {
        assertEquals(0.0, roundDoctor(0.49, 1.0, 180.0), 0.001)
        assertEquals(0.0, roundDoctor(0.50, 1.0, 180.0), 0.001)
        assertEquals(1.0, roundDoctor(0.50, 1.0, 181.0), 0.001)
        assertEquals(1.0, roundDoctor(0.51, 1.0, 120.0), 0.001)
        assertEquals(2.0, roundDoctor(1.51, 1.0, 120.0), 0.001)
        val halfDown = doseCalculationDetailFa(
            manual(DoseOutcome.NORMAL, 0.5, 0.0, 0.0),
            3.75, 0.25, 180.0, 1.0,
        )
        assertTrue(halfDown.contains("بعد از گرد کردن ۰ واحد"))
        assertTrue(halfDown.contains("قاعده خانواده"))
    }

    @Test fun activeReductionIsFinalDoseNotRounding() {
        val detail = doseCalculationDetailFa(
            manual(
                DoseOutcome.NORMAL, raw = 7.56, normal = 8.0,
                suggested = 7.0, active = 1.8,
            ),
            carbsG = 56.7, foodUnits = 3.78,
            glucose = 102.0, roundingStep = 1.0,
        )
        assertTrue(detail.contains("بعد از گرد کردن ۸ واحد"))
        assertTrue(detail.contains("دوز نهایی اقدام ۷ واحد"))
        assertTrue(detail.contains("نه نتیجه گرد کردن"))
    }

    @Test fun fatExtraIsAfterRoundingAndNamedSeparately() {
        val detail = doseCalculationDetailFa(
            manual(
                DoseOutcome.NORMAL, raw = 2.4, normal = 3.0,
                suggested = 3.0, fat = 1.0,
            ),
            carbsG = 18.0, foodUnits = 1.2,
            glucose = 120.0, roundingStep = 1.0,
        )
        assertTrue(detail.contains("بعد از گرد کردن ۲ واحد"))
        assertTrue(detail.contains("اضافه چربی/پروتئین ۱ واحد"))
        assertTrue(detail.contains("فرمول کامل ۳ واحد"))
    }

    @Test fun detailRoundingNeverUsesActionableGateValue() {
        for (outcome in DoseOutcome.entries) {
            for (raw in listOf(0.2, 0.49, 0.5, 0.51, 0.73, 1.49, 2.51)) {
                val normal = roundDoctor(raw, 1.0, 180.0)
                val suggested = if (outcome == DoseOutcome.NORMAL) {
                    normal
                } else 0.0
                val detail = doseCalculationDetailFa(
                    manual(outcome, raw, normal, suggested),
                    carbsG = raw * 7.5, foodUnits = raw / 2,
                    glucose = 180.0, roundingStep = 1.0,
                )
                assertTrue(
                    "$outcome raw=$raw detail=$detail",
                    detail.contains(
                        "بعد از گرد کردن ${faNum(normal)} واحد",
                    ),
                )
            }
        }
    }
}
