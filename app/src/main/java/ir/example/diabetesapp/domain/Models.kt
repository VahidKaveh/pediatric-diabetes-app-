package ir.example.diabetesapp.domain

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
}

/** One rapid-insulin dose that was actually injected. */
data class RapidDose(val units: Double, val atMs: Long)

/** Neutral public placeholders. No child's regimen ships in source:
 *  the manager enters the treating clinician's order in settings, and
 *  an existing install keeps its stored/server settings on upgrade.
 *  Coefficient 1.0 and basal 0 mean "not set yet", never a prescription. */
object DoctorDefaults {
    const val COEFFICIENT = 1.0
    const val CORRECTION_THRESHOLD = 150.0
    const val CORRECTION_DIVISOR = 100.0
    const val ROUNDING_STEP = 1.0
    const val BASAL_UNITS = 0.0
    const val BASAL_TIME = "11:00"
    const val HYPO_THRESHOLD = 70.0
    const val HYPO_MINUTES = 15
    const val KETONE_THRESHOLD = 250.0
    const val KETONE_PERSISTENCE_MINUTES = 120
    const val DUPLICATE_HOURS = 3.0
    const val BEDTIME_TIME = "22:00"
    const val TWO_HOUR_MINUTES = 120
    const val NIGHT_CHECK_TIME = "03:00"
}
