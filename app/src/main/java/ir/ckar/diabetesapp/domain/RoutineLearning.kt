package ir.ckar.diabetesapp.domain

import java.time.DayOfWeek
import java.time.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/* Adaptive Daily Routine Learning Engine (Phase 4 — pure logic, no
 * Android imports, no dose/titration changes).
 *
 * Learns the family's usual Tehran wall-clock time for each daily
 * routine event from recent valid, non-illness logs:
 *  - Recency weighting: exponential decay with 14-day half-life
 *    (w = 0.5 ^ (ageDays / 14)).
 *  - Day-type split: Thursday & Friday = WEEKEND; Sat..Wed = WEEKDAY.
 *  - Robust statistics: circular weighted median (handles midnight
 *    wraparound & outliers) + weighted MAD for spread/stability.
 *  - Safe fallback: weekend (<4 samples) -> weekday (<5 samples) ->
 *    Manager configured time.
 *  - Bounded gradual shift: max ±60 min from Manager base time and
 *    max ±15 min change per day from the previously applied time.
 *  - Variable routine damping: when weighted MAD > 40 min, shrink
 *    the suggested offset by 50% toward Manager time.
 *  - Medical safety: NEVER modifies dose calculations, titration, or
 *    doctor-ordered check alarms (2-hour post-meal, hypo retest,
 *    ketone recheck, sick recheck, late fat/protein, high recheck). */

enum class RoutineEvent(
    val wire: String,
    val labelFa: String,
    val alarmSlotId: String?,
) {
    FASTING("fasting", "قند ناشتا", "fasting"),
    BREAKFAST("breakfast", "صبحانه", null),
    LUNCH("beforeLunch", "ناهار", "beforeLunch"),
    DINNER("beforeDinner", "شام", "beforeDinner"),
    BASAL("basal", "انسولین پایه", "basal"),
    BEDTIME("bedtime", "قبل خواب", "bedtime"),
    NIGHT("night", "چک شب", "night");

    companion object {
        fun fromWire(wire: String?): RoutineEvent? =
            entries.firstOrNull { it.wire == wire }
    }
}

enum class RoutineDayType(val wire: String, val labelFa: String) {
    WEEKDAY("weekday", "روز عادی"),
    WEEKEND("weekend", "پنج‌شنبه و جمعه"),
}

enum class RoutineStability(val labelFa: String) {
    INSUFFICIENT("داده کم"),
    STABLE("ثابت"),
    MODERATE("نسبتاً ثابت"),
    VARIABLE("متغیر"),
}

enum class RoutineSource(val labelFa: String) {
    MANAGER("ساعت مدیر"),
    PINNED("قفل دستی"),
    LEARNED_WEEKDAY("یادگرفته‌شده (روز عادی)"),
    LEARNED_WEEKEND("یادگرفته‌شده (آخر هفته)"),
    LEARNED_WEEKDAY_FALLBACK("یادگرفته‌شده (پشتیبان روز عادی)"),
}

/**
 * test26/K01: basal insulin and the doctor-ordered night check are
 * ALWAYS locked. Routine learning must never move them — not via a
 * stored unpinned set, not via the manager UI toggle, not via a
 * stale learned-times map. Only the manager editing the alarm time
 * itself changes them.
 */
val ALWAYS_LOCKED_ROUTINE_EVENTS: Set<String> = setOf(
    RoutineEvent.BASAL.wire, RoutineEvent.NIGHT.wire,
)

/** Default locked events: the always-locked doctor-ordered times. */
val DEFAULT_PINNED_ROUTINE_EVENTS: Set<String> = ALWAYS_LOCKED_ROUTINE_EVENTS

/** Pinned set with the always-locked events forced in. */
fun withAlwaysLockedRoutineEvents(pinned: Set<String>): Set<String> =
    pinned + ALWAYS_LOCKED_ROUTINE_EVENTS

data class RoutineSettings(
    /** ON by default with safe fallback to Manager time until enough logs exist. */
    val enabled: Boolean = true,
    /** Event wire IDs pinned manually by Manager (never auto-shifted). */
    val pinnedEvents: Set<String> = DEFAULT_PINNED_ROUTINE_EVENTS,
    /** Last applied effective minute-of-day keyed by "eventWire:dayTypeWire". */
    val lastAppliedMinutes: Map<String, Int> = emptyMap(),
    /** Tehran YYYY-MM-DD key when lastAppliedMinutes was last stepped. */
    val lastAppliedDayKey: String = "",
)

