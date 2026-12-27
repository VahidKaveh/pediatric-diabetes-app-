package ir.example.diabetesapp.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.example.diabetesapp.ui.screens.AlarmsPermissionsScreen
import ir.example.diabetesapp.ui.screens.AnalysisScreen
import ir.example.diabetesapp.ui.screens.BackupScreen
import ir.example.diabetesapp.ui.screens.BasalScreen
import ir.example.diabetesapp.ui.screens.ConfirmPendingScreen
import ir.example.diabetesapp.ui.screens.DoctorOrderScreen
import ir.example.diabetesapp.ui.screens.DoseResultScreen
import ir.example.diabetesapp.ui.screens.EmergencyScreen
import ir.example.diabetesapp.ui.screens.GlucoseScreen
import ir.example.diabetesapp.ui.screens.HomeScreen
import ir.example.diabetesapp.ui.screens.HypoScreen
import ir.example.diabetesapp.ui.screens.LogEditScreen
import ir.example.diabetesapp.ui.screens.LogScreen
import ir.example.diabetesapp.ui.screens.ManagerMenuScreen
import ir.example.diabetesapp.ui.screens.ManagerPinScreen
import ir.example.diabetesapp.ui.screens.MealFoodScreen
import ir.example.diabetesapp.ui.screens.MealGlucoseScreen
import ir.example.diabetesapp.ui.screens.MoreScreen
import ir.example.diabetesapp.ui.screens.PairingScreen
import ir.example.diabetesapp.ui.screens.ReportScreen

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
    val report: ReportUiState = ReportUiState(),
    val manager: ManagerUiState = ManagerUiState(),
    val doctorOrder: DoctorOrderUiState = DoctorOrderUiState(),
    val permissions: PermissionsUiState = PermissionsUiState(),
    val pairing: PairingUiState = PairingUiState(),
    val analysis: AnalysisUiState = AnalysisUiState(),
    val emergency: EmergencyUiState = EmergencyUiState(),
    val backupMessageFa: String? = null,
    val basalDetailFa: String = "",
    val basalSet: Boolean = false,
    /** First-run legacy-data warning; null when resolved/dismissed. */
    val migrationWarningFa: String? = null,
    val busy: Boolean = false,
)

