package ir.ckar.diabetesapp.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * پیگیری policy: an alarm is done only when the domain stops
 * wanting it — never merely because it fired, was swiped away,
 * or a refresh ran.
 */
class AlarmFollowUpTest {

    private fun alarm(
        id: String, kind: String = "twoHour",
        due: Long = 1_000_000L, trigger: Long = due,
        attempt: Int = 0, repeat: Int = 15,
    ) = ScheduledAlarm(
        id = id, kind = kind, triggerAtMillis = trigger,
        titleFa = "t", bodyFa = "b", destination = "GLUCOSE",
        dueAtMs = due, repeatMinutes = repeat, attempt = attempt,
    )

    @Test fun followUpRepeatsUntilHorizon() {
        val due = 1_000_000L
        var fired = due
        var attempt = 1
        var count = 0
        while (true) {
            val next = nextAlarmFollowUpMs(
                "twoHour", due, fired, attempt, 15) ?: break
            assertTrue(next > fired)
            fired = next; attempt++; count++
            assertTrue(count < 100)
        }
        // 4 h horizon at 15/15/15/30/60... backoff: several
        // re-alerts, last one inside the horizon, none beyond.
        assertTrue(count >= 6)
        assertTrue(fired <= due + 240 * 60000L)
    }

    @Test fun hypoRepeatNeverDelayedByFamilySetting() {
        assertEquals(15, alarmFollowUpDelayMinutes("hypoRetest", 1, 120))
        assertEquals(5, alarmFollowUpDelayMinutes("hypoRetest", 1, 5))
        assertEquals(30, alarmFollowUpDelayMinutes("confirmInsulin", 1, 120))
    }

    @Test fun ordinaryCheckBacksOffButKeepsRepeating() {
        assertEquals(15, alarmFollowUpDelayMinutes("twoHour", 1, 15))
        assertEquals(15, alarmFollowUpDelayMinutes("twoHour", 3, 15))
        assertEquals(30, alarmFollowUpDelayMinutes("twoHour", 4, 15))
        assertEquals(60, alarmFollowUpDelayMinutes("twoHour", 5, 15))
        assertEquals(60, alarmFollowUpDelayMinutes("basal", 9, 15))
    }

    @Test fun testAlarmNeverFollowsUp() {
        assertNull(nextAlarmFollowUpMs("test", 0, 0, 1, 15))
    }

    @Test fun confirmFollowUpLastsADay() {
        val due = 0L
        val next = nextAlarmFollowUpMs(
            "confirmInsulin", due, due + 23 * 3600000L, 40, 15)
        assertTrue(next != null)
        assertNull(nextAlarmFollowUpMs(
            "confirmInsulin", due, due + 24 * 3600000L, 41, 15))
    }

    @Test fun reconcileKeepsMidFollowUpChainUntouched() {
        val now = 2_000_000L
        val existing = alarm(
            "twoHour:x@1000000", due = 1_000_000L,
            trigger = now + 10 * 60000L, attempt = 2,
        )
        val wanted = alarm("twoHour:x@1000000", due = 1_000_000L)
        val plan = reconcileAlarms(listOf(wanted), listOf(existing), now)
        assertTrue(plan.cancelIds.isEmpty())
        assertEquals(1, plan.schedule.size)
        // Trigger and attempt preserved: refresh must not reset
        // the پیگیری clock or re-alert immediately.
        assertEquals(now + 10 * 60000L, plan.schedule[0].triggerAtMillis)
        assertEquals(2, plan.schedule[0].attempt)
    }

    @Test fun reconcileFiresOverdueImmediately() {
        val now = 5_000_000L
        val wanted = alarm("basal@1000000", kind = "basal", due = 1_000_000L)
        val plan = reconcileAlarms(listOf(wanted), emptyList(), now)
        assertEquals(now + 3_000, plan.schedule[0].triggerAtMillis)
        assertEquals(0, plan.schedule[0].attempt)
    }

    @Test fun reconcileCancelsCompletedCheckOnly() {
        val now = 2_000_000L
        val done = alarm(
            "twoHour:x@1000000", due = 1_000_000L,
            trigger = now + 60000L, attempt = 1,
        )
        val stillWanted = alarm(
            "basal@3000000", kind = "basal", due = 3_000_000L)
        val test = alarm("test-alarm", kind = "test", due = now + 60000L)
        val plan = reconcileAlarms(
            listOf(stillWanted), listOf(done, stillWanted, test), now)
        // Completed check cancelled; test alarm never touched.
        assertEquals(listOf("twoHour:x@1000000"), plan.cancelIds)
    }

    @Test fun reconcileRearmsExhaustedButStillWantedCheck() {
        val now = 50_000_000L
        val existing = alarm(
            "confirm-m1@1000000", kind = "confirmInsulin",
            due = 1_000_000L, trigger = now - 3600000L, attempt = 30,
        )
        val wanted = alarm(
            "confirm-m1@1000000", kind = "confirmInsulin",
            due = 1_000_000L)
        val plan = reconcileAlarms(listOf(wanted), listOf(existing), now)
        assertTrue(plan.cancelIds.isEmpty())
        assertEquals(now + 3_000, plan.schedule[0].triggerAtMillis)
        assertEquals(30, plan.schedule[0].attempt)
    }

    @Test fun occurrenceIdentitySeparatesDays() {
        val today = alarmOccurrenceId("basal", 1_000_000L)
        val tomorrow = alarmOccurrenceId("basal", 1_000_000L + 86400000L)
        assertTrue(today != tomorrow)
    }

    @Test fun channelVariantsHonorSoundAndVibrate() {
        // Default bypasses silent/DND (test31).
        assertEquals("alarms_dnd",
            NotificationChannels.channelForKind("twoHour", true, true))
        assertEquals("alarms_nosound_dnd",
            NotificationChannels.channelForKind("twoHour", false, true))
        assertEquals("alarms",
            NotificationChannels.channelForKind(
                "twoHour", true, true, bypassDnd = false))
        assertEquals("alarms_novibrate_dnd",
            NotificationChannels.channelForKind("basal", true, false))
        assertEquals("hypo_quiet_dnd",
            NotificationChannels.channelForKind("hypoRetest", false, false))
        assertEquals("confirm_dnd",
            NotificationChannels.channelForKind(
                "confirmInsulin", true, true))
        assertEquals("sync",
            NotificationChannels.channelForKind("sync", true, true))
    }
}
