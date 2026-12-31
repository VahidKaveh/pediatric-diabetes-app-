package ir.ckar.diabetesapp.domain

import kotlin.math.max
import kotlin.math.roundToInt

/* Glucose freshness for meal/snack calculation (port of 1.8.21
 * glucose-age.ts + snack-flow.ts).
 * A recent reading may be reused WITH its time shown; it is never
 * silently treated as "now". Zero-unit food needs no fresh test.
 * Carb food / correction with a reading older than 30 minutes asks
 * for a fresh test. */

const val GLUCOSE_FRESH_MINUTES = 30

data class GlucoseAge(
    val ageMinutes: Int,
    /* Exact age; freshness compares this, not the rounded display. */
    val exactAgeMinutes: Double,
    val stale: Boolean,
    val needsFresh: Boolean,
    val zeroUnitOk: Boolean,
    val future: Boolean,
    val invalid: Boolean,
)

fun assessGlucoseAge(
    measuredAtMs: Long?, nowMs: Long, foodUnits: Double,
): GlucoseAge {
    val invalid = measuredAtMs == null
    val exactAgeMinutes = if (invalid) {
        Double.POSITIVE_INFINITY
    } else (nowMs - measuredAtMs!!) / 60000.0
    /* Beyond 5 minutes of clock skew a future stamp is not fresh. */
    val future = !invalid && exactAgeMinutes < -5
    val stale = invalid || future ||
        exactAgeMinutes > GLUCOSE_FRESH_MINUTES
    val zeroUnitOk = foodUnits <= 0 && !invalid && !future
    return GlucoseAge(
        ageMinutes = if (invalid) 0 else max(0, exactAgeMinutes.roundToInt()),
        exactAgeMinutes = exactAgeMinutes,
        stale = stale, zeroUnitOk = zeroUnitOk,
        future = future, invalid = invalid,
        needsFresh = stale && !zeroUnitOk,
    )
}

/**
 * test26/C02: a meal saved at a manual (past) time with a glucose
 * value typed for that meal must not carry a measured-at AFTER the
 * meal time — the server rightly rejected such payloads and the age
 * went negative. The reading belongs to the meal, so it is stamped
 * at the meal time; a genuinely earlier reading keeps its real time.
 */
fun mealGlucoseMeasuredAtMs(measuredAtMs: Long, mealAtMs: Long): Long =
    minOf(measuredAtMs, mealAtMs)

/** Glucose age in minutes, never negative. */
fun glucoseAgeMinutes(measuredAtMs: Long, atMs: Long): Double =
    max(0.0, (atMs - measuredAtMs) / 60000.0)

data class LastGlucoseReading(val value: Double, val measuredAtMs: Long)

/** The last REAL measured reading. A meal that reused an earlier
 *  reading as context only points back to the original measurement
 *  time, and without that time it is ignored entirely. */
fun lastMeasuredReading(
    entries: List<LogEntry>, nowMs: Long,
): LastGlucoseReading? {
    var best: LastGlucoseReading? = null
    for (e in entries) {
        if (e.kind != EntryKind.GLUCOSE && e.kind != EntryKind.MEAL) continue
        if (!e.trusted || e.deletedAtMs != null) continue
        /* A stored 0/negative is corrupt, not a reading. */
        val value = e.glucose?.takeIf { it.isFinite() && it > 0 } ?: continue
        if (e.isContextOnly && e.glucoseMeasuredAtMs == null) continue
        val ms = if (e.isContextOnly) {
            e.glucoseMeasuredAtMs!!
        } else e.glucoseMeasuredAtMs ?: e.occurredAtMs
        if (ms > nowMs + 5 * 60000) continue
        if (best == null || ms > best.measuredAtMs) {
            best = LastGlucoseReading(value, ms)
        }
    }
    return best
}

/* ---------- snack flow state: ONE clear state ---------- */

sealed interface SnackFlowState {
    data class ZeroCarb(
        val lastGlucose: LastGlucoseReading?,
        val ageMinutes: Int?,
        /* test47: exact age; 30:24 must not read as fresh. */
        val exactAgeMinutes: Double? = null,
    ) : SnackFlowState

    data class CarbNeedsFresh(
        val lastGlucose: LastGlucoseReading?,
        val ageMinutes: Int?,
        val hasUnknownCarbs: Boolean,
    ) : SnackFlowState

    data class CarbFresh(
        val lastGlucose: LastGlucoseReading,
        val ageMinutes: Int,
        val hasUnknownCarbs: Boolean,
    ) : SnackFlowState
}

