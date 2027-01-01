package ir.ckar.diabetesapp.domain

/* Typed log-entry model shared by every domain engine. The data layer
 * maps stored rows / server payloads into this shape; engines never
 * see raw JSON, Android types, or storage. All instants are epoch ms.
 * Unknown values stay null — never silently zero. */

enum class MealKey(val wire: String, val fa: String) {
    BREAKFAST("breakfast", "صبحانه"),
    LUNCH("lunch", "ناهار"),
    DINNER("dinner", "شام"),
    SNACK("snack", "میان‌وعده");

    companion object {
        fun fromWire(wire: String?): MealKey? =
            entries.firstOrNull { it.wire == wire }
    }
}

enum class EntryKind(val wire: String) {
    GLUCOSE("glucose"), MEAL("meal"), BASAL("basal"),
    HYPO("hypo"), NOTE("note"), UNKNOWN("");

    companion object {
        fun fromWire(wire: String?): EntryKind =
            entries.firstOrNull { it.wire == wire } ?: UNKNOWN
    }
}

/* Wire status strings are part of the family server protocol and are
 * kept verbatim: meal = pending/injected/no_insulin/not_injected,
 * basal = done/missed/pending, glucose/hypo = recorded. */

data class EntryItem(
    val name: String = "",
    val description: String = "",
    val foodId: String? = null,
    val factor: Double = 1.0,
)

data class HypoReading(val glucose: Double, val atMs: Long)

data class SnackContext(
    val activity: Boolean = false,
    val illness: Boolean = false,
    val fever: Boolean = false,
    val highFatProtein: Boolean = false,
)

data class FatProteinSnapshot(
    val high: Boolean = false,
    val level: String = "unknown",
    val knownFatG: Double? = null,
    val knownProteinG: Double? = null,
    val unknownCount: Int = 0,
    val tipDoneCount: Int = 0,
    val tipCount: Int = 0,
    val lateCheckMinutes: Int? = null,
)

data class PredictionSnapshot(
    val predictedEndGlucose: Double? = null,
    val predictedLateGlucose: Double? = null,
)

data class LogEntry(
    val id: String,
    val clientMutationId: String? = null,
    val kind: EntryKind,
    val status: String,
    val occurredAtMs: Long,
    val deletedAtMs: Long? = null,
    val unverifiedImport: Boolean = false,
    val queueFailed: Boolean = false,
    val unconfirmedDraft: Boolean = false,
    /* meal / glucose payload */
    val meal: MealKey? = null,
    val label: String = "",
    val glucose: Double? = null,
    val glucoseMeasuredAtMs: Long? = null,
    val glucoseContextOnly: Boolean = false,
    val glucoseAgeMinutes: Double? = null,
    val foodUnits: Double? = null,
    val hasUnknownCarbs: Boolean = false,
    val items: List<EntryItem> = emptyList(),
    /* dose snapshot */
    val actualUnits: Double? = null,
    val finalUnits: Double? = null,
    val rawDose: Double? = null,
    val coefficient: Double? = null,
    val correction: Double? = null,
    /* Doctor-ordered rapid correction at the two-hour post-meal check.
       It is stored as a meal-kind dose for protocol compatibility, but
       it is not food and must not drive meal/alarm/titration logic. */
    val dosePurpose: String? = null,
    /* test45: the correction for this entry's glucose was merged
       into this meal/snack dose (payload mergedCorrection). It was
       dropped on decode, so a pending correction merged into a
       snack logged on another phone/server never closed. */
    val mergedCorrection: Boolean = false,
    /* test47: explicit identity of the pending correction row this
       meal consumed; closing by glucose value alone is a guess. */
    val mergedCorrectionEntryId: String? = null,
    val pendingRemindAtMs: Long? = null,
    /* test49: real injection instant, separate from meal/decision
       time (occurredAtMs). Overlap/IOB gates use this. */
    val actualInjectedAtMs: Long? = null,
    val correctionForEntryKey: String? = null,
    val previousRapidUnits: Double? = null,
    val previousRapidAtMs: Long? = null,
    /* basal payload */
    val basalUnits: Double? = null,
    /* S54-15: recorded basal was reduced for a low glucose
       (payload reducedForLowGlucose/lowGlucose); the doctor
       report notes it instead of showing a bare lower number. */
    val basalReducedForLowGlucose: Boolean = false,
    val basalLowGlucose: Double? = null,
    /* context */
    val snackContext: SnackContext = SnackContext(),
    val fatProtein: FatProteinSnapshot? = null,
    val prediction: PredictionSnapshot? = null,
    /* ketone / illness */
    val ketoneResult: String? = null,
    val ketoneCheckedAtMs: Long? = null,
    val sickDay: Boolean = false,
    val symptoms: List<String> = emptyList(),
    /* hypo payload */
    val readings: List<HypoReading> = emptyList(),
    val finalGlucose: Double? = null,
    val note: String = "",
    /* test66: family's own explanation, shown in diary. */
    val userNoteFa: String = "",
) {
    /** Imported-but-unreviewed / server-refused rows drive nothing. */
    val trusted: Boolean get() = !unverifiedImport && !queueFailed

    /* test49: a queueFailed row was still recorded on this phone:
       an injected dose in it really happened and must block a
       second correction; only sync state failed. Unverified
       imports stay excluded from every safety gate. */
    val safetyRecord: Boolean get() = !unverifiedImport

    /** Instant the rapid was actually injected. */
    val rapidAtMs: Long get() = actualInjectedAtMs ?: occurredAtMs

    /** A reused older reading on a meal is not a measurement then. */
    val isContextOnly: Boolean
        get() = kind == EntryKind.MEAL &&
            (glucoseContextOnly || (glucoseAgeMinutes ?: 0.0) > 0)

    val key: String get() = clientMutationId ?: id

    val isPostMealCorrection: Boolean
        get() = dosePurpose == POST_MEAL_CORRECTION_PURPOSE ||
            dosePurpose == STANDALONE_CORRECTION_PURPOSE ||
            dosePurpose == "postMealCorrection" ||
            correctionForEntryKey != null ||
            label.trim().startsWith("اصلاحی")

    companion object {
        const val POST_MEAL_CORRECTION_PURPOSE = "post_meal_correction"
        const val STANDALONE_CORRECTION_PURPOSE = "standalone_correction"
    }
}

