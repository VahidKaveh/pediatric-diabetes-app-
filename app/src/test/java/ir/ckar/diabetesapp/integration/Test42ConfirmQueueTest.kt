package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.InMemoryQueueStore
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.MutationState
import ir.ckar.diabetesapp.sync.PairOutcome
import ir.ckar.diabetesapp.sync.QueuedMutation
import ir.ckar.diabetesapp.sync.TransportOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test42: confirm-time duplicate re-check and the unsaved-inbox
 * reason. Synthetic replay: lunch 4u 13:23, merged snack 9u
 * pending at 15:39 (136 min later, inside the 3 h window).
 */
class Test42ConfirmQueueTest {

    private class FakeSync : SyncPort {
        val enqueued = mutableListOf<Pair<String, Map<String, Any?>>>()
        override suspend fun pair(
            endpoint: String, alternate: String, code: String,
            deviceName: String,
        ): PairOutcome = PairOutcome.Paired("fake", "dev-1")
        override suspend fun disconnect() {}
        override suspend fun enqueue(
            action: String, args: Map<String, Any?>,
            localEntry: Map<String, Any?>?,
        ): String? {
            enqueued += action to args
            return (args["clientMutationId"] as? String)
                ?: "q-${enqueued.size}"
        }
        override suspend fun flush(includeFailed: Boolean, excludeActions: Set<String>) =
            MutationQueue.FlushReport(0, 0, false, null, 0)
        override suspend fun queueCounts() = 0 to 0
        override suspend fun callRead(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome = ActionOutcome.Answered(
            mapOf(
                "ok" to true, "entries" to emptyList<Any?>(),
                "hasMoreEntries" to false,
                "settings" to emptyMap<String, Any?>(),
            ),
        )
        override suspend fun callPinWrite(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome = ActionOutcome.NetworkError("offline")
        override suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) {}
        override suspend fun resolveUpdateIds(
            serverIdsByMutation: Map<String, Any?>,
        versionsByMutation: Map<String, String?>,
        ): Int = 0
    }

    private fun mealRow(
        id: String, status: String, wall: String,
        units: Double, extra: Map<String, Any?> = emptyMap(),
    ): StoredEntry {
        val ms = tehranWallToMs(wall)!!
        return StoredEntry(
            clientMutationId = id, kind = "meal", status = status,
            occurredAtIso = "2026-01-12T12:09:00Z", occurredAtMs = ms,
            payload = mapOf(
                "meal" to "snack", "glucose" to 200.0,
                "foodUnits" to 137.0 / 30.0, "coefficient" to 1.7,
                "finalUnits" to units,
                "actualUnits" to if (status == "injected") units else null,
                "items" to listOf(mapOf<String, Any?>(
                    "name" to "نان سنگک", "foodId" to "sangak",
                    "factor" to 137.0 / 30.0,
                )),
            ) + extra,
        )
    }

    @Test fun confirmWithoutReasonBlockedThenReasonSaves() = runBlocking {
        val store = IntegrationTest.FakeStore()
        store.rows += mealRow(
            "lunch-1", "injected", "2026-01-12T13:23", 4.0,
            mapOf("meal" to "lunch"),
        )
        store.rows += mealRow(
            "snack-1", "pending", "2026-01-12T15:39", 9.0,
            mapOf("mergedCorrection" to true),
        )
        var seq = 0
        val c = AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = IntegrationTest.FakePrefs(),
            secrets = IntegrationTest.FakeSecrets(), sync = FakeSync(),
            platform = IntegrationTest.FakePlatform(),
            clockMs = { tehranWallToMs("2026-01-12T15:39")!! },
            idGen = { "t42-${++seq}" },
        )
        c.start(); delay(80)
        // No reason: confirm must stop here, not save a record the
        // server would refuse.
        c.injected(); delay(80)
        assertEquals(
            "pending",
            store.rows.first { it.clientMutationId == "snack-1" }.status,
        )
        assertTrue(
            c.state.value.noticeFa?.contains("دلیلش را") == true,
        )
        // With the written reason the same confirm saves, and the
        // reason rides in the payload for the server.
        c.injected("", "اصلاحی با میان‌وعده یکجا شد"); delay(80)
        val saved = store.rows.first { it.clientMutationId == "snack-1" }
        assertEquals("injected", saved.status)
        assertEquals(
            "اصلاحی با میان‌وعده یکجا شد",
            saved.payload["duplicateReason"],
        )
        assertEquals(9.0, saved.payload["actualUnits"])
    }

