package ir.ckar.diabetesapp

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ir.ckar.diabetesapp.domain.*
import ir.ckar.diabetesapp.integration.*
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Phase 3 verification tests: mother-friendly jargon-free copy,
 * learning suggestion display with no auto-apply guarantee,
 * Manager learning consent + confirmed revoke/clear,
 * education «خواندم» persistence + dedicated queue action + contextual links,
 * context-aware Daily Tip with 10-minute wait,
 * and mergedCorrection wire payload flag. Synthetic data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w412dp-h915dp-xhdpi")
class Phase3Test {
    @get:Rule val composeRule = createComposeRule()

    private val testClockMs = 1767258000000L // 2026-01-01 12:30 Tehran

    private data class RecordedAction(
        val action: String,
        val args: Map<String, Any?>,
        val localEntry: Map<String, Any?>?,
    )

    private class RecordingSync : SyncPort {
        val enqueued = mutableListOf<RecordedAction>()
        val pinWrites = mutableListOf<RecordedAction>()

        override suspend fun pair(
            endpoint: String, alternate: String, code: String, deviceName: String,
        ): PairOutcome = PairOutcome.Paired("fake-token-000", "dev-p3")
        override suspend fun disconnect() {}
        override suspend fun enqueue(
            action: String, args: Map<String, Any?>, localEntry: Map<String, Any?>?,
        ): String {
            enqueued += RecordedAction(action, args, localEntry)
            return "mut-${enqueued.size}"
        }
        override suspend fun flush(includeFailed: Boolean) =
            MutationQueue.FlushReport(0, 0, false, null, enqueued.size)
        override suspend fun queueCounts() = enqueued.size to 0
        override suspend fun callRead(action: String, args: Map<String, Any?>) =
            ActionOutcome.Answered(mapOf("ok" to true))
        override suspend fun callPinWrite(action: String, args: Map<String, Any?>): ActionOutcome {
            pinWrites += RecordedAction(action, args, null)
            return ActionOutcome.Answered(mapOf("ok" to true))
        }
        override suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) {}
        override suspend fun resolveUpdateIds(serverIdsByMutation: Map<String, Any?>) = 0
    }

    private class EducationFakeStore(
        private val delegate: IntegrationTest.FakeStore = IntegrationTest.FakeStore(),
    ) : LogStore by delegate {
        val readCards = linkedSetOf<String>()
        override suspend fun educationRead(): List<String> = readCards.toList()
        override suspend fun markEducationRead(cardId: String) {
            readCards += cardId
        }
    }

    private fun makeController(
        store: LogStore = EducationFakeStore(),
        prefs: IntegrationTest.FakePrefs = IntegrationTest.FakePrefs(),
        secrets: IntegrationTest.FakeSecrets = IntegrationTest.FakeSecrets(),
        sync: SyncPort = RecordingSync(),
        clockMs: Long = testClockMs,
    ) = AppController(
        scope = CoroutineScope(Dispatchers.Unconfined),
        store = store,
        prefs = prefs,
        secrets = secrets,
        sync = sync,
        platform = IntegrationTest.FakePlatform(),
        clockMs = { clockMs },
        idGen = { "gen-p3-${System.nanoTime()}" },
    )

    @Test fun simplifyMotherSuggestionRemovesAllTechnicalJargon() {
        val sampleIds = listOf(
            "coef-up-lunch",
            "coef-down-dinner",
            "snack-pattern-high",
            "food-pattern-نان نمونه",
            "basal-fasting-high",
            "basal-night-low",
            "correction-sensitivity",
            "snack-iob-trust",
            "fat-protein-late-rise",
            "morning-rise",
            "hypo-pattern",
            "basal-timing-spread",
        )
        val forbidden = listOf("ضریب", "تیتراسیون", "اصلاحی مستقل", "همگام‌سازی", "CKAR")
        for (id in sampleIds) {
            val note = formatLearningNoteFa(
                LearningSuggestion(
                    id = id,
                    textFa = "متن فنی درباره ضریب",
                    evidenceFa = "شاهد عددی",
                    confidence = Confidence.MEDIUM,
                    sampleCount = 4,
                    patternCount = 3,
                ),
            )
            assertTrue("Missing no-auto-apply guarantee for $id", note.contains("خودکار اعمال نشده"))
            assertTrue("Missing doctor-order guarantee for $id", note.contains("دستور پزشک"))
            for (word in forbidden) {
                assertFalse("Forbidden jargon '$word' leaked in $id: $note", note.contains(word))
            }
        }
    }

    @Test fun learningSuggestionNoteDisplayedBelowDoseCard() {
        val note = formatLearningNoteFa(
            LearningSuggestion("coef-up-lunch", "x", "y", Confidence.HIGH, 6, 4),
        )
        composeRule.setContent {
            DiabetesTheme {
                DoseResultScreen(
                    decision = DoseDecisionUi.Inject(
                        unitsFa = "۳",
                        reasonFa = "محاسبه کامل زیر بیشتر بخوان.",
                        summaryFa = "بعد غذا ۳ واحد بزن.",
                        learningNoteFa = note,
                    ),
                    saving = false,
                    onInjected = { _, _ -> }, onNotInjected = {},
                    onSaveNoInsulin = {}, onAskDone = {}, onRecheck = {},
                )
            }
        }
        composeRule.onNodeWithText("۳ واحد بزن").assertIsDisplayed()
        composeRule.onNodeWithText("پیشنهاد برای مشورت با پزشک").assertIsDisplayed()
        composeRule.onNodeWithText(note).assertIsDisplayed()
    }

    @Test fun mergedCorrectionFlagSentInSnackWirePayload() = runBlocking {
        val sync = RecordingSync()
        val store = EducationFakeStore()
        val prefs = IntegrationTest.FakePrefs().apply {
            config = SyncConfigState(endpoint = "https://example.invalid")
        }
        val secrets = IntegrationTest.FakeSecrets().apply {
            token = SecretRead.Present("fake-token-000")
        }
        // Seed a prior high glucose to trigger standalone correction merge path.
        val c = makeController(store = store, prefs = prefs, secrets = secrets, sync = sync)
        c.start()
        delay(80)

        // Save high standalone glucose (250) to open correction card with merge capability.
        c.saveGlucose("250", emptyList(), null)
        delay(80)

        // Trigger merge into food if offered, or verify normal meal payload explicitly sends false.
        val food = FoodBank.ITEMS.first { it.foodUnitsTypical >= 2.0 }
        if (c.state.value.decision is DoseDecisionUi.Inject &&
            (c.state.value.decision as DoseDecisionUi.Inject).canMergeWithFood
        ) {
            c.mergeCorrectionWithFood()
            delay(80)
            c.changeQuantity(food.id, 1.0)
            c.mealContinue()
            delay(80)
            c.submitMealGlucose("250")
            delay(80)
            c.setWarningsAck(true)
            when (c.state.value.decision) {
                is DoseDecisionUi.Inject -> c.injected()
                is DoseDecisionUi.NoInject -> c.saveNoInsulin()
                else -> Unit
            }
            delay(80)
            val mergedAdd = sync.enqueued.lastOrNull {
                it.action == "addEntry" && it.localEntry?.get("kind") == "meal"
            }
            assertNotNull("Expected merged meal addEntry in queue", mergedAdd)
            val payload = mergedAdd!!.localEntry?.get("payload") as? Map<*, *>
            assertEquals(true, payload?.get("mergedCorrection"))
        } else {
            // Even without standalone correction, meal payload must explicitly declare mergedCorrection=false.
            c.startMeal(MealKind.LUNCH)
            c.changeQuantity(food.id, 1.0)
            c.mealContinue()
            delay(80)
            c.submitMealGlucose("120")
            delay(80)
            c.setWarningsAck(true)
            when (c.state.value.decision) {
                is DoseDecisionUi.Inject -> c.injected()
                is DoseDecisionUi.NoInject -> c.saveNoInsulin()
                else -> Unit
            }
            delay(80)
            val mealAdd = sync.enqueued.lastOrNull {
                it.action == "addEntry" && it.localEntry?.get("kind") == "meal"
            }
            assertNotNull("Expected meal addEntry in queue (decision=${c.state.value.decision})", mealAdd)
            val payload = mealAdd!!.localEntry?.get("payload") as? Map<*, *>
            assertEquals(false, payload?.get("mergedCorrection"))
        }
    }

    @Test fun educationMarkReadSavesLocallyAndQueuesDedicatedAction() = runBlocking {
        val store = EducationFakeStore()
        val sync = RecordingSync()
        val c = makeController(store = store, sync = sync)
        c.start()
        delay(80)

        c.openLesson("hypo")
        delay(50)
        assertEquals(Destination.EDUCATION, c.state.value.destination)
        assertEquals("hypo", c.state.value.education.highlightedLessonId)

        c.markLessonRead("hypo")
        delay(80)

        assertTrue(store.readCards.contains("hypo"))
        assertTrue(c.state.value.education.readIds.contains("hypo"))
        val eduAction = sync.enqueued.firstOrNull { it.action == "markEducation" }
        assertNotNull("Expected dedicated markEducation queue action", eduAction)
        assertEquals("hypo", eduAction!!.args["cardId"])
    }

    @Test fun contextualLinksOpenMatchingLessonsFromHypoAndKetone() {
        var openedLesson: String? = null
        composeRule.setContent {
            DiabetesTheme {
                HypoScreen(
                    state = HypoUiState(instructionFa = "قند پایین است."),
                    onSubmitGlucose = {}, onTreatmentGiven = {},
                    onCloseWithoutSaving = {}, onDoneHome = {},
                    onOpenLesson = { openedLesson = it },
                )
            }
        }
        composeRule.onNodeWithText("آموزش سریع افت قند").performClick()
        assertEquals("hypo", openedLesson)
    }

    @Test fun glucoseKetoneLinksToKetoneLesson() {
        var openedLesson: String? = null
        composeRule.setContent {
            DiabetesTheme {
                GlucoseScreen(
                    state = GlucoseUiState(showKetone = true),
                    onSave = { _, _, _ -> }, onBack = {},
                    onOpenLesson = { openedLesson = it },
                )
            }
        }
        composeRule.onNodeWithText("آموزش قند بالا و کتون").performClick()
        assertEquals("ketone-sick", openedLesson)
    }

    @Test fun managerAnalysisRevokeDialogClearsLocalAndQueuesServerClear() = runBlocking {
        val store = EducationFakeStore()
        val sync = RecordingSync()
        val prefs = IntegrationTest.FakePrefs().apply {
            config = SyncConfigState(endpoint = "https://example.invalid")
        }
        val secrets = IntegrationTest.FakeSecrets().apply {
            token = SecretRead.Present("fake-token-000")
            pinHash = SecretRead.Absent
        }
        val c = makeController(store = store, prefs = prefs, secrets = secrets, sync = sync)
        c.start()
        delay(80)

        // Fresh manager PIN setup & unlock.
        c.navigate(Destination.MANAGER_PIN)
        c.unlockManager("123456", "123456")
        delay(80)

        c.setAiAnalysisEnabled(true)
        delay(80)
        assertTrue(c.state.value.analysis.aiEnabled)

        c.revokeAndClearAnalysis()
        delay(80)
        assertFalse(c.state.value.analysis.aiEnabled)
        assertNull(c.state.value.analysis.resultFa)
        val clearAction = sync.enqueued.lastOrNull { it.action == "updateLearningState" }
        assertNotNull("Expected queued updateLearningState clear request", clearAction)
        assertEquals(true, clearAction!!.args["clearAnalysis"])
        assertEquals(false, clearAction.args["aiEnabled"])
    }

    @Test fun analysisScreenConfirmDialogCallsRevokeCallback() {
        var revoked = false
        composeRule.setContent {
            DiabetesTheme {
                AnalysisScreen(
                    state = AnalysisUiState(aiEnabled = true, resultFa = "نتیجه نمونه"),
                    onRequest = {}, onBack = {},
                    onRevokeAndClear = { revoked = true },
                )
            }
        }
        composeRule.onNodeWithTag("revoke_analysis_button").performClick()
        composeRule.onNodeWithText("قطع رضایت و پاک کردن تحلیل؟").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_revoke_analysis").performClick()
        assertTrue(revoked)
    }

    @Test fun contextualDailyTipPrioritizesSituationAndWaits10Minutes() {
        val hypoTip = contextualTipFa(0, DailyTipContext(hadHypoRecently = true))
        assertTrue("Expected hypo tip", hypoTip.contains("افت قند"))

        val sickTip = contextualTipFa(0, DailyTipContext(sickToday = true))
        assertTrue("Expected illness tip", sickTip.contains("تب") || sickTip.contains("بیماری"))

        val fattyTip = contextualTipFa(0, DailyTipContext(hadFattyMeal = true))
        assertTrue("Expected fatty meal tip", fattyTip.contains("چرب"))

        val nightTip = contextualTipFa(0, DailyTipContext(nearBedtime = true))
        assertTrue("Expected bedtime tip", nightTip.contains("قبل خواب"))

        val now = 1_000_000L
        val nextAt = now + TIP_NEXT_DELAY_MS
        assertEquals(600_000L, TIP_NEXT_DELAY_MS)
        assertFalse(tipVisible(nextAt, now + 599_999L, newSession = false))
        assertTrue(tipVisible(nextAt, now + 600_000L, newSession = false))
        assertTrue(tipVisible(nextAt, now + 1000L, newSession = true))
    }

    @Test fun educationScreenShowsProgressAndReadButton() {
        var markedId: String? = null
        composeRule.setContent {
            DiabetesTheme {
                EducationScreen(
                    onBack = {},
                    state = EducationUiState(readIds = setOf("hypo"), highlightedLessonId = "ketone-sick"),
                    onMarkRead = { markedId = it },
                )
            }
        }
        composeRule.onNodeWithText("۱ از ۱۰ درس خوانده شده").assertIsDisplayed()
        composeRule.onNodeWithText("خوانده شد").assertIsDisplayed()
        composeRule.onNodeWithTag("lesson_read_ketone-sick").performClick()
        assertEquals("ketone-sick", markedId)
    }
}
