package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test13: synthetic test case 2026-01-12 12:40 — two-hour
 * post-breakfast glucose 310, raw correction 2.40, app said 3 with
 * directional rounding. Doctor rule is nearest; exact half is the
 * family rule. Plus coefficient watch, merge-with-food dose and
 * the ketone no-strip path. Synthetic entries only.
 */
class Test13ReviewTest {
    private fun t(w: String) = tehranWallToMs(w)!!
    private fun glucose(
        id: String, w: String, v: Double, label: String = "",
        sick: Boolean = false, symptoms: List<String> = emptyList(),
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(w), glucose = v, label = label,
        sickDay = sick, symptoms = symptoms,
    )
    private fun meal(
        id: String, w: String, key: MealKey, coeff: Double,
        units: Double = 6.0, sick: Boolean = false,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = "injected", occurredAtMs = t(w), meal = key,
        glucose = 200.0, foodUnits = 4.0, actualUnits = units,
        finalUnits = units, coefficient = coeff, sickDay = sick,
        snackContext = SnackContext(illness = sick, fever = sick),
    )

    @Test fun synthetic310PostMealCorrectionIs2Not3() {
        val breakfast = meal(
            "bf", "2026-01-12T10:32", MealKey.BREAKFAST, 1.5)
        val d = decidePostMealCorrection(
            310.0, t("2026-01-12T12:40"), listOf(breakfast),
            DoseSettings(),
        )
        assertEquals(PostMealCorrectionOutcome.INJECT, d.outcome)
        assertEquals(2.40, d.rawCorrection, 0.001)
        assertEquals(2.0, d.suggestedUnits, 0.001)
        assertTrue(d.shortFa.contains("۲ واحد"))
        assertTrue(d.shortFa.length < 60)
        assertFalse(d.reasonFa.contains("جهت‌دار"))
        assertTrue(d.reasonFa.contains("نزدیک‌ترین"))
    }

    @Test fun allFourDosePointsRoundNearest() {
        // Standalone correction, same numbers.
        val s = decideStandaloneCorrection(
            310.0, t("2026-01-12T15:00"), emptyList(),
            DoseSettings(), 1.5, "",
        )
        assertEquals(0.0, s.suggestedUnits, 0.001)
        assertEquals(2.0, s.formulaUnits, 0.001)
        assertFalse(s.reasonFa.contains("جهت‌دار"))
        // Zero-food main meal = standalone: non-actionable.
        val m = calculateDose(
            310.0, 0.0, MealKey.LUNCH, DoseSettings(),
            DoseContext(entryMs = t("2026-01-12T13:00")),
        )
        assertEquals(0.0, m.suggestedUnits, 0.001)
        assertEquals(2.40, m.correction, 0.001)
        // Snack dose point (roundDoctor via snackAdvice path):
        // raw 2.40 at glucose 310 rounds down, 2.51 rounds up.
        assertEquals(2.0, roundDoctor(2.49, 1.0, 310.0), 0.001)
        assertEquals(3.0, roundDoctor(2.51, 1.0, 310.0), 0.001)
        // Exact half is the family rule, labelled as such.
        assertEquals(2.0, roundDoctor(2.5, 1.0, 180.0), 0.001)
        assertEquals(3.0, roundDoctor(2.5, 1.0, 181.0), 0.001)
        assertTrue(
            roundingExplanationFa(2.5, 1.0, 310.0)
                .contains("قاعده خانواده"))
        assertTrue(
            roundingExplanationFa(2.5, 1.0, 310.0)
                .contains("نه دستور پزشک"))
    }

    @Test fun coefficientWatchRealScenarioTwoHighs() {
        // Coefficient 1.5 from dinner 2026-01-11; post-dinner 279,
        // post-breakfast 2026-01-12 310 = two consecutive highs.
        val entries = listOf(
            meal("dinner", "2026-01-11T19:30", MealKey.DINNER, 1.5),
            glucose("post-dinner", "2026-01-11T21:30", 279.0,
                "دو ساعت بعد غذا"),
            meal("bf", "2026-01-12T10:32", MealKey.BREAKFAST, 1.5),
            glucose("post-bf", "2026-01-12T12:40", 310.0,
                "دو ساعت بعد غذا"),
        )
        val watch = coefficientWatch(
            entries, DoseSettings(), 1.5, DoctorTitrationSettings(),
            t("2026-01-12T12:41"),
        )!!
        assertEquals(2, watch.streak)
        assertFalse(watch.proposalReady)
        assertTrue(watch.shortFa.contains("دو نوبت پشت سر هم"))
        assertTrue(watch.shortFa.contains("۱٫۷"))
        // No proposal (hence no automatic change) at two.
        assertTrue(
            titrationProposals(
                entries, DoseSettings(), 1.5,
                DoctorTitrationSettings(), t("2026-01-12T12:41"),
            ).none { it.kind == TitrationKind.COEFFICIENT_UP })
        // Third consecutive high -> deterministic rule 1.5 -> 1.7,
        // applied automatically and notified (test57).
        val third = entries + listOf(
            meal("lunch", "2026-01-12T13:30", MealKey.LUNCH, 1.5),
            glucose("post-lunch", "2026-01-12T15:30", 210.0,
                "دو ساعت بعد غذا"),
        )
        val proposal = titrationProposals(
            third, DoseSettings(), 1.5, DoctorTitrationSettings(),
            t("2026-01-12T15:31"),
        ).first { it.kind == TitrationKind.COEFFICIENT_UP }
        assertEquals(1.7, proposal.toValue, 0.001)
        assertTrue(proposal.shortFa.contains("خودش"))
        assertTrue(proposal.shortFa.contains("خبرش می‌آید"))
        assertFalse(proposal.shortFa.contains("تأیید"))
        assertTrue(proposal.reasonFa.contains("تب"))
        assertTrue(proposal.reasonFa.contains("خطر افت"))
    }

