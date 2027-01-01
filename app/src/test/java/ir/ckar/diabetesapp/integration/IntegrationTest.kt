package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.DoctorDefaults
import ir.ckar.diabetesapp.domain.FoodBank
import ir.ckar.diabetesapp.domain.MealKey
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/* Integration tests with fakes + synthetic data only.
 * The live family server is never called. */
class IntegrationTest {

    class FakeStore : LogStore {
        val rows = mutableListOf<StoredEntry>()
        var settingsMap: Map<String, Any?>? = null
        var settingsAt: String? = null
        var nextId = 1L
        override suspend fun allEntries() = rows.toList()
        override suspend fun upsert(entry: StoredEntry): StoredEntry {
            val i = rows.indexOfFirst {
                (entry.clientMutationId != null &&
                    it.clientMutationId == entry.clientMutationId) ||
                    (entry.localId > 0 && it.localId == entry.localId)
            }
            val stored = if (entry.localId == 0L && i < 0) {
                entry.copy(localId = nextId++)
            } else entry
            if (i >= 0) rows[i] = stored.copy(localId = rows[i].localId)
            else rows += stored
            return rows.first {
                it.clientMutationId == stored.clientMutationId &&
                    stored.clientMutationId != null
            }
        }
        override suspend fun deleteLocalEntry(
            clientMutationId: String): Boolean =
            rows.removeAll { it.clientMutationId == clientMutationId }
        override suspend fun settings() = settingsMap to settingsAt
        override suspend fun saveSettings(
            settings: Map<String, Any?>, updatedAtIso: String?,
            reasonFa: String, doctorConfirmed: Boolean,
            before: Map<String, Any?>?,
        ) { settingsMap = settings; settingsAt = updatedAtIso }
        val custom = mutableListOf<Map<String, Any?>>()
        override suspend fun customFoods() = custom.toList()
        override suspend fun saveCustomFood(food: Map<String, Any?>) { custom.removeAll { it["clientKey"] == food["clientKey"] }; custom += food }
        override suspend fun unknownFoods() = emptyList<Map<String, Any?>>()
        override suspend fun favorites() = emptyList<String>()
        override suspend fun usualMeals() = emptyList<Map<String, Any?>>()
        override suspend fun educationRead() = emptyList<String>()
        override suspend fun importBackupRows(
            entries: List<StoredEntry>,
            customFoods: List<Map<String, Any?>>,
            unknownFoods: List<Map<String, Any?>>,
            favorites: List<String>,
            usualMeals: List<Map<String, Any?>>,
            educationRead: List<String>,
        ) { entries.forEach { upsert(it) } }
    }

    class FakePrefs(var config: SyncConfigState = SyncConfigState()) : PrefsStore {
        val blobs = mutableMapOf<String, String>()
        override suspend fun syncConfig() = config
        override suspend fun blob(key: String) = blobs[key]
        override suspend fun putBlob(key: String, value: String?) {
            if (value == null) blobs.remove(key) else blobs[key] = value
        }
        override suspend fun setMigrationDone() {
            config = config.copy(migrationDone = true)
        }
        override fun blobSync(key: String): String? = blobs[key]
        override fun putBlobSync(key: String, value: String?): Boolean {
            if (value == null) blobs.remove(key) else blobs[key] = value
            return true
        }
    }

    class FakeSecrets : SecretStore {
        var token: SecretRead = SecretRead.Absent
        var pinHash: SecretRead = SecretRead.Absent
        override fun readToken() = token
        override fun readPinHash() = pinHash
        override fun writePinHash(hash: String?): Boolean {
            pinHash = hash?.let { SecretRead.Present(it) } ?: SecretRead.Absent
            return true
        }
    }

    class FakeSync : SyncPort {
        val enqueued = mutableListOf<Pair<String, Map<String, Any?>>>()
        var idSeq = 0
        var pinWrites = mutableListOf<String>()
        override suspend fun pair(
            endpoint: String, alternate: String, code: String,
            deviceName: String,
        ): PairOutcome = PairOutcome.Paired("fake-token-123456", "dev-1")
        override suspend fun disconnect() {}
        override suspend fun enqueue(
            action: String, args: Map<String, Any?>,
            localEntry: Map<String, Any?>?,
        ): String? {
            if (args.keys.any { it in setOf("pin", "managerPin") }) return null
            enqueued += action to args
            return (args["clientMutationId"] as? String)
                ?: "mut-${++idSeq}"
        }
        override suspend fun flush(includeFailed: Boolean, excludeActions: Set<String>) =
            MutationQueue.FlushReport(enqueued.size, 0, false, null, 0)
        override suspend fun queueCounts() = 0 to 0
        var stateResult: Map<String, Any?>? = null
        override suspend fun callRead(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome? = if (pullFails && action == "getState") {
            ActionOutcome.NetworkError("سرور جواب نداد؛ اینترنت را بررسی کن.")
        } else ActionOutcome.Answered(
            if (action == "getState" && stateResult != null) {
                stateResult!!
            } else {
                mapOf("ok" to true, "entries" to emptyList<Any?>())
            }
        )
        var savedSyncAtMs: Long? = null
        var savedSyncErrorFa: String? = null
        var pullFails = false
        override suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) {
            savedSyncAtMs = atMs; savedSyncErrorFa = errorFa
        }
        override suspend fun resolveUpdateIds(
            serverIdsByMutation: Map<String, Any?>,
        versionsByMutation: Map<String, String?>,
        ): Int = 0
        override suspend fun callPinWrite(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome? {
            pinWrites += action
            return ActionOutcome.Answered(
                mapOf("ok" to true, "settingsUpdatedAt" to "2026-01-01T00:00:00Z")
            )
        }
    }

