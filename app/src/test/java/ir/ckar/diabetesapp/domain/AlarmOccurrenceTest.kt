package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Alarm occurrence contract: a necessary check is never deleted
 * because its minute passed, and a completed check never comes
 * back. All fixtures synthetic.
 */
class AlarmOccurrenceTest {
    private fun t(wall: String): Long = tehranWallToMs(wall)!!

    private fun meal(
        id: String, wall: String, status: String = "injected",
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = status, occurredAtMs = t(wall), meal = MealKey.LUNCH,
        glucose = 180.0, foodUnits = 5.0,
        actualUnits = 6.0, finalUnits = 6.0,
    )

    private fun glucose(id: String, wall: String, value: Double) =
        LogEntry(
            id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
            status = "done", occurredAtMs = t(wall), glucose = value,
        )

    private fun upcoming(now: String, entries: List<LogEntry>) =
        upcomingAlarms(t(now), AlarmSettings(), "11:00", 120, entries)

    @Test fun overdueTwoHourCheckStaysWithOriginalDueTime() {
        // Lunch 12:00, two-hour due 14:00, nobody opened the app
        // until 15:30: the check must still be wanted, due 14:00.
        val alarms = upcoming(
            "2027-01-10T15:30", listOf(meal("lunch", "2027-01-10T12:00")))
        val twoHour = alarms.firstOrNull {
            it.id.startsWith("twoHour:")
        }
        assertTrue("overdue check kept: $alarms", twoHour != null)
        assertEquals(t("2027-01-10T14:00"), twoHour!!.atMs)
        assertEquals("twoHour", twoHour.kind)
    }

    @Test fun completedTwoHourCheckNeverReturns() {
        val entries = listOf(
            meal("lunch", "2027-01-10T12:00"),
            glucose("post", "2027-01-10T14:05", 160.0),
        )
        val alarms = upcoming("2027-01-10T15:30", entries)
        assertTrue(alarms.none { it.id.startsWith("twoHour:") })
        val due = dueAlarms(
            t("2027-01-10T15:30"), AlarmSettings(), "11:00", 120,
            entries,
        )
        assertTrue(due.none { it.id.startsWith("twoHour:") })
    }

    @Test fun confirmDueTimeFixedAcrossRefreshes() {
        val entries = listOf(
            meal("lunch", "2027-01-10T12:00", status = "pending"))
        val early = upcoming("2027-01-10T12:20", entries)
            .first { it.id.startsWith("confirm-") }
        val late = upcoming("2027-01-10T18:00", entries)
            .first { it.id.startsWith("confirm-") }
        // Same occurrence, same due time: refresh never postpones
        // the confirmation پیگیری.
        assertEquals(t("2027-01-10T12:15"), early.atMs)
        assertEquals(early.atMs, late.atMs)
        assertEquals(early.id, late.id)
        assertEquals("confirmInsulin", late.kind)
        assertTrue(late.urgent)
    }

    @Test fun dueAlarmsCarryStableTimeAndKind() {
        val due = dueAlarms(
            t("2027-01-10T15:30"), AlarmSettings(), "11:00", 120,
            listOf(meal("lunch", "2027-01-10T12:00")),
        )
        val twoHour = due.firstOrNull { it.id.startsWith("twoHour:") }
        assertTrue("due two-hour present: $due", twoHour != null)
        assertEquals(t("2027-01-10T14:00"), twoHour!!.atMs)
        assertEquals("twoHour", twoHour.kind)
        val basal = due.firstOrNull { it.id == "basal" }
        assertTrue("missed basal due: $due", basal != null)
        assertEquals(t("2027-01-10T11:00"), basal!!.atMs)
        assertEquals("basal", basal.kind)
    }

    @Test fun hypoRetestAnchoredToTreatmentTime() {
        val entries = listOf(glucose("low", "2027-01-10T10:00", 55.0))
        val alarms = upcomingAlarms(
            t("2027-01-10T10:12"), AlarmSettings(), "11:00", 120,
            entries,
            hypoStartedAtMs = t("2027-01-10T10:00"),
            hypoRetestDueMs = t("2027-01-10T10:25"),
        )
        val retest = alarms.filter { it.id.startsWith("hypoRetest") }
        // Exactly one retest occurrence, at treatment + 15 min —
        // not a second ad-hoc alarm beside the session one.
        assertEquals(1, retest.size)
        assertEquals(t("2027-01-10T10:25"), retest[0].atMs)
        assertEquals("hypoRetest", retest[0].kind)
        assertTrue(retest[0].urgent)
    }

    @Test fun deletedMealCreatesNoCheck() {
        val deleted = meal("lunch", "2027-01-10T12:00")
            .copy(deletedAtMs = t("2027-01-10T12:30"))
        val alarms = upcoming("2027-01-10T13:00", listOf(deleted))
        assertTrue(alarms.none { it.id.startsWith("twoHour:") })
    }
}
