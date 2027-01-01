package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.data.migration.buildBackupJson
import ir.ckar.diabetesapp.data.migration.entryFingerprint
import ir.ckar.diabetesapp.data.migration.planRestore
import ir.ckar.diabetesapp.domain.AlarmSlot
import ir.ckar.diabetesapp.domain.normalizeAnalysisFa
import ir.ckar.diabetesapp.domain.normalizeAnalysisSuggestionFa
import ir.ckar.diabetesapp.domain.simpleAnalysisFa
import ir.ckar.diabetesapp.domain.DoseOutcome
import ir.ckar.diabetesapp.domain.DoseSafetyLevel
import ir.ckar.diabetesapp.domain.DoseSafetyReason
import ir.ckar.diabetesapp.domain.doseHardBlockMotherFa
import ir.ckar.diabetesapp.domain.doseHighWarningFa
import ir.ckar.diabetesapp.domain.doseCalculationDetailFa
import ir.ckar.diabetesapp.domain.DailyTipContext
import ir.ckar.diabetesapp.domain.contextualTipFa
import ir.ckar.diabetesapp.domain.dailyTipFa
import ir.ckar.diabetesapp.domain.DueItem
import ir.ckar.diabetesapp.domain.DueKind
import ir.ckar.diabetesapp.domain.homeActionPlan
import ir.ckar.diabetesapp.domain.simpleSuggestionEvidenceFa
import ir.ckar.diabetesapp.domain.simplifyMotherSuggestion
import ir.ckar.diabetesapp.domain.SuggestionFeedback
import ir.ckar.diabetesapp.domain.SuggestionFeedbackAction
import ir.ckar.diabetesapp.domain.visibleSuggestions
import ir.ckar.diabetesapp.domain.rebaseSuggestionFeedbacks
import ir.ckar.diabetesapp.domain.UpdateNoticeAction
import ir.ckar.diabetesapp.domain.updateNoticeAction
import ir.ckar.diabetesapp.domain.frequentFoodChips
import ir.ckar.diabetesapp.domain.pickLearningSuggestionForMeal
import ir.ckar.diabetesapp.domain.RoutineConstants
import ir.ckar.diabetesapp.domain.RoutineEvent
import ir.ckar.diabetesapp.domain.RoutineSettings
import ir.ckar.diabetesapp.domain.computeRoutineSchedule
import ir.ckar.diabetesapp.domain.tehranDayType
import ir.ckar.diabetesapp.domain.FamilyDeviceRole
import ir.ckar.diabetesapp.domain.FamilyMessage
import ir.ckar.diabetesapp.domain.FamilyPresence
import ir.ckar.diabetesapp.domain.customaryAmountOf
import ir.ckar.diabetesapp.domain.customaryUnitOf
import ir.ckar.diabetesapp.domain.PersonalEducationProgress
import ir.ckar.diabetesapp.domain.advanceProfileDailyTip
import ir.ckar.diabetesapp.domain.computeMealGuidance
import ir.ckar.diabetesapp.domain.detectSyncConflicts
import ir.ckar.diabetesapp.domain.serverResolutionSupersedesLocal
import ir.ckar.diabetesapp.domain.educationProfileKey
import ir.ckar.diabetesapp.domain.educationProgressMapFromWire
import ir.ckar.diabetesapp.domain.educationProgressMapToWire
import ir.ckar.diabetesapp.domain.emptyEducationProgress
import ir.ckar.diabetesapp.domain.familyMessageFromMap
import ir.ckar.diabetesapp.domain.familyMessageToMap
import ir.ckar.diabetesapp.domain.markProfileLessonRead
import ir.ckar.diabetesapp.domain.markProfileTipShown
import ir.ckar.diabetesapp.domain.nextRotatingTipIndex
import ir.ckar.diabetesapp.domain.mergeEducationProgressMaps
import ir.ckar.diabetesapp.domain.isFamilyMessageRecipient
import ir.ckar.diabetesapp.domain.mergeFamilyMessages
import ir.ckar.diabetesapp.domain.migrateLegacySharedEducation
import ir.ckar.diabetesapp.domain.minutesToHhMm
import ir.ckar.diabetesapp.domain.nextUnreadMessageFor
import ir.ckar.diabetesapp.domain.pendingClosedBy
import ir.ckar.diabetesapp.domain.glucoseAgeMinutes
import ir.ckar.diabetesapp.domain.mealGlucoseMeasuredAtMs
import ir.ckar.diabetesapp.domain.resolveBasalTimeMs
import ir.ckar.diabetesapp.domain.resolveManualTimeMs
import ir.ckar.diabetesapp.domain.tehranMinutesOfDay
import ir.ckar.diabetesapp.domain.stripMotherJargon
import ir.ckar.diabetesapp.domain.staleBedtimePromptSatisfied
import ir.ckar.diabetesapp.domain.glucoseAdviceSuperseded
import ir.ckar.diabetesapp.domain.hypoSessionRecovered
import ir.ckar.diabetesapp.domain.timeToMinutes
import ir.ckar.diabetesapp.domain.EntryKind
import ir.ckar.diabetesapp.domain.FoodBank
import ir.ckar.diabetesapp.domain.FoodItem
import ir.ckar.diabetesapp.domain.effectiveFoodUnits
import ir.ckar.diabetesapp.domain.unusualFoodAmountsFa
import ir.ckar.diabetesapp.domain.KetoneDecisionInput
import ir.ckar.diabetesapp.domain.KetoneLevel
import ir.ckar.diabetesapp.domain.KetoneReadingLite
import ir.ckar.diabetesapp.domain.KetoneResult
import ir.ckar.diabetesapp.domain.KetoneSymptom
import ir.ckar.diabetesapp.domain.LearningOptions
import ir.ckar.diabetesapp.domain.LogEntry
import ir.ckar.diabetesapp.domain.ManagerSettings
import ir.ckar.diabetesapp.domain.MealKey
import ir.ckar.diabetesapp.domain.NextStepInput
import ir.ckar.diabetesapp.domain.PostMealCorrectionOutcome
import ir.ckar.diabetesapp.domain.RapidDose
import ir.ckar.diabetesapp.domain.SelectedFood
import ir.ckar.diabetesapp.domain.SnackFlowState
import ir.ckar.diabetesapp.domain.calculateDose
import ir.ckar.diabetesapp.domain.computeLearning
import ir.ckar.diabetesapp.domain.decideKetone
import ir.ckar.diabetesapp.domain.decideNextStep
import ir.ckar.diabetesapp.domain.futureStepTitleFa
import ir.ckar.diabetesapp.domain.decidePostMealCorrection
import ir.ckar.diabetesapp.domain.decideStandaloneCorrection
import ir.ckar.diabetesapp.domain.todaySummary
import ir.ckar.diabetesapp.domain.pendingDuplicateWarning
import ir.ckar.diabetesapp.domain.payloadWarningsFa
import ir.ckar.diabetesapp.domain.visiblePendingWarnings
import ir.ckar.diabetesapp.domain.SYNC_FAILED_MOTHER_FA
import ir.ckar.diabetesapp.domain.failedSyncReasonMotherFa
import ir.ckar.diabetesapp.domain.entriesCsv
import ir.ckar.diabetesapp.domain.faNum
import ir.ckar.diabetesapp.domain.displayDatesFa
import ir.ckar.diabetesapp.domain.formatJalaliFa
import ir.ckar.diabetesapp.domain.guardEntryEdit
import ir.ckar.diabetesapp.domain.ActorRole
import ir.ckar.diabetesapp.domain.EntryEditRequest
import ir.ckar.diabetesapp.domain.hypoPlanFa
import ir.ckar.diabetesapp.domain.isoOf
import ir.ckar.diabetesapp.domain.ketoneAdviceFa
import ir.ckar.diabetesapp.domain.lastMeasuredReading
import ir.ckar.diabetesapp.domain.learningDoseInput
import ir.ckar.diabetesapp.domain.parseDecimalInput
import ir.ckar.diabetesapp.domain.parseIsoMs
import ir.ckar.diabetesapp.domain.rangeStats
import ir.ckar.diabetesapp.domain.FOOD_PAGE_SIZE
import ir.ckar.diabetesapp.domain.browseFoods
import ir.ckar.diabetesapp.domain.foodUsageStats
import ir.ckar.diabetesapp.domain.illnessFoodWarning
import ir.ckar.diabetesapp.domain.nextShowCount
import ir.ckar.diabetesapp.domain.paginateFoods
import ir.ckar.diabetesapp.domain.searchFoods
import ir.ckar.diabetesapp.domain.selectedEffectiveFoodUnits
import ir.ckar.diabetesapp.domain.snackFlowMessageFa
import ir.ckar.diabetesapp.domain.snackFlowState
import ir.ckar.diabetesapp.domain.summarizeFatProtein
import ir.ckar.diabetesapp.domain.tehranDayKey
import ir.ckar.diabetesapp.domain.tehranParts
import ir.ckar.diabetesapp.domain.tehranTimeFa
import ir.ckar.diabetesapp.domain.TitrationKind
import ir.ckar.diabetesapp.domain.titrationProposals
import ir.ckar.diabetesapp.domain.coefficientWatch
import ir.ckar.diabetesapp.domain.autoApplyTitrationProposals
import ir.ckar.diabetesapp.domain.titrationAttemptSignature
import ir.ckar.diabetesapp.domain.titrationExplanation
import ir.ckar.diabetesapp.domain.titrationEvidenceForKey
import ir.ckar.diabetesapp.domain.titrationNotificationFa
import ir.ckar.diabetesapp.domain.titrationSimpleReasonFa
import ir.ckar.diabetesapp.domain.simplifyMotherAppliedTitrationFa
import ir.ckar.diabetesapp.domain.KETONE_NO_STRIP_DETAIL_FA
import ir.ckar.diabetesapp.domain.KETONE_NO_STRIP_SHORT_FA
import ir.ckar.diabetesapp.domain.roundingExplanationFa
import ir.ckar.diabetesapp.domain.dueAlarms
import ir.ckar.diabetesapp.domain.upcomingAlarms
import ir.ckar.diabetesapp.domain.validateSettings
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.GetStatePager
import ir.ckar.diabetesapp.sync.Json
import ir.ckar.diabetesapp.sync.PairOutcome
import ir.ckar.diabetesapp.sync.asObject
import ir.ckar.diabetesapp.sync.bool
import ir.ckar.diabetesapp.sync.list
import ir.ckar.diabetesapp.sync.newClientMutationId
import ir.ckar.diabetesapp.sync.num
import ir.ckar.diabetesapp.sync.obj
import ir.ckar.diabetesapp.sync.str
import ir.ckar.diabetesapp.sync.alarmTimesArgs
import ir.ckar.diabetesapp.sync.settingsStampAfterSave
import ir.ckar.diabetesapp.sync.updateSettingsArgs
import ir.ckar.diabetesapp.ui.AlarmPermissionUi
import ir.ckar.diabetesapp.ui.AlarmTimesUiState
import ir.ckar.diabetesapp.ui.AnalysisUiState
import ir.ckar.diabetesapp.ui.AppUiState
import ir.ckar.diabetesapp.ui.Destination
import ir.ckar.diabetesapp.ui.DoctorOrderUiState
import ir.ckar.diabetesapp.ui.DoseDecisionUi
import ir.ckar.diabetesapp.ui.EducationUiState
import ir.ckar.diabetesapp.ui.EmergencyEditUiState
import ir.ckar.diabetesapp.ui.EmergencyUiState
import ir.ckar.diabetesapp.ui.FamilyMessageUi
import ir.ckar.diabetesapp.ui.FamilyMessagesUiState
import ir.ckar.diabetesapp.ui.FailedSyncItemUi
import ir.ckar.diabetesapp.ui.FoodUiItem
import ir.ckar.diabetesapp.ui.GlucoseNeedUi
import ir.ckar.diabetesapp.ui.GlucoseUiState
import ir.ckar.diabetesapp.ui.HomeUiState
import ir.ckar.diabetesapp.ui.HypoUiState
import ir.ckar.diabetesapp.ui.LogEntryUi
import ir.ckar.diabetesapp.ui.ManagerUiState
import ir.ckar.diabetesapp.ui.MealGuidanceUi
import ir.ckar.diabetesapp.ui.MealKind
import ir.ckar.diabetesapp.ui.MealStep
import ir.ckar.diabetesapp.ui.MealUiState
import ir.ckar.diabetesapp.ui.NextStepUi
import ir.ckar.diabetesapp.ui.ExtraTaskUi
import ir.ckar.diabetesapp.ui.FrequentChipUi
import ir.ckar.diabetesapp.ui.LearningSuggestionUi
import ir.ckar.diabetesapp.ui.RoutineSlotUi
import ir.ckar.diabetesapp.ui.TitrationProposalUi
import ir.ckar.diabetesapp.ui.TitrationChangeItemUi
import ir.ckar.diabetesapp.ui.TitrationChangeUiState
import ir.ckar.diabetesapp.ui.PairingUiState
import ir.ckar.diabetesapp.ui.PermissionsUiState
import ir.ckar.diabetesapp.ui.ReportUiState
import ir.ckar.diabetesapp.ui.faDigits
import ir.ckar.diabetesapp.ui.normalizeDigits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/* App controller (ViewModel core): owns AppUiState and every flow.
 * All dose/next-step/ketone/hypo decisions come from domain; this
 * class only gathers inputs, persists entries, queues sync writes and
 * renders domain results. No server address, family name or token is
 * baked in; endpoint/token arrive from manager pairing only. */
class AppController(
    private val scope: CoroutineScope,
    private val store: LogStore,
    private val prefs: PrefsStore,
    private val secrets: SecretStore,
    private val sync: SyncPort,
    private val platform: PlatformPort,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val idGen: () -> String = ::newClientMutationId,
) {
    private val _state = MutableStateFlow(AppUiState())
    val state: StateFlow<AppUiState> = _state.asStateFlow()
    private val _effects = MutableSharedFlow<AppEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<AppEffect> = _effects.asSharedFlow()

    private var entries: List<StoredEntry> = emptyList()
    private var settingsMap: Map<String, Any?>? = null
    private var settingsUpdatedAt: String? = null
    private var settings: ManagerSettings = ManagerSettings()
    private var syncConfig: SyncConfigState = SyncConfigState()
    private var queuePending = 0
    private var queueFailed = 0
    private var cachedFailedItems: List<FailedQueueItem> = emptyList()
    private var loaded = false
    private var managerPin: String? = null // memory only, never persisted
    private var pendingAfterUnlock: Destination? = null
    private var pendingEntryAction: Pair<String, String>? = null // (edit|delete, id)
    private var pendingTitrationKey: String? = null
    /* test57: deterministic doctor rules apply automatically.
       Attempted keys live for this session only: one server call
       per key per session, so a network failure never loops.
       Notice-seen keys persist per phone (prefs) so each applied
       change notifies exactly once on each phone. */
    private val attemptedTitrationKeys = mutableSetOf<String>()
    private var titrationAutoApplyInFlight = false
    private var titrationNoticeSeenKeys: MutableSet<String> =
        mutableSetOf()
    private var managerUnlockedAtMs: Long = 0
    private var glucoseAdviceFa: String? = null
    private var glucoseAdviceSummaryFa: String? = null
    private var glucoseAdviceCritical: Boolean = false
    private var ketonePrompt = false
    private var glucoseAdviceAtMs: Long = 0
    private var glucoseAdviceSourceMs: Long = 0
    /* test49: entry key behind a posted advice/injection
       notification; refresh cancels it once that row closes
       (confirm, merge, delete, or another phone's sync). */
    private var adviceNotificationEntryKey: String? = null
    /* Correction merged into the next food (test13): the separate
       correction card is closed and food+correction round once. */
    private var mergedCorrectionGlucose: Double? = null
    private var mergedCorrectionAtMs: Long = 0L
    /* test38: overlap reduction decided on the correction card;
       merging into food must keep it, not resurrect the formula. */
    private var mergedCorrectionDeductionUnits: Double = 0.0
    private var mergedCorrectionActiveInsulin: Double? = null
    /* test29: identity of the pending correction row behind the
       merged card, so decideMeal can close it on every path
       (including return-home, where mergeCorrectionWithFood never
       ran). */
    private var mergedCorrectionEntryId: String? = null
    /* test47: raw correction from the card (meal coefficient). */
    private var mergedCorrectionRawUnits: Double? = null
    /* test29: base snapshot (fingerprint + server updatedAt when
       known) of synced rows this phone has edited/deleted and not
       yet seen accepted. Pull-before-flush compares the server copy
       against the base: unchanged base = only our edit; changed
       base = simultaneous edit on another phone. */
    private var editBases: MutableMap<String, Pair<String, String?>> =
        mutableMapOf()
    /** A merged correction stays valid for the next food only while
     *  fresh (3 h); an abandoned card must not merge days later. */
    private fun mergedCorrectionFresh(): Boolean =
        mergedCorrectionGlucose != null &&
            now() - mergedCorrectionAtMs in 0..3 * 3600000L
    private fun clearMergedCorrection() {
        mergedCorrectionGlucose = null
        mergedCorrectionEntryId = null
        mergedCorrectionRawUnits = null
        mergedCorrectionDeductionUnits = 0.0
        mergedCorrectionActiveInsulin = null
    }
    private var migrationImportAfterUnlock = false
    private var backupSettingsCandidate: Map<String, Any?>? = null
    private var pinFailures = 0
    private var pinLockUntilMs: Long = 0
    private var reportDays = 14
    private var dailyTipDismissedDay: String? = null
    /* test51: learning-suggestion feedback («با دکتر مطرح شد» /
       «فعلاً نبینم»), stored ONLY on this phone via the existing
       prefs blob (same path as the daily tip). No server change:
       hiding is per-phone, so the other phone still shows the
       suggestion — the safe direction. Documented in the test51
       report; a synced version can replace this blob later. */
    private var suggestionFeedbacks: List<SuggestionFeedback> =
        emptyList()
    /* test51: last app-update version code we notified about
       (this phone only); one notification per version, cleared
       once the installed version catches up. */
    private var lastUpdateNotifiedCode: Long = 0
    private var pendingUpdateNoticeCode: Long = 0
    private var pendingUpdateNoticeSinceMs: Long = 0
    /* test66: live update-download progress for Home. */
    private var updateDownloadPercent: Int? = null
    private var updateDownloadFa: String? = null
    private var updateNoticeClearedFor: Long = -1
    private var lastLearningSuggestion:
        ir.ckar.diabetesapp.domain.LearningSuggestion? = null
    private var tipIndex: Int = 0
    private var tipNextAtMs: Long = 0L
    private var tipSessionFresh: Boolean = true
    private var tipShownIndex: Int? = null
    private var tipShownContextKey: String? = null
    private var tipProfileKey: String? = null
    private var tipReadDayKey: String = ""
    private var tipReadIndices: Set<Int> = emptySet()
    private var tipCycleSeenIndices: Set<Int> = emptySet()
    private var tipLastShownIndex: Int? = null
    private var tipPausedAtMs: Long = 0L
    private var seenTransientNoticeKey: String? = null
    private var educationReadIds: Set<String> = emptySet()
    private var educationProfiles: Map<String, PersonalEducationProgress> = emptyMap()
    private var legacyUnattributedLessonIds: Set<String> = emptySet()
    private var legacyEducationNoteFa: String? = null
    private var highlightedLessonId: String? = null
    private var remoteEditConflictCount: Int = 0
    private var networkOnline: Boolean = true

    // Meal draft
    private var mealKind: MealKind = MealKind.SNACK
    private var foodQuery = ""
    private var foodCategory: String? = null
    /* One page of foods at a time; «نمایش بیشتر» adds a page. Any
     * new search/category starts again from the first page. */
    private var foodShowCount = FOOD_PAGE_SIZE
    private var foodTotalCount = 0
    private val quantities = LinkedHashMap<String, Double>()
    private var customFoodItems: List<FoodItem> = emptyList()
    private val unknownFoodIds = LinkedHashSet<String>()
    private var pendingMealEntryId: String? = null
    private var lastLearnedTimes: Map<String, String> = emptyMap()
    private var lastMealDecisionInput:
        Triple<Double, Long?, Boolean>? = null
    /* C54-06: real recorded glucose when the internal decision
       used a stand-in value (stale low, zero-food). */
    private var lastMealPayloadGlucose: Double? = null
    private var mealIllness = false
    private var mealActivity = false
    private var warningsAck = false
    private var decisionWarnings: List<String> = emptyList()
    private var decisionEntryId: String? = null
    private var lastMealDraftId: String? = null
    private var glucoseManualTimeHhMm: String? = null
    private var mealManualTimeHhMm: String? = null
    private var shownBasalSnapshot: Pair<String, ir.ckar.diabetesapp.domain.EffectiveBasal>? = null
    private fun basalSnapshotKey(day: String): String =
        day + "|" + settings.dose.basalUnits + "|" +
            settings.doctorTitration.enabled + "|" +
            settings.doctorTitration.targetLow + "|" +
            settings.doctorTitration.basalStepUnits + "|" +
            settings.doctorTitration.appliedKeys.hashCode()
    private var familyDeviceRole: FamilyDeviceRole = FamilyDeviceRole.MOTHER
    private var familyRoleExplicit: Boolean = false
    private var familyMessages: List<FamilyMessage> = emptyList()
    private var familyPresence: FamilyPresence = FamilyPresence()
    private var familyReplyToId: String? = null
    private var notifiedFamilyMsgIds: MutableSet<String> = mutableSetOf()
    private var quietSyncInFlight: Boolean = false
    /* test55: last full card/alarm re-derivation; a no-change
       quiet pull still refreshes once a minute so time-based
       due cards appear and stale notifications are swept while
       the app sits open. */
    private var lastRefreshAllMs: Long = 0L

    // Hypo session
    private var hypoReadings: List<Pair<Double, Long>> = emptyList()
    private var hypoStartedAtMs: Long? = null
    private var hypoTreated = false
    /** Retest due anchored to when treatment was given. */
    private var hypoRetestDueMs: Long? = null

    private fun logEntries(): List<LogEntry> = entries.map { it.toLogEntry() }
    private fun now() = clockMs()
    private fun update(f: (AppUiState) -> AppUiState) {
        _state.value = f(_state.value)
    }
    private val busyGuard = java.util.concurrent.atomic.AtomicBoolean(false)
    private val busyMutex = kotlinx.coroutines.sync.Mutex()
    private fun launchBusy(block: suspend () -> Unit) {
        // Serialize, never drop: a tap during a save (e.g. «زدم» right
        // after the warnings tick) queues behind it and still runs.
        scope.launch { withBusy(block) }
    }
    /** test29: same serialisation, awaited — notification actions
        dismiss only after persistence actually finished. */
    private suspend fun withBusy(block: suspend () -> Unit) {
        busyMutex.lock()
        busyGuard.set(true)
        update { it.copy(busy = true) }
        try { block() } catch (e: Exception) {
            update {
                it.copy(noticeFa =
                    "یک خطا پیش آمد؛ ثبت‌های روی گوشی سر جایشان هستند. دوباره تلاش کن.")
            }
        } finally {
            busyGuard.set(false)
            update { it.copy(busy = false) }
            busyMutex.unlock()
        }
    }
    /* Last quick entry answered from a notification, for dedup of
       watch+phone double answers before the row is visible. */
    private var lastNotificationGlucose: Triple<String?, Double, Long>? =
        null
    private fun managerSessionValid(): Boolean {
        if (managerPin == null) return false
        if (now() - managerUnlockedAtMs > 5 * 60_000L) {
            managerPin = null
            return false
        }
        return true
    }

    fun start(destination: Destination = Destination.HOME) {
        scope.launch {
            reload()
            if (destination in managerDestinations) {
                // External Intent destinations never ride an open
                // manager session: always re-gate through PIN.
                managerPin = null
                pendingAfterUnlock = destination
                val pinNew = secrets.readPinHash() is SecretRead.Absent
                update {
                    it.copy(
                        destination = Destination.MANAGER_PIN,
                        manager = it.manager.copy(pinIsNew = pinNew, pinErrorFa = null),
                    )
                }
            } else {
                update { it.copy(destination = destination) }
            }
            // First-run legacy check: token is readable exactly, the
            // old WebView localStorage is not. Warn clearly, offer the
            // safe paths, delete nothing, use no WebView.
            val cfg = syncConfig
            if (!cfg.migrationDone && platform.legacyWebViewPresent() &&
                entries.isEmpty() && cfg.endpoint.isBlank()
            ) {
                update {
                    it.copy(migrationWarningFa =
                        "اگر نسخه قبلی روی گوشی است، آن را حذف نکن؛ هیچ داده‌ای پاک نشده. " +
                        "اول در برنامه قبلی همگام‌سازی کن تا صف خالی شود، بعد از آن فایل پشتیبان بگیر و همین‌جا بازیابی کن. " +
                        "سپس این نسخه برنامه دیابت را با کد جفت‌سازی تازه به سرور وصل کن و دفتر را بررسی کن؛ فقط بعد از اطمینان، نسخه قبلی را حذف کن. " +
                        "توکن جفت‌سازی به‌خاطر تغییر شناسه برنامه خودکار منتقل نمی‌شود.")
                }
            } else if (!cfg.migrationDone && platform.legacyWebViewPresent() &&
                entries.isEmpty()
            ) {
                val tokenNote = if (platform.legacyTokenPresent()) {
                    "توکن جفت‌سازی نسخه قبلی خوانا است و نگه داشته شده؛ فقط آدرس سرور را مدیر باید دوباره وارد کند."
                } else {
                    "توکن خوانایی پیدا نشد؛ جفت‌سازی تازه لازم است."
                }
                update {
                    it.copy(migrationWarningFa =
                        "دفتر و صف نسخه قبلی داخل حافظه وب‌ویو بوده و این نسخه نیتیو نمی‌تواند آن را مستقیم بخواند؛ هیچ داده‌ای پاک نشده و سر جایش می‌ماند. " +
                        "مسیر امن: اگر پیش از ارتقا فایل پشتیبان گرفته‌ای، همین حالا بازیابی کن؛ وگرنه آدرس سرور را وارد کن تا دفتر از سرور بیاید. " +
                        "هشدار مهم: ثبت‌هایی که در نسخه قبلی هنوز ارسال نشده بودند، نه در فایل پشتیبان هستند نه روی سرور؛ پیش از هر ارتقای بعدی اول صف را خالی کن. " +
                        tokenNote)
                }
            }
            if (syncConfig.endpoint.isNotBlank()) {
                syncNowInternal(pull = true)
            }
        }
    }

    suspend fun reload() {
        entries = store.allEntries()
            .sortedByDescending { it.occurredAtMs }
        val (map, updatedAt) = store.settings()
        settingsMap = map
        settingsUpdatedAt = updatedAt
        settings = settingsFromMap(map)
        customFoodItems = runCatching { store.customFoods() }
            .getOrDefault(emptyList()).mapNotNull { customFoodItemOf(it) }
        syncConfig = prefs.syncConfig()
        AppFactory.alternateEndpointCache = syncConfig.alternateEndpoint
        val counts = runCatching { sync.queueCounts() }.getOrDefault(0 to 0)
        queuePending = counts.first; queueFailed = counts.second
        cachedFailedItems = runCatching { sync.failedItems() }.getOrDefault(emptyList())
        restoreHypoSession()
        dailyTipDismissedDay = prefs.blob(DAILY_TIP_KEY)
        suggestionFeedbacks = decodeSuggestionFeedbacks(
            prefs.blob(SUGGESTION_FEEDBACK_KEY)
                ?: prefs.blobSync(SUGGESTION_FEEDBACK_KEY),
        )
        seenTransientNoticeKey = prefs.blob(TRANSIENT_NOTICE_KEY)
        titrationNoticeSeenKeys = (
            prefs.blob(TITRATION_NOTICE_SEEN_KEY)
                ?: prefs.blobSync(TITRATION_NOTICE_SEEN_KEY)
            )?.lineSequence()?.map { it.trim() }
            ?.filter { it.isNotEmpty() }?.toMutableSet()
            ?: mutableSetOf()
        lastUpdateNotifiedCode = (prefs.blob(UPDATE_NOTIFIED_KEY)
            ?: prefs.blobSync(UPDATE_NOTIFIED_KEY))
            ?.toLongOrNull() ?: 0
        pendingUpdateNoticeCode = (prefs.blob(UPDATE_PENDING_KEY)
            ?: prefs.blobSync(UPDATE_PENDING_KEY))
            ?.toLongOrNull() ?: 0
        pendingUpdateNoticeSinceMs =
            (prefs.blob(UPDATE_PENDING_SINCE_KEY)
                ?: prefs.blobSync(UPDATE_PENDING_SINCE_KEY))
                ?.toLongOrNull() ?: 0
        loadRoutineAppliedState()
        loadEditBases()
        loadFamilyState()
        loadEducationProgress()
        loaded = true
        refreshAll()
    }

    /**
     * Notification/watch actions and workers may reach the
     * controller before any Activity loaded it. Acting on empty
     * entries/default settings would mislabel the entry and
     * cancel real alarms, so every external entry point loads
     * first.
     */
    suspend fun ensureLoaded() {
        if (!loaded) reload()
    }

    private suspend fun restoreHypoSession() {
        val raw = prefs.blob(HYPO_KEY) ?: return
        val obj = Json.parseOrNull(raw).asObject() ?: return
        hypoStartedAtMs = obj.num("startedAtMs")?.toLong()
        hypoTreated = obj["treated"] == true
        hypoRetestDueMs = obj.num("retestDueMs")?.toLong()
        hypoReadings = obj.list("readings")?.mapNotNull { item ->
            val m = item.asObject() ?: return@mapNotNull null
            val g = m.num("glucose")
                ?: return@mapNotNull null
            val at = m.num("atMs")?.toLong()
                ?: return@mapNotNull null
            g to at
        } ?: emptyList()
    }

    private suspend fun persistHypoSession() {
        if (hypoStartedAtMs == null) {
            prefs.putBlob(HYPO_KEY, null); return
        }
        prefs.putBlob(HYPO_KEY, Json.stringify(mapOf(
            "startedAtMs" to hypoStartedAtMs,
            "treated" to hypoTreated,
            "retestDueMs" to hypoRetestDueMs,
            "readings" to hypoReadings.map {
                mapOf("glucose" to it.first, "atMs" to it.second, "at" to isoOf(it.second))
            },
        )))
    }

    /* ---------- state production ---------- */


    /**
     * Domain alarms → platform occurrences. Identity is the
     * leading check + its due time, so the same check keeps one
     * پیگیری chain across refreshes, a completed check's
     * occurrence disappears (cancelling chain + notification),
     * and tomorrow's slot is a different occurrence from today's
     * overdue one. Due-now and upcoming views of the same check
     * merge into one occurrence with the union of actions.
     */
    private fun platformAlarms(
        upcoming: List<ir.ckar.diabetesapp.domain.TimedAlarm>,
        due: List<ir.ckar.diabetesapp.domain.DueAlarm>,
    ): List<PlatformAlarm> {
        data class Candidate(
            val baseIds: List<String>, val kind: String,
            val atMs: Long, val titleFa: String, val urgent: Boolean,
        )
        val candidates = due.map {
            Candidate(it.id.split("+"), it.kind, it.atMs, it.titleFa,
                it.urgent)
        } + upcoming.map {
            Candidate(it.id.split("+"), it.kind, it.atMs, it.titleFa,
                it.urgent)
        }
        fun actionKindsOf(baseIds: List<String>): List<String> {
            val out = linkedSetOf<String>()
            for (base in baseIds) {
                when {
                    base == "basal" -> out += "basal"
                    base.startsWith("confirm-") -> out += "confirmInsulin"
                    base.startsWith("hypoRetest") -> out += "hypoRetest"
                    base.startsWith("ketoneRecheck") -> {
                        out += "ketoneRecheck"; out += "glucose"
                    }
                    else -> out += "glucose"
                }
            }
            return out.toList()
        }
        return candidates
            .groupBy { it.baseIds.first() + "@" + it.atMs }
            .map { (occurrenceId, group) ->
                val baseIds = group.flatMap { it.baseIds }.distinct()
                val actionKinds = actionKindsOf(baseIds)
                val kind = when {
                    "hypoRetest" in actionKinds -> "hypoRetest"
                    "confirmInsulin" in actionKinds -> "confirmInsulin"
                    "ketoneRecheck" in actionKinds -> "ketoneRecheck"
                    actionKinds == listOf("basal") -> "basal"
                    else -> group.first().kind.ifBlank { "check" }
                }
                val title = group.maxByOrNull { it.titleFa.length }
                    ?.titleFa ?: "یادآوری"
                val body = buildString {
                    if ("hypoRetest" in actionKinds) {
                        append("قند را دوباره بگیر و عددش را ثبت کن.")
                    }
                    if ("confirmInsulin" in actionKinds) {
                        if (isNotEmpty()) append(' ')
                        append("بگو انسولین را زدی یا نزدی تا دفتر کامل شود.")
                    }
                    if ("glucose" in actionKinds) {
                        if (isNotEmpty()) append(' ')
                        append("قند را بگیر و عددش را همین‌جا یا در برنامه ثبت کن.")
                    }
                    if ("basal" in actionKinds) {
                        if (isNotEmpty()) append(' ')
                        append(
                            if (settings.dose.basalUnits > 0) {
                                "انسولین پایه ${faNum(effectiveBasal().units)} " +
                                    "واحد ساعت ${faDigits(settings.dose.basalTime)} " +
                                    "طبق دستور پزشک؛ بعد از تزریق در برنامه ثبتش کن."
                            } else {
                                "دستور انسولین پایه هنوز در تنظیمات وارد نشده؛ " +
                                    "مدیر خانواده آن را از روی دستور پزشک وارد کند."
                            })
                    }
                }
                    val isUrgent = group.any { it.urgent } ||
                        kind in setOf(
                            "hypoRetest", "confirmInsulin",
                            "ketoneRecheck")
                    val pureRoutine = !isUrgent &&
                        kind in RoutineConstants.ROUTINE_ALARM_KINDS &&
                        actionKinds.none {
                            it in setOf("hypoRetest", "confirmInsulin", "ketoneRecheck")
                        }
                    PlatformAlarm(
                        id = occurrenceId,
                        kind = kind,
                        atMs = group.first().atMs,
                        titleFa = title,
                        bodyFa = body.ifBlank { title },
                        destination = when {
                            "hypoRetest" in actionKinds -> "HYPO"
                            "confirmInsulin" in actionKinds ->
                                "CONFIRM_PENDING"
                            "glucose" in actionKinds -> "GLUCOSE"
                            "basal" in actionKinds -> "BASAL"
                            else -> "HOME"
                        },
                        baseIds = baseIds,
                        actionKinds = actionKinds,
                        urgent = isUrgent,
                        repeatMinutes = if (pureRoutine && settings.routineLearning.enabled) {
                            RoutineConstants.ROUTINE_FOLLOW_UP_MINUTES
                        } else {
                            settings.alarms.repeatMinutes
                        },
                        sound = settings.alarms.sound,
                        vibrate = settings.alarms.vibrate,
                        bypassSilentDnd = settings.alarms.bypassSilentDnd,
                    )
                }
            .sortedBy { it.atMs }
    }

    private var routineAppliedDayKey: String = ""
    private var routineAppliedMinutes: Map<String, Int> = emptyMap()

    private suspend fun loadRoutineAppliedState() {
        val raw = prefs.blob(ROUTINE_STATE_KEY) ?: return
        val lines = raw.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return
        val dayKey = lines.first().trim()
        val parsed = lines.drop(1).mapNotNull { line ->
            val parts = line.split("=")
            if (parts.size != 2) return@mapNotNull null
            val v = parts[1].trim().toIntOrNull() ?: return@mapNotNull null
            parts[0].trim() to v.coerceIn(0, 1439)
        }.toMap()
        routineAppliedDayKey = dayKey
        routineAppliedMinutes = parsed
    }

    private fun persistRoutineAppliedState(dayKey: String, map: Map<String, Int>) {
        if (dayKey == routineAppliedDayKey && map == routineAppliedMinutes) return
        routineAppliedDayKey = dayKey
        routineAppliedMinutes = map
        val encoded = buildString {
            append(dayKey)
            for ((k, v) in map.toSortedMap()) {
                append('\n').append(k).append('=').append(v)
            }
        }
        scope.launch { prefs.putBlob(ROUTINE_STATE_KEY, encoded) }
    }

    fun refreshAll() {
        if (loaded) checkAppUpdateNotice()
        val nowMs = now()
        lastRefreshAllMs = nowMs
        val logs = logEntries()
        /* test55: a hypo recovered and logged on another phone /
           the server closes this phone's local session card too. */
        val hypoStart = hypoStartedAtMs
        if (hypoStart != null && hypoSessionRecovered(
                logs, hypoStart, hypoRetestDueMs,
                settings.hypoMinutes, settings.dose.hypoThreshold,
                nowMs,
            )
        ) {
            hypoStartedAtMs = null; hypoReadings = emptyList()
            hypoTreated = false; hypoRetestDueMs = null
            scope.launch { persistHypoSession() }
        }
        val effectiveRoutineSettings = settings.routineLearning.copy(
            lastAppliedDayKey = routineAppliedDayKey.ifBlank {
                settings.routineLearning.lastAppliedDayKey
            },
            lastAppliedMinutes = routineAppliedMinutes.ifEmpty {
                settings.routineLearning.lastAppliedMinutes
            },
        )
        val routine = computeRoutineSchedule(
            nowMs = nowMs,
            entries = logs,
            alarms = settings.alarms,
            basalTime = settings.dose.basalTime,
            bedtimeTime = settings.alarms.bedtime.time,
            nightTime = settings.nightCheckTime,
            routineSettings = effectiveRoutineSettings,
        )
        persistRoutineAppliedState(
            routine.updatedSettings.lastAppliedDayKey,
            routine.updatedSettings.lastAppliedMinutes,
        )
        val learnedTimes = routine.effectiveAlarmTimes
        lastLearnedTimes = learnedTimes
        val alarms = upcomingAlarms(
            nowMs, settings.alarms, settings.dose.basalTime,
            settings.twoHourMinutes, logs,
            hypoMinutes = settings.hypoMinutes,
            hypoThreshold = settings.dose.hypoThreshold,
            fatProtein = settings.dose.fatProtein,
            hypoStartedAtMs = hypoStartedAtMs,
            nightCheckEnabled = settings.nightCheckEnabled,
            ketoneThreshold = settings.dose.ketoneThreshold,
            ketonePersistenceMinutes = settings.ketonePersistenceMinutes,
            hypoRetestDueMs = hypoRetestDueMs,
            learnedTimes = learnedTimes,
            learnedTimesTomorrow = routine.effectiveAlarmTimesFor(
                tehranDayType(nowMs + 86400000),
            ),
        )
        val due = dueAlarms(
            nowMs, settings.alarms, settings.dose.basalTime,
            settings.twoHourMinutes, logs,
            fatProtein = settings.dose.fatProtein,
            hypoStartedAtMs = hypoStartedAtMs,
            hypoMinutes = settings.hypoMinutes,
            hypoThreshold = settings.dose.hypoThreshold,
            nightCheckEnabled = settings.nightCheckEnabled,
            ketoneThreshold = settings.dose.ketoneThreshold,
            ketonePersistenceMinutes = settings.ketonePersistenceMinutes,
            hypoRetestDueMs = hypoRetestDueMs,
            learnedTimes = learnedTimes,
        )
        platform.scheduleAlarms(platformAlarms(alarms, due))
        val decision = decideNextStep(NextStepInput(
            nowMs = nowMs, entries = logs,
            basalTime = settings.dose.basalTime,
            /* test28: one bedtime everywhere (alarm slot / learned),
               never the stale dose default 22:00. */
            bedtimeTime = learnedTimes["bedtime"]
                ?: settings.alarms.bedtime.time,
            twoHourMinutes = settings.twoHourMinutes,
            nightCheckEnabled = settings.nightCheckEnabled,
            nightCheckTime = settings.nightCheckTime,
            remindNight = settings.remindNight,
            /* test40: per-meal start cards respect their reminder
               switches. Doctor-ordered due cards (basal, two-hour
               correction check, bedtime, night) are NOT hidden by
               a reminder toggle — the toggle only silences the
               alarm, never the clinical step itself. */
            remindBreakfast = settings.alarms.fasting.enabled,
            remindLunch = settings.alarms.beforeLunch.enabled,
            remindSnack = settings.alarms.beforeSnack.enabled,
            remindDinner = settings.alarms.beforeDinner.enabled,
            nextAlarm = alarms.firstOrNull { it.atMs > nowMs },
            nextAlarms = alarms,
            hypoThreshold = settings.dose.hypoThreshold,
            hypoRetestEnabled = settings.alarms.hypoRetestEnabled,
            ketoneThreshold = settings.dose.ketoneThreshold,
            fastingTime = learnedTimes["fasting"]
                ?: settings.alarms.fasting.time,
            fastingEnabled = settings.alarms.fasting.enabled,
            nightAlarmEnabled = settings.alarms.night.enabled,
            lunchTime = learnedTimes["beforeLunch"]
                ?: settings.alarms.beforeLunch.time,
            snackTime = learnedTimes["beforeSnack"]
                ?: settings.alarms.beforeSnack.time,
            dinnerTime = learnedTimes["beforeDinner"]
                ?: settings.alarms.beforeDinner.time,
        ))
        /* test51: ONE main action on Home. Safety extras (hypo /
           ketone recheck, night check) stay fully visible with
           their own button; routine extras fold behind «کار دیگر».
           Hypo-in-progress and pending-insulin cards above this
           are untouched and always expanded. */
        fun dueTaskUi(item: DueItem): ExtraTaskUi = when (item.kind) {
            DueKind.BASAL -> ExtraTaskUi(
                titleFa = "وقت انسولین پایه است",
                whyFa = item.whyFa,
                actionLabelFa = "ثبت انسولین پایه",
                target = Destination.BASAL,
            )
            DueKind.BEDTIME -> ExtraTaskUi(
                titleFa = "قند قبل خواب",
                whyFa = item.whyFa,
                actionLabelFa = "ثبت قند",
                target = Destination.GLUCOSE,
            )
            DueKind.NIGHT -> ExtraTaskUi(
                titleFa = "تست قند شب",
                whyFa = item.whyFa,
                actionLabelFa = "ثبت قند",
                target = Destination.GLUCOSE,
            )
            /* test40: overdue safety recheck card. */
            DueKind.CHECK -> ExtraTaskUi(
                titleFa = item.titleFa ?: decision.dueTitleFa
                    ?: "چک دوباره قند",
                whyFa = item.whyFa,
                actionLabelFa = "ثبت قند",
                target = Destination.GLUCOSE,
            )
            DueKind.TWO_HOUR -> ExtraTaskUi(
                titleFa = "قند دو ساعت بعد غذا",
                whyFa = item.whyFa,
                actionLabelFa = "ثبت قند",
                target = Destination.GLUCOSE,
            )
        }
        /* Hypo/pending top card displaces the primary due card:
           the plan then keeps the primary in the extras so a due
           safety check never vanishes from Home. */
        val actionPlan = homeActionPlan(
            decision,
            primaryDisplaced = hypoStartedAtMs != null ||
                pendingEntry() != null,
        )
        val safetyTasksUi = actionPlan.safetyExtras.map(::dueTaskUi)
        val foldedTasksUi = actionPlan.folded.map(::dueTaskUi)
        val nextUi: NextStepUi = when {
            decision.due.isNotEmpty() -> {
                val primary = actionPlan.primary
                    ?: DueItem(decision.due.first(), "", false)
                val task = dueTaskUi(primary)
                NextStepUi.DueNow(
                    titleFa = task.titleFa,
                    detailFa = when (primary.kind) {
                        DueKind.BASAL -> basalDetailText(nowMs)
                        DueKind.BEDTIME ->
                            "الان قند قبل خواب را بگیر و ثبت کن."
                        DueKind.NIGHT ->
                            "الان قند شب را بگیر و ثبت کن."
                        DueKind.CHECK -> if (
                            decision.dueTitleFa
                                ?.contains("کتون") == true
                        ) {
                            "الان قند و کتون را چک کن و ثبت کن."
                        } else {
                            "الان قند را بگیر و ثبت کن."
                        }
                        DueKind.TWO_HOUR ->
                            "الان قند را بگیر و ثبت کن."
                    },
                    actionLabelFa = task.actionLabelFa,
                    target = task.target,
                    summaryFa = if (primary.kind == DueKind.BASAL) {
                        "انسولین پایه را بزن و همین‌جا ثبت کن."
                    } else null,
                    whyFa = primary.whyFa.takeIf { it.isNotBlank() },
                )
            }
            decision.mealStart != null -> NextStepUi.MealStart(
                meal = mealKindOf(decision.mealStart),
                detailFa = if (decision.mealStart == MealKey.BREAKFAST) {
                    "اول قند ناشتا را بگیر؛ بعد غذای عادی بخورد و مقدارش را انتخاب کن."
                } else {
                    "اول قند قبل غذا را بگیر؛ غذای عادی بدون محدودیت، فقط مقدارش را انتخاب کن تا کربوهیدرات حساب شود."
                },
                summaryFa = if (decision.mealStart == MealKey.BREAKFAST) {
                    "قند ناشتا را بگیر و صبحانه را ثبت کن."
                } else {
                    "خوراکی را انتخاب کن؛ برنامه قدم بعدی را می‌گوید."
                },
                whyFa = decision.whyFa,
            )
            decision.futureAtMs != null -> NextStepUi.Future(
                futureStepTitleFa(decision.futureTitleFa ?: "یادآوری بعدی"),
                tehranTimeFa(decision.futureAtMs),
                decision.futureTomorrow,
                whyFa = decision.whyFa,
            )
            else -> NextStepUi.AllDone
        }
        val last = lastMeasuredReading(logs, nowMs)
        val lastRapid = logs.filter {
            it.kind == EntryKind.MEAL && it.status == "injected" &&
                it.trusted && it.deletedAtMs == null
        }.maxByOrNull { it.occurredAtMs }
        val today = tehranDayKey(nowMs)
        val basalToday = logs.firstOrNull {
            it.kind == EntryKind.BASAL && it.status == "done" &&
                it.trusted && it.deletedAtMs == null &&
                tehranDayKey(it.occurredAtMs) == today
        }
        val pending = pendingEntry()
        val syncConflicts = detectSyncConflicts(
            entries = logs,
            nowMs = nowMs,
            remoteEditConflictCount = remoteEditConflictCount,
        )
        val syncConflictFa = syncConflicts.firstOrNull()?.let { first ->
            if (syncConflicts.size > 1) {
                first.messageFa +
                    " و ${faNum(syncConflicts.size - 1)} مورد دیگر هم هست؛ مدیر همه را بررسی کند."
            } else first.messageFa
        }
        val syncWarn = when {
            queueFailed > 0 ->
                "${faNum(queueFailed)} ثبت هنوز روی سرور ذخیره نشده. مدیر از بخش تنظیمات بررسی کند."
            !networkOnline && syncConfig.endpoint.isNotBlank() && queuePending > 0 ->
                "اینترنت قطع است؛ ${faNum(queuePending)} ثبت روی گوشی امن است و با وصل شدن خودکار فرستاده می‌شود."
            !networkOnline && syncConfig.endpoint.isNotBlank() ->
                "اینترنت قطع است؛ ثبت‌های جدید روی گوشی می‌ماند و بعداً خودکار فرستاده می‌شود."
            queuePending > 0 ->
                "${faNum(queuePending)} ثبت در صف ارسال است و خودکار فرستاده می‌شود."
            /* test65: a recorded sync error gets its own simple
               card with a copy-details button (below), not this
               raw warning line. */
            syncConfig.lastSyncErrorFa != null -> null
            settingsMap != null && settingsMap?.obj("doctorTitration") == null &&
                kotlin.math.abs(settings.fixedCoefficient - 1.5) < 1e-9 &&
                syncConfig.endpoint.isNotBlank() ->
                "مدیر یک بار دستور پزشک را با رمز ذخیره کند تا روی سرور هم یکی شود."
            syncConfig.endpoint.isBlank() ->
                "این گوشی هنوز به سرور وصل نیست؛ ثبت‌ها فعلاً فقط روی همین گوشی ذخیره می‌شوند."
            else -> null
        }
        val proposals = titrationProposals(
            logs, settings.dose, settings.fixedCoefficient,
            settings.doctorTitration, nowMs,
        )
        val coeffWatch = coefficientWatch(
            logs, settings.dose, settings.fixedCoefficient,
            settings.doctorTitration, nowMs,
        )
        val hadGlucoseAdvice = glucoseAdviceFa != null
        if (glucoseAdviceFa != null &&
            nowMs - glucoseAdviceAtMs > 6 * 3600_000L
        ) { glucoseAdviceFa = null; glucoseAdviceSummaryFa = null; glucoseAdviceCritical = false; ketonePrompt = false }
        /* test40: one bedtime everywhere (learned/alarm slot),
           never the stale dose default — same rule as test28
           for the next-step card, now also for the stale-prompt
           sweep and the daily-tip context. */
        val bedtimeMinutes = timeToMinutes(
            learnedTimes["bedtime"] ?: settings.alarms.bedtime.time,
        ) ?: 1320
        if (staleBedtimePromptSatisfied(
                logs, nowMs, bedtimeMinutes, glucoseAdviceFa,
            )
        ) { glucoseAdviceFa = null; glucoseAdviceSummaryFa = null; glucoseAdviceCritical = false; ketonePrompt = false }
        if (staleBedtimePromptSatisfied(
                logs, nowMs, bedtimeMinutes, _state.value.noticeFa,
            )
        ) update { it.copy(noticeFa = null) }
        if (glucoseAdviceFa != null && glucoseAdviceSourceMs > 0 &&
            logs.none {
                it.deletedAtMs == null && it.kind == EntryKind.GLUCOSE &&
                    kotlin.math.abs(it.occurredAtMs - glucoseAdviceSourceMs) <= 120000
            }
        ) {
            glucoseAdviceFa = null; glucoseAdviceSummaryFa = null; glucoseAdviceCritical = false
            ketonePrompt = false
        }
        if (glucoseAdviceSuperseded(logs, glucoseAdviceAtMs, nowMs)) {
            glucoseAdviceFa = null; glucoseAdviceSummaryFa = null; glucoseAdviceCritical = false
            ketonePrompt = false
        }
        /* test48: the one-shot advice NOTIFICATION dies with the
           advice. A newer reading (this phone or synced) must not
           leave «correction needed» sitting in the shade. */
        if (hadGlucoseAdvice && glucoseAdviceFa == null) {
            runCatching { platform.cancelAdvice() }
        }
        /* test49: injection-advice notification dies with its
           row, even though it never set glucoseAdviceFa. */
        val adviceKey = adviceNotificationEntryKey
        if (adviceKey != null) {
            val row = logs.firstOrNull {
                it.key == adviceKey || it.id == adviceKey
            }
            if (row == null || row.deletedAtMs != null ||
                row.status != "pending" ||
                row.pendingClosedBy(logs) != null
            ) {
                adviceNotificationEntryKey = null
                runCatching { platform.cancelAdvice() }
            }
        }
        val basalReturnFa = run {
            val applied = settings.doctorTitration.appliedKeys
                .lastOrNull { it.startsWith("basal-down:") }
            val segs = applied?.split(":") ?: emptyList()
            val appliedDay = segs.getOrNull(2)
            val parts = segs.lastOrNull()?.split("->")
            /* New keys encode from->to; legacy keys
               (basal-down:<uuid>:<day>) derive the return target as
               current basal + one step. */
            val from = parts?.getOrNull(0)?.toDoubleOrNull()
                ?: if (applied != null) {
                    settings.dose.basalUnits +
                        settings.doctorTitration.basalStepUnits
                } else null
            if (from != null && settings.dose.basalUnits < from &&
                appliedDay != null && appliedDay < tehranDayKey(nowMs)
            ) {
                "پایه دیروز کم شده بود؛ مقدار همیشگی ${faNum(from)} واحد بود. برای برگشتن به آن با دکتر صحبت کنید."
            } else null
        }
        val pendingWarningsRaw =
            payloadWarningsFa(pending?.payload?.get("warningsFa"))
        /* test38: a pending two-hour correction does not warn
           duplicate against its own meal dose. */
        val pendingDuplicate = pending?.let { pe ->
            pendingDuplicateWarning(
                pe.toLogEntry(), logs, settings.dose.duplicateHours,
            )
        } ?: false
        /* test63: no repeated warning text on the confirm card. */
        val pendingWarnings = visiblePendingWarnings(
            pendingWarningsRaw, pendingDuplicate)
        val summary = todaySummary(
            logs, nowMs, settings.dose.snackRule.insulinDurationHours,
            simpleForMother = familyRoleExplicit &&
                familyDeviceRole == FamilyDeviceRole.MOTHER,
        )
        val todayKey = tehranDayKey(nowMs)
        val nowMinOfDay = ir.ckar.diabetesapp.domain.tehranMinutesOfDay(nowMs)
        val tipContext = DailyTipContext(
            hadHypoRecently = hypoStartedAtMs != null || logs.any {
                it.deletedAtMs == null &&
                    (it.kind == EntryKind.HYPO ||
                        ((it.glucose ?: Double.POSITIVE_INFINITY) < settings.dose.hypoThreshold)) &&
                    nowMs - it.occurredAtMs in 0..86_400_000L
            },
            sickToday = logs.any {
                it.deletedAtMs == null &&
                    tehranDayKey(it.occurredAtMs) == todayKey &&
                    (it.sickDay || it.snackContext.illness || it.snackContext.fever)
            },
            hadHighGlucose = logs.any {
                it.deletedAtMs == null &&
                    nowMs - it.occurredAtMs in 0..43_200_000L &&
                    (it.glucose ?: 0.0) >= settings.dose.ketoneThreshold
            },
            hadFattyMeal = logs.any {
                it.deletedAtMs == null &&
                    it.kind == EntryKind.MEAL &&
                    nowMs - it.occurredAtMs in 0..28_800_000L &&
                    (it.snackContext.highFatProtein || it.fatProtein?.high == true)
            },
            nearBedtime = (bedtimeMinutes - nowMinOfDay) in -30..90,
            glucoseFalling = run {
                val readings = logs.filter {
                    it.deletedAtMs == null && it.glucose != null &&
                        nowMs - it.occurredAtMs in 0..14_400_000L
                }.sortedBy { it.occurredAtMs }
                readings.size >= 2 &&
                    (readings.last().glucose ?: 0.0) <
                    (readings[readings.size - 2].glucose ?: 0.0) - 20
            },
            glucoseRising = run {
                val readings = logs.filter {
                    it.deletedAtMs == null && it.glucose != null &&
                        nowMs - it.occurredAtMs in 0..14_400_000L
                }.sortedBy { it.occurredAtMs }
                readings.size >= 2 &&
                    (readings.last().glucose ?: 0.0) >
                    (readings[readings.size - 2].glucose ?: 0.0) + 20
            },
            hadActivity = logs.any {
                it.deletedAtMs == null &&
                    tehranDayKey(it.occurredAtMs) == todayKey &&
                    it.snackContext.activity
            },
            hadFoodToday = logs.any {
                it.deletedAtMs == null && it.kind == EntryKind.MEAL &&
                    tehranDayKey(it.occurredAtMs) == todayKey
            },
            hadCorrection = logs.any {
                it.deletedAtMs == null &&
                    nowMs - it.occurredAtMs in 0..43_200_000L &&
                    (it.isPostMealCorrection ||
                        it.dosePurpose == ir.ckar.diabetesapp.domain.LogEntry.STANDALONE_CORRECTION_PURPOSE)
            },
        )
        /* test57: deterministic doctor rules — auto-apply via the
           server, one notification per applied key per phone,
           plain home card with exact values, explanation page
           items. BASAL_DOWN is already in effect today. */
        if (loaded) {
            maybeAutoApplyTitration(proposals)
            notifyTitrationChangesIfNeeded(proposals, nowMs)
        }
        val lastApplied = settings.doctorTitration.lastApplied
        val appliedFresh = lastApplied != null &&
            lastApplied.atMs > 0 &&
            nowMs - lastApplied.atMs in 0..3L * 24 * 3600 * 1000 &&
            proposals.none { it.key == lastApplied.key }
        val titrationCard = when {
            pending != null -> null
            proposals.isNotEmpty() || coeffWatch != null ->
                ir.ckar.diabetesapp.domain.simplifyMotherTitrationFa(
                    proposals.firstOrNull(), coeffWatch,
                )
            appliedFresh ->
                simplifyMotherAppliedTitrationFa(lastApplied!!)
            else -> null
        }
        val titrationTitle = when {
            proposals.firstOrNull()?.kind ==
                TitrationKind.BASAL_DOWN ->
                "انسولین پایه امروز کمتر است"
            proposals.firstOrNull()?.kind ==
                TitrationKind.BASAL_UP ->
                "انسولین پایه بیشتر می‌شود"
            proposals.firstOrNull()?.kind ==
                TitrationKind.COEFFICIENT_UP ->
                "انسولین سریع‌اثر بیشتر می‌شود"
            proposals.firstOrNull()?.kind ==
                TitrationKind.COEFFICIENT_DOWN ->
                "انسولین سریع‌اثر کمتر می‌شود"
            coeffWatch != null -> "مقدار انسولین؛ زیر نظر"
            appliedFresh -> "مقدار انسولین عوض شد"
            else -> "بررسی مقدار انسولین"
        }
        val titrationItems = buildList {
            proposals.forEach { proposal ->
                add(titrationExplanation(
                    key = proposal.key, kind = proposal.kind,
                    fromValue = proposal.fromValue,
                    toValue = proposal.toValue,
                    reasonFa = proposal.reasonFa,
                    evidence = proposal.evidence,
                    rule = settings.doctorTitration,
                    nowMs = nowMs,
                ))
            }
            if (coeffWatch != null &&
                proposals.none {
                    it.kind == TitrationKind.COEFFICIENT_UP
                }
            ) {
                add(titrationExplanation(
                    key = "coeff-watch:" +
                        coeffWatch.readingKeys.joinToString(":"),
                    kind = TitrationKind.COEFFICIENT_UP,
                    fromValue = coeffWatch.fromCoefficient,
                    toValue = coeffWatch.toCoefficient,
                    reasonFa = coeffWatch.detailFa,
                    evidence = coeffWatch.evidence,
                    rule = settings.doctorTitration,
                    nowMs = nowMs,
                    statusOverrideFa = if (
                        coeffWatch.heldForFeverAndBasal
                    ) {
                        "فعلاً عوض نمی‌شود تا اثر تب/بیماری یا " +
                            "تغییر پایه با آن قاطی نشود."
                    } else {
                        "هنوز عوض نشده است. اگر این وعده هم دو " +
                            "ساعت بعد بالا بماند، برنامه خودش " +
                            "اعمال می‌کند و خبر می‌دهد."
                    },
                    sinceOverrideFa =
                        "اگر وعده بعد هم بالا بماند، از وعده بعد از آن",
                    titleOverrideFa =
                        "انسولین سریع‌اثر زیر نظر است",
                    reasonOverrideFa =
                        "قند دو ساعت بعد غذا " +
                            "${faNum(coeffWatch.streak)} نوبت پشت " +
                            "سر هم بالای " +
                            "${faNum(settings.doctorTitration.targetHigh)} " +
                            "بوده است.",
                ))
            }
            if (lastApplied != null &&
                proposals.none { it.key == lastApplied.key }
            ) {
                add(titrationExplanation(
                    key = lastApplied.key, kind = lastApplied.kind,
                    fromValue = lastApplied.fromValue,
                    toValue = lastApplied.toValue,
                    reasonFa = lastApplied.reasonFa,
                    evidence = titrationEvidenceForKey(
                        logs, lastApplied.key,
                        settings.doctorTitration, nowMs,
                    ),
                    rule = settings.doctorTitration,
                    appliedAtMs = lastApplied.atMs
                        .takeIf { it > 0 },
                    nowMs = nowMs,
                ))
            }
        }
        val syncBtn = ir.ckar.diabetesapp.domain.syncButtonState(
            paired = syncConfig.endpoint.isNotBlank() &&
                secrets.readToken() is SecretRead.Present,
            syncing = _state.value.pairing.busy,
            queuePending = queuePending,
            queueFailed = queueFailed,
            hasSyncError = syncConfig.lastSyncErrorFa != null,
            lastSyncAtMs = syncConfig.lastSyncAtMs,
        )
        val home = HomeUiState(
            dateFa = formatJalaliFa(nowMs),
            nextStep = if (loaded) nextUi else NextStepUi.Loading,
            lastGlucoseFa = last?.let { faNum(it.value) },
            lastGlucoseTimeFa = last?.let { tehranTimeFa(it.measuredAtMs) },
            lastRapidFa = lastRapid?.let {
                "${faNum(it.actualUnits ?: it.finalUnits ?: 0.0)} واحد — ساعت ${tehranTimeFa(it.occurredAtMs)}"
            },
            basalTodayFa = basalToday?.let {
                "${faNum(it.basalUnits ?: settings.dose.basalUnits)} واحد — ساعت ${tehranTimeFa(it.occurredAtMs)}"
            },
            pendingConfirmFa = pending?.takeUnless {
                it.payload["deferredPending"] == true &&
                    (it.payload.num("pendingRemindAtMs") ?: 0.0) > nowMs
            }?.let { pendingDetail(it) },
            // test35: server appUpdate is live (own server, sha+signature
            // verified by downloader); show the update card.
            updateAvailableFa = run {
                val upd = settingsMap?.obj("appUpdate")
                val code = upd?.num("versionCode")?.toLong() ?: 0
                if (code > platform.appVersionCode() && code > 0) {
                    "نسخه تازه برنامه آماده است" +
                        (upd?.str("versionName")?.let { " ($it)" } ?: "") +
                        ". برای گرفتن و نصبش بزن؛ نصب با تأیید خودت انجام می‌شود."
                } else null
            },
            updateDownloadPercent = updateDownloadPercent,
            updateDownloadFa = updateDownloadFa,
            hypoInProgress = hypoStartedAtMs != null,
            // Rotating contextual tip. U54-12: the shown tip
            // changes ONLY on «خواندم» or a new Tehran day (the
            // day key IS the contextKey) — never merely because
            // the app was reopened or the situation shifted.
            // The context still shapes WHICH tip is picked at
            // each rotation point.
            dailyTipFa = if (!loaded) null else run {
                val contextKey = todayKey
                if (tipShownIndex == null ||
                    contextKey != tipShownContextKey
                ) {
                    val readToday = if (tipReadDayKey == todayKey)
                        tipReadIndices else emptySet()
                    val idx = nextRotatingTipIndex(
                        tipContext, readToday,
                        tipCycleSeenIndices, tipLastShownIndex,
                    )
                    tipShownIndex = idx
                    tipShownContextKey = contextKey
                    recordTipShown(idx, nowMs)
                }
                tipShownIndex?.let {
                    ir.ckar.diabetesapp.domain.tipAtIndex(it)
                }
            },
            /* test38: while a dose is pending confirmation, the
               titration card waits — one decision at a time.
               test57: deterministic rules never need a manager. */
            titrationFa = titrationCard?.second,
            titrationSummaryFa = titrationCard?.first,
            titrationNeedsManager = false,
            titrationTitleFa = titrationTitle,
            basalReturnFa = basalReturnFa,
            glucoseAdviceFa = glucoseAdviceFa,
            glucoseAdviceSummaryFa = glucoseAdviceSummaryFa,
            glucoseAdviceCritical = glucoseAdviceCritical,
            ketonePrompt = ketonePrompt,
            syncWarningFa = syncWarn?.let(::stripMotherJargon),
            syncButtonEnabled = syncBtn.enabled,
            syncButtonLabelFa = syncBtn.labelFa,
            syncErrorFa = syncConfig.lastSyncErrorFa?.let {
                if (syncConfig.endpoint.isBlank()) {
                    "این گوشی به سرور وصل نیست؛ ثبت‌ها روی گوشی " +
                        "امن‌اند. مدیر باید گوشی را وصل کند."
                } else {
                    "همگام‌سازی نشد. ثبت‌ها روی گوشی امن‌اند؛ " +
                        "اینترنت را چک کن و دکمه «همگام‌سازی» را بزن. " +
                        "اگر ماند، جزئیات خطا را کپی کن و برای مدیر بفرست."
                }
            },
            syncErrorDetailsFa = syncConfig.lastSyncErrorFa?.let {
                ir.ckar.diabetesapp.domain
                    .sanitizedSyncErrorDetails(
                        timeFa = "${formatJalaliFa(nowMs, false)} " +
                            "ساعت ${tehranTimeFa(nowMs)}",
                        endpoint = syncConfig.endpoint,
                        errorFa = it,
                        queuePending = queuePending,
                        queueFailed = queueFailed,
                        appVersionCode = platform.appVersionCode(),
                    )
            },
            syncConflictFa = syncConflictFa,
            injectionWarningFa = summary.injectionWarningFa,
            safetyTasks = if (loaded) safetyTasksUi else emptyList(),
            foldedTasks = if (loaded) foldedTasksUi else emptyList(),
            familyMessage = nextUnreadMessageFor(familyMessages, familyDeviceRole, syncConfig.deviceId, familyRoleExplicit)?.let { msg ->
                FamilyMessageUi(
                    id = msg.id,
                    targetLabelFa = msg.targetRole.labelFa,
                    bodyFa = msg.bodyFa,
                    timeFa = tehranTimeFa(msg.displayAtMs),
                    receiptFa = msg.receiptFa(),
                    seen = false,
                    senderLabelFa = msg.senderLabelFa,
                    senderRoleWire = msg.senderRole?.wire,
                    replyToId = msg.replyToId,
                    replyToBodyFa = familyMessages
                        .firstOrNull { it.id == msg.replyToId }?.bodyFa,
                    isOwn = false,
                    canReply = msg.senderRole != null,
                )
            },
        )
        /* J1: sync state is a persistent home card, never a
           one-shot snackbar. Clear any legacy seen-key so an old
           latch can never mute a future warning. */
        if (seenTransientNoticeKey != null) {
            seenTransientNoticeKey = null
            scope.launch { prefs.putBlob(TRANSIENT_NOTICE_KEY, null) }
        }
        val lastSyncMs = syncConfig.lastSyncAtMs
        platform.updateWidget(
            ir.ckar.diabetesapp.platform.WidgetSnapshot(
                dateFa = formatJalaliFa(nowMs),
                nextStepTitleFa = when {
                    hypoStartedAtMs != null -> "ادامه افت قند"
                    pending != null -> "انسولین را زدی؟"
                    else -> when (nextUi) {
                        is NextStepUi.DueNow -> nextUi.titleFa
                        is NextStepUi.MealStart -> "وقت ${nextUi.meal.labelFa} است"
                        is NextStepUi.Future -> nextUi.titleFa
                        NextStepUi.AllDone -> "همه‌چیز انجام شده"
                        NextStepUi.Loading -> "قدم بعدی"
                    }
                },
                nextStepDetailFa = when {
                    hypoStartedAtMs != null ->
                        "افت قند ناتمام است. اول همین را تمام کن."
                    pending != null -> "یک انسولین تأیید نشده داری؛ برنامه را باز کن."
                    else -> when (nextUi) {
                        is NextStepUi.DueNow -> nextUi.detailFa
                        is NextStepUi.MealStart -> nextUi.detailFa
                        is NextStepUi.Future ->
                            "ساعت ${nextUi.timeFa}${if (nextUi.tomorrow) " فردا" else ""}"
                        NextStepUi.AllDone -> "خیالت راحت."
                        NextStepUi.Loading -> "برنامه را باز کن."
                    }
                },
                nextStepDestination = when {
                    hypoStartedAtMs != null -> Destination.HYPO.name
                    pending != null -> Destination.CONFIRM_PENDING.name
                    nextUi is NextStepUi.DueNow -> nextUi.target.name
                    nextUi is NextStepUi.MealStart -> Destination.MEAL.name
                    else -> Destination.HOME.name
                },
                nextStepMeal = (nextUi as? NextStepUi.MealStart)?.meal?.name,
                urgent = hypoStartedAtMs != null || pending != null ||
                    due.isNotEmpty(),
                lastGlucoseFa = last?.let {
                    "${faNum(it.value)} — ساعت ${tehranTimeFa(it.measuredAtMs)}"
                },
                nextBasalFa = when {
                    settings.dose.basalUnits <= 0.0 -> "دستور پایه وارد نشده"
                    basalToday != null ->
                        "فردا ساعت ${faDigits(settings.dose.basalTime)}"
                    else -> "امروز ساعت ${faDigits(settings.dose.basalTime)}"
                },
                syncFa = when {
                    queueFailed > 0 ->
                        "${faNum(queueFailed)} ثبت روی سرور ذخیره نشده"
                    queuePending > 0 ->
                        "${faNum(queuePending)} ثبت در صف ارسال"
                    syncConfig.endpoint.isBlank() -> "فقط روی همین گوشی"
                    lastSyncMs != null ->
                        "ذخیره شد — ${formatJalaliFa(lastSyncMs, false)}" +
                            " ساعت ${tehranTimeFa(lastSyncMs)}"
                    else -> "وصل است؛ هنوز ذخیره نشده"
                },
                updatedFa = "${formatJalaliFa(nowMs, false)} ساعت ${tehranTimeFa(nowMs)}",
            )
        )
        update { st ->
            st.copy(
                home = home.copy(alarmWarningFa = st.home.alarmWarningFa, alarmPermissions = st.home.alarmPermissions),
                pendingWarningsFa = pendingWarnings,
                pendingDuplicateWarning = pendingDuplicate,
                pendingProposedUnits = pending?.toLogEntry()
                    ?.let { it.finalUnits ?: it.actualUnits },
                pendingStoredDuplicateReason =
                    (pending?.payload?.get("duplicateReason")
                        as? String)?.trim() ?: "",
                meal = mealUiState(),
                logEntries = logUiEntries(st.logShowDeleted, logLimit),
                logHasMore = entries.count {
                    st.logShowDeleted || it.deletedAtIso == null
                } > logLimit,
                report = reportUiState(),
                titrationChange = TitrationChangeUiState(
                    items = titrationItems.map { item ->
                        TitrationChangeItemUi(
                            key = item.key,
                            titleFa = item.titleFa,
                            insulinFa = item.insulinFa,
                            fromToFa = item.fromToFa,
                            statusFa = item.statusFa,
                            sinceFa = item.sinceFa,
                            reasonFa = item.reasonFa,
                            evidenceLinesFa = item.evidenceLinesFa,
                            ruleFa = item.ruleFa,
                        )
                    },
                ),
                doctorOrder = st.doctorOrder.copy(
                    coefficientFa = st.doctorOrder.coefficientFa
                        .ifBlank { faDigits(trimNum(settings.fixedCoefficient)) },
                    correctionThresholdFa = st.doctorOrder
                        .correctionThresholdFa.ifBlank {
                            faDigits(trimNum(settings.dose.threshold))
                        },
                    basalUnitsFa = st.doctorOrder.basalUnitsFa
                        .ifBlank { faDigits(trimNum(settings.dose.basalUnits)) },
                    basalTimeFa = st.doctorOrder.basalTimeFa
                        .ifBlank { faDigits(settings.dose.basalTime) },
                    ruleFa = "هدف ${faNum(settings.doctorTitration.targetLow)} تا ${faNum(settings.doctorTitration.targetHigh)}؛ ضریب غذا و اصلاحی ${faNum(settings.fixedCoefficient, 1)}؛ اصلاحی فقط بالای ${faNum(settings.dose.threshold)} با فرمول (قند−۱۵۰)÷۱۰۰×ضریب، همراه انسولین همان غذا و بعد غذا؛ اگر قند دو ساعت بعد صبحانه/ناهار/شام بالای ${faNum(settings.dose.threshold)} بود، اصلاحی با همان فرمول دوباره با انسولین سریع تزریق شود، ولی برای همان وعده فقط یک بار و نه پشت سر هم؛ این اصلاحی دو ساعت بعد شام در شب هم هست و با چک قبل خواب یکی نیست. پایه ${faNum(settings.dose.basalUnits)} واحد ساعت ${faDigits(settings.dose.basalTime)}. قاعده‌های قطعی پزشک را برنامه خودش اعمال می‌کند و همان موقع به هر دو گوشی خبر می‌دهد؛ تأیید مدیر یا رمز لازم نیست و با زدن روی خبر، دلیل و قندهای دقیق دیده می‌شود. ناشتای بالای ${faNum(settings.doctorTitration.targetHigh)} دو روز پشت سر هم: پایه +${faNum(settings.doctorTitration.basalStepUnits)} خودکار؛ ناشتای زیر ${faNum(settings.doctorTitration.targetLow)} حتی یک روز پیش از ثبت پایه: همان روز پایه −${faNum(settings.doctorTitration.basalStepUnits)} و پله پایه خودکار؛ قند پایین غیرناشتا (چک شب، قبل خواب یا دو ساعت بعد غذا) به‌تنهایی پایه را کم نمی‌کند؛ قند دو ساعت بعد غذا بالای ${faNum(settings.doctorTitration.targetHigh)} دو نوبت پشت سر هم: برنامه هشدار می‌دهد و اگر وعده بعد هم بالای مرز ماند، ضریب پلکانی ${settings.doctorTitration.coefficientSteps.joinToString(" ← ") { faNum(it, 1) }} خودکار از وعده بعد اعمال می‌شود؛ شمارش از تغییر ضریب است و وعده‌های ضریب قبلی شمرده نمی‌شوند. قند دو ساعت بعد غذا زیر ${faNum(settings.doctorTitration.targetLow)} حتی یک وعده: ضریب یک پله کمتر خودکار از وعده بعد. گرد کردن دوز به نزدیک‌ترین واحد است: کسر کمتر از نیم به پایین و بیشتر از نیم به بالا (دستور پزشک)؛ کسر دقیقاً نیم طبق قاعده خانواده است (نه پزشک): قند بالای ۱۸۰ به بالا و وگرنه به پایین. اصلاحی مستقل بیرون از وعده و بیرون از چک دو ساعت بعد غذا (از جمله چک دو ساعت بعد شام در شب) در متن دستور پزشک نیست و نیاز به تصمیم خانواده/تیم درمان دارد. اگر قند پایین رفت، یک چیز شیرین داده شود. توالی چک: ناشتا، قبل غذا، دو ساعت بعد غذا، قبل خواب و ساعت ۰۳:۰۰. غذا محدود نمی‌شود؛ غذای عادی خورده شود و کربوهیدراتش حساب و انسولینش تزریق شود.",
                    proposals = proposals.map {
                        TitrationProposalUi(it.key, it.reasonFa, when (it.kind) {
                            TitrationKind.BASAL_DOWN -> "کاهش پایه همان روز"
                            TitrationKind.BASAL_UP -> "افزایش پایه"
                            TitrationKind.COEFFICIENT_UP -> "افزایش ضریب"
                            TitrationKind.COEFFICIENT_DOWN -> "کاهش ضریب"
                        })
                    },
                ),
                pairing = pairingUiState(st.pairing),
                emergency = EmergencyUiState(
                    doctorName = settingsMap?.obj("emergency")?.str("doctorName")?.takeIf { it.isNotBlank() },
                    doctorPhone = (settingsMap?.obj("emergency")
                        ?.str("doctorPhone") ?: settingsMap?.str("doctorPhone"))
                        ?.takeIf { it.isNotBlank() },
                    familyPhone = (settingsMap?.obj("emergency")
                        ?.str("parentPhone")
                        ?: settingsMap?.str("familyPhone"))
                        ?.takeIf { it.isNotBlank() },
                    hospital = settingsMap?.obj("emergency")?.str("hospital")?.takeIf { it.isNotBlank() },
                    notes = settingsMap?.obj("emergency")?.str("notes")?.takeIf { it.isNotBlank() },
                    doctorOrderFa =
                        "مقدار پزشک برای غذا: ${faNum(settings.fixedCoefficient, 1)} واحد؛ اصلاحی فقط بالای ${faNum(settings.dose.threshold)}؛ انسولین پایه: ${faNum(settings.dose.basalUnits)} واحد ساعت ${faDigits(settings.dose.basalTime)}.",
                ),
                education = EducationUiState(
                    readIds = educationReadIds,
                    highlightedLessonId = highlightedLessonId,
                    profileLabelFa = familyDeviceRole.labelFa,
                    legacyUnattributedCount = legacyUnattributedLessonIds.size,
                    legacyNoteFa = legacyEducationNoteFa,
                ),
                analysis = run {
                    val learnMap = settingsMap?.obj("learning")
                    val aiEnabled = learnMap?.get("aiEnabled") == true
                    val consentAtFa = learnMap?.str("aiConsentAt")
                        ?.let(::parseIsoMs)
                        ?.let { formatJalaliFa(it, false) }
                    /* test67: server stores aiPending as a map
                       {requestedAt}; == true never matched, so the
                       pending status never showed. */
                    val aiPendingRaw = learnMap?.get("aiPending")
                    val aiPending = aiPendingRaw == true ||
                        aiPendingRaw is Map<*, *>
                    val aiPendingAtFa = (aiPendingRaw as? Map<*, *>)
                        ?.get("requestedAt")?.toString()
                        ?.let(::parseIsoMs)
                        ?.let { "${formatJalaliFa(it, false)} ساعت ${tehranTimeFa(it)}" }
                    // test61: family analysis is short prose only. An old
                    // stored table must never reappear here; doctor tables
                    // belong only in the doctor report.
                    val serverAnalysisText = normalizeAnalysisFa(
                        when (val raw = learnMap?.get("aiAnalysis")) {
                            is String -> raw
                            is Map<*, *> -> (raw["summaryFa"] ?: raw["summary"] ?: raw["text"])
                                ?.toString()
                            else -> null
                        },
                    )
                    val statusText = when {
                        aiPending -> "درخواست تحلیل ثبت شده" +
                            (aiPendingAtFa?.let { " ($it)" } ?: "") +
                            "؛ نتیجه پس از آماده شدن همین‌جا می‌آید."
                        !aiEnabled ->
                            "تحلیل هوشمند خاموش است. فقط با رضایت مدیر روشن می‌شود."
                        st.analysis.statusFa.contains("خاموش") ||
                            st.analysis.statusFa ==
                                "هنوز تحلیلی درخواست نشده است." ->
                            "تحلیل هوشمند روشن است؛ نتیجه پس از درخواست همین‌جا می‌آید."
                        else -> st.analysis.statusFa
                    }
                    val suggestions = ((learnMap?.get("aiAnalysis")
                        as? Map<*, *>)?.get("suggestions") as? List<*>)
                        ?.mapNotNull { raw ->
                            val m = raw.asObject() ?: return@mapNotNull null
                            val text = normalizeAnalysisSuggestionFa(
                                m.str("textFa") ?: m.str("text"),
                            ) ?: return@mapNotNull null
                            ir.ckar.diabetesapp.ui.AnalysisSuggestionUi(
                                id = m.str("id") ?: text.hashCode()
                                    .toString(),
                                textFa = text,
                                status = m.str("status") ?: "pending",
                            )
                        } ?: emptyList()
                    st.analysis.copy(
                        aiEnabled = aiEnabled,
                        aiConsentAtFa = consentAtFa,
                        aiPending = aiPending,
                        statusFa = statusText,
                        // Server summary wins over a stale local text.
                        resultFa = serverAnalysisText
                            ?: st.analysis.resultFa,
                        suggestions = suggestions,
                        learningEnabled = settings.learning.enabled,
                        learningDoctorConfirmed =
                            settings.learning.doctorConfirmed,
                        learningApplyToDose =
                            settings.learning.applyToDose,
                    )
                },
                emergencyEdit = st.emergencyEdit.copy(
                    doctorName = st.emergencyEdit.doctorName.ifBlank {
                        settingsMap?.obj("emergency")?.str("doctorName").orEmpty()
                    },
                    doctorPhone = st.emergencyEdit.doctorPhone.ifBlank {
                        (settingsMap?.obj("emergency")?.str("doctorPhone")
                            ?: settingsMap?.str("doctorPhone")).orEmpty()
                    },
                    parentPhone = st.emergencyEdit.parentPhone.ifBlank {
                        (settingsMap?.obj("emergency")?.str("parentPhone")
                            ?: settingsMap?.str("familyPhone")).orEmpty()
                    },
                    hospital = st.emergencyEdit.hospital.ifBlank {
                        settingsMap?.obj("emergency")?.str("hospital").orEmpty()
                    },
                    notes = st.emergencyEdit.notes.ifBlank {
                        settingsMap?.obj("emergency")?.str("notes").orEmpty()
                    },
                ),
                alarmTimes = AlarmTimesUiState(
                    fastingEnabled = settings.alarms.fasting.enabled,
                    fastingTime = settings.alarms.fasting.time,
                    beforeLunchEnabled = settings.alarms.beforeLunch.enabled,
                    beforeLunchTime = settings.alarms.beforeLunch.time,
                    beforeSnackEnabled = settings.alarms.beforeSnack.enabled,
                    beforeSnackTime = settings.alarms.beforeSnack.time,
                    beforeDinnerEnabled = settings.alarms.beforeDinner.enabled,
                    beforeDinnerTime = settings.alarms.beforeDinner.time,
                    bedtimeEnabled = settings.alarms.bedtime.enabled,
                    bedtimeTime = settings.alarms.bedtime.time,
                    nightEnabled = settings.nightCheckEnabled,
                    nightTime = settings.nightCheckTime,
                    basalEnabled = settings.alarms.basalEnabled,
                    twoHourAfterMealEnabled = settings.alarms.twoHourAfterMealEnabled,
                    hypoRetestEnabled = settings.alarms.hypoRetestEnabled,
                    lateFatProteinEnabled =
                        settings.alarms.lateFatProteinEnabled,
                    sickRecheckEnabled =
                        settings.alarms.sickRecheckEnabled,
                    ketoneRecheckEnabled =
                        settings.alarms.ketoneRecheckEnabled,
                    highRecheckEnabled =
                        settings.alarms.highRecheckEnabled,
                    staleGlucoseEnabled =
                        settings.alarms.staleGlucoseEnabled,
                    confirmInsulinEnabled =
                        settings.alarms.confirmInsulinEnabled,
                    familyMessageNotifEnabled =
                        settings.alarms.familyMessageNotifEnabled,
                    appUpdateNotifEnabled =
                        settings.alarms.appUpdateNotifEnabled,
                    titrationNotifEnabled =
                        settings.alarms.titrationNotifEnabled,
                    adviceNotifEnabled =
                        settings.alarms.adviceNotifEnabled,
                    sound = settings.alarms.sound,
                    vibrate = settings.alarms.vibrate,
                    bypassSilentDnd = settings.alarms.bypassSilentDnd,
                    repeatMinutesFa = faDigits(settings.alarms.repeatMinutes.toString()),
                    routineLearningEnabled = settings.routineLearning.enabled,
                    pinnedRoutineEvents = ir.ckar.diabetesapp.domain
                        .withAlwaysLockedRoutineEvents(
                            settings.routineLearning.pinnedEvents,
                        ),
                    routineDayTypeFa = routine.todayDayType.labelFa,
                    routineSlots = RoutineEvent.entries.mapNotNull { ev ->
                        val p = routine.plans[ev] ?: return@mapNotNull null
                        val wd = p.weekdayEstimate
                        val we = p.weekendEstimate
                        val wdSummary = if (wd.medianMinutes != null) {
                            "روز عادی: ${faDigits(minutesToHhMm(wd.medianMinutes))} (${faDigits(wd.sampleCount.toString())} ثبت، ${wd.stability.labelFa})"
                        } else {
                            "روز عادی: داده کافی نیست (${faDigits(wd.sampleCount.toString())} از ۵)"
                        }
                        val weSummary = if (we.medianMinutes != null) {
                            "پنج‌شنبه و جمعه: ${faDigits(minutesToHhMm(we.medianMinutes))} (${faDigits(we.sampleCount.toString())} ثبت، ${we.stability.labelFa})"
                        } else {
                            "پنج‌شنبه و جمعه: داده کافی نیست (${faDigits(we.sampleCount.toString())} از ۴)"
                        }
                        RoutineSlotUi(
                            eventWire = ev.wire,
                            labelFa = ev.labelFa,
                            managerTime = p.managerTime,
                            appliedTime = p.appliedTime,
                            sourceFa = p.source.labelFa,
                            stabilityFa = p.stability.labelFa,
                            sampleCount = p.sampleCount,
                            weekdaySummaryFa = wdSummary,
                            weekendSummaryFa = weSummary,
                            excludedSickDays = p.excludedSickDaySamples,
                            pinned = p.pinned,
                            usesLearnedTime = p.usesLearnedTime,
                            constraintNoteFa = p.constraintNoteFa,
                        )
                    },
                    managerUnlocked = managerSessionValid(),
                    errorFa = st.alarmTimes.errorFa,
                    savedFa = st.alarmTimes.savedFa,
                ),
                basalDetailFa = if (settings.dose.basalUnits <= 0.0)
                    "دستور پزشک برای انسولین پایه هنوز در تنظیمات وارد نشده است. مقدار و ساعت دستور پزشک را در تنظیمات وارد کن؛ تا آن وقت برنامه دوز پایه نمی‌دهد."
                else basalDetailText(nowMs),
                basalSet = settings.dose.basalUnits > 0.0,
                basalScheduledTime = settings.dose.basalTime,
                familyMessages = FamilyMessagesUiState(
                    deviceRoleWire = familyDeviceRole.wire,
                    targetRoleWire = st.familyMessages.targetRoleWire,
                    draftFa = st.familyMessages.draftFa,
                    /* test47: only messages for this device, ALL,
                       or sent from this device (receipt view). */
                    messages = familyMessages.filter { msg ->
                        msg.isForRole(familyDeviceRole) ||
                            msg.isOwn(syncConfig.deviceId)
                    }.sortedBy { it.displayAtMs }.map { msg ->
                        FamilyMessageUi(
                            id = msg.id,
                            targetLabelFa = msg.targetRole.labelFa,
                            bodyFa = msg.bodyFa,
                            timeFa = "${formatJalaliFa(msg.displayAtMs, false)} ساعت ${tehranTimeFa(msg.displayAtMs)}",
                            receiptFa = msg.receiptFa(),
                            seen = if (msg.targetRole == FamilyDeviceRole.ALL) msg.readBy.isNotEmpty()
                            else msg.isReadBy(msg.targetRole),
                            senderLabelFa = msg.senderLabelFa,
                            senderRoleWire = msg.senderRole?.wire,
                            replyToId = msg.replyToId,
                            replyToBodyFa = familyMessages
                                .firstOrNull { it.id == msg.replyToId }?.bodyFa,
                            isOwn = msg.isOwn(syncConfig.deviceId),
                            canReply = !msg.isOwn(syncConfig.deviceId) &&
                                msg.senderRole != null &&
                                msg.senderRole != familyDeviceRole,
                            statusFa = when {
                                !msg.isOwn(syncConfig.deviceId) -> "رسیده"
                                msg.serverAtMs == null -> "نرسیده — در حال ارسال"
                                msg.readBy.isNotEmpty() -> "دیده شد"
                                else -> "رسیده — هنوز دیده نشده"
                            },
                        )
                    },
                    activeTargetWires = FamilyDeviceRole.entries
                        .filter {
                            familyPresence.canSendTo(
                                it, familyDeviceRole, familyRoleExplicit)
                        }.map { it.wire }.toSet(),
                    presenceKnown = familyPresence.known,
                    replyToId = familyReplyToId,
                    replyToBodyFa = familyMessages
                        .firstOrNull { it.id == familyReplyToId }?.bodyFa,
                    replyToSenderLabelFa = familyMessages
                        .firstOrNull { it.id == familyReplyToId }
                        ?.senderLabelFa,
                    errorFa = st.familyMessages.errorFa,
                    savedFa = st.familyMessages.savedFa,
                    notificationsGranted =
                        st.permissions.notificationsGranted,
                    roleExplicit = familyRoleExplicit,
                ),
                pendingDetailFa = pending?.let { pendingDetail(it) } ?: "",
                hypo = hypoUiState(st.hypo),
                todayInjectionsFa = summary.injectionLinesFa,
                injectionWarningFa = summary.injectionWarningFa,
                glucose = st.glucose.copy(
                    todayGlucoseFa = summary.glucoseLinesFa,
                    // Simple caregiver screen: symptom/ketone chips only
                    // when the last reading was high or illness is on.
                    showSymptoms = (last?.value ?: 0.0) >= settings.dose.ketoneThreshold ||
                        mealIllness,
                    symptomOptionsFa = KetoneSymptom.entries.map { it.fa },
                    showKetone = (last?.value ?: 0.0) >= settings.dose.ketoneThreshold,
                    manualTimeHhMm = glucoseManualTimeHhMm,
                    nowTimeHhMm = minutesToHhMm(tehranMinutesOfDay(nowMs)),
                ),
            )
        }
    }

    private var logLimit = 50
    private fun trimNum(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    private fun mealKindOf(k: MealKey): MealKind = when (k) {
        MealKey.BREAKFAST -> MealKind.BREAKFAST
        MealKey.LUNCH -> MealKind.LUNCH
        MealKey.DINNER -> MealKind.DINNER
        MealKey.SNACK -> MealKind.SNACK
    }
    private fun mealKeyOf(k: MealKind): MealKey = when (k) {
        MealKind.BREAKFAST -> MealKey.BREAKFAST
        MealKind.LUNCH -> MealKey.LUNCH
        MealKind.DINNER -> MealKey.DINNER
        MealKind.SNACK -> MealKey.SNACK
    }

    private fun pendingEntry(): StoredEntry? {
        /* test26: an unconfirmed insulin never expires from view;
           the confirm follow-up alarm already outlives 6 h.
           test45: unless it was already merged into an injected
           meal/snack logged here, on another phone, or the
           server — then it is closed and must not reappear. */
        val logs = entries.map { it.toLogEntry() }
        /* test55: the card shows the SAME pending row the confirm
           alarm rings for (latest open pending in upcomingAlarms).
           firstOrNull depended on store order and could card an
           older row while the notification asked about a newer
           one — answering one left the other nagging. */
        return entries.filter {
            it.kind == "meal" && it.status == "pending" &&
                it.deletedAtIso == null && it.toLogEntry().trusted &&
                it.occurredAtMs <= now() + 5 * 60000L &&
                it.toLogEntry().pendingClosedBy(logs) == null
        }.maxByOrNull { it.occurredAtMs }
    }
    private suspend fun loadEditBases() {
        val raw = prefs.blob(EDIT_BASES_KEY) ?: return
        val obj = Json.parseOrNull(raw).asObject() ?: return
        editBases = obj.mapNotNull { (k, v) ->
            val m = v.asObject() ?: return@mapNotNull null
            val fp = m.str("fp") ?: return@mapNotNull null
            k to (fp to m.str("updatedAt"))
        }.toMap().toMutableMap()
    }
    private fun persistEditBases() {
        val encoded = Json.stringify(editBases.mapValues { (_, v) ->
            mapOf("fp" to v.first, "updatedAt" to v.second)
        })
        scope.launch { prefs.putBlob(EDIT_BASES_KEY, encoded) }
    }
    /** Record the pre-edit base of a synced row before queueing an
        update/delete for it. First base wins until accepted. */
    private fun recordEditBase(entry: StoredEntry) {
        val key = entry.clientMutationId ?: return
        if (entry.serverId == null || key in editBases) return
        val before = entries.firstOrNull {
            it.clientMutationId == key
        } ?: entry
        editBases[key] = conflictFingerprint(before) to
            (before.baseUpdatedAtIso ?: entry.baseUpdatedAtIso)
        persistEditBases()
    }

    fun setMealContext(illness: Boolean, activity: Boolean) {
        mealIllness = illness; mealActivity = activity; refreshAll()
    }
    fun bedtimeSoon() {
        val decision = ir.ckar.diabetesapp.domain.decideBedtimeCheck(
            now(), logEntries(),
            lastMeasuredReading(logEntries(), now()),
            settings.twoHourMinutes, settings.dose.hypoThreshold,
            settings.dose.ketoneThreshold,
        )
        when (decision) {
            is ir.ckar.diabetesapp.domain.BedtimeDecision.Fresh ->
                setGlucoseAdvice(
                    "قند ${faNum(decision.value)} ساعت ${tehranTimeFa(decision.measuredAtMs)} تازه است؛ تست دوباره لازم نیست.")
            is ir.ckar.diabetesapp.domain.BedtimeDecision.Test -> {
                setGlucoseAdvice("قبل خواب قند را بگیر و ثبت کن.")
                update { it.copy(destination = Destination.GLUCOSE) }
            }
        }
        refreshAll()
    }
    fun setGlucoseAdvice(
        text: String?, summaryFa: String? = null,
        ketoneStripPrompt: Boolean = false,
        critical: Boolean = false,
    ) {
        glucoseAdviceFa = text?.takeIf { it.isNotBlank() }
        glucoseAdviceSummaryFa = summaryFa?.takeIf { it.isNotBlank() }
        glucoseAdviceCritical = critical && glucoseAdviceFa != null
        ketonePrompt = ketoneStripPrompt && glucoseAdviceFa != null
        glucoseAdviceAtMs = now()
        glucoseAdviceSourceMs = entries.filter {
            it.deletedAtIso == null && it.kind == "glucose"
        }.maxOfOrNull { it.occurredAtMs } ?: 0
    }
    fun dismissGlucoseAdvice() {
        glucoseAdviceFa = null; glucoseAdviceSummaryFa = null; glucoseAdviceCritical = false
        ketonePrompt = false
        runCatching { platform.cancelAdvice() }
        refreshAll()
    }
    /* test51: record «با دکتر مطرح شد» / «فعلاً نبینم» for the
       suggestion currently on the dose card, hide it at once, and
       persist on this phone only (see field comment). Never
       touches dose/coefficient/basal or any alarm. */
    fun suggestionFeedback(suggestionId: String, doctorDone: Boolean) {
        val shown = lastLearningSuggestion
        if (shown == null || shown.id != suggestionId) return
        val feedback = SuggestionFeedback(
            suggestionId = suggestionId,
            action = if (doctorDone) {
                SuggestionFeedbackAction.DOCTOR_DONE
            } else {
                SuggestionFeedbackAction.HIDE_FOR_NOW
            },
            atMs = now(),
            patternCount = shown.patternCount,
            sampleCount = shown.sampleCount,
        )
        suggestionFeedbacks = suggestionFeedbacks
            .filter { it.suggestionId != suggestionId } + feedback
        lastLearningSuggestion = null
        val raw = encodeSuggestionFeedbacks(suggestionFeedbacks)
        prefs.putBlobSync(SUGGESTION_FEEDBACK_KEY, raw)
        scope.launch { prefs.putBlob(SUGGESTION_FEEDBACK_KEY, raw) }
        update { st ->
            st.copy(decision = when (val d = st.decision) {
                is DoseDecisionUi.Inject ->
                    d.copy(learningSuggestion = null)
                is DoseDecisionUi.NoInject ->
                    d.copy(learningSuggestion = null)
                else -> d
            })
        }
    }

    private fun encodeSuggestionFeedbacks(
        feedbacks: List<SuggestionFeedback>,
    ): String = Json.stringify(feedbacks.map { f ->
        mapOf<String, Any?>(
            "id" to f.suggestionId,
            "action" to f.action.name,
            "atMs" to f.atMs,
            "patternCount" to f.patternCount,
            "sampleCount" to f.sampleCount,
        )
    })

    private fun decodeSuggestionFeedbacks(
        raw: String?,
    ): List<SuggestionFeedback> {
        val list = Json.parseOrNull(raw) as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item.asObject() ?: return@mapNotNull null
            val id = m.str("id")?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val atMs = m.num("atMs")?.toLong() ?: return@mapNotNull null
            SuggestionFeedback(
                suggestionId = id,
                action = if (m.str("action") == "DOCTOR_DONE") {
                    SuggestionFeedbackAction.DOCTOR_DONE
                } else {
                    SuggestionFeedbackAction.HIDE_FOR_NOW
                },
                atMs = atMs,
                patternCount = m.num("patternCount")?.toInt(),
                sampleCount = m.num("sampleCount")?.toInt() ?: 0,
            )
        }
    }

    /* test51: frequent-food chip tap only FINDS the food (search
       by its name). Quantity is never set automatically, so the
       amount and the dose stay exactly as the mother chooses. */
    fun pickFrequentFood(foodId: String) {
        val food = allFoodItems().firstOrNull { it.id == foodId }
            ?: return
        foodCategory = null
        foodQuery = food.nameFa
        foodShowCount = FOOD_PAGE_SIZE
        refreshAll()
    }

    /** «نوار ندارم»: practical step instead of a dead-end card. */
    fun ketoneNoStrip() {
        setGlucoseAdvice(
            KETONE_NO_STRIP_DETAIL_FA,
            summaryFa = KETONE_NO_STRIP_SHORT_FA,
        )
        refreshAll()
    }
    fun dismissDailyTip() {
        // «خواندم»: the NEXT rotating tip shows immediately (no
        // 10-minute hide). The read tip returns only after the
        // whole cycle. Strictly THIS person's profile.
        val nowMs = now()
        val updated = advanceProfileDailyTip(
            currentEducationProgress(), nowMs, nowMs,
            readTipIndex = tipShownIndex,
            dayKey = tehranDayKey(nowMs),
        )
        educationProfiles = educationProfiles + (updated.profileKey to updated)
        tipIndex = updated.tipIndex
        tipNextAtMs = updated.tipNextAtMs
        tipReadDayKey = updated.tipReadDayKey
        tipReadIndices = updated.tipReadIndices
        tipCycleSeenIndices = updated.tipCycleSeenIndices
        tipLastShownIndex = updated.tipLastShownIndex
        tipShownIndex = null
        tipShownContextKey = null
        tipSessionFresh = false
        // Durable synchronously: closing the app right after the
        // tap must not resurrect the tip just read.
        persistEducationProfilesSync()
        refreshAll()
    }

    fun onAppPaused() { tipPausedAtMs = now() }

    /** U54-12: returning to the app never rotates the tip by
     * itself (the old 30 s-away rule changed it under the
     * reader). Rotation happens on «خواندم» or a new day. */
    fun onAppResumed() {
        if (!loaded) return
        tipPausedAtMs = 0L
        /* test55: always re-derive card/alarm/widget on resume,
           even offline or when the quiet pull finds no change —
           a card that fell due (or was completed on another
           phone and already pulled) must never greet the family
           stale. The pull itself runs beside this. */
        refreshAll()
    }

    /** Persist that [idx] is now shown, synchronously, so the
     * next app entry rotates past it. */
    private fun recordTipShown(idx: Int, nowMs: Long) {
        val updated = markProfileTipShown(
            currentEducationProgress(), idx, nowMs)
        if (updated == currentEducationProgress()) return
        educationProfiles = educationProfiles + (updated.profileKey to updated)
        tipCycleSeenIndices = updated.tipCycleSeenIndices
        tipLastShownIndex = updated.tipLastShownIndex
        persistEducationProfilesSync()
    }

    private fun persistEducationProfilesSync() {
        prefs.putBlobSync(
            EDUCATION_PROFILES_KEY,
            Json.stringify(educationProgressMapToWire(educationProfiles)),
        )
        scope.launch { persistEducationProfiles() }
    }
    /** «ده دقیقه دیگر می‌زنم»: keep the draft, remind in 10 min
     *  with alarm+notification until it is recorded. */
    /* test51: one system notification per new server version.
       Runs on every refresh, which includes the background sync
       pull (app closed) and the first load after an update, so
       the notice appears when the update arrives and is cleared
       once this phone runs that version. Tap opens Home, where
       the update card/install button is. */
    private val updateNoticeLock = Any()
    private fun persistUpdateNoticeState() {
        prefs.putBlobSync(
            UPDATE_NOTIFIED_KEY, lastUpdateNotifiedCode.toString())
        prefs.putBlobSync(
            UPDATE_PENDING_KEY, pendingUpdateNoticeCode.toString())
        prefs.putBlobSync(
            UPDATE_PENDING_SINCE_KEY,
            pendingUpdateNoticeSinceMs.toString())
        val notified = lastUpdateNotifiedCode
        val pending = pendingUpdateNoticeCode
        val pendingSince = pendingUpdateNoticeSinceMs
        scope.launch {
            prefs.putBlob(UPDATE_NOTIFIED_KEY, notified.toString())
            prefs.putBlob(UPDATE_PENDING_KEY, pending.toString())
            prefs.putBlob(
                UPDATE_PENDING_SINCE_KEY, pendingSince.toString())
        }
    }
    private fun checkAppUpdateNotice() {
        /* Serialized: UI refresh and background sync workers must
           not interleave post/persist for two versions.
           Pending state makes posting crash-safe: pending is
           persisted before posting, the high-water marker only
           after the notice is confirmed in the tray. A crash
           between post and confirm re-checks the tray instead of
           alerting twice; a crash before posting retries. */
        synchronized(updateNoticeLock) {
        val upd = settingsMap?.obj("appUpdate")
        /* No appUpdate object = server state unknown (never
           synced / settings not loaded): preserve any active or
           pending notice instead of clearing it. A present
           object with code<=installed means caught up/withdrawn. */
        if (settingsMap?.containsKey("appUpdate") != true) {
            /* Unknown server, but the installed version alone
               proves an active/pending notice at or below it
               obsolete: clear those, preserve newer ones. */
            val installed = platform.appVersionCode()
            if (installed > 0) {
                val active = platform.appUpdateNoticeActiveVersion()
                if (active in 1..installed) {
                    platform.cancelAppUpdateNotice()
                }
                if (pendingUpdateNoticeCode in 1..installed) {
                    pendingUpdateNoticeCode = 0
                    pendingUpdateNoticeSinceMs = 0
                    persistUpdateNoticeState()
                }
            }
            return
        }
        val serverCode = upd?.num("versionCode")?.toLong() ?: 0
        /* A notice already in the tray was presented once: raise
           the high-water mark to its exact version (without
           confirming a different pending), and remove it if the
           server no longer offers that version. */
        val activeVersion = platform.appUpdateNoticeActiveVersion()
        if (activeVersion > lastUpdateNotifiedCode) {
            lastUpdateNotifiedCode = activeVersion
            if (pendingUpdateNoticeCode == activeVersion) {
                pendingUpdateNoticeCode = 0
                pendingUpdateNoticeSinceMs = 0
            }
            persistUpdateNoticeState()
        }
        if (activeVersion > serverCode && serverCode > 0) {
            platform.cancelAppUpdateNotice()
        }
        if (activeVersion in 1 until lastUpdateNotifiedCode) {
            platform.cancelAppUpdateNotice()
        }
        /* Pending post withdrawn by a server rollback before it
           was confirmed: if that exact notice is in the tray,
           cancel it and record it seen (restoring it later stays
           silent); if absent, discard the pending marker. */
        if (pendingUpdateNoticeCode > serverCode &&
            pendingUpdateNoticeCode > lastUpdateNotifiedCode
        ) {
            if (platform.appUpdateNoticeActiveVersion() ==
                pendingUpdateNoticeCode
            ) {
                platform.cancelAppUpdateNotice()
                lastUpdateNotifiedCode = pendingUpdateNoticeCode
            }
            pendingUpdateNoticeCode = 0
            pendingUpdateNoticeSinceMs = 0
            persistUpdateNoticeState()
        }
        /* test65: app-update switch. While off, cancel any tray
           notice and do NOT consume the one-time notice, so
           re-enabling can still announce this version. */
        if (!settings.alarms.appUpdateNotifEnabled) {
            if (activeVersion > 0) platform.cancelAppUpdateNotice()
            return
        }
        when (updateNoticeAction(
            serverCode, platform.appVersionCode(),
            lastUpdateNotifiedCode,
        )) {
            UpdateNoticeAction.NOTIFY -> {
                if (pendingUpdateNoticeCode == serverCode &&
                    platform.appUpdateNoticeActiveVersion() ==
                    serverCode
                ) {
                    // Posted before a crash; confirm silently.
                    lastUpdateNotifiedCode = serverCode
                    pendingUpdateNoticeCode = 0
                    pendingUpdateNoticeSinceMs = 0
                    updateNoticeClearedFor = -1
                    persistUpdateNoticeState()
                    return
                }
                /* Blocked notifications must not consume the
                   one-time notice; a later refresh after the
                   user grants permission will post it. */
                if (!platform.appUpdateNoticeEligible()) return
                /* Grace after a post whose acknowledgement may
                   still be in flight (swipe/tap race): do not
                   re-alert the same version immediately. */
                if (pendingUpdateNoticeCode == serverCode &&
                    pendingUpdateNoticeSinceMs > 0 &&
                    now() - pendingUpdateNoticeSinceMs < 120_000
                ) return
                if (pendingUpdateNoticeCode != serverCode) {
                    pendingUpdateNoticeSinceMs = now()
                }
                pendingUpdateNoticeCode = serverCode
                persistUpdateNoticeState()
                val posted = runCatching {
                    platform.notifyAppUpdate(
                        upd?.str("versionName"), serverCode)
                }.isSuccess
                if (posted &&
                    platform.appUpdateNoticeActiveVersion() ==
                    serverCode
                ) {
                    lastUpdateNotifiedCode = serverCode
                    pendingUpdateNoticeCode = 0
                    pendingUpdateNoticeSinceMs = 0
                    updateNoticeClearedFor = -1
                    persistUpdateNoticeState()
                }
                /* Else pending stays: next refresh retries (or
                   confirms from the tray) instead of losing the
                   version's only notice. */
            }
            UpdateNoticeAction.CLEAR,
            UpdateNoticeAction.CLEAR_STALE -> {
                if (pendingUpdateNoticeCode != 0L &&
                    serverCode <= platform.appVersionCode()
                ) {
                    pendingUpdateNoticeCode = 0
                    pendingUpdateNoticeSinceMs = 0
                    persistUpdateNoticeState()
                }
                val guard = lastUpdateNotifiedCode * 100000 +
                    serverCode
                if (updateNoticeClearedFor != guard) {
                    platform.cancelAppUpdateNotice()
                    updateNoticeClearedFor = guard
                }
            }
            UpdateNoticeAction.NONE -> Unit
        }
        }
    }

    /* Tap/swipe acknowledgement for the update notice: the user
       saw this version, so it must never alert again — including
       the crash-after-post window where pending was unconfirmed. */
    fun onUpdateNoticeSeen(versionCode: Long) {
        if (versionCode <= 0) return
        synchronized(updateNoticeLock) {
            if (!loaded) {
                lastUpdateNotifiedCode = maxOf(
                    lastUpdateNotifiedCode,
                    prefs.blobSync(UPDATE_NOTIFIED_KEY)
                        ?.toLongOrNull() ?: 0,
                )
                pendingUpdateNoticeCode =
                    prefs.blobSync(UPDATE_PENDING_KEY)
                        ?.toLongOrNull() ?: pendingUpdateNoticeCode
            }
            if (versionCode > lastUpdateNotifiedCode) {
                lastUpdateNotifiedCode = versionCode
            }
            if (pendingUpdateNoticeCode == versionCode) {
                pendingUpdateNoticeCode = 0
                pendingUpdateNoticeSinceMs = 0
            }
            val active = platform.appUpdateNoticeActiveVersion()
            if (active in 1 until versionCode) {
                platform.cancelAppUpdateNotice()
            }
            persistUpdateNoticeState()
        }
    }

    fun installAppUpdate() {
        val upd = settingsMap?.obj("appUpdate") ?: return
        val url = upd.str("apkUrl") ?: return
        val sha = upd.str("sha256") ?: return
        val code = upd.num("versionCode")?.toLong() ?: return
        if (code <= platform.appVersionCode()) return
        launchBusy {
            updateDownloadPercent = 0
            updateDownloadFa = "در حال دانلود نسخه تازه… ۰٪"
            update { it.copy(noticeFa =
                "فایل نسخه تازه دارد گرفته و بررسی می‌شود…") }
            refreshAll()
            val error = platform.downloadAndInstallUpdate(
                url, sha, code) { downloaded, totalBytes ->
                val pct = if (totalBytes > 0)
                    ((downloaded * 100) / totalBytes).toInt()
                        .coerceIn(0, 100) else 0
                fun mb(bytes: Long) = faNum(
                    bytes / 1048576.0, 1)
                updateDownloadPercent = pct
                updateDownloadFa = if (totalBytes > 0)
                    "دانلود نسخه تازه: ${mb(downloaded)} از " +
                        "${mb(totalBytes)} مگابایت — ${faNum(pct)}٪"
                else "دانلود نسخه تازه: ${mb(downloaded)} " +
                    "مگابایت — ${faNum(pct)}٪"
                refreshAll()
            }
            if (error == null) {
                updateDownloadPercent = 100
                updateDownloadFa = updateDownloadFa
                    ?.replace(Regex("[۰-۹]+٪$"), "۱۰۰٪")
                    ?: "دانلود نسخه تازه کامل شد — ۱۰۰٪"
            } else {
                updateDownloadPercent = null
                updateDownloadFa = null
            }
            update { it.copy(noticeFa = error
                ?: "نصب‌کننده باز شد؛ برای نصب تأیید کن.") }
            refreshAll()
        }
    }

    fun deferPendingInsulin() {
        launchBusy {
            val draft = entries.firstOrNull {
                (it.clientMutationId ?: "local-${it.localId}") ==
                    decisionEntryId && it.status == "pending"
            } ?: pendingEntry()
            if (draft != null) {
                /* test63: «۱۰ دقیقه دیگر» is a real pending record,
                   not a hidden local draft. 2026-12-31 the snack
                   stayed unconfirmedDraft + LOCAL_ONLY: invisible
                   in the diary and never synced. Promote it: drop
                   the draft flag, keep the reminder, queue it —
                   the diary shows it at once as «در انتظار تأیید». */
                val wasDraft =
                    draft.payload["unconfirmedDraft"] == true &&
                        draft.serverId == null
                val updated = draft.copy(payload =
                    LinkedHashMap(draft.payload).apply {
                        remove("unconfirmedDraft")
                        put("pendingRemindAtMs", now() + 10 * 60000L)
                        put("deferredPending", true)
                        if (get("warningsFa") == null &&
                            decisionWarnings.isNotEmpty()) {
                            put("warningsFa", decisionWarnings)
                        }
                        if (warningsAck &&
                            decisionWarnings.isNotEmpty()) {
                            put("warningsAcknowledged",
                                decisionWarnings)
                        }
                    })
                if (wasDraft) {
                    saveEntryAndQueue(updated)
                } else {
                    saveEntryAndQueue(
                        updated, action = "updateEntry",
                        args = updateEntryArgs(updated),
                    )
                }
            }
            pendingPayload = null
            decisionEntryId = null; pendingMealEntryId = null
            lastMealDraftId = null
            update { it.copy(
                destination = Destination.HOME,
                mealStep = MealStep.FOOD,
                noticeFa = "باشه؛ غذا در دفتر با وضعیت «در انتظار تأیید» ثبت شد و ده دقیقه دیگر یادآوری می‌کنم. وقتی زدی، تأییدش کن.",
            ) }
            refreshAll()
        }
    }

    fun setWarningsAck(ack: Boolean) {
        warningsAck = ack
        // test34: keep the ack on the local draft too, so leaving
        // and returning does not lose it.
        val draft = entries.firstOrNull {
            (it.clientMutationId ?: "local-${it.localId}") ==
                decisionEntryId && it.status == "pending" &&
                it.payload["unconfirmedDraft"] == true
        } ?: return
        val updated = draft.copy(payload =
            LinkedHashMap(draft.payload).apply {
                put("warningsAcknowledged",
                    if (ack) decisionWarnings else emptyList<String>())
                put("warningsFa", decisionWarnings)
            })
        entries = entries.map {
            if (it.localId == draft.localId) updated else it
        }
        scope.launch { store.upsert(updated) }
    }

    private fun pendingDetail(e: StoredEntry): String {
        val log = e.toLogEntry()
        val units = log.finalUnits ?: log.actualUnits
        return buildString {
            append(when {
                log.dosePurpose ==
                    ir.ckar.diabetesapp.domain.LogEntry
                        .STANDALONE_CORRECTION_PURPOSE -> "اصلاحی جدا"
                log.isPostMealCorrection ->
                    "اصلاحی دو ساعت بعد ${log.meal?.fa ?: "غذا"}"
                else -> log.meal?.fa ?: "غذا"
            })
            if (log.dosePurpose != null && units != null) {
                append(" ${faNum(units)} واحد هنوز تزریق نشده است")
                /* test38: when the overlap guard reduced the dose,
                   the card shows the FINAL units and says plainly
                   what the formula was and why it dropped. */
                val formulaUnits =
                    e.payload.num("formulaUnits")
                if (formulaUnits != null && formulaUnits > units) {
                    append(
                        ". فرمول ${faNum(formulaUnits)} واحد بود و " +
                            "به‌خاطر انسولین فعال و روی‌هم‌افتادن " +
                            "تزریق‌ها ${faNum(units)} واحد شد؛ این " +
                            "کم‌کردن دستور پزشک نیست",
                    )
                }
            } else {
                append(" ساعت ${tehranTimeFa(e.occurredAtMs)} ثبت شده")
                if (units != null) {
                    append(" و قرار بود ${faNum(units)} واحد بزنی")
                }
            }
            append(". وقتی زدی، با ساعت واقعی‌اش ثبتش کن.")
        }
    }

    private fun failedItemTitleFa(item: FailedQueueItem): String {
        val kind = item.localEntry?.str("kind")
        return when {
            item.action == "deleteEntry" -> "حذف ثبت"
            item.action == "updateEntry" -> when (kind) {
                "meal" -> "تأیید یا ویرایش وعده"
                "glucose" -> "ویرایش قند"
                "basal" -> "ویرایش انسولین پایه"
                "hypo" -> "ویرایش افت قند"
                else -> "ویرایش ثبت"
            }
            kind == "meal" -> "ثبت وعده و انسولین"
            kind == "glucose" -> "ثبت قند"
            kind == "basal" -> "ثبت انسولین پایه"
            kind == "hypo" -> "ثبت افت قند"
            kind == "note" -> "ثبت یادداشت"
            else -> "ثبت ذخیره‌نشده"
        }
    }

    private fun pairingUiState(prev: PairingUiState): PairingUiState {
        val connected = syncConfig.endpoint.isNotBlank() &&
            secrets.readToken() is SecretRead.Present
        return prev.copy(
            connected = connected,
            savedEndpoint = syncConfig.endpoint,
            savedAlternateEndpoint = syncConfig.alternateEndpoint,
            deviceNameFa = syncConfig.deviceName.takeIf { it.isNotBlank() },
            lastSyncFa = syncConfig.lastSyncAtMs?.let {
                "${formatJalaliFa(it)} ساعت ${tehranTimeFa(it)}"
            },
            failedItems = cachedFailedItems.map { item ->
                val atMs = item.failedAtMs
                    ?: (item.localEntry?.str("occurredAt")?.let(::parseIsoMs))
                FailedSyncItemUi(
                    id = item.clientMutationId,
                    titleFa = failedItemTitleFa(item),
                    timeFa = atMs?.let {
                        "${formatJalaliFa(it, false)} — ساعت ${tehranTimeFa(it)}"
                    } ?: "زمان نامشخص",
                    reasonFa = failedSyncReasonMotherFa(
                        item.failedReasonFa),
                    needsDuplicateReason = item.needsDuplicateReason ||
                        (item.action in setOf("addEntry", "updateEntry") &&
                            item.failedReasonFa
                                ?.contains("بازه هشدار") == true),
                )
            },
        )
    }

    private fun logUiEntries(showDeleted: Boolean, limit: Int): List<LogEntryUi> =
        /* test44: a pre-confirm local draft is not a diary entry;
           it becomes one only on final confirm. */
        entries.filter {
            (showDeleted || it.deletedAtIso == null) &&
                it.payload["unconfirmedDraft"] != true
        }
            .take(limit).map { e ->
                val log = e.toLogEntry()
                val title = when (e.kind) {
                    "glucose" -> "قند ${log.glucose?.let { faNum(it) } ?: ""}" +
                        if (log.label.isNotBlank()) " — ${log.label}" else ""
                    "meal" -> (when {
                        log.dosePurpose ==
                            ir.ckar.diabetesapp.domain.LogEntry
                                .STANDALONE_CORRECTION_PURPOSE ->
                            "اصلاحی جدا"
                        log.isPostMealCorrection ->
                            "اصلاحی دو ساعت بعد ${log.meal?.fa ?: "غذا"}"
                        else -> log.meal?.fa ?: "غذا"
                    }) +
                        /* Diary shows the dose actually injected;
                           finalUnits is only the formula proposal
                           (2026-12-31: dinner proposal 4, actual 2). */
                        (when (e.status) {
                            /* Missing actualUnits: the proposal
                               must never pose as the injected
                               dose; say the amount is unrecorded. */
                            "injected" -> log.actualUnits?.let {
                                " — ${faNum(it)} واحد تزریق شد" }
                                ?: (" — تزریق شد؛ مقدار واقعی ثبت " +
                                    "نشده" + (log.finalUnits?.let {
                                        " (پیشنهاد فرمول " +
                                            "${faNum(it)} واحد بود)"
                                    } ?: ""))
                            "not_injected", "no_insulin" ->
                                log.finalUnits?.let {
                                    " — قرار بود ${faNum(it)} واحد" }
                            else -> log.finalUnits?.let {
                                " — ${faNum(it)} واحد" }
                        } ?: "")
                    "basal" -> if (e.status == "missed") {
                        "انسولین پایه جا افتاد" +
                            (log.basalUnits?.let {
                                " (قرار بود ${faNum(it)} واحد)" }
                                ?: "")
                    } else {
                        "انسولین پایه ${faNum(log.basalUnits ?: 0.0)} واحد"
                    }
                    "hypo" -> "افت قند" +
                        (log.finalGlucose?.let { " — آخر ${faNum(it)}" } ?: "")
                    else -> log.note.ifBlank { "ثبت" }
                }
                val detail = buildString {
                    if (log.items.isNotEmpty()) {
                        append(log.items.joinToString("، ") { it.name })
                    }
                    if (log.glucose != null && e.kind == "meal") {
                        if (isNotEmpty()) append("؛ ")
                        append("قند ${faNum(log.glucose)}")
                        if (log.isContextOnly) append(" (قند قبلی، فقط زمینه)")
                    }
                    if (log.ketoneResult != null) {
                        if (isNotEmpty()) append("؛ ")
                        append("کتون: ${KetoneResult.fromWire(log.ketoneResult)?.fa ?: log.ketoneResult}")
                    }
                    if (log.note.isNotBlank() && e.kind != "note") {
                        if (isNotEmpty()) append("؛ ")
                        append(log.note)
                    }
                    if (log.userNoteFa.isNotBlank()) {
                        if (isNotEmpty()) append("؛ ")
                        append("توضیح: " + log.userNoteFa)
                    }
                    /* A missed basal keeps its status in the
                       detail even when a note is present. */
                    if (e.kind == "basal" && e.status == "missed") {
                        if (isNotEmpty()) append("؛ ")
                        append("جا افتاد")
                    }
                    if (isEmpty()) append(statusFa(e.status))
                }
                val status = listOfNotNull(
                    if (e.deletedAtIso != null) "حذف‌شده" else null,
                    if (e.history.isNotEmpty()) "اصلاح شده" else null,
                    when (e.syncState) {
                        "FAILED" -> "ثبت روی گوشی است؛ مدیر بررسی کند"
                        else -> null
                    },
                    if (e.status == "pending") "در انتظار تأیید انسولین" else null,
                    if (log.unverifiedImport) "بازبینی‌نشده" else null,
                ).joinToString(" — ").takeIf { it.isNotBlank() }
                LogEntryUi(
                    id = e.clientMutationId ?: "local-${e.localId}",
                    titleFa = faDigits(displayDatesFa(title,
                        tehranParts(e.occurredAtMs).year)),
                    detailFa = faDigits(displayDatesFa(detail,
                        tehranParts(e.occurredAtMs).year)),
                    timeFa = "${formatJalaliFa(e.occurredAtMs)} — ساعت ${tehranTimeFa(e.occurredAtMs)}",
                    statusFa = status?.let { faDigits(it) },
                    editable = e.deletedAtIso == null,
                )
            }

    private fun statusFa(status: String): String = when (status) {
        "injected" -> "تزریق شد"
        "no_insulin" -> "بدون انسولین"
        "not_injected" -> "تزریق نشد"
        "pending" -> "در انتظار تأیید"
        "done" -> "انجام شد"
        "missed" -> "جا افتاد"
        else -> status
    }

    /** Statistics lines only — never the doctor/food tables, so the
     * PDF summary cannot repeat them (test33 duplication fix). */
    private fun reportStatsLines(): List<String> {
        val nowMs = now()
        val stats = rangeStats(
            logEntries(), nowMs - reportDays * 86400000L, nowMs,
            settings.dose.hypoThreshold, settings.dose.ketoneThreshold,
        )
        /* test47: injection totals show even with no readings. */
        if (stats.readings.isEmpty()) {
            return if (stats.rapidUnits > 0 || stats.basalUnits > 0 ||
                stats.mealsCount + stats.snacksCount > 0
            ) listOf(
                listOf(
                    "وعده و میان‌وعده: ${faNum(stats.mealsCount + stats.snacksCount)}",
                    "انسولین سریع: ${faNum(stats.rapidUnits)} واحد",
                    "پایه: ${faNum(stats.basalUnits)} واحد",
                ).joinToString("؛ "),
            ) else emptyList()
        }
        return listOfNotNull(
            listOfNotNull(
                "تست قند: ${faNum(stats.readings.size)}",
                stats.avg?.let { "میانگین: ${faNum(it)}" },
                stats.doctorTargetPct?.let {
                    "هدف پزشک ۸۰ تا ۱۵۰: ${faNum(it)}٪"
                },
                stats.inRangePct?.let { "۷۰ تا ۱۸۰: ${faNum(it)}٪" },
                stats.belowPct?.let { "زیر ۷۰: ${faNum(it)}٪" },
                stats.abovePct?.let { "بالای ۱۸۰: ${faNum(it)}٪" },
                "افت قند: ${faNum(stats.hypoEvents)} بار",
            ).joinToString("؛ "),
            listOf(
                "وعده و میان‌وعده: ${faNum(stats.mealsCount + stats.snacksCount)}",
                "انسولین سریع: ${faNum(stats.rapidUnits)} واحد",
                "پایه: ${faNum(stats.basalUnits)} واحد",
            ).joinToString("؛ "),
            stats.hba1cEstimate?.let {
                "برآورد HbA1c از میانگین: ${faNum(it, 1)}٪ (فقط برآورد)"
            },
            stats.bands.joinToString("؛ ") {
                "${it.label}: ${faNum(it.count)}" +
                    (it.pct?.let { p -> " (${faNum(p)}٪)" } ?: "")
            }.ifBlank { null },
        )
    }

    private fun reportUiState(): ReportUiState {
        val nowMs = now()
        val fromMs = nowMs - reportDays * 86400000L
        val stats = reportStatsLines()
        val doctor = ir.ckar.diabetesapp.domain
            .doctorReportLines(logEntries(), fromMs, nowMs)
        val food = ir.ckar.diabetesapp.domain
            .foodReportLines(logEntries(), fromMs, nowMs)
        // test34: food report shows even when glucose stats empty.
        if (stats.isEmpty() && doctor.isEmpty() && food.isEmpty()) {
            return ReportUiState(
                rangeLabelFa = "${faNum(reportDays)} روز گذشته",
                emptyFa = "در این بازه چیزی ثبت نشده است.",
                rangeDays = reportDays,
            )
        }
        return ReportUiState(
            rangeLabelFa = "${faNum(reportDays)} روز گذشته",
            summaryLinesFa = doctor + food + listOf("خلاصه") + stats,
            rangeDays = reportDays,
            doctorLinesFa = doctor,
            foodLinesFa = food,
            statsLinesFa = stats,
        )
    }

    private fun allFoodItems(): List<FoodItem> =
        customFoodItems + FoodBank.ITEMS

    private fun selectedFoods(): List<SelectedFood> = quantities.entries
        .filter { it.value > 0 }
        .mapNotNull { (id, qty) ->
            allFoodItems().firstOrNull { it.id == id }
                ?.let { SelectedFood(it, qty) }
        }

    private fun hasUnknownSelection(): Boolean =
        quantities.entries.any { it.value > 0 && it.key in unknownFoodIds }

    private fun customFoodItemOf(m: Map<String, Any?>): FoodItem? {
        val key = m.str("clientKey") ?: return null
        val name = m.str("name")?.takeIf { it.isNotBlank() } ?: return null
        val carbs = m.num("labelCarbsG") ?: return null
        val amount = m.num("labelAmount")?.takeIf { it > 0 } ?: return null
        val unit = m.str("labelUnit") ?: "gram"
        val unitFa = when (unit) {
            "ml" -> "میلی‌لیتر"; "piece" -> "عدد"; "glass" -> "لیوان"
            "package" -> "بسته"; "spoon" -> "قاشق"; else -> "گرم"
        }
        val units = carbs / 15.0
        return FoodItem(
            id = "custom:$key", nameFa = name, categoryFa = "خوراکی‌های من",
            referenceLabelFa = "${faNum(amount, 2)} $unitFa — برچسب: ${faNum(carbs, 1)} گرم کربوهیدرات کل",
            referenceGrams = if (unit == "gram") amount else null,
            referenceMilliliters = if (unit == "ml") amount else null,
            carbsTypicalG = carbs, carbsMinG = carbs, carbsMaxG = carbs,
            carbsApproximate = false, foodUnitsTypical = units,
            foodUnitsMin = units, foodUnitsMax = units,
            confidenceFa = "از روی برچسب خود خوراکی",
            fatTypicalG = m.num("labelFatG"),
            proteinTypicalG = m.num("labelProteinG"),
            amountPerRef = amount, amountUnitFa = unitFa,
        )
    }

    /** Label food from the pack. Unknown total carbohydrate is never
     *  zero: it becomes an unknown selection and the dose engine asks. */
    fun addCustomFood(
        name: String, carbsText: String, amountText: String,
        eatenText: String, zeroConfirmed: Boolean, unknown: Boolean,
    ) {
        val cleanName = name.trim()
        if (cleanName.length < 2 || cleanName.length > 80) {
            update { it.copy(meal = it.meal.copy(errorFa = "اسم خوراکی را بنویس.")) }
            return
        }
        if (unknown) {
            val eatenUnknown = parseDecimalInput(normalizeDigits(eatenText))
                ?.takeIf { it > 0 && it <= 100 } ?: 1.0
            val key = idGen()
            val item = FoodItem(
                id = "unknown:$key", nameFa = cleanName,
                categoryFa = "خوراکی‌های من",
                referenceLabelFa = "کربوهیدرات کل روی بسته نوشته نشده",
                carbsTypicalG = 0.0, carbsMinG = 0.0, carbsMaxG = 0.0,
                foodUnitsTypical = 0.0, foodUnitsMin = 0.0,
                foodUnitsMax = 0.0,
            )
            customFoodItems = listOf(item) + customFoodItems
            unknownFoodIds += item.id
            quantities[item.id] = eatenUnknown
            foodQuery = ""; foodCategory = null
            foodShowCount = FOOD_PAGE_SIZE
            refreshAll()
            return
        }
        val carbs = parseDecimalInput(normalizeDigits(carbsText))
        val amount = parseDecimalInput(normalizeDigits(amountText))
        val eaten = parseDecimalInput(normalizeDigits(eatenText))
        if (carbs == null || amount == null || eaten == null ||
            carbs < 0 || amount <= 0 || eaten <= 0 ||
            carbs > 1000 || amount > 10000 || eaten > 10000
        ) {
            update { it.copy(meal = it.meal.copy(errorFa =
                "عددهای برچسب را درست بنویس: کربوهیدرات کل، مقدار مرجع و مقدار خورده‌شده.")) }
            return
        }
        if (carbs == 0.0 && !zeroConfirmed) {
            update { it.copy(meal = it.meal.copy(errorFa =
                "صفر فقط وقتی درست است که روی برچسب «کربوهیدرات کل: ۰» نوشته باشد؛ تیک تأیید را بزن.")) }
            return
        }
        if (carbs / 15.0 * (eaten / amount) > 20) {
            update { it.copy(meal = it.meal.copy(errorFa =
                "مطمئنی درست وارد کردی؟ کربوهیدرات این خوراکی از ۳۰۰ گرم بیشتر شد و دوز استاندارد نمی‌سازد؛ عدد برچسب و مقدار خورده‌شده را دوباره چک کن.")) }
            return
        }
        launchBusy {
            val key = idGen()
            val food = linkedMapOf<String, Any?>(
                "clientKey" to key, "name" to cleanName,
                "labelCarbsG" to carbs, "labelAmount" to amount,
                "labelUnit" to "gram", "zeroConfirmed" to zeroConfirmed,
            )
            store.saveCustomFood(food)
            customFoodItemOf(food)?.let {
                customFoodItems = listOf(it) +
                    customFoodItems.filter { f -> f.id != it.id }
                quantities[it.id] = eaten / amount
            }
            if (syncConfig.endpoint.isNotBlank() &&
                secrets.readToken() is SecretRead.Present
            ) {
                sync.enqueue("addCustomFood", food +
                    ("zeroCarbsConfirmed" to zeroConfirmed), null)
                platform.enqueueSyncWork()
                scope.launch { syncNowInternal(pull = false) }
            }
            foodQuery = ""; foodCategory = "خوراکی‌های من"
            foodShowCount = FOOD_PAGE_SIZE
            refreshAll()
        }
    }

    private fun mealUiState(): MealUiState {
        val all = allFoodItems()
        /* Learning: foods she actually picked before rank higher
         * inside their match class / at the top of browsing. */
        val usage = foodUsageStats(logEntries())
        val searching = foodQuery.isNotBlank()
        val base = if (searching) {
            searchFoods(all, foodQuery, usage, now())
        } else {
            browseFoods(all, foodCategory, usage)
        }
        val selectedIds = quantities.filterValues { it > 0 }.keys
        val page = paginateFoods(base, foodShowCount, selectedIds)
        foodTotalCount = page.totalCount
        val sel = selectedFoods()
        val totals = selectedEffectiveFoodUnits(sel)
        return MealUiState(
            meal = mealKind,
            categoriesFa = listOf("خوراکی‌های من") + FoodBank.CATEGORIES_FA,
            selectedCategoryFa = foodCategory,
            queryFa = foodQuery,
            hasMoreFoods = page.hasMore,
            moreFoodsLabelFa = if (page.hasMore) {
                "نمایش بیشتر (${faNum(page.remainingCount)} خوراکی دیگر)"
            } else null,
            foodCountLabelFa = if ((searching || foodCategory != null) &&
                page.totalCount > 0
            ) {
                "از ${faNum(page.totalCount)} خوراکی، " +
                    "${faNum(page.visible.size)} تا اینجاست"
            } else null,
            foods = page.visible.map { food ->
                FoodUiItem(
                    id = food.id, nameFa = food.nameFa,
                    portionFa = food.referenceLabelFa,
                    unitsFa = if (food.foodUnitsTypical > 0) {
                        "${faNum(food.foodUnitsTypical, 1)} واحد غذا"
                    } else "بدون واحد قابل توجه",
                    unknownCarbs = food.id in unknownFoodIds,
                    quantity = quantities[food.id] ?: 0.0,
                    gramsPerReference = food.referenceGrams,
                    illnessWarningFa = illnessFoodWarning(
                        food, quantities[food.id] ?: 0.0, mealIllness,
                    )?.messageFa,
                    customaryUnitFa = customaryUnitOf(food).labelFa,
                    quantityStep = customaryUnitOf(food).step,
                    customaryAmount = customaryAmountOf(
                        food, quantities[food.id] ?: 0.0),
                )
            },
            selectedSummaryFa = if (sel.isEmpty()) null else
                sel.joinToString("، ") {
                    "${it.food.nameFa} × ${faNum(it.factor, 1)}"
                } + " — جمع کربوهیدرات ${faNum(totals.carbsG, 1)} گرم" +
                    " (${faNum(totals.units, 1)} واحد غذا)",
            canContinue = sel.isNotEmpty(),
            illness = mealIllness, activity = mealActivity,
            todayFoodsFa = todaySummary(logEntries(), now()).foodLinesFa,
            guidance = computeMealGuidance(
                nowMs = resolveManualTimeMs(mealManualTimeHhMm, now()) ?: now(),
                meal = mealKeyOf(mealKind),
                entries = logEntries(),
                settings = settings.dose,
                /* test49: same effective bedtime as home. */
                bedtimeTime = lastLearnedTimes["bedtime"]
                    ?: settings.alarms.bedtime.time,
            )?.let { g ->
                MealGuidanceUi(
                    titleFa = g.titleFa,
                    messageFa = g.messageFa,
                    suggestionFa = g.suggestionFa,
                    isLowSafety = g.isLowSafety,
                )
            },
            manualTimeHhMm = mealManualTimeHhMm,
            nowTimeHhMm = minutesToHhMm(tehranMinutesOfDay(now())),
            /* test51: frequent chips for THIS meal only, max 3,
               from the family's own log (21-day half-life). */
            /* Only foods still in the bank are ranked, so a stale
               id never eats one of the 3 chip slots. */
            frequentChips = frequentFoodChips(
                logEntries(), mealKeyOf(mealKind), now(),
                validFoodIds = all.map { it.id }.toSet(),
            ).mapNotNull { chip ->
                all.firstOrNull { it.id == chip.foodId }?.let { food ->
                    FrequentChipUi(food.id, food.nameFa)
                }
            },
        )
    }

    private fun hypoUiState(prev: HypoUiState): HypoUiState {
        if (hypoStartedAtMs == null) {
            return HypoUiState(
                step = HypoUiState.Step.ENTER_GLUCOSE,
                instructionFa = "قند را بگیر و عددش را بنویس.",
                errorFa = prev.errorFa,
            )
        }
        val last = hypoReadings.lastOrNull()
        return when {
            last != null && last.first >= settings.dose.hypoThreshold &&
                hypoTreated -> HypoUiState(
                step = HypoUiState.Step.RECOVERED,
                instructionFa = "قند ${faNum(last.first)} شد و افت تمام شد. ثبتش در دفتر ذخیره شد.",
            )
            !hypoTreated -> HypoUiState(
                step = HypoUiState.Step.TREAT_AND_WAIT,
                instructionFa = "قند ${faNum(last?.first ?: 0.0)} پایین است.",
                treatmentFa = hypoPlanFa(
                    settings.standards.copy(
                        childWeightKg = settings.childWeightKg,
                        hypoMinutes = settings.hypoMinutes,
                    ),
                    settings.hypoTreatmentFa,
                ),
                retestInMinutesFa = "${faNum(settings.hypoMinutes)} دقیقه",
            )
            else -> HypoUiState(
                step = HypoUiState.Step.RETEST,
                instructionFa = "وقت تست دوباره است.",
                errorFa = prev.errorFa,
            )
        }
    }

    /* ---------- navigation ---------- */
    fun navigate(dest: Destination) {
        /* test26: a manual glucose time picked once must not stick
           to the next visit hours later. */
        if (dest != Destination.GLUCOSE) glucoseManualTimeHhMm = null
        if (dest in managerDestinations && !managerSessionValid()) {
            pendingAfterUnlock = dest
            val pinNew = secrets.readPinHash() is SecretRead.Absent
            update { it.copy(destination = Destination.MANAGER_PIN,
                noticeFa = null,
                manager = it.manager.copy(pinIsNew = pinNew, pinErrorFa = null)) }
            return
        }
        if (dest == Destination.HOME) {
            decisionEntryId = null; pendingMealEntryId = null
            lastMealDraftId = null
            pendingPayload = null
        }
        if (dest == Destination.HOME && managerPin != null &&
            now() - managerUnlockedAtMs > 5 * 60_000L
        ) managerPin = null
        update {
            it.copy(
                destination = dest,
                // test34: every path to the PIN screen knows
                // whether a PIN exists yet.
                manager = if (dest == Destination.MANAGER_PIN) {
                    it.manager.copy(
                        pinIsNew = secrets.readPinHash()
                            is SecretRead.Absent,
                        pinErrorFa = null,
                    )
                } else it.manager,
                mealStep = if (dest == Destination.HOME) MealStep.FOOD else it.mealStep,
                noticeFa = null,
                emergencyEdit = if (dest == Destination.EMERGENCY_EDIT) {
                    EmergencyEditUiState(
                        doctorName = settingsMap?.obj("emergency")?.str("doctorName").orEmpty(),
                        doctorPhone = (settingsMap?.obj("emergency")?.str("doctorPhone")
                            ?: settingsMap?.str("doctorPhone")).orEmpty(),
                        parentPhone = (settingsMap?.obj("emergency")?.str("parentPhone")
                            ?: settingsMap?.str("familyPhone")).orEmpty(),
                        hospital = settingsMap?.obj("emergency")?.str("hospital").orEmpty(),
                        notes = settingsMap?.obj("emergency")?.str("notes").orEmpty(),
                    )
                } else it.emergencyEdit,
                alarmTimes = if (dest == Destination.ALARM_TIMES) {
                    it.alarmTimes.copy(errorFa = null, savedFa = null)
                } else it.alarmTimes,
            )
        }
        refreshAll()
    }
    /** External intent (alarm/widget/other app): manager destinations
     *  always re-gate, even with a live session. */
    fun navigateExternal(dest: Destination) {
        if (dest in managerDestinations) {
            managerPin = null
            pendingAfterUnlock = dest
            val pinNew = secrets.readPinHash() is SecretRead.Absent
            update {
                it.copy(
                    destination = Destination.MANAGER_PIN,
                    noticeFa = null,
                    manager = it.manager.copy(pinIsNew = pinNew, pinErrorFa = null),
                )
            }
            return
        }
        navigate(dest)
    }
    fun back() {
        val st = _state.value
        when {
            st.destination == Destination.MEAL &&
                st.mealStep == MealStep.GLUCOSE_NEED ->
                update { it.copy(mealStep = MealStep.FOOD) }
            st.destination == Destination.MEAL &&
                st.mealStep == MealStep.RESULT -> {
                /* test44: Back is cancel of this decision, not a
                   record. Delete the local draft; only the
                   explicit «ده دقیقه دیگر» keeps a reminder. */
                pendingPayload = null
                launchBusy { deletePendingDraft() }
                update { it.copy(mealStep = MealStep.FOOD) }
            }
            st.destination == Destination.LOG_EDIT ->
                navigate(Destination.LOG)
            st.destination in setOf(
                Destination.DOCTOR_ORDER, Destination.PAIRING,
                Destination.BACKUP, Destination.EMERGENCY_EDIT,
            ) && managerPin != null -> navigate(Destination.MANAGER_MENU)
            st.destination == Destination.REPORT ||
                st.destination == Destination.WIDGET_GUIDE ||
                st.destination == Destination.MOTHER_GUIDE ||
                st.destination == Destination.FAMILY_MESSAGES ||
                st.destination == Destination.ALARM_TIMES ||
                st.destination == Destination.ALARMS_PERMISSIONS ||
                st.destination == Destination.APPEARANCE ||
                st.destination == Destination.ANALYSIS ||
                st.destination == Destination.TITRATION ||
                st.destination == Destination.MANAGER_GUIDE ->
                navigate(Destination.MORE)
            st.destination == Destination.EDUCATION -> {
                highlightedLessonId = null
                navigate(Destination.MORE)
            }
            else -> navigate(Destination.HOME)
        }
        if (st.destination == Destination.MEAL) refreshAll()
    }
    /* test65: «قدم بعدی» advice notification has its own switch. */
    private fun notifyAdviceIfEnabled(
        titleFa: String, bodyFa: String, destination: String,
        sound: Boolean, vibrate: Boolean, bypassSilentDnd: Boolean,
    ) {
        if (!settings.alarms.adviceNotifEnabled) return
        platform.notifyAdvice(
            titleFa, bodyFa, destination,
            sound, vibrate, bypassSilentDnd)
    }
    fun dismissNotice() = update { it.copy(noticeFa = null) }
    fun showNotice(msg: String) = update { it.copy(noticeFa = msg) }
    fun setPermissions(p: PermissionsUiState) {
        update {
            it.copy(
                permissions = p.copy(testAlarmFa = it.permissions.testAlarmFa),
                home = it.home.copy(
                    alarmWarningFa = listOfNotNull(
                        if (!p.notificationsGranted) "اجازه اعلان داده نشده؛ آلارم با برنامه بسته نمی‌آید." else null,
                        if (!p.exactAlarmGranted) "آلارم دقیق فعال نیست؛ یادآوری ممکن است چند دقیقه دیر بیاید." else null,
                        if (!p.fullScreenGranted) "آلارم تمام‌صفحه فعال نیست؛ آلارم فقط اعلان می‌شود و ممکن است روی صفحه قفل دیده نشود." else null,
                        if (!p.batteryUnrestricted) "گوشی ممکن است برنامه را بخواباند و آلارم دیر برسد." else null,
                        if (!p.dndAccessGranted) "در حالت مزاحم نشوید ممکن است صدای آلارم نیاید." else null,
                    ).firstOrNull(),
                    alarmPermissions = listOfNotNull(
                        if (!p.notificationsGranted) AlarmPermissionUi("notifications", "اجازه اعلان داده نشده؛ آلارم با برنامه بسته نمی‌آید.", "اجازه اعلان را فعال کن") else null,
                        if (!p.exactAlarmGranted) AlarmPermissionUi("exact", "آلارم دقیق فعال نیست؛ یادآوری ممکن است چند دقیقه دیر بیاید.", "آلارم دقیق را فعال کن") else null,
                        if (!p.fullScreenGranted) AlarmPermissionUi("fullscreen", "آلارم تمام‌صفحه فعال نیست؛ آلارم فقط اعلان می‌شود و ممکن است روی صفحه قفل دیده نشود.", "آلارم تمام‌صفحه را فعال کن") else null,
                        if (!p.batteryUnrestricted) AlarmPermissionUi("battery", "گوشی ممکن است برنامه را بخواباند و آلارم دیر برسد.", "باتری برنامه را بدون محدودیت کن") else null,
                        if (!p.dndAccessGranted) AlarmPermissionUi("dnd", "در حالت مزاحم نشوید ممکن است صدای آلارم نیاید.", "صدای آلارم در مزاحم نشوید را فعال کن") else null,
                    ),
                ),
            )
        }
    }
    fun setTestAlarmMessage(msg: String) {
        update { it.copy(permissions = it.permissions.copy(testAlarmFa = msg)) }
    }

    /** test34: an Inject decision is stored as a LOCAL unconfirmed
     *  draft (meal/pending/LOCAL_ONLY + unconfirmedDraft) so the
     *  «زدی؟» card, the 15-min confirm alarm and the pending gate
     *  are alive again. It is never queued as a definite dose;
     *  confirm turns the same row into the final addEntry. */
    private suspend fun savePendingDraft(
        payload: Map<String, Any?>, atMs: Long,
        reuseLastMealDraft: Boolean = false,
    ): StoredEntry {
        val reuseId = decisionEntryId ?: if (reuseLastMealDraft) lastMealDraftId else null
        val existing = entries.firstOrNull {
            (it.clientMutationId ?: "local-${it.localId}") ==
                reuseId && it.status == "pending" &&
                it.payload["unconfirmedDraft"] == true
        }
        val decidedAt = maxOf(atMs, now())
        val existingRemind = existing?.payload?.num("pendingRemindAtMs")
            ?.toLong()?.takeIf { it > now() }
        val draftPayload = LinkedHashMap(payload).apply {
            put("unconfirmedDraft", true)
            put("decidedAtMs", decidedAt)
            put("pendingRemindAtMs", existingRemind ?: (decidedAt + 15 * 60_000L))
        }
        val draft = if (existing != null) {
            existing.copy(
                occurredAtMs = atMs, occurredAtIso = isoOf(atMs),
                payload = draftPayload, syncState = "LOCAL_ONLY",
            )
        } else {
            newStoredEntry("meal", "pending", atMs, draftPayload, idGen())
        }
        val stored = store.upsert(draft)
        entries = (listOf(stored) + entries.filter {
            it.clientMutationId != stored.clientMutationId &&
                it.localId != stored.localId
        }).sortedByDescending { it.occurredAtMs }
        decisionEntryId = stored.clientMutationId
            ?: "local-${stored.localId}"
        pendingMealEntryId = decisionEntryId
        if (reuseLastMealDraft) lastMealDraftId = decisionEntryId
        return stored
    }

    private suspend fun deletePendingDraft(allowSoleDraft: Boolean = false) {
        val draftId = decisionEntryId ?: lastMealDraftId
        val draft = entries.firstOrNull {
            (it.clientMutationId ?: "local-${it.localId}") ==
                draftId && it.status == "pending" &&
                it.payload["unconfirmedDraft"] == true
        } ?: if (allowSoleDraft) {
            /* Explicit cancel of the current ASK flow after process
               death: only when exactly one draft exists. */
            entries.filter {
                it.status == "pending" &&
                    it.payload["unconfirmedDraft"] == true &&
                    it.payload["deferredPending"] != true
            }.singleOrNull() ?: return
        } else return
        /* test47: never delete another decision's draft by guess. */
        draft.clientMutationId?.let { store.deleteLocalEntry(it) }
        entries = entries.filter { it.localId != draft.localId }
        decisionEntryId = null; pendingMealEntryId = null
        lastMealDraftId = null
    }

    private suspend fun saveEntryAndQueue(
        entry: StoredEntry, action: String = "addEntry",
        args: Map<String, Any?> = addEntryArgs(entry),
    ): StoredEntry {
        val paired = syncConfig.endpoint.isNotBlank() &&
            secrets.readToken() is SecretRead.Present
        if (action in setOf("updateEntry", "deleteEntry")) {
            recordEditBase(entry)
        }
        var stored = entry
        var enqueueFailed = false
        /* test29: enqueue ALWAYS, paired or not. Entries recorded
           before pairing / after disconnect used to stay LOCAL_ONLY
           forever and never reach the server after pairing. Only
           the flush is gated on pairing. */
        /* test49: an enqueue exception must not lose the record:
           store it FAILED (visible, pull-protected) and warn. */
        val id = runCatching {
            sync.enqueue(action, args, entry.toWireMap())
        }.getOrNull()
        if (id != null) {
            // Confirm/edit keep the entry's own identity; only a
            // brand-new entry adopts the queue-stamped id.
            stored = if (entry.clientMutationId != null) {
                entry.copy(syncState = "QUEUED")
            } else {
                entry.copy(clientMutationId = id, syncState = "QUEUED")
            }
        } else {
            enqueueFailed = true
            /* test47: a record that never entered the queue must not
               keep a stale SYNCED state a pull can overwrite. */
            stored = entry.copy(syncState = "FAILED")
        }
        stored = store.upsert(stored)
        entries = (listOf(stored) + entries.filter {
            it.clientMutationId != stored.clientMutationId ||
                stored.clientMutationId == null
        }.filter { it.localId != stored.localId || stored.localId == 0L })
            .sortedByDescending { it.occurredAtMs }
        if (paired && !enqueueFailed) {
            platform.enqueueSyncWork()
            scope.launch { syncNowInternal(pull = false) }
        }
        refreshAll()
        if (enqueueFailed) {
            // (warning below, paired or not)
            val msg = "این ثبت روی گوشی ذخیره شد، ولی وارد صف ارسال به سرور نشد؛ لطفاً آن را بررسی کن."
            update {
                it.copy(
                    noticeFa = msg,
                    pairing = it.pairing.copy(errorFa = msg),
                )
            }
        }
        return stored
    }

    /** Real server protocol: updateEntry targets the numeric server id.
     *  entryClientMutationId rides along only so the offline queue can
     *  rewrite id after the queued addEntry ahead of it is accepted. */
    private fun updateEntryArgs(entry: StoredEntry): Map<String, Any?> =
        linkedMapOf(
            "id" to entry.serverId,
            "entryClientMutationId" to entry.clientMutationId,
            "status" to entry.status,
            "payload" to entry.payload,
            "occurredAt" to entry.occurredAtIso,
            "actor" to "خانواده",
            /* test29: base version for CAS when the server sent one;
               ignored by the live server today. */
            "expectedVersion" to (entry.baseUpdatedAtIso
                ?: entry.clientMutationId?.let { editBases[it]?.second }),
        )

    /** Server-shaped snackRule.learning: iobTrust/applyToDose/
     *  doctorConfirmed + similarHigh object (or null), never boolean. */
    private fun learningPayloadMap(
        learning: ir.ckar.diabetesapp.domain.LearningState?,
    ): Map<String, Any?> = mapOf(
        "biasUnits" to 0.0,
        "confidence" to (learning?.confidence?.name?.lowercase() ?: "none"),
        "samples" to (learning?.certainSnackEpisodes ?: 0),
        "iobTrust" to (learning?.iobTrust ?: 1.0),
        "applyToDose" to settings.learning.applyToDose,
        "doctorConfirmed" to settings.learning.doctorConfirmed,
        "similarHigh" to learning?.similarHigh?.let {
            mapOf(
                "startGlucose" to it.startGlucose,
                "endGlucose" to it.endGlucose,
                "carbsG" to it.carbsG,
            )
        },
    )

    private fun parseGlucose(text: String): Double? {
        val v = parseDecimalInput(normalizeDigits(text).trim())
        return v?.takeIf { it in 20.0..800.0 && it == it.toLong().toDouble() }
    }

    /* ---------- glucose / ketone ---------- */
    fun saveGlucose(
        text: String, symptomsFa: List<String>, ketoneText: String?,
        explanationFa: String = "",
        fromNotification: Boolean = false,
    ): Boolean {
        val glucose = parseGlucose(text)
        if (glucose == null) {
            update {
                it.copy(glucose = it.glucose.copy(
                    errorFa = "عدد قند را درست بنویس؛ بین ۲۰ تا ۸۰۰.",
                ))
            }
            return false
        }
        launchBusy {
            saveGlucoseInternal(
                glucose, symptomsFa, ketoneText, fromNotification,
                explanationFa = explanationFa)
        }
        return true
    }

    private suspend fun saveGlucoseInternal(
        glucose: Double, symptomsFa: List<String>, ketoneText: String?,
        fromNotification: Boolean,
        alarmId: String? = null, alarmKind: String? = null,
        explanationFa: String = "",
    ) {
            val wallNowMs = now()
            val nowMs = if (fromNotification) wallNowMs
            else (resolveManualTimeMs(glucoseManualTimeHhMm, wallNowMs) ?: wallNowMs)
            glucoseManualTimeHhMm = null
            val symptoms = KetoneSymptom.entries
                .filter { it.fa in symptomsFa }
            val ketone = KetoneResult.fromWire(ketoneText)
            val prior = logEntries()
                .filter {
                    it.glucose != null && !it.isContextOnly &&
                        it.trusted && it.deletedAtMs == null
                }
                .map {
                    KetoneReadingLite(
                        it.glucose!!, it.occurredAtMs, it.ketoneResult,
                    )
                }
            /* test29: correction decision FIRST (wall-clock gates,
               entry stamp stays manual), ketone text after it and
               neutral — it must never say «give correction» when
               the correction was blocked or none. */
            val postMealDecision = decidePostMealCorrection(
                glucose, nowMs, logEntries(), settings.dose,
                settings.twoHourMinutes,
                illnessNow = symptoms.isNotEmpty(),
                ketoneNow = ketone?.wire,
                wallNowMs = wallNowMs,
                hypoInProgress = hypoStartedAtMs != null,
            )
            val standalone = postMealDecision.outcome ==
                PostMealCorrectionOutcome.NONE
            val correctionDecision = if (!standalone) postMealDecision
            else decideStandaloneCorrection(
                glucose, nowMs, logEntries(), settings.dose,
                settings.dose.coefficients[MealKey.SNACK]
                    ?: settings.fixedCoefficient,
                glucoseLabel(nowMs),
                illnessNow = symptoms.isNotEmpty(),
                ketoneNow = ketone?.wire,
                wallNowMs = wallNowMs,
                hypoInProgress = hypoStartedAtMs != null,
            )
            val decision = decideKetone(KetoneDecisionInput(
                glucose = glucose, nowMs = nowMs,
                threshold = settings.dose.ketoneThreshold,
                persistenceMinutes = settings.ketonePersistenceMinutes,
                testOnFirstHigh = settings.ketoneTestOnFirstHigh,
                priorReadings = prior,
                sick = symptoms.isNotEmpty(),
                symptoms = symptoms,
                doctorPlanFa = settings.standards.sickDayPlanFa,
            ))
            val alarmLabel = when (alarmKind) {
                "bedtime" -> "قبل خواب"
                "night" -> "۳ بامداد"
                "fasting" -> "ناشتا / قبل صبحانه"
                "beforeLunch" -> "قبل ناهار"
                "beforeSnack" -> "قبل میان‌وعده"
                "beforeDinner" -> "قبل شام"
                "twoHour" -> "دو ساعت بعد غذا"
                else -> null
            }
            val payload = linkedMapOf<String, Any?>(
                "glucose" to glucose,
                "label" to if (
                    !standalone && correctionDecision.outcome !=
                        PostMealCorrectionOutcome.NONE
                ) "دو ساعت بعد غذا" else alarmLabel ?: glucoseLabel(nowMs),
                "userNoteFa" to explanationFa.trim().take(500),
                "symptoms" to symptoms.map { it.wire },
                "sickDay" to symptoms.isNotEmpty(),
            )
            if (alarmId != null) payload["alarmId"] = alarmId
            if (alarmKind != null) payload["alarmKind"] = alarmKind
            if (correctionDecision.outcome !=
                PostMealCorrectionOutcome.NONE
            ) {
                payload["postMealCorrection"] = mapOf(
                    "outcome" to correctionDecision.outcome.name.lowercase(),
                    "meal" to correctionDecision.meal?.wire,
                    "mealEntryKey" to correctionDecision.mealEntryKey,
                    "mealAtMs" to correctionDecision.mealAtMs,
                    "coefficient" to correctionDecision.coefficient,
                    "rawCorrection" to correctionDecision.rawCorrection,
                    "formulaUnits" to correctionDecision.formulaUnits,
                    "suggestedUnits" to correctionDecision.suggestedUnits,
                    "activeInsulin" to correctionDecision.activeInsulin,
                    "deductionUnits" to correctionDecision.deductionUnits,
                    "overlapRapidUnits" to
                        correctionDecision.overlapRapidUnits,
                    "overlapRapidAtMs" to
                        correctionDecision.overlapRapidAtMs,
                    "previousRapidUnits" to
                        correctionDecision.previousRapidUnits,
                    "previousRapidAtMs" to
                        correctionDecision.previousRapidAtMs,
                    "reasonFa" to correctionDecision.reasonFa,
                )
            }
            if (ketone != null) {
                payload["ketoneResult"] = ketone.wire
                payload["ketoneCheckedAtMs"] = nowMs
                payload["ketoneCheckedAt"] = isoOf(nowMs)
            }
            saveEntryAndQueue(newStoredEntry(
                "glucose", "done", nowMs, payload, idGen(),
            ))
            val ketoneAdvice = listOfNotNull(
                decision.messageFa.takeIf {
                    decision.level != KetoneLevel.NONE
                },
                ketone?.let {
                    ketoneAdviceFa(it, symptoms.isNotEmpty(), settings.standards)
                },
            )
            val advice = (listOfNotNull(
                correctionDecision.reasonFa.takeIf {
                    correctionDecision.outcome ==
                        PostMealCorrectionOutcome.BLOCKED ||
                        correctionDecision.outcome ==
                        PostMealCorrectionOutcome.NO_INJECT_ROUNDED_ZERO
                },
            ) + ketoneAdvice + listOfNotNull(
                if (glucose < settings.dose.hypoThreshold) {
                    "قند پایین است؛ از صفحه افت قند درمان و تست دوباره را شروع کن."
                } else null,
            )).joinToString(" ")
            val adviceSummary = listOfNotNull(
                correctionDecision.shortFa.takeIf {
                    correctionDecision.outcome ==
                        PostMealCorrectionOutcome.BLOCKED ||
                        correctionDecision.outcome ==
                        PostMealCorrectionOutcome.NO_INJECT_ROUNDED_ZERO
                },
                decision.shortFa.takeIf {
                    decision.level != KetoneLevel.NONE &&
                        decision.shortFa.isNotBlank()
                },
                if (glucose < settings.dose.hypoThreshold) {
                    "قند پایین است؛ درمان افت را شروع کن."
                } else null,
            ).joinToString(" ").takeIf { it.isNotBlank() }

            /* test49: controller boundary — a standalone correction
               NEVER becomes an injection card/notification here,
               whatever the domain returns. */
            if (standalone && correctionDecision.outcome ==
                PostMealCorrectionOutcome.INJECT
            ) {
                setGlucoseAdvice(
                    "الان اصلاحی جدا نزن؛ اگر غذا می‌خورد، خوراکی را " +
                        "انتخاب کن تا اصلاحی داخل انسولین غذا حساب شود. " +
                        "اگر نمی‌خورد، قبل از وعده بعد قند را دوباره بگیر.",
                    summaryFa = "اصلاحی مستقل خودکار داده نمی‌شود.",
                )
                update { it.copy(destination = Destination.HOME) }
                refreshAll()
                return
            }
            if (correctionDecision.outcome ==
                PostMealCorrectionOutcome.INJECT
            ) {
                val mealKey = correctionDecision.meal!!
                val mealCoefficient =
                    settings.dose.coefficients[mealKey]
                        ?: settings.fixedCoefficient
                val warnings = ketoneAdvice.filter { it.isNotBlank() }
                val correctionPayload = linkedMapOf<String, Any?>(
                    "meal" to mealKey.wire,
                    "label" to if (standalone) "اصلاحی مستقل" else "اصلاحی دو ساعت بعد ${mealKey.fa}",
                    "glucose" to glucose,
                    "glucoseMeasuredAtMs" to nowMs,
                    "glucoseContextOnly" to false,
                    "glucoseAgeMinutes" to 0.0,
                    "foodUnits" to 0.0,
                    "hasUnknownCarbs" to false,
                    // Server meal protocol requires one bank item; this
                    // zero-unit placeholder is labelled as no food in
                    // the visible name/description, never as eaten food.
                    "items" to listOf(mapOf<String, Any?>(
                        "name" to if (standalone) "اصلاحی مستقل (بدون خوراکی)" else "اصلاحی دو ساعت بعد غذا (بدون خوراکی)",
                        "description" to
                            "بدون خوراکی؛ فقط اصلاحی طبق دستور پزشک",
                        "foodId" to "water",
                        "factor" to 1.0,
                        "foodUnits" to 0.0,
                        "unknownCarbs" to false,
                    )),
                    "finalUnits" to correctionDecision.suggestedUnits,
                    /* test38: formulaUnits is the rounded doctor
                       formula BEFORE the overlap reduction;
                       finalUnits is the dose to inject. */
                    "formulaUnits" to correctionDecision.formulaUnits,
                    "raw" to correctionDecision.rawCorrection,
                    "rawDose" to correctionDecision.rawCorrection,
                    "foodInsulin" to 0.0,
                    "threshold" to settings.dose.threshold,
                    "correctionDivisor" to settings.dose.correctionDivisor,
                    "roundingStep" to settings.dose.roundingStep,
                    "correctionCoefficient" to mealCoefficient,
                    "hypoThreshold" to settings.dose.hypoThreshold,
                    "ketoneThreshold" to settings.dose.ketoneThreshold,
                    "exactThresholdBehavior" to
                        if (settings.dose.exactThresholdUp) "up" else "down",
                    "snackRule" to linkedMapOf<String, Any?>(
                        "outcome" to "normal",
                        "reasonFa" to correctionDecision.reasonFa,
                        "activeInsulin" to correctionDecision.activeInsulin,
                        "deductionUnits" to correctionDecision.deductionUnits,
                        "overlapRapidUnits" to
                            correctionDecision.overlapRapidUnits,
                        "overlapRapidAtMs" to
                            correctionDecision.overlapRapidAtMs,
                        "minutesSinceRapid" to
                            correctionDecision.previousRapidAtMs?.let {
                                (nowMs - it) / 60000.0
                            },
                        "lastRapidAtMs" to
                            correctionDecision.previousRapidAtMs,
                        "settings" to
                            snackRuleSettingsMap(settings.dose.snackRule),
                        "learning" to learningPayloadMap(null),
                    ),
                    "snackContext" to mapOf(
                        "illness" to symptoms.isNotEmpty(),
                        "activity" to false,
                    ),
                    "sickDay" to symptoms.isNotEmpty(),
                    /* test47: warnings start UNacknowledged. */
                    "warningsAcknowledged" to emptyList<String>(),
                    "warningsFa" to warnings,
                    "glucoseMeasuredAt" to isoOf(nowMs),
                    "coefficient" to mealCoefficient,
                    "correction" to correctionDecision.rawCorrection,
                    "fatProtein" to run {
                        val fp = summarizeFatProtein(
                            listOf(FoodBank.ITEMS.first { it.id == "water" }
                                .fatProteinInput(1.0)),
                            settings.dose.fatProtein,
                        )
                        mapOf(
                            "high" to fp.high, "level" to fp.level.wire,
                            "knownFatG" to fp.knownFatG,
                            "knownProteinG" to fp.knownProteinG,
                            "unknownCount" to fp.unknownCount,
                            "lateCheckMinutes" to fp.lateCheckMinutes,
                            "tipDoneCount" to 0,
                            "extraInsulinUnits" to 0.0,
                            "settings" to
                                fatProteinSettingsMap(settings.dose.fatProtein),
                        )
                    },
                    "dosePurpose" to if (standalone)
                        ir.ckar.diabetesapp.domain.LogEntry
                            .STANDALONE_CORRECTION_PURPOSE
                    else ir.ckar.diabetesapp.domain.LogEntry
                            .POST_MEAL_CORRECTION_PURPOSE,
                    "correctionForEntryKey" to
                        correctionDecision.mealEntryKey,
                    "correctionForMeal" to mealKey.wire,
                    "mealAtMs" to correctionDecision.mealAtMs,
                    "mealAt" to correctionDecision.mealAtMs?.let { isoOf(it) },
                    "previousRapidUnits" to
                        correctionDecision.previousRapidUnits,
                    "previousRapidAtMs" to
                        correctionDecision.previousRapidAtMs,
                    "overlapRapidUnits" to
                        correctionDecision.overlapRapidUnits,
                    "overlapRapidAtMs" to
                        correctionDecision.overlapRapidAtMs,
                    "overlapRapidAt" to
                        correctionDecision.overlapRapidAtMs?.let { isoOf(it) },
                    "previousRapidAt" to
                        correctionDecision.previousRapidAtMs?.let { isoOf(it) },
                    "duplicateReason" to
                        (if (standalone) "اصلاحی مستقل (قاعده خانواده، نه دستور پزشک)؛ "
                        else "اصلاحی دو ساعت بعد ${mealKey.fa} طبق دستور پزشک؛ ") +
                        (if (correctionDecision.deductionUnits > 0) {
                            "فرمول ${faNum(correctionDecision.formulaUnits)} واحد بود و " +
                                "${faNum(correctionDecision.deductionUnits)} واحد به‌خاطر " +
                                "روی‌هم‌افتادن انسولین‌ها کم شد (این کم‌کردن دستور " +
                                "جداگانه پزشک نیست) و دوز نهایی " +
                                "${faNum(correctionDecision.suggestedUnits)} واحد است؛ "
                        } else "") +
                        "دوز قبلی و زمانش در همین ثبت آمده و برای این وعده " +
                        "فقط یک اصلاحی داده می‌شود.",
                    "note" to correctionDecision.reasonFa,
                )
                decisionWarnings = warnings
                warningsAck = warnings.isEmpty()
                pendingPayload = correctionPayload
                pendingMealAtMs = nowMs
                // test34: local unconfirmed draft (never queued).
                savePendingDraft(correctionPayload, nowMs)
                mergedCorrectionGlucose = glucose
                mergedCorrectionAtMs = nowMs
            /* Validity runs from the correction decision, not from
               tapping «غذا» (test47). */
                mergedCorrectionEntryId = decisionEntryId
                mergedCorrectionRawUnits =
                    correctionDecision.rawCorrection
                mergedCorrectionDeductionUnits =
                    correctionDecision.deductionUnits
                mergedCorrectionActiveInsulin =
                    correctionDecision.activeInsulin
                val decisionUi = DoseDecisionUi.Inject(
                    faNum(correctionDecision.suggestedUnits),
                    correctionDecision.reasonFa,
                    warnings,
                    /* test38: the two-hour correction is expected
                       inside the duplicate window after its meal;
                       warning duplicate there is stale noise on
                       every correction. Standalone keeps it. */
                    duplicateWarning = standalone &&
                        (correctionDecision.previousRapidAtMs?.let {
                            nowMs - it <
                                (settings.dose.duplicateHours * 3600000)
                                    .toLong()
                        } ?: false),
                    summaryFa = correctionDecision.shortFa,
                    canMergeWithFood = true,
                    bedtimeChoice = false,
                )
                update {
                    it.copy(
                        destination = Destination.RESULT,
                        decision = decisionUi,
                        glucose = it.glucose.copy(errorFa = null),
                        noticeFa = null,
                    )
                }
                refreshAll()
                update {
                    it.copy(
                        destination = Destination.RESULT,
                        decision = decisionUi,
                        noticeFa = null,
                    )
                }
                if (fromNotification) {
                    /* Nobody is watching a screen: the correction
                       instruction must alert like an alarm, or the
                       entered value would look like "done". */
                    adviceNotificationEntryKey = decisionEntryId
                    notifyAdviceIfEnabled(
                        "اصلاحی طبق دستور پزشک",
                        "قند ${faNum(glucose)} ثبت شد. اصلاحی " +
                            "${faNum(correctionDecision.suggestedUnits)} " +
                            "واحد طبق دستور پزشک است" +
                            (if (correctionDecision.deductionUnits > 0) {
                                " (فرمول ${faNum(correctionDecision.formulaUnits)} " +
                                    "واحد بود و ${faNum(correctionDecision.deductionUnits)} " +
                                    "واحد به‌خاطر روی‌هم‌افتادن انسولین‌ها " +
                                    "کم شد؛ این کم‌کردن قاعده خانواده " +
                                    "است، نه دستور پزشک)"
                            } else "") +
                            "؛ برنامه را باز کن، " +
                            "تزریق کن و بعد تأییدش کن.",
                        Destination.RESULT.name,
                        settings.alarms.sound, settings.alarms.vibrate,
                        settings.alarms.bypassSilentDnd,
                    )
                }
                return
            }

            if (glucose < settings.dose.hypoThreshold &&
                hypoStartedAtMs == null
            ) {
                hypoStartedAtMs = nowMs
                hypoReadings = listOf(glucose to nowMs)
                hypoTreated = false; hypoRetestDueMs = null
                persistHypoSession()
            }
            update {
                it.copy(
                    destination = if (glucose < settings.dose.hypoThreshold) {
                        Destination.HYPO
                    } else Destination.HOME,
                    glucose = it.glucose.copy(errorFa = null),
                    noticeFa = "قند ${faNum(glucose)} ثبت شد.",
                )
            }
            // test34: this card only shows when no automatic
            // correction was given; printing the formula units here
            // would hand out a dose the gates just blocked.
            val motherRole = familyRoleExplicit &&
                familyDeviceRole == FamilyDeviceRole.MOTHER
            val urgentHighFa = if (glucose >= 600) {
                if (motherRole) {
                    "قند خیلی بالاست؛ دوز برنامه رو نزن. همین حالا دوباره قند رو بگیر. اگه باز همین‌قدر بالاست، کتون رو چک کن و فوری با تیم درمان تماس بگیر. اگه استفراغ، نفس‌کشیدن سخت یا خواب‌آلودگی غیرعادی داره، منتظر نمون و با اورژانس تماس بگیر."
                } else {
                    "قند ${faNum(glucose)} بحرانی است؛ دوز خودکار مسدود است. همین حالا قند را دوباره بگیر؛ اگر باز ۶۰۰ یا بالاتر بود یا دستگاه HI نشان داد، فوراً کتون را چک کن و با تیم درمان تماس بگیر. اگر استفراغ، نفس‌کشیدن سخت یا خواب‌آلودگی غیرعادی دارد، منتظر تست نمان و با اورژانس تماس بگیر."
                }
            } else if (glucose >= 350) {
                if (motherRole) {
                    "قند خیلی بالاست. همین حالا کتون رو چک کن و با تیم درمان تماس بگیر. خودت اصلاحی جدا نزن."
                } else {
                    "قند ${faNum(glucose)} خیلی بالاست. کتون را همین حالا چک کن. " +
                        "برنامه اصلاحی خودکار نداد؛ دلیلش در همین کارت است. " +
                        "با تیم درمان تماس بگیر."
                }
            } else null
            val finalAdvice = listOfNotNull(urgentHighFa, advice.takeIf { it.isNotBlank() })
                .joinToString(" ")
            if (finalAdvice.isNotBlank()) setGlucoseAdvice(
                finalAdvice, summaryFa = adviceSummary ?: urgentHighFa,
                ketoneStripPrompt = decision.needsStrip && ketone == null,
                critical = glucose >= 600 || decision.level ==
                    KetoneLevel.URGENT,
            )
            else if (glucose >= settings.dose.hypoThreshold &&
                glucose <= settings.dose.threshold
            ) {
                glucoseAdviceFa = null; glucoseAdviceSummaryFa = null; glucoseAdviceCritical = false
                ketonePrompt = false
                /* test55: the previous reading's advice
                   notification dies with its card. */
                adviceNotificationEntryKey = null
                runCatching { platform.cancelAdvice() }
            }
            refreshAll()
            if (fromNotification &&
                glucose < settings.dose.hypoThreshold
            ) {
                notifyAdviceIfEnabled(
                    "قند پایین است",
                    "قند ${faNum(glucose)} ثبت شد و پایین است؛ " +
                        "درمان افت را همین حالا شروع کن و برنامه را باز کن.",
                    Destination.HYPO.name,
                    settings.alarms.sound, settings.alarms.vibrate,
                    settings.alarms.bypassSilentDnd,
                )
            } else if (fromNotification && finalAdvice.isNotBlank()) {
                notifyAdviceIfEnabled(
                    "قدم بعدی قند", finalAdvice, Destination.HOME.name,
                    settings.alarms.sound, settings.alarms.vibrate,
                    settings.alarms.bypassSilentDnd)
            }
    }

    /**
     * Direct glucose entry from the alarm notification / watch.
     * Same validation and follow-up decisions as the in-app
     * screen. A double answer (watch + phone, double tap) with
     * the same value inside 3 minutes is one reading, not two.
     */
    fun saveGlucoseFromNotification(
        text: String, hypo: Boolean,
        alarmId: String? = null, alarmKind: String? = null,
    ): Boolean {
        parseGlucose(text) ?: return false
        scope.launch {
            saveGlucoseFromNotificationSuspend(
                text, hypo, alarmId, alarmKind)
        }
        return true
    }

    /** Awaited variant: returns only after the entry is persisted,
        so the receiver can dismiss the notification safely. */
    suspend fun saveGlucoseFromNotificationSuspend(
        text: String, hypo: Boolean,
        alarmId: String? = null, alarmKind: String? = null,
    ): Boolean {
        val glucose = parseGlucose(text) ?: return false
        var accepted = false
        withBusy {
            val nowMs = now()
            val last = lastNotificationGlucose
            /* test47: dedupe ONLY on the stable alarm identity —
               two real tests with the same value are two readings.
               The key is consumed after a successful save. */
            val duplicate = alarmId != null && last != null &&
                last.first == alarmId && last.second == glucose &&
                nowMs - last.third in 0..3 * 60000L
            if (duplicate) {
                refreshAll()
                accepted = true
                return@withBusy
            }
            if (hypo) hypoGlucoseInternal(glucose, fromNotification = true)
            else saveGlucoseInternal(
                glucose, emptyList(), null, fromNotification = true,
                alarmId = alarmId, alarmKind = alarmKind,
            )
            lastNotificationGlucose = Triple(alarmId, glucose, nowMs)
            accepted = true
        }
        return accepted
    }

    /**
     * «زدم/نزدم» from the notification/watch. Refused (false)
     * when the pending dose carries warnings or a duplicate-dose
     * risk: those must be seen on the confirm screen, never
     * recorded blindly from the shade.
     */
    fun confirmFromNotification(
        injected: Boolean, entryId: String? = null,
    ): Boolean {
        if (!notificationConfirmAllowed(entryId)) return false
        if (injected) injected() else notInjected()
        return true
    }

    /** Awaited variant: dismiss only after the confirm persisted. */
    suspend fun confirmFromNotificationSuspend(
        injected: Boolean, entryId: String? = null,
    ): Boolean {
        var accepted = false
        withBusy {
            if (notificationConfirmAllowed(entryId)) {
                confirmPendingInternal(injected, entryId = entryId)
                accepted = true
            }
        }
        return accepted
    }

    private fun notificationConfirmAllowed(
        entryId: String? = null,
    ): Boolean {
        /* No 6-hour UI window here: the پیگیری outlives it, and
           the answer must still land on the same pending entry. */
        /* test45: already merged/injected elsewhere — the
           notification answer must not land on a closed row. */
        /* test47: the answer lands ONLY on the record the
           notification was about, still open and not deleted. */
        val pending = if (entryId != null) {
            entries.firstOrNull {
                (it.clientMutationId ?: "local-${it.localId}") == entryId &&
                    it.kind == "meal" && it.status == "pending" &&
                    it.deletedAtIso == null &&
                    it.toLogEntry().pendingClosedBy(
                        entries.map { e -> e.toLogEntry() }) == null
            } ?: return false
        } else pendingEntry() ?: return false
        val warnings = payloadWarningsFa(pending.payload["warningsFa"])
        val acked =
            payloadWarningsFa(pending.payload["warningsAcknowledged"])
        if (warnings.isNotEmpty() && !acked.containsAll(warnings)) {
            return false
        }
        val logs = logEntries()
        val plog = pending.toLogEntry()
        val duplicate = pendingDuplicateWarning(
            plog, logs, settings.dose.duplicateHours,
        )
        if (duplicate) return false
        decisionEntryId = null
        pendingMealEntryId = pending.clientMutationId
            ?: "local-${pending.localId}"
        return true
    }

    private fun effectiveBasal(nowMs: Long = now()) =
        ir.ckar.diabetesapp.domain.effectiveBasalToday(
            logEntries(), settings.dose, settings.doctorTitration,
            nowMs,
        )

    private fun basalDetailText(nowMs: Long): String {
        val day = tehranDayKey(nowMs)
        val cached = shownBasalSnapshot?.takeIf {
            _state.value.destination == Destination.BASAL &&
                it.first == basalSnapshotKey(day)
        }?.second
        val fresh = effectiveBasal(nowMs)
        // test35 safety: a low synced in while this screen is open
        // must lower the shown/recorded dose; snapshot only prevents
        // the dose rising back after it was shown reduced.
        val eff = if (cached != null && cached.units < fresh.units) {
            cached
        } else fresh.also {
            shownBasalSnapshot = basalSnapshotKey(day) to it
        }
        return if (eff.reduced) {
            "${faNum(eff.units)} واحد انسولین پایه ساعت " +
                "${faDigits(settings.dose.basalTime)} طبق دستور پزشک. " +
                "چون قند ناشتای امروز زیر ${faNum(settings.doctorTitration.targetLow)} بوده، " +
                "پایه امروز ${faNum(settings.doctorTitration.basalStepUnits)} واحد کمتر از ${faNum(settings.dose.basalUnits)} واحد است."
        } else {
            "${faNum(settings.dose.basalUnits)} واحد انسولین پایه ساعت " +
                "${faDigits(settings.dose.basalTime)} طبق دستور پزشک."
        }
    }

    private fun glucoseLabel(nowMs: Long): String {
        val mins = ir.ckar.diabetesapp.domain.tehranMinutesOfDay(nowMs)
        val bedtime = ir.ckar.diabetesapp.domain.timeToMinutes(
            lastLearnedTimes["bedtime"] ?: settings.alarms.bedtime.time,
        ) ?: 1320
        val night = ir.ckar.diabetesapp.domain.timeToMinutes(
            settings.nightCheckTime,
        ) ?: 180
        /* test49: bedtime window crosses midnight (00:30 slot:
           23:45 and 00:15 are both «قبل خواب»). */
        val bedtimeDiff = (mins - bedtime + 1440) % 1440
        val clockLabel = when {
            bedtimeDiff >= 1380 || bedtimeDiff <= 30 ->
                "قبل خواب"
            kotlin.math.abs(mins - night) <= 90 && mins < 6 * 60 ->
                "۳ بامداد"
            mins in 300 until 630 -> "ناشتا / قبل صبحانه"
            mins in 690 until 810 -> "قبل ناهار"
            mins in 930 until 1050 -> "قبل میان‌وعده"
            mins in 1080 until 1230 -> "قبل شام"
            else -> ""
        }
        return ir.ckar.diabetesapp.domain.smartGlucoseLabel(
            nowMs, logEntries(), clockLabel,
        )
    }

    /* ---------- basal ---------- */
    fun setGlucoseManualTime(hhMm: String?) {
        glucoseManualTimeHhMm = hhMm
        refreshAll()
    }
    fun setMealManualTime(hhMm: String?) {
        mealManualTimeHhMm = hhMm
        // test34: changing the manual time on the RESULT page
        // recomputes the dose for that time instead of saving the
        // stale dose at the new time.
        val input = lastMealDecisionInput
        if (input != null &&
            state.value.destination == Destination.MEAL &&
            state.value.mealStep == MealStep.RESULT
        ) {
            decideMeal(
                input.first, input.second, input.third,
                payloadGlucose = lastMealPayloadGlucose,
            )
        } else {
            refreshAll()
        }
    }
    fun recordBasal(done: Boolean) = recordBasalWithTime(done, null)
    fun recordBasalWithTime(done: Boolean, manualTimeHhMm: String?,
        explanationFa: String = "") {
        if (settings.dose.basalUnits <= 0) {
            update { it.copy(noticeFa =
                "دستور انسولین پایه هنوز در تنظیمات مدیر وارد نشده؛ اول دستور پزشک را وارد کن.") }
            return
        }
        launchBusy {
            /* test28: basal already recorded today must not be
               recorded twice from a shortcut/alarm re-entry. */
            if (done && entries.any { e ->
                    e.kind == "basal" && e.status == "done" &&
                        e.deletedAtIso == null &&
                        tehranDayKey(e.occurredAtMs) ==
                        tehranDayKey(now())
                }
            ) {
                update { it.copy(
                    destination = Destination.HOME,
                    noticeFa = "انسولین پایه امروز قبلاً ثبت شده است.",
                ) }
                refreshAll()
                return@launchBusy
            }
            // Default basal timestamp is the doctor-ordered basal time,
            // NOT the moment the button was tapped; «ساعت دیگر» overrides it.
            val basalMs = resolveBasalTimeMs(
                settings.dose.basalTime, manualTimeHhMm, now(),
            )
            val basalDay = tehranDayKey(basalMs)
            val freshBasal = effectiveBasal(basalMs)
            val snapBasal = shownBasalSnapshot?.takeIf {
                it.first == basalSnapshotKey(basalDay)
            }?.second
            val effBasal = if (snapBasal != null &&
                snapBasal.units < freshBasal.units) snapBasal
            else freshBasal
            if (done) shownBasalSnapshot = null
            val basalEntry = newStoredEntry(
                "basal", if (done) "done" else "missed", basalMs,
                mapOf(
                    "basalUnits" to effBasal.units,
                    "units" to effBasal.units,
                    "scheduledTime" to settings.dose.basalTime,
                    "manualTime" to (manualTimeHhMm != null),
                    "userNoteFa" to explanationFa.trim().take(500),
                    "reducedForLowGlucose" to effBasal.reduced,
                    "lowGlucose" to effBasal.lowGlucose,
                ), idGen(),
            )
            // Server accepts only basal status "done"; a missed basal is
            // kept in the local log and never queued with an invented status.
            val storedDone = if (done) saveEntryAndQueue(basalEntry) else {
                val stored = store.upsert(basalEntry)
                entries = (listOf(stored) + entries.filter {
                    it.clientMutationId != stored.clientMutationId ||
                        stored.clientMutationId == null
                }.filter { it.localId != stored.localId || stored.localId == 0L })
                    .sortedByDescending { it.occurredAtMs }
                null
            }
            val enqueueWarned = storedDone != null &&
                syncConfig.endpoint.isNotBlank() &&
                secrets.readToken() is SecretRead.Present &&
                storedDone.syncState != "QUEUED"
            update {
                it.copy(
                    destination = Destination.HOME,
                    noticeFa = if (enqueueWarned) it.noticeFa else if (done) {
                        "انسولین پایه ساعت ${tehranTimeFa(basalMs)} ثبت شد."
                    } else "نزدن انسولین پایه در دفتر ثبت شد.",
                )
            }
            refreshAll()
        }
    }

    /* ---------- meal / snack ---------- */
    private fun clockMealKey(nowMs: Long): MealKey {
        val mins = ir.ckar.diabetesapp.domain.tehranMinutesOfDay(nowMs)
        return when {
            mins in 300 until 630 -> MealKey.BREAKFAST
            mins in 690 until 870 -> MealKey.LUNCH
            mins in 1080 until 1290 -> MealKey.DINNER
            else -> MealKey.SNACK
        }
    }
    fun startMeal(kind: MealKind? = null) {
        if (_state.value.destination == Destination.MEAL &&
            (quantities.isNotEmpty() || unknownFoodIds.isNotEmpty())
        ) {
            // Tab/widget tap must not silently throw away the draft.
            update { it.copy(noticeFa =
                "غذاهای انتخاب‌شده سر جایشان هستند؛ ادامه بده یا مقدارها را صفر کن.") }
            return
        }
        val resolved = kind ?: mealKindOf(
            ir.ckar.diabetesapp.domain.smartMealDefault(
                now(), logEntries(), clockMealKey(now()),
            )
        )
        mealKind = resolved
        /* test26: backing out to Home and tapping food again must not
           silently drop a fresh merged correction. */
        if (!mergedCorrectionFresh()) clearMergedCorrection()
        quantities.clear(); unknownFoodIds.clear(); foodQuery = ""; foodCategory = null
        foodShowCount = FOOD_PAGE_SIZE
        mealIllness = false; mealActivity = false; warningsAck = false
        mealManualTimeHhMm = null
        decisionEntryId = null
        update {
            it.copy(destination = Destination.MEAL, mealStep = MealStep.FOOD, noticeFa = null)
        }
        refreshAll()
    }
    fun selectMealKind(kind: MealKind) {
        if (mealKind == kind) return
        mealKind = kind
        refreshAll()
    }
    fun searchFood(query: String) {
        /* One mode at a time, always truthful on screen: typing a
         * search looks in ALL foods (chip back to «همه»), so a food
         * is never hidden by a category picked earlier. */
        if (query.isNotBlank()) foodCategory = null
        if (query != foodQuery) foodShowCount = FOOD_PAGE_SIZE
        foodQuery = query
        refreshAll()
    }
    fun selectCategory(category: String?) {
        foodCategory = category
        foodQuery = ""
        foodShowCount = FOOD_PAGE_SIZE
        refreshAll()
    }
    /** «نمایش بیشتر»: reveal the next page, until the end. */
    fun showMoreFoods() {
        foodShowCount = nextShowCount(foodShowCount, foodTotalCount)
        refreshAll()
    }
    fun changeQuantity(foodId: String, quantity: Double) {
        if (!quantity.isFinite() || quantity > 100) {
            update { it.copy(meal = it.meal.copy(errorFa =
                "مقدار این خوراکی غیرعادی زیاد شد؛ عدد را دوباره چک کن.")) }
            return
        }
        if (quantity <= 0) {
            quantities.remove(foodId)
            /* test47: unknown-carb identity stays on the food;
               re-adding it must not make it known-zero. */
        } else quantities[foodId] = quantity
        refreshAll()
    }
    fun mealContinue() {
        val sel = selectedFoods()
        if (sel.isEmpty()) return
        val totals = selectedEffectiveFoodUnits(sel)
        val flow = snackFlowState(
            totals.units, hasUnknownCarbs = hasUnknownSelection(),
            lastGlucose = lastMeasuredReading(logEntries(), now()),
            nowMs = now(), carbsG = totals.carbsG,
        )
        val need = when (flow) {
            is SnackFlowState.ZeroCarb ->
                GlucoseNeedUi.ZeroCarb(snackFlowMessageFa(flow))
            is SnackFlowState.CarbNeedsFresh ->
                GlucoseNeedUi.NeedsFresh(snackFlowMessageFa(flow))
            is SnackFlowState.CarbFresh ->
                GlucoseNeedUi.FreshReady(snackFlowMessageFa(flow))
        }
        update {
            it.copy(mealStep = MealStep.GLUCOSE_NEED, glucoseNeed = need,
                mealGlucoseErrorFa = null)
        }
    }
    fun wantFreshGlucose() {
        update {
            it.copy(glucoseNeed = GlucoseNeedUi.NeedsFresh(
                "قند تازه بگیر و عددش را بنویس.",
            ))
        }
    }
    fun submitMealGlucose(text: String, explanationFa: String = "") {
        mealExplanationFa = explanationFa.trim().take(500)
        val glucose = parseGlucose(text)
        if (glucose == null) {
            update {
                it.copy(mealGlucoseErrorFa = "عدد قند را درست بنویس؛ بین ۲۰ تا ۸۰۰.")
            }
            return
        }
        decideMeal(glucose, measuredAtMs = now(), contextOnly = false)
    }
    fun continueWithoutGlucose(explanationFa: String = "") {
        mealExplanationFa = explanationFa.trim().take(500)
        val sel = selectedFoods()
        val totals = selectedEffectiveFoodUnits(sel)
        val last = lastMeasuredReading(logEntries(), now())
        val flow = snackFlowState(
            totals.units, hasUnknownSelection(), last, now(), totals.carbsG,
        )
        when (flow) {
            is SnackFlowState.CarbFresh -> decideMeal(
                flow.lastGlucose.value, flow.lastGlucose.measuredAtMs,
                contextOnly = false,
            )
            is SnackFlowState.ZeroCarb -> {
                val lastG = flow.lastGlucose
                val ageMin = lastG?.let { (now() - it.measuredAtMs) / 60000.0 }
                when {
                    lastG == null -> {
                        // No reading at all: glucose=null is rejected by
                        // the server; ask for a reading instead of
                        // inventing one. Zero-carb food can wait a test.
                        update {
                            it.copy(mealGlucoseErrorFa =
                                "اول یک قند بگیر و عددش را بنویس؛ بدون قند این خوراکی ثبت نمی‌شود.")
                        }
                    }
                    lastG.value < settings.dose.hypoThreshold &&
                        (ageMin ?: 999.0) > 30 -> decideMeal(
                        /* C54-06: decision internally uses the
                           threshold stand-in (a stale low must not
                           trigger the hypo branch for zero-food),
                           but the payload records the REAL last
                           glucose + its measured time, contextOnly.
                           The server exempts this case. */
                        settings.dose.threshold, lastG.measuredAtMs,
                        contextOnly = true,
                        payloadGlucose = lastG.value,
                    )
                    // Fresh reading (<=30 min) is a real reading, not
                    // context: server only accepts contextOnly when stale.
                    (ageMin ?: 999.0) <= 30 -> decideMeal(
                        lastG.value, lastG.measuredAtMs, contextOnly = false,
                    )
                    else -> decideMeal(
                        lastG.value, lastG.measuredAtMs, contextOnly = true,
                    )
                }
            }
            is SnackFlowState.CarbNeedsFresh -> update {
                it.copy(mealGlucoseErrorFa = snackFlowMessageFa(flow))
            }
        }
    }

    private fun decideMeal(
        glucose: Double, measuredAtMs: Long?, contextOnly: Boolean,
        payloadGlucose: Double? = null,
    ) {
        lastMealDecisionInput = Triple(glucose, measuredAtMs, contextOnly)
        lastMealPayloadGlucose = payloadGlucose
        launchBusy {
            val wallNowMs = now()
            val nowMs = resolveManualTimeMs(mealManualTimeHhMm, wallNowMs) ?: wallNowMs
            /* test29: consuming a merged correction closes its
               pending row first, any path, and removes it from
               pendingInsulin below. */
            /* test47: merge only into the SAME reading; a fresh
               different glucose starts a new decision and the old
               correction row closes by identity on final confirm. */
            /* test49: revalidate the merged card by IDENTITY, not
               glucose equality alone: the row must still be open
               (not consumed/injected on another phone), and no
               other rapid may have landed after the decision. */
            val mergedLogs0 = logEntries()
            val mergedRow = mergedCorrectionEntryId?.let { mid ->
                mergedLogs0.firstOrNull { it.key == mid || it.id == mid }
            }
            val mergedRowClosed = mergedCorrectionEntryId != null &&
                (mergedRow == null || mergedRow.deletedAtMs != null ||
                    mergedRow.status != "pending" ||
                    mergedRow.pendingClosedBy(mergedLogs0) != null)
            val rapidAfterMergedDecision = mergedLogs0.any { e ->
                e.safetyRecord && e.deletedAtMs == null &&
                    e.kind == EntryKind.MEAL && e.status == "injected" &&
                    e.key != mergedCorrectionEntryId &&
                    ((e.actualUnits ?: e.finalUnits ?: 0.0) > 0) &&
                    e.rapidAtMs > mergedCorrectionAtMs &&
                    e.rapidAtMs <= wallNowMs
            }
            val mergedInvalidated = mergedCorrectionFresh() &&
                (mergedRowClosed || rapidAfterMergedDecision)
            val mergedAtStart = mergedCorrectionFresh() &&
                mergedCorrectionGlucose != null &&
                kotlin.math.abs(glucose - mergedCorrectionGlucose!!) < 0.5 &&
                !contextOnly
            // test34: the merged correction row is closed only on
            // real confirm (confirmPendingInternal), so Back/Ask/
            // Recheck never loses it. Its own pending row must not
            // feed the pending gate for this meal either.
            val mergedEntryIdAtStart = mergedCorrectionEntryId
            val sel = selectedFoods()
            val totals = selectedEffectiveFoodUnits(sel)
            val logs = logEntries()
            val rapids = logs.filter {
                it.kind == EntryKind.MEAL && it.status == "injected" &&
                    it.safetyRecord && it.deletedAtMs == null
            }.map {
                RapidDose(
                    it.actualUnits ?: it.finalUnits ?: 0.0, it.rapidAtMs)
            }.filter { it.atMs <= wallNowMs }
                .sortedByDescending { it.atMs }.take(10)
                .filter { it.units > 0 && it.units <= 50 }
            val recentZeroDoseCarbG = logs.filter {
                it.kind == EntryKind.MEAL && it.trusted &&
                    it.deletedAtMs == null &&
                    (it.status == "no_insulin" || it.status == "not_injected") &&
                    it.occurredAtMs > nowMs - 4 * 3600000L &&
                    it.occurredAtMs < nowMs
            }.sumOf { (it.foodUnits ?: 0.0) * 15.0 }
            val learning = computeLearning(logs, LearningOptions(
                settings = settings.learning, beforeMs = nowMs,
                insulinDurationHours =
                    settings.dose.snackRule.insulinDurationHours,
                correctionDivisor = settings.dose.correctionDivisor,
                coefficients = settings.dose.coefficients,
                hypoThreshold = settings.dose.hypoThreshold,
                currentFoodUnits = totals.units,
            ))
            val fp = summarizeFatProtein(
                sel.map { it.food.fatProteinInput(it.factor) },
                settings.dose.fatProtein,
            )
            val result = calculateDose(
                glucose = glucose, foodUnits = totals.units,
                meal = mealKeyOf(mealKind), s = settings.dose,
                ctx = ir.ckar.diabetesapp.domain.DoseContext(
                    hasUnknownCarbs = hasUnknownSelection(),
                    illness = mealIllness, activity = mealActivity,
                    highFatProtein = fp.high,
                    fatProteinHigh = fp.high,
                    glucoseContextOnly = contextOnly,
                    lastRapid = rapids.maxByOrNull { it.atMs },
                    recentRapids = rapids,
                    entryMs = nowMs,
                    learning = learningDoseInput(
                        learning, settings.learning,
                        settings.dose.correctionDivisor,
                        settings.dose.coefficients[mealKeyOf(mealKind)]
                            ?: settings.fixedCoefficient,
                    ),
                    pendingInsulin = entries.any {
                        val rowId = it.clientMutationId
                            ?: "local-${it.localId}"
                        it.kind == "meal" && it.status == "pending" &&
                            it.deletedAtIso == null &&
                            it.toLogEntry().trusted &&
                            it.occurredAtMs <= wallNowMs + 5 * 60000L &&
                            it.toLogEntry().pendingClosedBy(
                                entries.map { e -> e.toLogEntry() }) == null &&
                            rowId != decisionEntryId &&
                            rowId != lastMealDraftId &&
                            rowId != mergedEntryIdAtStart
                    },
                    pendingInsulinAtMs = pendingEntry()
                        ?.takeIf {
                            val rowId = it.clientMutationId
                                ?: "local-${it.localId}"
                            rowId != decisionEntryId &&
                                rowId != lastMealDraftId
                        }?.occurredAtMs,
                    wallNowMs = wallNowMs,
                    hypoInProgress = hypoStartedAtMs != null,
                    mergedCorrection = mergedAtStart,
                    mergedCorrectionDeductionUnits =
                        if (mergedAtStart) {
                            mergedCorrectionDeductionUnits
                        } else 0.0,
                    mergedCorrectionActiveInsulin =
                        if (mergedAtStart) {
                            mergedCorrectionActiveInsulin
                        } else null,
                    mergedCorrectionRawUnits =
                        if (mergedAtStart) mergedCorrectionRawUnits
                        else null,
                    mergedCorrectionEntryId =
                        if (mergedAtStart) mergedEntryIdAtStart else null,
                    mergedCorrectionDecidedAtMs =
                        if (mergedAtStart) mergedCorrectionAtMs else null,
                    mergedCorrectionInvalidated =
                        mergedAtStart && mergedInvalidated,
                    unverifiedRecentRapid = logs.any { e ->
                        e.unverifiedImport && e.deletedAtMs == null &&
                            e.kind == EntryKind.MEAL &&
                            e.status == "injected" &&
                            ((e.actualUnits ?: e.finalUnits ?: 0.0) > 0) &&
                            wallNowMs - e.rapidAtMs in
                                0..4 * 3600000L
                    },
                    /* test47: correction already injected for this
                       reading on any path blocks adding it again. */
                    correctionAlreadyGiven = logs.any { e ->
                            e.safetyRecord && e.deletedAtMs == null &&
                                e.key != mergedEntryIdAtStart &&
                                e.kind == EntryKind.MEAL &&
                                e.status == "injected" &&
                                e.isPostMealCorrection &&
                                wallNowMs - e.occurredAtMs in
                                    0..3 * 3600000L &&
                                e.glucose != null &&
                                kotlin.math.abs(e.glucose - glucose) < 0.5
                        },
                    trend = if (contextOnly) null else
                        ir.ckar.diabetesapp.domain.glucoseTrend(logs, glucose, wallNowMs),
                    nextMealUnlogged = ir.ckar.diabetesapp.domain
                        .nextMealUnlogged(logs, nowMs),
                    recentZeroDoseCarbG = recentZeroDoseCarbG,
                ),
            )
            val items = sel.map {
                mapOf<String, Any?>(
                    "name" to it.food.nameFa,
                    "description" to it.food.referenceLabelFa,
                    "foodId" to it.food.id,
                    "factor" to it.factor,
                    "foodUnits" to effectiveFoodUnits(it.food, it.factor),
                    "unknownCarbs" to (it.food.id in unknownFoodIds),
                    "unknownEaten" to if (it.food.id in unknownFoodIds) {
                        it.factor
                    } else null,
                    "unknownUnitFa" to if (it.food.id in unknownFoodIds) {
                        "مقدار خورده‌شده: ${faNum(it.factor, 1)}"
                    } else null,
                )
            }
            /* test26/C02: manual meal time + fresh glucose typed for
               that meal: stamp the reading at the meal time so the
               payload is never rejected and age is never negative. */
            val effectiveMeasuredAtMs = measuredAtMs?.let {
                mealGlucoseMeasuredAtMs(it, nowMs)
            }
            val payload = linkedMapOf<String, Any?>(
                "userNoteFa" to mealExplanationFa,
                "meal" to mealKeyOf(mealKind).wire,
                "label" to mealKeyOf(mealKind).fa,
                "glucose" to (payloadGlucose ?: glucose)
                    .takeIf { measuredAtMs != null },
                "glucoseMeasuredAtMs" to effectiveMeasuredAtMs,
                "glucoseContextOnly" to contextOnly,
                "glucoseAgeMinutes" to effectiveMeasuredAtMs?.let {
                    glucoseAgeMinutes(it, nowMs)
                },
                "foodUnits" to totals.units,
                "totalCarbsG" to totals.carbsG,
                "hasUnknownCarbs" to hasUnknownSelection(),
                "items" to items,
                "finalUnits" to result.suggestedUnits,
                "formulaUnits" to result.normalFinalUnits,
                "raw" to result.raw,
                "rawDose" to result.raw,
                "foodInsulin" to result.foodInsulin,
                "threshold" to settings.dose.threshold,
                "correctionDivisor" to settings.dose.correctionDivisor,
                "roundingStep" to settings.dose.roundingStep,
                "correctionCoefficient" to
                    (settings.dose.coefficients[mealKeyOf(mealKind)]
                        ?: settings.fixedCoefficient),
                "hypoThreshold" to settings.dose.hypoThreshold,
                "ketoneThreshold" to settings.dose.ketoneThreshold,
                "exactThresholdBehavior" to if (settings.dose.exactThresholdUp) "up" else "down",
                "snackRule" to linkedMapOf<String, Any?>(
                    "outcome" to when (result.outcome) {
                        DoseOutcome.ASK -> "ask"
                        DoseOutcome.RECHECK, DoseOutcome.HYPO -> "recheck"
                        DoseOutcome.NO_SEPARATE -> "no_separate"
                        DoseOutcome.NORMAL -> "normal"
                    },
                    "reasonFa" to result.reasonFa,
                    "activeInsulin" to result.activeInsulin,
                    "deductionUnits" to
                        (result.normalFinalUnits - result.suggestedUnits)
                            .coerceAtLeast(0.0),
                    "minutesSinceRapid" to result.minutesSinceRapid,
                    "lastRapidAtMs" to rapids.maxByOrNull { it.atMs }?.atMs,
                    "settings" to snackRuleSettingsMap(settings.dose.snackRule),
                    "learning" to learningPayloadMap(learning).toMutableMap().apply {
                        put("biasUnits", learningDoseInput(
                            learning, settings.learning,
                            settings.dose.correctionDivisor,
                            settings.dose.coefficients[mealKeyOf(mealKind)]
                                ?: settings.fixedCoefficient,
                        )?.biasUnits ?: 0.0)
                    },
                ),
                "snackContext" to mapOf(
                    "illness" to mealIllness, "activity" to mealActivity,
                ),
                "sickDay" to mealIllness,
                "warningsAcknowledged" to emptyList<String>(),
                "warningsFa" to result.warningsFa,
                "glucoseMeasuredAt" to effectiveMeasuredAtMs?.let { isoOf(it) },
                "coefficient" to (settings.dose.coefficients[mealKeyOf(mealKind)]
                    ?: settings.fixedCoefficient),
                "correction" to result.correction,
                "fatProtein" to mapOf(
                    "high" to fp.high, "level" to fp.level.wire,
                    "knownFatG" to fp.knownFatG,
                    "knownProteinG" to fp.knownProteinG,
                    "unknownCount" to fp.unknownCount,
                    "lateCheckMinutes" to fp.lateCheckMinutes,
                    "tipDoneCount" to 0,
                    "extraInsulinUnits" to result.fatProteinExtraUnits,
                    "settings" to fatProteinSettingsMap(settings.dose.fatProtein),
                ),
            )
            val merged = mergedAtStart
            payload["mergedCorrection"] = merged
            if (merged) {
                payload["mergedCorrectionEntryId"] =
                    mergedEntryIdAtStart
                payload["mergedCorrectionGlucose"] =
                    mergedCorrectionGlucose
                payload["mergedCorrectionDeductionUnits"] =
                    mergedCorrectionDeductionUnits
                payload["mergedCorrectionActiveInsulin"] =
                    mergedCorrectionActiveInsulin
                payload["mergedCorrectionRawUnits"] =
                    mergedCorrectionRawUnits
            }
            val overlapDeductionUnits =
                (result.normalFinalUnits - result.suggestedUnits)
                    .coerceAtLeast(0.0)
            if (overlapDeductionUnits > 0.0 &&
                result.activeInsulin != null) {
                payload["duplicateReason"] =
                    "برنامه هم‌پوشانی انسولین را خودش حساب کرد: " +
                        "انسولین فعال تقریبی ${faNum(result.activeInsulin, 1)} واحد، " +
                        "${faNum(overlapDeductionUnits)} واحد از دوز غذا کم شد."
            }
            if (result.suggestedUnits <= 0.0 && sel.isNotEmpty()) {
                payload["note"] = "غذا ثبت شد؛ دوز صفر شد و انسولین لازم نبود. " +
                    result.reasonFa
                payload["zeroDoseReasonFa"] = result.reasonFa
            }
            val motherRole = familyRoleExplicit &&
                familyDeviceRole == FamilyDeviceRole.MOTHER
            val detailFa = when {
                motherRole && result.safetyLevel ==
                    DoseSafetyLevel.HARD ->
                    doseHardBlockMotherFa(result.safetyReasons)
                motherRole && result.outcome == DoseOutcome.NORMAL &&
                    result.suggestedUnits > 0 ->
                    "غذا و قند حساب شد" +
                        (if (result.correction > 0) {
                            "؛ اصلاحی قند هم داخل همین عدد است"
                        } else "") +
                        (if (result.activeInsulin != null &&
                            result.activeInsulin > 0) {
                            "؛ اثر انسولین قبلی هم حساب شده"
                        } else "") +
                        ". بعد از غذا فقط همین ${faNum(result.suggestedUnits)} واحد را بزن؛ اصلاحی جدا نزن."
                motherRole && result.outcome == DoseOutcome.HYPO ->
                    "قند پایینه؛ انسولین نزن. اول نصف لیوان آبمیوه " +
                        "معمولی بده، ۱۵ دقیقه بعد دوباره قند رو بگیر. " +
                        "اگه هنوز زیر ۷۰ بود، دوباره آبمیوه بده. بعد " +
                        "از بالا اومدن قند، غذا رو دوباره حساب کن."
                motherRole && result.suggestedUnits <= 0.0 &&
                    result.outcome != DoseOutcome.ASK &&
                    overlapDeductionUnits > 0.0 ->
                    "الان انسولین نزن؛ انسولین قبلی هنوز اثر دارد و " +
                        "برای این غذا کافی است. قند را دو ساعت بعد غذا " +
                        "یا قبل از وعده بعد، هرکدام زودتر است، دوباره بگیر."
                motherRole && result.suggestedUnits <= 0.0 &&
                    result.outcome != DoseOutcome.ASK ->
                    "غذا حساب شد؛ الان انسولین جدا نمی‌خواهد. قند را " +
                        "دو ساعت بعد غذا یا قبل از وعده بعد، هرکدام " +
                        "زودتر است، دوباره بگیر."
                motherRole -> stripMotherJargon(result.reasonFa)
                else -> stripMotherJargon(result.reasonFa) + " " +
                    doseCalculationDetailFa(
                        result = result,
                        carbsG = totals.carbsG,
                        foodUnits = totals.units,
                        glucose = glucose,
                        roundingStep = settings.dose.roundingStep,
                        mergedCorrection = merged,
                    )
            }
            /* test67: unusual amount of ANY food/snack needs the
               same input recheck as a high dose. */
            val unusualWarnings = unusualFoodAmountsFa(
                sel, mother = motherRole)
            val uiWarnings = (if (motherRole &&
                result.safetyLevel == DoseSafetyLevel.HIGH
            ) {
                result.warningsFa.map { w ->
                    if (w.contains("محدوده معمول")) {
                        doseHighWarningFa(
                            glucose, totals.units,
                            result.normalFinalUnits,
                            result.safetyReasons, mother = true)
                    } else if (w.contains("کتون")) {
                        "قند خیلی بالاست؛ همین حالا کتون رو چک کن. اگه علامت داره یا کتون مثبت شد، با تیم درمان تماس بگیر."
                    } else stripMotherJargon(w)
                }
            } else result.warningsFa) + unusualWarnings
            // merged state clears on confirm, not on decision.
            /* test51: hidden suggestions (doctor-done / not-now,
               inside 21 days, no meaningful new pattern) are not
               shown again. The structured card carries the simple
               ratio + fixed sentence; learningNoteFa keeps only
               the test34 dose-level note. */
            val rebasedFeedbacks = rebaseSuggestionFeedbacks(
                learning.suggestions, suggestionFeedbacks,
            )
            if (rebasedFeedbacks != suggestionFeedbacks) {
                suggestionFeedbacks = rebasedFeedbacks
                val raw = encodeSuggestionFeedbacks(suggestionFeedbacks)
                prefs.putBlobSync(SUGGESTION_FEEDBACK_KEY, raw)
                scope.launch {
                    prefs.putBlob(SUGGESTION_FEEDBACK_KEY, raw)
                }
            }
            val shownSuggestion = pickLearningSuggestionForMeal(
                visibleSuggestions(
                    learning.suggestions, suggestionFeedbacks, now(),
                ),
                mealKeyOf(mealKind).wire,
            )
            lastLearningSuggestion = shownSuggestion
            val learningSuggestionUi = shownSuggestion?.let { sug ->
                LearningSuggestionUi(
                    id = sug.id,
                    textFa = simplifyMotherSuggestion(sug),
                    evidenceFa = simpleSuggestionEvidenceFa(sug),
                )
            }
            val learningNoteFa = result.learningSuggestion?.let { sug ->
                "پیشنهاد یادگیری (اعمال نشده): ${faNum(sug.units)} " +
                    "واحد؛ اختلاف با دوز فعلی " +
                    "${faNum(sug.units - result.suggestedUnits, 1)} " +
                    "واحد است. ${sug.reasonFa}"
            }
            val cleanSummaryFa = when {
                motherRole && result.safetyLevel ==
                    DoseSafetyLevel.HARD ->
                    doseHardBlockMotherFa(result.safetyReasons)
                motherRole && result.outcome == DoseOutcome.NORMAL &&
                    result.suggestedUnits > 0 ->
                    "بعد از غذا فقط ${faNum(result.suggestedUnits)} واحد بزن."
                motherRole && result.outcome == DoseOutcome.HYPO ->
                    "قند پایینه؛ اول آبمیوه بده و ۱۵ دقیقه بعد دوباره قند رو بگیر."
                motherRole -> stripMotherJargon(result.reasonFa)
                else -> stripMotherJargon(result.reasonFa)
            }
            val effectiveDuplicateWarning =
                result.duplicateWarning && result.suggestedUnits > 0.0 &&
                    overlapDeductionUnits <= 0.0
            val decisionUi = when (result.outcome) {
                DoseOutcome.NORMAL -> if (result.suggestedUnits > 0) {
                    DoseDecisionUi.Inject(
                        faNum(result.suggestedUnits), detailFa,
                        uiWarnings, effectiveDuplicateWarning,
                        summaryFa = cleanSummaryFa,
                        learningNoteFa = if (motherRole) null
                            else learningNoteFa,
                        learningSuggestion = learningSuggestionUi,
                        requiresInputRecheck = result.safetyLevel ==
                            DoseSafetyLevel.HIGH ||
                            unusualWarnings.isNotEmpty(),
                    )
                } else {
                    DoseDecisionUi.NoInject(
                        detailFa, uiWarnings,
                        effectiveDuplicateWarning,
                        summaryFa = cleanSummaryFa,
                        learningNoteFa = if (motherRole) null
                            else learningNoteFa,
                        learningSuggestion = learningSuggestionUi,
                    )
                }
                DoseOutcome.NO_SEPARATE ->
                    DoseDecisionUi.NoInject(
                        detailFa, uiWarnings,
                        effectiveDuplicateWarning,
                        summaryFa = cleanSummaryFa,
                        learningNoteFa = if (motherRole) null
                            else learningNoteFa,
                        learningSuggestion = learningSuggestionUi,
                    )
                DoseOutcome.HYPO, DoseOutcome.RECHECK ->
                    DoseDecisionUi.RecheckGlucose(detailFa,
                        summaryFa = cleanSummaryFa,
                        titleFa = if (result.outcome ==
                            DoseOutcome.HYPO) {
                            if (motherRole) "قند پایینه — اول آبمیوه بده"
                            else "قند پایین است — اول درمان کن، انسولین نزن"
                        } else null)
                DoseOutcome.ASK -> DoseDecisionUi.Ask(
                    detailFa,
                    settings.askContactName.ifBlank { "مدیر" },
                    summaryFa = cleanSummaryFa,
                    titleFa = when {
                        result.safetyLevel != DoseSafetyLevel.HARD ->
                            if (motherRole) "الان انسولین نزن"
                            else "الان دوز خودکار نزن؛ قدم بعدی این است"
                        DoseSafetyReason.GLUCOSE in result.safetyReasons ->
                            if (motherRole) "قند خیلی بالاست — دوز برنامه رو نزن"
                            else "قند بحرانی — دوز خودکار مسدود است"
                        motherRole -> "برنامه دوز نمی‌ده"
                        else -> "دوز خودکار مسدود است"
                    },
                    critical = result.safetyLevel ==
                        DoseSafetyLevel.HARD,
                )
            }
            // Persist the meal as pending only when insulin is to be
            // injected; no-insulin is saved on its own button. ASK /
            // RECHECK save no meal (no dose instruction was given).
            warningsAck = false
            decisionWarnings = uiWarnings
            if (decisionUi is DoseDecisionUi.Inject) {
                pendingPayload = payload
                pendingMealAtMs = nowMs
                savePendingDraft(payload, nowMs, reuseLastMealDraft = true)
            } else if (decisionUi is DoseDecisionUi.NoInject) {
                deletePendingDraft()
                pendingPayload = payload
                pendingMealAtMs = nowMs
            } else {
                deletePendingDraft()
                pendingPayload = null
            }
            update {
                it.copy(mealStep = MealStep.RESULT, decision = decisionUi,
                    destination = Destination.MEAL)
            }
            refreshAll()
            update { it.copy(mealStep = MealStep.RESULT, decision = decisionUi) }
        }
    }
    private var pendingPayload: Map<String, Any?>? = null
    private var mealExplanationFa: String = ""
    private var pendingMealAtMs: Long = 0

    /* ---------- pending confirm: زدم / نزدم ---------- */
    fun injected(actualText: String = "", duplicateReason: String = "") =
        confirmPending(true, actualText, duplicateReason)
    fun notInjected() = confirmPending(injected = false)

    /**
     * «غذا می‌خواهد بخورد» on a correction card: close the separate
     * correction (never inject it on its own) and open food choice;
     * decideMeal then rounds food+correction once together. Any
     * ketone warning on the card is kept as home advice, not lost.
     */
    /**
     * test29: close the pending correction row behind a merged
     * correction (not_injected + mergedIntoNextMeal). Runs on EVERY
     * consumption path — the explicit «غذا می‌خواهد بخورد» button
     * and return-home → food, where the row used to stay pending,
     * feed pendingInsulin, and risk a second injection.
     */
    private suspend fun closeMergedCorrectionRows() {
        val glucose = mergedCorrectionGlucose ?: return
        val candidates = entries.filter { e ->
            e.kind == "meal" && e.status == "pending" &&
                e.deletedAtIso == null &&
                /* test47: identity only — never glucose-value guess. */
                mergedCorrectionEntryId != null &&
                (e.clientMutationId ?: "local-${e.localId}") ==
                    mergedCorrectionEntryId
        }
        for (target in candidates) {
            val payload = LinkedHashMap(target.payload)
            payload["actualUnits"] = null
            payload["dosePurpose"] = null
            payload["mergedIntoNextMeal"] = true
            payload["note"] =
                "اصلاحی جدا تزریق نشد؛ با غذای بعدی یکجا حساب شد."
            payload.remove("unconfirmedDraft")
            payload.remove("pendingRemindAtMs")
            payload.remove("deferredPending")
            payload.remove("decidedAtMs")
            val updated = target.copy(
                status = "not_injected", payload = payload,
            )
            if (target.serverId == null &&
                target.syncState == "LOCAL_ONLY" &&
                target.payload["unconfirmedDraft"] == true) {
                /* test44: merging a local draft into food must not
                   create a diary record before final confirm. */
                target.clientMutationId?.let {
                    store.deleteLocalEntry(it)
                }
                entries = entries.filter {
                    it.localId != target.localId
                }
            } else if (target.serverId == null &&
                target.syncState == "LOCAL_ONLY") {
                saveEntryAndQueue(updated)
            } else {
                saveEntryAndQueue(
                    updated, action = "updateEntry",
                    args = updateEntryArgs(updated),
                )
            }
        }
        // An unsaved correction payload (warnings not yet acked)
        // must not survive consumption and be saved later.
        if (pendingPayload?.get("dosePurpose") != null) {
            pendingPayload = null
        }
        val closedIds = candidates.map {
            it.clientMutationId ?: "local-${it.localId}"
        }.toSet()
        if (decisionEntryId in closedIds) decisionEntryId = null
        if (pendingMealEntryId in closedIds) pendingMealEntryId = null
    }

    fun mergeCorrectionWithFood() {
        launchBusy {
            val glucose = mergedCorrectionGlucose ?: run {
                update { it.copy(destination = Destination.HOME) }
                refreshAll(); return@launchBusy
            }
            if (mergedCorrectionEntryId == null) {
                mergedCorrectionEntryId =
                    decisionEntryId ?: pendingMealEntryId
            }
            /* test47: row closes on final confirm, not here. */
            if (decisionWarnings.isNotEmpty()) {
                setGlucoseAdvice(
                    decisionWarnings.joinToString(" "),
                    summaryFa = "کتون را تست کن. نوار داری؟".takeIf {
                        decisionWarnings.any {
                            it.contains("کتون") && it.contains("تست")
                        }
                    },
                    ketoneStripPrompt = decisionWarnings.any {
                        it.contains("کتون") && it.contains("تست")
                    },
                )
            }
            decisionEntryId = null; pendingMealEntryId = null
            pendingPayload = null
            decisionWarnings = emptyList(); warningsAck = false
            mealKind = mealKindOf(
                ir.ckar.diabetesapp.domain.smartMealDefault(
                    now(), logEntries(), clockMealKey(now()),
                ),
            )
            quantities.clear(); unknownFoodIds.clear()
            foodQuery = ""; foodCategory = null
            foodShowCount = FOOD_PAGE_SIZE
            mealIllness = false; mealActivity = false
            mealManualTimeHhMm = null
            /* test49: expiry runs from the correction decision,
               never renewed by tapping «با غذا». */
            mergedCorrectionGlucose = glucose
            update {
                it.copy(
                    destination = Destination.MEAL,
                    mealStep = MealStep.FOOD,
                    noticeFa = "اصلاحی را جدا نزن؛ غذا را انتخاب کن، با هم حساب می‌شود.",
                )
            }
            refreshAll()
            update {
                it.copy(
                    destination = Destination.MEAL,
                    mealStep = MealStep.FOOD,
                    noticeFa = "اصلاحی را جدا نزن؛ غذا را انتخاب کن، با هم حساب می‌شود.",
                )
            }
        }
    }
    /** test26/C02 invariant on every save path that can move a meal
     *  to a manual time: measured-at never after occurred-at, age
     *  never negative. */
    private fun clampPayloadGlucoseTime(
        payload: LinkedHashMap<String, Any?>, atMs: Long,
    ) {
        val measured = payload.num("glucoseMeasuredAtMs")
            ?.toLong() ?: return
        val clamped = mealGlucoseMeasuredAtMs(measured, atMs)
        payload["glucoseMeasuredAtMs"] = clamped
        payload["glucoseMeasuredAt"] = isoOf(clamped)
        payload["glucoseAgeMinutes"] = glucoseAgeMinutes(clamped, atMs)
    }
    private fun confirmPending(
        injected: Boolean, actualText: String = "",
        duplicateReason: String = "",
    ) {
        launchBusy {
            confirmPendingInternal(injected, actualText, duplicateReason)
        }
    }
    private suspend fun confirmPendingInternal(
        injected: Boolean, actualText: String = "",
        duplicateReason: String = "",
        entryId: String? = null,
    ) {
            val existing = entries.firstOrNull {
                (it.clientMutationId ?: "local-${it.localId}") ==
                    (entryId ?: decisionEntryId ?: pendingMealEntryId)
            } ?: if (entryId != null) null else pendingEntry()
            /* test47: a stale screen/notification must never confirm
               a row that is no longer open. */
            /* test49: a local draft is no exemption — if another
               phone already injected/merged this correction, this
               stale card must not confirm a second dose. */
            if (existing != null &&
                (existing.deletedAtIso != null ||
                    existing.toLogEntry().pendingClosedBy(
                        entries.map { it.toLogEntry() }) != null ||
                    (existing.payload["unconfirmedDraft"] != true &&
                        existing.status != "pending"))
            ) {
                update { it.copy(noticeFa =
                    "این ثبت قبلاً بسته شده؛ دوباره تأیید نمی‌شود.") }
                refreshAll(); return
            }
            /* test47: unread warnings block every confirm path. */
            val rowWarnings = visiblePendingWarnings(
                if (existing != null) {
                    payloadWarningsFa(existing.payload["warningsFa"])
                } else decisionWarnings,
                duplicateWarning = existing?.let {
                    pendingDuplicateWarning(
                        it.toLogEntry(), logEntries(),
                        settings.dose.duplicateHours)
                } ?: false,
            )
            val rowAcked = payloadWarningsFa(
                existing?.payload?.get("warningsAcknowledged"))
            if (rowWarnings.isNotEmpty() && !warningsAck &&
                !rowAcked.containsAll(rowWarnings)
            ) {
                update { it.copy(noticeFa =
                    "اول هشدارها را بخوان و تیک تأیید را بزن.") }
                refreshAll(); return
            }
            val isDraft = existing?.payload
                ?.get("unconfirmedDraft") == true &&
                existing.serverId == null
            val isNewEntry = (existing == null &&
                pendingPayload != null) || isDraft
            val target = existing ?: pendingPayload?.let { payload ->
                newStoredEntry(
                    "meal", "pending", pendingMealAtMs,
                    LinkedHashMap(payload).apply {
                        put("warningsAcknowledged",
                            if (warningsAck) decisionWarnings
                            else emptyList<String>())
                        put("warningsFa", decisionWarnings)
                    },
                    idGen(),
                )
            }
            if (target == null) {
                /* Explicit زدم/نزدم dismisses the correction card:
                   a merged correction must not leak into the next
                   snack just because no pending row existed. */
                clearMergedCorrection()
                mealManualTimeHhMm = null
                update { it.copy(destination = Destination.HOME, mealStep = MealStep.FOOD) }
                refreshAll(); return
            }
            val log = target.toLogEntry()
            lastMealDraftId = null
            val payload = LinkedHashMap(target.payload)
            payload.remove("unconfirmedDraft")
            payload.remove("pendingRemindAtMs")
            payload.remove("deferredPending")
            payload.remove("decidedAtMs")
            if (injected) {
                val proposed = log.finalUnits ?: 0.0
                val actual = if (actualText.isBlank()) proposed else
                    parseDecimalInput(normalizeDigits(actualText))
                        ?.takeIf { it > 0 && it <= 30 }
                if (actual == null) {
                    update { it.copy(noticeFa =
                        "عدد واقعی انسولین درست نیست؛ بین ۱ تا ۳۰ واحد بنویس یا خالی بگذار.") }
                    return
                }
                val step = settings.dose.roundingStep
                if (step > 0 && kotlin.math.abs(actual / step -
                        kotlin.math.round(actual / step)) > 1e-6
                ) {
                    update { it.copy(noticeFa =
                        "عدد واقعی با گام قلم (${faNum(step, 1)} واحد) نمی‌خواند؛ عدد درست را بنویس.") }
                    return
                }
                val differs = kotlin.math.abs(actual - proposed) > 1e-9
                if (differs && duplicateReason.trim().length < 2) {
                    update { it.copy(noticeFa =
                        "عدد واقعی با پیشنهاد فرق دارد؛ دلیلش را در کادر دلیل بنویس.") }
                    return
                }
                /* test42: re-check the server duplicate window at
                   CONFIRM time, not only at decision time. The
                   manual stamp may have moved, or another phone may
                   have logged a rapid since the card was shown;
                   without a reason the server would refuse and park
                   the record. The official two-hour correction and
                   the standalone correction already carry their
                   written reason in the payload, so they pass here
                   without being asked again. */
                val confirmAtMs = resolveManualTimeMs(
                    mealManualTimeHhMm, now(),
                ) ?: target.occurredAtMs
                val windowMs = (settings.dose.duplicateHours * 3600000)
                    .toLong()
                val effectiveReason = duplicateReason.trim().ifBlank {
                    (payload["duplicateReason"] as? String)?.trim()
                        ?: ""
                }
                if (windowMs > 0 && effectiveReason.length < 2) {
                    val targetKey = target.clientMutationId
                        ?: "local-${target.localId}"
                    val clash = logEntries().any { e ->
                        /* test71: safetyRecord, not trusted — a
                           queueFailed injected dose really happened;
                           and a planned pending main meal 90+ min
                           after a different meal is the routine next
                           meal (server accepts its proposed-dose
                           confirm without a typed reason). */
                        e.safetyRecord && e.deletedAtMs == null &&
                            e.key != targetKey &&
                            e.kind == EntryKind.MEAL &&
                            e.status == "injected" &&
                            ((e.actualUnits ?: e.finalUnits ?: 0.0) > 0) &&
                            kotlin.math.abs(
                                confirmAtMs - e.occurredAtMs,
                            ) < windowMs &&
                            !(target.status == "pending" &&
                                target.payload["unconfirmedDraft"] != true &&
                                !log.isPostMealCorrection &&
                                log.meal != null &&
                                log.meal != MealKey.SNACK &&
                                e.meal != null && e.meal != log.meal &&
                                target.occurredAtMs - e.occurredAtMs >=
                                    90L * 60000L)
                    }
                    if (clash) {
                        update { it.copy(noticeFa =
                            "از تزریق سریع قبلی هنوز زیاد نگذشته. " +
                                "اگر مطمئنی همین یک تزریق است، " +
                                "دلیلش را در کادر دلیل بنویس؛ " +
                                "مثلاً: اصلاحی با میان‌وعده یکجا شد.") }
                        return
                    }
                }
                // finalUnits stays the formula proposal; actualUnits is
                // what was really injected, with its reason.
                payload["actualUnits"] = actual
                payload["finalUnits"] = proposed
                /* test47: meal/decision time and real injection
                   confirm time stay separate. */
                payload["decisionAtMs"] = target.occurredAtMs
                payload["actualInjectedAtMs"] = now()
                if (differs) payload["actualReason"] = duplicateReason.trim()
                if (duplicateReason.trim().length >= 2) {
                    payload["duplicateReason"] = duplicateReason.trim()
                }
                val existingAck = payload["warningsAcknowledged"]
                val shownWarnings = decisionWarnings.ifEmpty {
                    payloadWarningsFa(payload["warningsFa"])
                }
                payload["warningsAcknowledged"] = when {
                    warningsAck && shownWarnings.isNotEmpty() ->
                        shownWarnings
                    existingAck is List<*> -> existingAck
                    else -> emptyList<String>()
                }
            } else {
                payload["actualUnits"] = null
            }
            val resolvedManualMs = resolveManualTimeMs(mealManualTimeHhMm, now())
            val updatedAtMs = resolvedManualMs ?: target.occurredAtMs
            if (resolvedManualMs != null) payload["manualTime"] = true
            clampPayloadGlucoseTime(payload, updatedAtMs)
            val updated = target.copy(
                occurredAtMs = updatedAtMs,
                occurredAtIso = isoOf(updatedAtMs),
                status = if (injected) "injected" else "not_injected",
                payload = payload,
            )
            // If the pending write is still only queued, the confirm
            // action is queued after it (same order); server R1 rules
            // apply. Local state updates immediately either way.
            if (isNewEntry) {
                saveEntryAndQueue(updated)
            } else {
                saveEntryAndQueue(
                    updated, action = "updateEntry",
                    args = updateEntryArgs(updated),
                )
            }
            pendingPayload = null
            decisionEntryId = null; pendingMealEntryId = null
            // test34: merged correction closes now, on real confirm.
            // Persisted link survives process death / expiry.
            if (!mergedCorrectionFresh() &&
                payload["mergedCorrection"] == true) {
                mergedCorrectionGlucose =
                    payload.num("mergedCorrectionGlucose")
                mergedCorrectionEntryId =
                    payload["mergedCorrectionEntryId"] as? String
                mergedCorrectionDeductionUnits =
                    payload.num("mergedCorrectionDeductionUnits")
                        ?: 0.0
                mergedCorrectionActiveInsulin =
                    payload.num("mergedCorrectionActiveInsulin")
                mergedCorrectionAtMs = now()
            }
            /* test47: merged correction closes only when the meal
               dose was actually injected (exact identity inside). */
            if (injected && mergedCorrectionFresh()) {
                closeMergedCorrectionRows()
            }
            clearMergedCorrection()
            mealManualTimeHhMm = null
            quantities.clear()
            update { it.copy(destination = Destination.HOME, mealStep = MealStep.FOOD) }
            refreshAll()
    }
    fun saveNoInsulin() {
        launchBusy {
            if (pendingPayload == null && decisionEntryId != null) {
                // A pending row already exists (older flow): convert it
                // instead of silently doing nothing.
                val target = entries.firstOrNull {
                    (it.clientMutationId ?: "local-${it.localId}") == decisionEntryId
                }
                if (target != null) {
                    val p2 = LinkedHashMap(target.payload)
                    p2["finalUnits"] = 0.0; p2["actualUnits"] = null
                    if (p2["note"] == null) {
                        p2["note"] = "غذا ثبت شد؛ دوز صفر شد و انسولین لازم نبود."
                        p2["zeroDoseReasonFa"] = p2["note"]
                    }
                    saveEntryAndQueue(target.copy(status = "no_insulin", payload = p2),
                        action = "updateEntry",
                        args = updateEntryArgs(target.copy(status = "no_insulin", payload = p2)))
                    decisionEntryId = null
                    if (mergedCorrectionFresh() &&
                        p2["mergedCorrection"] == true) {
                        closeMergedCorrectionRows()
                    }
                    clearMergedCorrection()
                    mealManualTimeHhMm = null
                    quantities.clear(); unknownFoodIds.clear()
                    update { it.copy(destination = Destination.HOME,
                        mealStep = MealStep.FOOD,
                        noticeFa = "خوراکی بدون انسولین ثبت شد.") }
                    refreshAll(); return@launchBusy
                }
            }
            val payload = LinkedHashMap(pendingPayload ?: run {
                update { it.copy(noticeFa = "ثبت آماده‌ای نیست؛ خوراکی را دوباره انتخاب کن.") }
                return@launchBusy
            })
            if (decisionWarnings.isNotEmpty() && !warningsAck) {
                update { it.copy(noticeFa = "اول تیک تأیید را بزن.") }
                return@launchBusy
            }
            val items = payload["items"] as? List<*>
            if (items.isNullOrEmpty()) {
                // Empty food is ignored: no entry at all.
                pendingPayload = null
                update { it.copy(destination = Destination.HOME,
                    mealStep = MealStep.FOOD) }
                refreshAll(); return@launchBusy
            }
            payload["warningsAcknowledged"] =
                if (warningsAck) decisionWarnings else emptyList<String>()
            payload["warningsFa"] = decisionWarnings
            payload["finalUnits"] = 0.0
            payload["actualUnits"] = null
            val resolvedManualMs = resolveManualTimeMs(mealManualTimeHhMm, now())
            val saveAtMs = resolvedManualMs ?: pendingMealAtMs
            if (resolvedManualMs != null) payload["manualTime"] = true
            clampPayloadGlucoseTime(payload, saveAtMs)
            saveEntryAndQueue(newStoredEntry(
                "meal", "no_insulin", saveAtMs, payload, idGen(),
            ))
            pendingPayload = null
            /* test49: no-insulin food that did not carry the
               correction must not close the open correction. */
            if (mergedCorrectionFresh() &&
                payload["mergedCorrection"] == true) {
                closeMergedCorrectionRows()
            }
            clearMergedCorrection()
            mealManualTimeHhMm = null
            quantities.clear(); unknownFoodIds.clear()
            update { it.copy(destination = Destination.HOME,
                mealStep = MealStep.FOOD,
                noticeFa = "خوراکی بدون انسولین ثبت شد.") }
            refreshAll()
        }
    }
    fun askDone() {
        quantities.clear(); unknownFoodIds.clear()
        pendingPayload = null
        launchBusy { deletePendingDraft(allowSoleDraft = true) }
        clearMergedCorrection()
        mealManualTimeHhMm = null
        decisionWarnings = emptyList(); warningsAck = false
        update { it.copy(destination = Destination.HOME, mealStep = MealStep.FOOD, noticeFa = null) }
        refreshAll()
    }
    /** Unknown-carb main meal: record glucose + food as a note with
     *  NO insulin instruction, so the meal is not lost while the
     *  manager/team decides the dose. */
    fun askSaveNoInsulin() {
        launchBusy {
            val sel = selectedFoods()
            val last = lastMeasuredReading(logEntries(), now())
            val foodFa = sel.joinToString("، ") {
                "${it.food.nameFa} × ${faNum(it.factor, 1)}"
            }
            val lastFa = last?.let {
                " آخرین قند ثبت‌شده ${faNum(it.value)} ساعت ${tehranTimeFa(it.measuredAtMs)} بود و قند تازه‌ای ثبت نشد."
            } ?: " قند تازه‌ای ثبت نشد."
            val noteAtMs = resolveManualTimeMs(mealManualTimeHhMm, now())
                ?: now()
            /* test47: a fresh glucose the user just typed is a real
               reading and is saved as itself, never discarded. */
            val typed = lastMealDecisionInput
            var savedFreshGlucose = false
            if (typed != null && typed.third == false &&
                typed.second != null &&
                now() - typed.second!! in 0..30 * 60000L &&
                logEntries().none {
                    it.glucose == typed.first &&
                        kotlin.math.abs(it.occurredAtMs - typed.second!!) <
                            60000L
                }
            ) {
                savedFreshGlucose = true
                saveEntryAndQueue(newStoredEntry(
                    "glucose", "done", typed.second!!,
                    mapOf(
                        "glucose" to typed.first,
                        "label" to glucoseLabel(typed.second!!),
                        "symptoms" to emptyList<String>(),
                        "sickDay" to false,
                    ), idGen(),
                ))
            }
            saveEntryAndQueue(newStoredEntry(
                "note", "done", noteAtMs,
                mapOf(
                    "label" to glucoseLabel(noteAtMs),
                    /* test74 (S73-07): the note names the real
                       reason; unknown carbs only when unknown. */
                    "note" to (if (unknownFoodIds.isNotEmpty()) {
                        "وعده با کربوهیدرات نامشخص، بدون دستور انسولین ثبت شد: $foodFa. مقدار کربوهیدرات روی برچسب را وارد کن یا خوراکی مشخص انتخاب کن؛ حدس نزن. قند را دو ساعت بعد دوباره بگیر."
                    } else {
                        "خوراکی بدون دستور انسولین ثبت شد: $foodFa. دلیل توقف در کارت نوشته شده؛ همان قدم بعدی را انجام بده و قند را دو ساعت بعد دوباره بگیر."
                    }) + if (savedFreshGlucose) {
                        " قند تازه همین حالا ثبت شد."
                    } else lastFa,
                    "unknownCarbsMeal" to unknownFoodIds.isNotEmpty(),
                ), idGen(),
            ))
            quantities.clear(); unknownFoodIds.clear()
            pendingPayload = null; decisionEntryId = null
            clearMergedCorrection()
            mealManualTimeHhMm = null
            decisionWarnings = emptyList(); warningsAck = false
            update { it.copy(destination = Destination.HOME,
                mealStep = MealStep.FOOD,
                noticeFa = if (savedFreshGlucose) {
                    "خوراکی بدون انسولین و قند تازه ثبت شد. اگر کربوهیدراتش مشخص است، غذا را دوباره انتخاب کن تا برنامه دوز را حساب کند؛ اگر نامشخص است، مقدار روی برچسب را وارد کن."
                } else {
                    "خوراکی بدون انسولین ثبت شد؛ قند تازه ثبت نشد. اول قند تازه بگیر، بعد غذا را دوباره انتخاب کن تا برنامه دوز را حساب کند."
                }) }
            refreshAll()
        }
    }

    /* ---------- hypo ---------- */
    fun hypoGlucose(
        text: String, fromNotification: Boolean = false,
    ): Boolean {
        val glucose = parseGlucose(text)
        if (glucose == null) {
            update {
                it.copy(hypo = it.hypo.copy(
                    errorFa = "عدد قند را درست بنویس؛ بین ۲۰ تا ۸۰۰.",
                ))
            }
            return false
        }
        launchBusy { hypoGlucoseInternal(glucose, fromNotification) }
        return true
    }
    private suspend fun hypoGlucoseInternal(
        glucose: Double, fromNotification: Boolean,
    ) {
            val nowMs = now()
            if (hypoStartedAtMs == null &&
                glucose >= settings.dose.hypoThreshold
            ) {
                // Not a hypo, but the reading itself is real: save it
                // as a glucose entry so log/report/last-glucose see it.
                saveEntryAndQueue(newStoredEntry(
                    "glucose", "done", nowMs,
                    mapOf("glucose" to glucose, "label" to glucoseLabel(nowMs)),
                    idGen(),
                ))
                setGlucoseAdvice(
                    "قند ${faNum(glucose)} پایین نیست؛ درمان افت لازم نیست. در دفتر ثبت شد.")
                update { it.copy(destination = Destination.HOME) }
                refreshAll()
                return
            }
            if (hypoStartedAtMs == null) {
                hypoStartedAtMs = nowMs
                hypoReadings = listOf(glucose to nowMs)
                hypoTreated = false; hypoRetestDueMs = null
            } else {
                hypoReadings = hypoReadings + (glucose to nowMs)
            }
            if (glucose >= settings.dose.hypoThreshold && hypoTreated) {
                saveEntryAndQueue(newStoredEntry(
                    "hypo", "done", hypoStartedAtMs ?: nowMs,
                    mapOf(
                        "readings" to hypoReadings.map {
                            mapOf("glucose" to it.first, "atMs" to it.second, "at" to isoOf(it.second))
                        },
                        "finalGlucose" to glucose,
                        "glucose" to glucose,
                    ), idGen(),
                ))
                /* test47: recovered session closes durably; re-entry
                   must not create a second hypo row. */
                hypoStartedAtMs = null; hypoReadings = emptyList()
                hypoTreated = false; hypoRetestDueMs = null
            } else if (glucose < settings.dose.hypoThreshold) {
                hypoTreated = false
            }
            persistHypoSession()
            refreshAll()
            if (fromNotification &&
                glucose < settings.dose.hypoThreshold
            ) {
                notifyAdviceIfEnabled(
                    "هنوز پایین است",
                    "قند ${faNum(glucose)} هنوز پایین است؛ درمان افت " +
                        "را ادامه بده و برنامه را باز کن.",
                    Destination.HYPO.name,
                    settings.alarms.sound, settings.alarms.vibrate,
                    settings.alarms.bypassSilentDnd,
                )
            }
    }
    fun hypoTreatmentGiven() {
        launchBusy {
            /* test47: repeat tap never pushes the retest later. */
            if (hypoTreated && hypoRetestDueMs != null) {
                refreshAll(); return@launchBusy
            }
            hypoTreated = true
            /* One domain-owned retest occurrence anchored to the
               treatment time — no second ad-hoc alarm that could
               double-alert or survive the session. */
            hypoRetestDueMs = now() + settings.hypoMinutes * 60000L
            persistHypoSession()
            refreshAll()
        }
    }
    fun hypoCloseWithoutSaving() {
        launchBusy {
            hypoStartedAtMs = null; hypoReadings = emptyList()
            hypoTreated = false; hypoRetestDueMs = null
            persistHypoSession()
            update { it.copy(destination = Destination.HOME) }
            refreshAll()
        }
    }
    fun hypoDoneHome() {
        launchBusy {
            hypoStartedAtMs = null; hypoReadings = emptyList()
            hypoTreated = false; hypoRetestDueMs = null
            persistHypoSession()
            update { it.copy(destination = Destination.HOME) }
            refreshAll()
        }
    }

    /* ---------- log / edit ---------- */
    fun toggleDeleted(show: Boolean) {
        update { it.copy(logShowDeleted = show) }; refreshAll()
    }
    fun loadMoreLog() { logLimit += 50; refreshAll() }

    /**
     * test28: delete a wrong entry FROM THE LOG, local or synced.
     * Local/failed rows are removed with their queue item; a synced
     * row becomes a tombstone locally and a deleteEntry mutation
     * carries the deletion to the server and every other phone.
     */
    /** Returns true when the action may proceed now. */
    private fun entryEditGate(action: String, id: String): Boolean {
        val e = entries.firstOrNull {
            (it.clientMutationId ?: "local-${it.localId}") == id
        } ?: return false
        val access = ir.ckar.diabetesapp.domain.entryEditAccess(
            e.occurredAtMs, now(),
            tehranDayKey(e.occurredAtMs) == tehranDayKey(now()))
        if (access == ir.ckar.diabetesapp.domain.EntryEditAccess.EASY ||
            managerSessionValid()) return true
        pendingEntryAction = action to id
        pendingAfterUnlock = Destination.LOG
        update {
            it.copy(
                destination = Destination.MANAGER_PIN,
                noticeFa = ir.ckar.diabetesapp.domain
                    .entryEditAccessFa(access),
                manager = it.manager.copy(
                    pinIsNew = secrets.readPinHash()
                        is SecretRead.Absent, pinErrorFa = null),
            )
        }
        return false
    }

    private fun isManagerOnlySyncedDose(e: StoredEntry): Boolean {
        if (e.serverId == null) return false
        if (e.kind == "basal") return true
        if (e.kind == "meal") {
            if (e.status == "injected" || e.status == "pending") return true
            val outcome = (e.payload["snackRule"] as? Map<*, *>)
                ?.get("outcome") as? String
            if (outcome == "ask" || outcome == "recheck") return true
        }
        return false
    }

    fun deleteEntryFromLog(id: String) {
        if (busyGuard.get()) return
        val target0 = entries.firstOrNull {
            (it.clientMutationId ?: "local-${it.localId}") == id
        }
        // test34/B34-05: deleting a synced dose row (injected/pending
        // meal, ask/recheck snack, or basal) needs the manager session
        // (server owner rule); never tombstone locally on a phone the
        // server will refuse.
        if (target0 != null && isManagerOnlySyncedDose(target0) &&
            !managerSessionValid()) {
            pendingEntryAction = "delete" to id
            pendingAfterUnlock = Destination.LOG
            update { it.copy(
                destination = Destination.MANAGER_PIN,
                noticeFa = "حذف ثبت تزریق‌شده رمز مدیر می‌خواهد.",
                manager = it.manager.copy(
                    pinIsNew = secrets.readPinHash()
                        is SecretRead.Absent, pinErrorFa = null),
            ) }
            return
        }
        if (!entryEditGate("delete", id)) return
        val e = entries.firstOrNull {
            (it.clientMutationId ?: "local-${it.localId}") == id
        } ?: return
        launchBusy {
            deleteEntryFromLogInternal(e)
        }
    }

    private suspend fun deleteEntryFromLogInternal(e: StoredEntry) {
            if (e.serverId == null) {
                val mutationId = e.clientMutationId
                if (mutationId != null) {
                    runCatching { sync.deleteQueuedOrFailed(mutationId) }
                    runCatching { store.deleteLocalEntry(mutationId) }
                } else {
                    runCatching {
                        store.deleteLocalEntry("local-${e.localId}")
                    }
                }
                entries = store.allEntries()
                    .sortedByDescending { it.occurredAtMs }
                val counts = runCatching { sync.queueCounts() }
                    .getOrDefault(0 to 0)
                queuePending = counts.first; queueFailed = counts.second
                cachedFailedItems = runCatching { sync.failedItems() }
                    .getOrDefault(emptyList())
                glucoseAdviceFa = null; glucoseAdviceSummaryFa = null; glucoseAdviceCritical = false
                ketonePrompt = false
                adviceNotificationEntryKey = null
                runCatching { platform.cancelAdvice() }
                update { it.copy(noticeFa = "ثبت اشتباه حذف شد.") }
                refreshAll()
            } else {
                val tombstone = e.copy(
                    deletedAtIso = isoOf(now()),
                    history = e.history + mapOf(
                        "at" to isoOf(now()),
                        "reason" to "حذف ثبت اشتباه از دفتر",
                    ),
                )
                saveEntryAndQueue(
                    tombstone,
                    action = "deleteEntry",
                    args = linkedMapOf(
                        "id" to e.serverId,
                        "entryClientMutationId" to e.clientMutationId,
                        "reason" to "حذف ثبت اشتباه از دفتر",
                        "actor" to "خانواده",
                        "expectedVersion" to (e.baseUpdatedAtIso
                            ?: e.clientMutationId?.let {
                                editBases[it]?.second
                            }),
                    ),
                )
                glucoseAdviceFa = null; glucoseAdviceSummaryFa = null; glucoseAdviceCritical = false
                ketonePrompt = false
                adviceNotificationEntryKey = null
                runCatching { platform.cancelAdvice() }
                val needsServerConfirm = isManagerOnlySyncedDose(e)
                if (needsServerConfirm) {
                    // Flush now; if the server refuses (non-owner
                    // phone / offline), undo the local tombstone
                    // instead of diverging from the server.
                    syncNowInternal(pull = false)
                    val mid = e.clientMutationId
                    val stillQueued = mid != null && runCatching {
                        mid in sync.queuePendingIds() ||
                            mid in sync.queueFailedIds()
                    }.getOrDefault(false)
                    val rowNow = store.allEntries().firstOrNull {
                        it.clientMutationId == e.clientMutationId
                    }
                    if (stillQueued ||
                        rowNow?.syncState == "FAILED") {
                        e.clientMutationId?.let {
                            runCatching {
                                sync.deleteQueuedOrFailed(it)
                            }
                        }
                        store.upsert(e.copy(syncState = "SYNCED"))
                        entries = store.allEntries()
                            .sortedByDescending { it.occurredAtMs }
                        update { it.copy(noticeFa =
                            "سرور حذف این ثبت تزریق‌شده را قبول نکرد؛ ثبت سر جایش ماند. حذف باید از گوشی مدیر و با اینترنت انجام شود.") }
                        refreshAll()
                        return
                    }
                }
                update {
                    it.copy(noticeFa =
                        "ثبت اشتباه حذف شد و حذفش به سرور می‌رسد.")
                }
                refreshAll()
            }
    }
    private var editingEntryId: String? = null
    fun editEntry(id: String) {
        if (!entryEditGate("edit", id)) return
        val e = entries.firstOrNull {
            (it.clientMutationId ?: "local-${it.localId}") == id
        } ?: return
        editingEntryId = id
        val log = e.toLogEntry()
        val current = when (e.kind) {
            "glucose" -> log.glucose
            "meal" -> log.actualUnits ?: log.finalUnits
            "basal" -> log.basalUnits
            else -> log.glucose
        }
        update {
            it.copy(
                destination = Destination.LOG_EDIT,
                logEditTitleFa = logUiEntries(true, entries.size)
                    .firstOrNull { u -> u.id == id }?.titleFa ?: "اصلاح ثبت",
                logEditCurrentFa = current?.let { v -> faNum(v) } ?: "—",
                logEditErrorFa = null,
                logEditExplanationFa = log.userNoteFa,
            )
        }
    }
    fun saveLogEdit(valueText: String, reasonFa: String,
        explanationFa: String = "") {
        val value = parseDecimalInput(normalizeDigits(valueText))
        val editingKind = entries.firstOrNull {
            (it.clientMutationId ?: "local-${it.localId}") == editingEntryId
        }?.kind
        val inRange = value != null && when (editingKind) {
            "glucose", "hypo" -> value in 20.0..800.0
            "meal" -> value in 0.0..30.0
            "basal" -> value in 0.0..100.0
            else -> value >= 0
        }
        if (!inRange || reasonFa.trim().length < 2) {
            update {
                it.copy(logEditErrorFa =
                    "مقدار در بازه درست (قند ۲۰ تا ۸۰۰، انسولین سریع تا ۳۰، پایه تا ۱۰۰) و دلیل اصلاح هر دو لازم‌اند.")
            }
            return
        }
        launchBusy {
            val e = entries.firstOrNull {
                (it.clientMutationId ?: "local-${it.localId}") ==
                    editingEntryId
            } ?: return@launchBusy
            val guard = guardEntryEdit(EntryEditRequest(
                actor = if (managerSessionValid()) ActorRole.MANAGER
                else ActorRole.USE,
                currentKind = EntryKind.fromWire(e.kind),
                currentStatus = e.status,
                actualUnitsChanged = e.kind == "meal",
                basalUnitsChanged = e.kind == "basal",
                reasonFa = reasonFa,
            ))
            if (!guard.allowed) {
                update { it.copy(logEditErrorFa = guard.messageFa) }
                return@launchBusy
            }
            if (e.kind == "note" || e.status == "pending") {
                update { it.copy(logEditErrorFa =
                    "این ثبت عدد قابل اصلاح ندارد.") }
                return@launchBusy
            }
            val payload = LinkedHashMap(e.payload)
            payload["userNoteFa"] = explanationFa.trim().take(500)
            when (e.kind) {
                "glucose" -> payload["glucose"] = value
                "meal" -> {
                    // test34: the real reason reaches the server;
                    // finalUnits (formula proposal) stays untouched.
                    payload["actualUnits"] = value
                    payload["actualReason"] = reasonFa.trim()
                    /* test42: the edit reason is always written, so
                       an edited meal inside the duplicate window is
                       not refused by the server for a missing
                       duplicateReason even when the value equals
                       the formula. */
                    payload["duplicateReason"] = reasonFa.trim()
                }
                "basal" -> {
                    payload["basalUnits"] = value
                    payload["units"] = value
                    payload["actualReason"] = reasonFa.trim()
                }
                "hypo" -> {
                    payload["finalGlucose"] = value
                    payload["glucose"] = value
                    val readings = (e.payload["readings"] as? List<*>)
                        ?.mapNotNull { it.asObject() }
                        ?.map { LinkedHashMap(it) }
                    if (!readings.isNullOrEmpty()) {
                        readings.last()["glucose"] = value
                        payload["readings"] = readings
                    }
                }
                else -> payload["glucose"] = value
            }
            val history = e.history + mapOf(
                "at" to isoOf(now()), "reason" to reasonFa.trim(),
                "before" to e.payload, "after" to payload,
            )
            val edited = e.copy(payload = payload, history = history)
            saveEntryAndQueue(
                edited,
                action = "updateEntry",
                args = updateEntryArgs(edited),
            )
            editingEntryId = null
            update { it.copy(destination = Destination.LOG) }
            refreshAll()
        }
    }

    /* ---------- report export ---------- */
    fun reportRange(labelFa: String) {
        reportDays = normalizeDigits(labelFa)
            .filter { it.isDigit() }.toIntOrNull() ?: 14
        refreshAll()
    }
    fun sharePdf() {
        val nowMs = now()
        val fromMs = nowMs - reportDays * 86400000L
        _effects.tryEmit(AppEffect.ShareTextFile(
            fileName = "doctor-report.pdf", mimeType = "application/pdf",
            titleFa = "گزارش پزشک", content = "",
            pdfDoctorRows = ir.ckar.diabetesapp.domain
                .doctorTableRows(logEntries(), fromMs, nowMs),
            pdfFoodRows = ir.ckar.diabetesapp.domain
                .foodReportRows(logEntries(), fromMs, nowMs),
            pdfStatsLinesFa = reportStatsLines(),
        ))
    }
    fun shareCsv() {
        _effects.tryEmit(AppEffect.ShareTextFile(
            fileName = "doctor-report.csv", mimeType = "text/csv",
            titleFa = "گزارش پزشک",
            content = entriesCsv(logEntries().filter {
                it.occurredAtMs in
                    (now() - reportDays * 86400000L)..now()
            }),
        ))
    }
    fun saveReportToFile() {
        _effects.tryEmit(AppEffect.SaveTextFile(
            fileName = "doctor-report.csv", mimeType = "text/csv",
            content = entriesCsv(logEntries().filter {
                it.occurredAtMs in
                    (now() - reportDays * 86400000L)..now()
            }),
        ))
    }

    /* ---------- manager / PIN / doctor order ---------- */
    /* test41: only sensitive destinations stay behind the PIN.
       Family messages, alarm times, alarm permissions and the
       read-only guide moved to «بیشتر» without a PIN. */
    /* test65 PIN scope: only security/medical-critical screens.
       ANALYSIS moved out (viewing + local analysis need no PIN;
       AI consent / learning writes still gate at the action). */
    private val managerDestinations = setOf(
        Destination.MANAGER_MENU, Destination.DOCTOR_ORDER,
        Destination.PAIRING, Destination.BACKUP,
        Destination.EMERGENCY_EDIT,
    )
    fun unlockManager(pinText: String, confirmPinText: String = "") {
        val pin = normalizeDigits(pinText).trim()
        if (now() < pinLockUntilMs) {
            update { it.copy(manager = it.manager.copy(
                pinErrorFa = "چند بار رمز اشتباه زده شد؛ چند دقیقه صبر کن و دوباره تلاش کن.")) }
            return
        }
        if (pin.length < 4) {
            update {
                it.copy(manager = it.manager.copy(
                    pinErrorFa = "رمز مدیر حداقل ۴ رقم است.",
                ))
            }
            return
        }
        launchBusy {
            when (val stored = secrets.readPinHash()) {
                is SecretRead.Present -> {
                    if (PinHash.verify(pin, stored.value)) {
                        pinFailures = 0
                        managerPin = pin
                        managerUnlockedAtMs = now()
                        val destAfter = pendingAfterUnlock
                            ?: Destination.MANAGER_MENU
                        pendingAfterUnlock = null
                        update {
                            it.copy(
                                destination = destAfter,
                                manager = ManagerUiState(unlocked = true),
                            )
                        }
                        pendingEntryAction?.let { (action, entryId) ->
                            pendingEntryAction = null
                            if (action == "delete") {
                                val target = entries.firstOrNull {
                                    (it.clientMutationId ?: "local-${it.localId}") == entryId
                                }
                                if (target != null) deleteEntryFromLogInternal(target)
                            } else editEntry(entryId)
                        }
                        if (migrationImportAfterUnlock) {
                            migrationImportAfterUnlock = false
                            _effects.tryEmit(AppEffect.PickBackupFile)
                        }
                    } else {
                        pinFailures++
                        if (pinFailures >= 5) {
                            pinLockUntilMs = now() + 5 * 60_000L
                            pinFailures = 0
                        }
                        update {
                            it.copy(manager = it.manager.copy(
                                pinErrorFa = "رمز مدیر درست نیست.",
                            ))
                        }
                    }
                }
                SecretRead.Absent -> {
                    val confirm = normalizeDigits(confirmPinText).trim()
                    if (pin.length < 6 || confirm != pin) {
                        update { it.copy(manager = it.manager.copy(
                            pinIsNew = true,
                            pinErrorFa = "رمز تازه حداقل ۶ رقم باشد و در کادر تکرار دقیقاً همان را بنویس.")) }
                        return@launchBusy
                    }
                    if (secrets.writePinHash(PinHash.hash(pin))) {
                        managerPin = pin
                        managerUnlockedAtMs = now()
                        val destAfter = pendingAfterUnlock
                            ?: Destination.MANAGER_MENU
                        pendingAfterUnlock = null
                        update {
                            it.copy(
                                destination = destAfter,
                                manager = ManagerUiState(unlocked = true),
                                noticeFa = "رمز مدیر روی این گوشی ثبت شد؛ آن را نگه دار.",
                            )
                        }
                        pendingEntryAction?.let { (action, entryId) ->
                            pendingEntryAction = null
                            if (action == "delete") {
                                val target = entries.firstOrNull {
                                    (it.clientMutationId ?: "local-${it.localId}") == entryId
                                }
                                if (target != null) deleteEntryFromLogInternal(target)
                            } else editEntry(entryId)
                        }
                        if (migrationImportAfterUnlock) {
                            migrationImportAfterUnlock = false
                            _effects.tryEmit(AppEffect.PickBackupFile)
                        }
                    } else {
                        update {
                            it.copy(manager = it.manager.copy(
                                pinErrorFa = "رمز روی گوشی ذخیره نشد؛ دوباره تلاش کن.",
                            ))
                        }
                    }
                }
                SecretRead.Unreadable -> update {
                    it.copy(manager = it.manager.copy(
                        pinErrorFa = "رمز ذخیره‌شده روی این گوشی خوانا نیست؛ مدیر سرور باید راه بازیابی را مشخص کند. دفتر و ثبت روزانه ادامه دارد.",
                    ))
                }
            }
            refreshAll()
        }
    }
    fun lockManager() {
        managerPin = null
        update {
            it.copy(destination = Destination.HOME,
                manager = ManagerUiState())
        }
        refreshAll()
    }

    fun saveDoctorOrder(
        coefficient: String, threshold: String, basalUnits: String,
        basalTime: String, reasonFa: String,
    ) {
        if (!managerSessionValid()) { pendingTitrationKey = null; pendingAfterUnlock = Destination.DOCTOR_ORDER; navigate(Destination.MANAGER_PIN); return }
        val coeff = parseDecimalInput(normalizeDigits(coefficient))
        val thresh = parseDecimalInput(normalizeDigits(threshold))
        val basal = parseDecimalInput(normalizeDigits(basalUnits))
        val time = normalizeDigits(basalTime).trim()
        if (coeff == null || thresh == null || basal == null ||
            reasonFa.trim().length < 2
        ) {
            update {
                it.copy(doctorOrder = it.doctorOrder.copy(
                    errorFa = "همه عددها و دلیل تغییر لازم‌اند.",
                    savedFa = null,
                ))
            }
            return
        }
        launchBusy {
            val next = settings.copy(
                doctorTitration = pendingTitrationKey?.let { key ->
                    settings.doctorTitration.copy(
                        appliedKeys = (settings.doctorTitration.appliedKeys + key)
                            .distinct().takeLast(100),
                    )
                } ?: settings.doctorTitration,
                // Fresh install: seed the standard hypo plan text so
                // doctor-order saving is not blocked by a field this
                // screen does not edit; manager can replace it later.
                hypoTreatmentFa = settings.hypoTreatmentFa.ifBlank {
                    hypoPlanFa(settings.standards.copy(
                        childWeightKg = settings.childWeightKg,
                        hypoMinutes = settings.hypoMinutes,
                    ))
                },
                fixedCoefficient = coeff,
                dose = settings.dose.copy(
                    coefficients = MealKey.entries.associateWith { coeff },
                    /* test47: one shared coefficient, always. */
                    correctionCoefficient = coeff,
                    threshold = thresh, basalUnits = basal,
                    basalTime = time,
                ),
            )
            val errors = validateSettings(
                next, isoOf(now()).take(10),
            )
            if (errors.isNotEmpty()) {
                update {
                    it.copy(doctorOrder = it.doctorOrder.copy(
                        errorFa = errors.first().messageFa, savedFa = null,
                    ))
                }
                pendingTitrationKey = null
                return@launchBusy
            }
            val nextMap = settingsToMap(next, settingsMap)
            val paired = syncConfig.endpoint.isNotBlank() &&
                secrets.readToken() is SecretRead.Present
            var savedFa = "دستور پزشک روی این گوشی ذخیره شد."
            if (paired) {
                // PIN write: online only, never queued (queue refuses PIN).
                when (val r = sync.callPinWrite(
                    "updateSettings",
                    updateSettingsArgs(
                        nextMap, managerPin!!, reasonFa.trim(),
                        doctorConfirmed = true,
                        expectedSettingsUpdatedAt = settingsUpdatedAt,
                    ),
                )) {
                    is ActionOutcome.Answered -> {
                        // Only an explicit ok=true is a save; a missing
                        // or garbled ok is a protocol mismatch, never a
                        // claimed server save (same rule as the queue).
                        if (r.result["ok"] != true) {
                            update {
                                it.copy(doctorOrder = it.doctorOrder.copy(
                                    errorFa = r.result.str("message")
                                        ?: "سرور دستور تازه را قبول نکرد؛ روی گوشی هم ذخیره نشد.",
                                    savedFa = null,
                                ))
                            }
                            pendingTitrationKey = null
                            return@launchBusy
                        }
                        // The family server's updateSettings answer
                        // carries no settingsUpdatedAt; read the new
                        // CAS stamp back or the next save conflicts
                        // with the version this phone just wrote.
                        val fetched = if (
                            r.result.str("settingsUpdatedAt").isNullOrBlank()
                        ) {
                            (runCatching {
                                sync.callRead(
                                    "getState",
                                    mapOf("limit" to
                                        ir.ckar.diabetesapp.sync.JsonNumber("1")),
                                )
                            }.getOrNull() as? ActionOutcome.Answered)?.result
                        } else null
                        settingsUpdatedAt =
                            settingsStampAfterSave(r.result, fetched)
                                ?: settingsUpdatedAt
                        savedFa = "دستور پزشک روی گوشی و سرور ذخیره شد."
                    }
                    is ActionOutcome.HttpError, is ActionOutcome.NetworkError,
                    is ActionOutcome.Unreadable -> {
                        val msg = when (r) {
                            is ActionOutcome.HttpError -> r.messageFa
                            is ActionOutcome.NetworkError -> r.messageFa
                            is ActionOutcome.Unreadable -> r.messageFa
                            else -> ""
                        }
                        update {
                            it.copy(doctorOrder = it.doctorOrder.copy(
                                errorFa = "$msg دستور روی گوشی ذخیره نشد تا با سرور دو نسخه نشود.",
                                savedFa = null,
                            ))
                        }
                        pendingTitrationKey = null
                        return@launchBusy
                    }
                    null -> savedFa =
                        "دستور پزشک روی این گوشی ذخیره شد؛ اتصال سرور کامل نیست."
                }
            }
            store.saveSettings(
                nextMap, settingsUpdatedAt ?: isoOf(now()),
                reasonFa.trim(), doctorConfirmed = true,
                before = settingsMap,
            )
            pendingTitrationKey = null
            settingsMap = nextMap; settings = next
            update {
                it.copy(doctorOrder = DoctorOrderUiState(
                    coefficientFa = faDigits(trimNum(coeff)),
                    correctionThresholdFa = faDigits(trimNum(thresh)),
                    basalUnitsFa = faDigits(trimNum(basal)),
                    basalTimeFa = faDigits(time),
                    savedFa = savedFa,
                ))
            }
            refreshAll()
            update { it.copy(doctorOrder = it.doctorOrder.copy(savedFa = savedFa)) }
        }
    }

    /** Shared online-only PIN-gated save helper for non-dose manager settings. */
    private suspend fun persistManagerSettingsMap(
        next: ManagerSettings,
        nextMap: Map<String, Any?>,
        reasonFa: String,
        doctorConfirmed: Boolean,
        localSuccessFa: String,
        syncedSuccessFa: String,
        onError: (String) -> Unit,
        onSuccess: (String) -> Unit,
    ) {
        val paired = syncConfig.endpoint.isNotBlank() &&
            secrets.readToken() is SecretRead.Present
        var savedFa = localSuccessFa
        if (paired) {
            when (val r = sync.callPinWrite(
                "updateSettings",
                updateSettingsArgs(
                    nextMap, managerPin!!, reasonFa,
                    doctorConfirmed = doctorConfirmed,
                    expectedSettingsUpdatedAt = settingsUpdatedAt,
                ),
            )) {
                is ActionOutcome.Answered -> {
                    if (r.result["ok"] != true) {
                        onError(r.result.str("message")
                            ?: "سرور تغییر را قبول نکرد؛ روی گوشی هم ذخیره نشد.")
                        return
                    }
                    val fetched = if (
                        r.result.str("settingsUpdatedAt").isNullOrBlank()
                    ) {
                        (runCatching {
                            sync.callRead(
                                "getState",
                                mapOf("limit" to
                                    ir.ckar.diabetesapp.sync.JsonNumber("1")),
                            )
                        }.getOrNull() as? ActionOutcome.Answered)?.result
                    } else null
                    settingsUpdatedAt =
                        settingsStampAfterSave(r.result, fetched)
                            ?: settingsUpdatedAt
                    savedFa = syncedSuccessFa
                }
                is ActionOutcome.HttpError, is ActionOutcome.NetworkError,
                is ActionOutcome.Unreadable -> {
                    val msg = when (r) {
                        is ActionOutcome.HttpError -> r.messageFa
                        is ActionOutcome.NetworkError -> r.messageFa
                        is ActionOutcome.Unreadable -> r.messageFa
                        else -> ""
                    }
                    onError("$msg تغییر روی گوشی ذخیره نشد تا با سرور دو نسخه نشود.")
                    return
                }
                null -> savedFa = "$localSuccessFa اتصال سرور کامل نیست."
            }
        }
        store.saveSettings(
            nextMap, settingsUpdatedAt ?: isoOf(now()),
            reasonFa, doctorConfirmed = doctorConfirmed,
            before = settingsMap,
        )
        settingsMap = nextMap
        settings = next
        refreshAll()
        onSuccess(savedFa)
    }

    fun saveEmergencyCard(
        doctorName: String,
        doctorPhone: String,
        parentPhone: String,
        hospital: String,
        notes: String,
    ) {
        if (!managerSessionValid()) {
            pendingAfterUnlock = Destination.EMERGENCY_EDIT
            navigate(Destination.MANAGER_PIN); return
        }
        val dName = doctorName.trim()
        val dPhone = normalizeDigits(doctorPhone).trim()
        val pPhone = normalizeDigits(parentPhone).trim()
        val hosp = hospital.trim()
        val noteText = notes.trim()
        launchBusy {
            val nextMap = LinkedHashMap(settingsToMap(settings, settingsMap))
            val prevEmergency = settingsMap?.obj("emergency") ?: emptyMap()
            val mergedEmergency = LinkedHashMap(prevEmergency).apply {
                put("doctorName", dName)
                put("doctorPhone", dPhone)
                put("parentPhone", pPhone)
                put("hospital", hosp)
                put("notes", noteText)
                put("hypoTreatmentFa", settings.hypoTreatmentFa)
            }
            nextMap["emergency"] = mergedEmergency
            nextMap["doctorPhone"] = dPhone
            nextMap["familyPhone"] = pPhone
            persistManagerSettingsMap(
                next = settings,
                nextMap = nextMap,
                reasonFa = "به‌روزرسانی کارت اضطراری",
                doctorConfirmed = false,
                localSuccessFa = "کارت اضطراری روی این گوشی ذخیره شد.",
                syncedSuccessFa = "کارت اضطراری روی گوشی و سرور ذخیره شد.",
                onError = { err ->
                    update { it.copy(emergencyEdit = it.emergencyEdit.copy(errorFa = err, savedFa = null)) }
                },
                onSuccess = { msg ->
                    update {
                        it.copy(emergencyEdit = EmergencyEditUiState(
                            doctorName = dName,
                            doctorPhone = dPhone,
                            parentPhone = pPhone,
                            hospital = hosp,
                            notes = noteText,
                            savedFa = msg,
                        ))
                    }
                },
            )
        }
    }

    /**
     * test41/test65: alarm/sleep times and per-type switches save
     * WITHOUT the manager PIN. Safety lock: without a manager
     * session only the critical reminders — night check, basal,
     * hypo retest, ketone recheck — cannot be turned OFF (turning
     * one back ON is always allowed). Every other type (daily
     * slots, two-hour, late/sick/high/stale/confirm checks and
     * family/update/titration/advice notifications) is PIN-free.
     * The night-check time stays doctor-locked on this path and
     * sound+vibrate cannot both go off. The doctor order still
     * needs the PIN through updateSettings.
     */
    /** Alarm-relevant fields only, for the CAS-retry comparison. */
    private fun alarmFieldsKey(s: ManagerSettings): String = listOf(
        s.nightCheckEnabled, s.nightCheckTime, s.remindNight,
        s.dose.bedtimeTime, s.alarms.toString(),
        s.routineLearning.enabled, s.routineLearning.pinnedEvents,
        s.routineLearning.lastAppliedMinutes,
    ).joinToString("|")

    fun saveAlarmTimes(form: AlarmTimesUiState) {
        launchBusy { saveAlarmTimesInternal(form, retriedAfterCas = false) }
    }

    private suspend fun saveAlarmTimesInternal(
        form: AlarmTimesUiState, retriedAfterCas: Boolean,
    ) {
        val managerUnlocked = managerSessionValid()
        val repeatMin = normalizeDigits(form.repeatMinutesFa).trim().toIntOrNull()
        if (repeatMin == null || repeatMin !in 1..120) {
            update {
                it.copy(alarmTimes = form.copy(
                    errorFa = "فاصله تکرار آلارم باید بین ۱ تا ۱۲۰ دقیقه باشد.",
                    savedFa = null,
                ))
            }
            return
        }
        if (!managerUnlocked) {
            fun refuse(msgFa: String) {
                update {
                    it.copy(alarmTimes = form.copy(
                        errorFa = msgFa, savedFa = null,
                    ))
                }
            }
            /* test65: PIN only for disabling critical reminders. */
            val criticalOff = when {
                settings.nightCheckEnabled && !form.nightEnabled ->
                    "چک شب"
                settings.alarms.basalEnabled && !form.basalEnabled ->
                    "یادآوری انسولین پایه"
                settings.alarms.hypoRetestEnabled &&
                    !form.hypoRetestEnabled ->
                    "یادآوری تست دوباره افت"
                settings.alarms.ketoneRecheckEnabled &&
                    !form.ketoneRecheckEnabled ->
                    "یادآوری چک دوباره کتون"
                else -> null
            }
            if (criticalOff != null) {
                refuse("«$criticalOff» برای ایمنی فقط با رمز مدیر " +
                    "خاموش می‌شود.")
                return
            }
            val enablingCritical =
                (!settings.nightCheckEnabled && form.nightEnabled) ||
                (!settings.alarms.basalEnabled && form.basalEnabled) ||
                (!settings.alarms.hypoRetestEnabled &&
                    form.hypoRetestEnabled) ||
                (!settings.alarms.ketoneRecheckEnabled &&
                    form.ketoneRecheckEnabled)
            if (!form.sound && !form.vibrate &&
                (enablingCritical ||
                    settings.alarms.sound || settings.alarms.vibrate)) {
                refuse("صدا و لرزش آلارم هر دو با هم خاموش نمی‌شوند؛ " +
                    "دست‌کم یکی روشن بماند.")
                return
            }
            if (enablingCritical && !form.bypassSilentDnd) {
                refuse("برای روشن کردن این یادآوری، «صدای آلارم حتی در " +
                    "سایلنت و مزاحم نشوید» هم باید روشن باشد.")
                return
            }
            if (repeatMin > 30 &&
                (enablingCritical ||
                    repeatMin != settings.alarms.repeatMinutes)) {
                refuse("تکرار آلارم عقب‌افتاده حداکثر ۳۰ دقیقه است تا " +
                    "چک لازم دیر نشود.")
                return
            }
            // Slot times stay in their part of the day on this path,
            // so a needed check cannot be moved hours away by mistake.
            fun minutesOf(t: String): Int? {
                val parts = normalizeDigits(t).trim().split(":")
                if (parts.size != 2) return null
                val h = parts[0].toIntOrNull() ?: return null
                val m = parts[1].toIntOrNull() ?: return null
                if (h !in 0..23 || m !in 0..59) return null
                return h * 60 + m
            }
            // Manager-set times may stay as they are; the windows and
            // ordering below only block MOVING a time somewhere unsafe
            // on this PIN-free path.
            // Turning a slot back ON re-validates its time even if
            // the time string itself is unchanged (a manager may
            // have left a disabled slot at a stale time).
            val enablingAny =
                (!settings.alarms.fasting.enabled && form.fastingEnabled) ||
                (!settings.alarms.beforeLunch.enabled &&
                    form.beforeLunchEnabled) ||
                (!settings.alarms.beforeSnack.enabled &&
                    form.beforeSnackEnabled) ||
                (!settings.alarms.beforeDinner.enabled &&
                    form.beforeDinnerEnabled) ||
                (!settings.alarms.bedtime.enabled && form.bedtimeEnabled) ||
                (!settings.nightCheckEnabled && form.nightEnabled)
            val timesUnchanged = !enablingAny &&
                normalizeDigits(form.fastingTime).trim() ==
                    settings.alarms.fasting.time &&
                normalizeDigits(form.beforeLunchTime).trim() ==
                    settings.alarms.beforeLunch.time &&
                normalizeDigits(form.beforeSnackTime).trim() ==
                    settings.alarms.beforeSnack.time &&
                normalizeDigits(form.beforeDinnerTime).trim() ==
                    settings.alarms.beforeDinner.time &&
                normalizeDigits(form.bedtimeTime).trim() ==
                    settings.dose.bedtimeTime &&
                normalizeDigits(form.nightTime).trim() ==
                    settings.nightCheckTime
            /* test49: the prescribed night-check time is locked on
               this PIN-free path (03:00 per doctor order); only the
               manager doctor-order screen may move it. */
            if (normalizeDigits(form.nightTime).trim() !=
                settings.nightCheckTime
            ) {
                refuse("ساعت چک شب طبق دستور پزشک است و از اینجا " +
                    "عوض نمی‌شود؛ مدیر از بخش دستور پزشک عوضش کند.")
                return
            }
            if (!timesUnchanged) {
                val windows = listOf(
                    Triple("قند ناشتا", form.fastingTime, 4 * 60..12 * 60),
                    Triple("قبل ناهار", form.beforeLunchTime, 9 * 60..16 * 60),
                    Triple("قبل میان‌وعده", form.beforeSnackTime, 12 * 60..20 * 60),
                    Triple("قبل شام", form.beforeDinnerTime, 15 * 60..23 * 60),
                    Triple("چک شب", form.nightTime, 0..5 * 60),
                )
                for ((label, time, window) in windows) {
                    val mins = minutesOf(time)
                    if (mins == null || mins !in window) {
                        refuse("ساعت «$label» را در همان بخش روز بگذار؛ " +
                            "این ساعت قبول نشد.")
                        return
                    }
                }
                val bedMins = minutesOf(form.bedtimeTime)
                if (bedMins == null || (bedMins in 2 * 60 until 18 * 60)) {
                    refuse("ساعت «قبل خواب» باید عصر یا شب باشد؛ " +
                        "این ساعت قبول نشد.")
                    return
                }
                // Day order: fasting, lunch, snack, dinner, bedtime,
                // night check, next fasting. A night check before
                // bedtime is no overnight check at all.
                val nightMins = minutesOf(form.nightTime)!!
                val fastingMins = minutesOf(form.fastingTime)!!
                val lunchMins = minutesOf(form.beforeLunchTime)!!
                val snackMins = minutesOf(form.beforeSnackTime)!!
                val dinnerMins = minutesOf(form.beforeDinnerTime)!!
                if (!(fastingMins < lunchMins && lunchMins < snackMins &&
                        snackMins < dinnerMins)) {
                    refuse("ساعت‌های غذا باید به ترتیب روز باشند: " +
                        "ناشتا، ناهار، میان‌وعده، شام.")
                    return
                }
                if (bedMins >= 18 * 60 && dinnerMins >= bedMins) {
                    refuse("ساعت «قبل شام» باید قبل از ساعت «قبل خواب» باشد.")
                    return
                }
                if (bedMins < 2 * 60 && nightMins <= bedMins) {
                    refuse("ساعت «چک شب» باید بعد از ساعت «قبل خواب» باشد.")
                    return
                }
                if (fastingMins <= nightMins) {
                    refuse("ساعت «قند ناشتا» باید بعد از ساعت «چک شب» باشد.")
                    return
                }
            }
        }
        val bedtimeClean = normalizeDigits(form.bedtimeTime).trim()
        val nightClean = normalizeDigits(form.nightTime).trim()
        val fastingClean = normalizeDigits(form.fastingTime).trim()
        val lunchClean = normalizeDigits(form.beforeLunchTime).trim()
        val dinnerClean = normalizeDigits(form.beforeDinnerTime).trim()
        val changedBaseEvents = buildSet {
            if (fastingClean != settings.alarms.fasting.time) {
                add(RoutineEvent.FASTING.wire)
                add(RoutineEvent.BREAKFAST.wire)
            }
            if (lunchClean != settings.alarms.beforeLunch.time) add(RoutineEvent.LUNCH.wire)
            if (dinnerClean != settings.alarms.beforeDinner.time) add(RoutineEvent.DINNER.wire)
            if (bedtimeClean != settings.dose.bedtimeTime) add(RoutineEvent.BEDTIME.wire)
            if (nightClean != settings.nightCheckTime) add(RoutineEvent.NIGHT.wire)
        }
        val filteredApplied = routineAppliedMinutes.filterKeys { key ->
            val ev = key.substringBefore(':')
            ev !in changedBaseEvents && ev !in form.pinnedRoutineEvents
        }
        val nextRoutine = settings.routineLearning.copy(
            /* test65: routine-learning on/off and pins are not
               security settings; PIN-free like the other types.
               Basal/night pins stay always-locked in the domain. */
            enabled = form.routineLearningEnabled,
            pinnedEvents = ir.ckar.diabetesapp.domain
                .withAlwaysLockedRoutineEvents(
                    form.pinnedRoutineEvents),
            lastAppliedMinutes = if (form.routineLearningEnabled) filteredApplied else emptyMap(),
            lastAppliedDayKey = if (form.routineLearningEnabled) routineAppliedDayKey else "",
        )
        persistRoutineAppliedState(nextRoutine.lastAppliedDayKey, nextRoutine.lastAppliedMinutes)
        val next = settings.copy(
            nightCheckEnabled = form.nightEnabled,
            nightCheckTime = nightClean,
            remindNight = form.nightEnabled,
            dose = settings.dose.copy(bedtimeTime = bedtimeClean),
            alarms = settings.alarms.copy(
                sound = form.sound,
                vibrate = form.vibrate,
                bypassSilentDnd = form.bypassSilentDnd,
                repeatMinutes = repeatMin,
                fasting = AlarmSlot(form.fastingEnabled, fastingClean),
                beforeLunch = AlarmSlot(form.beforeLunchEnabled, lunchClean),
                beforeSnack = AlarmSlot(form.beforeSnackEnabled, normalizeDigits(form.beforeSnackTime).trim()),
                beforeDinner = AlarmSlot(form.beforeDinnerEnabled, dinnerClean),
                bedtime = AlarmSlot(form.bedtimeEnabled, bedtimeClean),
                night = AlarmSlot(form.nightEnabled, nightClean),
                basalEnabled = form.basalEnabled,
                twoHourAfterMealEnabled = form.twoHourAfterMealEnabled,
                hypoRetestEnabled = form.hypoRetestEnabled,
                lateFatProteinEnabled = form.lateFatProteinEnabled,
                sickRecheckEnabled = form.sickRecheckEnabled,
                ketoneRecheckEnabled = form.ketoneRecheckEnabled,
                highRecheckEnabled = form.highRecheckEnabled,
                staleGlucoseEnabled = form.staleGlucoseEnabled,
                confirmInsulinEnabled = form.confirmInsulinEnabled,
                familyMessageNotifEnabled =
                    form.familyMessageNotifEnabled,
                appUpdateNotifEnabled = form.appUpdateNotifEnabled,
                titrationNotifEnabled = form.titrationNotifEnabled,
                adviceNotifEnabled = form.adviceNotifEnabled,
            ),
            routineLearning = nextRoutine,
        )
        val errors = validateSettings(next, isoOf(now()).take(10))
        val alarmError = errors.firstOrNull {
            it.field in setOf(
                "bedtimeTime", "nightCheckTime", "nightCheckEnabled",
                "alarmRepeatMinutes", "alarm-fasting", "alarm-beforeLunch",
                "alarm-beforeSnack", "alarm-beforeDinner",
                "alarm-bedtime", "alarm-night",
            )
        }
        if (alarmError != null) {
            update {
                it.copy(alarmTimes = form.copy(
                    errorFa = alarmError.messageFa, savedFa = null,
                ))
            }
            return
        }
        /* test65: switching a notification type off also clears
           its already-posted tray notice. */
        if (!form.familyMessageNotifEnabled) {
            familyMessages.forEach {
                runCatching { platform.cancelFamilyMessage(it.id) }
            }
        }
        if (!form.appUpdateNotifEnabled) {
            runCatching { platform.cancelAppUpdateNotice() }
        }
        if (!form.adviceNotifEnabled) {
            runCatching { platform.cancelAdvice() }
        }
        if (!form.titrationNotifEnabled) {
            runCatching { platform.cancelTitrationChange() }
        }
        val nextMap = settingsToMap(next, settingsMap)
        if (managerUnlocked) {
            // Manager session: previous behavior, PIN updateSettings
            // (may turn critical reminders off on doctor's orders).
            persistManagerSettingsMap(
                next = next,
                nextMap = nextMap,
                reasonFa = "به‌روزرسانی زمان‌های آلارم و خواب",
                doctorConfirmed = false,
                localSuccessFa = "آلارم‌ها و اعلان‌ها روی این گوشی ذخیره شد.",
                syncedSuccessFa = "آلارم‌ها و اعلان‌ها روی گوشی و سرور ذخیره شد.",
                onError = { err ->
                    update { it.copy(alarmTimes = form.copy(errorFa = err, savedFa = null)) }
                },
                onSuccess = { msg ->
                    update { it.copy(alarmTimes = it.alarmTimes.copy(errorFa = null, savedFa = msg)) }
                },
            )
            return
        }
        val paired = syncConfig.endpoint.isNotBlank() &&
            secrets.readToken() is SecretRead.Present
        var savedFa = "آلارم‌ها و اعلان‌ها روی این گوشی ذخیره شد."
        if (paired) {
            // PIN-free, online only: only alarm/sleep fields are sent
            // (alarmTimesArgs) and the server whitelist-extracts them
            // again; nothing else can change on this path.
            when (val r = sync.callRead(
                "updateAlarmTimes",
                alarmTimesArgs(nextMap, settingsUpdatedAt),
            )) {
                is ActionOutcome.Answered -> {
                    if (r.result["ok"] != true) {
                        if (r.result["casConflict"] == true &&
                            !retriedAfterCas
                        ) {
                            // Another phone changed settings (or a
                            // family message landed) since our stamp.
                            // Pull fresh state; retry the same form
                            // ONLY if the server alarm fields are
                            // still the ones this form was based on,
                            // so a concurrent alarm edit on another
                            // phone is never silently overwritten.
                            val baseAlarms = alarmFieldsKey(settings)
                            runCatching { pullServerStateLocked() }
                            if (alarmFieldsKey(settings) == baseAlarms) {
                                saveAlarmTimesInternal(
                                    form, retriedAfterCas = true)
                            } else {
                                refreshAll()
                                update {
                                    it.copy(alarmTimes =
                                        it.alarmTimes.copy(
                                            errorFa = "ساعت‌های آلارم روی " +
                                                "گوشی دیگر عوض شده است. " +
                                                "صفحه تازه شد؛ دوباره نگاه " +
                                                "کن و اگر لازم بود ذخیره کن.",
                                            savedFa = null,
                                        ))
                                }
                            }
                            return
                        }
                        update {
                            it.copy(alarmTimes = form.copy(
                                errorFa = r.result.str("message")
                                    ?: "سرور تغییر را قبول نکرد؛ روی گوشی هم ذخیره نشد.",
                                savedFa = null,
                            ))
                        }
                        return
                    }
                    settingsStampAfterSave(r.result, null)?.let {
                        settingsUpdatedAt = it
                    }
                    savedFa = "آلارم‌ها و اعلان‌ها روی گوشی و سرور ذخیره شد."
                }
                is ActionOutcome.HttpError, is ActionOutcome.NetworkError,
                is ActionOutcome.Unreadable -> {
                    val msg = when (r) {
                        is ActionOutcome.HttpError -> r.messageFa
                        is ActionOutcome.NetworkError -> r.messageFa
                        is ActionOutcome.Unreadable -> r.messageFa
                        else -> ""
                    }
                    update {
                        it.copy(alarmTimes = form.copy(
                            errorFa = "$msg تغییر روی گوشی ذخیره نشد تا با سرور دو نسخه نشود.",
                            savedFa = null,
                        ))
                    }
                    return
                }
                null -> savedFa =
                    "آلارم‌ها و اعلان‌ها روی این گوشی ذخیره شد؛ اتصال سرور کامل نیست."
            }
        }
        store.saveSettings(
            nextMap, settingsUpdatedAt ?: isoOf(now()),
            "به‌روزرسانی زمان‌های آلارم و خواب", doctorConfirmed = false,
            before = settingsMap,
        )
        settingsMap = nextMap
        settings = next
        refreshAll()
        update { it.copy(alarmTimes = it.alarmTimes.copy(errorFa = null, savedFa = savedFa)) }
    }

    /** test57: legacy entry point kept for callbacks. Deterministic
     *  doctor rules need no manager PIN anymore — this simply
     *  (re)triggers the automatic server apply for that key. */
    fun applyTitration(key: String) {
        val proposal = titrationProposals(
            logEntries(), settings.dose, settings.fixedCoefficient,
            settings.doctorTitration, now(),
        ).firstOrNull { it.key == key } ?: run {
            refreshAll(); return
        }
        attemptedTitrationKeys.remove(proposal.key)
        attemptedTitrationKeys.remove(
            titrationAttemptSignature(proposal))
        maybeAutoApplyTitration(listOf(proposal))
        refreshAll()
    }

    private fun titrationPaired(): Boolean =
        syncConfig.endpoint.isNotBlank() &&
            secrets.readToken() is SecretRead.Present

    /** test57: send each ready BASAL_UP / COEFFICIENT_UP proposal
     *  to the server exactly once per key per session. No PIN, no
     *  offline queue: the server re-validates the evidence and
     *  applies; on success settings refresh from the answer (or a
     *  sync pull), which also fires the one-time notification.
     *  Any failure keeps the attempted mark, so refreshAll can
     *  never spin a retry loop; the next session/sync retries. */
    private fun maybeAutoApplyTitration(
        proposals: List<ir.ckar.diabetesapp.domain.TitrationProposal>,
    ) {
        if (titrationAutoApplyInFlight) return
        val ready = autoApplyTitrationProposals(
            proposals = proposals,
            appliedKeys = settings.doctorTitration.appliedKeys,
            attemptedKeys = attemptedTitrationKeys,
            paired = titrationPaired(),
            lastApplied = settings.doctorTitration.lastApplied,
        )
        if (ready.isEmpty()) return
        ready.forEach {
            attemptedTitrationKeys += it.key
            attemptedTitrationKeys += titrationAttemptSignature(it)
        }
        titrationAutoApplyInFlight = true
        scope.launch {
            try {
                for (proposal in ready) {
                    val outcome = runCatching {
                        sync.callRead(
                            "applyDoctorTitration",
                            mapOf(
                                "kind" to proposal.kind.name,
                                "key" to proposal.key,
                                "fromValue" to proposal.fromValue,
                                "toValue" to proposal.toValue,
                            ),
                        )
                    }.getOrNull()
                    if (outcome is ActionOutcome.Answered &&
                        outcome.result["ok"] == true
                    ) {
                        adoptTitrationApplyAnswer(outcome.result)
                    }
                    /* Answered-not-ok / network / unreadable: keep
                       the attempted mark for this session. The
                       proposal card stays with plain wording; a
                       later sync may bring lastApplied from the
                       other phone, which notifies then. */
                }
            } finally {
                titrationAutoApplyInFlight = false
            }
            refreshAll()
        }
    }

    /** Refresh settings after a successful applyDoctorTitration:
     *  prefer a settings map in the answer, else merge the
     *  returned lastApplied/appliedKeys, else pull via sync. */
    private suspend fun adoptTitrationApplyAnswer(
        result: Map<String, Any?>,
    ) {
        val answerSettings = result.obj("settings")
        if (answerSettings != null) {
            val merged = LinkedHashMap(answerSettings)
            if (merged["doctorTitration"] == null) {
                result.obj("doctorTitration")?.let {
                    merged["doctorTitration"] = it
                } ?: settingsMap?.get("doctorTitration")?.let {
                    merged["doctorTitration"] = it
                }
            }
            val stamp = result.str("settingsUpdatedAt")
                ?: answerSettings.str("settingsUpdatedAt")
                ?: settingsUpdatedAt
            store.saveSettings(
                merged, stamp, "اعمال خودکار قاعده پزشک",
                doctorConfirmed = false, before = settingsMap,
            )
            settingsMap = merged
            settingsUpdatedAt = stamp
            settings = settingsFromMap(merged)
            return
        }
        val applied = titrationAppliedFromMap(
            result.obj("doctorTitration")?.obj("lastApplied")
                ?: result.obj("lastApplied"),
        )
        val serverKeys = result.obj("doctorTitration")
            ?.list("appliedKeys")?.mapNotNull { it as? String }
            ?: result.list("appliedKeys")
                ?.mapNotNull { it as? String }
        if (applied != null || serverKeys != null) {
            val nextTitration = settings.doctorTitration.copy(
                appliedKeys = (settings.doctorTitration.appliedKeys +
                    (serverKeys ?: emptyList()) +
                    listOfNotNull(applied?.key))
                    .distinct().takeLast(100),
                lastApplied = applied
                    ?: settings.doctorTitration.lastApplied,
            )
            val next = when (applied?.kind) {
                TitrationKind.COEFFICIENT_UP,
                TitrationKind.COEFFICIENT_DOWN -> settings.copy(
                    fixedCoefficient = applied.toValue,
                    dose = settings.dose.copy(
                        coefficients = MealKey.entries.associateWith {
                            applied.toValue
                        },
                        correctionCoefficient = applied.toValue,
                    ),
                    doctorTitration = nextTitration,
                )
                TitrationKind.BASAL_UP,
                TitrationKind.BASAL_DOWN -> settings.copy(
                    dose = settings.dose.copy(
                        basalUnits = applied.toValue,
                    ),
                    doctorTitration = nextTitration,
                )
                else -> settings.copy(doctorTitration = nextTitration)
            }
            val nextMap = settingsToMap(next, settingsMap)
            store.saveSettings(
                nextMap, settingsUpdatedAt ?: isoOf(now()),
                "اعمال خودکار قاعده پزشک",
                doctorConfirmed = false, before = settingsMap,
            )
            settingsMap = nextMap
            settings = next
            return
        }
        /* Bare ok with no settings payload: pull the fresh truth. */
        syncNowInternal(pull = true, quiet = true)
    }

    /** test57: exactly one notification per applied key on THIS
     *  phone (seen keys in prefs): server lastApplied (including
     *  applied from the other phone) and today's same-day basal
     *  reduction (daily key). Tapping opens the explanation page. */
    private fun notifyTitrationChangesIfNeeded(
        proposals: List<ir.ckar.diabetesapp.domain.TitrationProposal>,
        nowMs: Long,
    ) {
        data class Notice(
            val key: String, val kind: TitrationKind,
            val from: Double, val to: Double,
        )
        val notices = mutableListOf<Notice>()
        settings.doctorTitration.lastApplied?.let { applied ->
            /* A change from long ago (first open after upgrade)
               is marked seen silently, never announced as news. */
            if (applied.atMs > 0 &&
                nowMs - applied.atMs > 7L * 24 * 3600 * 1000 &&
                applied.key !in titrationNoticeSeenKeys
            ) {
                titrationNoticeSeenKeys += applied.key
                val encoded = titrationNoticeSeenKeys
                    .toList().takeLast(100).joinToString("\n")
                prefs.putBlobSync(TITRATION_NOTICE_SEEN_KEY, encoded)
                scope.launch {
                    prefs.putBlob(TITRATION_NOTICE_SEEN_KEY, encoded)
                }
            } else {
                notices += Notice(
                    applied.key, applied.kind,
                    applied.fromValue, applied.toValue,
                )
            }
        }
        /* test74 (S73-02): a proposal is NOT an applied change.
           The permanent-change notification comes only from
           lastApplied (server-confirmed); an unpaired phone or a
           failed apply must never announce «شد». proposals is
           kept in the signature for the home card only. */
        var changed = false
        for (notice in notices) {
            if (notice.key in titrationNoticeSeenKeys) continue
            if (!settings.alarms.titrationNotifEnabled) continue
            titrationNoticeSeenKeys += notice.key
            changed = true
            val (titleFa, bodyFa) = titrationNotificationFa(
                notice.kind, notice.from, notice.to,
                titrationSimpleReasonFa(
                    notice.kind, settings.doctorTitration,
                ),
                key = notice.key,
            )
            val sent = runCatching {
                platform.notifyTitrationChange(
                    notice.key, titleFa, bodyFa,
                )
            }.isSuccess
            if (!sent) {
                titrationNoticeSeenKeys -= notice.key
                changed = titrationNoticeSeenKeys.isNotEmpty()
            }
        }
        if (changed) {
            val encoded = titrationNoticeSeenKeys
                .toList().takeLast(100).joinToString("\n")
            prefs.putBlobSync(TITRATION_NOTICE_SEEN_KEY, encoded)
            scope.launch {
                prefs.putBlob(TITRATION_NOTICE_SEEN_KEY, encoded)
            }
        }
    }

    /* ---------- pairing / sync ---------- */
    fun pair(
        address: String, alternateAddress: String,
        deviceName: String, code: String,
    ) {
        launchBusy {
            update { it.copy(pairing = it.pairing.copy(busy = true, errorFa = null)) }
            when (val r = sync.pair(
                address.trim(), alternateAddress.trim(),
                normalizeDigits(code), deviceName.trim(),
            )) {
                is PairOutcome.Paired -> {
                    syncConfig = prefs.syncConfig()
                    // The second route must work for the sync right
                    // after pairing too, not only after a reload.
                    AppFactory.alternateEndpointCache =
                        syncConfig.alternateEndpoint
                    update {
                        it.copy(pairing = it.pairing.copy(
                            busy = false,
                            messageFa = "این گوشی جفت شد؛ حالا دفتر همگام می‌شود.",
                            errorFa = null,
                        ))
                    }
                    syncNowInternal(pull = true)
                }
                is PairOutcome.Failed -> update {
                    it.copy(pairing = it.pairing.copy(
                        busy = false, errorFa = r.messageFa,
                    ))
                }
            }
            refreshAll()
        }
    }
    fun disconnect() {
        launchBusy {
            sync.disconnect()
            syncConfig = prefs.syncConfig()
            AppFactory.alternateEndpointCache = ""
            update {
                it.copy(pairing = PairingUiState(
                    messageFa = "اتصال این گوشی قطع شد؛ دفتر روی گوشی و سرور هر دو مانده‌اند و ثبت روی گوشی ادامه دارد. برای باطل‌کردن دسترسی این گوشی روی سرور، مدیر سرور باید دستگاه را همان‌جا باطل کند.",
                ))
            }
            refreshAll()
        }
    }
    fun syncNow() {
        // Never silent: show progress immediately, then success with
        // time/record count or the exact plain error (real-phone
        // Guard against overlapping taps while saving/syncing.
        if (busyGuard.get()) {
            update { it.copy(pairing = it.pairing.copy(
                messageFa = "یک کار دیگر در حال انجام است؛ چند لحظه صبر کن و دوباره بزن.",
                errorFa = null,
            )) }
            return
        }
        launchBusy {
            update { it.copy(pairing = it.pairing.copy(
                busy = true, errorFa = null,
                messageFa = "در حال ذخیره در سرور خانواده…",
            )) }
            /* test65: home sync button shows «در حال همگام‌سازی…»
               and re-enables/disables from the fresh state after. */
            refreshAll()
            val ok = syncNowInternal(pull = true)
            update { it.copy(pairing = it.pairing.copy(busy = false)) }
            refreshAll()
            if (!ok && _state.value.pairing.errorFa == null &&
                _state.value.pairing.messageFa?.contains("در حال") == true
            ) {
                update { it.copy(pairing = it.pairing.copy(
                    messageFa = null,
                    errorFa = "ذخیره در سرور کامل نشد؛ ثبت‌های روی گوشی سر جایشان هستند. اینترنت را بررسی کن و دوباره بزن.",
                )) }
            }
        }
    }

    /**
     * Retry one parked/failed queue mutation or all failed items.
     * test42: when the server refused a meal only for the missing
     * duplicate-window reason, the caregiver writes the reason in
     * the unsaved inbox; it is attached to the same queued record
     * before the retry, so the record can finally save.
     */
    fun retryFailed(id: String? = null, duplicateReason: String = "") {
        if (busyGuard.get()) {
            update { it.copy(pairing = it.pairing.copy(
                messageFa = "یک کار دیگر در حال انجام است؛ چند لحظه صبر کن و دوباره بزن.",
                errorFa = null,
            )) }
            return
        }
        launchBusy {
            val needsReason = id != null && cachedFailedItems.any {
                it.clientMutationId == id &&
                    (it.needsDuplicateReason ||
                        it.failedReasonFa?.contains("بازه هشدار") == true)
            }
            if (needsReason && duplicateReason.trim().length < 2) {
                update { it.copy(pairing = it.pairing.copy(
                    busy = false, messageFa = null,
                    errorFa = "اول دلیل را زیر همین ثبت بنویس؛ " +
                        "بدون دلیل سرور دوباره قبولش نمی‌کند.",
                )) }
                refreshAll()
                return@launchBusy
            }
            update { it.copy(pairing = it.pairing.copy(
                busy = true, errorFa = null,
                messageFa = "ثبت‌های ذخیره‌نشده دوباره فرستاده می‌شوند…",
            )) }
            /* test29: pull first so a simultaneous edit is bannered
               before a retried update overwrites it. */
            var retryConflict = false
            if (syncConfig.endpoint.isNotBlank() &&
                secrets.readToken() is SecretRead.Present
            ) {
                val pre = runCatching { pullServerStateLocked() }.getOrNull()
                if (pre != null) {
                    remoteEditConflictCount = maxOf(
                        remoteEditConflictCount, pre.editConflicts)
                    retryConflict = pre.editConflicts > 0
                }
            }
            /* test49: a detected edit conflict holds retry of
               update/delete too — reporting it is not a gate. */
            val retryIsEdit = id == null || cachedFailedItems.any {
                it.clientMutationId == id &&
                    it.action in setOf("updateEntry", "deleteEntry")
            }
            if (retryConflict && retryIsEdit) {
                update { it.copy(pairing = it.pairing.copy(
                    busy = false, messageFa = null,
                    errorFa = "یک ثبت روی گوشی دیگری عوض شده؛ " +
                        "اول دفتر را بررسی کن، بعد دوباره بفرست.",
                )) }
                refreshAll()
                return@launchBusy
            }
            if (id != null && duplicateReason.trim().length >= 2) {
                val attached = runCatching {
                    sync.addFailedDuplicateReason(
                        id, duplicateReason.trim(),
                    )
                }.getOrDefault(false)
                if (!attached) {
                    update { it.copy(pairing = it.pairing.copy(
                        busy = false, messageFa = null,
                        errorFa = "دلیل به این ثبت نچسبید؛ ثبت را " +
                            "دوباره بررسی کن و بعد تلاش کن.",
                    )) }
                    refreshAll()
                    return@launchBusy
                }
                // Keep the local row's payload in step with the
                // queued record that now carries the reason.
                val localRow = store.allEntries().firstOrNull {
                    it.clientMutationId == id
                }
                if (localRow != null) {
                    val p2 = LinkedHashMap(localRow.payload)
                    p2["duplicateReason"] = duplicateReason.trim()
                    store.upsert(localRow.copy(payload = p2))
                    entries = store.allEntries()
                        .sortedByDescending { it.occurredAtMs }
                }
            }
            val report = runCatching { sync.retryFailed(id) }.getOrNull()
            applyFlushReport(report)
            syncConfig = prefs.syncConfig()
            entries = store.allEntries().sortedByDescending { it.occurredAtMs }
            val counts = runCatching { sync.queueCounts() }.getOrDefault(0 to 0)
            queuePending = counts.first; queueFailed = counts.second
            cachedFailedItems = runCatching { sync.failedItems() }.getOrDefault(emptyList())
            val msg = when {
                report == null -> null
                report.sent > 0 && report.parked == 0 && !report.stoppedEarly ->
                    "${faNum(report.sent)} ثبت با موفقیت روی سرور ذخیره شد."
                report.sent > 0 ->
                    "${faNum(report.sent)} ثبت ذخیره شد؛ بقیه هنوز ذخیره نشده‌اند."
                else -> null
            }
            val err = when {
                report == null ->
                    "هنوز به سرور وصل نمی‌شویم. جفت‌سازی و اینترنت را چک کن."
                report.stoppedEarly ->
                    report.stopReasonFa ?: "سرور جواب نداد. ثبت‌ها هنوز روی گوشی امن‌اند."
                report.parked > 0 ->
                    "سرور هنوز این ثبت را قبول نکرده. دلیلش را پایین ببین."
                else -> null
            }
            update { it.copy(pairing = it.pairing.copy(
                busy = false, messageFa = msg, errorFa = err,
            )) }
            refreshAll()
        }
    }

    /** Delete one parked unsaved item and its local row. */
    fun deleteFailed(id: String) {
        if (busyGuard.get()) return
        launchBusy {
            val ok = runCatching { sync.deleteFailed(id) }.getOrDefault(false)
            var restoredSynced = false
            if (ok) {
                // test34/DeepSeek: restore server copy before
                // calling the row synced again.
                val row0 = store.allEntries().firstOrNull {
                    it.clientMutationId == id
                }
                if (row0 != null && row0.serverId != null) {
                    val pull = runCatching { pullServerStateLocked() }
                        .getOrNull()
                    if (pull == null || !pull.ok) {
                        update { it.copy(pairing = it.pairing.copy(
                            messageFa = null,
                            errorFa = "نسخه سرور برنگشت؛ این ثبت هنوز بررسی لازم دارد. اینترنت را بررسی کن و همگام‌سازی کن.",
                        )) }
                        refreshAll()
                        return@launchBusy
                    }
                }
                val row = store.allEntries().firstOrNull {
                    it.clientMutationId == id
                }
                if (row != null && row.serverId != null) {
                    // test34: dropping a failed edit of a synced row
                    // must not delete the row or leave it FAILED;
                    // the server copy returns on next pull.
                    store.upsert(row.copy(syncState = "SYNCED"))
                    restoredSynced = true
                } else {
                    runCatching { store.deleteLocalEntry(id) }
                }
            }
            entries = store.allEntries().sortedByDescending { it.occurredAtMs }
            val counts = runCatching { sync.queueCounts() }.getOrDefault(0 to 0)
            queuePending = counts.first; queueFailed = counts.second
            cachedFailedItems = runCatching { sync.failedItems() }
                .getOrDefault(emptyList())
            update { it.copy(pairing = it.pairing.copy(
                messageFa = if (restoredSynced)
                    "تغییر ذخیره‌نشده برداشته شد؛ نسخه سرور برمی‌گردد."
                else if (ok) "ثبت ذخیره‌نشده حذف شد." else null,
                errorFa = if (ok) null else "این ثبت حذف نشد.",
            )) }
            refreshAll()
        }
    }

    data class PullResult(
        val ok: Boolean,
        val recordCount: Int = 0,
        val errorFa: String? = null,
        val editConflicts: Int = 0,
        val reconciled: Int = 0,
        val changed: Boolean = false,
    )

    /** Meaningful-field fingerprint for simultaneous-edit detection.
        Server payload normalisation must not look like an edit. */
    private fun conflictFingerprint(e: StoredEntry): String {
        fun num(key: String) =
            e.payload.num(key)?.toString()
        return listOf(
            e.kind, e.status, e.occurredAtIso, e.deletedAtIso,
            num("glucose"), num("finalUnits"), num("actualUnits"),
            num("basalUnits"), num("units"), num("foodUnits"),
            e.payload["meal"]?.toString(), e.payload["label"]?.toString(),
            e.payload["ketoneResult"]?.toString(),
            e.payload["dosePurpose"]?.toString(),
            e.payload["note"]?.toString(),
        ).joinToString("|")
    }

    /** True only when the server copy moved away from the base this
        phone edited from, and is not simply our own edit arriving. */
    private fun isSimultaneousEdit(
        local: StoredEntry, server: StoredEntry,
    ): Boolean {
        val key = local.clientMutationId ?: return false
        val base = editBases[key]
        if (base != null) {
            val serverFp = conflictFingerprint(server)
            return serverFp != base.first &&
                serverFp != conflictFingerprint(local)
        }
        val serverVersion = server.baseUpdatedAtIso
        val localVersion = local.baseUpdatedAtIso
        return serverVersion != null && localVersion != null &&
            serverVersion != localVersion &&
            entriesConflict(local, server)
    }

    private suspend fun applyFlushReport(
        report: MutationQueue.FlushReport?,
    ) {
        if (report == null) return
        val accepted = report.acceptedIds.toSet()
        if (accepted.any { it in editBases }) {
            editBases.keys.removeAll(accepted)
            persistEditBases()
        }
        val parked = report.parkedIds.toSet()
        if (accepted.isEmpty() && parked.isEmpty()) return
        entries = store.allEntries()
        for (e in entries) {
            val key = e.clientMutationId ?: continue
            when {
                key in parked && e.syncState != "FAILED" ->
                    store.upsert(e.copy(syncState = "FAILED"))
                key in accepted && e.syncState == "QUEUED" ->
                    store.upsert(e.copy(syncState = "SYNCED"))
            }
        }
        entries = store.allEntries().sortedByDescending { it.occurredAtMs }
    }

    /** Pull-before-flush (conflict detection), flush, then pull. */
    private val syncMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun syncNowInternal(
        pull: Boolean, quiet: Boolean = false,
    ): Boolean {
        // test34: single-flight. Quiet refresh never stacks on a
        // manual sync; a manual sync waits its turn.
        if (quiet && !syncMutex.tryLock()) return false
        if (!quiet) syncMutex.lock()
        val result = try {
            syncNowLocked(pull, quiet)
        } finally {
            syncMutex.unlock()
        }
        /* test57: after a pull the evidence/settings are fresh —
           apply any ready deterministic rule and announce any
           change that arrived from the other phone. */
        if (loaded) {
            /* test74 (B73-01): a successful sync brings fresh
               evidence; a titration attempt refused earlier in
               this session may retry once now. */
            if (result) attemptedTitrationKeys.clear()
            val fresh = titrationProposals(
                logEntries(), settings.dose,
                settings.fixedCoefficient,
                settings.doctorTitration, now(),
            )
            maybeAutoApplyTitration(fresh)
            notifyTitrationChangesIfNeeded(fresh, now())
        }
        return result
    }

    private suspend fun syncNowLocked(
        pull: Boolean, quiet: Boolean,
    ): Boolean {
        if (syncConfig.endpoint.isBlank() ||
            secrets.readToken() !is SecretRead.Present
        ) {
            // Local mode is a valid state, not a sync error: no red
            // card, and the worker must not retry forever.
            update { it.copy(pairing = it.pairing.copy(
                busy = false,
                messageFa = "این گوشی به سرور وصل نیست. ثبت‌ها فقط روی همین گوشی می‌مانند.",
                errorFa = null,
            )) }
            refreshAll(); return true
        }
        /* test29: pull BEFORE flush when a full sync is asked or an
           update/delete is queued, so a simultaneous edit on another
           phone is detected (and bannered) instead of silently
           overwritten last-writer-wins. A failed pre-pull never
           blocks the flush. Full CAS still needs a server change:
           expectedVersion is sent but ignored by the live server. */
        val pendingActions = runCatching {
            sync.queuePendingActions()
        }.getOrDefault(emptyList())
        // test34: exactly one pull per sync. Pre-pull only when an
        // update/delete is queued (conflict detection); then it IS
        // the pull. Otherwise flush first, pull once after.
        val prePull = if (pendingActions.any {
                it in setOf("updateEntry", "deleteEntry")
            }
        ) runCatching { pullServerState() }.getOrNull() else null
        /* test47: detected conflict HOLDS queued update/delete
           until resolved; adds still flush. */
        val holdEdits = (prePull?.editConflicts ?: 0) > 0
        /* test70: manual sync also retries parked unsaved items
           (2027-01-01: unsaved 1, pending 0, «همین حالا همگام کن»
           never resent it). Quiet/background sync does not. */
        val retryParked = pull && !quiet
        var report = runCatching {
            sync.flush(
                includeFailed = retryParked,
                excludeActions = if (holdEdits) {
                    setOf("updateEntry", "deleteEntry")
                } else emptySet())
        }.getOrNull()
        applyFlushReport(report)
        val pullResult = when {
            prePull != null && prePull.ok -> prePull
            pull -> pullServerState()
            else -> PullResult(
                true, editConflicts = prePull?.editConflicts ?: 0)
        }
        remoteEditConflictCount = maxOf(
            prePull?.editConflicts ?: 0, pullResult.editConflicts,
        )
        if (pullResult.ok) {
            // Held updateEntry items (id=null) get their numeric id
            // from the pull, then flush once more in the same sync.
            entries = store.allEntries()
            val ids = entries.mapNotNull { e ->
                val m = e.clientMutationId; val sid = e.serverId
                if (m != null && sid != null) m to sid else null
            }.toMap()
            val versions = entries.mapNotNull { e ->
                val m = e.clientMutationId
                if (m != null && e.baseUpdatedAtIso != null) {
                    m to e.baseUpdatedAtIso
                } else null
            }.toMap()
            val fixed = runCatching {
                sync.resolveUpdateIds(ids, versions)
            }.getOrDefault(0)
            if (fixed > 0 || pullResult.reconciled > 0 ||
                (retryParked && queueFailed > 0)) {
                /* test49: conflict hold applies to EVERY flush. */
                val second = runCatching {
                    sync.flush(
                        includeFailed = retryParked,
                        excludeActions = if (
                            holdEdits || pullResult.editConflicts > 0
                        ) setOf("updateEntry", "deleteEntry")
                        else emptySet())
                }.getOrNull()
                if (second != null) {
                    applyFlushReport(second)
                    report = MutationQueue.FlushReport(
                        sent = (report?.sent ?: 0) + second.sent,
                        parked = (report?.parked ?: 0) + second.parked,
                        stoppedEarly = second.stoppedEarly,
                        stopReasonFa = second.stopReasonFa,
                        remainingPending = second.remainingPending,
                        acceptedIds = (report?.acceptedIds ?: emptyList()) + second.acceptedIds,
                        parkedIds = (report?.parkedIds ?: emptyList()) + second.parkedIds,
                    )
                }
            }
        }
        val countsNow = runCatching { sync.queueCounts() }
            .getOrDefault(0 to 0)
        val flushOk = report != null && !report.stoppedEarly &&
            countsNow.first == 0 && countsNow.second == 0
        val ok = flushOk && pullResult.ok
        if (!pull) {
            // Background flush after a save: update counts only. It
            // must not stamp lastSync or write a scary sync error for
            // an item simply waiting for the next pull.
            syncConfig = prefs.syncConfig()
            entries = store.allEntries().sortedByDescending { it.occurredAtMs }
            queuePending = countsNow.first; queueFailed = countsNow.second
            refreshAll()
            return ok
        }
        if (ok) {
            // Record success even when the queue was empty: a clean
            // pull is a successful sync (previously lastSync stayed
            // null forever and the UI said "never synced").
            runCatching { sync.saveSyncStatus(now(), null) }
            // First successful pull after pairing resolves the legacy
            // migration warning: the log now comes from the server.
            if (_state.value.migrationWarningFa != null) {
                runCatching { prefs.setMigrationDone() }
                update { it.copy(migrationWarningFa = null) }
            }
        } else {
            val err = pullResult.errorFa ?: report?.stopReasonFa
                ?: if (countsNow.second > 0)
                    SYNC_FAILED_MOTHER_FA
                else if (countsNow.first > 0)
                    "چند ثبت هنوز به سرور نرسیده‌اند؛ روی گوشی ذخیره‌اند. اینترنت را چک کن و «همین حالا همگام کن» را بزن."
                else "سرور جواب نداد. ثبت‌ها در صف می‌مانند و خودشان دوباره فرستاده می‌شوند."
            runCatching {
                sync.saveSyncStatus(syncConfig.lastSyncAtMs, err)
            }
            if (!quiet) update { it.copy(pairing = it.pairing.copy(
                busy = false, messageFa = null, errorFa = err,
            )) }
        }
        syncConfig = prefs.syncConfig()
        entries = store.allEntries().sortedByDescending { it.occurredAtMs }
        val counts = runCatching { sync.queueCounts() }.getOrDefault(0 to 0)
        val prevQueuePending = queuePending
        val prevQueueFailed = queueFailed
        queuePending = counts.first; queueFailed = counts.second
        cachedFailedItems = runCatching { sync.failedItems() }.getOrDefault(emptyList())
        // Entry syncState is set per-entry by pull/merge; a blanket
        // QUEUED->SYNCED here would also bless failed items.
        if (ok && !quiet) {
            val at = syncConfig.lastSyncAtMs ?: now()
            update { it.copy(pairing = it.pairing.copy(
                busy = false, errorFa = null,
                messageFa = "همگام شد — ${formatJalaliFa(at)} ساعت ${tehranTimeFa(at)}؛ " +
                    "${faNum(pullResult.recordCount)} ثبت از سرور خوانده شد" +
                    if ((report?.sent ?: 0) > 0)
                        " و ${faNum(report!!.sent)} ثبت از این گوشی فرستاده شد."
                    else ".",
            )) }
        }
        val anyChanged = !quiet ||
            pullResult.changed ||
            pullResult.reconciled > 0 ||
            (report?.acceptedIds?.isNotEmpty() == true) ||
            (report?.parkedIds?.isNotEmpty() == true) ||
            queuePending != prevQueuePending ||
            queueFailed != prevQueueFailed
        /* test55: even a no-change pull re-derives card/alarm/
           widget once a minute. Without this, the 15 s foreground
           quiet sync left a due card invisible (and a stale
           notification unswept) for as long as the app stayed
           open with no server change. */
        if (anyChanged || now() - lastRefreshAllMs >= 60_000L) {
            refreshAll()
        }
        return ok && queuePending == 0
    }

    /** test70 B54-10: direct pulls take the same single-flight
        lock as syncNowInternal; syncNowLocked calls the raw
        pullServerState because it already holds the lock. */
    private suspend fun pullServerStateLocked(): PullResult {
        syncMutex.lock()
        try {
            return pullServerState()
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun pullServerState(): PullResult {
        // Page through ALL server entries (newest first, cursor-based):
        // one unpaged getState silently drops history older than the
        // first page on a fresh phone. Settings/foods ride page one;
        // later pages only add entries. A failed later page keeps the
        // pages already applied and stops, never loops.
        /* test45: tell the server this phone's family role on
           every pull so it binds the role to the device and the
           sender can see the recipient phone is really there. */
        var args: Map<String, Any?> = GetStatePager.firstPageArgs() +
            if (familyRoleExplicit) {
                mapOf("deviceRole" to familyDeviceRole.wire)
            } else emptyMap()
        var firstPage: Map<String, Any?>? = null
        val allServerEntries = mutableListOf<Map<String, Any?>>()
        var pages = 0
        var incompleteFa: String? = null
        var lastHasMore = false
        while (pages < GetStatePager.MAX_PAGES) {
            val outcome = runCatching {
                sync.callRead("getState", args)
            }.getOrNull()
            if (outcome !is ActionOutcome.Answered) {
                if (firstPage == null) {
                    return PullResult(false, errorFa = when (outcome) {
                        is ActionOutcome.HttpError -> outcome.messageFa
                        is ActionOutcome.NetworkError -> outcome.messageFa
                        is ActionOutcome.Unreadable -> outcome.messageFa
                        else -> "سرور جواب نداد. اینترنت و آدرس سرور را چک کن."
                    })
                }
                incompleteFa = "دفتر کامل از سرور نیامد. همگام‌سازی کامل نشد. دوباره تلاش کن."
                break
            }
            if (!ir.ckar.diabetesapp.sync.GetStatePager.isStatePage(outcome.result)) {
                if (firstPage == null) {
                    return PullResult(false, errorFa =
                        outcome.result.str("message")
                            ?: "سرور دفتر را نداد. دوباره تلاش کن.")
                }
                incompleteFa = "دفتر کامل از سرور نیامد. همگام‌سازی کامل نشد. دوباره تلاش کن."
                break
            }
            pages++
            lastHasMore = outcome.result["hasMoreEntries"] == true
            if (firstPage == null) firstPage = outcome.result
            allServerEntries += outcome.result.list("entries")
                ?.mapNotNull { it.asObject() } ?: emptyList()
            val next = GetStatePager.nextPageArgs(outcome.result)
            if (next == null) {
                /* test48: hasMore with a broken cursor is an
                   incomplete pull, never a successful end. */
                if (GetStatePager.cursorBroken(outcome.result)) {
                    incompleteFa = "بخشی از دفتر از سرور نیامد. همگام‌سازی کامل نشد."
                }
                break
            }
            if (next == args) {
                incompleteFa = "بخشی از دفتر از سرور نیامد. همگام‌سازی کامل نشد."
                break
            }
            args = next
        }
        if (pages >= GetStatePager.MAX_PAGES && lastHasMore &&
            incompleteFa == null
        ) {
            incompleteFa = "دفتر خیلی بزرگ است و کامل نیامد. همگام‌سازی کامل نشد."
        }
        val result = firstPage ?: return PullResult(false, errorFa = "سرور جواب نداد.")
        val serverEntries = allServerEntries
        entries = store.allEntries()
        val byMutation = entries.associateBy { it.clientMutationId }
        val byServer = entries.associateBy { it.serverId }
        val pendingIds = runCatching { sync.queuePendingIds() }
            .getOrDefault(emptySet())
        val failedIds = runCatching { sync.queueFailedIds() }
            .getOrDefault(emptySet())
        var editConflicts = 0
        var changed = false
        for (m in serverEntries) {
            val parsed = storedEntryFromWire(m) ?: continue
            val existing = parsed.clientMutationId?.let { byMutation[it] }
                ?: parsed.serverId?.let { byServer[it] }
            /* test64 (2026-12-31 night snack): this phone held the
               snack pending with a parked confirm edit while the
               13u injection was recorded on the server from the
               other side. Keeping the local row forever left the
               «معلوم نیست تزریق شده یا نه» + unsaved + conflict
               cards up. A recorded server resolution supersedes
               an open local row: adopt the server copy, drop the
               stale queued/parked edit, no conflict. */
            if (existing != null && existing.deletedAtIso == null &&
                parsed.deletedAtIso == null &&
                serverResolutionSupersedesLocal(
                    existing.status, parsed.status,
                    /* test72: a planned meal confirmed at the
                       proposed dose may carry no actualUnits on
                       either side (finalUnits is the dose).
                       Compare the effective dose, else the same
                       5u lunch looks like a real conflict and
                       the parked confirm is held forever. */
                    /* test73: payload numbers parsed from JSON
                       are JsonNumber, not Number — `as? Number`
                       read null on both sides, so the same-dose
                       lunch/snack confirm never superseded and
                       the conflict + unsaved cards stayed up on
                       the real phone (2027-01-01 14:05, v102).
                       Map.num reads JsonNumber and Number. */
                    existing.payload.num("actualUnits")
                        ?: existing.payload.num("finalUnits"),
                    parsed.payload.num("actualUnits")
                        ?: parsed.payload.num("finalUnits"))
            ) {
                existing.clientMutationId?.let { key ->
                    runCatching { sync.deleteQueuedOrFailed(key) }
                    if (editBases.remove(key) != null) {
                        persistEditBases()
                    }
                }
                store.upsert(parsed.copy(
                    localId = existing.localId,
                    history = existing.history.ifEmpty {
                        parsed.history
                    },
                    syncState = "SYNCED",
                ))
                changed = true
                continue
            }
            if (existing != null && existing.clientMutationId != null &&
                existing.clientMutationId in pendingIds
            ) {
                if (existing.serverId != null &&
                    isSimultaneousEdit(existing, parsed)) {
                    editConflicts++
                }
                // A local edit still waiting in the queue must not be
                // overwritten by the older server copy.
                if (existing.serverId == null && parsed.serverId != null) {
                    store.upsert(existing.copy(
                        serverId = parsed.serverId,
                        baseUpdatedAtIso = parsed.baseUpdatedAtIso
                            ?: existing.baseUpdatedAtIso,
                    ))
                }
                continue
            }
            if (existing != null && existing.clientMutationId != null &&
                existing.clientMutationId in failedIds
            ) {
                if (existing.serverId != null &&
                    isSimultaneousEdit(existing, parsed)) {
                    editConflicts++
                }
                // Keep local edited/confirmed state and FAILED flag even
                // when the server already has an older copy (serverId != null),
                // so a parked update/delete is never silently reverted.
                val updated = existing.copy(
                    serverId = existing.serverId ?: parsed.serverId,
                    syncState = "FAILED",
                )
                if (updated != existing) {
                    store.upsert(updated)
                    changed = true
                }
                continue
            }
            /* test49: a FAILED row with no queue item (enqueue
               itself failed) is still a local record a pull must
               not overwrite. */
            if (existing != null && existing.syncState == "FAILED") {
                if (existing.serverId == null && parsed.serverId != null) {
                    store.upsert(existing.copy(
                        serverId = parsed.serverId))
                }
                continue
            }
            val nextEntry = if (existing != null) parsed.copy(
                localId = existing.localId,
                history = existing.history.ifEmpty { parsed.history },
                syncState = "SYNCED",
            ) else parsed.copy(syncState = "SYNCED")
            if (existing == null ||
                existing.syncState != "SYNCED" ||
                existing.serverId != nextEntry.serverId ||
                existing.status != nextEntry.status ||
                existing.deletedAtIso != nextEntry.deletedAtIso ||
                existing.occurredAtIso != nextEntry.occurredAtIso ||
                existing.payload != nextEntry.payload ||
                existing.baseUpdatedAtIso != nextEntry.baseUpdatedAtIso
            ) {
                store.upsert(nextEntry)
                changed = true
            }
        }
        // Local rows whose queue item parked and which the server
        // does not have: FAILED (excluded from dose/learning via
        // queueFailed), never silently trusted forever.
        val serverKeys = serverEntries.mapNotNull {
            it.str("clientMutationId")
        }.toSet()
        for (e in store.allEntries()) {
            val key = e.clientMutationId ?: continue
            if (key in failedIds && key !in serverKeys &&
                e.syncState != "FAILED"
            ) store.upsert(e.copy(syncState = "FAILED"))
        }
        /* test29: reconcile pre-existing LOCAL_ONLY rows (recorded
           before pairing / after disconnect, before always-enqueue)
           once, after a complete pull. Basal missed is local-only by
           protocol and never queued; deleted/unverified rows neither. */
        var reconciled = 0
        if (incompleteFa == null) {
            for (e in store.allEntries()) {
                if (e.syncState != "LOCAL_ONLY" || e.serverId != null ||
                    e.deletedAtIso != null ||
                    (e.kind == "basal" && e.status == "missed") ||
                    e.kind !in setOf(
                        "glucose", "meal", "basal", "hypo", "note",
                    ) ||
                    e.payload["unverifiedImport"] == true ||
                    e.payload["unconfirmedDraft"] == true
                ) continue
                val key = e.clientMutationId
                if (key != null && (key in pendingIds ||
                        key in failedIds || key in serverKeys)
                ) continue
                val id = runCatching {
                    sync.enqueue("addEntry", addEntryArgs(e), e.toWireMap())
                }.getOrNull() ?: continue
                store.upsert(e.copy(
                    clientMutationId = id, syncState = "QUEUED",
                ))
                reconciled++
            }
        }
        result.list("customFoods")?.mapNotNull { it.asObject() }
            ?.forEach { m ->
                store.saveCustomFood(m)
                customFoodItemOf(m)?.let { item ->
                    customFoodItems = listOf(item) +
                        customFoodItems.filter { it.id != item.id }
                }
            }
        val serverSettings = result.obj("settings")
        val serverUpdatedAt = serverSettings?.str("settingsUpdatedAt") ?: result.str("settingsUpdatedAt")
        if (serverSettings != null &&
            serverUpdatedAt != null &&
            serverUpdatedAt != settingsUpdatedAt
        ) {
            // Adopt server settings only when this phone has none or
            // the server version is the one we last saw superseded by
            // a manager save; never silently overwrite a local doctor
            // order that was never uploaded.
            val localUnuploaded = settingsMap != null &&
                settingsUpdatedAt == null
            if (localUnuploaded) {
                /* test74 (S73-16): appUpdate is server-owned; the
                   update card must arrive even while this phone's
                   own settings were never uploaded. */
                val upd = serverSettings["appUpdate"]
                if (upd != null && settingsMap?.get("appUpdate") != upd) {
                    val mergedLocal = LinkedHashMap(settingsMap!!)
                    mergedLocal["appUpdate"] = upd
                    settingsMap = mergedLocal
                    changed = true
                }
            }
            if (!localUnuploaded) {
                // Server schema strips doctorTitration/standards:
                // keep this phone's appliedKeys and plan texts instead
                // of losing them on every pull.
                val merged = LinkedHashMap(serverSettings)
                if (merged["doctorTitration"] == null) {
                    settingsMap?.get("doctorTitration")?.let {
                        merged["doctorTitration"] = it
                    }
                }
                if (merged["standards"] == null) {
                    settingsMap?.get("standards")?.let {
                        merged["standards"] = it
                    }
                }
                // test34: keys the server may strip never reset
                // local state on pull.
                for (key in listOf(
                    "routineLearning", "familyMessages",
                    "educationProgress", "fastingWindowMigrated",
                )) {
                    if (merged[key] == null) {
                        settingsMap?.get(key)?.let { merged[key] = it }
                    }
                }
                if (merged["fastingWindowMigrated"] == null &&
                    settingsMap != null) {
                    merged["fastingWindowMigrated"] = true
                }
                /* test74 (B73-02): every per-type notification
                   switch this phone set survives a pull whose
                   server settings predate the keys; an off switch
                   must never silently come back on. */
                val mergedAlarms = merged["alarms"].asObject()
                val localAlarms = settingsMap?.get("alarms").asObject()
                if (mergedAlarms != null && localAlarms != null) {
                    val filled = LinkedHashMap(mergedAlarms)
                    var filledAny = false
                    for (key in listOf(
                        "bypassSilentDnd", "twoHourAfterMealEnabled",
                        "lateFatProteinEnabled", "sickRecheckEnabled",
                        "ketoneRecheckEnabled", "highRecheckEnabled",
                        "staleGlucoseEnabled", "confirmInsulinEnabled",
                        "familyMessageNotifEnabled",
                        "appUpdateNotifEnabled",
                        "titrationNotifEnabled", "adviceNotifEnabled",
                    )) {
                        if (filled[key] == null &&
                            localAlarms[key] != null) {
                            filled[key] = localAlarms[key]
                            filledAny = true
                        }
                    }
                    if (filledAny) merged["alarms"] = filled
                }
                // test34: a local AI-consent revocation is never
                // undone by a pull bringing aiEnabled=true back.
                val localLearning = settingsMap?.get("learning")
                    .asObject()
                if (localLearning?.get("aiEnabled") == false) {
                    val mergedLearning = merged["learning"].asObject()
                    if (mergedLearning != null) {
                        merged["learning"] =
                            LinkedHashMap(mergedLearning).apply {
                                put("aiEnabled", false)
                                remove("aiAnalysis")
                            }
                    }
                }
                store.saveSettings(
                    merged, serverUpdatedAt,
                    "همگام‌سازی با سرور", doctorConfirmed = false,
                    before = settingsMap,
                )
                settingsMap = merged
                settingsUpdatedAt = serverUpdatedAt
                settings = settingsFromMap(merged)
                changed = true
            }
        }
        remoteEditConflictCount = editConflicts
        /* test46: family messages ride a dedicated path, not only
           the settings blob. Both directions were stored on the
           server and both phones synced every 15s, yet neither
           recipient saw the message; delivery must not depend on
           settings adoption/parsing. Merge settings copy, the
           top-level getState copy, and a direct getFamilyMessages
           pull for this phone's role, then notify recipients. */
        val directOutcome = runCatching {
            sync.callRead(
                "getFamilyMessages",
                if (familyRoleExplicit) {
                    mapOf("role" to familyDeviceRole.wire)
                } else emptyMap(),
            )
        }.getOrNull()
        applyFamilyMeta(firstPage)
        applyFamilyMeta(
            (directOutcome as? ActionOutcome.Answered)?.result)
        val directMessages =
            (directOutcome as? ActionOutcome.Answered)
                ?.result?.list("familyMessages")
                ?.mapNotNull { familyMessageFromMap(it.asObject()) }
                .orEmpty()
        val serverMessages = (
            serverSettings?.list("familyMessages")
                ?.mapNotNull { familyMessageFromMap(it.asObject()) }
                .orEmpty() +
            result.list("familyMessages")
                ?.mapNotNull { familyMessageFromMap(it.asObject()) }
                .orEmpty() +
            directMessages
        )
        if (serverMessages.isNotEmpty()) {
            val mergedMsgs = mergeFamilyMessages(familyMessages, serverMessages)
            if (mergedMsgs != familyMessages) {
                familyMessages = mergedMsgs
                persistFamilyState()
                changed = true
            }
            // test36: notify even when the pull brought no change
            // (message already added locally by sendFamilyMessage).
            notifyNewFamilyMessagesIfNeeded()
            settingsMap?.let { cur ->
                val updatedMap = LinkedHashMap(cur)
                updatedMap["familyMessages"] = familyMessages.map(::familyMessageToMap)
                settingsMap = updatedMap
            }
        }
        // Merge per-person education progress strictly by profileKey (never leak across roles/devices)
        val serverEduRaw = result.obj("educationProgress")
            ?: serverSettings?.obj("educationProgress")
        val serverEdu = educationProgressMapFromWire(serverEduRaw)
        if (serverEdu.isNotEmpty()) {
            val mergedEdu = mergeEducationProgressMaps(educationProfiles, serverEdu)
            if (mergedEdu != educationProfiles) {
                educationProfiles = mergedEdu
                persistEducationProfiles()
                applyActiveEducationProfile()
                changed = true
            }
        }
        return if (incompleteFa != null) PullResult(
            false, recordCount = serverEntries.size,
            errorFa = incompleteFa, editConflicts = editConflicts,
            reconciled = reconciled, changed = changed,
        ) else PullResult(
            true, recordCount = serverEntries.size,
            editConflicts = editConflicts, reconciled = reconciled,
            changed = changed,
        )
    }

    private fun entriesConflict(local: StoredEntry, server: StoredEntry): Boolean =
        local.status != server.status ||
            local.deletedAtIso != server.deletedAtIso ||
            local.occurredAtIso != server.occurredAtIso ||
            local.payload["glucose"] != server.payload["glucose"] ||
            local.payload["finalUnits"] != server.payload["finalUnits"] ||
            local.payload["actualUnits"] != server.payload["actualUnits"] ||
            local.payload["basalUnits"] != server.payload["basalUnits"]

    /** Quiet live foreground refresh (called on resume, reconnect & every ~120s while open). */
    fun refreshFromServerQuietly() {
        if (quietSyncInFlight) return
        if (syncConfig.endpoint.isBlank() || secrets.readToken() !is SecretRead.Present) return
        quietSyncInFlight = true
        scope.launch {
            try {
                if (!loaded) reload()
                syncNowInternal(pull = true, quiet = true)
            } finally {
                quietSyncInFlight = false
            }
        }
    }

    fun setNetworkOnline(online: Boolean) {
        if (networkOnline == online) return
        networkOnline = online
        refreshAll()
    }

    fun onNetworkRestored() {
        networkOnline = true
        platform.enqueueSyncWork()
        refreshFromServerQuietly()
        refreshAll()
    }

    private fun applyFamilyMeta(result: Map<String, Any?>?) {
        if (result == null) return
        result.obj("familyPresence")?.let { raw ->
            val counts = listOf(
                FamilyDeviceRole.MOTHER, FamilyDeviceRole.FATHER,
                FamilyDeviceRole.CHILD,
            ).associateWith { role ->
                raw.obj(role.wire)?.num("count")?.toInt() ?: 0
            }
            familyPresence = FamilyPresence(counts, known = true)
        }
        val own = FamilyDeviceRole.fromWire(result.str("ownFamilyRole"))
            ?.takeIf { it != FamilyDeviceRole.ALL }
        if (own != null && (!familyRoleExplicit || own != familyDeviceRole)) {
            // Server-bound role is authoritative and fixed.
            familyDeviceRole = own
            familyRoleExplicit = true
            applyActiveEducationProfile()
            persistFamilyState()
        }
    }

    private suspend fun loadFamilyState() {
        val roleRaw = prefs.blob(FAMILY_ROLE_KEY)
        /* test46: the paired device name is the phone's identity
           (a role word). If a wrong role was stored earlier, the
           name wins and fixes it automatically; otherwise the
           stored choice stands. */
        val inferredRole =
            FamilyDeviceRole.inferFromDeviceName(syncConfig.deviceName)
        /* test49: an explicit stored choice wins; the device
           name only fills an unset role. */
        familyRoleExplicit = FamilyDeviceRole.fromWire(roleRaw) != null ||
            inferredRole != null
        familyDeviceRole = FamilyDeviceRole.fromWire(roleRaw)
            ?: inferredRole
            ?: FamilyDeviceRole.MOTHER
        val notifiedRaw = prefs.blob(FAMILY_NOTIFIED_KEY)
        notifiedFamilyMsgIds = notifiedRaw
            ?.split('\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toMutableSet()
            ?: mutableSetOf()
        val storedMsgs = prefs.blob(FAMILY_MSG_KEY)
            ?.let { runCatching { Json.parseOrNull(it) }.getOrNull() }
            ?.let { it as? List<*> }
            ?.mapNotNull { familyMessageFromMap(it.asObject()) }
            .orEmpty()
        val settingsMsgs = settingsMap?.list("familyMessages")
            ?.mapNotNull { familyMessageFromMap(it.asObject()) }
            .orEmpty()
        familyMessages = mergeFamilyMessages(storedMsgs, settingsMsgs)
        notifyNewFamilyMessagesIfNeeded()
    }

    private fun persistFamilyState() {
        val encodedMsgs = Json.stringify(familyMessages.map(::familyMessageToMap))
        val encodedNotified = notifiedFamilyMsgIds.toList().takeLast(500).joinToString("\n")
        scope.launch {
            if (familyRoleExplicit) prefs.putBlob(FAMILY_ROLE_KEY, familyDeviceRole.wire)
            prefs.putBlob(FAMILY_MSG_KEY, encodedMsgs)
            prefs.putBlob(FAMILY_NOTIFIED_KEY, encodedNotified)
        }
    }

    private fun notifyNewFamilyMessagesIfNeeded() {
        var changed = false
        for (msg in familyMessages) {
            /* test46: strict recipient-only delivery. A message
               for Mother never cards/notifies on Father's phone
               (and vice versa); any stale notification from the
               old generic heads-up is cancelled here. */
            if (!isFamilyMessageRecipient(
                    msg, familyDeviceRole, familyRoleExplicit,
                    syncConfig.deviceId)) {
                platform.cancelFamilyMessage(msg.id)
                continue
            }
            /* Notified key carries this phone's role, so fixing a
               wrong role re-notifies unread messages instead of
               the old mark silencing them forever. */
            val key = msg.id + "|" + familyDeviceRole.wire
            if (key !in notifiedFamilyMsgIds) {
                notifiedFamilyMsgIds += key
                changed = true
                /* test65: family-message switch; marking seen
                   above keeps re-enabling flood-free. */
                if (settings.alarms.familyMessageNotifEnabled) {
                    platform.notifyFamilyMessage(
                        msg.id, "پیام از ${msg.senderLabelFa}",
                        msg.bodyFa)
                }
            }
        }
        if (changed) persistFamilyState()
    }

    fun setFamilyDeviceRole(roleWire: String) {
        if (familyRoleExplicit) return // test61: fixed once chosen/bound
        val role = FamilyDeviceRole.fromWire(roleWire) ?: return
        if (role == FamilyDeviceRole.ALL) return
        familyDeviceRole = role
        familyRoleExplicit = true
        applyActiveEducationProfile()
        persistFamilyState()
        /* test46: unread messages for the corrected role must
           arrive now, not stay silenced by the old role. */
        notifyNewFamilyMessagesIfNeeded()
        refreshAll()
    }

    /**
     * test41: family messages are open to everyone, no manager PIN.
     * Sending uses the server's direct sendFamilyMessage action
     * (device-token auth only); the server stamps the sender device
     * id itself. Offline, the message is queued (idempotent by id)
     * and flushes when the connection returns.
     */
    fun sendFamilyMessage(
        targetRoleWire: String, bodyFa: String, replyToId: String? = null,
    ) {
        val clean = bodyFa.trim()
        if (clean.isEmpty()) {
            update {
                it.copy(familyMessages = it.familyMessages.copy(
                    errorFa = "متن پیام را بنویس.", savedFa = null,
                ))
            }
            return
        }
        /* test48: an invalid target is an error, never a silent
           redirect to Mother (or broadcast). Draft is kept. */
        val target = FamilyDeviceRole.fromWire(targetRoleWire)
        if (target == null) {
            update {
                it.copy(familyMessages = it.familyMessages.copy(
                    draftFa = clean,
                    errorFa = "گیرنده پیام درست انتخاب نشده؛ دوباره انتخاب کن.",
                    savedFa = null,
                ))
            }
            return
        }
        if (!familyRoleExplicit) {
            update {
                it.copy(familyMessages = it.familyMessages.copy(
                    draftFa = clean,
                    errorFa = "اول نقش این گوشی را یک بار انتخاب کن؛ بعد ثابت می‌ماند.",
                    savedFa = null,
                ))
            }
            return
        }
        if (!familyPresence.canSendTo(target, familyDeviceRole, true)) {
            update {
                it.copy(familyMessages = it.familyMessages.copy(
                    draftFa = clean,
                    errorFa = "گوشی فعالی برای این گیرنده نیست؛ پیام ارسال نشد.",
                    savedFa = null,
                ))
            }
            return
        }
        val original = replyToId?.let { id ->
            familyMessages.firstOrNull { it.id == id }
        }
        if (replyToId != null && (original == null ||
                original.senderRole != target ||
                original.isOwn(syncConfig.deviceId))) {
            update {
                it.copy(familyMessages = it.familyMessages.copy(
                    draftFa = clean,
                    errorFa = "پیام اصلی برای پاسخ پیدا نشد؛ دوباره پاسخ بده.",
                    savedFa = null,
                ))
            }
            return
        }
        update {
            it.copy(familyMessages = it.familyMessages.copy(
                draftFa = clean, errorFa = null, savedFa = null,
            ))
        }
        val msg = FamilyMessage(
            id = idGen(),
            targetRole = target,
            bodyFa = clean.take(ir.ckar.diabetesapp.domain.MAX_FAMILY_MESSAGE_LENGTH),
            createdAtMs = now(),
            senderLabelFa = familyDeviceRole.labelFa,
            senderDeviceId = syncConfig.deviceId ?: "local-device",
            senderRole = familyDeviceRole,
            replyToId = replyToId,
        )
        familyMessages = mergeFamilyMessages(listOf(msg), familyMessages)
        persistFamilyState()
        launchBusy {
            val prevMap = settingsMap ?: settingsToMap(settings, null)
            val nextMap = LinkedHashMap(prevMap)
            nextMap["familyMessages"] = familyMessages.map(::familyMessageToMap)
            settingsMap = nextMap
            val paired = syncConfig.endpoint.isNotBlank() &&
                secrets.readToken() is SecretRead.Present
            var sent = false
            var queued = false
            if (!paired) {
                /* test47: durable outbox even before pairing; it
                   sends after pairing via the sync worker. */
                val args = mapOf<String, Any?>(
                    "id" to msg.id,
                    "targetRole" to target.wire,
                    "bodyFa" to msg.bodyFa,
                    "createdAtMs" to msg.createdAtMs,
                    "senderLabelFa" to msg.senderLabelFa,
                    "senderDeviceId" to msg.senderDeviceId,
                    "senderRole" to familyDeviceRole.wire,
                    "replyToId" to replyToId,
                    "clientMutationId" to msg.id,
                )
                queued = runCatching {
                    sync.enqueue("sendFamilyMessage", args, null)
                }.getOrNull() != null
                if (queued) platform.enqueueSyncWork()
            }
            if (paired) {
                val args = mapOf<String, Any?>(
                    "id" to msg.id,
                    "targetRole" to target.wire,
                    "bodyFa" to msg.bodyFa,
                    "createdAtMs" to msg.createdAtMs,
                    "senderLabelFa" to msg.senderLabelFa,
                    "senderDeviceId" to msg.senderDeviceId,
                    "senderRole" to familyDeviceRole.wire,
                    "replyToId" to replyToId,
                )
                val r = runCatching {
                    sync.callRead("sendFamilyMessage", args)
                }.getOrNull()
                if (r is ActionOutcome.Answered && r.result["ok"] == true) {
                    mergeFamilyServerResult(r.result)
                    sent = true
                } else if (r is ActionOutcome.Answered) {
                    // Definite server rejection: never queue for a
                    // later surprise send; draft/status stay honest.
                    queued = false
                } else {
                    // Offline: queue it; server dedups by message id.
                    val q = runCatching {
                        sync.enqueue(
                            "sendFamilyMessage",
                            args + ("clientMutationId" to msg.id),
                            null,
                        )
                    }.getOrNull()
                    queued = q != null
                    if (queued) platform.enqueueSyncWork()
                }
            }
            val statusMsg = when {
                sent -> "پیام برای ${target.labelFa} ارسال شد."
                queued -> "پیام ثبت شد؛ اینترنت که برگشت خودش ارسال می‌شود."
                else -> "پیام ارسال نشد و در صف هم نرفت؛ متن پیام " +
                    "سر جایش ماند، دوباره بفرست."
            }
            runCatching {
                store.saveSettings(
                    nextMap, settingsUpdatedAt ?: isoOf(now()),
                    "ارسال پیام خانواده", doctorConfirmed = false,
                    before = prevMap,
                )
            }
            if (sent) {
                runCatching { pullServerStateLocked() }
            }
            // test36: sender phone gets card + notification for
            // ALL / own-role messages immediately after sending.
            notifyNewFamilyMessagesIfNeeded()
            if (sent || queued) familyReplyToId = null
            update {
                it.copy(familyMessages = it.familyMessages.copy(
                    targetRoleWire = target.wire,
                    /* test49: draft clears only after a durable
                       send/queue, never on a lost message. */
                    draftFa = if (sent || queued) "" else clean,
                    errorFa = if (sent || queued) null else statusMsg,
                    savedFa = if (sent || queued) statusMsg else null,
                ))
            }
            refreshAll()
        }
    }

    /** Merge a send/ack answer: union of messages + read receipts,
     * fresh CAS stamp, senderDeviceId preserved (test36/test40). */
    private fun mergeFamilyServerResult(result: Map<String, Any?>) {
        applyFamilyMeta(result)
        val serverMessages = result.list("familyMessages")
            ?.mapNotNull { familyMessageFromMap(it.asObject()) }
            .orEmpty()
        if (serverMessages.isNotEmpty()) {
            familyMessages = mergeFamilyMessages(familyMessages, serverMessages)
            persistFamilyState()
            settingsMap?.let { cur ->
                val updatedMap = LinkedHashMap(cur)
                updatedMap["familyMessages"] =
                    familyMessages.map(::familyMessageToMap)
                settingsMap = updatedMap
            }
        }
        /* test49: a message/ack answer must not advance the
           settings CAS stamp without loading that settings
           version — the next pull would skip a doctor-order
           change and this phone would dose with the old
           coefficient. Messages merge; the stamp stays. */
    }

    fun replyFamilyMessage(messageId: String) {
        val msg = familyMessages.firstOrNull { it.id == messageId }
            ?: return
        val sender = msg.senderRole ?: return
        if (msg.isOwn(syncConfig.deviceId)) return
        familyReplyToId = messageId
        update {
            it.copy(familyMessages = it.familyMessages.copy(
                targetRoleWire = sender.wire,
                replyToId = messageId,
                replyToBodyFa = msg.bodyFa,
                replyToSenderLabelFa = msg.senderLabelFa,
                errorFa = null, savedFa = null,
            ))
        }
        navigate(Destination.FAMILY_MESSAGES)
    }

    fun ackFamilyMessage(messageId: String) {
        platform.cancelFamilyMessage(messageId)
        val nowMs = now()
        // test30: «دیدم» must always close a displayed card, even
        // if it was sent from this phone or the role changed after
        // it rendered. Receipt still records this device role.
        // test40: an ALL message sent from this phone could never
        // be acked (target ALL != own role), so its card stayed
        // forever; ALL and own-role messages always mark read.
        val updated = familyMessages.map { m ->
            if (m.id == messageId &&
                !m.isOwn(syncConfig.deviceId) &&
                !m.isReadBy(familyDeviceRole, syncConfig.deviceId) &&
                m.isForRole(familyDeviceRole)) {
                m.markRead(familyDeviceRole, nowMs, syncConfig.deviceId)
            } else m
        }
        if (updated == familyMessages) return
        familyMessages = updated
        persistFamilyState()
        refreshAll()
        scope.launch {
            val prevMap = settingsMap ?: settingsToMap(settings, null)
            val nextMap = LinkedHashMap(prevMap)
            nextMap["familyMessages"] = familyMessages.map(::familyMessageToMap)
            settingsMap = nextMap
            runCatching {
                store.saveSettings(
                    nextMap, settingsUpdatedAt ?: isoOf(now()),
                    "تأیید اینکه پیام خانواده را دیده‌اید", doctorConfirmed = false,
                    before = prevMap,
                )
            }
            // test41: the receipt goes to the server PIN-free via the
            // direct ackFamilyMessage action; offline it is queued
            // (idempotent) instead of waiting for a manager save.
            val pairedAck = syncConfig.endpoint.isNotBlank() &&
                secrets.readToken() is SecretRead.Present
            // Without an explicitly chosen role this phone must not
            // record a read receipt as «mother» by default; the card
            // still closes locally and the role picker is open in
            // «پیام خانواده» without a PIN.
            if (!pairedAck || !familyRoleExplicit) return@launch
            val args = mapOf<String, Any?>(
                "id" to messageId,
                "role" to familyDeviceRole.wire,
                "readAtMs" to nowMs,
            )
            val r = runCatching {
                sync.callRead("ackFamilyMessage", args)
            }.getOrNull()
            if (r is ActionOutcome.Answered && r.result["ok"] == true) {
                mergeFamilyServerResult(r.result)
                refreshAll()
            } else if (r !is ActionOutcome.Answered) {
                runCatching {
                    sync.enqueue(
                        "ackFamilyMessage",
                        args + ("clientMutationId" to
                            "ack-$messageId-${familyDeviceRole.wire}"),
                        null,
                    )
                }
            }
        }
    }

    /** WorkManager hook: blocking flush on the worker thread. */
    fun syncBlocking(): Boolean {
        var ok = false
        kotlinx.coroutines.runBlocking {
            if (!loaded) reload()
            ok = syncNowInternal(pull = true)
        }
        return ok
    }
    /** test35: bounded server pull before an alarm rings, so a
     *  glucose/injection logged on another phone cancels this
     *  phone's alarm/notification. Fail-safe: timeout/error returns
     *  false and the alarm still fires. */
    suspend fun preFireSync(timeoutMs: Long): Boolean {
        /* test47: load + pairing check inside the alarm deadline. */
        return kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            if (!loaded) reload()
            if (syncConfig.endpoint.isBlank() ||
                secrets.readToken() !is SecretRead.Present
            ) return@withTimeoutOrNull false
            // Bounded retry: if a foreground sync holds the mutex,
            // wait for it and pull again instead of ringing stale.
            var ok = syncNowInternal(pull = true, quiet = true)
            var waited = 0L
            while (!ok && waited < timeoutMs) {
                kotlinx.coroutines.delay(500)
                waited += 500
                ok = syncNowInternal(pull = true, quiet = true)
            }
            ok
        } ?: false
    }
    fun refreshAlarmsBlocking() {
        kotlinx.coroutines.runBlocking {
            if (!loaded) reload() else refreshAll()
        }
    }
    /** test48: bounded variant for the pre-fire path — an ordinary
     *  alarm must not wait unboundedly behind reconciliation. */
    fun refreshAlarmsBlocking(timeoutMs: Long) {
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                if (!loaded) reload() else refreshAll()
            }
        }
    }

    /* ---------- analysis (suggestion only) ---------- */
    fun requestAnalysis() {
        /* test65: viewing/requesting analysis needs no PIN. The
           local result always works; the server queue below only
           runs when AI consent is on (consent itself stays PIN). */
        val aiConsented =
            settingsMap?.obj("learning")?.get("aiEnabled") == true
        launchBusy {
            update {
                it.copy(analysis = it.analysis.copy(
                    statusFa = "تحلیل دارد آماده می‌شود…", busy = true,
                    errorFa = null,
                ))
            }
            val paired = syncConfig.endpoint.isNotBlank() &&
                secrets.readToken() is SecretRead.Present
            var resultFa: String? = null
            var statusFa = "تحلیل ساده روی همین گوشی آماده شد."
            var pendingNow = false
            if (paired && aiConsented) {
                // Real protocol: analyzePatterns only QUEUES the request;
                // the written result arrives later in settings.learning
                // .aiAnalysis via getState. Never claim it is ready now.
                val args = managerPin?.let { mapOf<String, Any?>("pin" to it) }
                    ?: emptyMap()
                when (val r = sync.callRead("analyzePatterns", args)) {
                    is ActionOutcome.Answered -> {
                        val msg = r.result.str("message")
                        if (r.result["ok"] == true) pendingNow = true
                        statusFa = if (r.result["ok"] == true) {
                            "درخواست تحلیل تازه ثبت شد (ساعت ${tehranTimeFa(now())})؛ تا آماده شدن آن، تحلیل ساده روی گوشی را می‌بینی."
                        } else {
                            msg ?: "درخواست تحلیل روی سرور ثبت نشد؛ تحلیل ساده روی گوشی آماده شد."
                        }
                        if (r.result["ok"] == true) pullServerStateLocked()
                    }
                    else -> statusFa =
                        "سرور جواب نداد؛ تحلیل ساده روی گوشی آماده شد."
                }
            }
            if (resultFa == null) {
                // test61: do NOT reuse reportUiState().summaryLinesFa here.
                // That contains the doctor table + food table + statistics
                // dump. Family analysis is a few plain sentences, separate
                // from the doctor report.
                val analysisDays = 14
                val nowMs = now()
                val stats = rangeStats(
                    logEntries(), nowMs - analysisDays * 86400000L, nowMs,
                    settings.dose.hypoThreshold,
                    settings.dose.ketoneThreshold,
                )
                resultFa = simpleAnalysisFa(
                    stats = stats,
                    days = analysisDays,
                    hasTitrationProposal = titrationProposals(
                        logEntries(), settings.dose,
                        settings.fixedCoefficient,
                        settings.doctorTitration, nowMs,
                    ).isNotEmpty(),
                )
            }
            update {
                it.copy(analysis = it.analysis.copy(
                    statusFa = statusFa, resultFa = resultFa, busy = false,
                    aiPending = pendingNow || it.analysis.aiPending,
                    errorFa = null,
                ))
            }
        }
    }

    /** Enable/disable server-assisted smart analysis with explicit manager consent. */
    fun setAiAnalysisEnabled(enabled: Boolean) {
        if (!managerSessionValid()) {
            pendingAfterUnlock = Destination.ANALYSIS
            navigate(Destination.MANAGER_PIN); return
        }
        if (!enabled) {
            revokeAndClearAnalysis(); return
        }
        launchBusy {
            val baseMap = settingsMap
                ?: settingsToMap(settings, null)
            val nextMap = LinkedHashMap(baseMap)
            val learnMap = LinkedHashMap(baseMap.obj("learning") ?: emptyMap())
            val consentIso = isoOf(now())
            learnMap["aiEnabled"] = true
            learnMap["aiConsentAt"] = consentIso
            nextMap["learning"] = learnMap
            persistManagerSettingsMap(
                next = settings,
                nextMap = nextMap,
                reasonFa = "موافقت مدیر با یادگیری و تحلیل هوشمند",
                doctorConfirmed = false,
                localSuccessFa = "تحلیل هوشمند با موافقت مدیر روی این گوشی فعال شد.",
                syncedSuccessFa = "تحلیل هوشمند با موافقت مدیر فعال و روی سرور ذخیره شد.",
                onError = { err ->
                    update { it.copy(analysis = it.analysis.copy(errorFa = err, messageFa = null)) }
                },
                onSuccess = { msg ->
                    val consentFa = formatJalaliFa(now(), false)
                    update {
                        it.copy(analysis = it.analysis.copy(
                            aiEnabled = true,
                            aiConsentAtFa = consentFa,
                            statusFa = "تحلیل هوشمند روشن است؛ نتیجه پس از درخواست همین‌جا می‌آید.",
                            messageFa = msg,
                            errorFa = null,
                        ))
                    }
                    refreshAll()
                },
            )
        }
    }

    /** test34: the three learning switches, manager-only.
     *  applyToDose needs enabled + doctorConfirmed. */
    fun setLearningSetting(field: String, enabled: Boolean) {
        if (!managerSessionValid()) {
            pendingAfterUnlock = Destination.ANALYSIS
            navigate(Destination.MANAGER_PIN); return
        }
        val cur = settings.learning
        val next = when (field) {
            "enabled" -> cur.copy(
                enabled = enabled,
                applyToDose = if (enabled) cur.applyToDose else false)
            "doctorConfirmed" -> cur.copy(
                doctorConfirmed = enabled,
                applyToDose = if (enabled) cur.applyToDose else false)
            "applyToDose" -> {
                if (enabled && !(cur.enabled && cur.doctorConfirmed)) {
                    update { it.copy(analysis = it.analysis.copy(
                        errorFa = "اول یادگیری را روشن کن و تأیید پزشک را ثبت کن؛ بعد این گزینه روشن می‌شود.",
                    )) }
                    return
                }
                cur.copy(applyToDose = enabled)
            }
            else -> return
        }
        launchBusy {
            val baseMap = settingsMap ?: settingsToMap(settings, null)
            val nextMap = LinkedHashMap(baseMap)
            val learnMap = LinkedHashMap(
                baseMap.obj("learning") ?: emptyMap())
            learnMap["enabled"] = next.enabled
            learnMap["doctorConfirmed"] = next.doctorConfirmed
            learnMap["applyToDose"] = next.applyToDose
            nextMap["learning"] = learnMap
            val nextSettings = settings.copy(learning = next)
            persistManagerSettingsMap(
                next = nextSettings,
                nextMap = nextMap,
                reasonFa = "تغییر تنظیم یادگیری",
                doctorConfirmed = false,
                localSuccessFa = "تنظیم یادگیری روی این گوشی ذخیره شد.",
                syncedSuccessFa = "تنظیم یادگیری ذخیره و روی سرور ثبت شد.",
                onError = { err ->
                    update { it.copy(analysis =
                        it.analysis.copy(errorFa = err)) }
                },
                onSuccess = { msg ->
                    update { it.copy(analysis = it.analysis.copy(
                        messageFa = msg, errorFa = null)) }
                    refreshAll()
                },
            )
        }
    }

    /** Accept-for-doctor / reject one analysis suggestion. Stored
     *  via manager PIN updateSettings; never applied to any dose. */
    fun decideAnalysisSuggestion(id: String, accepted: Boolean) {
        if (!managerSessionValid()) {
            pendingAfterUnlock = Destination.ANALYSIS
            navigate(Destination.MANAGER_PIN); return
        }
        launchBusy {
            val baseMap = settingsMap ?: return@launchBusy
            val learnMap = LinkedHashMap(
                baseMap.obj("learning") ?: emptyMap())
            val analysis = LinkedHashMap(
                learnMap["aiAnalysis"].asObject() ?: emptyMap())
            val suggestions = (analysis["suggestions"] as? List<*>)
                ?.mapNotNull { it.asObject() }
                ?.map { m ->
                    val copy = LinkedHashMap(m)
                    if (copy["id"]?.toString() == id) {
                        copy["status"] =
                            if (accepted) "accepted" else "rejected"
                    }
                    copy
                } ?: emptyList()
            analysis["suggestions"] = suggestions
            learnMap["aiAnalysis"] = analysis
            val nextMap = LinkedHashMap(baseMap)
            nextMap["learning"] = learnMap
            persistManagerSettingsMap(
                next = settings,
                nextMap = nextMap,
                reasonFa = "تصمیم مدیر درباره پیشنهاد تحلیل",
                doctorConfirmed = false,
                localSuccessFa = if (accepted)
                    "ثبت شد: با پزشک مطرح می‌کنم. دوز عوض نشد."
                else "پیشنهاد رد شد. دوز عوض نشد.",
                syncedSuccessFa = if (accepted)
                    "ثبت شد: با پزشک مطرح می‌کنم. دوز عوض نشد."
                else "پیشنهاد رد شد. دوز عوض نشد.",
                onError = { err ->
                    update { it.copy(analysis =
                        it.analysis.copy(errorFa = err)) }
                },
                onSuccess = { msg ->
                    update { it.copy(analysis = it.analysis.copy(
                        messageFa = msg, errorFa = null)) }
                    refreshAll()
                },
            )
        }
    }

    /** Revoke consent, clear local analysis immediately, and request server clear. */
    fun revokeAndClearAnalysis() {
        if (!managerSessionValid()) {
            pendingAfterUnlock = Destination.ANALYSIS
            navigate(Destination.MANAGER_PIN); return
        }
        launchBusy {
            val baseMap = settingsMap ?: settingsToMap(settings, null)
            val nextMap = LinkedHashMap(baseMap)
            val learnMap = LinkedHashMap(baseMap.obj("learning") ?: emptyMap())
            learnMap["aiEnabled"] = false
            learnMap["aiConsentAt"] = null
            learnMap["aiPending"] = null
            learnMap["aiAnalysis"] = null
            nextMap["learning"] = learnMap

            // Clear local copy first so revoked analysis never stays visible.
            settingsMap = nextMap
            store.saveSettings(
                nextMap, settingsUpdatedAt ?: isoOf(now()),
                "لغو موافقت مدیر و پاک کردن تحلیل هوشمند",
                doctorConfirmed = false,
                before = baseMap,
            )
            val counts = runCatching { sync.queueCounts() }.getOrDefault(0 to 0)
            queuePending = counts.first; queueFailed = counts.second
            val paired = syncConfig.endpoint.isNotBlank() &&
                secrets.readToken() is SecretRead.Present
            var msg = "موافقت لغو شد و تحلیل روی گوشی پاک شد؛ ولی روی سرور هنوز پاک نشده است. وقتی اینترنت برگشت، مدیر با رمز دوباره «قطع رضایت» را بزند تا روی سرور هم پاک شود."
            if (paired) {
                when (val r = sync.callPinWrite(
                    "updateSettings",
                    updateSettingsArgs(
                        nextMap, managerPin!!,
                        "لغو موافقت مدیر و پاک کردن تحلیل هوشمند",
                        doctorConfirmed = false,
                        expectedSettingsUpdatedAt = settingsUpdatedAt,
                    ),
                )) {
                    is ActionOutcome.Answered -> {
                        if (r.result["ok"] == true) {
                            settingsStampAfterSave(r.result, null)?.let {
                                settingsUpdatedAt = it
                            }
                            msg = "موافقت لغو شد. تحلیل روی گوشی پاک شد و روی سرور هم ثبت شد."
                        }
                    }
                    else -> Unit // Local clear already done.
                }
            }
            update {
                it.copy(
                    analysis = AnalysisUiState(
                        statusFa = "موافقت لغو شد و تحلیل هوشمند خاموش است.",
                        resultFa = null,
                        busy = false,
                        aiEnabled = false,
                        aiConsentAtFa = null,
                        aiPending = false,
                        messageFa = msg,
                        errorFa = null,
                    ),
                )
            }
            refreshAll()
        }
    }

    /* ---------- education tracking & contextual links ---------- */
    private fun currentEducationProfileKey(): String =
        educationProfileKey(familyDeviceRole, syncConfig.deviceId)

    private fun currentEducationProgress(): PersonalEducationProgress {
        val key = currentEducationProfileKey()
        return educationProfiles[key] ?: emptyEducationProgress(familyDeviceRole, syncConfig.deviceId)
    }

    private fun applyActiveEducationProfile() {
        val active = currentEducationProgress()
        educationReadIds = active.readLessonIds
        tipIndex = active.tipIndex
        tipNextAtMs = active.tipNextAtMs
        tipReadDayKey = active.tipReadDayKey
        tipReadIndices = active.tipReadIndices
        tipCycleSeenIndices = active.tipCycleSeenIndices
        tipLastShownIndex = active.tipLastShownIndex
        if (tipProfileKey != active.profileKey) {
            // New person/device profile: pick its own next tip.
            tipProfileKey = active.profileKey
            tipShownIndex = null
            tipShownContextKey = null
        }
    }

    private suspend fun loadEducationProgress() {
        // Synchronous mirror first: it holds the latest tip
        // rotation even if the process died before DataStore wrote.
        val storedMap = (prefs.blobSync(EDUCATION_PROFILES_KEY)
            ?: prefs.blob(EDUCATION_PROFILES_KEY))
            ?.let { runCatching { Json.parseOrNull(it) }.getOrNull() }
            ?.asObject()
        educationProfiles = educationProgressMapFromWire(storedMap)
        val storedLegacy = prefs.blob(EDUCATION_LEGACY_KEY)
            ?.let { runCatching { Json.parseOrNull(it) }.getOrNull() }
            ?.let { it as? List<*> }
            ?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
            ?.toSet()
            .orEmpty()
        legacyUnattributedLessonIds = storedLegacy
        val migrated = prefs.blob(EDUCATION_MIGRATED_KEY) == "1"
        if (!migrated) {
            val legacyRows = runCatching { store.educationRead() }.getOrDefault(emptyList())
            val migration = migrateLegacySharedEducation(legacyRows)
            legacyUnattributedLessonIds = legacyUnattributedLessonIds + migration.unattributedLessonIds
            legacyEducationNoteFa = migration.noteFa
            prefs.putBlob(
                EDUCATION_LEGACY_KEY,
                Json.stringify(legacyUnattributedLessonIds.sorted()),
            )
            prefs.putBlob(EDUCATION_MIGRATED_KEY, "1")
        } else {
            legacyEducationNoteFa = if (legacyUnattributedLessonIds.isEmpty()) null
            else "چند درس در نسخه قبل ثبت شده بود، ولی معلوم نبود کی خوانده. برای همین برای کسی خودکار تیک نخورد."
        }
        applyActiveEducationProfile()
        // test37: no blind counter rotation on entry. The tip
        // shown last time was recorded synchronously when shown,
        // so selection on this fresh entry moves to the next tip
        // in the contextual cycle.
    }

    private suspend fun persistEducationProfiles() {
        val encoded = Json.stringify(
            educationProgressMapToWire(educationProfiles))
        prefs.putBlobSync(EDUCATION_PROFILES_KEY, encoded)
        prefs.putBlob(EDUCATION_PROFILES_KEY, encoded)
    }

    fun openLesson(lessonId: String) {
        highlightedLessonId = lessonId
        navigate(Destination.EDUCATION)
        refreshAll()
    }

    fun markLessonRead(lessonId: String) {
        val nowMs = now()
        val current = currentEducationProgress()
        if (lessonId in current.readLessonIds) return
        val updated = markProfileLessonRead(current, lessonId, nowMs)
        educationProfiles = educationProfiles + (updated.profileKey to updated)
        educationReadIds = updated.readLessonIds
        update {
            it.copy(education = EducationUiState(
                readIds = educationReadIds,
                highlightedLessonId = highlightedLessonId,
                profileLabelFa = familyDeviceRole.labelFa,
                legacyUnattributedCount = legacyUnattributedLessonIds.size,
                legacyNoteFa = legacyEducationNoteFa,
            ))
        }
        launchBusy {
            persistEducationProfiles()
            // Legacy compat mirror only (reload reads exclusively from per-profile store after migration).
            store.markEducationRead(lessonId)
            sync.enqueue(
                "markEducation",
                mapOf(
                    "cardId" to lessonId,
                    "kind" to "lesson",
                    "profileKey" to updated.profileKey,
                    "role" to updated.roleWire,
                    "deviceId" to updated.deviceId,
                    "readAt" to isoOf(nowMs),
                ),
                localEntry = null,
            )
            val counts = runCatching { sync.queueCounts() }.getOrDefault(0 to 0)
            queuePending = counts.first; queueFailed = counts.second
            platform.enqueueSyncWork()
            if (syncConfig.endpoint.isNotBlank() && secrets.readToken() is SecretRead.Present) {
                syncNowInternal(pull = false)
            }
            refreshAll()
        }
    }

    /* ---------- backup / restore / migration ---------- */
    fun exportBackup() {
        launchBusy {
            val json = buildBackupJson(
                exportedAtIso = isoOf(now()),
                settings = settingsMap,
                entries = entries.map { it.toWireMap() },
                customFoods = store.customFoods(),
                unknownFoods = store.unknownFoods(),
                favorites = store.favorites(),
                usualMeals = store.usualMeals(),
                educationRead = store.educationRead(),
                educationProgress =
                    educationProgressMapToWire(educationProfiles),
            )
            _effects.tryEmit(AppEffect.SaveTextFile(
                fileName = "ckar-diabetes-backup.json",
                mimeType = "application/json", content = json,
            ))
            update {
                it.copy(backupMessageFa =
                    "جای ذخیره فایل پشتیبان را انتخاب کن. توکن و آدرس سرور داخل فایل نیست. اگر لغو کنی، فایلی ساخته نمی‌شود.")
            }
        }
    }
    fun importBackup() {
        if (!managerSessionValid()) {
            pendingAfterUnlock = Destination.BACKUP
            migrationImportAfterUnlock = true
            navigate(Destination.MANAGER_PIN); return
        }
        _effects.tryEmit(AppEffect.PickBackupFile)
    }
    /** Apply settings that came inside a backup file: manager-only,
     *  explicit tap, doctor flags were stripped by planRestore. */
    fun applyBackupSettings() {
        launchBusy {
            if (!managerSessionValid()) {
                pendingAfterUnlock = Destination.BACKUP
                navigate(Destination.MANAGER_PIN); return@launchBusy
            }
            val candidate = backupSettingsCandidate ?: run {
                update { it.copy(backupMessageFa =
                    "تنظیماتی برای اعمال از بکاپ نیست. اول فایل پشتیبان را برگردان.") }
                return@launchBusy
            }
            val merged = LinkedHashMap(candidate)
            for (key in listOf(
                "doctorTitration", "standards",
                "routineLearning", "familyMessages",
                "educationProgress", "fastingWindowMigrated",
            )) {
                if (merged[key] == null) {
                    settingsMap?.get(key)?.let { merged[key] = it }
                }
            }
            val mergedAlarms = merged["alarms"].asObject()
            val localAlarms = settingsMap?.get("alarms").asObject()
            if (mergedAlarms != null && localAlarms != null &&
                mergedAlarms["bypassSilentDnd"] == null &&
                localAlarms["bypassSilentDnd"] != null
            ) {
                merged["alarms"] = LinkedHashMap(mergedAlarms).apply {
                    put("bypassSilentDnd", localAlarms["bypassSilentDnd"])
                }
            }
            store.saveSettings(merged, isoOf(now()),
                "اعمال تنظیمات فایل پشتیبان با تأیید مدیر",
                doctorConfirmed = false, before = settingsMap)
            settingsMap = merged; settings = settingsFromMap(merged)
            backupSettingsCandidate = null
            update { it.copy(backupSettingsAvailable = false,
                backupMessageFa = "تنظیمات فایل پشتیبان روی همین گوشی اعمال شد. برای سرور، مدیر باید دستور پزشک را ذخیره کند.") }
            refreshAll()
        }
    }
    fun onBackupFilePicked(content: String?) {
        if (!managerSessionValid()) {
            update { it.copy(backupMessageFa =
                "بازیابی پشتیبان فقط با رمز مدیر انجام می‌شود. چیزی عوض نشد.") }
            navigate(Destination.MANAGER_PIN)
            return
        }
        if (content == null) {
            update {
                it.copy(backupMessageFa = "فایلی انتخاب نشد. چیزی عوض نشد.")
            }
            return
        }
        launchBusy {
            if (content.length > 10_000_000) {
                update { it.copy(backupMessageFa =
                    "فایل پشتیبان خیلی بزرگ است و خوانده نشد. چیزی عوض نشد.") }
                return@launchBusy
            }
            val existingIds = entries.mapNotNull { it.clientMutationId }
                .toSet()
            val fingerprints = entries.map {
                entryFingerprint(it.toWireMap())
            }.toSet()
            val plan = planRestore(
                backupJson = content,
                existingClientMutationIds = existingIds,
                existingEntryFingerprints = fingerprints,
                existingCustomFoodKeys = store.customFoods()
                    .mapNotNull { it.str("clientKey") }.toSet(),
                existingUnknownFoodNames = store.unknownFoods()
                    .mapNotNull { it.str("name") }.toSet(),
                existingFavorites = store.favorites().toSet(),
                existingUsualMealNames = store.usualMeals()
                    .mapNotNull { it.str("name") }.toSet(),
                existingEducation = store.educationRead().toSet(),
                validateEntry = { e ->
                    val payload = e.obj("payload")
                    val kind = e.str("kind")
                    when {
                        payload?.bool("unverifiedImport") == true ->
                            "در فایل پشتیبان «تأییدنشده» علامت خورده بود"
                        kind == "meal" -> {
                            val g = payload?.num("glucose")
                            val fu = payload?.num("finalUnits")
                            val units = payload?.num("foodUnits")
                            when {
                                fu == null || fu < 0 || fu > 30 ->
                                    "دوز وعده نامعتبر است"
                                g != null && (g < 20 || g > 800) ->
                                    "قند وعده نامعتبر است"
                                units != null && (units < 0 || units > 30) ->
                                    "واحد غذای وعده نامعتبر است"
                                else -> null
                            }
                        }
                        kind == "basal" -> {
                            val b = payload?.num("basalUnits")
                                ?: payload?.num("units")
                            if (b == null || b <= 0 || b > 100) {
                                "دوز پایه نامعتبر است"
                            } else null
                        }
                        kind == "glucose" -> {
                            val g = payload?.num("glucose")
                            if (g == null || g < 20 || g > 800) {
                                "قند نامعتبر است"
                            } else null
                        }
                        else -> null
                    }
                },
            )
            if (plan.errorFa != null) {
                update { it.copy(backupMessageFa = plan.errorFa) }
                return@launchBusy
            }
            val rows = plan.entriesToImport.mapNotNull {
                storedEntryFromWire(it)
            }
            store.importBackupRows(
                rows, plan.customFoodsToImport, plan.unknownFoodsToImport,
                plan.favoritesToAdd, plan.usualMealsToImport,
                plan.educationToAdd,
            )
            // test70 S54-14: per-person education progress rides
            // the backup too; merge, never erase local profiles.
            val eduFromBackup = educationProgressMapFromWire(
                plan.educationProgressToMerge)
            if (eduFromBackup.isNotEmpty()) {
                educationProfiles = mergeEducationProgressMaps(
                    educationProfiles, eduFromBackup)
                persistEducationProfiles()
                applyActiveEducationProfile()
            }
            // Settings from file are NOT auto-applied: kept as a
            // candidate for the explicit manager button (PIN-gated).
            backupSettingsCandidate = plan.settingsCandidate
            entries = store.allEntries()
                .sortedByDescending { it.occurredAtMs }
            prefs.setMigrationDone()
            syncConfig = prefs.syncConfig()
            update {
                it.copy(
                    migrationWarningFa = null,
                    backupSettingsAvailable = plan.settingsCandidate != null,
                    backupMessageFa =
                        "${faNum(rows.size)} ثبت برگشت؛ ${faNum(plan.unverifiedCount)} تأییدنشده (در محاسبه دوز و یادگیری نیست)؛ ${faNum(plan.skippedDuplicate)} تکراری رد شد و ${faNum(plan.skippedInvalid)} نامعتبر وارد نشد. " +
                        "دفتر فعلی پاک نشد. تنظیمات داخل فایل خودکار اعمال نشد. اگر لازم است، مدیر از دستور پزشک بررسی و ذخیره کند.",
                )
            }
            refreshAll()
        }
    }
    fun migrationImportBackup() {
        navigate(Destination.BACKUP)
        importBackup()
    }
    fun migrationGoPairing() {
        // Pairing needs manager PIN; after unlock land on pairing.
        navigate(Destination.PAIRING)
    }
    fun migrationDismiss() {
        launchBusy {
            prefs.setMigrationDone()
            update { it.copy(migrationWarningFa = null) }
            refreshAll()
        }
    }

    companion object {
        private const val HYPO_KEY = "hypo-session-json"
        private const val DAILY_TIP_KEY = "daily-tip-dismissed-day"
        private const val SUGGESTION_FEEDBACK_KEY =
            "learning-suggestion-feedback-json"
        private const val TIP_INDEX_KEY = "daily-tip-index"
        private const val TIP_NEXT_AT_KEY = "daily-tip-next-at-ms"
        private const val TRANSIENT_NOTICE_KEY = "transient-notice-seen"
        private const val TITRATION_NOTICE_SEEN_KEY =
            "titration-notice-seen-keys"
        private const val UPDATE_NOTIFIED_KEY =
            "app-update-notified-version-code"
        private const val UPDATE_PENDING_KEY =
            "app-update-pending-version-code"
        private const val UPDATE_PENDING_SINCE_KEY =
            "app-update-pending-since-ms"
        private const val ROUTINE_STATE_KEY = "routine-learning-applied-state"
        private const val FAMILY_ROLE_KEY = "family-device-role"
        private const val FAMILY_MSG_KEY = "family-messages-json"
        private const val FAMILY_NOTIFIED_KEY = "family-messages-notified"
        private const val EDIT_BASES_KEY = "entry-edit-bases-json"
        private const val EDUCATION_PROFILES_KEY = "education-progress-by-profile-json"
        private const val EDUCATION_LEGACY_KEY = "education-legacy-unattributed-json"
        private const val EDUCATION_MIGRATED_KEY = "education-profile-migrated-v1"
    }
}
