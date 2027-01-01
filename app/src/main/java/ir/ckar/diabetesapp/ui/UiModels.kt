package ir.ckar.diabetesapp.ui

/**
 * Presentation models only. All medical decisions (dose, snack state,
 * next step, hypo, ketone, learning) are computed by the domain layer
 * and handed to the UI as finished, non-contradictory state.
 * The UI never recomputes a dose and never invents a second message.
 */

enum class Destination {
    HOME, GLUCOSE, MEAL, RESULT, CONFIRM_PENDING, HYPO,
    LOG, LOG_EDIT, REPORT, MORE, EMERGENCY,
    MANAGER_PIN, MANAGER_MENU, DOCTOR_ORDER, ALARMS_PERMISSIONS,
    EMERGENCY_EDIT, ALARM_TIMES, FAMILY_MESSAGES,
    PAIRING, ANALYSIS, BACKUP, BASAL, EDUCATION, WIDGET_GUIDE,
    MOTHER_GUIDE, MANAGER_GUIDE, APPEARANCE,
    /* test57: explanation page for an applied/applying
       deterministic doctor-rule change (notification target). */
    TITRATION
}

enum class MealKind(val labelFa: String) {
    BREAKFAST("صبحانه"), LUNCH("ناهار"), DINNER("شام"), SNACK("میان‌وعده")
}

/** One clear next step on Home. Exactly one of these is rendered. */
sealed interface NextStepUi {
    data class DueNow(
        val titleFa: String,
        val detailFa: String,
        val actionLabelFa: String,
        val target: Destination,
        val summaryFa: String? = null,
        /* test51: one plain «چرا؟» sentence. */
        val whyFa: String? = null,
    ) : NextStepUi
    data class MealStart(
        val meal: MealKind,
        val detailFa: String,
        val summaryFa: String? = null,
        val whyFa: String? = null,
    ) : NextStepUi
    data class Future(
        val titleFa: String, val timeFa: String, val tomorrow: Boolean,
        val whyFa: String? = null,
    ) : NextStepUi
    data object AllDone : NextStepUi
    data object Loading : NextStepUi
}

/** test51: an extra due action on Home. Safety extras render as
 *  full cards with their own button (never folded); routine extras
 *  render as one folded «کار دیگر» line each. */
data class ExtraTaskUi(
    val titleFa: String,
    val whyFa: String,
    val actionLabelFa: String,
    val target: Destination,
)

data class AlarmPermissionUi(val kind: String, val warningFa: String, val actionFa: String)

data class HomeUiState(
    val dateFa: String = "",
    val nextStep: NextStepUi = NextStepUi.Loading,
    /** e.g. «۱۱۶» already formatted by caller; null = nothing logged yet. */
    val lastGlucoseFa: String? = null,
    val lastGlucoseTimeFa: String? = null,
    val lastRapidFa: String? = null,
    val basalTodayFa: String? = null,
    /** Non-null only when an insulin confirmation is still pending. */
    val pendingConfirmFa: String? = null,
    val updateAvailableFa: String? = null,
    /* test66: in-app update download progress 0..100 + size text. */
    val updateDownloadPercent: Int? = null,
    val updateDownloadFa: String? = null,
    val hypoInProgress: Boolean = false,
    val alarmWarningFa: String? = null,
    val alarmActionFa: String? = null,
    val alarmActionKind: String? = null,
    val alarmPermissions: List<AlarmPermissionUi> = emptyList(),
    val dailyTipFa: String? = null,
    val glucoseAdviceFa: String? = null,
    val glucoseAdviceSummaryFa: String? = null,
    /* test61: structured severity for card color (red critical). */
    val glucoseAdviceCritical: Boolean = false,
    /* Ketone test asked: show «نوار ندارم» so it is never a dead end. */
    val ketonePrompt: Boolean = false,
    val titrationFa: String? = null,
    val titrationSummaryFa: String? = null,
    val titrationNeedsManager: Boolean = false,
    val titrationTitleFa: String = "بررسی مقدار انسولین",
    val basalReturnFa: String? = null,
    /** Persistent sync state (J1): never a one-shot snackbar. */
    val syncWarningFa: String? = null,
    /* test65: small home sync button (no PIN). Enabled only when
       not synced; disabled when synced/syncing/not paired. */
    val syncButtonEnabled: Boolean = false,
    val syncButtonLabelFa: String = "همگام‌سازی",
    /** Simple sync-error message + sanitized copyable details. */
    val syncErrorFa: String? = null,
    val syncErrorDetailsFa: String? = null,
    /** Plain warning when two phones created concurrent conflicting records. */
    val syncConflictFa: String? = null,
    val injectionWarningFa: String? = null,
    /** One compact unread targeted family message, if any. */
    val familyMessage: FamilyMessageUi? = null,
    /* test51: safety due items beyond the main action — always
       fully visible; routine due items folded as «کار دیگر». */
    val safetyTasks: List<ExtraTaskUi> = emptyList(),
    val foldedTasks: List<ExtraTaskUi> = emptyList(),
)