    class FakePlatform(
        var legacy: Boolean = false, var legacyToken: Boolean = false,
    ) : PlatformPort {
        var alarms: List<PlatformAlarm> = emptyList()
        var widgetTitle: String? = null
        override fun scheduleAlarms(alarms: List<PlatformAlarm>) {
            this.alarms = alarms
        }
        override fun cancelAlarm(id: String) {}
        override fun updateWidget(
            snapshot: ir.ckar.diabetesapp.platform.WidgetSnapshot,
        ) {
            widgetTitle = snapshot.nextStepTitleFa
        }
        override fun enqueueSyncWork() {}
        override fun notifySync(titleFa: String, bodyFa: String) {}
        val advices = mutableListOf<Triple<String, String, String>>()
        override fun notifyAdvice(
            titleFa: String, bodyFa: String, destination: String,
            sound: Boolean, vibrate: Boolean, bypassSilentDnd: Boolean,
        ) { advices += Triple(titleFa, bodyFa, destination) }
        override fun legacyWebViewPresent() = legacy
        override fun legacyTokenPresent() = legacyToken
        var versionCode: Long = 0
        override fun appVersionCode() = versionCode
        val updateNotices = mutableListOf<String?>()
        var updateNoticeCancels = 0
        override fun notifyAppUpdate(
            versionName: String?, versionCode: Long,
        ) {
            updateNotices += versionName
            noticeActive = true
            noticeActiveVersion = versionCode
        }
        override fun cancelAppUpdateNotice() {
            updateNoticeCancels += 1
            noticeActive = false
            noticeActiveVersion = 0
        }
        var noticeEligible = true
        override fun appUpdateNoticeEligible() = noticeEligible
        var noticeActive = false
        var noticeActiveVersion: Long = 0
        override fun appUpdateNoticeActiveVersion() =
            if (noticeActive) noticeActiveVersion else 0
    }

    private var clock = 1767225600000L // synthetic instant
    private fun controller(
        store: FakeStore = FakeStore(),
        prefs: FakePrefs = FakePrefs(),
        secrets: FakeSecrets = FakeSecrets(),
        sync: FakeSync = FakeSync(),
        platform: FakePlatform = FakePlatform(),
    ): AppController {
        var seq = 0
        return AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = prefs, secrets = secrets, sync = sync,
            platform = platform, clockMs = { clock },
            idGen = { "id-${++seq}" },
        )
    }

    private suspend fun settle() { delay(400) }

