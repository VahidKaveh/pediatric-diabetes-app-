package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayAndCorrectionTest {
    private fun t(w: String) = tehranWallToMs(w)!!
    private fun glucose(id: String, w: String, v: Double, label: String = "") =
        LogEntry(id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
            status = "done", occurredAtMs = t(w), glucose = v, label = label)
    private fun meal(id: String, w: String, units: Double,
                     purpose: String? = null) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = "injected", occurredAtMs = t(w), meal = MealKey.DINNER,
        glucose = 200.0, foodUnits = 5.0, actualUnits = units,
        finalUnits = units, dosePurpose = purpose,
        items = listOf(EntryItem("برنج", "", "rice", 1.0)),
    )

    @Test fun todayListsAndCloseInjectionWarning() {
        val entries = listOf(
            glucose("g1", "2027-01-10T09:00", 249.0, "ناشتا / قبل صبحانه"),
            meal("m1", "2027-01-10T20:17", 8.0),
            meal("c1", "2027-01-10T21:00", 2.0,
                LogEntry.POST_MEAL_CORRECTION_PURPOSE),
            LogEntry(id = "b", clientMutationId = "b", kind = EntryKind.BASAL,
                status = "done", occurredAtMs = t("2027-01-10T11:00"),
                basalUnits = 21.0),
            glucose("old", "2027-01-09T23:40", 319.0, "قبل خواب"),
        )
        val s = todaySummary(entries, t("2027-01-10T22:00"))
        assertTrue(s.glucoseLinesFa.any { it.contains("۲۴۹") })
        assertTrue(s.glucoseLinesFa.none { it.contains("۳۱۹") })
        assertTrue(s.foodLinesFa.any { it.contains("برنج") })
        assertEquals(3, s.injectionLinesFa.size)
        assertTrue(s.injectionWarningFa!!.contains("۴۳"))
    }

    @Test fun standaloneCorrectionAntiStacking() {
        val dose = DoseSettings()
        val entries = listOf(meal("m", "2027-01-10T20:17", 8.0))
        val blocked = decideStandaloneCorrection(
            319.0, t("2027-01-10T21:00"), entries, dose, 1.5, "قبل خواب")
        assertEquals(PostMealCorrectionOutcome.BLOCKED, blocked.outcome)
        val inject = decideStandaloneCorrection(
            319.0, t("2027-01-10T23:40"),
            entries + meal("c", "2027-01-10T22:28", 2.0,
                LogEntry.POST_MEAL_CORRECTION_PURPOSE),
            dose, 1.5, "قبل خواب")
        assertEquals(PostMealCorrectionOutcome.BLOCKED, inject.outcome)
        val night = decideStandaloneCorrection(
            279.0, t("2027-01-11T03:00"), entries, dose, 1.5, "۳ بامداد")
        assertEquals(PostMealCorrectionOutcome.BLOCKED, night.outcome)
        val ok = decideStandaloneCorrection(
            279.0, t("2027-01-11T15:00"), entries, dose, 1.5, "")
        assertEquals(PostMealCorrectionOutcome.INJECT, ok.outcome)
        assertEquals(2.0, ok.suggestedUnits, 0.001)
        assertTrue(ok.reasonFa.contains("کم نشد") ||
            ok.reasonFa.contains("فعالی از قبل نیست"))
        assertTrue(ok.reasonFa.contains("دستور پزشک"))
        val fasting = decideStandaloneCorrection(
            249.0, t("2027-01-11T09:00"), entries, dose, 1.5,
            "ناشتا / قبل صبحانه")
        assertEquals(PostMealCorrectionOutcome.BLOCKED, fasting.outcome)
    }
}