/** One rapid-insulin dose that was actually injected. */
/**
 * test45: a pending correction is already done when the family
 * merged it into a later injected meal/snack (mergedCorrection,
 * same glucose) or injected the correction itself — possibly
 * logged on another phone or directly on the server. A
 * correction pending on one phone, merged into a night snack
 * injected and logged on the server, must not keep asking
 * «اصلاحی هنوز تزریق نشده؛ زدی یا نزدی؟».
 * Such a pending row must drive no card, alarm or notification.
 *
 * test55: the same holds for a PLAIN pending meal/snack
 * (dosePurpose == null), which the correction-only gate above
 * never closed. A snack decision pending on the phone whose
 * dose was injected and logged directly on the server as a
 * separate injected row must not keep asking «انسولین را زدی
 * یا نزدی» after sync. A server/other-phone
 * injected row closes the pending card when it is the same dose:
 * same meal, same units, injected within the duplicate window
 * (-5 min..+3 h of the decision), and no contradicting glucose
 * or food amount. Anything weaker (different meal/dose, a
 * correction row, a contradicting reading) keeps the card: an
 * unconfirmed dose must never be hidden by a guess. The pending
 * row itself stays in the log; only card/alarm/notification stop.
 *
 * The same-units gate alone is too narrow: the family may
 * inject a different number of units than the phone suggested,
 * and the server row may be stamped with the meal start,
 * minutes before the decision. When identity is strong (same
 * meal, the SAME fresh glucose value on both rows, food amount
 * within 0.6 units on both rows, injected row within
 * -45 min..+3 h), the injected row IS that snack even if the
 * family injected a different number of units than the phone
 * suggested. Without that strong identity the same-units rule
 * above still applies unchanged.
 */