    @Test fun defaultsAreDoctorOrder() {
        val s = settingsFromMap(null)
        assertEquals(1.5, s.fixedCoefficient, 0.0)
        assertEquals(150.0, s.dose.threshold, 0.0)
        assertEquals(21.0, s.dose.basalUnits, 0.0)
        assertEquals("11:00", s.dose.basalTime)
        assertEquals(
            DoctorDefaults.COEFFICIENT,
            s.dose.coefficients[MealKey.SNACK]!!, 0.0,
        )
        val roundTrip = settingsFromMap(settingsToMap(s, null))
        assertEquals(1.5, roundTrip.fixedCoefficient, 0.0)
        assertEquals(21.0, roundTrip.dose.basalUnits, 0.0)
        assertEquals(
            listOf(0.5, 0.7, 1.0, 1.2, 1.5, 1.7, 2.0, 2.2, 2.5, 2.7, 3.0),
            roundTrip.doctorTitration.coefficientSteps)
        val migrated = settingsFromMap(mapOf(
            "fixedCoefficient" to 1.2, "basalUnits" to 21.0,
            "threshold" to 150.0,
        ))
        assertEquals(1.5, migrated.fixedCoefficient, 0.0)
        assertEquals(1.5, migrated.dose.coefficients[MealKey.LUNCH]!!, 0.0)
        val wire = settingsToMap(s, null)
        for (key in listOf("exactThresholdBehavior",
            "exactThresholdDoctorConfirmed", "ketoneDoctorConfirmed",
            "hypoTreatment", "doctorQuestions", "reminders",
            "snackRule", "fatProtein", "emergency")) {
            assertTrue("missing server key $key", wire.containsKey(key))
        }
        @Suppress("UNCHECKED_CAST")
        val supplies = wire["supplies"] as Map<String, Any?>
        assertTrue(supplies.containsKey("penOpenedDate"))
        assertTrue(supplies.containsKey("penExpiryDate"))
        assertTrue(supplies.containsKey("stripExpiryDate"))
        @Suppress("UNCHECKED_CAST")
        val alarms = wire["alarms"] as Map<String, Any?>
        assertTrue(alarms.containsKey("basal"))
        assertTrue(alarms.containsKey("twoHourAfterMeal"))
        assertTrue(alarms.containsKey("hypoRetest"))
        @Suppress("UNCHECKED_CAST")
        val learning = wire["learning"] as Map<String, Any?>
        assertTrue(learning.containsKey("aiEnabled"))
        assertTrue(learning.containsKey("resetAt"))
    }

    @Test fun hypoNormalFirstReadingNoSession() = runBlocking {
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.hypoGlucose("95"); settle()
        assertEquals(Destination.HOME, c.state.value.destination)
        assertTrue(store.rows.none { it.kind == "hypo" })
        assertTrue(c.state.value.home.glucoseAdviceFa
            ?.contains("پایین نیست") == true)
    }

    @Test fun glucoseSaveAndLog() = runBlocking {
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.saveGlucose("116", emptyList(), null); settle()
        assertEquals(1, store.rows.size)
        assertEquals("glucose", store.rows[0].kind)
        assertEquals(116.0, store.rows[0].payload["glucose"])
        assertTrue(c.state.value.logEntries.isNotEmpty())
        assertNotNull(c.state.value.home.lastGlucoseFa)
    }

    @Test fun snackOreoGoldenOneUnit() = runBlocking {
        // Golden case: 2 cream biscuits, glucose 116, no active
        // insulin -> exactly 1 unit (domain decides, UI does not).
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.startMeal(MealKind.SNACK)
        c.searchFood("اوریو")
        val food = c.state.value.meal.foods.first()
        c.changeQuantity(food.id, 1.0) // one reference = 2 biscuits
        c.mealContinue()
        c.submitMealGlucose("116"); settle()
        val decision = c.state.value.decision
        assertTrue(decision is DoseDecisionUi.Inject)
        assertEquals("۱", (decision as DoseDecisionUi.Inject).unitsFa)
        // test34: local unconfirmed draft only, never queued.
        assertTrue(store.rows.filter { it.kind == "meal" }.all {
            it.status == "pending" && it.syncState == "LOCAL_ONLY" &&
                it.payload["unconfirmedDraft"] == true
        })
        c.injected(); settle()
        assertEquals("injected", store.rows.last().status)
        assertNull(c.state.value.home.pendingConfirmFa)
    }

    @Test fun notInjectedConfirm() = runBlocking {
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.startMeal(MealKind.SNACK)
        c.searchFood("اوریو")
        c.changeQuantity(c.state.value.meal.foods.first().id, 1.0)
        c.mealContinue(); c.submitMealGlucose("116"); settle()
        c.notInjected(); settle()
        assertEquals("not_injected", store.rows.last().status)
    }

    @Test fun hypoFlowSavesEntry() = runBlocking {
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.navigate(Destination.HYPO)
        c.hypoGlucose("62"); settle()
        assertTrue(c.state.value.home.hypoInProgress)
        c.hypoTreatmentGiven(); settle()
        clock += 15 * 60000
        c.hypoGlucose("95"); settle()
        assertEquals("hypo", store.rows.last().kind)
        c.hypoDoneHome(); settle()
        assertTrue(!c.state.value.home.hypoInProgress)
    }

    @Test fun basalRecord() = runBlocking {
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        // Doctor-order default basal 21 at 11:00 is preloaded.
        c.recordBasal(true); settle()
        assertEquals("basal", store.rows.last().kind)
        assertEquals("done", store.rows.last().status)
        assertEquals(21.0, store.rows.last().payload["basalUnits"])
    }

