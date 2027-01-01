package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.AlarmSettings
import ir.ckar.diabetesapp.domain.DoctorTitrationSettings
import ir.ckar.diabetesapp.domain.DoseSettings
import ir.ckar.diabetesapp.domain.faNum
import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.domain.upcomingAlarms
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 1 acceptance tests for the test34 independent review backlog (synthetic data only). */
class Test34Phase1ControllerTest {

    private class FakeSync(
        var serverEntries: List<Map<String, Any?>> = emptyList(),
        var serverSettings: Map<String, Any?> = emptyMap(),
    ) : SyncPort {
        val enqueued = mutableListOf<Pair<String, Map<String, Any?>>>()
        val pending = mutableListOf<Pair<String, Map<String, Any?>>>()
        override suspend fun pair(
            endpoint: String, alternate: String, code: String,
            deviceName: String,
        ): PairOutcome = PairOutcome.Paired("fake", "dev-1")
        override suspend fun disconnect() {}
        override suspend fun enqueue(
            action: String, args: Map<String, Any?>,
            localEntry: Map<String, Any?>?,
        ): String? {
            if (args.keys.any { it in setOf("pin", "managerPin") }) return null
            enqueued += action to args
            pending += action to args
            return (args["clientMutationId"] as? String) ?: "q-${enqueued.size}"
        }
        override suspend fun flush(includeFailed: Boolean, excludeActions: Set<String>): MutationQueue.FlushReport {
            val accepted = pending.mapNotNull {
                it.second["clientMutationId"] as? String
            } + pending.mapNotNull {
                it.second["entryClientMutationId"] as? String
            }
            val sent = pending.size
            pending.clear()
            return MutationQueue.FlushReport(sent, 0, false, null, 0, acceptedIds = accepted)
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
                "ok" to true,
                "entries" to serverEntries,
                "hasMoreEntries" to false,
                "settings" to serverSettings,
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
        store: LogStore = IntegrationTest.FakeStore(),
        prefs: IntegrationTest.FakePrefs = IntegrationTest.FakePrefs(),
        secrets: IntegrationTest.FakeSecrets = IntegrationTest.FakeSecrets(),
        sync: SyncPort = FakeSync(),
        clockMs: Long = tehranWallToMs("2027-01-12T15:00")!!,
    ): AppController {
        var seq = 0
        return AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = prefs, secrets = secrets, sync = sync,
            platform = IntegrationTest.FakePlatform(),
            clockMs = { clockMs },
            idGen = { "t34-${++seq}" },
        )
    }

    @Test fun basalLowRuleDocumentedAndMatchesRuleFa() = runBlocking {
        val c = controller()
        c.start(); delay(60)
        val ruleFa = c.state.value.doctorOrder.ruleFa
        // C54-08/09: fasting-only basal reduction, non-fasting
        // low explicit, night two-hour correction explicit.
        assertTrue(ruleFa.contains("ناشتای زیر"))
        assertTrue(ruleFa.contains("قند پایین غیرناشتا"))
        assertTrue(ruleFa.contains("به‌تنهایی پایه را کم نمی‌کند"))
        assertTrue(ruleFa.contains("دو ساعت بعد شام در شب هم هست"))
        assertFalse(ruleFa.contains("هر قند ثبت‌شده امروز زیر"))
    }

