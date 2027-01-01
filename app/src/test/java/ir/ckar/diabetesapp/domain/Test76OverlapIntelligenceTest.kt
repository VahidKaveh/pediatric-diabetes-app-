package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** test76: calculable overlap is analysed by the app itself.
 * Synthetic numbers only; no family data. */
class Test76OverlapIntelligenceTest {
    private fun t(w: String) = tehranWallToMs(w)!!
    private val settings = DoseSettings(
        coefficients = MealKey.entries.associateWith { 2.0 },
    )

    private fun snackAt(
        entry: String,
        priorUnits: Double = 10.0,
        priorAt: String = "2026-02-01T18:00",
        glucose: Double = 115.0,
        raw: Double = 6.44,
        formula: Double = 6.0,
        rule: SnackRuleSettings = SnackRuleSettings(),
        unknown: Boolean = false,
        illness: Boolean = false,
        pending: Boolean = false,
    ) = snackAdvice(
        SnackAdviceInput(
            glucose = glucose,
            foodUnits = 48.3 / 15.0,
            rawDose = raw,
            normalFinalUnits = formula,
            roundingStep = 1.0,
            hasUnknownCarbs = unknown,
            hypoThreshold = 70.0,
            lastRapid = RapidDose(priorUnits, t(priorAt)),
            recentRapids = listOf(RapidDose(priorUnits, t(priorAt))),
            entryMs = t(entry),
            rule = rule,
            illness = illness,
            pendingInsulin = pending,
        ),
    )

    @Test fun exactScreenshotShapeIsClearZeroNotAsk() {
        val result = calculateDose(
            glucose = 115.0,
            foodUnits = 48.3 / 15.0,
            meal = MealKey.SNACK,
            s = settings,
            ctx = DoseContext(
                entryMs = t("2026-02-01T21:06"),
                lastRapid = RapidDose(20.0, t("2026-02-01T20:13")),
                recentRapids = listOf(
                    RapidDose(20.0, t("2026-02-01T20:13")),
                ),
            ),
        )
        assertEquals(DoseOutcome.NORMAL, result.outcome)
        assertEquals(6.44, result.raw, 0.001)
        assertEquals(6.0, result.normalFinalUnits, 0.001)
        assertEquals(0.0, result.suggestedUnits, 0.001)
        assertEquals(12.16, result.activeInsulin!!, 0.02)
        assertFalse(result.reasonFa.contains("از مدیر بپرس"))
        assertTrue(result.reasonFa.contains("الان انسولین جدا نزن"))
        assertTrue(result.reasonFa.contains("دوباره بگیر"))
        val detail = doseCalculationDetailFa(
            result, 48.3, 48.3 / 15.0, 115.0, 1.0,
        )
        assertTrue(detail.contains("اصلاحی داخل این عدد نیست"))
    }

    @Test fun overlapBoundariesGiveReducedOrFullDose() {
        val veryRecent = snackAt("2026-02-01T18:05")
        assertEquals(SnackOutcome.NORMAL, veryRecent.outcome)
        assertEquals(0.0, veryRecent.suggestedUnits, 0.001)

        val oneHour = snackAt("2026-02-01T19:00")
        assertEquals(5.625, oneHour.activeInsulin!!, 0.001)
        assertEquals(1.0, oneHour.suggestedUnits, 0.001)
        assertTrue(oneHour.reasonFa.contains("فقط همین ۱ واحد"))

        val twoHours = snackAt("2026-02-01T20:00")
        assertEquals(2.5, twoHours.activeInsulin!!, 0.001)
        assertEquals(4.0, twoHours.suggestedUnits, 0.001)

        val overThree = snackAt("2026-02-01T21:10")
        assertEquals(6.0, overThree.suggestedUnits, 0.001)

        val zeroIob = snackAt("2026-02-01T22:01")
        assertEquals(SnackOutcome.NORMAL, zeroIob.outcome)
        assertEquals(6.0, zeroIob.suggestedUnits, 0.001)
        assertFalse(zeroIob.reasonFa.contains("از مدیر بپرس"))
    }

    @Test fun doctorConfirmedRecentOverlapAlsoAnalysed() {
        val advice = snackAt(
            "2026-02-01T18:53",
            priorUnits = 20.0,
            rule = SnackRuleSettings(doctorConfirmed = true),
        )
        assertTrue(
            advice.outcome == SnackOutcome.NORMAL ||
                advice.outcome == SnackOutcome.NO_SEPARATE,
        )
        assertEquals(0.0, advice.suggestedUnits, 0.001)
        assertTrue(advice.reasonFa.contains("دوباره بگیر"))
        assertFalse(advice.reasonFa.contains("بپرس"))
    }

    @Test fun highGlucoseCorrectionStaysInsideAndIobTapers() {
        val result = calculateDose(
            glucose = 220.0,
            foodUnits = 48.3 / 15.0,
            meal = MealKey.SNACK,
            s = settings,
            ctx = DoseContext(
                entryMs = t("2026-02-01T20:53"),
                lastRapid = RapidDose(20.0, t("2026-02-01T20:00")),
                recentRapids = listOf(
                    RapidDose(20.0, t("2026-02-01T20:00")),
                ),
            ),
        )
        assertEquals(DoseOutcome.NORMAL, result.outcome)
        assertEquals(1.4, result.correction, 0.001)
        assertEquals(7.84, result.raw, 0.001)
        assertEquals(8.0, result.normalFinalUnits, 0.001)
        assertEquals(3.0, result.suggestedUnits, 0.001)
        assertTrue(result.reasonFa.contains("فقط"))
        assertTrue(result.reasonFa.contains("از اثر فعال در حساب کم شد"))
        val detail = doseCalculationDetailFa(
            result, 48.3, 48.3 / 15.0, 220.0, 1.0,
        )
        assertTrue(detail.contains("اصلاحی داخل همین عدد است"))
    }

