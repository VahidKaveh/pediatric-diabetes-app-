package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.ui.DoseDecisionUi
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.PairOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Test44DraftDiaryTest {
    private class FakeSync : SyncPort {
        val enqueued = mutableListOf<String>()
        override suspend fun pair(endpoint: String, alternate: String,
            code: String, deviceName: String) =
            PairOutcome.Paired("fake", "dev-1")
        override suspend fun disconnect() {}
        override suspend fun enqueue(action: String,
            args: Map<String, Any?>,
            localEntry: Map<String, Any?>?): String? {
            enqueued += action
            return (args["clientMutationId"] as? String)
                ?: "q-${enqueued.size}"
        }
        override suspend fun flush(includeFailed: Boolean) =
            ir.ckar.diabetesapp.sync.MutationQueue.FlushReport(
                0, 0, false, null, 0)
        override suspend fun queueCounts() = 0 to 0
        override suspend fun callRead(action: String,
            args: Map<String, Any?>): ActionOutcome =
            ActionOutcome.Answered(mapOf("ok" to true,
                "entries" to emptyList<Any?>(),
                "hasMoreEntries" to false,
                "settings" to emptyMap<String, Any?>()))
        override suspend fun callPinWrite(action: String,
            args: Map<String, Any?>): ActionOutcome =
            ActionOutcome.NetworkError("offline")
        override suspend fun saveSyncStatus(atMs: Long?,
            errorFa: String?) {}
        override suspend fun resolveUpdateIds(
            serverIdsByMutation: Map<String, Any?>): Int = 0
    }

    private fun draft() = StoredEntry(
        clientMutationId = "draft-1", kind = "meal", status = "pending",
        occurredAtIso = "2026-12-30T19:14:00Z",
        occurredAtMs = tehranWallToMs("2026-12-30T22:44")!!,
        syncState = "LOCAL_ONLY",
        payload = mapOf(
            "meal" to "dinner", "label" to "شام", "glucose" to 225.0,
            "foodUnits" to 5.1, "coefficient" to 2.0,
            "finalUnits" to 10.0, "unconfirmedDraft" to true,
            "items" to listOf(mapOf<String, Any?>(
                "name" to "کتلت", "foodId" to "kotlet", "factor" to 1.5)),
        ),
    )

    private fun controller(store: IntegrationTest.FakeStore,
        sync: FakeSync): AppController {
        var seq = 0
        return AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = IntegrationTest.FakePrefs(),
            secrets = IntegrationTest.FakeSecrets(), sync = sync,
            platform = IntegrationTest.FakePlatform(),
            clockMs = { tehranWallToMs("2026-12-30T22:45")!! },
            idGen = { "t44-${++seq}" },
        )
    }

    @Test fun draftHiddenFromDiaryUntilConfirm() = runBlocking {
        val store = IntegrationTest.FakeStore()
        store.rows += draft()
        val sync = FakeSync()
        val c = controller(store, sync)
        c.start(); delay(80)
        assertTrue(c.state.value.logEntries.none { it.id == "draft-1" })
        assertTrue(sync.enqueued.isEmpty())
        c.injected(); delay(80)
        val saved = store.rows.filter { it.kind == "meal" }
        assertEquals(1, saved.size)
        assertEquals("injected", saved.first().status)
        assertEquals(listOf("addEntry"), sync.enqueued)
        assertTrue(c.state.value.logEntries.any {
            it.id == "draft-1" })
    }

    @Test fun askDoneDeletesDraftAndCreatesNothing() = runBlocking {
        val store = IntegrationTest.FakeStore()
        store.rows += draft()
        val sync = FakeSync()
        val c = controller(store, sync)
        c.start(); delay(80)
        c.askDone(); delay(80)
        assertTrue(store.rows.none { it.clientMutationId == "draft-1" })
        assertTrue(sync.enqueued.isEmpty())
    }
}

class Test44BedtimeFlowTest {
    @Test fun bedtime201TwoWaysAndMergeOneRecord() = runBlocking {
        val store = IntegrationTest.FakeStore()
        var seq = 0
        val c = AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = IntegrationTest.FakePrefs(),
            secrets = IntegrationTest.FakeSecrets(),
            sync = object : SyncPort {
                override suspend fun pair(endpoint: String,
                    alternate: String, code: String,
                    deviceName: String) =
                    PairOutcome.Paired("fake", "dev-1")
                override suspend fun disconnect() {}
                override suspend fun enqueue(action: String,
                    args: Map<String, Any?>,
                    localEntry: Map<String, Any?>?) =
                    (args["clientMutationId"] as? String) ?: "q"
                override suspend fun flush(includeFailed: Boolean) =
                    ir.ckar.diabetesapp.sync.MutationQueue.FlushReport(
                        0, 0, false, null, 0)
                override suspend fun queueCounts() = 0 to 0
                override suspend fun callRead(action: String,
                    args: Map<String, Any?>): ActionOutcome =
                    ActionOutcome.Answered(mapOf("ok" to true,
                        "entries" to emptyList<Any?>(),
                        "hasMoreEntries" to false,
                        "settings" to emptyMap<String, Any?>()))
                override suspend fun callPinWrite(action: String,
                    args: Map<String, Any?>): ActionOutcome =
                    ActionOutcome.NetworkError("offline")
                override suspend fun saveSyncStatus(atMs: Long?,
                    errorFa: String?) {}
                override suspend fun resolveUpdateIds(
                    serverIdsByMutation: Map<String, Any?>): Int = 0
            },
            platform = IntegrationTest.FakePlatform(),
            clockMs = { tehranWallToMs("2026-12-30T23:00")!! },
            idGen = { "b44-${++seq}" },
        )
        c.start(); delay(80)
        c.saveGlucose("201", emptyList(), null); delay(80)
        val card = c.state.value.decision
        assertTrue(card is DoseDecisionUi.Inject)
        card as DoseDecisionUi.Inject
        assertTrue(card.bedtimeChoice)
        assertTrue(card.canMergeWithFood)
        assertEquals("۱", card.unitsFa)
        // Draft hidden from diary before final confirm.
        assertTrue(c.state.value.logEntries.none {
            it.titleFa.contains("اصلاحی") })
        c.mergeCorrectionWithFood(); delay(80)
        // Merging the local draft creates no diary meal record.
        assertTrue(store.rows.none { it.kind == "meal" })
        c.searchFood("اوریو")
        c.changeQuantity(c.state.value.meal.foods.first().id, 2.0)
        c.mealContinue()
        c.continueWithoutGlucose(); delay(80)
        assertTrue(c.state.value.decision is DoseDecisionUi.Inject)
        c.injected(); delay(80)
        assertEquals(1, store.rows.count {
            it.kind == "meal" && it.status == "injected" })
    }
}
