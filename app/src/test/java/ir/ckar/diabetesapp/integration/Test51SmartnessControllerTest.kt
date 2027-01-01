package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.ui.DoseDecisionUi
import ir.ckar.diabetesapp.ui.MealKind
import ir.ckar.diabetesapp.ui.NextStepUi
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
 * test51 controller wiring: Home one-main-action + folded routine,
 * frequent-food chips (tap finds, never sets amount), and
 * suggestion feedback persisted on this phone only.
 * Synthetic data only; the live family server is never called.
 */
class Test51SmartnessControllerTest {

    private fun controller(
        store: IntegrationTest.FakeStore,
        prefs: IntegrationTest.FakePrefs,
        clockWall: String,
    ): AppController {
        var seq = 0
        return AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = prefs,
            secrets = IntegrationTest.FakeSecrets(),
            sync = IntegrationTest.FakeSync(),
            platform = IntegrationTest.FakePlatform(),
            clockMs = { tehranWallToMs(clockWall)!! },
            idGen = { "t51-${++seq}" },
        )
    }

    private fun mealRow(
        id: String, wall: String, meal: String = "lunch",
        glucose: Double = 150.0, foodId: String = "barley-bread",
    ) = StoredEntry(
        clientMutationId = id, kind = "meal", status = "injected",
        occurredAtIso = "2027-01-01T00:00:00Z",
        occurredAtMs = tehranWallToMs(wall)!!,
        payload = mapOf(
            "meal" to meal, "glucose" to glucose,
            "foodUnits" to 3.0, "coefficient" to 1.5,
            "finalUnits" to 5.0, "actualUnits" to 5.0,
            "items" to listOf(mapOf<String, Any?>(
                "name" to foodId, "foodId" to foodId,
                "factor" to 1.0,
            )),
        ),
    )

    private fun glucoseRow(id: String, wall: String, value: Double) =
        StoredEntry(
            clientMutationId = id, kind = "glucose", status = "done",
            occurredAtIso = "2027-01-01T00:00:00Z",
            occurredAtMs = tehranWallToMs(wall)!!,
            payload = mapOf(
                "glucose" to value, "label" to "دو ساعت بعد غذا",
            ),
        )

    @Test fun homeOneMainActionBasalFolded() = runBlocking {
        val store = IntegrationTest.FakeStore()
        // Lunch 12:30 injected; basal 11:00 not logged; now 14:35.
        store.rows += mealRow("lunch", "2027-01-10T12:30")
        val c = controller(
            store, IntegrationTest.FakePrefs(), "2027-01-10T14:35",
        )
        c.start(); delay(80)
        val home = c.state.value.home
        val next = home.nextStep
        assertTrue("next=$next", next is NextStepUi.DueNow)
        next as NextStepUi.DueNow
        assertEquals("قند دو ساعت بعد غذا", next.titleFa)
        assertEquals(ir.ckar.diabetesapp.domain.WHY_TWO_HOUR_FA, next.whyFa)
        // test53: basal is safety — full card, never folded.
        assertTrue(home.foldedTasks.isEmpty())
        assertEquals(1, home.safetyTasks.size)
        assertEquals(
            "وقت انسولین پایه است", home.safetyTasks.single().titleFa,
        )
        assertEquals(ir.ckar.diabetesapp.domain.WHY_BASAL_FA, home.safetyTasks.single().whyFa)
    }

    @Test fun frequentChipTapFindsFoodWithoutSettingAmount() =
        runBlocking {
            val store = IntegrationTest.FakeStore()
            store.rows += mealRow("l1", "2027-01-09T13:00")
            store.rows += mealRow("l2", "2027-01-08T13:00")
            store.rows += mealRow(
                "bf1", "2027-01-09T09:00", meal = "breakfast",
                foodId = "egg",
            )
            val c = controller(
                store, IntegrationTest.FakePrefs(),
                "2027-01-10T13:00",
            )
            c.start(); delay(80)
            c.startMeal(MealKind.LUNCH); delay(20)
            val chips = c.state.value.meal.frequentChips
            assertEquals(
                listOf("barley-bread"), chips.map { it.foodId },
            )
            c.pickFrequentFood("barley-bread"); delay(20)
            val meal = c.state.value.meal
            // The food is found; amount/dose untouched: nothing
            // selected, cannot continue until she picks quantity.
            assertTrue(meal.queryFa.isNotBlank())
            assertEquals("barley-bread", meal.foods.first().id)
            assertEquals(0.0, meal.foods.first().quantity, 0.0)
            assertFalse(meal.canContinue)
            assertNull(meal.selectedSummaryFa)
        }

    @Test fun suggestionFeedbackHidesAndPersistsOnThisPhone() =
        runBlocking {
            fun seededStore(): IntegrationTest.FakeStore {
                val store = IntegrationTest.FakeStore()
                // Five lunches ending high -> coef-up suggestion.
                for (day in 5..9) {
                    store.rows += mealRow(
                        "L$day", "2027-01-0${day}T13:00",
                        glucose = 120.0,
                    )
                    store.rows += glucoseRow(
                        "G$day", "2027-01-0${day}T15:00", 260.0,
                    )
                }
                return store
            }
            val store = seededStore()
            val prefs = IntegrationTest.FakePrefs()
            val c = controller(store, prefs, "2027-01-10T13:00")
            c.start(); delay(80)
            c.startMeal(MealKind.LUNCH); delay(20)
            c.changeQuantity("barley-bread", 1.0)
            c.mealContinue(); delay(20)
            c.submitMealGlucose("150"); delay(80)
            val decision = c.state.value.decision
            assertTrue(
                "decision=$decision",
                decision is DoseDecisionUi.Inject,
            )
            val sug = (decision as DoseDecisionUi.Inject)
                .learningSuggestion
            assertTrue("suggestion expected", sug != null)
            assertEquals("coef-up-lunch", sug!!.id)
            assertTrue(sug.evidenceFa.contains("بار"))
            assertFalse(sug.evidenceFa.contains("٪"))
            assertFalse(sug.textFa.contains("٪"))

            // «فعلاً نبینم»: card closes at once, feedback stored
            // locally (this phone's prefs blob), dose untouched.
            val unitsBefore = decision.unitsFa
            c.suggestionFeedback(sug.id, doctorDone = false)
            delay(20)
            val after = c.state.value.decision
            assertTrue(after is DoseDecisionUi.Inject)
            assertNull(
                (after as DoseDecisionUi.Inject).learningSuggestion,
            )
            assertEquals(unitsBefore, after.unitsFa)
            assertTrue(
                prefs.blobs.values.any { it.contains("coef-up-lunch") },
            )

            // Same phone (same prefs), fresh controller and a
            // clean copy of the log: still hidden.
            val c2 = controller(
                seededStore(), prefs, "2027-01-10T13:00",
            )
            c2.start(); delay(80)
            c2.startMeal(MealKind.LUNCH); delay(20)
            c2.changeQuantity("barley-bread", 1.0)
            c2.mealContinue(); delay(20)
            c2.submitMealGlucose("150"); delay(80)
            val decision2 = c2.state.value.decision
            assertTrue("decision2=$decision2", decision2 is DoseDecisionUi.Inject)
            // The hidden suggestion never returns; a DIFFERENT
            // pattern (food-pattern) may legitimately show next.
            assertTrue(
                (decision2 as DoseDecisionUi.Inject)
                    .learningSuggestion?.id != "coef-up-lunch",
            )
        }

    @Test fun appUpdateNotifiesOncePerVersionAndClearsAfterUpdate() =
        runBlocking {
            val prefs = IntegrationTest.FakePrefs()
            fun storeWithUpdate(code: Long): IntegrationTest.FakeStore {
                val s = IntegrationTest.FakeStore()
                s.settingsMap = mapOf(
                    "appUpdate" to mapOf<String, Any?>(
                        "versionCode" to code.toDouble(),
                        "versionName" to "2.0.0-native-test$code",
                        "apkUrl" to "https://example.invalid/app.apk",
                        "sha256" to "0".repeat(64),
                    ),
                )
                return s
            }
            fun controllerWith(
                platform: IntegrationTest.FakePlatform,
                code: Long,
            ): AppController {
                var seq = 0
                return AppController(
                    scope = CoroutineScope(Dispatchers.Unconfined),
                    store = storeWithUpdate(code), prefs = prefs,
                    secrets = IntegrationTest.FakeSecrets(),
                    sync = IntegrationTest.FakeSync(),
                    platform = platform,
                    clockMs = { tehranWallToMs("2027-01-10T13:00")!! },
                    idGen = { "upd-${++seq}" },
                )
            }
            // Installed 80, server offers 81: notify exactly once,
            // however often refresh/sync runs.
            val platform = IntegrationTest.FakePlatform()
            platform.versionCode = 80
            val c = controllerWith(platform, 81)
            c.start(); delay(80)
            c.refreshAll(); c.refreshAll()
            assertEquals(1, platform.updateNotices.size)
            assertEquals(
                "2.0.0-native-test81", platform.updateNotices.single(),
            )
            assertTrue(
                c.state.value.home.updateAvailableFa != null,
            )
            // App restart on the same phone: no repeat notification.
            val platform2 = IntegrationTest.FakePlatform()
            platform2.versionCode = 80
            val c2 = controllerWith(platform2, 81)
            c2.start(); delay(80)
            c2.refreshAll()
            assertTrue(platform2.updateNotices.isEmpty())
            assertEquals(0, platform2.updateNoticeCancels)
            // After installing 81: notification cleared, no new one.
            val platform3 = IntegrationTest.FakePlatform()
            platform3.versionCode = 81
            val c3 = controllerWith(platform3, 81)
            c3.start(); delay(80)
            c3.refreshAll(); c3.refreshAll()
            assertTrue(platform3.updateNotices.isEmpty())
            assertEquals(1, platform3.updateNoticeCancels)
            assertNull(c3.state.value.home.updateAvailableFa)
            // Next version 82 notifies again, once.
            val platform4 = IntegrationTest.FakePlatform()
            platform4.versionCode = 81
            val c4 = controllerWith(platform4, 82)
            c4.start(); delay(80)
            c4.refreshAll()
            assertEquals(1, platform4.updateNotices.size)
        }

    @Test fun appUpdateNoticeWaitsForNotificationPermission() =
        runBlocking {
            val prefs = IntegrationTest.FakePrefs()
            val store = IntegrationTest.FakeStore()
            store.settingsMap = mapOf(
                "appUpdate" to mapOf<String, Any?>(
                    "versionCode" to 81.0,
                    "versionName" to "2.0.0-native-test81",
                    "apkUrl" to "https://example.invalid/app.apk",
                    "sha256" to "0".repeat(64),
                ),
            )
            val platform = IntegrationTest.FakePlatform()
            platform.versionCode = 80
            platform.noticeEligible = false
            var seq = 0
            val c = AppController(
                scope = CoroutineScope(Dispatchers.Unconfined),
                store = store, prefs = prefs,
                secrets = IntegrationTest.FakeSecrets(),
                sync = IntegrationTest.FakeSync(),
                platform = platform,
                clockMs = { tehranWallToMs("2027-01-10T13:00")!! },
                idGen = { "perm-${++seq}" },
            )
            c.start(); delay(80)
            c.refreshAll()
            // Blocked: not posted and not consumed.
            assertTrue(platform.updateNotices.isEmpty())
            // Permission granted later: the notice still appears.
            platform.noticeEligible = true
            c.refreshAll()
            assertEquals(1, platform.updateNotices.size)
            c.refreshAll()
            assertEquals(1, platform.updateNotices.size)
        }

    @Test fun appUpdatePendingNoticeRecoversAfterCrash() =
        runBlocking {
            fun store81(): IntegrationTest.FakeStore {
                val s = IntegrationTest.FakeStore()
                s.settingsMap = mapOf(
                    "appUpdate" to mapOf<String, Any?>(
                        "versionCode" to 81.0,
                        "versionName" to "2.0.0-native-test81",
                        "apkUrl" to "https://example.invalid/app.apk",
                        "sha256" to "0".repeat(64),
                    ),
                )
                return s
            }
            fun controllerWith(
                prefs: IntegrationTest.FakePrefs,
                platform: IntegrationTest.FakePlatform,
            ): AppController {
                var seq = 0
                return AppController(
                    scope = CoroutineScope(Dispatchers.Unconfined),
                    store = store81(), prefs = prefs,
                    secrets = IntegrationTest.FakeSecrets(),
                    sync = IntegrationTest.FakeSync(),
                    platform = platform,
                    clockMs = { tehranWallToMs("2027-01-10T13:00")!! },
                    idGen = { "pend-${++seq}" },
                )
            }
            // Crash after posting, before confirming: pending=81
            // and the notice is in the tray -> confirm silently,
            // never alert twice.
            val prefs1 = IntegrationTest.FakePrefs()
            prefs1.blobs["app-update-pending-version-code"] = "81"
            val platform1 = IntegrationTest.FakePlatform()
            platform1.versionCode = 80
            platform1.noticeActive = true
            platform1.noticeActiveVersion = 81
            val c1 = controllerWith(prefs1, platform1)
            c1.start(); delay(80)
            c1.refreshAll()
            assertTrue(platform1.updateNotices.isEmpty())
            assertEquals(
                "81",
                prefs1.blobs["app-update-notified-version-code"],
            )
            // Crash before posting: pending=81, tray empty ->
            // the notice is posted once on recovery.
            val prefs2 = IntegrationTest.FakePrefs()
            prefs2.blobs["app-update-pending-version-code"] = "81"
            val platform2 = IntegrationTest.FakePlatform()
            platform2.versionCode = 80
            val c2 = controllerWith(prefs2, platform2)
            c2.start(); delay(80)
            c2.refreshAll()
            assertEquals(1, platform2.updateNotices.size)
            assertEquals(
                "81",
                prefs2.blobs["app-update-notified-version-code"],
            )
        }

    /* test54: the update notice must arrive from the background
       worker path (syncBlocking, as ReminderCheckWorker calls it)
       without the app ever being opened: installed 83, local
       settings still offer 83, the background pull brings 84. */
    @Test fun appUpdateNotifiesFromBackgroundSync() {
        fun upd(code: Long) = mapOf<String, Any?>(
            "versionCode" to code.toDouble(),
            "versionName" to "2.0.0-native-test$code",
            "apkUrl" to "https://example.invalid/app.apk",
            "sha256" to "0".repeat(64),
        )
        val store = IntegrationTest.FakeStore()
        store.settingsMap = mapOf("appUpdate" to upd(83))
        store.settingsAt = "2026-12-31T10:00:00Z"
        val prefs = IntegrationTest.FakePrefs(
            SyncConfigState(
                endpoint = "https://example.invalid/actions",
                deviceName = "phone", wasPaired = true,
            ),
        )
        val secrets = IntegrationTest.FakeSecrets()
        secrets.token = SecretRead.Present("fake-token")
        val sync = IntegrationTest.FakeSync()
        sync.stateResult = mapOf(
            "ok" to true,
            "entries" to emptyList<Any?>(),
            "settings" to mapOf<String, Any?>(
                "appUpdate" to upd(84),
                "settingsUpdatedAt" to "2026-12-31T11:00:00Z",
            ),
            "settingsUpdatedAt" to "2026-12-31T11:00:00Z",
        )
        val platform = IntegrationTest.FakePlatform()
        platform.versionCode = 83
        var seq = 0
        val c = AppController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, prefs = prefs, secrets = secrets,
            sync = sync, platform = platform,
            clockMs = { tehranWallToMs("2026-12-31T14:30")!! },
            idGen = { "bg-${++seq}" },
        )
        // No c.start(), no UI: exactly the worker entry point.
        assertTrue(c.syncBlocking())
        assertEquals(1, platform.updateNotices.size)
        assertEquals(
            "2.0.0-native-test84", platform.updateNotices.single(),
        )
        // Next background cycle: no repeat.
        assertTrue(c.syncBlocking())
        assertEquals(1, platform.updateNotices.size)
    }
}