data class RoutineBucketEstimate(
    val dayType: RoutineDayType,
    val sampleCount: Int,
    val effectiveWeight: Double,
    val medianMinutes: Int?,
    val weightedMadMinutes: Double?,
    val stability: RoutineStability,
)

data class RoutineEventPlan(
    val event: RoutineEvent,
    val managerMinutes: Int,
    val managerTime: String,
    val appliedMinutes: Int,
    val appliedTime: String,
    val targetMinutes: Int,
    val targetTime: String,
    val activeDayType: RoutineDayType,
    val source: RoutineSource,
    val stability: RoutineStability,
    val sampleCount: Int,
    val weightedMadMinutes: Double?,
    val shiftFromManagerMinutes: Int,
    val pinned: Boolean,
    val weekdayEstimate: RoutineBucketEstimate,
    val weekendEstimate: RoutineBucketEstimate,
    val excludedSickDaySamples: Int,
    val constraintNoteFa: String? = null,
) {
    val usesLearnedTime: Boolean
        get() = source == RoutineSource.LEARNED_WEEKDAY ||
            source == RoutineSource.LEARNED_WEEKEND ||
            source == RoutineSource.LEARNED_WEEKDAY_FALLBACK
}

data class RoutineScheduleResult(
    val enabled: Boolean,
    val todayDayKey: String,
    val todayDayType: RoutineDayType,
    val plans: Map<RoutineEvent, RoutineEventPlan>,
    val updatedSettings: RoutineSettings,
) {
    /** Map of alarm slot IDs ("fasting", "beforeLunch", "beforeDinner",
     *  "basal", "bedtime", "night") to their safe effective HH:mm time. */
    val effectiveAlarmTimes: Map<String, String>
        get() = buildMap {
            for ((event, plan) in plans) {
                val slotId = event.alarmSlotId ?: continue
                put(slotId, plan.appliedTime)
            }
        }

    /* Sol audit: tomorrow's slot uses tomorrow's day-type estimate
       (clamped to manager ±60 and one daily shift from today),
       never today's learned time rolled forward unchanged. */
    fun effectiveAlarmTimesFor(dayType: RoutineDayType): Map<String, String> =
        buildMap {
            for ((event, plan) in plans) {
                val slotId = event.alarmSlotId ?: continue
                if (dayType == todayDayType || plan.pinned) {
                    put(slotId, plan.appliedTime); continue
                }
                val est = if (dayType == RoutineDayType.WEEKEND) {
                    plan.weekendEstimate
                } else plan.weekdayEstimate
                val median = est.medianMinutes
                if (median == null) {
                    put(slotId, plan.appliedTime); continue
                }
                val drift = circularDiffMinutes(plan.managerMinutes, median)
                    .coerceIn(
                        -RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
                        RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
                    )
                val target = normalizeMinutesOfDay(
                    plan.managerMinutes + drift,
                )
                val shift = circularDiffMinutes(plan.appliedMinutes, target)
                    .coerceIn(
                        -RoutineConstants.MAX_SHIFT_PER_DAY_MINUTES,
                        RoutineConstants.MAX_SHIFT_PER_DAY_MINUTES,
                    )
                put(
                    slotId,
                    minutesToHhMm(
                        normalizeMinutesOfDay(plan.appliedMinutes + shift),
                    ),
                )
            }
        }
}

object RoutineConstants {
    const val WINDOW_DAYS = 35
    const val HALF_LIFE_DAYS = 14.0
    const val MIN_SAMPLES_WEEKDAY = 5
    const val MIN_SAMPLES_WEEKEND = 4
    const val MAX_DRIFT_FROM_MANAGER_MINUTES = 60
    const val MAX_SHIFT_PER_DAY_MINUTES = 15
    const val STABLE_MAD_MINUTES = 20.0
    const val MODERATE_MAD_MINUTES = 40.0
    const val VARIABLE_DAMPING = 0.5
    const val ROUTINE_FOLLOW_UP_MINUTES = 20
    const val MINUTES_PER_DAY = 1440
    private const val DAY_MS = 86_400_000L

    /** Non-urgent daily routine alarm kinds eligible for gentle 20-min follow-up. */
    val ROUTINE_ALARM_KINDS = setOf(
        "fasting", "beforeLunch", "beforeSnack",
        "beforeDinner", "bedtime", "night", "basal",
    )