    @Test fun pinSetUnlockAndDoctorOrder() = runBlocking {
        val store = FakeStore(); val secrets = FakeSecrets()
        val c = controller(store = store, secrets = secrets)
        c.start(); settle()
        c.navigate(Destination.DOCTOR_ORDER)
        assertEquals(Destination.MANAGER_PIN, c.state.value.destination)
        c.unlockManager("123456", "123456"); settle() // first entry sets PIN (6+ with confirm)
        // Lands directly on the page the manager asked for.
        assertEquals(Destination.DOCTOR_ORDER, c.state.value.destination)
        c.saveDoctorOrder("1.2", "150", "21", "11:00", "دستور پزشک"); settle()
        assertNull(c.state.value.doctorOrder.errorFa)
        assertNotNull(store.settingsMap)
        c.lockManager()
        c.unlockManager("9999"); settle()
        assertNotNull(c.state.value.manager.pinErrorFa)
    }

    @Test fun migrationWarningShownAndDismissKeepsData() = runBlocking {
        val platform = FakePlatform(legacy = true, legacyToken = true)
        val c = controller(platform = platform)
        c.start(); settle()
        val warning = c.state.value.migrationWarningFa
        assertNotNull(warning)
        assertTrue(warning!!.contains("پاک نشده"))
        assertTrue(warning.contains("توکن"))
        c.migrationDismiss(); settle()
        assertNull(c.state.value.migrationWarningFa)
    }

    @Test fun syncNowShowsSuccessAndClearsMigration() = runBlocking {
        val prefs = FakePrefs(SyncConfigState(
            endpoint = "https://ckar.invalid/actions",
            deviceName = "synthetic",
        ))
        val secrets = FakeSecrets().apply {
            token = SecretRead.Present("fake-token")
        }
        val sync = FakeSync()
        val platform = FakePlatform(legacy = true, legacyToken = true)
        val c = controller(prefs = prefs, secrets = secrets, sync = sync,
            platform = platform)
        c.start(); settle()
        // Start already pulled successfully: migration resolved and
        // a visible success message with record count exists.
        assertNull(c.state.value.migrationWarningFa)
        assertTrue(prefs.config.migrationDone)
        c.syncNow(); settle()
        assertNotNull(sync.savedSyncAtMs)
        assertNull(sync.savedSyncErrorFa)
        assertTrue(
            c.state.value.pairing.messageFa!!.contains("همگام شد")
        )
        assertNull(c.state.value.pairing.errorFa)
        assertEquals(false, c.state.value.pairing.busy)
    }

    @Test fun syncNowShowsExactError() = runBlocking {
        val prefs = FakePrefs(SyncConfigState(
            endpoint = "https://ckar.invalid/actions",
            deviceName = "synthetic",
        ))
        val secrets = FakeSecrets().apply {
            token = SecretRead.Present("fake-token")
        }
        val sync = FakeSync().apply { pullFails = true }
        val c = controller(prefs = prefs, secrets = secrets, sync = sync)
        c.start(); settle()
        c.syncNow(); settle()
        assertTrue(
            c.state.value.pairing.errorFa!!.contains("سرور جواب نداد")
        )
        assertEquals(false, c.state.value.pairing.busy)
    }

    @Test fun backupRestoreIdempotent() = runBlocking {
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.saveGlucose("120", emptyList(), null); settle()
        c.unlockManager("123456", "123456"); settle() // restore requires manager PIN
        // Export through effect capture is Activity-side; build the
        // same file shape here and restore twice.
        val json = ir.ckar.diabetesapp.data.migration.buildBackupJson(
            exportedAtIso = "2026-01-01T00:00:00Z", settings = null,
            entries = store.rows.map { it.toWireMap() },
            customFoods = emptyList(), unknownFoods = emptyList(),
            favorites = emptyList(), usualMeals = emptyList(),
            educationRead = emptyList(),
        )
        c.onBackupFilePicked(json); settle()
        assertEquals(1, store.rows.size) // duplicate skipped
        val store2 = FakeStore()
        val c2 = controller(store = store2)
        c2.start(); settle()
        c2.unlockManager("123456", "123456"); settle()
        c2.onBackupFilePicked(json); settle()
        assertEquals(1, store2.rows.size)
        c2.onBackupFilePicked(json); settle()
        assertEquals(1, store2.rows.size)
    }

    @Test fun pairedQueueAndSync() = runBlocking {
        val store = FakeStore()
        val prefs = FakePrefs(SyncConfigState(
            endpoint = "https://server.invalid/actions",
            deviceName = "test-phone", wasPaired = true,
        ))
        val secrets = FakeSecrets().apply {
            token = SecretRead.Present("fake-token")
        }
        val sync = FakeSync()
        val c = controller(
            store = store, prefs = prefs, secrets = secrets, sync = sync,
        )
        c.start(); settle()
        c.saveGlucose("130", emptyList(), null); settle()
        assertTrue(sync.enqueued.any { it.first == "addEntry" })
        assertTrue(sync.enqueued.none {
            it.second.keys.any { k -> k == "pin" }
        })
    }

