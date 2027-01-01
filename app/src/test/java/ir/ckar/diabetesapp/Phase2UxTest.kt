package ir.ckar.diabetesapp

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import ir.ckar.diabetesapp.domain.FoodBank
import ir.ckar.diabetesapp.integration.AppController
import ir.ckar.diabetesapp.integration.FailedQueueItem
import ir.ckar.diabetesapp.integration.IntegrationTest
import ir.ckar.diabetesapp.integration.SecretRead
import ir.ckar.diabetesapp.integration.SyncConfigState
import ir.ckar.diabetesapp.integration.SyncPort
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome
import ir.ckar.diabetesapp.ui.*
import ir.ckar.diabetesapp.ui.screens.*
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Phase 2 UI/UX regression tests covering all 10 mother-first defects:
 * back-trap fix, smart meal preselection + chips, hypo retest reset,
 * always-expanded safety warnings, inline error above Inject/NotInjected,
 * fresh-install Manager PIN setup, crisp Home NextStep, failed sync retry,
 * and editable Emergency/Alarm settings. Synthetic data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w412dp-h915dp-xhdpi")
class Phase2UxTest {
    @get:Rule val composeRule = createComposeRule()

    // 2026-01-01T09:00:00Z = 12:30 Tehran (lunch window: 690..869 min)
    private val lunchClockMs = 1767258000000L

    private class FailedQueueFakeSync(
        var items: List<FailedQueueItem> = emptyList(),
    ) : SyncPort {
        val retriedIds = mutableListOf<String?>()
        override suspend fun pair(
            endpoint: String, alternate: String, code: String, deviceName: String,
        ): PairOutcome = PairOutcome.Paired("fake-token-000", "dev-1")
        override suspend fun disconnect() {}
        override suspend fun enqueue(
            action: String, args: Map<String, Any?>, localEntry: Map<String, Any?>?,
        ): String? = "mut-new"
        override suspend fun flush(includeFailed: Boolean, excludeActions: Set<String>): MutationQueue.FlushReport =
            MutationQueue.FlushReport(0, 0, false, null, 0)
        override suspend fun queueCounts() = 0 to items.size
        override suspend fun callRead(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome? = ActionOutcome.Answered(mapOf("ok" to true))
        override suspend fun callPinWrite(
            action: String, args: Map<String, Any?>,
        ): ActionOutcome? = ActionOutcome.Answered(mapOf("ok" to true))
        override suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) {}
        override suspend fun resolveUpdateIds(serverIdsByMutation: Map<String, Any?>, versionsByMutation: Map<String, String?>) = 0
        override suspend fun failedItems() = items
        override suspend fun retryFailed(id: String?): MutationQueue.FlushReport {
            retriedIds += id
            val before = items.size
            items = if (id == null) emptyList() else items.filterNot { it.clientMutationId == id }
            val sent = before - items.size
            return MutationQueue.FlushReport(
                sent = sent,
                parked = 0,
                stoppedEarly = false,
                stopReasonFa = null,
                remainingPending = 0,
            )
        }
    }

    private fun makeController(
        store: IntegrationTest.FakeStore = IntegrationTest.FakeStore(),
        prefs: IntegrationTest.FakePrefs = IntegrationTest.FakePrefs(),
        secrets: IntegrationTest.FakeSecrets = IntegrationTest.FakeSecrets(),
        sync: SyncPort = FailedQueueFakeSync(),
        clockMs: Long = lunchClockMs,
    ) = AppController(
        scope = CoroutineScope(Dispatchers.Unconfined),
        store = store,
        prefs = prefs,
        secrets = secrets,
        sync = sync,
        platform = IntegrationTest.FakePlatform(),
        clockMs = { clockMs },
        idGen = { "gen-1" },
    )

    @Test fun finishingMealResetsMealStepToFoodSoBackNeverTrapsOnHome() = runBlocking {
        val c = makeController()
        c.start()
        delay(100)
        c.startMeal(null)
        assertEquals(MealKind.LUNCH, c.state.value.meal.meal)
        val food = FoodBank.ITEMS.first { it.foodUnitsTypical > 0.0 }
        c.changeQuantity(food.id, 1.0)
        c.mealContinue()
        c.submitMealGlucose("120")
        delay(100)
        c.askDone()
        assertEquals(Destination.HOME, c.state.value.destination)
        assertEquals(MealStep.FOOD, c.state.value.mealStep)
    }

