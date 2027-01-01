package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome
import ir.ckar.diabetesapp.ui.Destination
import ir.ckar.diabetesapp.ui.DoseDecisionUi
import ir.ckar.diabetesapp.ui.MealKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/* test29 controller scenarios: defects 2, 6, 7, 8, 10 (synthetic). */
class Test29ControllerTest {

    private class QueueSync(
        var serverEntries: List<Map<String, Any?>> = emptyList(),
    ) : SyncPort {
        val enqueued = mutableListOf<Pair<String, Map<String, Any?>>>()
        val pending = mutableListOf<Pair<String, Map<String, Any?>>>()
        var online = true
        override suspend fun pair(
            endpoint: String, alternate: String, code: String,
            deviceName: String,
        ): PairOutcome = PairOutcome.Paired("fake", "dev-1")
        override suspend fun disconnect() {}
        override suspend fun enqueue(
            action: String, args: Map<String, Any?>,
            localEntry: Map<String, Any?>?,
        ): String? {
            if (args.keys.any { it in setOf("pin", "managerPin") }) {
                return null
            }
            enqueued += action to args
            pending += action to args
            return (args["clientMutationId"] as? String)
                ?: "q-${enqueued.size}"
        }
        override suspend fun flush(
            includeFailed: Boolean,
            excludeActions: Set<String>,
            ): MutationQueue.FlushReport {
            if (!online) {
                return MutationQueue.FlushReport(
                    0, 0, true, "offline", pending.size)
            }
            val accepted = pending.mapNotNull {
                it.second["clientMutationId"] as? String
            } + pending.mapNotNull {
                it.second["entryClientMutationId"] as? String
            }
            val sent = pending.size
            pending.clear()
            return MutationQueue.FlushReport(
                sent, 0, false, null, 0, acceptedIds = accepted)
        }
        override suspend fun queueCounts() = pending.size to 0
        override suspend fun queuePendingIds(): Set<String> =
            pending.flatMap {
                listOfNotNull(
                    it.second["clientMutationId"] as? String,
                    it.second["entryClientMutationId"] as? String,
                )
            }.toSet()
        override suspend fun queuePendingActions() = pending.map { it.first }
        override suspend fun callRead(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome = ActionOutcome.Answered(
            mapOf(
                "ok" to true, "entries" to serverEntries,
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

    private fun controller(
        store: IntegrationTest.FakeStore = IntegrationTest.FakeStore(),
        prefs: IntegrationTest.FakePrefs = IntegrationTest.FakePrefs(),
        secrets: IntegrationTest.FakeSecrets = IntegrationTest.FakeSecrets(),
        sync: SyncPort = QueueSync(),
        clockMs: Long = tehranWallToMs("2027-01-10T11:00")!!,
    ): AppController {
        var seq = 0
        return AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = prefs, secrets = secrets, sync = sync,
            platform = IntegrationTest.FakePlatform(),
            clockMs = { clockMs },
            idGen = { "id-${++seq}" },
        )
    }

    private fun pairedPrefs() = IntegrationTest.FakePrefs().apply {
        config = SyncConfigState(
            endpoint = "https://example.invalid", deviceId = "dev-1")
    }
    private fun pairedSecrets() = IntegrationTest.FakeSecrets().apply {
        token = SecretRead.Present("fake-token")
    }

    /* 2: merged correction via return-home closes the pending row. */
    @Test fun mergedCorrectionReturnHomeClosesPendingRow() = runBlocking {
        val clock = tehranWallToMs("2027-01-10T11:00")!!
        val store = IntegrationTest.FakeStore()
        store.rows += StoredEntry(
            clientMutationId = "breakfast-1", kind = "meal",
            status = "injected",
            occurredAtIso = "2027-01-10T05:30:00Z",
            occurredAtMs = clock - 2 * 3600_000L,
            payload = mapOf(
                "meal" to "breakfast", "glucose" to 249.0,
                "foodUnits" to 4.0, "coefficient" to 1.5,
                "finalUnits" to 6.0, "actualUnits" to 6.0,
                "items" to listOf(mapOf<String, Any?>(
                    "name" to "نان", "foodId" to "barley-bread",
                    "factor" to 1.0,
                )),
            ),
        )
        val c = controller(store = store, clockMs = clock)
        c.start(); delay(80)
        c.saveGlucose("310", emptyList(), null); delay(80)
        assertTrue(c.state.value.decision is DoseDecisionUi.Inject)
        c.setWarningsAck(true); delay(80)
        // test34: local unconfirmed draft, not a definite dose.
        assertTrue(store.rows.any {
            it.status == "pending" &&
                it.payload["unconfirmedDraft"] == true &&
                it.syncState == "LOCAL_ONLY"
        })
        // Return home instead of the merge button, then eat.
        c.navigate(Destination.HOME); delay(40)
        c.startMeal(MealKind.SNACK); delay(40)
        c.searchFood("اوریو")
        c.changeQuantity(c.state.value.meal.foods.first().id, 2.0)
        c.mealContinue()
        c.continueWithoutGlucose(); delay(80)
        assertTrue("decision=" + c.state.value.decision,
            c.state.value.decision is DoseDecisionUi.Inject)
        c.setWarningsAck(true); delay(40)
        // test42: merged snack inside the duplicate window needs
        // the written reason, exactly like the server.
        c.injected("", "اصلاحی با میان‌وعده یکجا شد"); delay(80)
        // test34: merged correction row closes on real confirm.
        assertTrue(store.rows.none {
            it.status == "pending" && it.payload["dosePurpose"] != null
        })
        assertEquals("injected", store.rows.last().status)
        assertEquals(true, store.rows.last().payload["mergedCorrection"])
    }

    /* 6: entries enqueue even unpaired; pre-existing LOCAL_ONLY
       rows reconcile after pairing/pull, basal missed excluded. */
    @Test fun unpairedEntryStillEnqueued() = runBlocking {
        val sync = QueueSync()
        val store = IntegrationTest.FakeStore()
        val c = controller(store = store, sync = sync)
        c.start(); delay(80)
        c.saveGlucose("128", emptyList(), null); delay(80)
        assertTrue(sync.enqueued.any { it.first == "addEntry" })
        assertEquals("QUEUED", store.rows.last().syncState)
    }

    @Test fun localOnlyRowsReconcileAfterPull() = runBlocking {
        val clock = tehranWallToMs("2027-01-10T11:00")!!
        val store = IntegrationTest.FakeStore()
        store.rows += StoredEntry(
            clientMutationId = "local-g", kind = "glucose",
            status = "done", occurredAtIso = "2027-01-10T07:30:00Z",
            occurredAtMs = clock, payload = mapOf("glucose" to 128.0),
            syncState = "LOCAL_ONLY",
        )
        store.rows += StoredEntry(
            clientMutationId = "local-basal-missed", kind = "basal",
            status = "missed", occurredAtIso = "2027-01-10T07:30:00Z",
            occurredAtMs = clock, payload = mapOf("basalUnits" to 21.0),
            syncState = "LOCAL_ONLY",
        )
        val sync = QueueSync()
        val c = controller(
            store = store, sync = sync, prefs = pairedPrefs(),
            secrets = pairedSecrets(), clockMs = clock,
        )
        c.start(); delay(80)
        assertTrue(c.syncNowInternal(pull = true))
        val adds = sync.enqueued.filter { it.first == "addEntry" }
        assertEquals(1, adds.size)
        assertEquals("local-g", adds.single().second["clientMutationId"])
        assertEquals(
            "LOCAL_ONLY",
            store.rows.first {
                it.clientMutationId == "local-basal-missed"
            }.syncState,
        )
    }

    /* test41: family message needs no manager PIN; unpaired phone
       keeps it local with honest text and never queues updateSettings. */
    @Test fun familyMessageUnpairedQueuesPending() = runBlocking {
        val sync = QueueSync()
        val c = controller(sync = sync)
        c.start(); delay(80)
        c.setFamilyDeviceRole("father"); delay(20)
        c.sendFamilyMessage("mother", "سلام"); delay(80)
        val saved = c.state.value.familyMessages.savedFa
        assertNotNull(saved)
        assertTrue(saved!!.contains("خودش ارسال می‌شود"))
        assertEquals(listOf("sendFamilyMessage"),
            sync.enqueued.map { it.first })
        assertTrue(sync.enqueued.none { it.first == "updateSettings" })
    }

    /* 8: simultaneous edit detected pull-before-flush, bannered,
       expectedVersion sent. */
    @Test fun simultaneousEditSurfacesConflictBanner() = runBlocking {
        val clock = tehranWallToMs("2027-01-10T11:00")!!
        fun serverRow(glucose: Double, updatedAt: String) =
            mapOf<String, Any?>(
                "id" to 10.0, "clientMutationId" to "e1",
                "kind" to "glucose", "status" to "done",
                "occurredAt" to "2027-01-10T07:30:00Z",
                "payload" to mapOf("glucose" to glucose),
                "updatedAt" to updatedAt,
            )
        val store = IntegrationTest.FakeStore()
        store.rows += StoredEntry(
            serverId = 10, clientMutationId = "e1", kind = "glucose",
            status = "done", occurredAtIso = "2027-01-10T07:30:00Z",
            occurredAtMs = clock, payload = mapOf("glucose" to 128.0),
            syncState = "SYNCED",
            baseUpdatedAtIso = "2027-01-10T07:30:00Z",
        )
        val sync = QueueSync(
            serverEntries = listOf(
                serverRow(128.0, "2027-01-10T07:30:00Z")))
        val c = controller(
            store = store, sync = sync, prefs = pairedPrefs(),
            secrets = pairedSecrets(), clockMs = clock,
        )
        c.start(); delay(80)
        sync.online = false
        c.editEntry("e1"); delay(40)
        c.saveLogEdit("140", "عدد اشتباه بود"); delay(80)
        val update = sync.enqueued.last { it.first == "updateEntry" }
        assertEquals(
            "2027-01-10T07:30:00Z", update.second["expectedVersion"])
        // Other phone edits the same row before our flush lands.
        sync.serverEntries = listOf(
            serverRow(160.0, "2027-01-10T07:45:00Z"))
        sync.online = true
        c.syncNowInternal(pull = true); delay(40)
        val banner = c.state.value.home.syncConflictFa
        assertNotNull("expected conflict banner", banner)
        assertTrue(banner!!.contains("هم‌زمان"))
    }

    /* 10: notification quick entry dedups and carries alarm context;
       suspend variant returns after persistence. */
    @Test fun notificationGlucoseDedupAndContext() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val c = controller(
            store = store,
            clockMs = tehranWallToMs("2027-01-10T21:00")!!,
        )
        c.start(); delay(80)
        assertTrue(c.saveGlucoseFromNotificationSuspend(
            "128", hypo = false, alarmId = "bedtime@1",
            alarmKind = "bedtime"))
        assertTrue(c.saveGlucoseFromNotificationSuspend(
            "128", hypo = false, alarmId = "bedtime@1",
            alarmKind = "bedtime"))
        val glucoseRows = store.rows.filter { it.kind == "glucose" }
        assertEquals(1, glucoseRows.size)
        assertEquals("bedtime@1", glucoseRows.single().payload["alarmId"])
        assertEquals("bedtime", glucoseRows.single().payload["alarmKind"])
    }

    /* Additional test29 round: 1 analysis status, 3 zeroed
       food, 4 carbs total, 5 back creates no entry, 6 zero-dose
       food recorded with reason, 7 glucose correction زدم flow. */
    @Test fun analysisToggleStatusConsistent() = runBlocking {
        val c = controller()
        c.start(); delay(80)
        c.unlockManager("123456", "123456"); delay(80)
        c.setAiAnalysisEnabled(true); delay(80)
        val a = c.state.value.analysis
        assertTrue(a.aiEnabled)
        assertTrue(a.statusFa.contains("روشن"))
        assertTrue(!a.statusFa.contains("خاموش"))
    }

    @Test fun zeroedFoodRemovedAndCarbsTotalShown() = runBlocking {
        val c = controller()
        c.start(); delay(80)
        c.startMeal(MealKind.SNACK); delay(40)
        c.searchFood("اوریو")
        val food = c.state.value.meal.foods.first()
        c.changeQuantity(food.id, 1.0); delay(40)
        val summary = c.state.value.meal.selectedSummaryFa
        assertNotNull(summary)
        assertTrue(summary!!.contains("جمع کربوهیدرات"))
        assertTrue(summary.contains("گرم"))
        c.changeQuantity(food.id, 0.0); delay(40)
        assertNull(c.state.value.meal.selectedSummaryFa)
        assertTrue(!c.state.value.meal.canContinue)
    }

    @Test fun backFromDosePageCreatesNoEntry() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val c = controller(store = store)
        c.start(); delay(80)
        c.startMeal(MealKind.SNACK); delay(40)
        c.searchFood("اوریو")
        c.changeQuantity(c.state.value.meal.foods.first().id, 1.0)
        c.mealContinue()
        c.submitMealGlucose("116"); delay(80)
        assertTrue(c.state.value.decision is DoseDecisionUi.Inject)
        // test34: draft survives Back so «زدی؟» can remind.
        assertTrue(store.rows.any {
            it.kind == "meal" && it.status == "pending" &&
                it.payload["unconfirmedDraft"] == true
        })
        c.back(); delay(40)
        // test44: Back cancels the decision; no diary record and
        // no pending reminder remains (explicit defer keeps one).
        assertTrue(store.rows.none {
            it.kind == "meal" && it.status == "pending"
        })
    }

    @Test fun zeroDoseFoodRecordedWithReason() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val c = controller(store = store)
        c.start(); delay(80)
        c.startMeal(MealKind.SNACK); delay(40)
        c.searchFood("خیار")
        c.changeQuantity(c.state.value.meal.foods.first().id, 1.0)
        c.mealContinue()
        c.submitMealGlucose("116"); delay(80)
        assertTrue(c.state.value.decision is DoseDecisionUi.NoInject)
        assertTrue(store.rows.none { it.kind == "meal" })
        c.setWarningsAck(true); delay(40)
        c.saveNoInsulin(); delay(80)
        val row = store.rows.last { it.kind == "meal" }
        assertEquals("no_insulin", row.status)
        assertEquals(0.0, row.payload["finalUnits"])
        assertTrue((row.payload["note"] as String).contains("دوز صفر"))
        assertNotNull(row.payload["zeroDoseReasonFa"])
        assertNotNull(row.payload["totalCarbsG"])
    }

