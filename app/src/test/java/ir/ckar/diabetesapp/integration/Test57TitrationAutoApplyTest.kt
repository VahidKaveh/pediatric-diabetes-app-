package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.DoctorTitrationSettings
import ir.ckar.diabetesapp.domain.EntryKind
import ir.ckar.diabetesapp.domain.LogEntry
import ir.ckar.diabetesapp.domain.MealKey
import ir.ckar.diabetesapp.domain.TitrationApplied
import ir.ckar.diabetesapp.domain.TitrationKind
import ir.ckar.diabetesapp.domain.TitrationProposal
import ir.ckar.diabetesapp.domain.autoApplyTitrationProposals
import ir.ckar.diabetesapp.domain.coefficientWatch
import ir.ckar.diabetesapp.domain.simplifyMotherTitrationFa
import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.domain.titrationEvidenceForKey
import ir.ckar.diabetesapp.domain.titrationExplanation
import ir.ckar.diabetesapp.domain.titrationNotificationFa
import ir.ckar.diabetesapp.domain.titrationProposals
import ir.ckar.diabetesapp.domain.DoseSettings
import ir.ckar.diabetesapp.platform.WidgetSnapshot
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test57: deterministic doctor rules apply automatically (server
 * applyDoctorTitration, no PIN, no offline queue, once per key
 * per session), every phone is notified once per applied key,
 * the home card states exact values, and the explanation page
 * shows insulin type, X→Y, since when, reason and the exact
 * readings/dates in plain words. Synthetic data only.
 */
class Test57TitrationAutoApplyTest {

    private fun t(wall: String) = tehranWallToMs(wall)!!

    /* ---------- fakes ---------- */

