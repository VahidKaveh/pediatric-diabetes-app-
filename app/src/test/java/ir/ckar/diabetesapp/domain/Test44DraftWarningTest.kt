package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Test44DraftWarningTest {
    private fun t(w: String) = tehranWallToMs(w)!!
    private fun meal(id: String, status: String, draft: Boolean = false,
        purpose: String? = null) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = status, occurredAtMs = t("2026-12-30T22:44"),
        meal = MealKey.DINNER, glucose = 225.0, foodUnits = 5.1,
        finalUnits = 10.0, unconfirmedDraft = draft,
        dosePurpose = purpose,
        items = listOf(EntryItem(name = "کتلت")),
    )

    @Test fun localDraftDoesNotWarnOrAppearAsFood() {
        val s = todaySummary(listOf(meal("d", "pending", draft = true)),
            t("2026-12-30T22:45"))
        assertNull(s.injectionWarningFa)
        assertTrue(s.foodLinesFa.isEmpty())
        assertTrue(s.injectionLinesFa.isEmpty())
    }

    @Test fun realPendingStillWarns() {
        val s = todaySummary(listOf(meal("p", "pending")),
            t("2026-12-30T22:45"))
        assertTrue(s.injectionWarningFa?.contains("تأیید نشده") == true)
    }

    @Test fun mergedClosedCorrectionDoesNotWarn() {
        val s = todaySummary(listOf(
            meal("111", "not_injected",
                purpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE),
        ), t("2026-12-30T22:45"))
        assertNull(s.injectionWarningFa)
    }
}

class Test44BedtimeChoiceTest {
    private fun t(w: String) = tehranWallToMs(w)!!
    @Test fun bedtime201Coefficient2Correction1() {
        val d = decideStandaloneCorrection(
            glucose = 201.0, nowMs = t("2026-12-30T23:00"),
            entries = emptyList(),
            dose = DoseSettings(coefficients =
                MealKey.entries.associateWith { 2.0 }),
            coefficient = 2.0, labelFa = "قبل خواب",
        )
        org.junit.Assert.assertEquals(
            PostMealCorrectionOutcome.BLOCKED, d.outcome)
        org.junit.Assert.assertEquals(0.0, d.suggestedUnits, 0.001)
        assertTrue(d.reasonFa.contains("خودکار"))
    }
    @Test fun nightCheckStillBlocked() {
        val d = decideStandaloneCorrection(
            glucose = 201.0, nowMs = t("2026-12-31T03:00"),
            entries = emptyList(), dose = DoseSettings(),
            coefficient = 2.0, labelFa = "۳ بامداد",
        )
        org.junit.Assert.assertEquals(
            PostMealCorrectionOutcome.BLOCKED, d.outcome)
    }
    @Test fun bedtimeRecentRapidStillBlocked() {
        val rapid = LogEntry(
            id = "r", kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = t("2026-12-30T20:47"),
            meal = MealKey.DINNER, actualUnits = 10.0, finalUnits = 10.0,
        )
        val d = decideStandaloneCorrection(
            glucose = 201.0, nowMs = t("2026-12-30T23:00"),
            entries = listOf(rapid), dose = DoseSettings(),
            coefficient = 2.0, labelFa = "قبل خواب",
        )
        org.junit.Assert.assertEquals(
            PostMealCorrectionOutcome.BLOCKED, d.outcome)
    }
}
