package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/* test47 smart next-step scenarios (synthetic): bedtime 201 two
   ways, night-snack fold into 03:00, merged correction, entry from
   another phone, urgent recheck priority. */
class Test47SmartTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    private fun meal(
        id: String, wall: String, key: MealKey = MealKey.DINNER,
        status: String = "injected", foodUnits: Double = 5.0,
        glucose: Double = 180.0, merged: Boolean = false,
        mergedId: String? = null,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = status, occurredAtMs = t(wall), meal = key,
        glucose = glucose, foodUnits = foodUnits,
        actualUnits = 6.0, finalUnits = 6.0,
        mergedCorrection = merged, mergedCorrectionEntryId = mergedId,
    )

    private fun glucose(id: String, wall: String, v: Double,
                        label: String = "") = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(wall), glucose = v,
        label = label,
    )

    private fun basal(wall: String) = LogEntry(
        id = "basal", clientMutationId = "basal", kind = EntryKind.BASAL,
        status = "done", occurredAtMs = t(wall), basalUnits = 22.0,
    )

    private fun step(now: String, entries: List<LogEntry>): NextStepDecision {
        val alarms = upcomingAlarms(
            t(now), AlarmSettings(), "11:00", 120, entries)
        return decideNextStep(NextStepInput(
            nowMs = t(now), entries = entries, basalTime = "11:00",
            bedtimeTime = "22:00", twoHourMinutes = 120,
            nightCheckEnabled = true, nextAlarms = alarms,
        ))
    }

    /* Bedtime 201, not eating: no standalone injection; the next
       step is the 03:00 night check, nothing wakes earlier. */
    @Test fun bedtime201NotEatingNextIsNightCheck() {
        val dose = DoseSettings(coefficients =
            MealKey.entries.associateWith { 2.0 })
        val d = decideStandaloneCorrection(
            201.0, t("2027-01-10T23:00"), emptyList(), dose, 2.0,
            "قبل خواب")
        assertEquals(PostMealCorrectionOutcome.BLOCKED, d.outcome)
        assertEquals(0.0, d.suggestedUnits, 0.001)
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T20:00"),
            glucose("post", "2027-01-10T22:00", 201.0, "دو ساعت بعد غذا"),
            glucose("bed", "2027-01-10T23:00", 201.0, "قبل خواب"),
        )
        val alarms = upcomingAlarms(
            t("2027-01-10T23:05"), AlarmSettings(), "11:00", 120, entries)
        assertTrue("alarms=$alarms",
            alarms.none { it.id.startsWith("twoHour:") &&
                it.atMs < t("2027-01-11T03:00") })
        val s = step("2027-01-10T23:05", entries)
        assertTrue("due=${s.due}", s.due.isEmpty())
        assertEquals(t("2027-01-11T03:00"), s.futureAtMs)
    }

    /* Bedtime 201, eating: correction rides with the snack food in
       ONE dose (food 1 x2 + correction raw 1.02 = 3.02 -> 3). */
    @Test fun bedtime201EatingCorrectionWithFoodOneDose() {
        val dose = DoseSettings(coefficients =
            MealKey.entries.associateWith { 2.0 })
        val r = calculateDose(
            glucose = 201.0, foodUnits = 1.0, meal = MealKey.SNACK,
            s = dose,
            ctx = DoseContext(entryMs = t("2027-01-10T23:00")),
        )
        assertEquals(3.0, r.suggestedUnits, 0.001)
    }

    /* Night snack after bedtime reading: its two-hour check folds
       into the 03:00 night check; no 01:20 wake-up. */
    @Test fun nightSnackCheckFoldsInto0300() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T20:00"),
            glucose("bed", "2027-01-10T23:00", 180.0, "قبل خواب"),
            meal("snack", "2027-01-10T23:20", MealKey.SNACK,
                foodUnits = 1.0, glucose = 180.0),
        )
        val alarms = upcomingAlarms(
            t("2027-01-10T23:25"), AlarmSettings(), "11:00", 120, entries)
        assertTrue("alarms=$alarms",
            alarms.none { it.id.startsWith("twoHour:snack") })
        val s = step("2027-01-10T23:25", entries)
        assertEquals(t("2027-01-11T03:00"), s.futureAtMs)
    }

    /* Merged correction injected with snack: pending row closed by
       identity, next step is the snack two-hour check only. */
    @Test fun mergedCorrectionNextStepIsSnackCheck() {
        val pending = meal("corr", "2027-01-10T14:00", MealKey.LUNCH,
            status = "pending", foodUnits = 0.0, glucose = 210.0)
            .copy(dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
                correctionForEntryKey = "lunch")
        val snack = meal("snack", "2027-01-10T14:10", MealKey.SNACK,
            foodUnits = 1.0, glucose = 210.0,
            merged = true, mergedId = "corr")
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("lunch", "2027-01-10T12:00", MealKey.LUNCH),
            pending, snack,
        )
        assertTrue(entries.openPendingMeals().isEmpty())
        val s = step("2027-01-10T14:15", entries)
        assertTrue(s.due.isEmpty())
        assertNull(s.mealStart)
        assertEquals(t("2027-01-10T16:10"), s.futureAtMs)
    }

    /* Entry logged on another phone (synced, trusted): dinner done
       there means no dinner card here; two-hour check is next.
       A pending dose from the other phone stays open here. */
    @Test fun otherPhoneEntryDrivesNextStep() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner-other", "2027-01-10T20:00"),
        )
        val s = step("2027-01-10T20:05", entries)
        assertNull(s.mealStart)
        assertEquals(t("2027-01-10T22:00"), s.futureAtMs)
        val pending = meal("pend-other", "2027-01-10T21:00",
            status = "pending")
        assertEquals(1, (entries + pending).openPendingMeals().size)
        val alarms = upcomingAlarms(
            t("2027-01-10T20:05"), AlarmSettings(), "11:00", 120,
            entries + pending)
        assertTrue(alarms.any { it.kind == "confirmInsulin" })
    }

    /* Overdue urgent hypo recheck outranks every routine card. */
    @Test fun urgentRecheckFirst() {
        val entries = listOf(basal("2027-01-10T11:00"))
        val overdue = TimedAlarm(
            id = "hypoRetest:x", atMs = t("2027-01-10T20:00"),
            titleFa = "تست دوباره افت قند", urgent = true)
        val s = decideNextStep(NextStepInput(
            nowMs = t("2027-01-10T20:05"), entries = entries,
            basalTime = "11:00", bedtimeTime = "22:00",
            twoHourMinutes = 120, nightCheckEnabled = true,
            nextAlarms = listOf(overdue),
        ))
        assertEquals(DueKind.CHECK, s.due.first())
    }

    /* Review round: zero-food main meal is standalone; merged
       without raw asks; pending blocks merged too; snack after
       meal kills old correction; no-insulin meal keeps correction (test49). */
    @Test fun reviewRoundGates() {
        val dose = DoseSettings(coefficients =
            MealKey.entries.associateWith { 1.0 })
        val zero = calculateDose(250.0, 0.0, MealKey.BREAKFAST, dose,
            DoseContext(entryMs = t("2027-01-10T09:00")))
        assertEquals(DoseOutcome.ASK, zero.outcome)
        assertEquals(0.0, zero.suggestedUnits, 0.001)
        val split = DoseSettings(coefficients = mapOf(
            MealKey.BREAKFAST to 1.5, MealKey.LUNCH to 1.5,
            MealKey.DINNER to 1.5, MealKey.SNACK to 0.5))
        val mergedNoRaw = calculateDose(300.0, 1.0, MealKey.SNACK,
            split, DoseContext(entryMs = t("2027-01-10T14:10"),
                mergedCorrection = true))
        assertEquals(DoseOutcome.ASK, mergedNoRaw.outcome)
        val mergedPending = calculateDose(210.0, 1.0, MealKey.SNACK,
            dose, DoseContext(entryMs = t("2027-01-10T14:10"),
                mergedCorrection = true,
                mergedCorrectionRawUnits = 0.6,
                pendingInsulin = true))
        assertEquals(DoseOutcome.ASK, mergedPending.outcome)
        val lunch = meal("lunch", "2027-01-10T12:00", MealKey.LUNCH)
        val snack = meal("snack", "2027-01-10T14:05", MealKey.SNACK,
            foodUnits = 1.0)
        val afterSnack = decidePostMealCorrection(
            250.0, t("2027-01-10T14:10"), listOf(lunch, snack), dose)
        assertEquals(PostMealCorrectionOutcome.BLOCKED, afterSnack.outcome)
        assertEquals(0.0, afterSnack.suggestedUnits, 0.001)
        assertTrue(afterSnack.reasonFa.contains("دوباره بگیر"))
        val noIns = meal("lunch2", "2027-01-10T12:00", MealKey.LUNCH,
            status = "no_insulin")
        /* test49 recheck: doctor's 2h correction still applies
           after a no-insulin main meal (food was eaten). */
        assertEquals(PostMealCorrectionOutcome.INJECT,
            decidePostMealCorrection(250.0, t("2027-01-10T14:00"),
                listOf(noIns), dose).outcome)
        val s = step("2027-01-10T14:10", listOf(
            basal("2027-01-10T11:00"), lunch, snack))
        assertTrue(s.due.none { it == DueKind.TWO_HOUR })
    }
}