fun LogEntry.pendingClosedBy(entries: List<LogEntry>): LogEntry? {
    if (kind != EntryKind.MEAL || status != "pending" ||
        deletedAtMs != null
    ) return null
    val pendingUnits = actualUnits ?: finalUnits ?: 0.0
    return entries.firstOrNull { other ->
        val otherUnits = other.actualUnits ?: other.finalUnits ?: 0.0
        other.key != key && other.safetyRecord &&
            other.deletedAtMs == null &&
            other.kind == EntryKind.MEAL && other.status == "injected" &&
            otherUnits > 0 &&
            (
                /* test49: an explicit identity link closes the card
                   whenever the resolving dose was logged (another
                   phone may sync hours later); the fixed window
                   below guards only the legacy value fallback. */
                other.mergedCorrectionEntryId == key ||
                other.mergedCorrectionEntryId == id ||
                if (dosePurpose != null) {
                    // The correction itself was injected and logged.
                    (other.isPostMealCorrection &&
                        correctionForEntryKey != null &&
                        other.correctionForEntryKey ==
                        correctionForEntryKey) ||
                        // Legacy fallback: merged into an injected
                        // meal/snack from the SAME fingerstick — same
                        // value AND measurement times within 2 minutes.
                        // Value+proximity alone never closes a row: two
                        // distinct tests can share a value minutes apart.
                        (other.occurredAtMs >= occurredAtMs - 5 * 60000L &&
                            other.occurredAtMs <=
                            occurredAtMs + 3 * 3600000L &&
                            other.mergedCorrection &&
                            !other.isPostMealCorrection &&
                            other.mergedCorrectionEntryId == null &&
                            glucose != null && other.glucose != null &&
                            kotlin.math.abs(other.glucose - glucose) < 0.5 &&
                            run {
                                val mine = glucoseMeasuredAtMs ?: occurredAtMs
                                val otherMeasured =
                                    other.glucoseMeasuredAtMs
                                        ?: other.glucoseAgeMinutes?.let {
                                            other.occurredAtMs -
                                                (it * 60000).toLong()
                                        }
                                otherMeasured != null &&
                                    kotlin.math.abs(
                                        otherMeasured - mine) <= 2 * 60000L
                            })
                } else {
                    /* test55: plain meal/snack logged injected on
                       the server / another phone as its own row.
                       test56: strong identity (same meal, same
                       fresh glucose, near-equal food amount)
                       closes it even when the family injected a
                       different dose than suggested and the
                       server row is stamped at meal start, a
                       few minutes before the phone decision. */
                    !other.isPostMealCorrection &&
                        other.dosePurpose == null &&
                        meal != null && other.meal == meal &&
                        pendingUnits > 0 &&
                        (
                            (
                                /* Strong identity: units may
                                   differ from the suggestion. */
                                glucose != null &&
                                    other.glucose != null &&
                                    kotlin.math.abs(
                                        other.glucose - glucose) < 0.5 &&
                                    /* Same fingerstick when both
                                       measurement times are known
                                       (a small glucoseAgeMinutes
                                       still counts). */
                                    run {
                                        val mine = glucoseMeasuredAtMs
                                        val theirs =
                                            other.glucoseMeasuredAtMs
                                        mine == null || theirs == null ||
                                            kotlin.math.abs(
                                                theirs - mine) <=
                                                15 * 60000L
                                    } &&
                                    foodUnits != null &&
                                    other.foodUnits != null &&
                                    kotlin.math.abs(
                                        other.foodUnits -
                                            foodUnits) <= 0.6 &&
                                    /* test74 (C73-13): without a
                                       measured time on both rows the
                                       window is short, so an identical
                                       snack hours later stays its own
                                       decision. */
                                    other.rapidAtMs >=
                                        occurredAtMs - 45 * 60000L &&
                                    other.rapidAtMs <=
                                        occurredAtMs +
                                        if (glucoseMeasuredAtMs != null &&
                                            other.glucoseMeasuredAtMs != null
                                        ) 3 * 3600000L else 45 * 60000L
                                ) ||
                                (
                                    kotlin.math.abs(
                                        otherUnits - pendingUnits) < 0.01 &&
                                        other.rapidAtMs >=
                                            occurredAtMs - 5 * 60000L &&
                                        other.rapidAtMs <=
                                            occurredAtMs +
                                            3 * 3600000L &&
                                        /* A contradicting fresh
                                           reading means a different
                                           decision; a missing/context
                                           reading on either row
                                           cannot contradict. */
                                        (glucose == null ||
                                            other.glucose == null ||
                                            isContextOnly ||
                                            other.isContextOnly ||
                                            kotlin.math.abs(
                                                other.glucose -
                                                    glucose) < 0.5) &&
                                        (foodUnits == null ||
                                            other.foodUnits == null ||
                                            kotlin.math.abs(
                                                other.foodUnits -
                                                    foodUnits) <= 0.6)
                                    )
                            )
                }
                )
    }
}

/** Pending rows that still need the family (not already closed). */
fun List<LogEntry>.openPendingMeals(): List<LogEntry> =
    filter {
        it.kind == EntryKind.MEAL && it.status == "pending" &&
            it.deletedAtMs == null && it.safetyRecord &&
            it.pendingClosedBy(this) == null
    }

data class RapidDose(val units: Double, val atMs: Long)

/** Current clinician-order defaults requested for this family build.
 *  Stored/server settings still win on upgrade, except the one-time
 *  1.2 -> 1.5 migration in SettingsCodec. */
object DoctorDefaults {
    const val COEFFICIENT = 1.5
    const val TARGET_LOW = 80.0
    const val TARGET_HIGH = 150.0
    const val CORRECTION_THRESHOLD = 150.0
    const val CORRECTION_DIVISOR = 100.0
    const val ROUNDING_STEP = 1.0
    const val BASAL_UNITS = 21.0
    const val BASAL_TIME = "11:00"
    const val HYPO_THRESHOLD = 70.0
    const val HYPO_MINUTES = 15
    const val KETONE_THRESHOLD = 250.0
    const val KETONE_PERSISTENCE_MINUTES = 120
    const val DUPLICATE_HOURS = 3.0
    const val BEDTIME_TIME = "23:30"
    const val TWO_HOUR_MINUTES = 120
    const val NIGHT_CHECK_TIME = "03:00"
    /* Family wake/fasting window: fasting check
       belongs to 09:00-09:30; nothing wakes him before it and the
       alarm itself waits until the window ends. */
    const val FASTING_WINDOW_START = "09:00"
    const val FASTING_WINDOW_END = "09:30"
    const val FASTING_WINDOW_MINUTES = 30
}
