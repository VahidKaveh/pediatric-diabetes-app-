package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.AlarmSettings
import ir.ckar.diabetesapp.domain.CheckAlarmKind
import ir.ckar.diabetesapp.domain.EntryKind
import ir.ckar.diabetesapp.domain.FatProteinSettings
import ir.ckar.diabetesapp.domain.LogEntry
import ir.ckar.diabetesapp.domain.ManagerSettings
import ir.ckar.diabetesapp.domain.MealKey
import ir.ckar.diabetesapp.domain.SnackContext
import ir.ckar.diabetesapp.domain.checkAlarms
import ir.ckar.diabetesapp.domain.dueAlarms
import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.domain.SyncButtonKind
import ir.ckar.diabetesapp.domain.endpointHostPort
import ir.ckar.diabetesapp.domain.extractHttpStatus
import ir.ckar.diabetesapp.domain.redactSyncErrorText
import ir.ckar.diabetesapp.domain.sanitizedSyncErrorDetails
import ir.ckar.diabetesapp.domain.syncButtonState
import ir.ckar.diabetesapp.domain.upcomingAlarms
import ir.ckar.diabetesapp.platform.WidgetSnapshot
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome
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
 * test65: one switch per alarm/notification type (defaults ON),
 * critical types need the manager PIN to disable, everything else
 * is PIN-free; non-security destinations never route to MANAGER_PIN
 * while critical ones still do. Synthetic data only.
 */
class Test65NotifTogglesPinScopeTest {

    private fun at(w: String) = tehranWallToMs(w)!!

    private fun glucose(
        id: String, w: String, value: Double,
        sick: Boolean = false, ketone: String? = null,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = at(w), glucose = value,
        sickDay = sick, ketoneResult = ketone,
    )

    private fun meal(
        id: String, w: String, status: String = "injected",
        highFat: Boolean = false,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        meal = MealKey.LUNCH, status = status,
        occurredAtMs = at(w), glucose = 180.0, foodUnits = 2.0,
        actualUnits = 4.0, finalUnits = 4.0,
        snackContext = SnackContext(highFatProtein = highFat),
    )

    @Test fun defaultsAllOnAndCodecRoundTrips() {
        val a = AlarmSettings()
        assertTrue(
            a.lateFatProteinEnabled && a.sickRecheckEnabled &&
                a.ketoneRecheckEnabled && a.highRecheckEnabled &&
                a.staleGlucoseEnabled && a.confirmInsulinEnabled &&
                a.familyMessageNotifEnabled &&
                a.appUpdateNotifEnabled &&
                a.titrationNotifEnabled && a.adviceNotifEnabled)
        // Absent keys (old stored settings) read as ON.
        val legacy = settingsFromMap(
            mapOf("alarms" to mapOf("sound" to true)))
        assertTrue(legacy.alarms.ketoneRecheckEnabled)
        assertTrue(legacy.alarms.familyMessageNotifEnabled)
        // Explicit OFF survives the round-trip.
        val off = ManagerSettings(
            alarms = AlarmSettings(
                sickRecheckEnabled = false,
                familyMessageNotifEnabled = false,
                adviceNotifEnabled = false,
            ))
        val back = settingsFromMap(settingsToMap(off, null))
        assertFalse(back.alarms.sickRecheckEnabled)
        assertFalse(back.alarms.familyMessageNotifEnabled)
        assertFalse(back.alarms.adviceNotifEnabled)
        assertTrue(back.alarms.ketoneRecheckEnabled)
    }

    @Test fun sickAndKetoneSwitchesGateIndependently() {
        val entries = listOf(
            glucose("s1", "2027-01-10T10:00", 320.0,
                sick = true, ketone = "small"))
        val now = at("2027-01-10T10:30")
        val all = checkAlarms(now, AlarmSettings(), 120, entries)
        assertTrue(all.any { it.id.contains("sickRecheck:") })
        assertTrue(all.any { it.id.contains("ketoneRecheck:") })
        val noSick = checkAlarms(
            now, AlarmSettings(sickRecheckEnabled = false),
            120, entries)
        assertFalse(noSick.any { it.id.contains("sickRecheck:") })
        assertTrue(noSick.any { it.id.contains("ketoneRecheck:") })
        val noKetone = checkAlarms(
            now, AlarmSettings(ketoneRecheckEnabled = false),
            120, entries)
        assertFalse(noKetone.any { it.id.contains("ketoneRecheck:") })
        assertTrue(noKetone.any { it.id.contains("sickRecheck:") })
    }

