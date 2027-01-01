package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.PairOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-31: diary showed formula proposal (dinner 4, snack 5)
 *  instead of actual injected dose (2 and 4). */
class Test58DiaryActualUnitsTest {
    private class FakeSync : SyncPort {
        override suspend fun pair(endpoint: String, alternate: String,
            code: String, deviceName: String) =
            PairOutcome.Paired("fake", "dev-1")
        override suspend fun disconnect() {}
        override suspend fun enqueue(action: String,
            args: Map<String, Any?>,
            localEntry: Map<String, Any?>?): String? = "q-1"
        override suspend fun flush(includeFailed: Boolean,
            excludeActions: Set<String>) =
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
            serverIdsByMutation: Map<String, Any?>,
            versionsByMutation: Map<String, String?>): Int = 0
    }

    private fun meal(id: String, meal: String, wall: String,
        finalUnits: Double, actualUnits: Double) = StoredEntry(
        clientMutationId = id, kind = "meal", status = "injected",
        occurredAtIso = "2026-12-31T16:49:00Z",
        occurredAtMs = tehranWallToMs(wall)!!,
        syncState = "SYNCED",
        payload = mapOf(
            "meal" to meal, "label" to meal, "glucose" to 168.0,
            "foodUnits" to 1.7, "coefficient" to 2.0,
            "finalUnits" to finalUnits, "actualUnits" to actualUnits,
        ),
    )

    @Test fun diaryShowsActualInjectedNotProposal() = runBlocking {
        val store = IntegrationTest.FakeStore()
        store.rows += meal("dinner-133", "dinner",
            "2026-12-31T20:19", 4.0, 2.0)
        store.rows += meal("snack-132", "snack",
            "2026-12-31T18:41", 5.0, 4.0)
        var seq = 0
        val c = AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = IntegrationTest.FakePrefs(),
            secrets = IntegrationTest.FakeSecrets(), sync = FakeSync(),
            platform = IntegrationTest.FakePlatform(),
            clockMs = { tehranWallToMs("2026-12-31T20:35")!! },
            idGen = { "t58-${++seq}" },
        )
        c.start(); delay(80)
        val titles = c.state.value.logEntries.associate {
            it.id to it.titleFa }
        assertTrue(titles["dinner-133"]!!.contains("۲ واحد تزریق شد"))
        assertTrue(titles["snack-132"]!!.contains("۴ واحد تزریق شد"))
    }

    /* Sol review: an injected row without actualUnits must not
       present the formula proposal as the injected dose, and a
       missed basal must not read as given. */
    @Test fun diaryMissingActualAndMissedBasalAreHonest() = runBlocking {
        val store = IntegrationTest.FakeStore()
        store.rows += StoredEntry(
            clientMutationId = "corr-1", kind = "meal",
            status = "injected",
            occurredAtIso = "2026-12-31T16:49:00Z",
            occurredAtMs = tehranWallToMs("2026-12-31T20:19")!!,
            syncState = "SYNCED",
            payload = mapOf(
                "meal" to "dinner", "label" to "dinner",
                "glucose" to 260.0, "coefficient" to 2.0,
                "finalUnits" to 4.0,
            ),
        )
        store.rows += StoredEntry(
            clientMutationId = "basal-1", kind = "basal",
            status = "missed",
            occurredAtIso = "2026-12-31T07:30:00Z",
            occurredAtMs = tehranWallToMs("2026-12-31T11:00")!!,
            syncState = "SYNCED",
            payload = mapOf(
                "basalUnits" to 22.0, "note" to "خواب بود",
            ),
        )
        var seq = 0
        val c = AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = IntegrationTest.FakePrefs(),
            secrets = IntegrationTest.FakeSecrets(), sync = FakeSync(),
            platform = IntegrationTest.FakePlatform(),
            clockMs = { tehranWallToMs("2026-12-31T20:35")!! },
            idGen = { "t58b-${++seq}" },
        )
        c.start(); delay(80)
        val byId = c.state.value.logEntries.associateBy { it.id }
        val corr = byId["corr-1"]!!.titleFa
        assertFalse(corr.contains("۴ واحد تزریق شد"))
        assertTrue(corr.contains("مقدار واقعی ثبت نشده"))
        assertTrue(corr.contains("پیشنهاد فرمول ۴ واحد"))
        val basal = byId["basal-1"]!!
        assertTrue(basal.titleFa.contains("جا افتاد"))
        assertTrue(basal.titleFa.contains("قرار بود ۲۲ واحد"))
        assertTrue(basal.detailFa.contains("جا افتاد"))
    }
}
