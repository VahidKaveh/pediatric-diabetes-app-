package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** test23: strict next-step timing. Synthetic data only.
 *  Defect: snack 16:55, home card said «وقت تست دو ساعت بعد غذا»
 *  at 18:09 while the real due time was 18:55. */
class Test23NextStepTimingTest {
    private fun t(w: String) = tehranWallToMs(w)!!
    private fun meal(id: String, w: String, key: MealKey) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = "injected", occurredAtMs = t(w), meal = key,
        glucose = 200.0, foodUnits = 3.0, actualUnits = 5.0,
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
    private fun decide(now: String, entries: List<LogEntry>) =
        decideNextStep(NextStepInput(
            nowMs = t(now), entries = entries,
            basalTime = "11:00", bedtimeTime = "22:30",
            twoHourMinutes = 120, nightCheckEnabled = true,
        ))

    @Test fun snack1655NotDueAt1809DueAt1855() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("snack", "2027-01-10T16:55", MealKey.SNACK),
        )
        assertFalse(
            "18:09 must not show two-hour due",
            decide("2027-01-10T18:09", entries).due
                .contains(DueKind.TWO_HOUR),
        )
        assertFalse(
            "18:54 must not show two-hour due",
            decide("2027-01-10T18:54", entries).due
                .contains(DueKind.TWO_HOUR),
        )
        assertTrue(
            "18:55 must show two-hour due",
            decide("2027-01-10T18:55", entries).due
                .contains(DueKind.TWO_HOUR),
        )
    }

    @Test fun staleLunchCardDoesNotResurrectAfterSnack() {
        // Lunch two-hour reading never recorded; snack starts a new
        // cycle. At 18:09 neither lunch (stale) nor snack (early)
        // may show the two-hour card.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("lunch", "2027-01-10T12:45", MealKey.LUNCH),
            meal("snack", "2027-01-10T16:55", MealKey.SNACK),
        )
        assertFalse(
            decide("2027-01-10T18:09", entries).due
                .contains(DueKind.TWO_HOUR),
        )
        assertTrue(
            decide("2027-01-10T18:55", entries).due
                .contains(DueKind.TWO_HOUR),
        )
    }

    @Test fun recordedTwoHourReadingClearsCardImmediately() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("snack", "2027-01-10T16:55", MealKey.SNACK),
            glucose("g", "2027-01-10T18:56", 180.0),
        )
        assertFalse(
            decide("2027-01-10T18:57", entries).due
                .contains(DueKind.TWO_HOUR),
        )
    }

    @Test fun manualPastMealTimeUsesRealTime() {
        // Meal eaten 15:00, entered later with manual time: due 17:00.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("snack", "2027-01-10T15:00", MealKey.SNACK),
        )
        assertFalse(
            decide("2027-01-10T16:59", entries).due
                .contains(DueKind.TWO_HOUR),
        )
        assertTrue(
            decide("2027-01-10T17:00", entries).due
                .contains(DueKind.TWO_HOUR),
        )
    }

    @Test fun midnightMealDueAfterMidnight() {
        val entries = listOf(
            meal("dinner", "2027-01-10T23:30", MealKey.DINNER),
        )
        assertFalse(
            decide("2027-01-11T01:29", entries).due
                .contains(DueKind.TWO_HOUR),
        )
        assertTrue(
            decide("2027-01-11T01:30", entries).due
                .contains(DueKind.TWO_HOUR),
        )
    }

    @Test fun alarmListHasOnlyLatestMealTwoHour() {
        val entries = listOf(
            meal("lunch", "2027-01-10T12:45", MealKey.LUNCH),
            meal("snack", "2027-01-10T16:55", MealKey.SNACK),
        )
        val alarms = upcomingAlarms(
            t("2027-01-10T18:09"), AlarmSettings(), "11:00", 120,
            entries,
        )
        val twoHour = alarms.filter { it.id.startsWith("twoHour:") }
        assertTrue(
            "only snack two-hour alarm, at 18:55: $twoHour",
            twoHour.size == 1 &&
                twoHour[0].atMs == t("2027-01-10T18:55"),
        )
    }
}
