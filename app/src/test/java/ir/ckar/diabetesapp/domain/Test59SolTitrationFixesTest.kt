package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sol review fixes: hold bypasses, consumed/stale basal evidence,
 *  measurement-day lows, coefficient cap, stable basal-down key,
 *  mother streak count, yesterday-basal wording. Synthetic only. */
class Test59SolTitrationFixesTest {
    private fun t(wall: String) = tehranWallToMs(wall)!!
    private val dose = DoseSettings(basalUnits = 22.0)

    private fun meal(id: String, wall: String, coeff: Double = 2.0) =
        LogEntry(
            id = id, clientMutationId = id, kind = EntryKind.MEAL,
            status = "injected", occurredAtMs = t(wall),
            meal = MealKey.LUNCH, coefficient = coeff,
        )

    private fun check(id: String, wall: String, value: Double) =
        LogEntry(
            id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
            status = "done", occurredAtMs = t(wall), glucose = value,
            label = "دو ساعت بعد غذا",
        )

    private fun fasting(id: String, wall: String, value: Double) =
        LogEntry(
            id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
            status = "done", occurredAtMs = t(wall), glucose = value,
            label = "ناشتا / قبل صبحانه",
        )

    private fun threeHighs() = listOf(
        meal("m1", "2027-01-08T13:00"), check("g1", "2027-01-08T15:00", 190.0),
        meal("m2", "2027-01-09T13:00"), check("g2", "2027-01-09T15:00", 205.0),
        meal("m3", "2027-01-10T13:00"), check("g3", "2027-01-10T15:00", 215.0),
    )

    @Test fun fastingLowTodayHoldsCoefficientBeforeBasalInjected() {
        val entries = threeHighs() +
            fasting("low", "2027-01-10T09:00", 64.0)
        val watch = coefficientWatch(
            entries, dose, 2.0, DoctorTitrationSettings(),
            t("2027-01-10T16:00"),
        )!!
        assertTrue(watch.heldForFeverAndBasal)
        assertFalse(watch.proposalReady)
    }

    @Test fun nightLowTodayDoesNotHoldCoefficient() {
        // C54-08: a night low does not change basal, so it must
        // not hold the coefficient step as a basal change.
        val entries = threeHighs() + fasting("low", "2027-01-10T03:00", 64.0)
            .copy(label = "چک شب")
        val watch = coefficientWatch(
            entries, dose, 2.0, DoctorTitrationSettings(),
            t("2027-01-10T16:00"),
        )!!
        assertFalse(watch.heldForFeverAndBasal)
        assertTrue(watch.proposalReady)
    }

    @Test fun basalAppliedTodayHoldsCoefficientDespiteOldEvidenceKey() {
        val rule = DoctorTitrationSettings(
            appliedKeys = listOf("basal-up:2027-01-09:f1:f2"),
            lastApplied = TitrationApplied(
                "basal-up:2027-01-09:f1:f2", TitrationKind.BASAL_UP,
                22.0, 23.0, t("2027-01-10T09:00"), "",
            ),
        )
        val watch = coefficientWatch(
            threeHighs(), dose, 2.0, rule, t("2027-01-10T16:00"),
        )!!
        assertTrue(watch.heldForFeverAndBasal)
    }

    @Test fun basalUpAndCoefficientUpNeverSameSnapshot() {
        val entries = threeHighs() + listOf(
            fasting("f1", "2027-01-09T09:00", 194.0),
            fasting("f2", "2027-01-10T09:00", 201.0),
        )
        val proposals = titrationProposals(
            entries, dose, 2.0, DoctorTitrationSettings(),
            t("2027-01-10T16:00"),
        )
        assertTrue(proposals.any { it.kind == TitrationKind.BASAL_UP })
        assertFalse(proposals.any {
            it.kind == TitrationKind.COEFFICIENT_UP
        })
    }

    @Test fun consumedFastingEvidenceCannotRatchetBasal() {
        val rule = DoctorTitrationSettings(
            lastApplied = TitrationApplied(
                "basal-up:2027-01-10:f1:f2", TitrationKind.BASAL_UP,
                22.0, 23.0, t("2027-01-10T09:30"), "",
            ),
        )
        val entries = listOf(
            fasting("f2", "2027-01-10T09:00", 201.0),
            fasting("f3", "2027-01-11T09:00", 202.0),
        )
        val proposals = titrationProposals(
            entries, dose.copy(basalUnits = 23.0), 2.0, rule,
            t("2027-01-11T10:00"),
        )
        assertFalse(proposals.any { it.kind == TitrationKind.BASAL_UP })
    }