data class MealGuidanceUi(
    val titleFa: String,
    val messageFa: String,
    val suggestionFa: String,
    val isLowSafety: Boolean,
)

data class FamilyMessageUi(
    val id: String,
    val targetLabelFa: String,
    val bodyFa: String,
    val timeFa: String,
    val receiptFa: String,
    val seen: Boolean,
    val senderLabelFa: String = "مدیر",
    val senderRoleWire: String? = null,
    val replyToId: String? = null,
    val replyToBodyFa: String? = null,
    val isOwn: Boolean = false,
    val canReply: Boolean = false,
    val statusFa: String = "",
)

data class FamilyMessagesUiState(
    val deviceRoleWire: String = "mother",
    val targetRoleWire: String = "mother",
    val draftFa: String = "",
    val messages: List<FamilyMessageUi> = emptyList(),
    val errorFa: String? = null,
    val savedFa: String? = null,
    val notificationsGranted: Boolean = true,
    val roleExplicit: Boolean = true,
    val activeTargetWires: Set<String> = setOf("mother", "father", "child", "all"),
    val presenceKnown: Boolean = false,
    val replyToId: String? = null,
    val replyToBodyFa: String? = null,
    val replyToSenderLabelFa: String? = null,
)

data class GlucoseUiState(
    val labelFa: String = "قند الان چنده؟",
    val contextLabelFa: String? = null, // e.g. قبل خواب / دو ساعت بعد غذا
    val errorFa: String? = null,
    val showSymptoms: Boolean = false,
    val symptomOptionsFa: List<String> = emptyList(),
    val showKetone: Boolean = false,
    val saving: Boolean = false,
    val todayGlucoseFa: List<String> = emptyList(),
    val manualTimeHhMm: String? = null,
    val nowTimeHhMm: String = "12:00",
)

/** Food-first selection row. unitsFa is domain-computed display text. */
data class FoodUiItem(
    val id: String,
    val nameFa: String,
    val portionFa: String,
    val unitsFa: String?,
    val unknownCarbs: Boolean = false,
    val quantity: Double = 0.0,
    /** Grams in one reference portion; enables the kitchen-scale
     *  entry («با ترازو چند گرم شد؟») beside spoon/glass/count. */
    val gramsPerReference: Double? = null,
    /** Domain-computed illness-day warning for THIS selected
     *  food (fatty/heavy/fried/sweet/sugary drink) with a simple
     *  alternative; null unless illness is ticked and the food
     *  is selected. Warning only — never blocks continuing. */
    val illnessWarningFa: String? = null,
    val customaryUnitFa: String = "سهم معمول",
    val quantityStep: Double = 0.5,
    val customaryAmount: Double = 0.0,
)

data class MealUiState(
    val meal: MealKind = MealKind.SNACK,
    val categoriesFa: List<String> = emptyList(),
    val selectedCategoryFa: String? = null,
    /** Search text as the controller holds it (single truth: picking
     *  a category or adding a food clears the field too). */
    val queryFa: String = "",
    /** One page only (6 foods); «نمایش بیشتر» reveals the next. */
    val foods: List<FoodUiItem> = emptyList(),
    val hasMoreFoods: Boolean = false,
    /** e.g. «نمایش بیشتر (۲۰ خوراکی دیگر)» when hasMoreFoods. */
    val moreFoodsLabelFa: String? = null,
    /** e.g. «از ۲۶ خوراکی، ۶ تا اینجاست» while searching/filtering. */
    val foodCountLabelFa: String? = null,
    val selectedSummaryFa: String? = null,
    val canContinue: Boolean = false,
    val errorFa: String? = null,
    val illness: Boolean = false,
    val activity: Boolean = false,
    val todayFoodsFa: List<String> = emptyList(),
    val guidance: MealGuidanceUi? = null,
    val manualTimeHhMm: String? = null,
    val nowTimeHhMm: String = "12:00",
    /* test51: up to 3 frequent-food chips for THIS meal, from the
       family's own log. Tapping only finds the food; the amount
       (and therefore the dose) is never set automatically. */
    val frequentChips: List<FrequentChipUi> = emptyList(),
)