    private class FakeSync57(
        var applyOutcome: (Map<String, Any?>) -> ActionOutcome?,
    ) : SyncPort {
        val applyCalls = mutableListOf<Map<String, Any?>>()
        override suspend fun pair(
            endpoint: String, alternate: String, code: String,
            deviceName: String,
        ): PairOutcome = PairOutcome.Paired("tok", "dev")
        override suspend fun disconnect() {}
        override suspend fun enqueue(
            action: String, args: Map<String, Any?>,
            localEntry: Map<String, Any?>?,
        ): String? = "mut-1"
        override suspend fun flush(
            includeFailed: Boolean, excludeActions: Set<String>,
        ) = MutationQueue.FlushReport(0, 0, false, null, 0)
        override suspend fun queueCounts() = 0 to 0
        override suspend fun callRead(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome? = when (action) {
            "applyDoctorTitration" -> {
                applyCalls += args
                applyOutcome(args)
            }
            else -> ActionOutcome.Answered(
                mapOf("ok" to true, "entries" to emptyList<Any?>()),
            )
        }
        override suspend fun callPinWrite(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome? = ActionOutcome.Answered(
            mapOf("ok" to true),
        )
        override suspend fun saveSyncStatus(
            atMs: Long?, errorFa: String?,
        ) {}
        override suspend fun resolveUpdateIds(
            serverIdsByMutation: Map<String, Any?>,
            versionsByMutation: Map<String, String?>,
        ): Int = 0
    }

    private class FakePlatform57 : PlatformPort {
        val titrationNotices =
            mutableListOf<Triple<String, String, String>>()
        override fun scheduleAlarms(alarms: List<PlatformAlarm>) {}
        override fun cancelAlarm(id: String) {}
        override fun updateWidget(snapshot: WidgetSnapshot) {}
        override fun enqueueSyncWork() {}
        override fun notifySync(titleFa: String, bodyFa: String) {}
        override fun notifyTitrationChange(
            changeKey: String, titleFa: String, bodyFa: String,
        ) {
            titrationNotices += Triple(changeKey, titleFa, bodyFa)
        }
        override fun legacyWebViewPresent() = false
        override fun legacyTokenPresent() = false
    }

    private fun controller(
        store: IntegrationTest.FakeStore,
        prefs: IntegrationTest.FakePrefs,
        sync: FakeSync57,
        platform: FakePlatform57,
        clockWall: String,
        paired: Boolean,
    ): AppController {
        if (paired) {
            prefs.config = SyncConfigState(
                endpoint = "https://example.invalid/actions",
                migrationDone = true,
            )
        }
        val secrets = IntegrationTest.FakeSecrets().apply {
            if (paired) token = SecretRead.Present("tok")
        }
        var seq = 0
        return AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = prefs, secrets = secrets,
            sync = sync, platform = platform,
            clockMs = { t(clockWall) },
            idGen = { "t57-${++seq}" },
        )
    }

    private fun glucoseRow(
        id: String, wall: String, value: Double, label: String,
    ) = StoredEntry(
        clientMutationId = id, kind = "glucose", status = "done",
        serverId = id.hashCode().toLong().let { if (it < 0) -it else it },
        syncState = "SYNCED",
        occurredAtIso = "2027-01-01T00:00:00Z",
        occurredAtMs = t(wall),
        payload = mapOf("glucose" to value, "label" to label),
    )

    private fun seedSettings(
        store: IntegrationTest.FakeStore,
        basal: Double = 22.0,
        coefficient: Double = 2.0,
        lastApplied: Map<String, Any?>? = null,
        appliedKeys: List<String> = emptyList(),
    ) {
        store.settingsMap = mapOf(
            "fixedCoefficient" to coefficient,
            "basalUnits" to basal,
            "doctorTitration" to mapOf<String, Any?>(
                "enabled" to true,
                "targetLow" to 80.0,
                "targetHigh" to 150.0,
                "coefficientSteps" to listOf(1.5, 1.7, 2.0, 2.2, 2.5),
                "basalStepUnits" to 1.0,
                "appliedKeys" to appliedKeys,
                "orderVersion" to "2026-12-27",
                "lastApplied" to lastApplied,
            ),
        )
        store.settingsAt = "2027-01-01T00:00:00Z"
    }

    /* ---------- controller: basal up auto-applies ---------- */

    @Test fun basalUpAutoAppliesOnceAndNotifies() = runBlocking {
        val store = IntegrationTest.FakeStore()
        seedSettings(store)
        store.rows += glucoseRow(
            "f1", "2027-01-09T09:00", 194.0, "ناشتا / قبل صبحانه",
        )
        store.rows += glucoseRow(
            "f2", "2027-01-10T09:00", 201.0, "ناشتا / قبل صبحانه",
        )
        val key = "basal-up:2027-01-10:f1:f2"
        val sync = FakeSync57 {
            ActionOutcome.Answered(mapOf(
                "ok" to true,
                "doctorTitration" to mapOf(
                    "appliedKeys" to listOf(key),
                    "lastApplied" to mapOf<String, Any?>(
                        "key" to key, "kind" to "BASAL_UP",
                        "from" to 22.0, "to" to 23.0,
                        "atMs" to t("2027-01-10T10:00"),
                        "reasonFa" to "دلیل سرور",
                    ),
                ),
            ))
        }
        val platform = FakePlatform57()
        val c = controller(
            store, IntegrationTest.FakePrefs(), sync, platform,
            "2027-01-10T10:00", paired = true,
        )
        c.start(); delay(120)
        assertEquals(1, sync.applyCalls.size)
        val args = sync.applyCalls.single()
        assertEquals("BASAL_UP", args["kind"])
        assertEquals(key, args["key"])
        assertEquals(22.0, args["fromValue"])
        assertEquals(23.0, args["toValue"])
        assertFalse(args.keys.any { it.contains("pin", true) })

        assertEquals(1, platform.titrationNotices.size)
        val notice = platform.titrationNotices.single()
        assertEquals(key, notice.first)
        assertTrue(notice.second.contains("طولانی‌اثر"))
        assertTrue(notice.third.contains("از ۲۲ به ۲۳ واحد"))
        assertTrue(notice.third.contains("روی این خبر بزن"))

        val home = c.state.value.home
        assertFalse(home.titrationNeedsManager)
        assertTrue(
            home.titrationSummaryFa!!.contains("از ۲۲ به ۲۳ واحد"),
        )
        val item = c.state.value.titrationChange.items.single()
        assertTrue(item.insulinFa.contains("طولانی‌اثر"))
        assertTrue(item.fromToFa.contains("۲۲"))
        assertTrue(item.fromToFa.contains("۲۳"))
        assertTrue(item.sinceFa.contains("ساعت"))
        assertEquals(2, item.evidenceLinesFa.size)
        assertTrue(item.evidenceLinesFa[0].contains("۱۹۴"))
        assertTrue(item.evidenceLinesFa[1].contains("۲۰۱"))
        assertFalse(item.reasonFa.contains("ضریب"))

        // Refreshing never re-applies or re-notifies the same key.
        c.refreshAll(); delay(60)
        c.refreshAll(); delay(60)
        assertEquals(1, sync.applyCalls.size)
        assertEquals(1, platform.titrationNotices.size)
    }

    @Test fun networkFailureDoesNotLoop() = runBlocking {
        val store = IntegrationTest.FakeStore()
        seedSettings(store)
        store.rows += glucoseRow(
            "f1", "2027-01-09T09:00", 194.0, "ناشتا / قبل صبحانه",
        )
        store.rows += glucoseRow(
            "f2", "2027-01-10T09:00", 201.0, "ناشتا / قبل صبحانه",
        )
        val sync = FakeSync57 {
            ActionOutcome.NetworkError("سرور جواب نداد.")
        }
        val platform = FakePlatform57()
        val c = controller(
            store, IntegrationTest.FakePrefs(), sync, platform,
            "2027-01-10T10:00", paired = true,
        )
        c.start(); delay(120)
        repeat(4) { c.refreshAll(); delay(40) }
        assertEquals(1, sync.applyCalls.size)
        assertTrue(platform.titrationNotices.isEmpty())
        val home = c.state.value.home
        assertFalse(home.titrationNeedsManager)
        assertTrue(
            home.titrationSummaryFa!!.contains("از ۲۲ به ۲۳ واحد"),
        )
        assertTrue(home.titrationFa!!.contains("خودش"))
        assertFalse(home.titrationFa!!.contains("مدیر تأیید"))
    }

    /* ---------- controller: basal down today ---------- */

    @Test fun basalDownFastingNotifiesOncePerPhone() = runBlocking {
        val store = IntegrationTest.FakeStore()
        seedSettings(store)
        store.rows += glucoseRow(
            "low1", "2027-01-10T09:00", 64.0, "ناشتا / قبل صبحانه",
        )
        val prefs = IntegrationTest.FakePrefs()
        val sync = FakeSync57 {
            ActionOutcome.Answered(mapOf("ok" to true))
        }
        val platform = FakePlatform57()
        val c = controller(
            store, prefs, sync, platform,
            "2027-01-10T09:30", paired = false,
        )
        c.start(); delay(120)
        // Unpaired: no server write, but the fasting step is
        // announced once with permanent (not today-only) wording.
        assertTrue(sync.applyCalls.isEmpty())
        assertEquals(1, platform.titrationNotices.size)
        val notice = platform.titrationNotices.single()
        assertTrue(
            notice.first.startsWith("basal-down:fasting:2027-01-10"))
        assertTrue(notice.third.contains("از ۲۲ به ۲۱ واحد"))
        assertFalse(notice.third.contains("فقط امروز"))
        val home = c.state.value.home
        assertFalse(home.titrationNeedsManager)
        assertTrue(
            home.titrationSummaryFa!!
                .contains("پایه از ۲۲ به ۲۱ واحد کمتر می‌شود"),
        )
        assertFalse(home.titrationFa!!.contains("خودکار عوض نمی"))
        val item = c.state.value.titrationChange.items.single()
        assertTrue(item.evidenceLinesFa.single().contains("۶۴"))
        assertFalse(item.statusFa.contains("فقط برای امروز"))

        c.refreshAll(); delay(60)
        assertEquals(1, platform.titrationNotices.size)

        // A fresh controller on the same phone (seen in prefs)
        // does not notify the same daily key again.
        val platform2 = FakePlatform57()
        val c2 = controller(
            store, prefs, sync, platform2,
            "2027-01-10T09:45", paired = false,
        )
        c2.start(); delay(120)
        assertTrue(platform2.titrationNotices.isEmpty())
    }

    /* ---------- controller: lastApplied from other phone ---------- */

    @Test fun lastAppliedFromOtherPhoneNotifiesAndExplains() =
        runBlocking {
            val store = IntegrationTest.FakeStore()
            val key = "coeff-up:g1:g2:g3"
            seedSettings(
                store, coefficient = 2.2,
                lastApplied = mapOf<String, Any?>(
                    "key" to key, "kind" to "COEFFICIENT_UP",
                    "from" to 2.0, "to" to 2.2,
                    "atMs" to t("2027-01-10T09:00"),
                    "reasonFa" to "متن سرور با ضریب",
                ),
                appliedKeys = listOf(key),
            )
            store.rows += glucoseRow(
                "g1", "2027-01-09T14:00", 190.0, "دو ساعت بعد غذا",
            )
            store.rows += glucoseRow(
                "g2", "2027-01-09T21:00", 205.0, "دو ساعت بعد غذا",
            )
            store.rows += glucoseRow(
                "g3", "2027-01-10T08:00", 215.0, "دو ساعت بعد غذا",
            )
            val sync = FakeSync57 {
                ActionOutcome.Answered(mapOf("ok" to true))
            }
            val platform = FakePlatform57()
            val c = controller(
                store, IntegrationTest.FakePrefs(), sync, platform,
                "2027-01-10T10:00", paired = false,
            )
            c.start(); delay(120)
            assertTrue(sync.applyCalls.isEmpty())
            assertEquals(1, platform.titrationNotices.size)
            val notice = platform.titrationNotices.single()
            assertTrue(notice.second.contains("سریع‌اثر"))
            assertTrue(notice.third.contains("۲٫۰"))
            assertTrue(notice.third.contains("۲٫۲"))
            assertFalse(notice.third.contains("ضریب"))
            val home = c.state.value.home
            assertFalse(home.titrationNeedsManager)
            assertTrue(
                home.titrationSummaryFa!!.contains("۲٫۲"),
            )
            assertFalse(home.titrationSummaryFa!!.contains("ضریب"))
            val item = c.state.value.titrationChange.items.single()
            assertTrue(item.insulinFa.contains("سریع‌اثر"))
            assertEquals(3, item.evidenceLinesFa.size)
            assertTrue(item.evidenceLinesFa[2].contains("۲۱۵"))
            assertFalse(item.reasonFa.contains("ضریب"))
            c.refreshAll(); delay(60)
            assertEquals(1, platform.titrationNotices.size)
        }

    /* ---------- domain / codec ---------- */

    @Test fun lastAppliedCodecRoundTripAndTolerance() {
        val applied = TitrationApplied(
            key = "coeff-up:a:b:c",
            kind = TitrationKind.COEFFICIENT_UP,
            fromValue = 2.0, toValue = 2.2,
            atMs = 123456789L, reasonFa = "دلیل",
        )
        val settings = settingsFromMap(mapOf(
            "doctorTitration" to mapOf(
                "lastApplied" to titrationAppliedToMap(applied),
            ),
        ))
        assertEquals(applied, settings.doctorTitration.lastApplied)
        val wire = settingsToMap(settings, null)
        @Suppress("UNCHECKED_CAST")
        val tit = wire["doctorTitration"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val last = tit["lastApplied"] as Map<String, Any?>
        assertEquals("COEFFICIENT_UP", last["kind"])
        assertEquals(2.0, last["from"])
        assertEquals(2.2, last["to"])
        assertEquals(123456789L, (last["atMs"] as Number).toLong())

        // Kind spellings a server might use; garbled reads null.
        assertEquals(
            TitrationKind.BASAL_UP,
            titrationAppliedFromMap(mapOf(
                "key" to "k", "kind" to "basal_up",
                "from" to 22, "to" to 23, "atMs" to 5,
            ))?.kind,
        )
        assertNull(titrationAppliedFromMap(mapOf(
            "key" to "k", "kind" to "NOPE",
            "from" to 1, "to" to 2,
        )))
        assertNull(titrationAppliedFromMap(null))
        // A manager save must not wipe the server record.
        val wiped = settingsToMap(
            settings.copy(
                doctorTitration = settings.doctorTitration
                    .copy(lastApplied = null),
            ),
            wire,
        )
        @Suppress("UNCHECKED_CAST")
        val tit2 = wiped["doctorTitration"] as Map<String, Any?>
        assertTrue(tit2["lastApplied"] != null)
    }

    @Test fun autoApplyFilterRules() {
        fun proposal(kind: TitrationKind, key: String) =
            TitrationProposal(
                kind, key, 1.0, 2.0, "دلیل",
                // test68: only settings-writing proposals auto-apply;
                // the same-day basal-down shown amount does not.
                autoApply = kind != TitrationKind.BASAL_DOWN,
            )
        val all = listOf(
            proposal(TitrationKind.BASAL_UP, "b1"),
            proposal(TitrationKind.COEFFICIENT_UP, "c1"),
            proposal(TitrationKind.BASAL_DOWN, "d1"),
        )
        assertEquals(
            listOf("b1", "c1"),
            autoApplyTitrationProposals(
                all, emptyList(), emptySet(), paired = true,
            ).map { it.key },
        )
        assertTrue(autoApplyTitrationProposals(
            all, emptyList(), emptySet(), paired = false,
        ).isEmpty())
        assertEquals(
            listOf("c1"),
            autoApplyTitrationProposals(
                all, listOf("b1"), emptySet(), paired = true,
            ).map { it.key },
        )
        assertEquals(
            listOf("b1"),
            autoApplyTitrationProposals(
                all, emptyList(), setOf("c1"), paired = true,
            ).map { it.key },
        )
        // Same step under a mutated key is still one attempt.
        assertTrue(autoApplyTitrationProposals(
            listOf(proposal(TitrationKind.BASAL_UP, "other-key")),
            emptyList(), setOf("sig:BASAL_UP:1.0->2.0"),
            paired = true,
        ).isEmpty())
        // Evidence that already produced lastApplied never
        // triggers a second step.
        val withEvidence = TitrationProposal(
            TitrationKind.BASAL_UP, "new-key", 23.0, 24.0, "x",
            autoApply = true,
            evidence = listOf(
                ir.ckar.diabetesapp.domain.TitrationEvidence(
                    1000L, 201.0, "قند ناشتا",
                ),
            ),
        )
        assertTrue(autoApplyTitrationProposals(
            listOf(withEvidence), emptyList(), emptySet(),
            paired = true,
            lastApplied = TitrationApplied(
                "old-key", TitrationKind.BASAL_UP,
                22.0, 23.0, 2000L, "x",
            ),
        ).isEmpty())
    }

    @Test fun motherCopyExactValuesNoJargon() {
        val cases = listOf(
            TitrationProposal(
                TitrationKind.BASAL_DOWN, "k", 22.0, 21.0, "x",
            ),
            TitrationProposal(
                TitrationKind.BASAL_UP, "k", 22.0, 23.0, "x",
            ),
            TitrationProposal(
                TitrationKind.COEFFICIENT_UP, "k", 2.0, 2.2, "x",
            ),
        )
        for (proposal in cases) {
            val copy = simplifyMotherTitrationFa(proposal, null)!!
            val both = copy.first + " " + copy.second
            assertFalse(both, both.contains("ضریب"))
            assertFalse(both, both.contains("خودکار عوض نمی"))
            assertFalse(both, both.contains("تأیید مدیر"))
            assertFalse(both, both.contains("مدیر"))
        }
        assertTrue(
            simplifyMotherTitrationFa(cases[1], null)!!.first
                .contains("از ۲۲ به ۲۳ واحد"),
        )
        assertTrue(
            simplifyMotherTitrationFa(cases[2], null)!!.first
                .contains("از ۲٫۰ به ۲٫۲"),
        )
    }

    @Test fun notificationAndExplanationPlainAndComplete() {
        val rule = DoctorTitrationSettings()
        val (title, body) = titrationNotificationFa(
            TitrationKind.COEFFICIENT_UP, 2.0, 2.2,
            "قند دو ساعت بعد غذا سه نوبت پشت سر هم بالای ۱۵۰ مانده است.",
        )
        assertTrue(title.contains("سریع‌اثر"))
        assertTrue(body.contains("۲٫۰"))
        assertTrue(body.contains("۲٫۲"))
        assertTrue(body.contains("روی این خبر بزن"))
        assertFalse(body.contains("ضریب"))

        val explanation = titrationExplanation(
            key = "coeff-up:g1:g2:g3",
            kind = TitrationKind.COEFFICIENT_UP,
            fromValue = 2.0, toValue = 2.2,
            reasonFa = "متن فنی با ضریب و پلکان",
            evidence = listOf(
                ir.ckar.diabetesapp.domain.TitrationEvidence(
                    t("2027-01-09T14:00"), 190.0,
                    "قند دو ساعت بعد ناهار",
                ),
            ),
            rule = rule,
            appliedAtMs = t("2027-01-10T09:00"),
            nowMs = t("2027-01-10T10:00"),
        )
        assertTrue(explanation.insulinFa.contains("سریع‌اثر"))
        assertTrue(explanation.fromToFa.contains("۲٫۲"))
        assertTrue(explanation.sinceFa.contains("ساعت ۰۹:۰۰"))
        assertTrue(
            explanation.evidenceLinesFa.single().contains("۱۹۰"),
        )
        assertTrue(
            explanation.evidenceLinesFa.single().contains("ناهار"),
        )
        val allText = listOf(
            explanation.titleFa, explanation.insulinFa,
            explanation.fromToFa, explanation.statusFa,
            explanation.sinceFa, explanation.reasonFa,
            explanation.ruleFa,
        ).joinToString(" ")
        assertFalse(allText, allText.contains("ضریب"))
        assertFalse(allText, allText.contains("پلکان"))
    }

    @Test fun evidenceRebuiltFromAppliedKey() {
        fun reading(id: String, wall: String, value: Double) =
            LogEntry(
                id = id, clientMutationId = id,
                kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = t(wall), glucose = value,
                label = "دو ساعت بعد غذا",
            )
        val entries = listOf(
            reading("g1", "2027-01-09T14:00", 190.0),
            reading("g2", "2027-01-09T21:00", 205.0),
            reading("g3", "2027-01-10T08:00", 215.0),
        )
        val evidence = titrationEvidenceForKey(
            entries, "coeff-up:g1:g2:g3",
            DoctorTitrationSettings(), t("2027-01-10T10:00"),
        )
        assertEquals(listOf(190.0, 205.0, 215.0),
            evidence.map { it.glucose })
        val basalEvidence = titrationEvidenceForKey(
            entries.map { it.copy(label = "ناشتا") },
            "basal-up:2027-01-10:g2:g3",
            DoctorTitrationSettings(), t("2027-01-10T10:00"),
        )
        assertEquals(listOf(205.0, 215.0),
            basalEvidence.map { it.glucose })
    }

    @Test fun coefficientWatchTextSaysAutoApply() {
        fun meal(id: String, wall: String) = LogEntry(
            id = id, clientMutationId = id, kind = EntryKind.MEAL,
            status = "injected", occurredAtMs = t(wall),
            meal = MealKey.LUNCH, coefficient = 2.0,
        )
        fun check(id: String, wall: String, value: Double) =
            LogEntry(
                id = id, clientMutationId = id,
                kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = t(wall), glucose = value,
                label = "دو ساعت بعد غذا",
            )
        val two = listOf(
            meal("m1", "2027-01-08T13:00"),
            check("g1", "2027-01-08T15:00", 190.0),
            meal("m2", "2027-01-09T13:00"),
            check("g2", "2027-01-09T15:00", 205.0),
        )
        val watch = coefficientWatch(
            two, DoseSettings(basalUnits = 22.0), 2.0,
            DoctorTitrationSettings(), t("2027-01-09T16:00"),
        )!!
        assertEquals(2, watch.streak)
        assertTrue(watch.shortFa.contains("خودش"))
        assertTrue(watch.shortFa.contains("خبر می‌دهد"))
        assertEquals(2, watch.evidence.size)

        val three = two + listOf(
            meal("m3", "2027-01-10T13:00"),
            check("g3", "2027-01-10T15:00", 215.0),
        )
        val proposal = titrationProposals(
            three, DoseSettings(basalUnits = 22.0), 2.0,
            DoctorTitrationSettings(), t("2027-01-10T16:00"),
        ).single { it.kind == TitrationKind.COEFFICIENT_UP }
        assertEquals(2.2, proposal.toValue, 0.0)
        assertEquals(3, proposal.evidence.size)
        assertFalse(proposal.reasonFa.contains("تأیید خانواده"))
        assertFalse(proposal.reasonFa.contains("هیچ تغییری خودکار"))
        assertTrue(proposal.shortFa.contains("خودش"))
    }
}