    @Test fun stalePairAfterTodaysBasalDoesNotApply() {
        val entries = listOf(
            fasting("f1", "2027-01-09T09:00", 194.0),
            fasting("f2", "2027-01-10T09:00", 201.0),
            LogEntry(
                id = "b1", clientMutationId = "b1",
                kind = EntryKind.BASAL, status = "done",
                occurredAtMs = t("2027-01-11T11:00"), basalUnits = 22.0,
            ),
        )
        val proposals = titrationProposals(
            entries, dose, 2.0, DoctorTitrationSettings(),
            t("2027-01-11T12:00"),
        )
        assertFalse(proposals.any { it.kind == TitrationKind.BASAL_UP })
    }

    @Test fun lowMeasuredYesterdayStoredTodayDoesNotReduceBasal() {
        val row = LogEntry(
            id = "meal-low", clientMutationId = "meal-low",
            kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = t("2027-01-10T00:10"), glucose = 75.0,
            glucoseMeasuredAtMs = t("2027-01-09T23:55"),
            meal = MealKey.DINNER, coefficient = 2.0,
        )
        val eff = effectiveBasalToday(
            listOf(row), dose, DoctorTitrationSettings(),
            t("2027-01-10T10:00"),
        )
        assertFalse(eff.reduced)
        assertEquals(22.0, eff.units, 0.0)
    }

    @Test fun coefficientNeverExceedsDoctorCap() {
        val entries = listOf(
            meal("m1", "2027-01-08T13:00", 3.0),
            check("g1", "2027-01-08T15:00", 190.0),
            meal("m2", "2027-01-09T13:00", 3.0),
            check("g2", "2027-01-09T15:00", 205.0),
        )
        val rule = DoctorTitrationSettings(
            coefficientSteps = listOf(0.5, 0.7, 1.0, 1.2, 1.5, 1.7, 2.0, 2.2, 2.5, 2.7, 3.0),
        )
        assertEquals(
            null,
            coefficientWatch(
                entries, dose, 3.0, rule, t("2027-01-09T16:00"),
            ),
        )
    }

    @Test fun basalDownFastingKeyStableAcrossBasalValueSync() {
        val low = fasting("low", "2027-01-10T09:00", 64.0)
        fun keyFor(units: Double) = titrationProposals(
            listOf(low), dose.copy(basalUnits = units), 2.0,
            DoctorTitrationSettings(), t("2027-01-10T10:00"),
        ).single { it.kind == TitrationKind.BASAL_DOWN }.key
        assertEquals(keyFor(22.0), keyFor(23.0))
        assertEquals(
            "basal-down:fasting:2027-01-10:low", keyFor(22.0))
    }

    @Test fun motherCopyUsesRealStreakCountWhenHeld() {
        val entries = threeHighs() + LogEntry(
            id = "sick", clientMutationId = "sick",
            kind = EntryKind.NOTE, status = "done",
            occurredAtMs = t("2027-01-10T08:00"), sickDay = true,
        )
        val watch = coefficientWatch(
            entries, dose, 2.0, DoctorTitrationSettings(),
            t("2027-01-10T16:00"),
        )!!
        assertEquals(3, watch.streak)
        val (title, _) = simplifyMotherTitrationFa(null, watch)!!
        assertTrue(title.contains("۳ بار"))
        assertFalse(title.contains("دو بار"))
    }

    @Test fun yesterdayUnloggedBasalWordingIsNotTodaysDose() {
        val entries = listOf(
            LogEntry(
                id = "b0", clientMutationId = "b0",
                kind = EntryKind.BASAL, status = "done",
                occurredAtMs = t("2027-01-08T11:00"), basalUnits = 22.0,
            ),
        )
        val decision = decideNextStep(
            NextStepInput(
                nowMs = t("2027-01-10T08:00"), entries = entries,
                basalTime = "11:00", bedtimeTime = "22:00",
                twoHourMinutes = 120, nightCheckEnabled = true,
            ),
        )
        val basalItem = decision.dueItems
            .first { it.kind == DueKind.BASAL }
        assertTrue(basalItem.whyFa.contains("دیروز"))
        assertTrue(basalItem.whyFa.contains("نوبت امروز"))
    }
}
