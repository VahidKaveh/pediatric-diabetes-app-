package ir.ckar.diabetesapp.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.ProvidePageScrollKey
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.theme.Appearance
import ir.ckar.diabetesapp.ui.theme.LocalReduceMotion
import ir.ckar.diabetesapp.ui.screens.AppearanceScreen
import ir.ckar.diabetesapp.ui.screens.AlarmTimesScreen
import ir.ckar.diabetesapp.ui.screens.AlarmsPermissionsScreen
import ir.ckar.diabetesapp.ui.screens.AnalysisScreen
import ir.ckar.diabetesapp.ui.screens.BackupScreen
import ir.ckar.diabetesapp.ui.screens.BasalScreen
import ir.ckar.diabetesapp.ui.screens.ConfirmPendingScreen
import ir.ckar.diabetesapp.ui.screens.DoctorOrderScreen
import ir.ckar.diabetesapp.ui.screens.DoseResultScreen
import ir.ckar.diabetesapp.ui.screens.EmergencyEditScreen
import ir.ckar.diabetesapp.ui.screens.EmergencyScreen
import ir.ckar.diabetesapp.ui.screens.FamilyMessagesScreen
import ir.ckar.diabetesapp.ui.screens.GlucoseScreen
import ir.ckar.diabetesapp.ui.screens.HomeScreen
import ir.ckar.diabetesapp.ui.screens.HypoScreen
import ir.ckar.diabetesapp.ui.screens.LogEditScreen
import ir.ckar.diabetesapp.ui.screens.LogScreen
import ir.ckar.diabetesapp.ui.screens.ManagerMenuScreen
import ir.ckar.diabetesapp.ui.screens.ManagerPinScreen
import ir.ckar.diabetesapp.ui.screens.MealFoodScreen
import ir.ckar.diabetesapp.ui.screens.MealGlucoseScreen
import ir.ckar.diabetesapp.ui.screens.MoreScreen
import ir.ckar.diabetesapp.ui.screens.PairingScreen
import ir.ckar.diabetesapp.ui.screens.ReportScreen
import ir.ckar.diabetesapp.ui.screens.TitrationChangeScreen

enum class MealStep { FOOD, GLUCOSE_NEED, RESULT }

/** Whole-app presentation state, produced by the ViewModel/data layer. */
data class AppUiState(
    val destination: Destination = Destination.HOME,
    val mealStep: MealStep = MealStep.FOOD,
    val home: HomeUiState = HomeUiState(),
    val glucose: GlucoseUiState = GlucoseUiState(),
    val meal: MealUiState = MealUiState(),
    val glucoseNeed: GlucoseNeedUi = GlucoseNeedUi.NeedsFresh("قند تازه بگیر."),
    val mealGlucoseErrorFa: String? = null,
    val decision: DoseDecisionUi = DoseDecisionUi.Ask("حساب آماده نیست.", "مدیر"),
    val pendingDetailFa: String = "",
    val hypo: HypoUiState = HypoUiState(),
    val logEntries: List<LogEntryUi> = emptyList(),
    val logShowDeleted: Boolean = false,
    val logHasMore: Boolean = false,
    val logEditTitleFa: String = "",
    val logEditCurrentFa: String = "",
    val logEditErrorFa: String? = null,
    val logEditExplanationFa: String = "",
    val report: ReportUiState = ReportUiState(),
    val manager: ManagerUiState = ManagerUiState(),
    val doctorOrder: DoctorOrderUiState = DoctorOrderUiState(),
    val titrationChange: TitrationChangeUiState = TitrationChangeUiState(),
    val permissions: PermissionsUiState = PermissionsUiState(),
    val pairing: PairingUiState = PairingUiState(),
    val analysis: AnalysisUiState = AnalysisUiState(),
    val education: EducationUiState = EducationUiState(),
    val emergency: EmergencyUiState = EmergencyUiState(),
    val emergencyEdit: EmergencyEditUiState = EmergencyEditUiState(),
    val alarmTimes: AlarmTimesUiState = AlarmTimesUiState(),
    val backupMessageFa: String? = null,
    val backupSettingsAvailable: Boolean = false,
    val pendingWarningsFa: List<String> = emptyList(),
    val pendingDuplicateWarning: Boolean = false,
    val pendingProposedUnits: Double? = null,
    val pendingStoredDuplicateReason: String = "",
    val basalDetailFa: String = "",
    val basalSet: Boolean = false,
    val basalScheduledTime: String = "11:00",
    val familyMessages: FamilyMessagesUiState = FamilyMessagesUiState(),
    /** First-run legacy-data warning; null when resolved/dismissed. */
    val migrationWarningFa: String? = null,
    val busy: Boolean = false,
    /** Transient success/info message: Snackbar, auto-dismisses. */
    val noticeFa: String? = null,
    val todayInjectionsFa: List<String> = emptyList(),
    val injectionWarningFa: String? = null,
)