    @Test fun zeroFoodAfterStaleLowSendsRealGlucoseContextOnly() =
        runBlocking {
            // C54-06: stale low + zero-food. The decision may use
            // an internal stand-in, but the payload must carry the
            // REAL last glucose, its measured time, contextOnly.
            val store = IntegrationTest.FakeStore()
            val lowAt = tehranWallToMs("2027-01-10T08:30")!!
            store.rows += StoredEntry(
                clientMutationId = "low-1", kind = "glucose",
                status = "done",
                occurredAtIso = "2027-01-10T05:00:00Z",
                occurredAtMs = lowAt,
                payload = mapOf(
                    "glucose" to 64.0, "label" to "قبل صبحانه",
                ),
            )
            val c = controller(store = store)
            c.start(); delay(80)
            c.startMeal(MealKind.SNACK); delay(40)
            c.searchFood("خیار")
            c.changeQuantity(c.state.value.meal.foods.first().id, 1.0)
            c.mealContinue()
            c.continueWithoutGlucose(); delay(80)
            assertTrue(
                "decision=" + c.state.value.decision,
                c.state.value.decision is DoseDecisionUi.NoInject,
            )
            c.setWarningsAck(true); delay(40)
            c.saveNoInsulin(); delay(80)
            val row = store.rows.last { it.kind == "meal" }
            assertEquals("no_insulin", row.status)
            assertEquals(0.0, row.payload["finalUnits"])
            assertEquals(64.0, row.payload["glucose"])
            assertEquals(lowAt, row.payload["glucoseMeasuredAtMs"])
            assertEquals(true, row.payload["glucoseContextOnly"])
            assertEquals(150.0, row.payload["glucoseAgeMinutes"])
        }

