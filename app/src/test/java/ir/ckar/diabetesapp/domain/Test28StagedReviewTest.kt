package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.platform.isStaleAlarmNotification
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.MutationState
import ir.ckar.diabetesapp.sync.QueueStore
import ir.ckar.diabetesapp.sync.QueuedMutation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Test28StagedReviewTest {
    private fun at(wall: String): Long = tehranWallToMs(wall)!!

    @Test fun legacyHashNotificationIsStale() {
        // Old builds: hash id, no tag, alarm channel.
        assertTrue(isStaleAlarmNotification(
            12345, null, "alarms_high", setOf("bedtime@1"), 1001))
        assertTrue(isStaleAlarmNotification(
            1001, "highRecheck:x@1", "alarms_high",
            setOf("bedtime@1"), 1001))
        assertFalse(isStaleAlarmNotification(
            1001, "bedtime@1", "alarms_high",
            setOf("bedtime@1"), 1001))
        assertFalse(isStaleAlarmNotification(
            1001, "test-alarm", "alarms_high", emptySet(), 1001))
    }

    @Test fun injectionWarningClearsAfterLaterEntryAndTime() {
        fun meal(id: String, wall: String, units: Double) = LogEntry(
            id = id, clientMutationId = id, kind = EntryKind.MEAL,
            meal = MealKey.SNACK, status = "injected",
            occurredAtMs = at(wall), actualUnits = units,
            finalUnits = units, foodUnits = 1.0,
        )
        val entries = listOf(
            meal("a", "2026-01-05T16:55", 5.0),
            meal("b", "2026-01-05T18:54", 5.0),
            meal("c", "2026-01-05T21:34", 3.0),
        )
        // 22:13 witness: afternoon pair must not warn.
        assertNull(todaySummary(
            entries, at("2026-01-05T22:13")).injectionWarningFa)
        // Right after the close pair it still warns.
        assertTrue(todaySummary(
            entries.take(2), at("2026-01-05T19:30"))
            .injectionWarningFa != null)
    }

    @Test fun deleteQueuedWrongEntryNeverResurrects() {
        val items = mutableListOf(
            QueuedMutation("a", "addEntry", emptyMap(),
                state = MutationState.PENDING),
            QueuedMutation("b", "addEntry", emptyMap(),
                state = MutationState.PENDING),
        )
        val store = object : QueueStore {
            override fun all() = items.toList()
            override fun byId(id: String) = items.firstOrNull {
                it.clientMutationId == id
            }
            override fun insert(m: QueuedMutation): Boolean {
                items += m; return true
            }
            override fun update(m: QueuedMutation) {}
            override fun delete(id: String) {
                items.removeAll { it.clientMutationId == id }
            }
            override fun nextSeq() = 99L
        }
        val q = MutationQueue(store)
        assertTrue(q.deleteQueuedOrFailed("a"))
        assertEquals(listOf("b"), items.map { it.clientMutationId })
    }

    @Test fun bedtimeDefaultIs2330Everywhere() {
        assertEquals("23:30", AlarmSettings().bedtime.time)
        assertEquals(
            "23:30",
            ir.ckar.diabetesapp.ui.AlarmTimesUiState().bedtimeTime,
        )
    }
}
