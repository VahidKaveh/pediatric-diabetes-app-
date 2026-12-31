package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.FoodBank
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome
import ir.ckar.diabetesapp.ui.Destination
import ir.ckar.diabetesapp.ui.DoseDecisionUi
import ir.ckar.diabetesapp.ui.MealKind
import ir.ckar.diabetesapp.ui.MealStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Integration regression tests for sync conflict safety, notification
 * confirmation target, stale mergedCorrection clearing, missed basal
 * in-memory update, and enqueue failure notice. Synthetic data only.
 */
class BackendAuditIntegrationTest {
    private val clock = 1767258000000L // synthetic daytime instant (12:30 Tehran)

    private class QueueAwareSync(
        var pendingIds: Set<String> = emptySet(),
        var failedIds: Set<String> = emptySet(),
        var serverEntries: List<Map<String, Any?>> = emptyList(),
        var rejectEnqueue: Boolean = false,
        var flushReport: MutationQueue.FlushReport =
            MutationQueue.FlushReport(0, 0, false, null, 0),
    ) : SyncPort {
        val enqueued = mutableListOf<Pair<String, Map<String, Any?>>>()
        var seq = 0
        override suspend fun pair(
            endpoint: String, alternate: String, code: String,
            deviceName: String,
        ): PairOutcome = PairOutcome.Paired("fake-token-000", "dev-test")
        override suspend fun disconnect() {}
        override suspend fun enqueue(
            action: String, args: Map<String, Any?>,
            localEntry: Map<String, Any?>?,
        ): String? {
            if (rejectEnqueue) return null
            enqueued += action to args
            return (args["clientMutationId"] as? String) ?: "mut-${++seq}"
        }
        override suspend fun flush(includeFailed: Boolean, excludeActions: Set<String>) = flushReport
        override suspend fun queueCounts() = pendingIds.size to failedIds.size
        override suspend fun callRead(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome? = if (action == "getState") {
            ActionOutcome.Answered(
                mapOf("ok" to true, "entries" to serverEntries),
            )
        } else ActionOutcome.Answered(mapOf("ok" to true))
        override suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) {}
        override suspend fun resolveUpdateIds(
            serverIdsByMutation: Map<String, Any?>,
        versionsByMutation: Map<String, String?>,
        ) = 0
        override suspend fun callPinWrite(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome? = ActionOutcome.Answered(mapOf("ok" to true))
        override suspend fun queuePendingIds() = pendingIds
        override suspend fun queueFailedIds() = failedIds
    }

    private suspend fun settle() { delay(350) }

    private fun controller(
        store: IntegrationTest.FakeStore = IntegrationTest.FakeStore(),
        prefs: IntegrationTest.FakePrefs = IntegrationTest.FakePrefs(),
        secrets: IntegrationTest.FakeSecrets = IntegrationTest.FakeSecrets(),
        sync: SyncPort = QueueAwareSync(),
        platform: IntegrationTest.FakePlatform = IntegrationTest.FakePlatform(),
    ): AppController {
        var seq = 0
        return AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = prefs, secrets = secrets, sync = sync,
            platform = platform, clockMs = { clock },
            idGen = { "gen-${++seq}" },
        )
    }

    @Test
    fun pullServerStateDoesNotOverwriteFailedLocalEditWithServerId() =
        runBlocking {
            val store = IntegrationTest.FakeStore()
            store.rows += StoredEntry(
                localId = 1,
                serverId = 42L,
                clientMutationId = "meal-42",
                kind = "meal",
                status = "injected",
                occurredAtIso = "2026-01-01T00:00:00Z",
                occurredAtMs = clock - 30 * 60000L,
                payload = mapOf(
                    "meal" to "lunch", "foodUnits" to 3.0,
                    "finalUnits" to 5.0, "actualUnits" to 5.0,
                ),
                syncState = "FAILED",
            )
            val prefs = IntegrationTest.FakePrefs(
                SyncConfigState(endpoint = "https://example.invalid/api"),
            )
            val secrets = IntegrationTest.FakeSecrets().apply {
                token = SecretRead.Present("fake-token-000")
            }
            val sync = QueueAwareSync(
                failedIds = setOf("meal-42"),
                serverEntries = listOf(
                    mapOf(
                        "id" to 42.0,
                        "clientMutationId" to "meal-42",
                        "kind" to "meal",
                        "status" to "pending",
                        "occurredAt" to "2026-01-01T00:00:00Z",
                        "payload" to mapOf(
                            "meal" to "lunch", "foodUnits" to 3.0,
                            "finalUnits" to 5.0,
                        ),
                    ),
                ),
            )
            val c = controller(store = store, prefs = prefs, secrets = secrets, sync = sync)
            c.start(); settle()
            c.syncNowInternal(pull = true); settle()
            val row = store.rows.first()
            assertEquals("injected", row.status)
            assertEquals("FAILED", row.syncState)
            assertEquals(5.0, row.payload["actualUnits"])
        }

