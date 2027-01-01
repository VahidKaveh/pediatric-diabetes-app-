package ir.ckar.diabetesapp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.ckar.diabetesapp.integration.AppController
import ir.ckar.diabetesapp.integration.AppEffect
import ir.ckar.diabetesapp.integration.AppFactory
import ir.ckar.diabetesapp.platform.PlatformHooks
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** Real ViewModel: owns the controller, registers platform hooks so
 *  WorkManager sync/alarm refresh reach the same repository. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val controller: AppController =
        AppFactory.controller(app, viewModelScope)
    val state: StateFlow<AppUiState> = controller.state
    val effects: SharedFlow<AppEffect> = controller.effects

    init {
        PlatformHooks.syncNow = { controller.syncBlocking() }
        PlatformHooks.refreshAlarms = { controller.refreshAlarmsBlocking() }
    }

    fun start(destination: Destination) = controller.start(destination)

    fun callbacks(
        callPhone: (String) -> Unit,
        requestNotifications: () -> Unit,
        openExactAlarmSettings: () -> Unit,
        openBatterySettings: () -> Unit,
        testAlarm: () -> Unit,
        openFullScreenSettings: () -> Unit = {},
        openDndSettings: () -> Unit = {},
    ): AppCallbacks {
        val c = controller
        return AppCallbacks(
            navigate = c::navigate,
            back = c::back,
            startMeal = c::startMeal,
            selectMealKind = c::selectMealKind,
            saveGlucose = c::saveGlucose,
            searchFood = c::searchFood,
            selectCategory = c::selectCategory,
            showMoreFoods = c::showMoreFoods,
            changeQuantity = c::changeQuantity,
            addCustomFood = c::addCustomFood,
            mealContinue = c::mealContinue,
            submitMealGlucose = c::submitMealGlucose,
            continueWithoutGlucose = c::continueWithoutGlucose,
            wantFreshGlucose = c::wantFreshGlucose,
            saveLogEdit = c::saveLogEdit,
            injected = c::injected,
            setWarningsAck = c::setWarningsAck,
            setMealContext = c::setMealContext,
            bedtimeSoon = c::bedtimeSoon,
            notInjected = c::notInjected,
            deferPendingInsulin = c::deferPendingInsulin,
            installAppUpdate = c::installAppUpdate,
            saveNoInsulin = c::saveNoInsulin,
            askDone = c::askDone,
            hypoGlucose = c::hypoGlucose,
            hypoTreatmentGiven = c::hypoTreatmentGiven,
            hypoCloseWithoutSaving = c::hypoCloseWithoutSaving,
            hypoDoneHome = c::hypoDoneHome,
            toggleDeleted = c::toggleDeleted,
            editEntry = c::editEntry,
            deleteEntry = c::deleteEntryFromLog,
            loadMoreLog = c::loadMoreLog,
            reportRange = c::reportRange,
            sharePdf = c::sharePdf,
            shareCsv = c::shareCsv,
            saveReportToFile = c::saveReportToFile,
            callPhone = callPhone,
            unlockManager = c::unlockManager,
            lockManager = c::lockManager,
            saveDoctorOrder = c::saveDoctorOrder,
            applyTitration = c::applyTitration,
            requestNotifications = requestNotifications,
            openExactAlarmSettings = openExactAlarmSettings,
            openBatterySettings = openBatterySettings,
            testAlarm = testAlarm,
            pair = c::pair,
            syncNow = c::syncNow,
            retryFailed = c::retryFailed,
            deleteFailed = c::deleteFailed,
            disconnect = c::disconnect,
            requestAnalysis = c::requestAnalysis,
            setAiAnalysisEnabled = c::setAiAnalysisEnabled,
            revokeAndClearAnalysis = c::revokeAndClearAnalysis,
            setLearningSetting = c::setLearningSetting,
            decideAnalysisSuggestion = c::decideAnalysisSuggestion,
            markLessonRead = c::markLessonRead,
            openLesson = c::openLesson,
            exportBackup = c::exportBackup,
            importBackup = c::importBackup,
            recordBasal = c::recordBasal,
            migrationImportBackup = c::migrationImportBackup,
            migrationGoPairing = c::migrationGoPairing,
            migrationDismiss = c::migrationDismiss,
            dismissNotice = c::dismissNotice,
            askSaveNoInsulin = c::askSaveNoInsulin,
            applyBackupSettings = c::applyBackupSettings,
            openFullScreenSettings = openFullScreenSettings,
            openDndSettings = openDndSettings,
            dismissGlucoseAdvice = c::dismissGlucoseAdvice,
            dismissDailyTip = c::dismissDailyTip,
            suggestionFeedback = c::suggestionFeedback,
            pickFrequentFood = c::pickFrequentFood,
            mergeCorrectionWithFood = c::mergeCorrectionWithFood,
            ketoneNoStrip = c::ketoneNoStrip,
            saveEmergencyCard = c::saveEmergencyCard,
            saveAlarmTimes = c::saveAlarmTimes,
            setGlucoseManualTime = c::setGlucoseManualTime,
            setMealManualTime = c::setMealManualTime,
            recordBasalWithTime = c::recordBasalWithTime,
            setFamilyDeviceRole = c::setFamilyDeviceRole,
            sendFamilyMessage = c::sendFamilyMessage,
            ackFamilyMessage = c::ackFamilyMessage,
            replyFamilyMessage = c::replyFamilyMessage,
        )
    }
}