    @Test fun analysisIsSuggestionOnly() = runBlocking {
        val c = controller()
        c.start(); settle()
        c.unlockManager("123456", "123456"); settle() // analysis is manager-gated
        c.setAiAnalysisEnabled(true); settle()
        c.requestAnalysis(); settle()
        assertNotNull(c.state.value.analysis.resultFa)
        assertTrue(
            c.state.value.analysis.resultFa!!.contains("دوز را خودتان عوض نکنید")
        )
    }

    @Test fun logEditKeepsHistory() = runBlocking {
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.saveGlucose("200", emptyList(), null); settle()
        val id = c.state.value.logEntries.first { it.titleFa.contains("قند") }.id
        c.editEntry(id)
        c.saveLogEdit("180", "عدد اشتباه خوانده شد"); settle()
        val edited = store.rows.first { it.history.isNotEmpty() }
        assertEquals(180.0, edited.payload["glucose"])
        assertEquals(1, edited.history.size)
    }

    @Test fun customLabelFoodAndUnknownCarbs() = runBlocking {
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.startMeal(MealKind.SNACK)
        c.addCustomFood("خوراکی آزمایشی", "30", "100", "50", false, false)
        settle()
        assertEquals(1, store.custom.size)
        assertTrue(c.state.value.meal.selectedSummaryFa!!.contains("۱"))
        c.mealContinue()
        c.submitMealGlucose("116"); settle()
        assertTrue(c.state.value.decision is DoseDecisionUi.Inject)
        // Unknown total carbohydrate: never zero, dose engine asks.
        val c2 = controller()
        c2.start(); settle()
        c2.startMeal(MealKind.SNACK)
        c2.addCustomFood("بسته بدون کربوهیدرات", "", "", "", false, true)
        c2.mealContinue()
        c2.submitMealGlucose("116"); settle()
        assertTrue(c2.state.value.decision is DoseDecisionUi.Ask)
    }