    @Test
    fun confirmFromNotificationIgnoresStaleDecisionEntryId() = runBlocking {
        val store = IntegrationTest.FakeStore()
        store.rows += StoredEntry(
            localId = 1,
            clientMutationId = "notif-pending",
            kind = "meal",
            status = "pending",
            occurredAtIso = "2026-01-01T00:00:00Z",
            occurredAtMs = clock - 20 * 60000L,
            payload = mapOf(
                "meal" to "lunch", "glucose" to 190.0,
                "foodUnits" to 4.0, "finalUnits" to 6.0,
            ),
        )
        store.rows += StoredEntry(
            localId = 2,
            clientMutationId = "other-injected",
            kind = "meal",
            status = "injected",
            occurredAtIso = "2026-01-01T00:00:00Z",
            occurredAtMs = clock - 6 * 3600000L,
            payload = mapOf(
                "meal" to "breakfast", "glucose" to 130.0,
                "foodUnits" to 3.0, "finalUnits" to 4.0, "actualUnits" to 4.0,
            ),
        )
        val c = controller(store = store)
        c.start(); settle()
        // Simulate a stale decisionEntryId pointing at a different row.
        val field = AppController::class.java.getDeclaredField("decisionEntryId")
        field.isAccessible = true
        field.set(c, "other-injected")
        // Now notification confirms the pending meal: must target notif-pending.
        assertTrue(c.confirmFromNotification(true))
        settle()
        val pendingRow = store.rows.first { it.clientMutationId == "notif-pending" }
        assertEquals("injected", pendingRow.status)
    }

