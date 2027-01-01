package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** test68 doctor sheet, both insulins, both directions:
 *  basal fasting >150 two days +1, fasting <80 even one day -1;
 *  NovoRapid two-hour >150 three meals coefficient up one ladder
 *  step, even one meal <80 coefficient down one step.
 *  Ladder: 0.5 0.7 1 1.2 1.5 1.7 2 2.2 2.5 2.7 3. */
class Test68DoctorTitrationTest {
    private fun t(wall: String) = tehranWallToMs(wall)!!
    private val dose = DoseSettings(basalUnits = 22.0)
    private val rule = DoctorTitrationSettings()

    private fun fasting(id: String, wall: String, v: Double) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(wall), glucose = v,
        label = "ناشتا / قبل صبحانه",
    )

    private fun meal(id: String, wall: String, coeff: Double = 2.0) =
        LogEntry(
            id = id, clientMutationId = id, kind = EntryKind.MEAL,
            status = "injected", occurredAtMs = t(wall),
            meal = MealKey.LUNCH, coefficient = coeff,
        )

    private fun check(id: String, wall: String, v: Double) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(wall), glucose = v,
        label = "دو ساعت بعد غذا",
    )

    @Test fun ladderIsDoctorSheetPattern() {
        assertEquals(
            listOf(0.5, 0.7, 1.0, 1.2, 1.5, 1.7, 2.0, 2.2, 2.5, 2.7, 3.0),
            DOCTOR_COEFFICIENT_LADDER,
        )
    }

    @Test fun basalUpTwoFastingDaysAbove150() {
        val p = titrationProposals(
            listOf(
                fasting("f1", "2027-01-09T09:00", 194.0),
                fasting("f2", "2027-01-10T09:00", 201.0),
            ), dose, 2.0, rule, t("2027-01-10T10:00"),
        ).single { it.kind == TitrationKind.BASAL_UP }
        assertEquals(22.0, p.fromValue, 0.0)
        assertEquals(23.0, p.toValue, 0.0)
        assertTrue(p.autoApply)
        assertEquals(2, p.evidence.size)
    }

    @Test fun basalNoUpWhenOneFastingNormal() {
        val proposals = titrationProposals(
            listOf(
                fasting("f1", "2027-01-09T09:00", 194.0),
                fasting("f2", "2027-01-10T09:00", 140.0),
            ), dose, 2.0, rule, t("2027-01-10T10:00"),
        )
        assertFalse(proposals.any { it.kind == TitrationKind.BASAL_UP })
    }

    @Test fun basalDownEvenOneFastingBelow80() {
        val p = titrationProposals(
            listOf(fasting("f1", "2027-01-10T09:00", 72.0)),
            dose, 2.0, rule, t("2027-01-10T10:00"),
        ).single { it.kind == TitrationKind.BASAL_DOWN }
        assertEquals(22.0, p.fromValue, 0.0)
        assertEquals(21.0, p.toValue, 0.0)
        assertTrue(p.autoApply)
        assertTrue(p.key.startsWith("basal-down:fasting:"))
        assertTrue(p.reasonFa.contains("۷۲"))
    }

    @Test fun basalDownNotRepeatedForSameReading() {
        val key = "basal-down:fasting:2027-01-10:f1"
        val proposals = titrationProposals(
            listOf(fasting("f1", "2027-01-10T09:00", 72.0)),
            DoseSettings(basalUnits = 21.0), 2.0,
            rule.copy(appliedKeys = listOf(key)),
            t("2027-01-10T10:00"),
        )
        assertFalse(proposals.any {
            it.kind == TitrationKind.BASAL_DOWN && it.autoApply
        })
    }

    @Test fun coefficientUpThreeMealsAbove150() {
        val entries = listOf(
            meal("m1", "2027-01-08T13:00"), check("g1", "2027-01-08T15:00", 190.0),
            meal("m2", "2027-01-09T13:00"), check("g2", "2027-01-09T15:00", 205.0),
            meal("m3", "2027-01-10T13:00"), check("g3", "2027-01-10T15:00", 215.0),
        )
        val p = titrationProposals(
            entries, dose, 2.0, rule, t("2027-01-10T16:00"),
        ).single { it.kind == TitrationKind.COEFFICIENT_UP }
        assertEquals(2.0, p.fromValue, 0.0)
        assertEquals(2.2, p.toValue, 0.0)
        assertTrue(p.autoApply)
    }

    @Test fun coefficientDownEvenOneMealBelow80() {
        val entries = listOf(
            meal("m1", "2027-01-10T13:00"),
            check("g1", "2027-01-10T15:00", 75.0),
        )
        val p = titrationProposals(
            entries, dose, 2.0, rule, t("2027-01-10T16:00"),
        ).single { it.kind == TitrationKind.COEFFICIENT_DOWN }
        assertEquals(2.0, p.fromValue, 0.0)
        assertEquals(1.7, p.toValue, 0.0)
        assertTrue(p.autoApply)
        assertTrue(p.reasonFa.contains("۷۵"))
    }

    @Test fun coefficientNoDownWhenNewerReadingNormal() {
        val entries = listOf(
            meal("m1", "2027-01-09T13:00"),
            check("g1", "2027-01-09T15:00", 75.0),
            meal("m2", "2027-01-10T13:00"),
            check("g2", "2027-01-10T15:00", 130.0),
        )
        val proposals = titrationProposals(
            entries, dose, 2.0, rule, t("2027-01-10T16:00"),
        )
        assertFalse(proposals.any {
            it.kind == TitrationKind.COEFFICIENT_DOWN
        })
    }

    @Test fun coefficientDownAtLadderBottomStops() {
        val entries = listOf(
            meal("m1", "2027-01-10T13:00", coeff = 0.5),
            check("g1", "2027-01-10T15:00", 75.0),
        )
        val proposals = titrationProposals(
            entries, dose, 0.5, rule, t("2027-01-10T16:00"),
        )
        assertFalse(proposals.any {
            it.kind == TitrationKind.COEFFICIENT_DOWN
        })
    }

    @Test fun firstApplyExplanationAndNotificationCarryReason() {
        val (title, body) = titrationNotificationFa(
            TitrationKind.COEFFICIENT_DOWN, 2.0, 1.7,
            titrationSimpleReasonFa(
                TitrationKind.COEFFICIENT_DOWN, rule),
        )
        assertTrue(title.contains("کمتر"))
        assertTrue(body.contains("دستور پزشک"))
        val explanation = titrationExplanation(
            key = "coeff-down:g1",
            kind = TitrationKind.COEFFICIENT_DOWN,
            fromValue = 2.0, toValue = 1.7, reasonFa = "",
            evidence = listOf(TitrationEvidence(
                t("2027-01-10T15:00"), 75.0, "قند دو ساعت بعد ناهار")),
            rule = rule, appliedAtMs = t("2027-01-10T15:05"),
            nowMs = t("2027-01-10T16:00"),
        )
        assertTrue(explanation.evidenceLinesFa.single().contains("۷۵"))
        assertTrue(explanation.ruleFa.contains("یک وعده"))
    }
}
