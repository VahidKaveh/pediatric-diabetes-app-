package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.ManagerSettings
import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.EnqueueResult
import ir.ckar.diabetesapp.sync.InMemoryQueueStore
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome
import ir.ckar.diabetesapp.sync.alarmTimesArgs
import ir.ckar.diabetesapp.ui.Destination
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test41/test65: non-manager settings moved out of the PIN area.
 * Family messages, alarm times, alarm permissions, analysis and
 * the read-only guide open without a PIN; doctor order, emergency
 * edit, pairing and backup stay gated; only critical reminders
 * (night, basal, hypo retest, ketone recheck) cannot be turned
 * off on the PIN-free path. Synthetic data only.
 */
class Test41OpenSettingsTest {

    private class FakeSync : SyncPort {
        val reads = mutableListOf<Pair<String, Map<String, Any?>>>()
        val pinWrites = mutableListOf<Pair<String, Map<String, Any?>>>()
        val enqueued = mutableListOf<Pair<String, Map<String, Any?>>>()
        var alarmCasConflictsLeft = 0
        var serverSettings: Map<String, Any?> = emptyMap()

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
            return (args["clientMutationId"] as? String) ?: "q-1"
        }
        override suspend fun flush(
            includeFailed: Boolean,
            excludeActions: Set<String>,
            ): MutationQueue.FlushReport =
            MutationQueue.FlushReport(0, 0, false, null, 0)
        override suspend fun queueCounts() = 0 to 0
        override suspend fun callRead(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome {
            reads += action to args
            return when (action) {
                "updateAlarmTimes" -> if (alarmCasConflictsLeft > 0) {
                    alarmCasConflictsLeft--
                    ActionOutcome.Answered(mapOf(
                        "ok" to false, "casConflict" to true,
                        "message" to "تنظیمات عوض شده است.",
                    ))
                } else ActionOutcome.Answered(mapOf(
                    "ok" to true,
                    "settingsUpdatedAt" to "2027-01-10T01:00:00Z",
                ))
                "sendFamilyMessage" -> ActionOutcome.Answered(mapOf(
                    "ok" to true,
                    "settingsUpdatedAt" to "2027-01-10T01:00:00Z",
                    "familyMessages" to listOf(mapOf<String, Any?>(
                        "id" to args["id"],
                        "targetRole" to args["targetRole"],
                        "bodyFa" to args["bodyFa"],
                        "createdAtMs" to args["createdAtMs"],
                        "readBy" to emptyMap<String, Any?>(),
                        "senderLabelFa" to args["senderLabelFa"],
                        "senderDeviceId" to "dev-1",
                    )),
                ))
                "ackFamilyMessage" -> ActionOutcome.Answered(mapOf(
                    "ok" to true,
                    "settingsUpdatedAt" to "2027-01-10T01:05:00Z",
                    "familyMessages" to emptyList<Any?>(),
                ))
                else -> ActionOutcome.Answered(mapOf(
                    "ok" to true,
                    "entries" to emptyList<Any?>(),
                    "hasMoreEntries" to false,
                    "settings" to serverSettings,
                ))
            }
        }
        override suspend fun callPinWrite(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome {
            pinWrites += action to args
            return ActionOutcome.Answered(mapOf(
                "ok" to true,
                "settingsUpdatedAt" to "2027-01-10T01:00:00Z",
            ))
        }
        override suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) {}
        override suspend fun resolveUpdateIds(
            serverIdsByMutation: Map<String, Any?>,
        versionsByMutation: Map<String, String?>,
        ): Int = 0
    }

