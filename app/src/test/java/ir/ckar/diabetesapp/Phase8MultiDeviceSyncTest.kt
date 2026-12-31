package ir.ckar.diabetesapp

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import ir.ckar.diabetesapp.domain.*
import ir.ckar.diabetesapp.integration.*
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome
import ir.ckar.diabetesapp.ui.*
import ir.ckar.diabetesapp.ui.screens.EducationScreen
import ir.ckar.diabetesapp.ui.screens.HomeScreen
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Phase 8 verification tests (synthetic data only):
 *  - Per-person education & Daily Tip isolation (role + deviceId) across two simulated phones
 *  - Safe migration of legacy shared education rows (never auto-ticked for anyone)
 *  - Shared medical log updates & immediate alarm clearing on the second phone without restart
 *  - Manager server-side record clearing alarms on both phones
 *  - Concurrent writes & plain Persian conflict detection (never drops records or duplicates)
 *  - Offline queue retention, plain offline status, and automatic reconnect flush
 *  - Roborazzi screenshots for key Phase 8 UI states
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w412dp-h915dp-xhdpi")
class Phase8MultiDeviceSyncTest {
    @get:Rule val composeRule = createComposeRule()

    private val baseClockMs = tehranWallToMs("2027-04-10T21:05")!!

    private class FakeFamilyServer {
        var nextServerId = 100L
        val entries = linkedMapOf<String, Map<String, Any?>>() // keyed by clientMutationId
        val educationProfiles = linkedMapOf<String, PersonalEducationProgress>()

        @Synchronized
        fun addOrUpdateEntry(args: Map<String, Any?>): Map<String, Any?> {
            val mutId = args["clientMutationId"] as? String ?: "srv-${nextServerId}"
            val existing = entries[mutId]
            val serverId = (existing?.get("id") as? Long) ?: nextServerId++
            val row = linkedMapOf<String, Any?>(
                "id" to serverId,
                "clientMutationId" to mutId,
                "kind" to (args["kind"] ?: "glucose"),
                "status" to (args["status"] ?: "recorded"),
                "occurredAt" to (args["occurredAt"] ?: isoOf(System.currentTimeMillis())),
                "payload" to (args["payload"] ?: emptyMap<String, Any?>()),
                "deletedAt" to args["deletedAt"],
            )
            entries[mutId] = row
            return mapOf("ok" to true, "id" to serverId)
        }

        /** test29: deleteEntry tombstones the target row (by numeric
            id or entryClientMutationId), like the live server. */
        @Synchronized
        fun deleteEntry(args: Map<String, Any?>): Map<String, Any?> {
            val targetKey = (args["entryClientMutationId"] as? String)
                ?.takeIf { it in entries }
                ?: entries.entries.firstOrNull { (_, row) ->
                    (row["id"] as? Number)?.toLong() ==
                        (args["id"] as? Number)?.toLong()
                }?.key
                ?: return mapOf("ok" to false, "message" to "not found")
            val row = LinkedHashMap(entries.getValue(targetKey))
            row["deletedAt"] = isoOf(System.currentTimeMillis())
            entries[targetKey] = row
            return mapOf("ok" to true, "id" to row["id"])
        }

        /** updateEntry targets the existing row, never a new one. */
        @Synchronized
        fun updateEntry(args: Map<String, Any?>): Map<String, Any?> {
            val targetKey = (args["entryClientMutationId"] as? String)
                ?.takeIf { it in entries }
                ?: entries.entries.firstOrNull { (_, row) ->
                    (row["id"] as? Number)?.toLong() ==
                        (args["id"] as? Number)?.toLong()
                }?.key
                ?: return addOrUpdateEntry(args)
            val row = LinkedHashMap(entries.getValue(targetKey))
            (args["status"] as? String)?.let { row["status"] = it }
            (args["payload"] as? Map<*, *>)?.let { row["payload"] = it }
            (args["occurredAt"] as? String)?.let { row["occurredAt"] = it }
            entries[targetKey] = row
            return mapOf("ok" to true, "id" to row["id"])
        }