    @Test fun officialCorrectionConfirmNeedsNoSecondReason() = runBlocking {
        val store = IntegrationTest.FakeStore()
        store.rows += mealRow(
            "lunch-1", "injected", "2026-01-12T13:23", 4.0,
            mapOf("meal" to "lunch"),
        )
        store.rows += mealRow(
            "corr-1", "pending", "2026-01-12T15:29", 1.0,
            mapOf(
                "meal" to "lunch", "foodUnits" to 0.0,
                "dosePurpose" to "post_meal_correction",
                "correctionForEntryKey" to "lunch-1",
                "duplicateReason" to
                    "اصلاحی دو ساعت بعد ناهار طبق دستور پزشک",
            ),
        )
        var seq = 0
        val c = AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = IntegrationTest.FakePrefs(),
            secrets = IntegrationTest.FakeSecrets(), sync = FakeSync(),
            platform = IntegrationTest.FakePlatform(),
            clockMs = { tehranWallToMs("2026-01-12T15:29")!! },
            idGen = { "t42-${++seq}" },
        )
        c.start(); delay(80)
        c.injected(); delay(80)
        val saved = store.rows.first { it.clientMutationId == "corr-1" }
        assertEquals("injected", saved.status)
        assertEquals(
            "اصلاحی دو ساعت بعد ناهار طبق دستور پزشک",
            saved.payload["duplicateReason"],
        )
    }

    @Test fun failedQueueReasonAttachesAndRetrySucceeds() = runBlocking {
        val queueStore = InMemoryQueueStore()
        val queue = MutationQueue(queueStore, idGen = { "mut-1" })
        val payload = linkedMapOf<String, Any?>(
            "meal" to "snack", "finalUnits" to 9.0,
            "actualUnits" to 9.0, "mergedCorrection" to true,
        )
        queue.enqueue(
            "addEntry",
            mapOf(
                "kind" to "meal", "status" to "injected",
                "occurredAt" to "2026-01-12T12:09:00Z",
                "payload" to payload,
            ),
            localEntry = mapOf(
                "kind" to "meal", "payload" to payload,
            ),
        )
        // Server refuses for the missing duplicate reason: parked.
        val refused = queue.flush({
            TransportOutcome.Refused(
                "در بازه هشدار، انسولین سریع قبلاً زده شده است. " +
                    "برای ادامه دلیل را بنویس.",
            )
        })
        assertEquals(1, refused.parked)
        assertEquals(MutationState.FAILED, queue.failed().first().state)
        // Blank reason never attaches.
        assertFalse(queue.addDuplicateReasonToFailed("mut-1", " "))
        // Written reason attaches to the same mutation id.
        assertTrue(
            queue.addDuplicateReasonToFailed(
                "mut-1", "اصلاحی با میان‌وعده یکجا شد",
            ),
        )
        val parked: QueuedMutation = queue.failed().first()
        val parkedPayload = parked.args["payload"] as Map<*, *>
        assertEquals(
            "اصلاحی با میان‌وعده یکجا شد",
            parkedPayload["duplicateReason"],
        )
        // Retry now sends the reason and the server accepts.
        var sentReason: Any? = null
        val report = queue.flush({ m ->
            sentReason = (m.args["payload"] as Map<*, *>)["duplicateReason"]
            TransportOutcome.Accepted(mapOf("ok" to true, "id" to 112))
        }, includeFailed = true, onlyFailedId = "mut-1")
        assertEquals(1, report.sent)
        assertEquals("اصلاحی با میان‌وعده یکجا شد", sentReason)
        assertTrue(queue.all().isEmpty())
    }
}