    @Test fun correction310MergesIntoNextFood() = runBlocking {
        // Real scenario shape: breakfast 2h ago (coeff 1.5), glucose
        // 310 -> correction card 2 units (raw 2.40, nearest), then
        // «غذا می‌خواهد بخورد» closes the separate card and the food
        // dose rounds food+correction once: 2 food units x1.5 + 2.40
        // = 5.40 -> 5, one injection only.
        val prevClock = clock
        clock = 1767258000000L // 12:30 Tehran
        try {
            val store = FakeStore()
            store.rows += StoredEntry(
                localId = 1, clientMutationId = "seed-breakfast",
                kind = "meal", status = "injected",
                occurredAtIso = "2026-01-01T07:00:00Z",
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
            val c = controller(store = store)
            c.start(); settle()
            c.saveGlucose("310", emptyList(), null); settle()
        val card = c.state.value.decision
        assertTrue(card is DoseDecisionUi.Inject)
        card as DoseDecisionUi.Inject
        assertEquals("۲", card.unitsFa)
        assertTrue(card.canMergeWithFood)
        assertTrue(card.summaryFa!!.contains("۲ واحد"))
        // test34: ack keeps the local draft; merging closes it.
        c.setWarningsAck(true); settle()
        assertTrue(store.rows.any {
            it.status == "pending" &&
                it.payload["unconfirmedDraft"] == true
        })
        c.mergeCorrectionWithFood(); settle()
        assertEquals(Destination.MEAL, c.state.value.destination)
        // test47: correction row closes on final confirm, not here.
        assertTrue(store.rows.any {
            it.status == "pending" &&
                it.payload["dosePurpose"] != null
        })
        c.searchFood("اوریو")
        c.changeQuantity(c.state.value.meal.foods.first().id, 2.0)
        c.mealContinue()
        c.continueWithoutGlucose(); settle()
        val merged = c.state.value.decision
        assertTrue(merged is DoseDecisionUi.Inject)
        assertEquals("۵", (merged as DoseDecisionUi.Inject).unitsFa)
        assertTrue(merged.summaryFa!!.contains("جدا نزن"))
        c.setWarningsAck(true); settle()
        c.injected(); settle()
        assertTrue(store.rows.none { it.status == "pending" })
        assertEquals(5.0, store.rows.last().payload["finalUnits"])
        assertEquals("injected", store.rows.last().status)
        } finally {
            clock = prevClock
        }
    }

    @Test fun ketoneSymptomsRecorded() = runBlocking {
        val store = FakeStore()
        val c = controller(store = store)
        c.start(); settle()
        c.saveGlucose("280", listOf("تب دارد"), "small"); settle()
        assertEquals("small", store.rows.last().payload["ketoneResult"])
        assertEquals(true, store.rows.last().payload["sickDay"])
    }

    /* ---------- food picker: paging + smart search + learning ---------- */

    private fun seedMeal(
        store: FakeStore, localId: Long, status: String,
        foodId: String, daysAgo: Long,
    ) {
        store.rows += StoredEntry(
            localId = localId, clientMutationId = "seed-$localId",
            kind = "meal", status = status,
            occurredAtIso = "2026-01-01T00:00:00Z",
            occurredAtMs = clock - daysAgo * 86_400_000L,
            payload = mapOf(
                "meal" to "snack",
                "items" to listOf(mapOf<String, Any?>(
                    "name" to foodId, "foodId" to foodId,
                    "factor" to 1.0,
                )),
            ),
        )
    }

    @Test fun foodPickerPagesSixAtATimeUntilEnd() = runBlocking {
        val c = controller()
        c.start(); settle()
        c.startMeal(MealKind.SNACK)
        var meal = c.state.value.meal
        assertEquals(6, meal.foods.size)
        assertTrue(meal.hasMoreFoods)
        assertTrue(meal.moreFoodsLabelFa!!.contains("نمایش بیشتر"))
        assertEquals("barley-bread", meal.foods.first().id)
        var previous = meal.foods.map { it.id }
        var taps = 0
        while (meal.hasMoreFoods) {
            c.showMoreFoods()
            meal = c.state.value.meal
            taps++
            val current = meal.foods.map { it.id }
            assertTrue(current.size - previous.size in 1..6)
            assertEquals(previous, current.take(previous.size))
            assertEquals(current.size, current.toSet().size)
            previous = current
            assertTrue(taps < 60)
        }
        assertEquals(249, meal.foods.size)
        assertNull(meal.moreFoodsLabelFa)
        // Extra taps at the end are harmless.
        c.showMoreFoods()
        assertEquals(249, c.state.value.meal.foods.size)
    }

    @Test fun foodSearchExactDerivativePagingAndEmpty() = runBlocking {
        val c = controller()
        c.start(); settle()
        c.startMeal(MealKind.SNACK)
        c.searchFood("شیر")
        var meal = c.state.value.meal
        assertEquals(6, meal.foods.size)
        assertEquals("milk", meal.foods.first().id)
        assertTrue(meal.hasMoreFoods)
        assertTrue(meal.foodCountLabelFa!!.contains("۶"))
        while (meal.hasMoreFoods) {
            c.showMoreFoods()
            meal = c.state.value.meal
        }
        val ids = meal.foods.map { it.id }
        assertTrue(ids.size > 12)
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.indexOf("chocolate-milk") <
            ids.indexOf("banana-milk"))
        // A new search starts again from the first page.
        c.searchFood("شیرموز")
        meal = c.state.value.meal
        assertEquals("banana-milk", meal.foods.first().id)
        assertTrue(meal.foods.size <= 6)
        assertTrue(!meal.hasMoreFoods)
        // Arabic keyboard + glued spelling find the same food.
        c.searchFood("شيركاكائو")
        assertEquals("chocolate-milk", c.state.value.meal.foods.first().id)
        // Hopeless query: empty, no button.
        c.searchFood("ززززز")
        meal = c.state.value.meal
        assertTrue(meal.foods.isEmpty())
        assertTrue(!meal.hasMoreFoods)
        // Empty query: back to frequent/seed browsing, one page.
        c.searchFood("")
        meal = c.state.value.meal
        assertEquals(6, meal.foods.size)
        assertEquals("barley-bread", meal.foods.first().id)
        assertEquals("", meal.queryFa)
    }

    @Test fun foodCategoryBrowseAndModeSwitch() = runBlocking {
        val c = controller()
        c.start(); settle()
        c.startMeal(MealKind.SNACK)
        c.selectCategory("لبنیات")
        var meal = c.state.value.meal
        val dairyIds = FoodBank.ITEMS
            .filter { it.categoryFa == "لبنیات" }.map { it.id }.toSet()
        assertEquals(6, meal.foods.size)
        assertTrue(meal.foods.all { it.id in dairyIds })
        assertTrue(meal.hasMoreFoods)
        c.showMoreFoods()
        meal = c.state.value.meal
        assertEquals(12, meal.foods.size)
        assertTrue(!meal.hasMoreFoods)
        // Typing a search looks in ALL foods; the chip resets so
        // nothing is hidden by the earlier category.
        c.searchFood("شیرموز")
        meal = c.state.value.meal
        assertNull(meal.selectedCategoryFa)
        assertEquals("banana-milk", meal.foods.first().id)
        // Picking a category clears the search text.
        c.selectCategory("میوه")
        meal = c.state.value.meal
        assertEquals("", meal.queryFa)
        assertEquals("میوه", meal.selectedCategoryFa)
        assertEquals(6, meal.foods.size)
        // «همه» back to browsing everything, first page.
        c.selectCategory(null)
        meal = c.state.value.meal
        assertNull(meal.selectedCategoryFa)
        assertEquals(6, meal.foods.size)
        assertEquals("barley-bread", meal.foods.first().id)
    }

