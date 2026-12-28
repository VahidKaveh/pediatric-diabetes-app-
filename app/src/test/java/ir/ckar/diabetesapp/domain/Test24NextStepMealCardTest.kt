package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** test24: meal-start card timing. Synthetic data only.
 *  Defect: evening food 18:54, home card said «وقت شام است» at
 *  18:55 while routine dinner is 20:00 and food was just eaten. */
class Test24NextStepMealCardTest {
    private fun t(w: String) = tehranWallToMs(w)!!
    private fun meal(id: String, w: String, key: MealKey) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = "injected", occurredAtMs = t(w), meal = key,
        glucose = 200.0, foodUnits = 2.0, actualUnits = 5.0,
        finalUnits = 5.0,
    )
    private fun glucose(id: String, w: String, v: Double) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(w), glucose = v,
    )
    private fun basal(w: String) = LogEntry(
        id = "basal", clientMutationId = "basal",
        kind = EntryKind.BASAL, status = "done", occurredAtMs = t(w),
    )
    private fun decide(
        now: String, entries: List<LogEntry>,
        dinnerTime: String = "20:00",
    ) = decideNextStep(NextStepInput(
        nowMs = t(now), entries = entries,
        basalTime = "11:00", bedtimeTime = "23:30",
        twoHourMinutes = 120, nightCheckEnabled = true,
        dinnerTime = dinnerTime,
    ))

    @Test fun eveningFood1854NoDinnerCard1855Or2000Due2054() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("snack", "2027-01-10T16:55", MealKey.SNACK),
            meal("evening", "2027-01-10T18:54", MealKey.SNACK),
        )
        assertEquals(null, decide("2027-01-10T18:55", entries).mealStart)
        assertEquals(null, decide("2027-01-10T19:30", entries).mealStart)
        assertEquals(null, decide("2027-01-10T20:00", entries).mealStart)
        assertEquals(null, decide("2027-01-10T20:53", entries).mealStart)
        val due = decide("2027-01-10T20:54", entries)
        assertTrue(due.due.contains(DueKind.TWO_HOUR))
        assertEquals(null, due.mealStart)
    }

    @Test fun dinnerCardOnlyNearRoutineWhenNoRecentFood() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("snack", "2027-01-10T16:30", MealKey.SNACK),
            glucose("g", "2027-01-10T18:30", 180.0),
        )
        assertEquals(null, decide("2027-01-10T18:55", entries).mealStart)
        assertEquals(null, decide("2027-01-10T19:29", entries).mealStart)
        assertEquals(
            MealKey.DINNER,
            decide("2027-01-10T19:30", entries).mealStart,
        )
        assertEquals(
            MealKey.DINNER,
            decide("2027-01-10T20:00", entries).mealStart,
        )
        assertEquals(null, decide("2027-01-10T22:00", entries).mealStart)
    }

    @Test fun closeAndFarMealGaps() {
        // Close gap: lunch 12:45, snack routine 16:30 but lunch
        // two-hour check pending until 14:45; no snack card early.
        val close = listOf(
            basal("2027-01-10T11:00"),
            meal("lunch", "2027-01-10T14:50", MealKey.LUNCH),
        )
        assertEquals(null, decide("2027-01-10T16:30", close).mealStart)
        assertTrue(
            decide("2027-01-10T16:50", close).due
                .contains(DueKind.TWO_HOUR),
        )
        // Far gap: snack 16:30 done and checked; dinner card at 20:00.
        val far = listOf(
            basal("2027-01-10T11:00"),
            meal("snack", "2027-01-10T16:30", MealKey.SNACK),
            glucose("g", "2027-01-10T18:30", 170.0),
        )
        assertEquals(
            MealKey.DINNER, decide("2027-01-10T20:00", far).mealStart,
        )
    }

    @Test fun manualPastTimeAndSecondPhoneEntry() {
        // Food eaten 18:54 entered later from second phone with
        // manual time: same decision as on-time entry.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("evening", "2027-01-10T18:54", MealKey.SNACK),
        )
        assertEquals(null, decide("2027-01-10T20:00", entries).mealStart)
        assertTrue(
            decide("2027-01-10T20:54", entries).due
                .contains(DueKind.TWO_HOUR),
        )
    }

    @Test fun midnightAndWeekendRoutine() {
        val late = listOf(
            meal("dinner", "2027-01-10T23:30", MealKey.DINNER),
        )
        assertEquals(null, decide("2027-01-11T00:30", late).mealStart)
        assertTrue(
            decide("2027-01-11T01:30", late).due
                .contains(DueKind.TWO_HOUR),
        )
        // Weekend learned dinner 21:00: no card at 20:00, card 20:30.
        val entries = listOf(basal("2027-01-10T11:00"))
        assertEquals(
            null,
            decide("2027-01-10T20:00", entries, "21:00").mealStart,
        )
        assertEquals(
            MealKey.DINNER,
            decide("2027-01-10T20:30", entries, "21:00").mealStart,
        )
    }

    @Test fun hypoAndSickDoNotRaiseMealCard() {
        // Low reading after evening food: two-hour/hypo path owns
        // the card; dinner card must not appear.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("evening", "2027-01-10T18:54", MealKey.SNACK),
            glucose("low", "2027-01-10T19:40", 65.0),
        )
        assertEquals(null, decide("2027-01-10T20:00", entries).mealStart)
    }

    @Test fun beforeDinnerAlarmSuppressedByRecentFood() {
        val entries = listOf(
            meal("evening", "2027-01-10T18:54", MealKey.SNACK),
        )
        val upcoming = upcomingAlarms(
            t("2027-01-10T18:55"), AlarmSettings(), "11:00", 120,
            entries,
        )
        val beforeDinner = upcoming.first { it.id == "beforeDinner" }
        assertTrue(
            "before-dinner alarm moves to tomorrow: $beforeDinner",
            beforeDinner.atMs > t("2027-01-11T00:00"),
        )
        assertTrue(
            upcoming.any {
                it.id.startsWith("twoHour:") &&
                    it.atMs == t("2027-01-10T20:54")
            },
        )
        val due = dueAlarms(
            t("2027-01-10T20:00"), AlarmSettings(), "11:00", 120,
            entries,
        )
        assertFalse(due.any { it.id == "beforeDinner" })
    }

    @Test fun beforeDinnerAlarmNormalWhenNoRecentFood() {
        val entries = listOf(
            meal("snack", "2027-01-10T16:30", MealKey.SNACK),
            glucose("g", "2027-01-10T18:30", 170.0),
        )
        val upcoming = upcomingAlarms(
            t("2027-01-10T18:55"), AlarmSettings(), "11:00", 120,
            entries,
        )
        assertEquals(
            t("2027-01-10T20:00"),
            upcoming.first { it.id == "beforeDinner" }.atMs,
        )
    }

    @Test fun serverRecordedGlucoseCancelsTwoHourAlarm() {
        // Evening food recorded on the server at 18:54 with its
        // glucose; before the covering reading the two-hour alarm
        // exists, after the server entry arrives it must vanish so
        // the phone stays silent.
        val food = listOf(
            meal("evening", "2027-01-10T18:54", MealKey.SNACK),
        )
        val before = upcomingAlarms(
            t("2027-01-10T20:50"), AlarmSettings(), "11:00", 120, food,
        )
        assertTrue(before.any { it.id.startsWith("twoHour:") })
        val afterServerEntry = food + glucose(
            "server-g", "2027-01-10T20:54", 190.0)
        val after = upcomingAlarms(
            t("2027-01-10T20:55"), AlarmSettings(), "11:00", 120,
            afterServerEntry,
        )
        assertFalse(
            "completed two-hour alarm must cancel: $after",
            after.any { it.id.startsWith("twoHour:") },
        )
        val due = dueAlarms(
            t("2027-01-10T20:55"), AlarmSettings(), "11:00", 120,
            afterServerEntry,
        )
        assertFalse(due.any { it.id.startsWith("twoHour:") })
    }
}