    internal const val MS_PER_DAY = DAY_MS
}

fun normalizeMinutesOfDay(minutes: Int): Int =
    ((minutes % RoutineConstants.MINUTES_PER_DAY) + RoutineConstants.MINUTES_PER_DAY) %
        RoutineConstants.MINUTES_PER_DAY

/** Signed shortest distance (b - a) in minutes within [-720, +720). */
fun circularDiffMinutes(a: Int, b: Int): Int {
    val raw = normalizeMinutesOfDay(b) - normalizeMinutesOfDay(a)
    return when {
        raw >= 720 -> raw - 1440
        raw < -720 -> raw + 1440
        else -> raw
    }
}

fun minutesToHhMm(minutes: Int): String {
    val n = normalizeMinutesOfDay(minutes)
    val h = n / 60
    val m = n % 60
    return "%02d:%02d".format(java.util.Locale.US, h, m)
}

fun tehranDateKey(epochMs: Long): String {
    val z = Instant.ofEpochMilli(epochMs).atZone(TEHRAN_ZONE)
    return "%04d-%02d-%02d".format(java.util.Locale.US, z.year, z.monthValue, z.dayOfMonth)
}

/** Thursday and Friday (Tehran wall time) are weekend days. */
fun tehranDayType(epochMs: Long): RoutineDayType {
    val dow = Instant.ofEpochMilli(epochMs).atZone(TEHRAN_ZONE).dayOfWeek
    return if (dow == DayOfWeek.THURSDAY || dow == DayOfWeek.FRIDAY) {
        RoutineDayType.WEEKEND
    } else RoutineDayType.WEEKDAY
}

private data class WeightedSample(val minutes: Int, val weight: Double)

private fun circularReferenceMinute(samples: List<WeightedSample>): Int {
    var sumCos = 0.0
    var sumSin = 0.0
    for (s in samples) {
        val theta = 2.0 * PI * s.minutes / RoutineConstants.MINUTES_PER_DAY
        sumCos += s.weight * cos(theta)
        sumSin += s.weight * sin(theta)
    }
    if (abs(sumCos) < 1e-9 && abs(sumSin) < 1e-9) {
        return samples.first().minutes
    }
    val angle = atan2(sumSin, sumCos)
    val frac = if (angle < 0) angle + 2.0 * PI else angle
    return normalizeMinutesOfDay(
        (frac / (2.0 * PI) * RoutineConstants.MINUTES_PER_DAY).roundToInt(),
    )
}

private fun weightedMedian(values: List<Pair<Double, Double>>): Double? {
    if (values.isEmpty()) return null
    val sorted = values.sortedBy { it.first }
    val totalWeight = sorted.sumOf { it.second }
    if (totalWeight <= 0.0) return null
    val half = totalWeight * 0.5
    var acc = 0.0
    for ((v, w) in sorted) {
        acc += w
        if (acc >= half) return v
    }
    return sorted.last().first
}

private fun estimateBucket(
    dayType: RoutineDayType,
    samples: List<WeightedSample>,
    minSamples: Int,
): RoutineBucketEstimate {
    val totalWeight = samples.sumOf { it.weight }
    if (samples.size < minSamples || totalWeight <= 0.0) {
        return RoutineBucketEstimate(
            dayType = dayType,
            sampleCount = samples.size,
            effectiveWeight = totalWeight,
            medianMinutes = null,
            weightedMadMinutes = null,
            stability = RoutineStability.INSUFFICIENT,
        )
    }
    val ref = circularReferenceMinute(samples)
    val offsets = samples.map { s ->
        circularDiffMinutes(ref, s.minutes).toDouble() to s.weight
    }
    val medOffset = weightedMedian(offsets) ?: return RoutineBucketEstimate(
        dayType = dayType,
        sampleCount = samples.size,
        effectiveWeight = totalWeight,
        medianMinutes = null,
        weightedMadMinutes = null,
        stability = RoutineStability.INSUFFICIENT,
    )
    val medMin = normalizeMinutesOfDay(ref + medOffset.roundToInt())
    val absDevs = samples.map { s ->
        abs(circularDiffMinutes(medMin, s.minutes)).toDouble() to s.weight
    }
    val mad = weightedMedian(absDevs) ?: 0.0
    val meanDev = if (totalWeight > 0) {
        absDevs.sumOf { it.first * it.second } / totalWeight
    } else 0.0
    val spread = maxOf(mad, meanDev / 2.0)
    // test34: alternating clusters (e.g. 12:00/13:00) have small
    // MAD but no single routine time. Share of samples within
    // ±30 min of the median exposes that.
    val shareNear = if (totalWeight > 0) {
        absDevs.filter { it.first <= 30.0 }.sumOf { it.second } /
            totalWeight
    } else 0.0
    val stability = when {
        shareNear < 0.6 -> RoutineStability.VARIABLE
        spread <= RoutineConstants.STABLE_MAD_MINUTES &&
            shareNear >= 0.7 -> RoutineStability.STABLE
        spread <= RoutineConstants.MODERATE_MAD_MINUTES ->
            RoutineStability.MODERATE
        else -> RoutineStability.VARIABLE
    }
    return RoutineBucketEstimate(
        dayType = dayType,
        sampleCount = samples.size,
        effectiveWeight = totalWeight,
        medianMinutes = medMin,
        weightedMadMinutes = mad,
        stability = stability,
    )
}