    @Test fun foodLearningFromHistory() = runBlocking {
        val store = FakeStore()
        var id = 1L
        repeat(8) { seedMeal(store, id++, "injected", "cream-biscuit", 1) }
        repeat(5) { seedMeal(store, id++, "injected", "egg", 1) }
        // Pending meals were not eaten: they must not teach.
        repeat(20) { seedMeal(store, id++, "pending", "milk", 1) }
        val c = controller(store = store)
        c.start(); settle()
        c.startMeal(MealKind.SNACK)
        var meal = c.state.value.meal
        assertEquals(6, meal.foods.size)
        assertEquals("cream-biscuit", meal.foods[0].id)
        assertEquals("egg", meal.foods[1].id)
        assertTrue(meal.foods.none { it.id == "milk" })
        // Next بیسکویت search: the frequent pick leads.
        c.searchFood("بیسکویت")
        assertEquals(
            "cream-biscuit", c.state.value.meal.foods.first().id)
        // Exact شیر still leads its search.
        c.searchFood("شیر")
        assertEquals("milk", c.state.value.meal.foods.first().id)
    }

    @Test fun selectingFoodKeepsListOrderAndScroll() = runBlocking {
        // test33: quantity change must not move visible foods
        // (old pin-to-top made the page jump up on selection).
        val c = controller()
        c.start(); settle()
        c.startMeal(MealKind.SNACK)
        c.searchFood("شیر")
        c.showMoreFoods(); c.showMoreFoods()
        assertEquals(18, c.state.value.meal.foods.size)
        val orderBefore = c.state.value.meal.foods.map { it.id }
        c.changeQuantity("banana-milk", 1.0)
        var meal = c.state.value.meal
        assertEquals(18, meal.foods.size)
        assertEquals(orderBefore, meal.foods.map { it.id })
        // Searching elsewhere hides the row but keeps the pick.
        c.searchFood("نان")
        meal = c.state.value.meal
        assertEquals(6, meal.foods.size)
        assertTrue(meal.foods.none { it.id == "banana-milk" })
        assertTrue(meal.selectedSummaryFa!!.contains("شیرموز"))
        // Clearing the search keeps the usual first page in order
        // and appends the deep pick below it, still visible.
        c.searchFood("")
        meal = c.state.value.meal
        assertEquals(7, meal.foods.size)
        assertEquals("barley-bread", meal.foods.first().id)
        assertEquals("banana-milk", meal.foods.last().id)
        // Unpicking restores the usual first page.
        c.changeQuantity("banana-milk", 0.0)
        assertEquals(6, c.state.value.meal.foods.size)
        assertEquals(
            "barley-bread", c.state.value.meal.foods.first().id)
    }
    /* ---------- alarm notification / watch actions ---------- */

    @Test fun notificationGlucoseEntryAndDuplicateGuard() = runBlocking {
        val store = FakeStore()
        val platform = FakePlatform()
        val c = controller(store = store, platform = platform)
        c.start(); settle()
        // Invalid value from the shade/watch records nothing.
        assertEquals(false, c.saveGlucoseFromNotification("abc", false))
        assertEquals(false, c.saveGlucoseFromNotification("10", false))
        assertTrue(store.rows.none { it.kind == "glucose" })
        // Persian digits accepted, same as in-app entry.
        assertEquals(true, c.saveGlucoseFromNotification("۱۴۵", false))
        settle()
        assertEquals(
            1, store.rows.count { it.kind == "glucose" })
        // test47: same value without alarm identity is a second
        // real reading; dedupe needs the stable alarm id.
        assertEquals(true, c.saveGlucoseFromNotification("145", false))
        settle()
        assertEquals(
            2, store.rows.count { it.kind == "glucose" })
        // A normal value needs no follow-up advice alert.
        assertTrue(platform.advices.isEmpty())
        // A low value from the watch must alert back: entering it
        // is not "done", treatment is the next step.
        assertEquals(true, c.saveGlucoseFromNotification("55", false))
        settle()
        assertTrue(platform.advices.any { it.third == "HYPO" })
    }