    @Test fun mealKindChipsSwitchMealAndPreserveSelectedFoods() = runBlocking {
        val c = makeController()
        c.start()
        delay(100)
        c.startMeal(null)
        assertEquals(MealKind.LUNCH, c.state.value.meal.meal)
        val food = FoodBank.ITEMS.first { it.foodUnitsTypical > 0.0 }
        c.changeQuantity(food.id, 1.0)
        c.selectMealKind(MealKind.DINNER)
        assertEquals(MealKind.DINNER, c.state.value.meal.meal)
        assertTrue(c.state.value.meal.canContinue)
    }

    @Test fun mealFoodScreenShowsFourMealChipsAndTriggersSelection() {
        var picked: MealKind? = null
        composeRule.setContent {
            DiabetesTheme {
                MealFoodScreen(
                    state = MealUiState(meal = MealKind.LUNCH),
                    onSearch = {},
                    onCategory = {},
                    onQuantityChange = { _, _ -> },
                    onContinue = {},
                    onBack = {},
                    onSelectMeal = { picked = it },
                )
            }
        }
        composeRule.onNodeWithText("صبحانه").assertIsDisplayed()
        composeRule.onNodeWithText("ناهار").assertIsDisplayed()
        composeRule.onNodeWithText("شام").assertIsDisplayed()
        composeRule.onNodeWithText("میان‌وعده").performClick()
        assertEquals(MealKind.SNACK, picked)
    }

    @Test fun hypoRetestClearsPreviousGlucoseValue() {
        val currentStep = androidx.compose.runtime.mutableStateOf(HypoUiState.Step.ENTER_GLUCOSE)
        composeRule.setContent {
            DiabetesTheme {
                HypoScreen(
                    state = HypoUiState(
                        step = currentStep.value,
                        instructionFa = if (currentStep.value == HypoUiState.Step.RETEST)
                            "وقت تست دوباره است." else "قند را بگیر.",
                    ),
                    onSubmitGlucose = {},
                    onTreatmentGiven = {},
                    onCloseWithoutSaving = {},
                    onDoneHome = {},
                )
            }
        }
        composeRule.onNodeWithText("قند الان چنده؟").performTextInput("55")
        composeRule.onNodeWithText("ثبت کن").assertExists()

        composeRule.runOnIdle { currentStep.value = HypoUiState.Step.RETEST }
        composeRule.waitForIdle()
        // Save button is disabled because retest glucose field opened empty.
        composeRule.onNodeWithText("ثبت کن").assertIsNotEnabled()
    }

    @Test fun safetyWarningOnResultIsAlwaysExpandedAndInlineErrorSitsAboveButtons() {
        val longWarning =
            "قند بالای ۲۵۰ است؛ کتون ادرار را چک کن. اگر نوار نداری، آب کافی بده و علائم خطر مثل تهوع، دل‌درد، نفس تند یا خواب‌آلودگی را بلافاصله به پزشک یا اورژانس اطلاع بده."
        var dismissed = false
        composeRule.setContent {
            DiabetesTheme {
                DoseResultScreen(
                    decision = DoseDecisionUi.Inject(
                        unitsFa = "۳",
                        reasonFa = "محاسبه داخل بیشتر بخوان.",
                        warningsFa = listOf(longWarning),
                    ),
                    saving = false,
                    onInjected = { _, _ -> },
                    onNotInjected = {},
                    onSaveNoInsulin = {},
                    onAskDone = {},
                    onRecheck = {},
                    inlineNoticeFa = "اول تیک هشدار را بزن.",
                    onDismissNotice = { dismissed = true },
                )
            }
        }
        // Full long safety warning is visible WITHOUT tapping «بیشتر بخوان».
        composeRule.onNodeWithText(longWarning).assertIsDisplayed()
        // Inline error is visible AND «دیدم» clears it, while «زدم»/«نزدم» remain visible.
        composeRule.onNodeWithText("اول تیک هشدار را بزن.").assertIsDisplayed()
        composeRule.onNodeWithText("زدم").assertIsDisplayed()
        composeRule.onNodeWithText("نزدم").assertIsDisplayed()
        composeRule.onNodeWithText("دیدم").performClick()
        assertTrue(dismissed)
    }