/** Every user action, implemented by the ViewModel/data layer. */
class AppCallbacks(
    val navigate: (Destination) -> Unit = {},
    val back: () -> Unit = {},
    val startMeal: (MealKind) -> Unit = {},
    val saveGlucose: (String, List<String>, String?) -> Unit = { _, _, _ -> },
    val searchFood: (String) -> Unit = {},
    val selectCategory: (String?) -> Unit = {},
    val changeQuantity: (String, Double) -> Unit = { _, _ -> },
    val addCustomFood: (String, String, String, String, Boolean, Boolean) -> Unit =
        { _, _, _, _, _, _ -> },
    val mealContinue: () -> Unit = {},
    val submitMealGlucose: (String) -> Unit = {},
    val continueWithoutGlucose: () -> Unit = {},
    val wantFreshGlucose: () -> Unit = {},
    val saveLogEdit: (String, String) -> Unit = { _, _ -> },
    val injected: () -> Unit = {},
    val notInjected: () -> Unit = {},
    val saveNoInsulin: () -> Unit = {},
    val askDone: () -> Unit = {},
    val hypoGlucose: (String) -> Unit = {},
    val hypoTreatmentGiven: () -> Unit = {},
    val hypoCloseWithoutSaving: () -> Unit = {},
    val hypoDoneHome: () -> Unit = {},
    val toggleDeleted: (Boolean) -> Unit = {},
    val editEntry: (String) -> Unit = {},
    val loadMoreLog: () -> Unit = {},
    val reportRange: (String) -> Unit = {},
    val sharePdf: () -> Unit = {},
    val shareCsv: () -> Unit = {},
    val saveReportToFile: () -> Unit = {},
    val callPhone: (String) -> Unit = {},
    val unlockManager: (String) -> Unit = {},
    val lockManager: () -> Unit = {},
    val saveDoctorOrder: (String, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    val requestNotifications: () -> Unit = {},
    val openExactAlarmSettings: () -> Unit = {},
    val openBatterySettings: () -> Unit = {},
    val testAlarm: () -> Unit = {},
    val pair: (String, String, String) -> Unit = { _, _, _ -> },
    val syncNow: () -> Unit = {},
    val disconnect: () -> Unit = {},
    val requestAnalysis: () -> Unit = {},
    val exportBackup: () -> Unit = {},
    val importBackup: () -> Unit = {},
    val recordBasal: (Boolean) -> Unit = {},
    val migrationImportBackup: () -> Unit = {},
    val migrationGoPairing: () -> Unit = {},
    val migrationDismiss: () -> Unit = {},
)

/**
 * App shell: four plain-text tabs for the mother (خانه/غذا/دفتر/بیشتر).
 * Manager and decision screens hide the tab bar so there is exactly
 * one way forward. No icon font dependency: text labels only.
 */
@Composable
fun DiabetesApp(state: AppUiState, callbacks: AppCallbacks) {
    val showTabs = state.destination in setOf(
        Destination.HOME, Destination.MEAL, Destination.LOG, Destination.MORE,
    ) && !(state.destination == Destination.MEAL && state.mealStep == MealStep.RESULT)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showTabs) {
                NavigationBar {
                    TabItem("خانه", state.destination == Destination.HOME) { callbacks.navigate(Destination.HOME) }
                    TabItem("غذا", state.destination == Destination.MEAL) { callbacks.startMeal(MealKind.SNACK) }
                    TabItem("دفتر", state.destination == Destination.LOG) { callbacks.navigate(Destination.LOG) }
                    TabItem("بیشتر", state.destination == Destination.MORE) { callbacks.navigate(Destination.MORE) }
                }
            }
        },
    ) { padding ->
        androidx.compose.foundation.layout.Column(Modifier.padding(padding).padding(horizontal = 16.dp)) {
            state.migrationWarningFa?.let { warning ->
                ir.example.diabetesapp.ui.components.InfoCard(
                    warning, ir.example.diabetesapp.ui.components.Tone.DANGER,
                    titleFa = "داده نسخه قبلی روی این گوشی هست",
                )
                ir.example.diabetesapp.ui.components.BigButton("بازیابی از فایل پشتیبان") {
                    callbacks.migrationImportBackup()
                }
                ir.example.diabetesapp.ui.components.SecondaryButton("وارد کردن آدرس سرور و همگام‌سازی") {
                    callbacks.migrationGoPairing()
                }
                ir.example.diabetesapp.ui.components.SecondaryButton("فعلاً ادامه بده؛ داده قدیمی پاک نمی‌شود") {
                    callbacks.migrationDismiss()
                }
            }
            androidx.compose.foundation.layout.Box {

            when (state.destination) {
                Destination.HOME -> HomeScreen(state.home, callbacks.navigate, callbacks.startMeal)
                Destination.GLUCOSE -> GlucoseScreen(state.glucose, callbacks.saveGlucose, callbacks.back)
                Destination.MEAL -> when (state.mealStep) {
                    MealStep.FOOD -> MealFoodScreen(
                        state.meal, callbacks.searchFood, callbacks.selectCategory,
                        callbacks.changeQuantity, callbacks.mealContinue, callbacks.back,
                        callbacks.addCustomFood,
                    )
                    MealStep.GLUCOSE_NEED -> MealGlucoseScreen(
                        state.glucoseNeed, state.mealGlucoseErrorFa, state.busy,
                        callbacks.submitMealGlucose, callbacks.continueWithoutGlucose, callbacks.wantFreshGlucose, callbacks.back,
                    )
                    MealStep.RESULT -> DoseResultScreen(
                        state.decision, state.busy, callbacks.injected, callbacks.notInjected,
                        callbacks.saveNoInsulin, callbacks.askDone,
                        onRecheck = { callbacks.navigate(Destination.GLUCOSE) },
                    )
                }
                Destination.RESULT -> DoseResultScreen(
                    state.decision, state.busy, callbacks.injected, callbacks.notInjected,
                    callbacks.saveNoInsulin, callbacks.askDone,
                    onRecheck = { callbacks.navigate(Destination.GLUCOSE) },
                )
                Destination.CONFIRM_PENDING -> ConfirmPendingScreen(
                    state.pendingDetailFa, state.busy, callbacks.injected, callbacks.notInjected,
                    onStillNotYet = { callbacks.navigate(Destination.HOME) },
                )
                Destination.HYPO -> HypoScreen(
                    state.hypo, callbacks.hypoGlucose, callbacks.hypoTreatmentGiven,
                    callbacks.hypoCloseWithoutSaving,
                    onDoneHome = callbacks.hypoDoneHome,
                )
                Destination.LOG -> LogScreen(
                    state.logEntries, state.logShowDeleted, callbacks.toggleDeleted,
                    callbacks.editEntry, callbacks.loadMoreLog, state.logHasMore,
                )
                Destination.LOG_EDIT -> LogEditScreen(
                    state.logEditTitleFa, state.logEditCurrentFa, state.logEditErrorFa,
                    state.busy, callbacks.saveLogEdit, callbacks.back,
                )
                Destination.REPORT -> ReportScreen(
                    state.report, callbacks.reportRange, callbacks.sharePdf,
                    callbacks.shareCsv, callbacks.saveReportToFile,
                )
                Destination.MORE -> MoreScreen(callbacks.navigate)
                Destination.EMERGENCY -> EmergencyScreen(state.emergency, callbacks.callPhone) {
                    callbacks.navigate(Destination.HOME)
                }
                Destination.MANAGER_PIN -> ManagerPinScreen(state.manager, callbacks.unlockManager, callbacks.back)
                Destination.MANAGER_MENU -> ManagerMenuScreen(callbacks.navigate, callbacks.lockManager)
                Destination.DOCTOR_ORDER -> DoctorOrderScreen(state.doctorOrder, callbacks.saveDoctorOrder, callbacks.back)
                Destination.ALARMS_PERMISSIONS -> AlarmsPermissionsScreen(
                    state.permissions, callbacks.requestNotifications, callbacks.openExactAlarmSettings,
                    callbacks.openBatterySettings, callbacks.testAlarm, callbacks.back,
                )
                Destination.PAIRING -> PairingScreen(
                    state.pairing, callbacks.pair, callbacks.syncNow, callbacks.disconnect, callbacks.back,
                )
                Destination.ANALYSIS -> AnalysisScreen(state.analysis, callbacks.requestAnalysis, callbacks.back)
                Destination.BACKUP -> BackupScreen(
                    state.backupMessageFa, state.busy, callbacks.exportBackup, callbacks.importBackup, callbacks.back,
                )
                Destination.BASAL -> BasalScreen(
                    state.basalDetailFa, state.busy, callbacks.recordBasal, callbacks.back, state.basalSet,
                )
            }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TabItem(labelFa: String, selected: Boolean, onClick: () -> Unit) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Text(labelFa, style = MaterialTheme.typography.titleMedium) },
        label = null,
    )
}