/** Every user action, implemented by the ViewModel/data layer. */
class AppCallbacks(
    val navigate: (Destination) -> Unit = {},
    val back: () -> Unit = {},
    val startMeal: (MealKind?) -> Unit = {},
    val selectMealKind: (MealKind) -> Unit = {},
    val saveGlucose: (String, List<String>, String?, String) -> Unit = { _, _, _, _ -> },
    val searchFood: (String) -> Unit = {},
    val selectCategory: (String?) -> Unit = {},
    val showMoreFoods: () -> Unit = {},
    val changeQuantity: (String, Double) -> Unit = { _, _ -> },
    val addCustomFood: (String, String, String, String, Boolean, Boolean) -> Unit =
        { _, _, _, _, _, _ -> },
    val mealContinue: () -> Unit = {},
    val submitMealGlucose: (String, String) -> Unit = { _, _ -> },
    val continueWithoutGlucose: (String) -> Unit = {},
    val wantFreshGlucose: () -> Unit = {},
    val saveLogEdit: (String, String, String) -> Unit = { _, _, _ -> },
    val injected: (String, String) -> Unit = { _, _ -> },
    val notInjected: () -> Unit = {},
    val deferPendingInsulin: () -> Unit = {},
    val installAppUpdate: () -> Unit = {},
    val setWarningsAck: (Boolean) -> Unit = {},
    val setMealContext: (Boolean, Boolean) -> Unit = { _, _ -> },
    val bedtimeSoon: () -> Unit = {},
    val saveNoInsulin: () -> Unit = {},
    val askDone: () -> Unit = {},
    val hypoGlucose: (String) -> Unit = {},
    val hypoTreatmentGiven: () -> Unit = {},
    val hypoCloseWithoutSaving: () -> Unit = {},
    val hypoDoneHome: () -> Unit = {},
    val toggleDeleted: (Boolean) -> Unit = {},
    val editEntry: (String) -> Unit = {},
    val deleteEntry: (String) -> Unit = {},
    val loadMoreLog: () -> Unit = {},
    val reportRange: (String) -> Unit = {},
    val sharePdf: () -> Unit = {},
    val shareCsv: () -> Unit = {},
    val saveReportToFile: () -> Unit = {},
    val callPhone: (String) -> Unit = {},
    val unlockManager: (String, String) -> Unit = { _, _ -> },
    val lockManager: () -> Unit = {},
    val saveDoctorOrder: (String, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    val applyTitration: (String) -> Unit = {},
    val requestNotifications: () -> Unit = {},
    val openExactAlarmSettings: () -> Unit = {},
    val openBatterySettings: () -> Unit = {},
    val testAlarm: () -> Unit = {},
    val pair: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    val syncNow: () -> Unit = {},
    val retryFailed: (String?, String) -> Unit = { _, _ -> },
    val deleteFailed: (String) -> Unit = {},
    val disconnect: () -> Unit = {},
    val requestAnalysis: () -> Unit = {},
    val setAiAnalysisEnabled: (Boolean) -> Unit = {},
    val revokeAndClearAnalysis: () -> Unit = {},
    val setLearningSetting: (String, Boolean) -> Unit = { _, _ -> },
    val decideAnalysisSuggestion: (String, Boolean) -> Unit =
        { _, _ -> },
    val markLessonRead: (String) -> Unit = {},
    val openLesson: (String) -> Unit = {},
    val exportBackup: () -> Unit = {},
    val importBackup: () -> Unit = {},
    val recordBasal: (Boolean) -> Unit = {},
    val migrationImportBackup: () -> Unit = {},
    val migrationGoPairing: () -> Unit = {},
    val migrationDismiss: () -> Unit = {},
    val dismissNotice: () -> Unit = {},
    val askSaveNoInsulin: () -> Unit = {},
    val applyBackupSettings: () -> Unit = {},
    val openFullScreenSettings: () -> Unit = {},
    val openDndSettings: () -> Unit = {},
    val dismissGlucoseAdvice: () -> Unit = {},
    val dismissDailyTip: () -> Unit = {},
    val mergeCorrectionWithFood: () -> Unit = {},
    val ketoneNoStrip: () -> Unit = {},
    val saveEmergencyCard: (String, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    val saveAlarmTimes: (AlarmTimesUiState) -> Unit = {},
    val setGlucoseManualTime: (String?) -> Unit = {},
    val setMealManualTime: (String?) -> Unit = {},
    val recordBasalWithTime: (Boolean, String?, String) -> Unit = { _, _, _ -> },
    val setFamilyDeviceRole: (String) -> Unit = {},
    val sendFamilyMessage: (String, String, String?) -> Unit = { _, _, _ -> },
    val ackFamilyMessage: (String) -> Unit = {},
    val replyFamilyMessage: (String) -> Unit = {},
    val suggestionFeedback: (String, Boolean) -> Unit = { _, _ -> },
    val pickFrequentFood: (String) -> Unit = {},
)


/**
 * App shell: four tabs with icon + Persian label (خانه/غذا/دفتر/بیشتر).
 * Manager and decision screens hide the tab bar so there is exactly
 * one way forward.
 *
 * First-run legacy-data warning: a collapsed accordion card at the
 * top (title + one-line summary, tap to read the full explanation)
 * with its three actions pinned in a sticky bar above the tab bar on
 * Home. The card can never again fill the screen and trap its
 * buttons half-visible.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiabetesApp(
    state: AppUiState,
    callbacks: AppCallbacks,
    appearance: Appearance = Appearance(),
    onAppearanceChange: (Appearance) -> Unit = {},
) {
    // System back goes to the parent page, never exits mid-decision,
    // and is never trapped on Home.
    BackHandler(enabled = state.destination != Destination.HOME) { callbacks.back() }
    val showTabs = state.destination in setOf(
        Destination.HOME, Destination.MEAL, Destination.LOG, Destination.MORE,
    ) && !(state.destination == Destination.MEAL && state.mealStep == MealStep.RESULT)
    val imeVisible = WindowInsets.isImeVisible
    val snackbarHostState = remember { SnackbarHostState() }
    // Decision screens show errors INLINE above the action buttons so
    // the sticky «زدم/نزدم» buttons are never covered by a Snackbar.
    val showInlineNoticeOnScreen =
        state.destination == Destination.RESULT ||
            state.destination == Destination.CONFIRM_PENDING ||
            (state.destination == Destination.MEAL && state.mealStep == MealStep.RESULT)
    val transientNotice = if (showInlineNoticeOnScreen) null else state.noticeFa
    LaunchedEffect(transientNotice) {
        if (transientNotice != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = transientNotice,
                actionLabel = "دیدم",
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            callbacks.dismissNotice()
        }
    }
    val showMigrationActions =
        state.migrationWarningFa != null && state.destination == Destination.HOME

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) { data -> androidx.compose.material3.Snackbar(snackbarData = data, shape = RoundedCornerShape(18.dp)) } },
        containerColor = MaterialTheme.colorScheme.background,
        // Bottom padding comes only from bottomBar; status-bar top
        // padding is kept. Default systemBars insets left a blank
        // strip above the keyboard when tabs hid (test7 audit).
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        bottomBar = {
            // adjustResize shrinks the window above the keyboard, so
            // IME padding must not be added again here (test7 blank
            // area). NavigationBar pads itself; migration actions only
            // need navigation-bar padding when tabs are hidden.
            Column(
                Modifier.windowInsetsPadding(
                    if (showTabs) WindowInsets.ime
                    else WindowInsets.navigationBars.union(WindowInsets.ime)
                )
            ) {
                if (showMigrationActions) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                    ) {
                        Column(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BigButton(
                                "بازیابی از فایل پشتیبان",
                                iconRes = R.drawable.ic_backup,
                            ) { callbacks.migrationImportBackup() }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SecondaryButton(
                                    "وارد کردن آدرس سرور",
                                    iconRes = R.drawable.ic_sync,
                                    modifier = Modifier.weight(1f),
                                ) { callbacks.migrationGoPairing() }
                                SecondaryButton(
                                    "فعلاً ادامه بده",
                                    modifier = Modifier.weight(1f),
                                ) { callbacks.migrationDismiss() }
                            }
                            Text(
                                "با «فعلاً ادامه بده» داده قدیمی پاک نمی‌شود.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (showTabs && !imeVisible) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = NavigationBarDefaults.Elevation) {
                        TabItem("خانه", R.drawable.ic_home, state.destination == Destination.HOME) {
                            callbacks.navigate(Destination.HOME)
                        }
                        TabItem("غذا", R.drawable.ic_food, state.destination == Destination.MEAL) {
                            callbacks.startMeal(null)
                        }
                        TabItem("دفتر", R.drawable.ic_book, state.destination == Destination.LOG) {
                            callbacks.navigate(Destination.LOG)
                        }
                        TabItem("بیشتر", R.drawable.ic_more, state.destination == Destination.MORE) {
                            callbacks.navigate(Destination.MORE)
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            state.migrationWarningFa?.let { warning ->
                Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                    InfoCard(
                        warning, Tone.DANGER,
                        titleFa = "داده نسخه قبلی روی این گوشی هست",
                        summaryFa = "هیچ داده‌ای پاک نشده. بازیابی کن یا آدرس سرور را وارد کن.",
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val reduceMotion = LocalReduceMotion.current
                AnimatedContent(
                    targetState = state.destination,
                    transitionSpec = {
                        if (reduceMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 12 })
                                .togetherWith(
                                    fadeOut(tween(160)) +
                                        slideOutHorizontally(tween(160)) { -it / 12 }
                                )
                        }
                    },
                    label = "destination",
                ) { destination ->
                    // Render the target destination; state is read live
                    // so in-screen updates stay instant.
                    ProvidePageScrollKey(
                        "page-" + destination.name +
                            if (destination == Destination.MEAL) {
                                "-" + state.mealStep.name
                            } else "",
                    ) {
                        DestinationContent(
                            state.copy(destination = destination), callbacks,
                            appearance, onAppearanceChange)
                    }
                }
            }
        }
    }
}

@Composable
private fun DestinationContent(
    state: AppUiState,
    callbacks: AppCallbacks,
    appearance: Appearance,
    onAppearanceChange: (Appearance) -> Unit,
) {
    when (state.destination) {
        Destination.HOME -> HomeScreen(
            state.home, callbacks.navigate, callbacks.startMeal,
            showMainAction = state.migrationWarningFa == null,
            onBedtimeSoon = callbacks.bedtimeSoon,
            onDismissGlucoseAdvice = callbacks.dismissGlucoseAdvice,
            onDismissDailyTip = callbacks.dismissDailyTip,
            onKetoneNoStrip = callbacks.ketoneNoStrip,
            onOpenLesson = callbacks.openLesson,
            onAckFamilyMessage = callbacks.ackFamilyMessage,
            onReplyFamilyMessage = callbacks.replyFamilyMessage,
            onInstallUpdate = callbacks.installAppUpdate,
            onSyncNow = callbacks.syncNow,
            onEnableAlarms = { kind ->
                when (kind) {
                    "notifications" -> callbacks.requestNotifications()
                    "exact" -> callbacks.openExactAlarmSettings()
                    "fullscreen" -> callbacks.openFullScreenSettings()
                    "battery" -> callbacks.openBatterySettings()
                    "dnd" -> callbacks.openDndSettings()
                    else -> callbacks.navigate(Destination.ALARMS_PERMISSIONS)
                }
            },
        )
        Destination.GLUCOSE -> GlucoseScreen(
            state.glucose, callbacks.saveGlucose, callbacks.back,
            onOpenLesson = callbacks.openLesson,
            onManualTimeChanged = callbacks.setGlucoseManualTime,
        )
        Destination.MEAL -> when (state.mealStep) {
            MealStep.FOOD -> MealFoodScreen(
                state.meal, callbacks.searchFood, callbacks.selectCategory,
                callbacks.changeQuantity, callbacks.mealContinue, callbacks.back,
                callbacks.addCustomFood, callbacks.setMealContext,
                callbacks.showMoreFoods, callbacks.selectMealKind,
                onManualTimeChanged = callbacks.setMealManualTime,
                onPickFrequentFood = callbacks.pickFrequentFood,
            )
            MealStep.GLUCOSE_NEED -> MealGlucoseScreen(
                state.glucoseNeed, state.mealGlucoseErrorFa, state.busy,
                callbacks.submitMealGlucose, callbacks.continueWithoutGlucose,
                callbacks.wantFreshGlucose, callbacks.back,
            )
            MealStep.RESULT -> DoseResultScreen(
                state.decision, state.busy, callbacks.injected, callbacks.notInjected,
                callbacks.saveNoInsulin, callbacks.askDone,
                todayInjectionsFa = state.todayInjectionsFa,
                injectionWarningFa = state.injectionWarningFa,
                onRecheck = { callbacks.navigate(Destination.GLUCOSE) },
                onWarningsAck = callbacks.setWarningsAck,
                onAskSaveNoInsulin = callbacks.askSaveNoInsulin,
                onMergeWithFood = callbacks.mergeCorrectionWithFood,
                inlineNoticeFa = state.noticeFa,
                onDismissNotice = callbacks.dismissNotice,
                manualTimeHhMm = state.meal.manualTimeHhMm,
                nowTimeHhMm = state.meal.nowTimeHhMm,
                onManualTimeChanged = callbacks.setMealManualTime,
                onDefer = callbacks.deferPendingInsulin,
                onSuggestionFeedback = callbacks.suggestionFeedback,
            )
        }
        Destination.RESULT -> DoseResultScreen(
            state.decision, state.busy, callbacks.injected, callbacks.notInjected,
            callbacks.saveNoInsulin, callbacks.askDone,
            todayInjectionsFa = state.todayInjectionsFa,
            injectionWarningFa = state.injectionWarningFa,
            onRecheck = { callbacks.navigate(Destination.GLUCOSE) },
            onWarningsAck = callbacks.setWarningsAck,
            onAskSaveNoInsulin = callbacks.askSaveNoInsulin,
            onMergeWithFood = callbacks.mergeCorrectionWithFood,
            inlineNoticeFa = state.noticeFa,
            onDismissNotice = callbacks.dismissNotice,
            manualTimeHhMm = state.meal.manualTimeHhMm,
            nowTimeHhMm = state.meal.nowTimeHhMm,
            onManualTimeChanged = callbacks.setMealManualTime,
            onDefer = callbacks.deferPendingInsulin,
            onSuggestionFeedback = callbacks.suggestionFeedback,
        )
        Destination.CONFIRM_PENDING -> ConfirmPendingScreen(
            state.pendingDetailFa, state.busy, callbacks.injected, callbacks.notInjected,
            todayInjectionsFa = state.todayInjectionsFa,
            injectionWarningFa = state.injectionWarningFa,
            onStillNotYet = { callbacks.navigate(Destination.HOME) },
            warningsFa = state.pendingWarningsFa,
            duplicateWarning = state.pendingDuplicateWarning,
            onWarningsAck = callbacks.setWarningsAck,
            inlineNoticeFa = state.noticeFa,
            onDismissNotice = callbacks.dismissNotice,
            manualTimeHhMm = state.meal.manualTimeHhMm,
            nowTimeHhMm = state.meal.nowTimeHhMm,
            onManualTimeChanged = callbacks.setMealManualTime,
            onDefer = callbacks.deferPendingInsulin,
            proposedUnits = state.pendingProposedUnits,
            storedDuplicateReason = state.pendingStoredDuplicateReason,
        )
        Destination.HYPO -> HypoScreen(
            state.hypo, callbacks.hypoGlucose, callbacks.hypoTreatmentGiven,
            callbacks.hypoCloseWithoutSaving,
            onDoneHome = callbacks.hypoDoneHome,
            onOpenLesson = callbacks.openLesson,
        )
        Destination.LOG -> LogScreen(
            state.logEntries, state.logShowDeleted, callbacks.toggleDeleted,
            callbacks.editEntry, callbacks.deleteEntry,
            callbacks.loadMoreLog, state.logHasMore,
        )
        Destination.LOG_EDIT -> LogEditScreen(
            state.logEditTitleFa, state.logEditCurrentFa, state.logEditErrorFa,
            state.logEditExplanationFa,
            state.busy, callbacks.saveLogEdit, callbacks.back,
        )
        Destination.REPORT -> ReportScreen(
            state.report, callbacks.reportRange, callbacks.sharePdf,
            callbacks.shareCsv, callbacks.saveReportToFile, callbacks.back,
        )
        Destination.MORE -> MoreScreen(callbacks.navigate)
        Destination.APPEARANCE -> AppearanceScreen(
            appearance, onAppearanceChange, callbacks.back)
        Destination.EDUCATION -> ir.ckar.diabetesapp.ui.screens.EducationScreen(
            state = state.education,
            onMarkRead = callbacks.markLessonRead,
            onBack = callbacks.back,
        )
        Destination.WIDGET_GUIDE -> ir.ckar.diabetesapp.ui.screens.WidgetGuideScreen(callbacks.back)
        Destination.MOTHER_GUIDE -> ir.ckar.diabetesapp.ui.screens.MotherGuideScreen(callbacks.back)
        Destination.MANAGER_GUIDE -> ir.ckar.diabetesapp.ui.screens.ManagerGuideScreen(callbacks.back)
        Destination.EMERGENCY -> EmergencyScreen(state.emergency, callbacks.callPhone) {
            callbacks.navigate(Destination.HOME)
        }
        Destination.MANAGER_PIN -> ManagerPinScreen(state.manager, callbacks.unlockManager, callbacks.back)
        Destination.MANAGER_MENU -> ManagerMenuScreen(callbacks.navigate, callbacks.lockManager)
        Destination.DOCTOR_ORDER -> DoctorOrderScreen(state.doctorOrder, callbacks.saveDoctorOrder, callbacks.applyTitration, callbacks.back)
        Destination.ALARMS_PERMISSIONS -> AlarmsPermissionsScreen(
            state.permissions, callbacks.requestNotifications, callbacks.openExactAlarmSettings,
            callbacks.openBatterySettings, callbacks.testAlarm, callbacks.back,
            callbacks.openFullScreenSettings,
            callbacks.openDndSettings,
        )
        Destination.EMERGENCY_EDIT -> EmergencyEditScreen(
            state.emergencyEdit, state.busy, callbacks.saveEmergencyCard, callbacks.back,
        )
        Destination.ALARM_TIMES -> AlarmTimesScreen(
            state.alarmTimes, state.busy, callbacks.saveAlarmTimes, callbacks.back,
        )
        Destination.FAMILY_MESSAGES -> FamilyMessagesScreen(
            state = state.familyMessages,
            saving = state.busy,
            onSetDeviceRole = callbacks.setFamilyDeviceRole,
            onSendMessage = callbacks.sendFamilyMessage,
            onBack = callbacks.back,
        )
        Destination.PAIRING -> PairingScreen(
            state.pairing, callbacks.pair, callbacks.syncNow, callbacks.disconnect, callbacks.back,
            onRetryFailed = callbacks.retryFailed,
            onDeleteFailed = callbacks.deleteFailed,
        )
        Destination.ANALYSIS -> AnalysisScreen(
            state = state.analysis,
            onRequest = callbacks.requestAnalysis,
            onToggleAiEnabled = callbacks.setAiAnalysisEnabled,
            onRevokeAndClear = callbacks.revokeAndClearAnalysis,
            onLearningSetting = callbacks.setLearningSetting,
            onSuggestionDecision = callbacks.decideAnalysisSuggestion,
            onBack = callbacks.back,
        )
        Destination.BACKUP -> BackupScreen(
            state.backupMessageFa, state.busy, callbacks.exportBackup, callbacks.importBackup, callbacks.back,
            state.backupSettingsAvailable, callbacks.applyBackupSettings,
        )
        Destination.BASAL -> BasalScreen(
            state.basalDetailFa, state.busy, callbacks.recordBasal, callbacks.back, state.basalSet,
            scheduledTime = state.basalScheduledTime,
            onRecordWithTime = callbacks.recordBasalWithTime,
        )
        Destination.TITRATION -> TitrationChangeScreen(
            state.titrationChange, callbacks.back,
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TabItem(
    labelFa: String,
    @DrawableRes iconRes: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = {
            Icon(
                painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(26.dp),
            )
        },
        label = { Text(labelFa, style = MaterialTheme.typography.labelLarge) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        modifier = Modifier.heightIn(min = 68.dp),
    )
}