data class FrequentChipUi(
    val foodId: String,
    val nameFa: String,
)

/** test51: one plain learning suggestion with its simple-ratio
 *  evidence and the fixed do-not-change-dose sentence. */
data class LearningSuggestionUi(
    val id: String,
    val textFa: String,
    val evidenceFa: String,
)

/**
 * The single glucose-need state after food is chosen (mirrors the
 * 1.8.21 snack-flow contract): exactly one message, no stacked hints.
 */
sealed interface GlucoseNeedUi {
    /** Food needs no food insulin; stale reading is context only. */
    data class ZeroCarb(val messageFa: String) : GlucoseNeedUi
    /** Carb/unknown-carb food and no fresh reading: empty field, test now. */
    data class NeedsFresh(val messageFa: String) : GlucoseNeedUi
    /** Fresh reading will be used; shows which value and time. */
    data class FreshReady(val messageFa: String) : GlucoseNeedUi
}

/** Final decision screen: بزن / نزن / بپرس — one outcome, one action set. */
sealed interface DoseDecisionUi {
    /* reasonFa is the calculation/detail («بیشتر بخوان»);
       summaryFa is the one short line always visible. */
    data class Inject(
        val unitsFa: String, val reasonFa: String,
        val warningsFa: List<String> = emptyList(),
        val duplicateWarning: Boolean = false,
        val summaryFa: String? = null,
        /* Correction card: offer merging into the next food. */
        val canMergeWithFood: Boolean = false,
        val bedtimeChoice: Boolean = false,
        /* Plain suggestion from local learning; never auto-applied. */
        val learningNoteFa: String? = null,
        /* test51: structured form of the same suggestion so the
           «با دکتر مطرح شد» / «فعلاً نبینم» buttons can act on it. */
        val learningSuggestion: LearningSuggestionUi? = null,
        /* test61: high-but-plausible input needs explicit recheck. */
        val requiresInputRecheck: Boolean = false,
    ) : DoseDecisionUi
    data class NoInject(
        val reasonFa: String,
        val warningsFa: List<String> = emptyList(),
        val duplicateWarning: Boolean = false,
        val summaryFa: String? = null,
        val learningNoteFa: String? = null,
        val learningSuggestion: LearningSuggestionUi? = null,
    ) : DoseDecisionUi
    data class Ask(
        val reasonFa: String, val askWhoFa: String,
        val summaryFa: String? = null,
        /* test61: hard plausibility block gets its own red title. */
        val titleFa: String? = null,
        val critical: Boolean = false,
    ) : DoseDecisionUi
    data class RecheckGlucose(val reasonFa: String, val summaryFa: String? = null, val titleFa: String? = null) : DoseDecisionUi
}

data class HypoUiState(
    val step: Step = Step.ENTER_GLUCOSE,
    val instructionFa: String = "",
    val treatmentFa: String? = null,
    val retestInMinutesFa: String? = null,
    val errorFa: String? = null,
    val saving: Boolean = false,
) {
    enum class Step { ENTER_GLUCOSE, TREAT_AND_WAIT, RETEST, RECOVERED }
}

data class LogEntryUi(
    val id: String,
    val titleFa: String,
    val detailFa: String,
    val timeFa: String,
    val statusFa: String? = null, // آفلاین/حذف‌شده/اصلاح شد/تأیید نشده
    val editable: Boolean = false,
)

data class ReportUiState(
    val rangeLabelFa: String = "",
    val summaryLinesFa: List<String> = emptyList(),
    val emptyFa: String? = null,
    val exporting: Boolean = false,
    val rangeDays: Int = 14,
    val doctorLinesFa: List<String> = emptyList(),
    val foodLinesFa: List<String> = emptyList(),
    val statsLinesFa: List<String> = emptyList(),
)