    @Test fun highAndLateFatSwitchesGate() {
        val high = listOf(glucose("h1", "2027-01-10T10:00", 320.0))
        val now = at("2027-01-10T10:30")
        assertTrue(checkAlarms(now, AlarmSettings(), 120, high)
            .any { it.kind == CheckAlarmKind.HIGH_RECHECK })
        assertFalse(checkAlarms(
            now, AlarmSettings(highRecheckEnabled = false),
            120, high)
            .any { it.kind == CheckAlarmKind.HIGH_RECHECK })

        val fatty = listOf(meal("m1", "2027-01-10T12:00",
            highFat = true))
        val noon = at("2027-01-10T12:30")
        val fp = FatProteinSettings()
        assertTrue(checkAlarms(
            noon, AlarmSettings(), 120, fatty, fatProtein = fp)
            .any { it.kind == CheckAlarmKind.LATE_FAT_PROTEIN })
        val noLate = checkAlarms(
            noon, AlarmSettings(lateFatProteinEnabled = false),
            120, fatty, fatProtein = fp)
        assertFalse(noLate.any {
            it.kind == CheckAlarmKind.LATE_FAT_PROTEIN })
        // Two-hour check is a separate switch and stays.
        assertTrue(noLate.any {
            it.kind == CheckAlarmKind.TWO_HOUR })
    }

    @Test fun staleAndConfirmSwitchesGate() {
        val old = listOf(glucose("g1", "2027-01-10T08:00", 140.0))
        val afternoon = at("2027-01-10T14:00")
        // Merged groups keep every member id; kind is the leader.
        assertTrue(dueAlarms(afternoon, AlarmSettings(), "11:00",
            120, old).any { it.id.contains("staleGlucose") })
        assertFalse(dueAlarms(
            afternoon, AlarmSettings(staleGlucoseEnabled = false),
            "11:00", 120, old)
            .any { it.id.contains("staleGlucose") })

        val pending = listOf(meal("p1", "2027-01-10T12:00",
            status = "pending"))
        val soon = at("2027-01-10T12:05")
        assertTrue(upcomingAlarms(soon, AlarmSettings(), "11:00",
            120, pending).any { it.kind == "confirmInsulin" })
        assertFalse(upcomingAlarms(
            soon, AlarmSettings(confirmInsulinEnabled = false),
            "11:00", 120, pending)
            .any { it.kind == "confirmInsulin" })
    }

    private class RecordingPlatform : PlatformPort {
        var alarms: List<PlatformAlarm> = emptyList()
        val familyNotices = mutableListOf<String>()
        val titrationNotices = mutableListOf<String>()
        val advices = mutableListOf<String>()
        val updateNotices = mutableListOf<Long>()
        var familyCancels = 0
        var updateCancels = 0
        var adviceCancels = 0
        override fun scheduleAlarms(alarms: List<PlatformAlarm>) {
            this.alarms = alarms
        }
        override fun cancelAlarm(id: String) {}
        override fun updateWidget(snapshot: WidgetSnapshot) {}
        override fun enqueueSyncWork() {}
        override fun notifySync(titleFa: String, bodyFa: String) {}
        override fun notifyTitrationChange(
            changeKey: String, titleFa: String, bodyFa: String,
        ) { titrationNotices += changeKey }
        override fun notifyAdvice(
            titleFa: String, bodyFa: String, destination: String,
            sound: Boolean, vibrate: Boolean,
            bypassSilentDnd: Boolean,
        ) { advices += titleFa }
        override fun notifyFamilyMessage(
            messageId: String, titleFa: String, bodyFa: String,
        ) { familyNotices += messageId }
        override fun cancelAdvice() { adviceCancels++ }
        override fun cancelFamilyMessage(messageId: String) {
            familyCancels++
        }
        override fun notifyAppUpdate(
            versionName: String?, versionCode: Long,
        ) { updateNotices += versionCode }
        override fun cancelAppUpdateNotice() { updateCancels++ }
        override fun legacyWebViewPresent() = false
        override fun legacyTokenPresent() = false
    }