    @Test fun previousCoefficientMealsNeverCount() {
        // A high after a 1.2-coefficient meal must not join the
        // 1.5 streak, however many calendar days it spans.
        val entries = listOf(
            meal("old", "2026-01-10T19:30", MealKey.DINNER, 1.2),
            glucose("post-old", "2026-01-10T21:30", 300.0,
                "دو ساعت بعد غذا"),
            meal("dinner", "2026-01-11T19:30", MealKey.DINNER, 1.5),
            glucose("post-dinner", "2026-01-11T21:30", 279.0,
                "دو ساعت بعد غذا"),
        )
        assertEquals(
            null,
            coefficientWatch(
                entries, DoseSettings(), 1.5,
                DoctorTitrationSettings(), t("2026-01-11T21:31"),
            ),
        )
        // A reading at/below 150 breaks the streak.
        val broken = entries + listOf(
            meal("bf", "2026-01-12T10:32", MealKey.BREAKFAST, 1.5),
            glucose("post-bf", "2026-01-12T12:40", 140.0,
                "دو ساعت بعد غذا"),
        )
        assertEquals(
            null,
            coefficientWatch(
                broken, DoseSettings(), 1.5,
                DoctorTitrationSettings(), t("2026-01-12T12:41"),
            ),
        )
    }

    @Test fun feverPlusBasalChangeTodayHoldsProposal() {
        val entries = listOf(
            meal("d1", "2026-01-11T19:30", MealKey.DINNER, 1.5),
            glucose("p1", "2026-01-11T21:30", 279.0, "دو ساعت بعد غذا"),
            meal("b1", "2026-01-12T10:32", MealKey.BREAKFAST, 1.5),
            glucose("p2", "2026-01-12T12:40", 310.0, "دو ساعت بعد غذا"),
            meal("l1", "2026-01-12T13:30", MealKey.LUNCH, 1.5,
                sick = true),
            glucose("p3", "2026-01-12T15:30", 240.0, "دو ساعت بعد غذا",
                sick = true, symptoms = listOf("fever")),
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
        val dose = DoseSettings().copy(basalUnits = 22.0)
        val watch = coefficientWatch(
            entries, dose, 1.5, DoctorTitrationSettings(),
            t("2026-01-12T15:31"),
        )!!
        assertEquals(3, watch.streak)
        assertTrue(watch.heldForFeverAndBasal)
        assertFalse(watch.proposalReady)
        assertTrue(watch.shortFa.contains("لانتوس"))
        assertTrue(
            titrationProposals(
                entries, dose, 1.5, DoctorTitrationSettings(),
                t("2026-01-12T15:31"),
            ).none { it.kind == TitrationKind.COEFFICIENT_UP })
    }

    @Test fun mergedCorrectionRoundsOnceWithFood() {
        // Today: correction raw 2.40; eating 2 food units now.
        // Merged: 2x1.5 + 2.40 = 5.40 -> 5, one injection, and the
        // snack IOB subtraction must not eat the correction even
        // though breakfast insulin is still active.
        val d = calculateDose(
            310.0, 2.0, MealKey.SNACK, DoseSettings(),
            DoseContext(
                entryMs = t("2026-01-12T12:45"),
                lastRapid = RapidDose(6.0, t("2026-01-12T10:32")),
                recentRapids = listOf(
                    RapidDose(6.0, t("2026-01-12T10:32"))),
                mergedCorrection = true,
            ),
        )
        assertEquals(5.40, d.raw, 0.001)
        assertEquals(5.0, d.suggestedUnits, 0.001)
        assertTrue(d.reasonFa.contains("جدا نزن"))
        // 1 food unit: 1.5 + 2.40 = 3.90 -> 4.
        val d1 = calculateDose(
            310.0, 1.0, MealKey.SNACK, DoseSettings(),
            DoseContext(
                entryMs = t("2026-01-12T12:45"),
                mergedCorrection = true,
            ),
        )
        assertEquals(4.0, d1.suggestedUnits, 0.001)
    }

    @Test fun ketoneCardAsksStripAndNoStripHasPracticalStep() {
        val decision = decideKetone(
            KetoneDecisionInput(
                glucose = 310.0, nowMs = t("2026-01-12T12:40"),
                sick = true,
                symptoms = listOf(KetoneSymptom.FEVER),
            ),
        )
        assertTrue(decision.needsStrip)
        assertTrue(decision.shortFa.contains("نوار داری؟"))
        assertTrue(KETONE_NO_STRIP_SHORT_FA.contains("داروخانه"))
        for (danger in listOf(
            "تهوع", "دل‌درد", "نفس تند", "خواب‌آلودگی",
            "پزشک یا", "اورژانس", "نوار کتون",
        )) {
            assertTrue(
                danger, KETONE_NO_STRIP_DETAIL_FA.contains(danger))
        }
    }
}
