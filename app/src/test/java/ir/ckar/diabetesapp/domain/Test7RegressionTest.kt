package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.integration.settingsFromMap
import ir.ckar.diabetesapp.integration.settingsToMap
import ir.ckar.diabetesapp.sync.InMemoryQueueStore
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.TransportOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** test7 regressions from the external test6 review (synthetic data). */
class Test7RegressionTest {
    private fun meal(atMs: Long, key: MealKey = MealKey.LUNCH) = LogEntry(
        id = "m1", clientMutationId = "m1", kind = EntryKind.MEAL,
        status = "injected", occurredAtMs = atMs, meal = key,
        glucose = 140.0, finalUnits = 2.0, actualUnits = 2.0,
    )

    @Test fun correctionWindowIs90To150() {
        val t0 = 1_700_000_000_000L
        val dose = DoseSettings()
        fun at(min: Long) = decidePostMealCorrection(
            250.0, t0 + min * 60000, listOf(meal(t0)), dose,
        ).outcome
        assertEquals(PostMealCorrectionOutcome.NONE, at(89))
        assertTrue(at(90) != PostMealCorrectionOutcome.NONE)
        assertTrue(at(120) != PostMealCorrectionOutcome.NONE)
        assertTrue(at(150) != PostMealCorrectionOutcome.NONE)
        assertEquals(PostMealCorrectionOutcome.NONE, at(151))
        assertEquals(PostMealCorrectionOutcome.NONE, at(300))
        // Exactly 150: no correction (doctor: only above 150).
        assertEquals(
            PostMealCorrectionOutcome.NONE,
            decidePostMealCorrection(
                150.0, t0 + 120 * 60000, listOf(meal(t0)), dose,
            ).outcome,
        )
        // Snack is not a main meal.
        assertEquals(
            PostMealCorrectionOutcome.NONE,
            decidePostMealCorrection(
                250.0, t0 + 120 * 60000,
                listOf(meal(t0, MealKey.SNACK)), dose,
            ).outcome,
        )
    }

    @Test fun trendFromRecentTrustedReading() {
        val now = 1_700_000_000_000L
        val entries = listOf(
            LogEntry(
                id = "g1", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = now - 3600000, glucose = 200.0,
            ),
        )
        assertEquals(Trend.FALLING, glucoseTrend(entries, 160.0, now))
        assertEquals(Trend.RISING, glucoseTrend(entries, 240.0, now))
        assertEquals(Trend.STEADY, glucoseTrend(entries, 205.0, now))
        assertNull(glucoseTrend(emptyList(), 200.0, now))
    }

    @Test fun dependentUpdateParksAfterAddRefused() = runBlocking {
        var ids = 0
        val q = MutationQueue(
            InMemoryQueueStore(), idGen = { "id-${++ids}" },
            clockMs = { 1000L },
        )
        q.enqueue(
            "addEntry",
            mapOf("clientMutationId" to "entry-1", "kind" to "meal"),
        )
        q.enqueue(
            "updateEntry",
            mapOf(
                "clientMutationId" to "upd-1",
                "entryClientMutationId" to "entry-1",
            ),
        )
        val report = q.flush(
            ir.ckar.diabetesapp.sync.MutationTransport {
                TransportOutcome.Refused("server refused")
            },
        )
        assertEquals(2, report.parked)
        assertTrue(report.parkedIds.containsAll(listOf("entry-1", "upd-1")))
        assertTrue(q.all().none {
            it.state.name == "PENDING"
        })
    }

    @Test fun freshSettingsMapIsComplete() {
        val map = settingsToMap(settingsFromMap(null), null)
        val dose = map["dose"] as Map<*, *>
        /* test48: key present, null = no separate coefficient. */
        assertTrue(dose.containsKey("correctionCoefficient"))
        val reminders = map["reminders"] as Map<*, *>
        listOf("basal", "beforeMeal", "twoHour", "bedtime", "night")
            .forEach { assertTrue(it, reminders.containsKey(it)) }
        val emergency = map["emergency"] as Map<*, *>
        listOf(
            "doctorName", "doctorPhone", "parentPhone", "hospital",
            "notes", "hypoTreatmentFa",
        ).forEach { assertTrue(it, emergency.containsKey(it)) }
        assertTrue(map.containsKey("settingsUpdatedAt"))
    }
}