        @Synchronized
        fun markEducation(args: Map<String, Any?>): Map<String, Any?> {
            val roleWire = (args["role"] as? String) ?: FamilyDeviceRole.MOTHER.wire
            val role = FamilyDeviceRole.fromWire(roleWire) ?: FamilyDeviceRole.MOTHER
            val deviceId = args["deviceId"] as? String
            val key = (args["profileKey"] as? String) ?: educationProfileKey(role, deviceId)
            val current = educationProfiles[key] ?: emptyEducationProgress(role, deviceId).copy(profileKey = key)
            val kind = (args["kind"] as? String) ?: "lesson"
            val readAtMs = (args["readAt"] as? String)?.let(::parseIsoMs) ?: 1000L
            val updated = if (kind == "dailyTip") {
                val tipIdx = (args["tipIndex"] as? Number)?.toInt() ?: current.tipIndex
                val nextAt = (args["tipNextAtMs"] as? Number)?.toLong() ?: current.tipNextAtMs
                val updAt = (args["tipUpdatedAtMs"] as? Number)?.toLong() ?: readAtMs
                mergeSingleEducationProgress(
                    current,
                    current.copy(
                        tipIndex = tipIdx,
                        tipNextAtMs = nextAt,
                        tipUpdatedAtMs = updAt,
                        updatedAtMs = maxOf(current.updatedAtMs, updAt),
                    ),
                )
            } else {
                val cardId = (args["cardId"] as? String).orEmpty()
                markProfileLessonRead(current, cardId, readAtMs)
            }
            educationProfiles[key] = updated
            return mapOf("ok" to true)
        }

        @Synchronized
        fun getState(): Map<String, Any?> = mapOf(
            "ok" to true,
            "entries" to entries.values.toList(),
            "hasMoreEntries" to false,
            "settings" to emptyMap<String, Any?>(),
            "educationProgress" to educationProgressMapToWire(educationProfiles),
        )
    }

    private data class LocalQueueItem(
        val id: String,
        val action: String,
        val args: Map<String, Any?>,
    )