private fun isSickEntry(e: LogEntry): Boolean =
    e.sickDay || e.snackContext.illness || e.snackContext.fever

private fun eventOfEntry(
    e: LogEntry,
    managerMinutesByEvent: Map<RoutineEvent, Int>,
): RoutineEvent? {
    if (e.isPostMealCorrection || e.unconfirmedDraft || e.status == "pending") return null
    return when (e.kind) {
        EntryKind.BASAL -> if (e.status == "done") RoutineEvent.BASAL else null
        EntryKind.MEAL -> {
            if (e.status == "not_injected") return null
            when (e.meal) {
                MealKey.BREAKFAST -> RoutineEvent.BREAKFAST
                MealKey.LUNCH -> RoutineEvent.LUNCH
                MealKey.DINNER -> RoutineEvent.DINNER
                else -> null
            }
        }
        EntryKind.GLUCOSE -> {
            if (e.isContextOnly || e.glucose == null) return null
            val m = tehranMinutesOfDay(e.occurredAtMs)
            when (e.label.trim()) {
                "ناشتا / قبل صبحانه", "ناشتا" -> RoutineEvent.FASTING
                // test34: the before-meal check time is a real
                // sample for the lunch/dinner reminder.
                "قبل ناهار" -> RoutineEvent.LUNCH
                "قبل شام" -> RoutineEvent.DINNER
                "قبل خواب" -> RoutineEvent.BEDTIME
                "۳ بامداد", "چک شب" -> RoutineEvent.NIGHT
                else -> {
                    // Unlabelled glucose: match only if clearly close to fasting/bedtime/night
                    val candidates = listOf(
                        RoutineEvent.FASTING,
                        RoutineEvent.BEDTIME,
                        RoutineEvent.NIGHT,
                    )
                    candidates.minByOrNull { ev ->
                        abs(circularDiffMinutes(managerMinutesByEvent[ev] ?: 0, m))
                    }?.takeIf { ev ->
                        abs(circularDiffMinutes(managerMinutesByEvent[ev] ?: 0, m)) <= 30
                    }
                }
            }
        }
        else -> null
    }
}

private fun managerMinutesMap(
    alarms: AlarmSettings,
    basalTime: String,
    bedtimeTime: String,
    nightTime: String,
): Map<RoutineEvent, Int> = mapOf(
    RoutineEvent.FASTING to (timeToMinutes(alarms.fasting.time) ?: 9 * 60),
    RoutineEvent.BREAKFAST to ((timeToMinutes(alarms.fasting.time) ?: 9 * 60) + 30) % 1440,
    RoutineEvent.LUNCH to (timeToMinutes(alarms.beforeLunch.time) ?: 12 * 60 + 45),
    RoutineEvent.DINNER to (timeToMinutes(alarms.beforeDinner.time) ?: 20 * 60),
    RoutineEvent.BASAL to (timeToMinutes(basalTime) ?: 11 * 60),
    RoutineEvent.BEDTIME to (timeToMinutes(bedtimeTime) ?: 23 * 60 + 30),
    RoutineEvent.NIGHT to (timeToMinutes(nightTime) ?: 3 * 60),
)

/**
 * Pure entry point: compute learned routine estimates and safe bounded
 * reminder times for every daily routine event.
 */