    @Test fun lowUnknownIllnessPendingKeepConcreteNextStep() {
        val low = calculateDose(
            glucose = 65.0, foodUnits = 3.22, meal = MealKey.SNACK,
            s = settings,
            ctx = DoseContext(entryMs = t("2026-02-01T19:00")),
        )
        assertEquals(0.0, low.suggestedUnits, 0.001)
        assertTrue(
            low.outcome == DoseOutcome.HYPO ||
                low.outcome == DoseOutcome.RECHECK,
        )

        val unknown = snackAt("2026-02-01T19:00", unknown = true)
        assertEquals(SnackOutcome.ASK, unknown.outcome)
        assertTrue(unknown.reasonFa.contains("برچسب"))
        assertFalse(unknown.reasonFa.contains("از مدیر بپرس"))

        val illness = snackAt("2026-02-01T19:00", illness = true)
        assertEquals(SnackOutcome.ASK, illness.outcome)
        assertTrue(illness.reasonFa.contains("کتون"))
        assertTrue(illness.reasonFa.contains("تیم درمان"))

        val pending = snackAt("2026-02-01T19:00", pending = true)
        assertEquals(SnackOutcome.ASK, pending.outcome)
        assertTrue(pending.reasonFa.contains("زده شده یا نه"))
        assertFalse(pending.reasonFa.contains("بپرس"))
    }

    private fun injected(
        id: String, w: String, meal: MealKey, units: Double,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = "injected", occurredAtMs = t(w), meal = meal,
        actualUnits = units, finalUnits = units, foodUnits = 4.0,
    )

    @Test fun postMealOtherRapidGivesZeroAndRecheckTime() {
        val decision = decidePostMealCorrection(
            glucose = 240.0,
            nowMs = t("2026-02-01T15:00"),
            entries = listOf(
                injected("lunch", "2026-02-01T13:00", MealKey.LUNCH, 8.0),
                injected("snack", "2026-02-01T14:00", MealKey.SNACK, 3.0),
            ),
            dose = settings,
        )
        assertEquals(PostMealCorrectionOutcome.BLOCKED, decision.outcome)
        assertEquals(0.0, decision.suggestedUnits, 0.001)
        assertTrue(decision.reasonFa.contains("الان اصلاحی جدا نزن"))
        assertTrue(decision.reasonFa.contains("دوباره بگیر"))
        assertFalse(decision.reasonFa.contains("از مدیر"))
    }

    @Test fun standaloneHighGivesFoodOrRecheckPath() {
        val decision = decideStandaloneCorrection(
            glucose = 240.0,
            nowMs = t("2026-02-01T17:00"),
            entries = emptyList(),
            dose = settings,
            coefficient = 2.0,
            labelFa = "قبل میان‌وعده",
        )
        assertEquals(0.0, decision.suggestedUnits, 0.001)
        assertTrue(decision.reasonFa.contains("با انسولین همان وعده"))
        assertFalse(decision.reasonFa.contains("از مدیر"))

        val plain = decideStandaloneCorrection(
            glucose = 240.0,
            nowMs = t("2026-02-01T17:00"),
            entries = emptyList(),
            dose = settings,
            coefficient = 2.0,
            labelFa = "",
        )
        assertTrue(plain.reasonFa.contains("قبل از وعده بعد"))
        assertFalse(plain.shortFa.contains("بپرس"))
    }

    @Test fun mealGuidanceAlwaysNamesNextAction() {
        val now = t("2026-02-01T19:00")
        val low = computeMealGuidance(
            now, MealKey.SNACK,
            listOf(
                LogEntry(
                    id = "g1", kind = EntryKind.GLUCOSE,
                    occurredAtMs = now, glucose = 80.0,
                    status = "recorded",
                ),
            ),
            settings,
        )!!
        assertTrue(low.suggestionFa.contains("۱۵ دقیقه"))

        val active = computeMealGuidance(
            now, MealKey.SNACK,
            listOf(
                injected("rapid", "2026-02-01T18:30", MealKey.SNACK, 8.0),
                LogEntry(
                    id = "g2", kind = EntryKind.GLUCOSE,
                    occurredAtMs = now, glucose = 115.0,
                    status = "recorded",
                ),
            ),
            settings,
        )!!
        assertTrue(active.messageFa.contains("حساب غذا"))
        assertTrue(active.suggestionFa.contains("دوز نهایی"))

        val high = computeMealGuidance(
            now, MealKey.SNACK,
            listOf(
                LogEntry(
                    id = "g3", kind = EntryKind.GLUCOSE,
                    occurredAtMs = now, glucose = 220.0,
                    status = "recorded",
                ),
            ),
            settings,
        )!!
        assertTrue(high.suggestionFa.contains("داخل انسولین همان غذا"))
        assertTrue(high.suggestionFa.contains("جدا نزن"))
    }
}
