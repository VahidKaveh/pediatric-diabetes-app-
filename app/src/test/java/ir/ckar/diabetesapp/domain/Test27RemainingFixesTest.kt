package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.MutationState
import ir.ckar.diabetesapp.sync.QueueStore
import ir.ckar.diabetesapp.sync.QueuedMutation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Test27RemainingFixesTest {
    private fun at(wall: String): Long = tehranWallToMs(wall)!!

    @Test fun lateTwoHourGlucoseNotLabelledAfter150() {
        val lunch = LogEntry(
            id = "l", clientMutationId = "l", kind = EntryKind.MEAL, meal = MealKey.LUNCH,
            status = "injected", occurredAtMs = at("2026-01-05T13:00"),
            foodUnits = 2.0,
        )
        // test34: label window matches the official 90-150 min
        // correction window; 160 min is not a two-hour check.
        assertEquals(
            "دو ساعت بعد غذا",
            smartGlucoseLabel(at("2026-01-05T15:20"), listOf(lunch), "قبل میان‌وعده"),
        )
        assertEquals(
            "قبل میان‌وعده",
            smartGlucoseLabel(at("2026-01-05T15:40"), listOf(lunch), "قبل میان‌وعده"),
        )
    }

    @Test fun mainMealAlarmSurvivesLaterSnack() {
        val lunch = LogEntry(
            id = "l", clientMutationId = "l", kind = EntryKind.MEAL, meal = MealKey.LUNCH,
            status = "injected", occurredAtMs = at("2026-01-05T13:00"),
            foodUnits = 2.0,
        )
        val snack = LogEntry(
            id = "s", clientMutationId = "s", kind = EntryKind.MEAL, meal = MealKey.SNACK,
            status = "injected", occurredAtMs = at("2026-01-05T14:30"),
            foodUnits = 1.0,
        )
        val alarms = checkAlarms(
            at("2026-01-05T14:40"), AlarmSettings(), 120,
            listOf(lunch, snack),
        ).filter { it.kind == CheckAlarmKind.TWO_HOUR }
        assertEquals(2, alarms.size)
    }

    @Test fun deleteFailedRemovesParkedAndDependentsOnly() {
        val items = mutableListOf(
            QueuedMutation("a", "addEntry", emptyMap(),
                state = MutationState.FAILED),
            QueuedMutation("b", "updateEntry",
                mapOf("entryClientMutationId" to "a"),
                state = MutationState.PENDING),
            QueuedMutation("c", "addEntry", emptyMap(),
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
        assertFalse(q.deleteFailed("c"))
        assertTrue(q.deleteFailed("a"))
        assertEquals(listOf("c"), items.map { it.clientMutationId })
    }
}