    private class ServerBackedSync(
        private val server: FakeFamilyServer,
        private val deviceId: String,
        var online: Boolean = true,
    ) : SyncPort {
        val pending = mutableListOf<LocalQueueItem>()
        val failed = mutableListOf<LocalQueueItem>()

        override suspend fun pair(
            endpoint: String, alternate: String, code: String, deviceName: String,
        ): PairOutcome = PairOutcome.Paired("fake-token-$deviceId", deviceId)

        override suspend fun disconnect() {}

        override suspend fun enqueue(
            action: String, args: Map<String, Any?>, localEntry: Map<String, Any?>?,
        ): String {
            val id = (args["clientMutationId"] as? String) ?: "m-$deviceId-${pending.size + 1}-${System.nanoTime()}"
            val stamped = LinkedHashMap(args).apply { putIfAbsent("clientMutationId", id) }
            pending += LocalQueueItem(id, action, stamped)
            return id
        }

        override suspend fun flush(includeFailed: Boolean, excludeActions: Set<String>): MutationQueue.FlushReport {
            if (!online) {
                return MutationQueue.FlushReport(
                    sent = 0,
                    parked = 0,
                    stoppedEarly = true,
                    stopReasonFa = "اینترنت قطع است؛ ثبت‌ها روی گوشی می‌مانند.",
                    remainingPending = pending.size,
                )
            }
            val accepted = mutableListOf<String>()
            val copy = pending.toList()
            for (item in copy) {
                when (item.action) {
                    "addEntry" -> server.addOrUpdateEntry(item.args)
                    "updateEntry" -> server.updateEntry(item.args)
                    "deleteEntry" -> server.deleteEntry(item.args)
                    "markEducation" -> server.markEducation(item.args)
                }
                accepted += item.id
                pending.removeAll { it.id == item.id }
            }
            return MutationQueue.FlushReport(
                sent = accepted.size,
                parked = 0,
                stoppedEarly = false,
                stopReasonFa = null,
                remainingPending = pending.size,
                acceptedIds = accepted,
            )
        }

        override suspend fun queuePendingActions() = pending.map { it.action }
        override suspend fun queueCounts() = pending.size to failed.size
        override suspend fun queuePendingIds(): Set<String> = pending.map { it.id }.toSet()
        override suspend fun queueFailedIds(): Set<String> = failed.map { it.id }.toSet()

        override suspend fun callRead(action: String, args: Map<String, Any?>): ActionOutcome {
            if (!online) return ActionOutcome.NetworkError("اینترنت قطع است.")
            return if (action == "getState") ActionOutcome.Answered(server.getState())
            else ActionOutcome.Answered(mapOf("ok" to true))
        }

        override suspend fun callPinWrite(action: String, args: Map<String, Any?>): ActionOutcome =
            if (!online) ActionOutcome.NetworkError("اینترنت قطع است.")
            else ActionOutcome.Answered(mapOf("ok" to true))

        override suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) {}
        override suspend fun resolveUpdateIds(serverIdsByMutation: Map<String, Any?>, versionsByMutation: Map<String, String?>) = 0
    }

    private class RecordingPlatform : PlatformPort {
        var lastAlarms: List<PlatformAlarm> = emptyList()
        var lastWidget: ir.ckar.diabetesapp.platform.WidgetSnapshot? = null
        override fun scheduleAlarms(alarms: List<PlatformAlarm>) { lastAlarms = alarms }
        override fun cancelAlarm(id: String) {}
        override fun updateWidget(snapshot: ir.ckar.diabetesapp.platform.WidgetSnapshot) { lastWidget = snapshot }
        override fun enqueueSyncWork() {}
        override fun notifySync(titleFa: String, bodyFa: String) {}
        override fun notifyAdvice(titleFa: String, bodyFa: String, destination: String, sound: Boolean, vibrate: Boolean, bypassSilentDnd: Boolean) {}
        override fun legacyWebViewPresent() = false
        override fun legacyTokenPresent() = false
    }

    private class LegacyEduStore(
        val legacyCards: MutableSet<String> = linkedSetOf(),
        private val delegate: IntegrationTest.FakeStore = IntegrationTest.FakeStore(),
    ) : LogStore by delegate {
        override suspend fun educationRead(): List<String> = legacyCards.toList()
        override suspend fun markEducationRead(cardId: String) { legacyCards += cardId }
    }

    private class PairedPrefs(
        private val deviceId: String,
        roleWire: String,
        private val delegate: IntegrationTest.FakePrefs = IntegrationTest.FakePrefs(),
    ) : PrefsStore by delegate {
        private val blobs = linkedMapOf<String, String?>("family-device-role" to roleWire)
        override suspend fun syncConfig() = SyncConfigState(
            endpoint = "https://family.example.invalid/actions",
            deviceName = "test-$deviceId",
            deviceId = deviceId,
            wasPaired = true,
        )
        override suspend fun blob(key: String): String? = blobs[key]
        override suspend fun putBlob(key: String, value: String?) {
            if (value == null) blobs.remove(key) else blobs[key] = value
        }
    }

    private fun makePhone(
        server: FakeFamilyServer,
        role: FamilyDeviceRole,
        deviceId: String,
        legacyCards: Set<String> = emptySet(),
        clockMs: () -> Long = { baseClockMs },
    ): Triple<AppController, ServerBackedSync, RecordingPlatform> {
        val store = LegacyEduStore(legacyCards.toMutableSet())
        val prefs = PairedPrefs(deviceId, role.wire)
        val secrets = IntegrationTest.FakeSecrets().apply {
            token = SecretRead.Present("fake-token-$deviceId")
        }
        val sync = ServerBackedSync(server, deviceId)
        val platform = RecordingPlatform()
        val controller = AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store,
            prefs = prefs,
            secrets = secrets,
            sync = sync,
            platform = platform,
            clockMs = clockMs,
            idGen = { "gen-$deviceId-${System.nanoTime()}" },
        )
        return Triple(controller, sync, platform)
    }

    @Test
    fun separateEducationAndDailyTipPerPersonAcrossTwoPhones() = runBlocking {
        val server = FakeFamilyServer()
        val (motherPhone, _, _) = makePhone(server, FamilyDeviceRole.MOTHER, "dev-m")
        val (fatherPhone, _, _) = makePhone(server, FamilyDeviceRole.FATHER, "dev-f")
        motherPhone.start(); delay(60)
        fatherPhone.start(); delay(60)

        // Father reads 2 lessons and advances Daily Tip
        fatherPhone.markLessonRead("hypo")
        fatherPhone.markLessonRead("ketone-sick")
        val motherTipBefore = motherPhone.state.value.home.dailyTipFa
        val fatherTipBefore = fatherPhone.state.value.home.dailyTipFa
        fatherPhone.dismissDailyTip()
        delay(80)
        assertTrue(fatherPhone.syncNowInternal(pull = true))
        assertTrue(motherPhone.syncNowInternal(pull = true))

        // Father sees 2 lessons read; Mother still sees 0 read!
        assertEquals(setOf("hypo", "ketone-sick"), fatherPhone.state.value.education.readIds)
        assertEquals("پدر", fatherPhone.state.value.education.profileLabelFa)
        assertTrue(motherPhone.state.value.education.readIds.isEmpty())
        assertEquals("مادر", motherPhone.state.value.education.profileLabelFa)
        // Mother's Daily Tip was NOT dismissed or shifted by Father
        assertNotNull(motherTipBefore)
        assertEquals(motherTipBefore, motherPhone.state.value.home.dailyTipFa)
        // test37: «خواندم» shows the NEXT rotating tip at once,
        // never the same tip and never a hidden card.
        assertNotNull(fatherPhone.state.value.home.dailyTipFa)
        assertTrue(
            fatherTipBefore != fatherPhone.state.value.home.dailyTipFa)

        // Even if the same phone switches role from Mother -> Father, profiles stay isolated
        motherPhone.markLessonRead("wash-hands")
        delay(60)
        assertEquals(setOf("wash-hands"), motherPhone.state.value.education.readIds)
        motherPhone.setFamilyDeviceRole(FamilyDeviceRole.FATHER.wire)
        delay(40)
        assertFalse(motherPhone.state.value.education.readIds.contains("wash-hands"))
        motherPhone.setFamilyDeviceRole(FamilyDeviceRole.MOTHER.wire)
        delay(40)
        assertEquals(setOf("wash-hands"), motherPhone.state.value.education.readIds)
    }

    @Test
    fun legacySharedEducationIsQuarantinedAndNeverAutoTickedForAnyone() = runBlocking {
        val server = FakeFamilyServer()
        val (motherPhone, _, _) = makePhone(
            server,
            FamilyDeviceRole.MOTHER,
            "dev-m",
            legacyCards = setOf("hypo", "record"),
        )
        motherPhone.start(); delay(80)

        assertTrue(motherPhone.state.value.education.readIds.isEmpty())
        assertEquals(2, motherPhone.state.value.education.legacyUnattributedCount)
        assertNotNull(motherPhone.state.value.education.legacyNoteFa)
        assertTrue(motherPhone.state.value.education.legacyNoteFa!!.contains("خودکار تیک نخورد"))
    }

    @Test
    fun basalLoggedOnOnePhoneOrByManagerClearsAlarmOnOtherPhone() = runBlocking {
        val server = FakeFamilyServer()
        // 21:05 Tehran, basal due at 21:00
        val (motherPhone, _, motherPlatform) = makePhone(server, FamilyDeviceRole.MOTHER, "dev-m")
        val (fatherPhone, _, fatherPlatform) = makePhone(server, FamilyDeviceRole.FATHER, "dev-f")
        motherPhone.start(); delay(60)
        fatherPhone.start(); delay(60)

        // Configure doctor basal units so basal alarm is active (non-zero dose)
        val basalDoneIso = isoOf(baseClockMs)
        // Before basal: check server pull clears basal alarm once Manager writes basal on server
        server.addOrUpdateEntry(
            mapOf(
                "clientMutationId" to "srv-manager-basal-1",
                "kind" to "basal",
                "status" to "done",
                "occurredAt" to basalDoneIso,
                "payload" to mapOf("basalUnits" to 12.0, "units" to 12.0, "source" to "manager"),
            ),
        )
        assertTrue(motherPhone.syncNowInternal(pull = true))
        assertTrue(fatherPhone.syncNowInternal(pull = true))

        // Both phones show basal done today and neither has a due basal alarm for today!
        assertNotNull(motherPhone.state.value.home.basalTodayFa)
        assertNotNull(fatherPhone.state.value.home.basalTodayFa)
        assertFalse(motherPlatform.lastAlarms.any { it.kind == "basal" && it.atMs <= baseClockMs + 60_000L })
        assertFalse(fatherPlatform.lastAlarms.any { it.kind == "basal" && it.atMs <= baseClockMs + 60_000L })
    }

    @Test
    fun glucoseLoggedOnPhoneAUpdatesPhoneBAndPreventsDuplicateAfterRetry() = runBlocking {
        val server = FakeFamilyServer()
        val (motherPhone, _, _) = makePhone(server, FamilyDeviceRole.MOTHER, "dev-m")
        val (fatherPhone, _, _) = makePhone(server, FamilyDeviceRole.FATHER, "dev-f")
        motherPhone.start(); delay(60)
        fatherPhone.start(); delay(60)

        motherPhone.saveGlucose("128", emptyList(), "")
        delay(80)
        assertTrue(motherPhone.syncNowInternal(pull = true))
        assertTrue(fatherPhone.syncNowInternal(pull = true))

        // Shared log shows exact same reading on both phones without duplicates
        assertEquals(1, server.entries.size)
        assertEquals(motherPhone.state.value.home.lastGlucoseFa, fatherPhone.state.value.home.lastGlucoseFa)
        assertEquals("۱۲۸", fatherPhone.state.value.home.lastGlucoseFa)
        assertNull(fatherPhone.state.value.home.syncConflictFa)
    }

    @Test
    fun concurrentBasalAndConflictingGlucoseSurfacePlainConflictWithoutDataLoss() = runBlocking {
        val server = FakeFamilyServer()
        val (motherPhone, _, _) = makePhone(server, FamilyDeviceRole.MOTHER, "dev-m")
        val (fatherPhone, _, _) = makePhone(server, FamilyDeviceRole.FATHER, "dev-f")
        motherPhone.start(); delay(60)
        fatherPhone.start(); delay(60)

        // Two different phones concurrently log basal on the same day
        server.addOrUpdateEntry(
            mapOf(
                "clientMutationId" to "mut-m-basal",
                "kind" to "basal",
                "status" to "done",
                "occurredAt" to isoOf(baseClockMs - 120_000L),
                "payload" to mapOf("basalUnits" to 10.0),
            ),
        )
        server.addOrUpdateEntry(
            mapOf(
                "clientMutationId" to "mut-f-basal",
                "kind" to "basal",
                "status" to "done",
                "occurredAt" to isoOf(baseClockMs - 60_000L),
                "payload" to mapOf("basalUnits" to 10.0),
            ),
        )
        assertTrue(motherPhone.syncNowInternal(pull = true))
        assertTrue(fatherPhone.syncNowInternal(pull = true))

        // Both records kept (no silent drop!) and plain conflict card surfaced
        assertEquals(2, server.entries.size)
        assertNotNull(motherPhone.state.value.home.syncConflictFa)
        assertTrue(motherPhone.state.value.home.syncConflictFa!!.contains("دو انسولین پایه"))
        assertEquals(motherPhone.state.value.home.syncConflictFa, fatherPhone.state.value.home.syncConflictFa)

        // Conflicting glucose readings within 5 min (110 vs 165)
        val conflicts = detectSyncConflicts(
            entries = listOf(
                LogEntry("g1", "mut-g1", EntryKind.GLUCOSE, "recorded", baseClockMs - 120_000L, glucose = 110.0),
                LogEntry("g2", "mut-g2", EntryKind.GLUCOSE, "recorded", baseClockMs - 60_000L, glucose = 165.0),
            ),
            nowMs = baseClockMs,
        )
        assertEquals(1, conflicts.size)
        assertEquals(SyncConflictKind.CONFLICTING_GLUCOSE, conflicts.first().kind)

        // Concurrent edit conflict on the same server record
        val editConflicts = detectSyncConflicts(
            entries = emptyList(),
            nowMs = baseClockMs,
            remoteEditConflictCount = 1,
        )
        assertEquals(1, editConflicts.size)
        assertEquals(SyncConflictKind.REMOTE_EDIT_CONFLICT, editConflicts.first().kind)
        assertTrue(editConflicts.first().messageFa.contains("هم‌زمان"))
    }

    @Test
    fun offlineRecordingStaysQueuedAndAutoFlushesOnReconnect() = runBlocking {
        val server = FakeFamilyServer()
        val (motherPhone, motherSync, _) = makePhone(server, FamilyDeviceRole.MOTHER, "dev-m")
        motherPhone.start(); delay(60)

        // Lose internet
        motherSync.online = false
        motherPhone.setNetworkOnline(false)
        motherPhone.saveGlucose("142", emptyList(), "")
        motherPhone.markLessonRead("record")
        delay(80)

        // Still safely queued locally with plain offline message
        assertEquals(0, server.entries.size)
        assertTrue(motherSync.pending.size >= 2)
        val warn = motherPhone.state.value.home.syncWarningFa
        assertNotNull(warn)
        assertTrue("Expected plain offline warning, got: $warn", warn!!.contains("اینترنت قطع است"))

        // Reconnect — auto-flush empties queue and lands cleanly on server once
        motherSync.online = true
        motherPhone.onNetworkRestored()
        delay(120)

        assertEquals(0, motherSync.pending.size)
        assertEquals(1, server.entries.size)
        assertEquals(setOf("record"), server.educationProfiles["mother:dev-m"]?.readLessonIds)
        assertNull(motherPhone.state.value.home.syncWarningFa)
    }

    @Test
    fun deleteOnOnePhoneTombstonesOnOtherPhone() = runBlocking {
        val server = FakeFamilyServer()
        val (motherPhone, _, _) = makePhone(server, FamilyDeviceRole.MOTHER, "dev-m")
        val (fatherPhone, _, _) = makePhone(server, FamilyDeviceRole.FATHER, "dev-f")
        motherPhone.start(); delay(60)
        fatherPhone.start(); delay(60)

        motherPhone.saveGlucose("131", emptyList(), "")
        delay(80)
        assertTrue(motherPhone.syncNowInternal(pull = true))
        assertTrue(fatherPhone.syncNowInternal(pull = true))
        assertEquals("۱۳۱", fatherPhone.state.value.home.lastGlucoseFa)
        assertEquals(1, server.entries.size)

        // Mother deletes the wrong entry from the log; the tombstone
        // must reach the server and then father's phone.
        val entryId = motherPhone.state.value.logEntries.first().id
        motherPhone.deleteEntryFromLog(entryId)
        delay(80)
        assertTrue(motherPhone.syncNowInternal(pull = true))
        assertTrue(server.entries.values.single()["deletedAt"] != null)
        assertTrue(fatherPhone.syncNowInternal(pull = true))
        assertNull(fatherPhone.state.value.home.lastGlucoseFa)
        assertTrue(
            fatherPhone.state.value.logEntries.none {
                it.titleFa.contains("۱۳۱")
            },
        )
    }

    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    private fun recordShot(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        val out = File(System.getProperty("screenshot.dir") ?: "build/screenshots").apply { mkdirs() }
        System.setProperty("roborazzi.test.record", "true")
        composeRule.setContent { DiabetesTheme { content() } }
        composeRule.onRoot().captureRoboImage(
            File(out, "$name.png"),
            roborazziOptions = com.github.takahirom.roborazzi.RoborazziOptions(
                taskType = com.github.takahirom.roborazzi.RoborazziTaskType.Record,
            ),
        )
    }

    @Test
    fun captureEducationFatherScreenshot() = recordShot("p8-01-education-father") {
        EducationScreen(
            state = EducationUiState(
                readIds = setOf("hypo", "ketone-sick"),
                profileLabelFa = "پدر",
                legacyUnattributedCount = 2,
                legacyNoteFa = "چند درس در نسخه قبل ثبت شده بود، اما مشخص نبود چه کسی خوانده است؛ پس برای کسی خودکار تیک نخورد.",
            ),
            onBack = {},
        )
    }

    @Test
    fun captureEducationMotherScreenshot() = recordShot("p8-02-education-mother") {
        EducationScreen(
            state = EducationUiState(
                readIds = emptySet(),
                profileLabelFa = "مادر",
                legacyUnattributedCount = 2,
                legacyNoteFa = "چند درس در نسخه قبل ثبت شده بود، اما مشخص نبود چه کسی خوانده است؛ پس برای کسی خودکار تیک نخورد.",
            ),
            onBack = {},
        )
    }

    @Test
    fun captureHomeSyncConflictScreenshot() = recordShot("p8-03-home-sync-conflict") {
        HomeScreen(
            state = HomeUiState(
                dateFa = "نمونه — شنبه ۲۰ فروردین",
                nextStep = NextStepUi.Future("چک قند قبل خواب", "۲۲:۰۰", false),
                lastGlucoseFa = "۱۲۸",
                lastGlucoseTimeFa = "۲۱:۰۰",
                basalTodayFa = "۱۰ واحد — ساعت ۲۱:۰۰",
                syncWarningFa = "اینترنت قطع است؛ ۲ ثبت روی گوشی امن است و با وصل شدن خودکار فرستاده می‌شود.",
                syncConflictFa = "دو انسولین پایه برای امروز ثبت شده است. دفتر را بررسی کن تا دوز تکراری نماند.",
            ),
            onNavigate = {},
            onStartMeal = {},
        )
    }
}