    private fun controller(
        platform: RecordingPlatform = RecordingPlatform(),
    ): AppController {
        var seq = 0
        return AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = IntegrationTest.FakeStore(),
            prefs = IntegrationTest.FakePrefs(),
            secrets = IntegrationTest.FakeSecrets(),
            sync = IntegrationTest.FakeSync(),
            platform = platform,
            clockMs = { at("2027-01-10T11:00") },
            idGen = { "t65-${++seq}" },
        )
    }

    @Test fun nonCriticalTypesDisableWithoutPin() = runBlocking {
        val c = controller()
        c.start(); delay(80)
        val form = c.state.value.alarmTimes.copy(
            fastingEnabled = false, beforeLunchEnabled = false,
            beforeSnackEnabled = false, beforeDinnerEnabled = false,
            bedtimeEnabled = false,
            twoHourAfterMealEnabled = false,
            lateFatProteinEnabled = false,
            sickRecheckEnabled = false,
            highRecheckEnabled = false,
            staleGlucoseEnabled = false,
            confirmInsulinEnabled = false,
            familyMessageNotifEnabled = false,
            appUpdateNotifEnabled = false,
            titrationNotifEnabled = false,
            adviceNotifEnabled = false,
            sound = false, bypassSilentDnd = false,
            routineLearningEnabled = false,
        )
        c.saveAlarmTimes(form); delay(100)
        assertEquals(null, c.state.value.alarmTimes.errorFa)
        val after = c.state.value.alarmTimes
        assertFalse(after.fastingEnabled)
        assertFalse(after.twoHourAfterMealEnabled)
        assertFalse(after.sickRecheckEnabled)
        assertFalse(after.familyMessageNotifEnabled)
        assertFalse(after.adviceNotifEnabled)
        assertFalse(after.routineLearningEnabled)
        // Critical types untouched and still on.
        assertTrue(after.nightEnabled && after.basalEnabled &&
            after.hypoRetestEnabled && after.ketoneRecheckEnabled)
    }

    @Test fun criticalTypesStillNeedPinToDisable() = runBlocking {
        val c = controller()
        c.start(); delay(80)
        val base = c.state.value.alarmTimes
        for (form in listOf(
            base.copy(nightEnabled = false),
            base.copy(basalEnabled = false),
            base.copy(hypoRetestEnabled = false),
            base.copy(ketoneRecheckEnabled = false),
        )) {
            c.saveAlarmTimes(form); delay(80)
            assertTrue(c.state.value.alarmTimes.errorFa != null)
        }
        // Refused forms keep their error; settings never changed.
        c.navigate(Destination.ALARM_TIMES); delay(60)
        val after = c.state.value.alarmTimes
        assertTrue(after.nightEnabled && after.basalEnabled &&
            after.hypoRetestEnabled && after.ketoneRecheckEnabled)
        // With the manager session the same change saves.
        c.unlockManager("123456", "123456"); delay(80)
        c.saveAlarmTimes(
            c.state.value.alarmTimes.copy(
                ketoneRecheckEnabled = false))
        delay(100)
        assertEquals(null, c.state.value.alarmTimes.errorFa)
        assertFalse(c.state.value.alarmTimes.ketoneRecheckEnabled)
    }

    @Test fun pinScopeDestinations() = runBlocking {
        val c = controller()
        c.start(); delay(80)
        // Non-security: never MANAGER_PIN.
        for (dest in listOf(
            Destination.MORE, Destination.EDUCATION,
            Destination.REPORT, Destination.TITRATION,
            Destination.FAMILY_MESSAGES, Destination.ALARM_TIMES,
            Destination.ALARMS_PERMISSIONS, Destination.EMERGENCY,
            Destination.MOTHER_GUIDE, Destination.MANAGER_GUIDE,
            Destination.APPEARANCE, Destination.WIDGET_GUIDE,
            Destination.ANALYSIS, Destination.LOG,
        )) {
            c.navigate(dest); delay(40)
            assertEquals("$dest must open without PIN",
                dest, c.state.value.destination)
        }
        // Security/medical-critical: still MANAGER_PIN.
        for (dest in listOf(
            Destination.MANAGER_MENU, Destination.DOCTOR_ORDER,
            Destination.PAIRING, Destination.BACKUP,
            Destination.EMERGENCY_EDIT,
        )) {
            c.navigate(dest); delay(40)
            assertEquals("$dest must stay behind PIN",
                Destination.MANAGER_PIN,
                c.state.value.destination)
        }
    }

    @Test fun syncButtonEnabledOnlyWhenNotSynced() {
        fun st(
            paired: Boolean = true, syncing: Boolean = false,
            pending: Int = 0, failed: Int = 0,
            error: Boolean = false, lastSync: Long? = 1000L,
        ) = syncButtonState(paired, syncing, pending, failed,
            error, lastSync)
        // Fully synced: disabled.
        assertEquals(SyncButtonKind.SYNCED, st().kind)
        assertFalse(st().enabled)
        // Anything unsynced: enabled.
        assertTrue(st(pending = 2).enabled)
        assertTrue(st(failed = 1).enabled)
        assertTrue(st(error = true).enabled)
        assertTrue(st(lastSync = null).enabled)
        // While syncing: disabled even with a queue.
        assertEquals(SyncButtonKind.SYNCING,
            st(syncing = true, pending = 2).kind)
        assertFalse(st(syncing = true, pending = 2).enabled)
        // Not paired: disabled (pairing stays manager-only).
        assertEquals(SyncButtonKind.NOT_PAIRED,
            st(paired = false, pending = 2).kind)
        assertFalse(st(paired = false, pending = 2).enabled)
    }

    @Test fun syncErrorDetailsAreSanitized() {
        val details = sanitizedSyncErrorDetails(
            timeFa = "۱۰ دی ساعت ۱۱:۰۰",
            endpoint = "https://user:pass@sync.example.com:8443" +
                "/actions?token=abc123",
            errorFa = "خود سرور خطا داد (کد 500)؛ " +
                "token=supersecrettokenvalue123456 " +
                "pin=123456 code=XYZ-999 " +
                "Authorization: Bearer abcdefghijklmnopqrstuvwxyz " +
                "https://sync.example.com/actions?x=1",
            queuePending = 3, queueFailed = 1,
            appVersionCode = 65,
        )
        // Useful technical facts survive.
        assertTrue(details.contains("sync.example.com:8443"))
        assertTrue(details.contains("کد HTTP: 500"))
        assertTrue(details.contains("در صف ارسال: 3"))
        assertTrue(details.contains("نسخه برنامه: 65"))
        // No credential or URL path/query survives.
        for (leak in listOf(
            "supersecrettokenvalue123456", "123456", "XYZ-999",
            "abcdefghijklmnopqrstuvwxyz", "user:pass",
            "/actions", "abc123",
        )) {
            assertFalse("leaked: $leak", details.contains(leak))
        }
        assertEquals("sync.example.com:8443",
            endpointHostPort(
                "https://sync.example.com:8443/actions"))
        assertEquals(null, endpointHostPort(""))
        assertEquals(503, extractHttpStatus("خطا (کد 503)"))
        assertEquals(null, extractHttpStatus("اینترنت قطع است"))
        assertFalse(redactSyncErrorText(
            "managerPin=987654").contains("987654"))
    }

    @Test fun syncNowNeedsNoPin() = runBlocking {
        val c = controller()
        c.start(); delay(80)
        c.navigate(Destination.HOME); delay(40)
        // Unpaired: sync reports local mode, never routes to PIN.
        c.syncNow(); delay(120)
        assertEquals(Destination.HOME, c.state.value.destination)
        assertFalse(c.state.value.home.syncButtonEnabled)
    }
}