    @Test
    fun missedBasalImmediatelyVisibleInLogEntries() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.recordBasal(done = false)
        settle()
        assertEquals(1, store.rows.size)
        assertEquals("missed", store.rows.first().status)
        assertEquals(1, c.state.value.logEntries.size)
        assertTrue(c.state.value.logEntries.first().titleFa.contains("پایه"))
    }

    @Test
    fun enqueueFailureShowsWarningNoticeWithoutLosingLocalRecord() =
        runBlocking {
            val store = IntegrationTest.FakeStore()
            val prefs = IntegrationTest.FakePrefs(
                SyncConfigState(endpoint = "https://example.invalid/api"),
            )
            val secrets = IntegrationTest.FakeSecrets().apply {
                token = SecretRead.Present("fake-token-000")
            }
            val sync = QueueAwareSync(rejectEnqueue = true)
            val c = controller(store = store, prefs = prefs, secrets = secrets, sync = sync)
            c.start(); settle()
            c.recordBasal(done = true)
            settle()
            assertEquals(1, store.rows.size)
            assertNotNull(c.state.value.noticeFa)
            assertTrue(c.state.value.noticeFa!!.contains("صف ارسال"))
            assertNotNull(c.state.value.pairing.errorFa)
        }

    @Test
    fun flushReportParkedParentBeatsAcceptedAddEntry() = runBlocking {
        val store = IntegrationTest.FakeStore()
        store.rows += StoredEntry(
            localId = 1,
            clientMutationId = "meal-race",
            kind = "meal",
            status = "injected",
            occurredAtIso = "2026-01-01T00:00:00Z",
            occurredAtMs = clock - 15 * 60000L,
            payload = mapOf(
                "meal" to "lunch", "foodUnits" to 3.0,
                "finalUnits" to 5.0, "actualUnits" to 5.0,
            ),
            syncState = "QUEUED",
        )
        val prefs = IntegrationTest.FakePrefs(
            SyncConfigState(endpoint = "https://example.invalid/api"),
        )
        val secrets = IntegrationTest.FakeSecrets().apply {
            token = SecretRead.Present("fake-token-000")
        }
        val sync = QueueAwareSync(
            failedIds = setOf("upd-race", "meal-race"),
            flushReport = MutationQueue.FlushReport(
                sent = 1,
                parked = 1,
                stoppedEarly = false,
                stopReasonFa = null,
                remainingPending = 0,
                acceptedIds = listOf("meal-race"),
                parkedIds = listOf("upd-race", "meal-race"),
            ),
        )
        val c = controller(store = store, prefs = prefs, secrets = secrets, sync = sync)
        c.start(); settle()
        c.syncNowInternal(pull = false); settle()
        assertEquals("FAILED", store.rows.first().syncState)
    }

    @Test
    fun mergedCorrectionClearedAfterDismissingResultAndNotAppliedToNextSnack() =
        runBlocking {
            val store = IntegrationTest.FakeStore()
            // Main breakfast 2h ago so saveGlucose creates a post-meal correction card.
            store.rows += StoredEntry(
                localId = 1,
                clientMutationId = "bf-1",
                kind = "meal",
                status = "injected",
                occurredAtIso = "2026-01-01T00:00:00Z",
                occurredAtMs = clock - 120 * 60000L,
                payload = mapOf(
                    "meal" to "breakfast", "glucose" to 160.0,
                    "foodUnits" to 3.0, "finalUnits" to 4.0,
                    "actualUnits" to 4.0, "coefficient" to 1.5,
                ),
            )
            val c = controller(store = store)
            c.start(); settle()
            assertTrue(c.saveGlucose("310", emptyList(), null))
            settle()
            assertEquals(Destination.RESULT, c.state.value.destination)
            assertTrue(c.state.value.decision is DoseDecisionUi.Inject)
            // Dismiss via notInjected() (clears mergedCorrectionGlucose).
            c.notInjected(); settle()
            // Also verify askDone clears mergedCorrectionGlucose cleanly.
            val food = FoodBank.ITEMS.first { it.foodUnitsTypical > 0 }
            c.startMeal(MealKind.SNACK)
            c.changeQuantity(food.id, 1.0)
            c.mealContinue()
            c.submitMealGlucose("140")
            settle()
            assertEquals(MealStep.RESULT, c.state.value.mealStep)
            val detail = when (val d = c.state.value.decision) {
                is DoseDecisionUi.Inject -> d.reasonFa
                is DoseDecisionUi.NoInject -> d.reasonFa
                is DoseDecisionUi.Ask -> d.reasonFa
                is DoseDecisionUi.RecheckGlucose -> d.reasonFa
                null -> ""
            }
            assertTrue(!detail.contains("اصلاحی کارت قبلی"))
        }

    @Test
    fun saveGlucoseForwardsSymptomsAndKetoneToPostMealCorrectionGate() =
        runBlocking {
            val store = IntegrationTest.FakeStore()
            store.rows += StoredEntry(
                localId = 1,
                clientMutationId = "bf-ill",
                kind = "meal",
                status = "injected",
                occurredAtIso = "2026-01-01T00:00:00Z",
                occurredAtMs = clock - 120 * 60000L,
                payload = mapOf(
                    "meal" to "breakfast", "glucose" to 160.0,
                    "foodUnits" to 3.0, "finalUnits" to 4.0,
                    "actualUnits" to 4.0, "coefficient" to 1.5,
                ),
            )
            val c = controller(store = store)
            c.start(); settle()
            assertTrue(c.saveGlucose("310", listOf("تب"), "large"))
            settle()
            // Must NOT open an automatic correction inject card.
            assertEquals(Destination.HOME, c.state.value.destination)
            val saved = store.rows.first { it.kind == "glucose" }
            @Suppress("UNCHECKED_CAST")
            val pmc = saved.payload["postMealCorrection"] as Map<String, Any?>
            assertEquals("blocked", pmc["outcome"])
        }
}