data class ManagerUiState(
    val pinIsNew: Boolean = false,
    val pinErrorFa: String? = null,
    val pinChecking: Boolean = false,
    val unlocked: Boolean = false,
)

data class TitrationProposalUi(val key: String, val reasonFa: String, val titleFa: String = "قانون پلکانی پزشک")

/** test57: one explained change on the titration page — which
 *  insulin, from X to Y, since when, why, exact readings/dates,
 *  and the doctor's rule. All text is domain-finished. */
data class TitrationChangeItemUi(
    val key: String,
    val titleFa: String,
    val insulinFa: String,
    val fromToFa: String,
    val statusFa: String,
    val sinceFa: String,
    val reasonFa: String,
    val evidenceLinesFa: List<String> = emptyList(),
    val ruleFa: String = "",
)

data class TitrationChangeUiState(
    val items: List<TitrationChangeItemUi> = emptyList(),
    val emptyFa: String =
        "الان تغییری در کار نیست. هر وقت مقدار انسولین طبق " +
            "دستور پزشک عوض شود، برنامه خبر می‌دهد و دلیلش " +
            "همین‌جا می‌آید.",
)

data class DoctorOrderUiState(
    val coefficientFa: String = "",
    val correctionThresholdFa: String = "",
    val basalUnitsFa: String = "",
    val basalTimeFa: String = "",
    val errorFa: String? = null,
    val savedFa: String? = null,
    val ruleFa: String = "",
    val proposals: List<TitrationProposalUi> = emptyList(),
)

data class PermissionsUiState(
    val notificationsGranted: Boolean = false,
    val exactAlarmGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val fullScreenGranted: Boolean = true,
    val dndAccessGranted: Boolean = false,
    val testAlarmFa: String? = null,
)

data class FailedSyncItemUi(
    val id: String,
    val titleFa: String,
    val timeFa: String,
    val reasonFa: String,
    /** test42: ask the duplicate-window reason right here. */
    val needsDuplicateReason: Boolean = false,
)

data class PairingUiState(
    val connected: Boolean = false,
    /** Prefill for re-pairing (manager-entered, never baked in). */
    val savedEndpoint: String = "",
    val savedAlternateEndpoint: String = "",
    val deviceNameFa: String? = null,
    val lastSyncFa: String? = null,
    val busy: Boolean = false,
    val messageFa: String? = null,
    val errorFa: String? = null,
    val failedItems: List<FailedSyncItemUi> = emptyList(),
)

data class AnalysisSuggestionUi(
    val id: String,
    val textFa: String,
    val status: String = "pending",
)

data class AnalysisUiState(
    val statusFa: String = "هنوز تحلیلی درخواست نشده است.",
    val resultFa: String? = null,
    val busy: Boolean = false,
    val aiEnabled: Boolean = false,
    val aiConsentAtFa: String? = null,
    val aiPending: Boolean = false,
    val messageFa: String? = null,
    val errorFa: String? = null,
    val suggestions: List<AnalysisSuggestionUi> = emptyList(),
    val learningEnabled: Boolean = true,
    val learningDoctorConfirmed: Boolean = false,
    val learningApplyToDose: Boolean = false,
)

data class EducationUiState(
    val readIds: Set<String> = emptySet(),
    val highlightedLessonId: String? = null,
    val profileLabelFa: String = "",
    val legacyUnattributedCount: Int = 0,
    val legacyNoteFa: String? = null,
)

data class EmergencyUiState(
    val doctorName: String? = null,
    val doctorPhone: String? = null,
    val familyPhone: String? = null,
    val hospital: String? = null,
    val notes: String? = null,
    val doctorOrderFa: String? = null,
)

data class EmergencyEditUiState(
    val doctorName: String = "",
    val doctorPhone: String = "",
    val parentPhone: String = "",
    val hospital: String = "",
    val notes: String = "",
    val errorFa: String? = null,
    val savedFa: String? = null,
)