fun snackFlowState(
    foodUnits: Double,
    hasUnknownCarbs: Boolean,
    lastGlucose: LastGlucoseReading?,
    nowMs: Long,
    /* Real carbohydrate grams incl. «zero-unit» foods: a pile of
       zero-unit foods with real carbs is not a zero-carb snack. */
    carbsG: Double = foodUnits * 15,
): SnackFlowState {
    val age = lastGlucose?.let {
        assessGlucoseAge(it.measuredAtMs, nowMs, foodUnits)
    }
    if (!hasUnknownCarbs &&
        ((foodUnits <= 0 && carbsG <= 7) ||
            (foodUnits <= 0.15 && carbsG <= 3))
    ) {
        return SnackFlowState.ZeroCarb(
            lastGlucose, age?.ageMinutes, age?.exactAgeMinutes)
    }
    if (lastGlucose == null || age == null || age.stale) {
        return SnackFlowState.CarbNeedsFresh(
            lastGlucose, age?.ageMinutes, hasUnknownCarbs,
        )
    }
    return SnackFlowState.CarbFresh(
        lastGlucose, age.ageMinutes, hasUnknownCarbs,
    )
}

/** The one message for the state, plain Persian for the mother. */
fun snackFlowMessageFa(state: SnackFlowState): String = when (state) {
    is SnackFlowState.ZeroCarb -> {
        val last = state.lastGlucose
        when {
            last != null && last.value >= 180 &&
                (state.ageMinutes == null ||
                    state.ageMinutes > GLUCOSE_FRESH_MINUTES) ->
                "این خوراکی انسولین غذا نمی‌خواهد، ولی قند قبلی " +
                    "${faNum(last.value)} ساعت " +
                    "${tehranTimeFa(last.measuredAtMs)} بالا بوده است؛ " +
                    "قند تازه بگیر تا اصلاحی حساب شود."
            last != null ->
                if ((state.exactAgeMinutes
                        ?: (state.ageMinutes ?: 999).toDouble()) <=
                    GLUCOSE_FRESH_MINUTES
                ) {
                    "این خوراکی انسولین غذا نمی‌خواهد؛ اگر قند تازه " +
                        "بالا بود، اصلاحی فقط همراه غذا یا در چک دو " +
                        "ساعت بعد وعده حساب می‌شود."
                } else {
                    "این خوراکی انسولین نمی‌خواهد؛ قند قبلی کهنه فقط برای " +
                        "و در محاسبه اعمال نمی‌شود."
                }
            else ->
                "این خوراکی انسولین غذا نمی‌خواهد؛ قند الان را بنویس تا " +
                    "اگر بالا بود، اصلاحی حساب شود."
        }
    }
    is SnackFlowState.CarbNeedsFresh -> {
        val food = if (state.hasUnknownCarbs) {
            "کربوهیدرات این خوراکی معلوم نیست"
        } else "این خوراکی کربوهیدرات دارد"
        val last = state.lastGlucose
        if (last == null || state.ageMinutes == null) {
            "$food و قند تازه نداریم؛ قند تازه بگیر."
        } else {
            val approx = if (state.ageMinutes >= 90) {
                "حدود ${faNum((state.ageMinutes / 60.0).roundToInt())} ساعت پیش"
            } else "${faNum(state.ageMinutes)} دقیقه پیش"
            "$food و قند قبلی ${faNum(last.value)} ساعت " +
                "${tehranTimeFa(last.measuredAtMs)} ($approx) است؛ قند تازه بگیر."
        }
    }
    is SnackFlowState.CarbFresh ->
        "قند ${faNum(state.lastGlucose.value)} ساعت " +
            "${tehranTimeFa(state.lastGlucose.measuredAtMs)} " +
            "(${faNum(state.ageMinutes)} دقیقه پیش) برای حساب استفاده می‌شود."
}

/* ---------- unknown-carb foods: remembered, never zero ---------- */

data class UnknownFood(
    val clientKey: String,
    val name: String,
    val eaten: Double,
    val unitFa: String,
)

private fun unknownNameKey(name: String): String =
    name.trim().replace(Regex("\\s+"), " ")

/** Server list wins; local items the server does not have stay. */
fun mergeUnknownFoods(
    server: List<UnknownFood>, local: List<UnknownFood>,
): List<UnknownFood> {
    val byName = LinkedHashMap<String, UnknownFood>()
    for (u in server) byName[unknownNameKey(u.name)] = u
    for (u in local) {
        val key = unknownNameKey(u.name)
        if (key.isNotEmpty() && key !in byName) {
            byName[key] = u.copy(clientKey = "local:$key")
        }
    }
    return byName.values.toList()
}

/** Local items that still need to be sent to the server. */
fun unknownMigrationCandidates(
    server: List<UnknownFood>, local: List<UnknownFood>,
): List<UnknownFood> {
    val serverNames = server.map { unknownNameKey(it.name) }.toSet()
    val seen = mutableSetOf<String>()
    return local.filter { u ->
        val key = unknownNameKey(u.name)
        when {
            key.isEmpty() || key in serverNames || key in seen -> false
            !(u.eaten > 0) || u.unitFa.isEmpty() -> false
            else -> { seen += key; true }
        }
    }
}