fun computeRoutineSchedule(
    nowMs: Long,
    entries: List<LogEntry>,
    alarms: AlarmSettings,
    basalTime: String,
    bedtimeTime: String = alarms.bedtime.time,
    nightTime: String = alarms.night.time,
    routineSettings: RoutineSettings = RoutineSettings(),
): RoutineScheduleResult {
    val todayDayKey = tehranDateKey(nowMs)
    val todayDayType = tehranDayType(nowMs)
    val windowStartMs = nowMs - RoutineConstants.WINDOW_DAYS * RoutineConstants.MS_PER_DAY
    val managerMinutes = managerMinutesMap(alarms, basalTime, bedtimeTime, nightTime)

    val validEntries = entries.filter {
        it.trusted &&
            it.deletedAtMs == null &&
            it.occurredAtMs in windowStartMs..nowMs
    }

    // Whole Tehran dates marked with illness/fever are isolated so sick days
    // never distort normal routine timing.
    val sickDays = validEntries
        .filter { isSickEntry(it) }
        .map { tehranDateKey(it.occurredAtMs) }
        .toSet()

    val samplesByEventAndType = mutableMapOf<Pair<RoutineEvent, RoutineDayType>, MutableList<WeightedSample>>()
    val sickExcludedCount = mutableMapOf<RoutineEvent, Int>()
    // Keep at most one sample per event per Tehran day (earliest for meals/fasting/basal, latest for bedtime/night)
    val dedupMap = linkedMapOf<Pair<RoutineEvent, String>, LogEntry>()

    for (e in validEntries.sortedBy { it.occurredAtMs }) {
        val ev = eventOfEntry(e, managerMinutes) ?: continue
        val logicalMs = if (ev == RoutineEvent.BEDTIME) {
            e.occurredAtMs - 4 * 3_600_000L
        } else {
            e.occurredAtMs
        }
        val dayKey = tehranDateKey(logicalMs)
        if (dayKey in sickDays || tehranDateKey(e.occurredAtMs) in sickDays || isSickEntry(e)) {
            sickExcludedCount[ev] = (sickExcludedCount[ev] ?: 0) + 1
            continue
        }
        val key = ev to dayKey
        val prev = dedupMap[key]
        if (prev == null) {
            dedupMap[key] = e
        } else {
            // For bedtime/night keep the later evening/night anchor; for morning/meals/basal keep first.
            if (ev == RoutineEvent.BEDTIME || ev == RoutineEvent.NIGHT) {
                dedupMap[key] = e
            }
        }
    }

    for ((pair, e) in dedupMap) {
        val ev = pair.first
        val ageDays = ((nowMs - e.occurredAtMs).coerceAtLeast(0L)).toDouble() /
            RoutineConstants.MS_PER_DAY.toDouble()
        val weight = 0.5.pow(ageDays / RoutineConstants.HALF_LIFE_DAYS)
        // Before-meal label sample IS check time; a meal-time
        // sample converts to check time (-15) before the median,
        // so mixed buckets are not shifted late.
        val minutes = if ((ev == RoutineEvent.LUNCH ||
                ev == RoutineEvent.DINNER) &&
            e.kind == EntryKind.MEAL) {
            normalizeMinutesOfDay(tehranMinutesOfDay(e.occurredAtMs) - 15)
        } else tehranMinutesOfDay(e.occurredAtMs)
        val logicalMs = if (ev == RoutineEvent.BEDTIME) {
            e.occurredAtMs - 4 * 3_600_000L
        } else {
            e.occurredAtMs
        }
        val dayType = tehranDayType(logicalMs)
        samplesByEventAndType
            .getOrPut(ev to dayType) { mutableListOf() }
            .add(WeightedSample(minutes, weight))
    }

    val nextAppliedMap = routineSettings.lastAppliedMinutes.toMutableMap()
    val isNewDay = routineSettings.lastAppliedDayKey.isNotEmpty() &&
        routineSettings.lastAppliedDayKey != todayDayKey
    val plans = linkedMapOf<RoutineEvent, RoutineEventPlan>()

    for (ev in RoutineEvent.entries) {
        val baseMin = normalizeMinutesOfDay(managerMinutes[ev] ?: 0)
        val weekdaySamples = samplesByEventAndType[ev to RoutineDayType.WEEKDAY].orEmpty()
        val weekendSamples = samplesByEventAndType[ev to RoutineDayType.WEEKEND].orEmpty()
        val weekdayEst = estimateBucket(
            RoutineDayType.WEEKDAY, weekdaySamples, RoutineConstants.MIN_SAMPLES_WEEKDAY,
        )
        val weekendEst = estimateBucket(
            RoutineDayType.WEEKEND, weekendSamples, RoutineConstants.MIN_SAMPLES_WEEKEND,
        )

        val pinned = ev.wire in ALWAYS_LOCKED_ROUTINE_EVENTS ||
            ev.wire in routineSettings.pinnedEvents
        val chosenEst: RoutineBucketEstimate?
        val source: RoutineSource
        when {
            !routineSettings.enabled -> {
                chosenEst = null
                source = RoutineSource.MANAGER
            }
            pinned -> {
                chosenEst = null
                source = RoutineSource.PINNED
            }
            todayDayType == RoutineDayType.WEEKEND && weekendEst.medianMinutes != null -> {
                chosenEst = weekendEst
                source = RoutineSource.LEARNED_WEEKEND
            }
            todayDayType == RoutineDayType.WEEKEND && weekdayEst.medianMinutes != null -> {
                chosenEst = weekdayEst
                source = RoutineSource.LEARNED_WEEKDAY_FALLBACK
            }
            weekdayEst.medianMinutes != null -> {
                chosenEst = weekdayEst
                source = RoutineSource.LEARNED_WEEKDAY
            }
            else -> {
                chosenEst = null
                source = RoutineSource.MANAGER
            }
        }

        val targetMin = if (chosenEst?.medianMinutes != null) {
            val learnedMin = chosenEst.medianMinutes
            val rawOffset = circularDiffMinutes(baseMin, learnedMin)
            val dampedOffset = if (chosenEst.stability == RoutineStability.VARIABLE) {
                (rawOffset * RoutineConstants.VARIABLE_DAMPING).roundToInt()
            } else rawOffset
            val clampedOffset = dampedOffset.coerceIn(
                -RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
                RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
            )
            normalizeMinutesOfDay(baseMin + clampedOffset)
        } else {
            baseMin
        }

        val stateKey = "${ev.wire}:${todayDayType.wire}"
        val prevApplied = routineSettings.lastAppliedMinutes[stateKey]
        val appliedMin = when {
            !routineSettings.enabled || pinned || chosenEst?.medianMinutes == null -> baseMin
            prevApplied == null -> {
                // First step from Manager time is also bounded to ±15 min so alarms never jump suddenly.
                val deltaFromBase = circularDiffMinutes(baseMin, targetMin).coerceIn(
                    -RoutineConstants.MAX_SHIFT_PER_DAY_MINUTES,
                    RoutineConstants.MAX_SHIFT_PER_DAY_MINUTES,
                )
                normalizeMinutesOfDay(baseMin + deltaFromBase)
            }
            isNewDay -> {
                val rawDelta = circularDiffMinutes(prevApplied, targetMin)
                /* S54-04: stronger hysteresis — a small move is
                   HELD unless the same-direction target repeats
                   on a later day. The pending target rides in
                   lastAppliedMinutes under "<key>:pending" so it
                   persists with the applied map (no schema
                   change). A flipped target replaces the pending
                   one and still holds: ping-pong never moves the
                   alarm. Larger moves step at once as before. */
                val deadband = when (chosenEst.stability) {
                    RoutineStability.VARIABLE -> 20
                    RoutineStability.MODERATE -> 15
                    else -> 10
                }
                val pendingKey = "$stateKey:pending"
                val pendingTarget =
                    routineSettings.lastAppliedMinutes[pendingKey]
                val repeated = pendingTarget != null &&
                    rawDelta != 0 &&
                    circularDiffMinutes(prevApplied, pendingTarget)
                        .let { it != 0 && (it > 0) == (rawDelta > 0) } &&
                    abs(circularDiffMinutes(pendingTarget, targetMin)) <= 10
                if (rawDelta == 0) {
                    nextAppliedMap.remove(pendingKey)
                    prevApplied
                } else if (abs(rawDelta) <= deadband && !repeated) {
                    nextAppliedMap[pendingKey] = targetMin
                    prevApplied
                } else {
                    nextAppliedMap.remove(pendingKey)
                    val step = rawDelta.coerceIn(
                        -RoutineConstants.MAX_SHIFT_PER_DAY_MINUTES,
                        RoutineConstants.MAX_SHIFT_PER_DAY_MINUTES,
                    )
                    val stepped = normalizeMinutesOfDay(prevApplied + step)
                    val totalFromBase = circularDiffMinutes(baseMin, stepped).coerceIn(
                        -RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
                        RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
                    )
                    normalizeMinutesOfDay(baseMin + totalFromBase)
                }
            }
            else -> {
                // Same day: hold previous applied time clamped inside Manager ±60 min bound.
                val totalFromBase = circularDiffMinutes(baseMin, prevApplied).coerceIn(
                    -RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
                    RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
                )
                normalizeMinutesOfDay(baseMin + totalFromBase)
            }
        }

        if (routineSettings.enabled && !pinned && chosenEst?.medianMinutes != null) {
            nextAppliedMap[stateKey] = appliedMin
        } else {
            nextAppliedMap.remove(stateKey)
            nextAppliedMap.remove("$stateKey:pending")
        }

        val activeBucket = if (todayDayType == RoutineDayType.WEEKEND &&
            weekendEst.medianMinutes != null
        ) weekendEst else weekdayEst

        plans[ev] = RoutineEventPlan(
            event = ev,
            managerMinutes = baseMin,
            managerTime = minutesToHhMm(baseMin),
            appliedMinutes = appliedMin,
            appliedTime = minutesToHhMm(appliedMin),
            targetMinutes = targetMin,
            targetTime = minutesToHhMm(targetMin),
            activeDayType = todayDayType,
            source = source,
            stability = activeBucket.stability,
            sampleCount = activeBucket.sampleCount,
            weightedMadMinutes = activeBucket.weightedMadMinutes,
            shiftFromManagerMinutes = circularDiffMinutes(baseMin, appliedMin),
            pinned = pinned,
            weekdayEstimate = weekdayEst,
            weekendEstimate = weekendEst,
            excludedSickDaySamples = sickExcludedCount[ev] ?: 0,
        )
    }

    // test34/S34-04/C34-09: minimum gaps between learned events, so drift
    // can never collapse the day (dinner before lunch, bedtime on top of
    // dinner, or bedtime too close to the night check). Manager/pinned times
    // are never moved. Removed the phantom FASTING->BREAKFAST constraint
    // because BREAKFAST defaults to fasting+30 without its own alarm slot.
    // Up to 3 passes settle chained adjustments and keep values clamped to
    // ±MAX_DRIFT_FROM_MANAGER_MINUTES.
    run {
        val gaps = listOf(
            RoutineEvent.BREAKFAST to RoutineEvent.LUNCH to 120,
            RoutineEvent.LUNCH to RoutineEvent.DINNER to 240,
            RoutineEvent.DINNER to RoutineEvent.BEDTIME to 90,
            RoutineEvent.BEDTIME to RoutineEvent.NIGHT to 120,
            RoutineEvent.NIGHT to RoutineEvent.FASTING to 240,
        )
        fun clampToManager(managerMin: Int, candidateMin: Int): Int {
            val offset = circularDiffMinutes(managerMin, candidateMin).coerceIn(
                -RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
                RoutineConstants.MAX_DRIFT_FROM_MANAGER_MINUTES,
            )
            return normalizeMinutesOfDay(managerMin + offset)
        }
        /* test48: the gap constraint obeys the SAME daily-shift
           cap as the learning step. Bedtime manager 01:45, learned
           02:15, night 03:00: step one gives 02:00, the gap pass
           must not drag it to 01:00 (45 min in one day). An
           unsatisfiable gap is reported, not forced. */
        /* Sol audit: every pass clamps against the SAME fixed
           starting applied time, so 3 passes cannot stack 3x15. */
        val startApplied = plans.mapValues { it.value.appliedMinutes }
        fun clampDailyShift(plan: RoutineEventPlan, candidateMin: Int): Int {
            val base = startApplied[plan.event] ?: plan.appliedMinutes
            val delta = circularDiffMinutes(
                base, candidateMin,
            ).coerceIn(
                -RoutineConstants.MAX_SHIFT_PER_DAY_MINUTES,
                RoutineConstants.MAX_SHIFT_PER_DAY_MINUTES,
            )
            return clampToManager(
                plan.managerMinutes,
                normalizeMinutesOfDay(base + delta),
            )
        }
        for (pass in 0 until 3) {
            var anyMoved = false
            for ((pair, gap) in gaps) {
                val (earlier, later) = pair
                val a = plans[earlier] ?: continue
                val b = plans[later] ?: continue
                val diff = circularDiffMinutes(
                    a.appliedMinutes, b.appliedMinutes)
                if (diff >= gap || diff <= -720) continue
                if (!b.usesLearnedTime && a.usesLearnedTime) {
                    val moved = clampDailyShift(
                        a,
                        normalizeMinutesOfDay(b.appliedMinutes - gap),
                    )
                    if (moved != a.appliedMinutes) {
                        plans[earlier] = a.copy(
                            appliedMinutes = moved,
                            appliedTime = minutesToHhMm(moved),
                            targetMinutes = moved,
                            targetTime = minutesToHhMm(moved),
                            shiftFromManagerMinutes = circularDiffMinutes(
                                a.managerMinutes, moved),
                            constraintNoteFa = if (
                                circularDiffMinutes(moved, b.appliedMinutes) >= gap
                            ) "برای حفظ فاصله از رویداد بعدی، این زمان کمی جابه‌جا شد."
                            else "فاصله لازم از رویداد بعدی با سقف جابه‌جایی روزانه ممکن نشد؛ زمان‌های مدیر را بررسی کنید.",
                        )
                        nextAppliedMap[
                            "${earlier.wire}:${todayDayType.wire}"] = moved
                        anyMoved = true
                    }
                    continue
                }
                if (!b.usesLearnedTime) continue
                val moved = clampDailyShift(
                    b,
                    normalizeMinutesOfDay(a.appliedMinutes + gap),
                )
                if (moved != b.appliedMinutes) {
                    plans[later] = b.copy(
                        appliedMinutes = moved,
                        appliedTime = minutesToHhMm(moved),
                        targetMinutes = moved,
                        targetTime = minutesToHhMm(moved),
                        shiftFromManagerMinutes = circularDiffMinutes(
                            b.managerMinutes, moved),
                        constraintNoteFa = if (
                            circularDiffMinutes(a.appliedMinutes, moved) >= gap
                        ) "برای حفظ فاصله از رویداد قبلی، این زمان کمی جابه‌جا شد."
                        else "فاصله لازم از رویداد قبلی با سقف جابه‌جایی روزانه ممکن نشد؛ زمان‌های مدیر را بررسی کنید.",
                    )
                    nextAppliedMap["${later.wire}:${todayDayType.wire}"] = moved
                    anyMoved = true
                }
            }
            if (!anyMoved) break
        }
        /* S54-05: constraint notes are decided in a POST-PASS
           over the final applied times. A note written mid-pass
           went stale when a later pass (or a chained gap) moved
           the neighbour again: satisfied gaps now read as a
           plain shift, still-violated gaps say so, and a
           violated gap nobody could move still gets its note. */
        val violatedSides = mutableSetOf<RoutineEvent>()
        for ((pair, gap) in gaps) {
            val (earlier, later) = pair
            val a = plans[earlier] ?: continue
            val b = plans[later] ?: continue
            val diff = circularDiffMinutes(
                a.appliedMinutes, b.appliedMinutes)
            if (diff < gap && diff > -720) {
                violatedSides += earlier
                violatedSides += later
            }
        }
        for (side in RoutineEvent.entries) {
            val plan = plans[side] ?: continue
            val note = when {
                side in violatedSides && plan.usesLearnedTime ->
                    "فاصله لازم از رویداد همسایه با سقف جابه‌جایی روزانه ممکن نشد؛ زمان‌های مدیر را بررسی کنید."
                side in violatedSides -> plan.constraintNoteFa
                plan.constraintNoteFa == null -> null
                else ->
                    "برای حفظ فاصله از رویداد همسایه، این زمان کمی جابه‌جا شد."
            }
            if (note != plan.constraintNoteFa) {
                plans[side] = plan.copy(constraintNoteFa = note)
            }
        }
    }

    val updatedSettings = routineSettings.copy(
        pinnedEvents = withAlwaysLockedRoutineEvents(
            routineSettings.pinnedEvents,
        ),
        lastAppliedMinutes = nextAppliedMap,
        lastAppliedDayKey = todayDayKey,
    )

    return RoutineScheduleResult(
        enabled = routineSettings.enabled,
        todayDayKey = todayDayKey,
        todayDayType = todayDayType,
        plans = plans,
        updatedSettings = updatedSettings,
    )
}