    @Test fun recordedBasalEqualsShownBasalAfterLateFastingLow() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val now = tehranWallToMs("2027-01-12T11:00")!!
        val c = controller(store = store, clockMs = now)
        c.start(); delay(60)
        c.navigate(Destination.BASAL); delay(40)
        // Basal screen displays default 21 units before any low arrives
        assertTrue(c.state.value.basalDetailFa.contains(faNum(21.0)))
        // Late-synced fasting low 74 arrives on the BASAL screen
        store.rows += StoredEntry(
            localId = 99, clientMutationId = "late-low",
            kind = "glucose", status = "done",
            occurredAtIso = "2027-01-12T07:20:00Z",
            occurredAtMs = now - 10 * 60_000L,
            payload = mapOf(
                "glucose" to 74.0, "label" to "ناشتا / قبل صبحانه"),
        )
        c.reload(); delay(60)
        // test35 safety: late fasting low lowers shown AND recorded
        assertTrue(c.state.value.basalDetailFa.contains(faNum(20.0)))
        c.recordBasalWithTime(true, null); delay(60)
        val basal = store.rows.last { it.kind == "basal" }
        assertEquals(20.0, basal.payload["basalUnits"])
    }

    @Test fun confirmAlarmUsesDecidedAtWithManualPastTime() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val now = tehranWallToMs("2027-01-12T15:00")!!
        store.rows += StoredEntry(
            clientMutationId = "lunch-1", kind = "meal",
            status = "injected",
            occurredAtIso = "2027-01-12T09:30:00Z",
            occurredAtMs = now - 2 * 3600_000L,
            payload = mapOf(
                "meal" to "lunch", "glucose" to 200.0,
                "foodUnits" to 4.0, "coefficient" to 1.5,
                "finalUnits" to 6.0, "actualUnits" to 6.0,
                "items" to listOf(mapOf<String, Any?>(
                    "name" to "نان", "foodId" to "barley-bread",
                    "factor" to 1.0)),
            ),
        )
        val c = controller(store = store, clockMs = now)
        c.start(); delay(60)
        c.setMealManualTime("13:00")
        c.startMeal(MealKind.SNACK); delay(40)
        c.searchFood("اوریو")
        c.changeQuantity(c.state.value.meal.foods.first().id, 2.0)
        c.mealContinue()
        c.submitMealGlucose("140"); delay(80)
        assertTrue(c.state.value.decision is DoseDecisionUi.Inject)
        val logs = store.rows.map { it.toLogEntry() }
        val confirm = upcomingAlarms(
            nowMs = now, alarms = AlarmSettings(), basalTime = "11:00",
            twoHourMinutes = 120, entries = logs,
        ).first { it.kind == "confirmInsulin" }
        assertTrue(
            "expected confirm alarm >= now+14m, got ${(confirm.atMs - now) / 60000L}m",
            confirm.atMs >= now + 14 * 60_000L,
        )
    }

    @Test fun backThenFixSnackQuantityGetsUpdatedDose() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val c = controller(store = store)
        c.start(); delay(60)
        c.startMeal(MealKind.SNACK); delay(40)
        c.searchFood("اوریو")
        val foodId = c.state.value.meal.foods.first().id
        c.changeQuantity(foodId, 1.0)
        c.mealContinue()
        c.submitMealGlucose("140"); delay(80)
        val first = c.state.value.decision
        assertTrue(first is DoseDecisionUi.Inject)
        val firstDraftCount = store.rows.count { it.kind == "meal" && it.status == "pending" }
        assertEquals(1, firstDraftCount)

        // Back to food step, change quantity, recompute
        c.back(); delay(40)
        c.changeQuantity(foodId, 3.0)
        c.mealContinue()
        c.submitMealGlucose("140"); delay(80)
        val second = c.state.value.decision
        assertTrue("expected Inject after Back+recompute, got $second", second is DoseDecisionUi.Inject)
        val drafts = store.rows.filter { it.kind == "meal" && it.status == "pending" }
        assertEquals("should reuse same draft row instead of creating orphan", 1, drafts.size)
    }

    @Test fun backThenFixMainMealGetsNoFalsePendingWarning() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val c = controller(store = store)
        c.start(); delay(60)
        c.startMeal(MealKind.LUNCH); delay(40)
        c.searchFood("نان")
        val foodId = c.state.value.meal.foods.first().id
        c.changeQuantity(foodId, 1.0)
        c.mealContinue()
        c.submitMealGlucose("140"); delay(80)
        assertTrue(c.state.value.decision is DoseDecisionUi.Inject)

        c.back(); delay(40)
        c.changeQuantity(foodId, 2.0)
        c.mealContinue()
        c.submitMealGlucose("140"); delay(80)
        val second = c.state.value.decision as DoseDecisionUi.Inject
        assertTrue(second.warningsFa.none { it.contains("تأیید نشده") })
        assertEquals(1, store.rows.count { it.kind == "meal" && it.status == "pending" })
    }

    @Test fun deferButtonWorksOnResult() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val now = tehranWallToMs("2027-01-12T15:00")!!
        store.rows += StoredEntry(
            clientMutationId = "lunch-1", kind = "meal",
            status = "injected",
            occurredAtIso = "2027-01-12T09:30:00Z",
            occurredAtMs = now - 2 * 3600_000L,
            payload = mapOf(
                "meal" to "lunch", "glucose" to 200.0,
                "foodUnits" to 4.0, "coefficient" to 1.5,
                "finalUnits" to 6.0, "actualUnits" to 6.0,
                "items" to listOf(mapOf<String, Any?>(
                    "name" to "نان", "foodId" to "barley-bread",
                    "factor" to 1.0)),
            ),
        )
        val sync = FakeSync()
        val c = controller(store = store, clockMs = now, sync = sync)
        c.start(); delay(60)
        c.saveGlucose("310", emptyList(), null); delay(80)
        assertEquals("decision=" + c.state.value.decision +
            " notice=" + c.state.value.noticeFa,
            Destination.RESULT, c.state.value.destination)
        c.deferPendingInsulin(); delay(80)
        assertEquals(Destination.HOME, c.state.value.destination)
        val draft = store.rows.first { it.kind == "meal" && it.status == "pending" }
        assertEquals(now + 10 * 60_000L, draft.payload["pendingRemindAtMs"])
        /* test63: defer promotes the draft to a real pending
           record — visible in the diary at once and queued for
           sync, never a hidden LOCAL_ONLY draft. */
        assertTrue(draft.payload["unconfirmedDraft"] != true)
        assertEquals(true, draft.payload["deferredPending"])
        assertTrue(sync.enqueued.any { it.first == "addEntry" })
        assertTrue(c.state.value.logEntries.any {
            it.statusFa?.contains("در انتظار تأیید") == true
        })
    }

    @Test fun deleteAfterManagerPinDeletes() = runBlocking {
        val delegate = IntegrationTest.FakeStore()
        val store = object : LogStore by delegate {
            override suspend fun deleteLocalEntry(clientMutationId: String): Boolean {
                return delegate.rows.removeAll { it.clientMutationId == clientMutationId }
            }
        }
        val rows = delegate.rows
        val secrets = IntegrationTest.FakeSecrets().apply {
            pinHash = SecretRead.Present(PinHash.hash("654321"))
        }
        val oldMs = tehranWallToMs("2027-01-10T09:00")!!
        rows += StoredEntry(
            localId = 7, clientMutationId = "old-g",
            kind = "glucose", status = "done",
            occurredAtIso = "2027-01-10T05:30:00Z",
            occurredAtMs = oldMs,
            payload = mapOf("glucose" to 130.0, "label" to "ناشتا"),
        )
        val c = controller(store = store, secrets = secrets)
        c.start(); delay(60)
        // Triggers manager PIN gate because entry is from a previous day
        c.deleteEntryFromLog("old-g"); delay(40)
        assertEquals(Destination.MANAGER_PIN, c.state.value.destination)
        // Unlocking manager PIN must actually execute the pending delete
        c.unlockManager("654321", "654321"); delay(100)
        assertTrue(rows.none { it.clientMutationId == "old-g" })
    }

    @Test fun deletePendingMealNeedsManager() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val secrets = IntegrationTest.FakeSecrets().apply {
            pinHash = SecretRead.Present(PinHash.hash("654321"))
        }
        val now = tehranWallToMs("2027-01-12T14:50")!!
        store.rows += StoredEntry(
            localId = 8, serverId = 88L, clientMutationId = "srv-pending",
            kind = "meal", status = "pending",
            occurredAtIso = "2027-01-12T11:20:00Z",
            occurredAtMs = now,
            payload = mapOf("meal" to "snack", "finalUnits" to 1.0, "foodUnits" to 1.0),
        )
        store.rows += StoredEntry(
            localId = 9, serverId = 89L, clientMutationId = "srv-ask",
            kind = "meal", status = "no_insulin",
            occurredAtIso = "2027-01-12T11:20:00Z",
            occurredAtMs = now,
            payload = mapOf(
                "meal" to "snack", "finalUnits" to 0.0, "foodUnits" to 1.0,
                "snackRule" to mapOf("outcome" to "ask"),
            ),
        )
        val c = controller(store = store, secrets = secrets)
        c.start(); delay(60)
        c.deleteEntryFromLog("srv-pending"); delay(40)
        assertEquals(Destination.MANAGER_PIN, c.state.value.destination)
        assertTrue(store.rows.any { it.clientMutationId == "srv-pending" && it.deletedAtIso == null })
        c.navigate(Destination.HOME); delay(40)
        c.deleteEntryFromLog("srv-ask"); delay(40)
        assertEquals(Destination.MANAGER_PIN, c.state.value.destination)
        assertTrue(store.rows.any { it.clientMutationId == "srv-ask" && it.deletedAtIso == null })
    }

    @Test fun applyToDoseLockedAndUpdateCardHidden() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val secrets = IntegrationTest.FakeSecrets().apply {
            pinHash = SecretRead.Present(PinHash.hash("654321"))
        }
        val c = controller(store = store, secrets = secrets)
        c.start(); delay(60)
        c.unlockManager("654321", "654321"); delay(60)
        c.setLearningSetting("enabled", true); delay(40)
        // test68: without recorded doctor confirmation it stays locked.
        c.setLearningSetting("applyToDose", true); delay(40)
        assertTrue(!c.state.value.analysis.learningApplyToDose)
        assertNotNull(c.state.value.analysis.errorFa)
        // With doctor confirmation recorded, server coordination opens.
        c.setLearningSetting("doctorConfirmed", true); delay(40)
        c.setLearningSetting("applyToDose", true); delay(40)
        assertTrue(c.state.value.analysis.learningApplyToDose)
        assertNull(c.state.value.home.updateAvailableFa)
    }

    @Test fun fasting0730SurvivesPullWhenServerStripsFlag() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val prefs = IntegrationTest.FakePrefs().apply {
            config = SyncConfigState(endpoint = "https://example.invalid", deviceId = "dev-1")
        }
        val secrets = IntegrationTest.FakeSecrets().apply {
            token = SecretRead.Present("tok")
        }
        val initialMap = linkedMapOf<String, Any?>(
            "fastingWindowMigrated" to true,
            "alarms" to linkedMapOf(
                "fasting" to linkedMapOf("enabled" to true, "time" to "07:30"),
            ),
        )
        store.saveSettings(initialMap, "2027-01-12T05:00:00Z", "init", false, null)
        val fakeSync = FakeSync(
            serverSettings = mapOf(
                "settingsUpdatedAt" to "2027-01-12T06:00:00Z",
                "alarms" to mapOf(
                    "fasting" to mapOf("enabled" to true, "time" to "07:30"),
                ),
            ),
        )
        val c = controller(store = store, prefs = prefs, secrets = secrets, sync = fakeSync)
        c.start(); delay(60)
        c.syncNowInternal(pull = true, quiet = true); delay(60)
        assertEquals("07:30", c.state.value.alarmTimes.fastingTime)
    }
}