data class RoutineSlotUi(
    val eventWire: String,
    val labelFa: String,
    val managerTime: String,
    val appliedTime: String,
    val sourceFa: String,
    val stabilityFa: String,
    val sampleCount: Int,
    val weekdaySummaryFa: String,
    val weekendSummaryFa: String,
    val excludedSickDays: Int,
    val pinned: Boolean,
    val usesLearnedTime: Boolean,
    val constraintNoteFa: String? = null,
)

data class AlarmTimesUiState(
    val fastingEnabled: Boolean = true,
    val fastingTime: String = "07:00",
    val beforeLunchEnabled: Boolean = true,
    val beforeLunchTime: String = "12:30",
    val beforeSnackEnabled: Boolean = true,
    val beforeSnackTime: String = "16:30",
    val beforeDinnerEnabled: Boolean = true,
    val beforeDinnerTime: String = "19:00",
    val bedtimeEnabled: Boolean = true,
    val bedtimeTime: String = "23:30",
    val nightEnabled: Boolean = true,
    val nightTime: String = "03:00",
    val basalEnabled: Boolean = true,
    val twoHourAfterMealEnabled: Boolean = true,
    val hypoRetestEnabled: Boolean = true,
    /* test65: one switch per alarm/notification type. */
    val lateFatProteinEnabled: Boolean = true,
    val sickRecheckEnabled: Boolean = true,
    val ketoneRecheckEnabled: Boolean = true,
    val highRecheckEnabled: Boolean = true,
    val staleGlucoseEnabled: Boolean = true,
    val confirmInsulinEnabled: Boolean = true,
    val familyMessageNotifEnabled: Boolean = true,
    val appUpdateNotifEnabled: Boolean = true,
    val titrationNotifEnabled: Boolean = true,
    val adviceNotifEnabled: Boolean = true,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    val bypassSilentDnd: Boolean = true,
    val repeatMinutesFa: String = "15",
    val routineLearningEnabled: Boolean = true,
    val pinnedRoutineEvents: Set<String> = emptySet(),
    val routineDayTypeFa: String = "",
    val routineSlots: List<RoutineSlotUi> = emptyList(),
    /** test65: without a manager session only the critical
     * reminders (night check, basal, hypo retest, ketone recheck)
     * cannot be turned off on this screen; every other type is
     * PIN-free. The controller enforces the same rule. */
    val managerUnlocked: Boolean = false,
    val errorFa: String? = null,
    val savedFa: String? = null,
)

/** Persian digits for display; input fields keep raw text and normalize. */
fun faDigits(text: String): String {
    val fa = "۰۱۲۳۴۵۶۷۸۹"
    return buildString(text.length) {
        for (c in text) append(if (c in '0'..'9') fa[c - '0'] else c)
    }
}

fun faNumber(value: Double, decimals: Int = 0): String =
    faDigits(String.format(java.util.Locale.US, "%.${decimals}f", value))
        .replace('.', '٫')

/** Accept Persian/Arabic digits typed on any keyboard; return ASCII digits. */
/** Sanitizes numeric input; null = reject the edit (keep old value).
 *  Integer field: "70.0" -> "70", "70.5" rejected, junk rejected.
 *  Decimal field: one dot, digits only. */
fun sanitizeNumberInput(raw: String, decimal: Boolean): String? {
    val norm = normalizeDigits(raw.trim())
    if (norm.isEmpty()) return ""
    if (decimal) {
        return if (Regex("^\\d*(\\.\\d*)?$").matches(norm) &&
            norm != ".") norm else null
    }
    if (Regex("^\\d+$").matches(norm)) return norm
    /* U54-05: a trailing dot is a transient typing state, kept
       as-is («70.»). Collapsing it to «70» made the next typed
       0 land as 700; with the dot kept, «70.0» sanitizes to 70. */
    if (Regex("^\\d+\\.$").matches(norm)) return norm
    val d = norm.toDoubleOrNull() ?: return null
    if (!d.isFinite() || d < 0 || d != kotlin.math.floor(d)) return null
    if (!Regex("^\\d+(\\.0+)?$").matches(norm)) return null
    return d.toLong().toString()
}

fun normalizeDigits(text: String): String = buildString(text.length) {
    for (c in text) append(
        when (c) {
            in '۰'..'۹' -> '0' + (c - '۰')
            in '٠'..'٩' -> '0' + (c - '٠')
            '٫', ',' -> '.'
            else -> c
        }
    )
}