    @Test fun glucoseCorrectionAnnouncedAndRecordedOnInjected() =
        runBlocking {
            val store = IntegrationTest.FakeStore()
            store.rows += StoredEntry(
                clientMutationId = "dinner-1", kind = "meal",
                status = "injected",
                occurredAtIso = "2027-01-10T15:30:00Z",
                occurredAtMs = tehranWallToMs("2027-01-10T19:00")!!,
                payload = mapOf(
                    "meal" to "dinner", "glucose" to 200.0,
                    "foodUnits" to 4.0, "coefficient" to 1.5,
                    "finalUnits" to 6.0, "actualUnits" to 6.0,
                    "items" to listOf(mapOf<String, Any?>(
                        "name" to "نان", "foodId" to "barley-bread",
                        "factor" to 1.0)),
                ),
            )
            val c = controller(
                store = store,
                clockMs = tehranWallToMs("2027-01-10T21:00")!!,
            )
            c.start(); delay(80)
            c.saveGlucose("310", emptyList(), null); delay(80)
            val d = c.state.value.decision
            assertTrue(d is DoseDecisionUi.Inject)
            assertTrue((d as DoseDecisionUi.Inject).unitsFa.isNotBlank())
            // test34: only a local draft until زدم.
            assertTrue(store.rows.any {
                it.kind == "meal" && it.status == "pending" &&
                    it.payload["unconfirmedDraft"] == true
            })
            c.setWarningsAck(true); delay(40)
            c.injected("", "اصلاحی دو ساعت بعد شام"); delay(80)
            val row = store.rows.last { it.kind == "meal" }
            assertEquals("injected", row.status)
            assertNotNull(row.payload["dosePurpose"])
        }
}