    @Test fun pendingWarningAckRowIsVisibleAndWholeRowToggles() {
        var acked: Boolean? = null
        composeRule.setContent {
            DiabetesTheme {
                ConfirmPendingScreen(
                    detailFa = "وعده نمونه",
                    saving = false,
                    onInjected = { _, _ -> },
                    onNotInjected = {},
                    onStillNotYet = {},
                    warningsFa = listOf("هشدار نمونه"),
                    onWarningsAck = { acked = it },
                    proposedUnits = 4.0,
                )
            }
        }
        composeRule.onNodeWithText("زدم، ثبت کن").assertIsNotEnabled()
        composeRule.onNodeWithText("هشدارها را خواندم و مطمئنم")
            .assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(true, acked) }
        composeRule.onNodeWithText("زدم، ثبت کن").assertIsEnabled()
    }

    @Test fun freshInstallNavigateExternalSetsNewPinMode() = runBlocking {
        val secrets = IntegrationTest.FakeSecrets().apply { pinHash = SecretRead.Absent }
        val c = makeController(secrets = secrets)
        c.start()
        delay(100)
        assertTrue(secrets.readPinHash() is SecretRead.Absent)
        c.navigateExternal(Destination.DOCTOR_ORDER)
        assertEquals(Destination.MANAGER_PIN, c.state.value.destination)
        assertTrue(c.state.value.manager.pinIsNew)
    }

    @Test fun failedSyncItemsExposeReasonAndRetrySingleItem() = runBlocking {
        val fakeSync = FailedQueueFakeSync(
            items = listOf(
                FailedQueueItem(
                    clientMutationId = "fail-1",
                    action = "addEntry",
                    failedReasonFa = "اعتبار درخواست رد شد.",
                    failedAtMs = lunchClockMs,
                    localEntry = mapOf("kind" to "glucose", "occurredAt" to "2026-01-01T09:00:00Z"),
                ),
            ),
        )
        val c = makeController(
            prefs = IntegrationTest.FakePrefs().apply {
                config = SyncConfigState(endpoint = "https://example.invalid")
            },
            secrets = IntegrationTest.FakeSecrets().apply {
                token = SecretRead.Present("fake-token-000")
            },
            sync = fakeSync,
        )
        c.start()
        delay(150)
        assertEquals(1, c.state.value.pairing.failedItems.size)
        assertEquals("ثبت قند", c.state.value.pairing.failedItems.first().titleFa)
        assertEquals("اعتبار درخواست رد شد.", c.state.value.pairing.failedItems.first().reasonFa)

        c.retryFailed("fail-1")
        delay(150)
        assertEquals(listOf<String?>("fail-1"), fakeSync.retriedIds)
        assertTrue(c.state.value.pairing.failedItems.isEmpty())
    }

    @Test fun managerCanSaveEmergencyCardAndAlarmTimesConsistently() = runBlocking {
        val store = IntegrationTest.FakeStore()
        val c = makeController(store = store)
        c.start()
        delay(100)
        c.unlockManager("123456", "123456")
        delay(100)

        c.saveEmergencyCard(
            doctorName = "دکتر نمونه",
            doctorPhone = "۰۲۱۰۰۰۰۰۰۰۰",
            parentPhone = "۰۹۱۲۰۰۰۰۰۰۰",
            hospital = "بیمارستان نمونه",
            notes = "فقط برای تست",
        )
        delay(100)
        assertEquals("دکتر نمونه", c.state.value.emergency.doctorName)
        assertEquals("02100000000", c.state.value.emergency.doctorPhone)
        assertEquals("09120000000", c.state.value.emergency.familyPhone)
        assertEquals("بیمارستان نمونه", c.state.value.emergency.hospital)

        val updatedAlarms = c.state.value.alarmTimes.copy(
            fastingTime = "07:30",
            bedtimeTime = "22:30",
            nightTime = "03:30",
            nightEnabled = false,
            repeatMinutesFa = "20",
        )
        c.saveAlarmTimes(updatedAlarms)
        delay(100)
        assertEquals("07:30", c.state.value.alarmTimes.fastingTime)
        assertEquals("22:30", c.state.value.alarmTimes.bedtimeTime)
        assertEquals("03:30", c.state.value.alarmTimes.nightTime)
        assertFalse(c.state.value.alarmTimes.nightEnabled)
        assertEquals("۲۰", c.state.value.alarmTimes.repeatMinutesFa)
        assertEquals(null, c.state.value.alarmTimes.errorFa)
    }
}