    @Test fun notificationConfirmRefusesUnacknowledgedWarnings() =
        runBlocking {
            val store = FakeStore()
            store.rows += StoredEntry(
                localId = 1, clientMutationId = "pend-1",
                kind = "meal", status = "pending",
                occurredAtIso = "2026-01-01T00:00:00Z",
                occurredAtMs = clock - 20 * 60000L,
                payload = mapOf(
                    "meal" to "lunch", "glucose" to 180.0,
                    "foodUnits" to 5.0, "finalUnits" to 6.0,
                    "warningsFa" to listOf("هشدار نمونه"),
                ),
            )
            val c = controller(store = store)
            c.start(); settle()
            // Warning not seen/acknowledged: shade shortcut refused,
            // pending entry untouched for the confirm screen.
            assertEquals(false, c.confirmFromNotification(true))
            settle()
            assertEquals("pending", store.rows.first().status)
        }

    @Test fun pendingStringWarningIsShownAndAckAllowsConfirm() =
        runBlocking {
            val store = FakeStore()
            store.rows += StoredEntry(
                localId = 1, clientMutationId = "pend-string-warning",
                kind = "meal", status = "pending",
                occurredAtIso = "2026-01-01T00:00:00Z",
                occurredAtMs = clock - 20 * 60000L,
                payload = mapOf(
                    "meal" to "dinner", "glucose" to 115.0,
                    "foodUnits" to 5.0, "finalUnits" to 6.0,
                    // Another writer stored one warning as a string,
                    // not a list. It must still reach the confirm UI.
                    "warningsFa" to "هشدار نمونه",
                ),
            )
            val c = controller(store = store)
            c.start(); settle()
            assertEquals(
                listOf("هشدار نمونه"),
                c.state.value.pendingWarningsFa)
            c.setWarningsAck(true)
            c.injected(); settle()
            assertEquals("injected", store.rows.first().status)
            assertEquals(
                listOf("هشدار نمونه"),
                store.rows.first().payload["warningsAcknowledged"])
        }

    @Test fun pendingWithoutWarningsFaDoesNotDemandInvisibleTick() =
        runBlocking {
            val store = FakeStore()
            store.rows += StoredEntry(
                localId = 1, clientMutationId = "pend-no-warnings-key",
                kind = "meal", status = "pending",
                occurredAtIso = "2026-01-01T00:00:00Z",
                occurredAtMs = clock - 20 * 60000L,
                payload = mapOf(
                    "meal" to "dinner", "glucose" to 115.0,
                    "foodUnits" to 5.0, "finalUnits" to 6.0,
                    // Server-written pending rows may carry an ack
                    // note but no warningsFa key at all. Confirm must
                    // not fall back to stale decision warnings and
                    // demand a tick the screen cannot render.
                    "warningsAcknowledged" to listOf("بازبینی شد"),
                    "duplicateReason" to "وعده اصلی جداگانه است",
                ),
            )
            val c = controller(store = store)
            c.start(); settle()
            assertTrue(c.state.value.pendingWarningsFa.isEmpty())
            c.injected(); settle()
            assertEquals("injected", store.rows.first().status)
        }

    @Test fun notificationConfirmRecordsWhenClean() = runBlocking {
        val store = FakeStore()
        store.rows += StoredEntry(
            localId = 1, clientMutationId = "pend-2",
            kind = "meal", status = "pending",
            occurredAtIso = "2026-01-01T00:00:00Z",
            occurredAtMs = clock - 20 * 60000L,
            payload = mapOf(
                "meal" to "lunch", "glucose" to 180.0,
                "foodUnits" to 5.0, "finalUnits" to 6.0,
            ),
        )
        val c = controller(store = store)
        c.start(); settle()
        assertEquals(true, c.confirmFromNotification(true))
        settle()
        assertEquals("injected", store.rows.first().status)
    }

    @Test fun notificationConfirmBoundToEntryId() = runBlocking {
        val store = FakeStore()
        for ((id, mins) in listOf("pend-a" to 40L, "pend-b" to 20L)) {
            store.rows += StoredEntry(
                localId = mins, clientMutationId = id,
                kind = "meal", status = "pending",
                occurredAtIso = "2026-01-01T00:00:00Z",
                occurredAtMs = clock - mins * 60000L,
                payload = mapOf(
                    "meal" to "lunch", "glucose" to 180.0,
                    "foodUnits" to 5.0, "finalUnits" to 6.0,
                ),
            )
        }
        val c = controller(store = store)
        c.start(); settle()
        // Unknown id confirms nothing.
        assertEquals(false, c.confirmFromNotification(true, "nope"))
        settle()
        assertTrue(store.rows.all { it.status == "pending" })
        // Exact id confirms only that row.
        assertEquals(true, c.confirmFromNotification(true, "pend-b"))
        settle()
        assertEquals("pending",
            store.rows.first { it.clientMutationId == "pend-a" }.status)
        assertEquals("injected",
            store.rows.first { it.clientMutationId == "pend-b" }.status)
    }

}
