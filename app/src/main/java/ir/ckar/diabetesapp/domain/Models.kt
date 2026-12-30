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
    val pendingRemindAtMs: Long? = null,
    val correctionForEntryKey: String? = null,
    val previousRapidUnits: Double? = null,
    val previousRapidAtMs: Long? = null,
    /* basal payload */
    val basalUnits: Double? = null,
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
) {
    /** Imported-but-unreviewed / server-refused rows drive nothing. */
    val trusted: Boolean get() = !unverifiedImport && !queueFailed

    /** A reused older reading on a meal is not a measurement then. */
    val isContextOnly: Boolean
        get() = kind == EntryKind.MEAL &&
            (glucoseContextOnly || (glucoseAgeMinutes ?: 0.0) > 0)

    val key: String get() = clientMutationId ?: id

    val isPostMealCorrection: Boolean
        get() = dosePurpose == POST_MEAL_CORRECTION_PURPOSE ||
            dosePurpose == STANDALONE_CORRECTION_PURPOSE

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
 * logged on another phone or directly on the server. Witnessed
 * 2026-12-30: glucose 201, correction pending on the father's
 * phone, night snack + 6 units injected and logged on the
 * server, yet «اصلاحی هنوز تزریق نشده؛ زدی یا نزدی؟» stayed.
 * Such a pending row must drive no card, alarm or notification.
 */
fun LogEntry.pendingClosedBy(entries: List<LogEntry>): LogEntry? {
    if (kind != EntryKind.MEAL || status != "pending" ||
        dosePurpose == null || deletedAtMs != null
    ) return null
    return entries.firstOrNull { other ->
        other.key != key && other.trusted && other.deletedAtMs == null &&
            other.kind == EntryKind.MEAL && other.status == "injected" &&
            other.occurredAtMs >= occurredAtMs - 5 * 60000L &&
            other.occurredAtMs <= occurredAtMs + 3 * 3600000L &&
            ((other.actualUnits ?: other.finalUnits ?: 0.0) > 0) &&
            (
                // The correction itself was injected and logged.
                (other.isPostMealCorrection &&
                    correctionForEntryKey != null &&
                    other.correctionForEntryKey == correctionForEntryKey) ||
                    // Merged into an injected meal/snack carrying
                    // the same glucose reading.
                    (other.mergedCorrection && !other.isPostMealCorrection &&
                        glucose != null && other.glucose != null &&
                        kotlin.math.abs(other.glucose - glucose) < 0.5 &&
                        /* Same fingerstick, not just same value:
                           when both measurement times are known
                           they must agree (tonight both 22:53). */
                        if (glucoseMeasuredAtMs != null &&
                            other.glucoseMeasuredAtMs != null
                        ) kotlin.math.abs(
                            other.glucoseMeasuredAtMs -
                                glucoseMeasuredAtMs) <= 10 * 60000L
                        else other.occurredAtMs - occurredAtMs in
                            0..60 * 60000L)
                )
    }
}

/** Pending rows that still need the family (not already closed). */
fun List<LogEntry>.openPendingMeals(): List<LogEntry> =
    filter {
        it.kind == EntryKind.MEAL && it.status == "pending" &&
            it.deletedAtMs == null && it.trusted &&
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