    private fun controller(
        sync: FakeSync = FakeSync(),
        paired: Boolean = false,
    ): AppController {
        var seq = 0
        val prefs = IntegrationTest.FakePrefs().apply {
            if (paired) config = SyncConfigState(
                endpoint = "https://example.invalid", deviceId = "dev-1")
        }
        val secrets = IntegrationTest.FakeSecrets().apply {
            if (paired) token = SecretRead.Present("fake-token")
        }
        return AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = IntegrationTest.FakeStore(), prefs = prefs,
            secrets = secrets, sync = sync,
            platform = IntegrationTest.FakePlatform(),
            clockMs = { tehranWallToMs("2027-01-10T11:00")!! },
            idGen = { "t41-${++seq}" },
        )
    }

    @Test fun openDestinationsNeedNoPinAndBackToMore() = runBlocking {
        val c = controller()
        c.start(); delay(80)
        for (dest in listOf(
            Destination.FAMILY_MESSAGES, Destination.ALARM_TIMES,
            Destination.ALARMS_PERMISSIONS, Destination.MANAGER_GUIDE,
            Destination.ANALYSIS, Destination.APPEARANCE,
            Destination.EDUCATION, Destination.REPORT,
            Destination.WIDGET_GUIDE, Destination.MOTHER_GUIDE,
        )) {
            c.navigate(dest); delay(40)
            assertEquals(dest, c.state.value.destination)
            c.back(); delay(40)
            assertEquals(Destination.MORE, c.state.value.destination)
        }
        // External intent (notification tap) also opens without PIN.
        c.navigateExternal(Destination.ALARMS_PERMISSIONS); delay(40)
        assertEquals(
            Destination.ALARMS_PERMISSIONS, c.state.value.destination)
    }

    @Test fun sensitiveDestinationsStillNeedPin() = runBlocking {
        val c = controller()
        c.start(); delay(80)
        for (dest in listOf(
            Destination.MANAGER_MENU, Destination.DOCTOR_ORDER,
            Destination.EMERGENCY_EDIT,
            Destination.PAIRING, Destination.BACKUP,
        )) {
            c.navigate(dest); delay(40)
            assertEquals(
                "$dest must stay behind the PIN",
                Destination.MANAGER_PIN, c.state.value.destination)
        }
        // External intent to a sensitive destination re-gates too.
        c.navigateExternal(Destination.DOCTOR_ORDER); delay(40)
        assertEquals(Destination.MANAGER_PIN, c.state.value.destination)
        // test65: analysis opens externally without a PIN too.
        c.navigateExternal(Destination.ANALYSIS); delay(40)
        assertEquals(Destination.ANALYSIS, c.state.value.destination)
    }

    @Test fun saveAlarmTimesWithoutPinSendsOnlyAlarmFields() = runBlocking {
        val sync = FakeSync()
        val c = controller(sync = sync, paired = true)
        c.start(); delay(80)
        c.navigate(Destination.ALARM_TIMES); delay(40)
        val form = c.state.value.alarmTimes.copy(
            fastingTime = "08:30", bedtimeTime = "22:45",
            repeatMinutesFa = "20",
        )
        c.saveAlarmTimes(form); delay(100)
        assertEquals(null, c.state.value.alarmTimes.errorFa)
        assertTrue(
            c.state.value.alarmTimes.savedFa!!.contains("سرور"))
        assertEquals("08:30", c.state.value.alarmTimes.fastingTime)
        val call = sync.reads.single { it.first == "updateAlarmTimes" }
        assertEquals(
            setOf(
                "alarms", "nightCheckEnabled", "nightCheckTime",
                "remindNight", "bedtimeTime", "routineLearning",
                "expectedSettingsUpdatedAt",
            ),
            call.second.keys,
        )
        assertFalse(call.second.containsKey("pin"))
        assertTrue(sync.pinWrites.isEmpty())
    }

    @Test fun criticalRemindersCannotTurnOffWithoutPin() = runBlocking {
        val sync = FakeSync()
        val c = controller(sync = sync, paired = true)
        c.start(); delay(80)
        val base = c.state.value.alarmTimes
        assertTrue(base.nightEnabled && base.basalEnabled &&
            base.twoHourAfterMealEnabled && base.hypoRetestEnabled)
        /* test65: only critical types refuse PIN-free disabling;
           every other type is covered by the new toggle tests. */
        val attempts = listOf(
            base.copy(nightEnabled = false),
            base.copy(basalEnabled = false),
            base.copy(hypoRetestEnabled = false),
            base.copy(ketoneRecheckEnabled = false),
            base.copy(sound = false, vibrate = false),
            base.copy(nightTime = "21:00"),
            base.copy(repeatMinutesFa = "120"),
            base.copy(fastingTime = "23:00"),
            base.copy(bedtimeTime = "10:00"),
            base.copy(bedtimeTime = "01:59", nightTime = "00:30"),
            base.copy(fastingTime = "04:00", nightTime = "05:00"),
        )
        for (form in attempts) {
            c.saveAlarmTimes(form); delay(80)
            val err = c.state.value.alarmTimes.errorFa
            assertTrue("expected refusal, got saved=" +
                c.state.value.alarmTimes.savedFa, err != null)
        }
        assertTrue(sync.reads.none { it.first == "updateAlarmTimes" })
        // Nothing was turned off locally either.
        val after = c.state.value.alarmTimes
        assertTrue(after.nightEnabled && after.basalEnabled &&
            after.twoHourAfterMealEnabled && after.hypoRetestEnabled)
    }

    @Test fun managerCanStillTurnOffNightCheck() = runBlocking {
        val sync = FakeSync()
        val c = controller(sync = sync, paired = true)
        c.start(); delay(80)
        c.unlockManager("123456", "123456"); delay(80)
        val form = c.state.value.alarmTimes.copy(nightEnabled = false)
        c.saveAlarmTimes(form); delay(100)
        assertEquals(null, c.state.value.alarmTimes.errorFa)
        assertFalse(c.state.value.alarmTimes.nightEnabled)
        // Manager save keeps the PIN updateSettings route.
        assertTrue(sync.pinWrites.any { it.first == "updateSettings" })
        assertTrue(sync.reads.none { it.first == "updateAlarmTimes" })
    }

    @Test fun alarmCasConflictPullsAndRetriesOnce() = runBlocking {
        val sync = FakeSync()
        sync.alarmCasConflictsLeft = 1
        sync.serverSettings = LinkedHashMap(
            settingsToMap(ManagerSettings(), null)).apply {
            put("settingsUpdatedAt", "2027-01-10T00:30:00Z")
        }
        val c = controller(sync = sync, paired = true)
        c.start(); delay(80)
        val form = c.state.value.alarmTimes.copy(fastingTime = "08:15")
        c.saveAlarmTimes(form); delay(150)
        assertEquals(null, c.state.value.alarmTimes.errorFa)
        val calls = sync.reads.filter { it.first == "updateAlarmTimes" }
        assertEquals(2, calls.size)
        assertEquals(
            "2027-01-10T00:30:00Z",
            calls[1].second["expectedSettingsUpdatedAt"])
        assertEquals("08:15", c.state.value.alarmTimes.fastingTime)
    }

    @Test fun sendAndAckFamilyMessageWithoutPin() = runBlocking {
        val sync = FakeSync()
        val c = controller(sync = sync, paired = true)
        c.start(); delay(80)
        c.navigate(Destination.FAMILY_MESSAGES); delay(40)
        c.setFamilyDeviceRole("father"); delay(20)
        c.sendFamilyMessage("mother", "قند را چک کن"); delay(120)
        val send = sync.reads.single { it.first == "sendFamilyMessage" }
        assertFalse(send.second.containsKey("pin"))
        assertTrue(
            c.state.value.familyMessages.savedFa!!.contains("ارسال شد"))
        val msgId = c.state.value.familyMessages.messages.first().id
        // Sender cannot ack its own message as the recipient.
        c.setFamilyDeviceRole("mother"); delay(40)
        assertEquals("father", c.state.value.familyMessages.deviceRoleWire)
        c.ackFamilyMessage(msgId); delay(120)
        assertTrue(sync.reads.none { it.first == "ackFamilyMessage" })
        assertTrue(sync.pinWrites.isEmpty())
        assertTrue(sync.enqueued.none { it.first == "updateSettings" })
    }

    @Test fun doctorOrderEmergencyAndBackupActionsStillNeedPin() =
        runBlocking {
            val sync = FakeSync()
            val c = controller(sync = sync, paired = true)
            c.start(); delay(80)
            c.saveDoctorOrder("9.9", "150", "99", "11:00", "تست")
            delay(60)
            assertEquals(
                Destination.MANAGER_PIN, c.state.value.destination)
            c.saveEmergencyCard("x", "1", "2", "y", "z"); delay(60)
            assertEquals(
                Destination.MANAGER_PIN, c.state.value.destination)
            c.importBackup(); delay(60)
            assertEquals(
                Destination.MANAGER_PIN, c.state.value.destination)
            /* test65: analysis itself is PIN-free, but AI consent
               (data sharing) still gates at the action. */
            c.navigate(Destination.ANALYSIS); delay(40)
            c.requestAnalysis(); delay(80)
            assertEquals(
                Destination.ANALYSIS, c.state.value.destination)
            assertTrue(c.state.value.analysis.resultFa != null)
            c.setAiAnalysisEnabled(true); delay(60)
            assertEquals(
                Destination.MANAGER_PIN, c.state.value.destination)
            assertTrue(sync.pinWrites.isEmpty())
        }

    @Test fun alarmTimesArgsWhitelistDropsDoctorOrder() {
        val full = mapOf<String, Any?>(
            "alarms" to mapOf("sound" to true),
            "nightCheckEnabled" to true,
            "nightCheckTime" to "03:00",
            "remindNight" to true,
            "bedtimeTime" to "22:30",
            "routineLearning" to mapOf("enabled" to true),
            "coefficients" to mapOf("lunch" to 9.9),
            "basalUnits" to 99.0,
            "fixedCoefficient" to 9.9,
            "emergency" to mapOf("doctorPhone" to "0"),
        )
        val args = alarmTimesArgs(full, "stamp")
        assertEquals(
            setOf(
                "alarms", "nightCheckEnabled", "nightCheckTime",
                "remindNight", "bedtimeTime", "routineLearning",
                "expectedSettingsUpdatedAt",
            ),
            args.keys,
        )
    }

    @Test fun queueAcceptsPinFreeFamilyMessageActions() {
        val queue = MutationQueue(InMemoryQueueStore())
        val send = queue.enqueue(
            "sendFamilyMessage",
            mapOf("id" to "m1", "bodyFa" to "سلام",
                "clientMutationId" to "m1"),
        )
        assertTrue(send is EnqueueResult.Queued)
        val ack = queue.enqueue(
            "ackFamilyMessage",
            mapOf("id" to "m1", "role" to "mother",
                "clientMutationId" to "ack-m1-mother"),
        )
        assertTrue(ack is EnqueueResult.Queued)
    }
}
