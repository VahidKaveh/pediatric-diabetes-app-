package ir.ckar.diabetesapp.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round

/* Personal learning core (offline, on-device; port of 1.8.21
 * learning.ts, behaviour identical).
 *
 * Learns from the family's own log only: IOB trust at snack time
 * (bounded 0.65-1.15), per-meal glucose bias, per-food association
 * patterns, fat/protein late bias, activity/illness biases, observed
 * correction sensitivity and carb response — bounded EMAs over
 * prediction residuals, shrunk toward neutral while the sample is
 * small. Suggestions carry confidence + sample/pattern counts and a
 * plain-Persian reason; they need repeated recent evidence and are
 * withdrawn when the pattern resolves.
 *
 * Safety shape: learning NEVER changes the doctor's settings. It only
 * adjusts the snack layer's active-insulin estimate inside bounds
 * (and only when applyToDose + doctorConfirmed are both on — see
 * SnackRule) and produces written suggestions. Incomplete episodes
 * (no follow-up, other food in between, unknown carbs, hypo in
 * between) are uncertain and teach nothing. */

data class MealEpisode(
    val mealEntryId: String,
    val meal: MealKey,
    val atMs: Long,
    val startGlucose: Double,
    val foodUnits: Double,
    val carbsG: Double,
    val insulinGiven: Double,
    val rawDose: Double,
    val lastRapidUnits: Double?,
    val minutesSinceRapid: Int?,
    val activity: Boolean,
    val illness: Boolean,
    val highFatProtein: Boolean,
    val fatG: Double?,
    val proteinG: Double?,
    val fatProteinLevel: String,
    val tipDoneCount: Int,
    val tipCount: Int,
    val lateEndGlucose: Double?,
    val lateMinutes: Int?,
    val lateResidual: Double?,
    val lateCertain: Boolean,
    val lateOutcome: Outcome,
    val unknownCarbs: Boolean,
    val itemsFa: String,
    val items: List<String>,
    val endGlucose: Double?,
    val endAtMs: Long?,
    val endMinutes: Int?,
    val predictedEndGlucose: Double,
    val residual: Double?,
    val certain: Boolean,
    val uncertainReasonFa: String?,
    val quality: Double,
    val outcome: Outcome,
    val trustedIob: Boolean,
    val trustBefore: Double,
    val trustAfter: Double,
    val coefficient: Double = 0.0,
    /* False when the entry stored no coefficient: the value above
       is then only a prediction fallback, never evidence that the
       meal was dosed with the current coefficient. */
    val coefficientRecorded: Boolean = false,
) {
    enum class Outcome { HIGH, OK, LOW, UNKNOWN }
}

data class SimilarHighEpisode(
    val startGlucose: Double,
    val endGlucose: Double,
    val carbsG: Double,
    val atMs: Long,
)

enum class Confidence { LOW, MEDIUM, HIGH }

data class LearningSuggestion(
    val id: String,
    val textFa: String,
    val evidenceFa: String,
    val confidence: Confidence,
    val sampleCount: Int,
    val patternCount: Int,
    /* Episode times behind patternCount (coefficient suggestions):
       feedback reopens only on NEW episodes after it, never on
       older episodes synced late or net window-count movement. */
    val patternAtMs: List<Long> = emptyList(),
)

data class FoodPattern(
    val nameFa: String,
    val episodes: Int,
    val highCount: Int,
    val lowCount: Int,
    val meanResidual: Int,
    val confidence: Confidence,
    val lastAtMs: Long,
)

data class PatternStats(
    val count: Int, val mean: Int?,
    val highCount: Int, val lowCount: Int,
)

enum class DataState { INSUFFICIENT, BUILDING, ENOUGH }

data class LearningState(
    val enabled: Boolean,
    val iobTrust: Double,
    val episodes: List<MealEpisode>,
    val certainEpisodes: Int,
    val certainSnackEpisodes: Int,
    val meanAbsError: Int?,
    val confidence: Confidence,
    val mealBias: Map<MealKey, Double>,
    val carbResponse: Map<MealKey, Double>,
    val fatProteinBias: Double,
    val lateFatProteinBias: Double,
    val lateEpisodes: Int,
    val lateHighCount: Int,
    val tipWithEpisodes: Int,
    val tipWithLateHigh: Int,
    val tipWithAvgLateRise: Int?,
    val tipWithoutEpisodes: Int,
    val tipWithoutLateHigh: Int,
    val tipWithoutAvgLateRise: Int?,
    val activityBias: Double,
    val illnessBias: Double,
    val correctionSensitivity: Double,
    val correctionEpisodes: Int,
    val fasting: PatternStats,
    val bedtime: PatternStats,
    val night: PatternStats,
    val similarHigh: SimilarHighEpisode?,
    val suggestions: List<LearningSuggestion>,
    val foodPatterns: List<FoodPattern>,
    val dataState: DataState,
    val morningRisePairs: Int,
    val morningRiseRises: Int,
    val morningRiseAvg: Int?,
    val hypoCount14d: Int,
    val basalTimingCount: Int,
    val basalTimingSpreadMinutes: Int?,
)

data class LearningSettings(
    val enabled: Boolean = true,
    /* Apply learning to the snack dose. Default OFF; also needs
       doctorConfirmed (enforced in SnackRule). */
    val applyToDose: Boolean = false,
    val doctorConfirmed: Boolean = false,
    val resetAtMs: Long? = null,
)

const val LEARNING_WINDOW_DAYS = 21
private const val DAY_MS = 86400000L

private fun clamp(v: Double, lo: Double, hi: Double) = min(hi, max(lo, v))
private fun round3(v: Double) = round(v * 1000) / 1000

private fun evidenceConfidence(pattern: Int, sample: Int): Confidence =
    when {
        pattern >= 4 && sample >= 6 -> Confidence.HIGH
        pattern >= 3 && sample >= 8 -> Confidence.HIGH
        pattern >= 2 -> Confidence.MEDIUM
        else -> Confidence.LOW
    }

private data class LReading(
    val glucose: Double, val atMs: Long,
    val label: String, val entryId: String,
)

private fun learningReadings(entries: List<LogEntry>): List<LReading> {
    val out = mutableListOf<LReading>()
    for (e in entries) {
        when (e.kind) {
            EntryKind.GLUCOSE, EntryKind.MEAL -> {
                if (e.queueFailed) continue
                val g = e.glucose?.takeIf { it.isFinite() && it > 0 }
                    ?: continue
                val measuredMs = e.glucoseMeasuredAtMs
                if (e.isContextOnly && measuredMs == null) continue
                out += LReading(
                    glucose = g,
                    atMs = measuredMs ?: e.occurredAtMs,
                    entryId = e.id,
                    label = if (e.isContextOnly) "" else e.label,
                )
            }
            EntryKind.HYPO -> {
                for (r in e.readings) {
                    if (r.glucose.isFinite() && r.glucose > 0) {
                        out += LReading(r.glucose, r.atMs, "افت قند", e.id)
                    }
                }
            }
            else -> Unit
        }
    }
    out.sortBy { it.atMs }
    val kept = mutableListOf<LReading>()
    for (r in out) {
        if (kept.none { it.glucose == r.glucose &&
                r.atMs - it.atMs <= 60000 }) kept += r
    }
    return kept
}

private fun patternStats(
    readings: List<LReading>, labels: List<String>, hypoThreshold: Double,
): PatternStats {
    val sel = readings.filter { it.label in labels }
    if (sel.isEmpty()) return PatternStats(0, null, 0, 0)
    return PatternStats(
        count = sel.size,
        mean = round(sel.sumOf { it.glucose } / sel.size).toInt(),
        highCount = sel.count { it.glucose > 180 },
        lowCount = sel.count { it.glucose < hypoThreshold },
    )
}

data class LearningOptions(
    val settings: LearningSettings = LearningSettings(),
    val beforeMs: Long,
    val insulinDurationHours: Double = 4.0,
    val correctionDivisor: Double = DoctorDefaults.CORRECTION_DIVISOR,
    val coefficients: Map<MealKey, Double> = MealKey.entries.associateWith {
        DoctorDefaults.COEFFICIENT
    },
    val hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    val currentFoodUnits: Double? = null,
)

/** Predicted glucose at the follow-up check. */
fun predictEndGlucose(
    startGlucose: Double,
    foodUnits: Double,
    insulinGiven: Double,
    activeInsulinAtMeal: Double,
    meal: MealKey,
    activity: Boolean,
    illness: Boolean,
    iobTrust: Double,
    mealBias: Map<MealKey, Double>,
    activityBias: Double,
    illnessBias: Double,
    correctionDivisor: Double,
    coefficients: Map<MealKey, Double>,
): Int {
    val coeff = coefficients[meal]?.takeIf { it != 0.0 } ?: 1.0
    val perUnit = correctionDivisor / coeff
    val predicted = startGlucose +
        foodUnits * correctionDivisor -
        insulinGiven * perUnit -
        activeInsulinAtMeal * iobTrust * 0.8 * perUnit +
        (mealBias[meal] ?: 0.0) +
        (if (activity) activityBias else 0.0) +
        (if (illness) illnessBias else 0.0)
    return round(clamp(predicted, 40.0, 500.0)).toInt()
}

/** Separate late-window prediction for a high fat/protein meal. */
fun predictLateGlucose(
    startGlucose: Double, high: Boolean,
    knownFatG: Double, knownProteinG: Double,
    lateFatProteinBias: Double,
): Int {
    val rise = lateRisePredictionMgDl(
        knownFatG, knownProteinG, null, high, lateFatProteinBias,
    )
    return round(clamp(startGlucose + rise, 40.0, 550.0)).toInt()
}

fun computeLearning(
    entriesIn: List<LogEntry>, opts: LearningOptions,
): LearningState {
    val beforeMs = opts.beforeMs
    val resetMs = opts.settings.resetAtMs
    val windowStart = beforeMs - LEARNING_WINDOW_DAYS * DAY_MS
    val seenKeys = mutableSetOf<String>()
    val entries = entriesIn
        .filter { e ->
            e.trusted && e.deletedAtMs == null &&
                e.occurredAtMs < beforeMs &&
                e.occurredAtMs >= windowStart - DAY_MS
        }
        .filter { e ->
            val dedupeKey = when {
                !e.clientMutationId.isNullOrEmpty() ->
                    "mut:${e.clientMutationId}"
                e.kind == EntryKind.MEAL ->
                    "meal:${e.occurredAtMs}:${e.meal}:${e.status}:" +
                        "${e.glucose}:${e.foodUnits}"
                else -> null
            }
            dedupeKey == null || seenKeys.add(dedupeKey)
        }
        .sortedBy { it.occurredAtMs }
    val readings = learningReadings(entries)
    val durationMinutes = opts.insulinDurationHours * 60

    var trust = 1.0
    val trustDayUse = mutableMapOf<String, Double>()
    val mealBias = MealKey.entries.associateWith { 0.0 }.toMutableMap()
    val carbResponse = MealKey.entries.associateWith { 1.0 }.toMutableMap()
    var fatProteinBias = 0.0
    var activityBias = 0.0
    var illnessBias = 0.0
    var correctionSensitivity = 1.0
    var correctionEpisodes = 0
    val biasCount = MealKey.entries.associateWith { 0 }.toMutableMap()
    var lateBiasCount = 0
    var activityBiasCount = 0
    var illnessBiasCount = 0
    fun shrunkActivityBias() = round3(
        activityBias * activityBiasCount / (activityBiasCount + 2),
    )
    fun shrunkIllnessBias() = round3(
        illnessBias * illnessBiasCount / (illnessBiasCount + 2),
    )
    fun shrunkBias(): Map<MealKey, Double> = MealKey.entries.associateWith {
        round3(mealBias[it]!! * biasCount[it]!! / (biasCount[it]!! + 2))
    }
    val episodes = mutableListOf<MealEpisode>()

    data class PrevRapid(
        val units: Double, val atMs: Long, val activeSum: Double,
    )

    fun injectedBefore(atMs: Long, excludeId: String): PrevRapid? {
        var best: PrevRapid? = null
        var activeSum = 0.0
        for (e in entries) {
            if (e.kind != EntryKind.MEAL || e.status != "injected") continue
            if (e.id == excludeId) continue
            val t = e.occurredAtMs
            if (t >= atMs) continue
            val units = e.actualUnits ?: e.finalUnits ?: continue
            if (units <= 0) continue
            if (best == null || t > best.atMs) {
                best = PrevRapid(units, t, 0.0)
            }
            val tau = (atMs - t) / 60000.0 / durationMinutes
            if (tau < 1) activeSum += units * (1 - tau) * (1 - tau)
        }
        return best?.copy(activeSum = activeSum)
    }

    val claimedEndpoints = mutableSetOf<String>()
    for (e in entries) {
        if (e.kind != EntryKind.MEAL) continue
        if (e.status !in listOf("injected", "no_insulin",
                "not_injected")) continue
        val meal = e.meal ?: continue
        val startGlucose = e.glucose ?: continue
        val foodUnits = e.foodUnits ?: continue
        if (foodUnits == 0.0 && !e.hasUnknownCarbs) continue
        val atMs = e.occurredAtMs
        if (e.glucoseContextOnly || (e.glucoseAgeMinutes ?: 0.0) > 30) {
            continue
        }
        /* Sol audit: a start glucose measured after the meal (or in
           the future) is not a start glucose. */
        val startMeasuredMs = e.glucoseMeasuredAtMs
        if (startMeasuredMs != null &&
            (startMeasuredMs > atMs + 5 * 60000 || startMeasuredMs >= beforeMs)
        ) continue
        if (atMs < windowStart) continue
        if (resetMs != null && atMs <= resetMs) continue

        val activity = e.snackContext.activity
        val illness = e.snackContext.illness || e.snackContext.fever
        val fpSnap = e.fatProtein
        val highFatProtein = e.snackContext.highFatProtein ||
            fpSnap?.high == true
        val fatG = fpSnap?.knownFatG
        val proteinG = fpSnap?.knownProteinG
        val fatProteinLevel = fpSnap?.level
            ?: if (highFatProtein) "high" else "unknown"
        val tipDoneCount = fpSnap?.tipDoneCount ?: 0
        val tipCount = fpSnap?.tipCount ?: 0
        val unknownCarbs = e.hasUnknownCarbs
        val insulinGiven = if (e.status == "injected") {
            e.actualUnits ?: e.finalUnits ?: 0.0
        } else 0.0
        val coeff = e.coefficient ?: opts.coefficients[meal] ?: 1.0
        val rawDose = e.rawDose ?: foodUnits * coeff
        val prev = injectedBefore(atMs, e.id)
        val minutesSinceRapid = prev?.let { (atMs - it.atMs) / 60000.0 }
        val activeAtMeal = prev?.activeSum ?: 0.0
        val itemNames = e.items.map { it.name.trim() }
            .filter { it.isNotEmpty() }
        val itemsFa = itemNames.joinToString("، ")

        val (loMin, hiMin) = if (meal == MealKey.SNACK) {
            60 to 240
        } else 90 to 210
        val endpoint = readings.firstOrNull { r ->
            r.entryId != e.id &&
                "${r.entryId}:${r.atMs}" !in claimedEndpoints &&
                r.atMs >= atMs + loMin * 60000 &&
                r.atMs <= atMs + hiMin * 60000 &&
                r.atMs < beforeMs
        }
        var uncertainReasonFa: String? = null
        if (endpoint == null) {
            uncertainReasonFa =
                "اندازه‌گیری بعدی در بازه لازم ثبت نشده است."
        } else {
            val otherFood = entries.any { o ->
                o.kind == EntryKind.MEAL && o.id != e.id &&
                    o.occurredAtMs > atMs + 10 * 60000 &&
                    o.occurredAtMs < endpoint.atMs &&
                    ((o.foodUnits ?: 0.0) > 0 || o.hasUnknownCarbs)
            }
            /* test48: an intervening rapid (correction without
               food) or ANY sub-threshold reading between meal and
               endpoint contaminates the sample — it must not teach
               as «certain». */
            val hypoBetween = entries.any { o ->
                o.kind == EntryKind.HYPO &&
                    o.occurredAtMs > atMs &&
                    o.occurredAtMs < endpoint.atMs
            } || readings.any { r ->
                r.entryId != e.id && r.glucose < opts.hypoThreshold &&
                    r.atMs > atMs && r.atMs < endpoint.atMs
            }
            val rapidBetween = entries.any { o ->
                o.kind == EntryKind.MEAL && o.id != e.id &&
                    o.status == "injected" &&
                    ((o.actualUnits ?: o.finalUnits ?: 0.0) > 0) &&
                    o.occurredAtMs > atMs + 10 * 60000 &&
                    o.occurredAtMs < endpoint.atMs
            }
            uncertainReasonFa = when {
                otherFood ->
                    "بین این وعده و اندازه‌گیری بعدی خوراکی دیگری ثبت شده است."
                rapidBetween ->
                    "بین این وعده و اندازه‌گیری بعدی انسولین دیگری تزریق شده است."
                hypoBetween ->
                    "بین این وعده و اندازه‌گیری بعدی افت قند ثبت شده است."
                unknownCarbs ->
                    "کربوهیدرات یکی از خوراکی‌ها معلوم نبوده است."
                else -> null
            }
        }

        var lateEndGlucose: Double? = null
        var lateMinutes: Int? = null
        var lateCertain = false
        if (highFatProtein) {
            val late = readings.firstOrNull { r ->
                r.entryId != e.id &&
                    r.atMs >= atMs + 180 * 60000 &&
                    r.atMs <= atMs + 300 * 60000 &&
                    r.atMs < beforeMs
            }
            if (late != null) {
                lateEndGlucose = late.glucose
                lateMinutes = round((late.atMs - atMs) / 60000.0).toInt()
                val otherFoodLate = entries.any { o ->
                    o.kind == EntryKind.MEAL && o.id != e.id &&
                        o.occurredAtMs > atMs + 10 * 60000 &&
                        o.occurredAtMs < late.atMs &&
                        ((o.foodUnits ?: 0.0) > 0 || o.hasUnknownCarbs)
                }
                val hypoLate = entries.any { o ->
                    o.kind == EntryKind.HYPO &&
                        o.occurredAtMs > atMs &&
                        o.occurredAtMs < late.atMs
                } || readings.any { r ->
                    r.entryId != e.id &&
                        r.glucose < opts.hypoThreshold &&
                        r.atMs > atMs && r.atMs < late.atMs
                }
                val rapidLate = entries.any { o ->
                    o.kind == EntryKind.MEAL && o.id != e.id &&
                        o.status == "injected" &&
                        ((o.actualUnits ?: o.finalUnits ?: 0.0) > 0) &&
                        o.occurredAtMs > atMs + 10 * 60000 &&
                        o.occurredAtMs < late.atMs
                }
                lateCertain = !otherFoodLate && !hypoLate &&
                    !rapidLate && !unknownCarbs
            }
        }
        val predictedLate = e.prediction?.predictedLateGlucose
            ?: predictLateGlucose(
                startGlucose, highFatProtein, fatG ?: 0.0,
                proteinG ?: 0.0,
                round3(fatProteinBias * lateBiasCount / (lateBiasCount + 2)),
            ).toDouble()
        val lateResidual = lateEndGlucose?.let { it - predictedLate }
        val lateOutcome = when {
            lateEndGlucose == null -> MealEpisode.Outcome.UNKNOWN
            lateEndGlucose > 180 &&
                lateEndGlucose - startGlucose >= 30 ->
                MealEpisode.Outcome.HIGH
            lateEndGlucose < 90 -> MealEpisode.Outcome.LOW
            else -> MealEpisode.Outcome.OK
        }

        val trustBefore = trust
        val predictedEndGlucose = e.prediction?.predictedEndGlucose
            ?: predictEndGlucose(
                startGlucose, foodUnits, insulinGiven, activeAtMeal, meal,
                activity, illness, trust, shrunkBias(),
                shrunkActivityBias(), shrunkIllnessBias(),
                opts.correctionDivisor, opts.coefficients,
            ).toDouble()
        val endGlucose = endpoint?.glucose
        val residual = endGlucose?.let { it - predictedEndGlucose }
        val outcome = when {
            endGlucose == null -> MealEpisode.Outcome.UNKNOWN
            endGlucose > 180 &&
                (endGlucose - startGlucose > 40 ||
                    (residual ?: 0.0) >= 50) -> MealEpisode.Outcome.HIGH
            endGlucose < 90 -> MealEpisode.Outcome.LOW
            else -> MealEpisode.Outcome.OK
        }
        val trustedIob = meal == MealKey.SNACK &&
            insulinGiven < rawDose - 0.01 && activeAtMeal > 0
        val certain = uncertainReasonFa == null && endGlucose != null
        /* Sol audit: claim the endpoint only for a certain pair, so
           a rejected meal cannot starve the next meal's sample. */
        if (certain && endpoint != null) {
            claimedEndpoints += "${endpoint.entryId}:${endpoint.atMs}"
        }
        var quality = if (certain) 1.0 else 0.0
        if (certain && (activity || illness)) quality = 0.3
        if (certain && residual != null && abs(residual) > 80) {
            quality *= 0.35
        }

        val earlyIsLate = highFatProtein && endpoint != null &&
            endpoint.atMs - atMs >= 180 * 60000
        if (opts.settings.enabled && lateCertain && lateResidual != null) {
            val q = (if (activity || illness) 0.3 else 1.0) *
                (if (abs(lateResidual) > 80) 0.35 else 1.0)
            fatProteinBias = round3(
                clamp(
                    fatProteinBias + 0.12 * q *
                        clamp(lateResidual, -50.0, 50.0),
                    -30.0, 70.0,
                ),
            )
            lateBiasCount += 1
        }
        if (opts.settings.enabled && certain && !earlyIsLate &&
            endGlucose != null && residual != null
        ) {
            val boundedResidual = clamp(residual, -40.0, 40.0)
            if (!illness && !activity) {
                mealBias[meal] = round3(
                    clamp(
                        mealBias[meal]!! + 0.2 * quality * boundedResidual,
                        -60.0, 60.0,
                    ),
                )
                val carbObs = clamp(
                    1 + residual /
                        (foodUnits * opts.correctionDivisor + 50),
                    0.6, 1.6,
                )
                carbResponse[meal] = round3(
                    clamp(
                        carbResponse[meal]!! +
                            0.2 * quality * (carbObs - carbResponse[meal]!!),
                        0.6, 1.6,
                    ),
                )
                biasCount[meal] = biasCount[meal]!! + 1
            }
            val outlierFactor = if (abs(residual) > 80) 0.35 else 1.0
            if (activity) {
                activityBias = round3(
                    clamp(
                        activityBias + 0.15 * outlierFactor *
                            boundedResidual,
                        -40.0, 40.0,
                    ),
                )
                activityBiasCount += 1
            }
            if (illness) {
                illnessBias = round3(
                    clamp(
                        illnessBias + 0.15 * outlierFactor *
                            boundedResidual,
                        -40.0, 40.0,
                    ),
                )
                illnessBiasCount += 1
            }
            val correctionUnits = e.correction ?: 0.0
            if (correctionUnits > 0.3 && !illness) {
                val perUnit = opts.correctionDivisor /
                    (if (coeff != 0.0) coeff else 1.0)
                val obs = clamp(
                    1 - residual / (correctionUnits * perUnit + 50),
                    0.5, 1.5,
                )
                correctionSensitivity = round3(
                    clamp(
                        correctionSensitivity + 0.2 * quality *
                            (obs - correctionSensitivity),
                        0.6, 1.4,
                    ),
                )
                correctionEpisodes += 1
            }
            if (trustedIob && !illness && !activity) {
                val dayKey = tehranDayKey(atMs)
                val usedToday = trustDayUse[dayKey] ?: 0.0
                val cap = min(0.04, max(0.0, 0.10 - usedToday))
                val delta = when (outcome) {
                    MealEpisode.Outcome.HIGH -> -cap * quality
                    MealEpisode.Outcome.LOW -> cap * quality
                    else -> min(cap, (1 - trust) * 0.15) * quality
                }
                trustDayUse[dayKey] = usedToday + abs(delta)
                trust = round3(clamp(trust + delta, 0.65, 1.15))
            }
        }

        episodes += MealEpisode(
            mealEntryId = e.id, meal = meal, atMs = atMs,
            startGlucose = startGlucose, foodUnits = foodUnits,
            carbsG = round(foodUnits * 15 * 10) / 10,
            insulinGiven = insulinGiven,
            rawDose = round(rawDose * 100) / 100,
            lastRapidUnits = prev?.units,
            minutesSinceRapid = minutesSinceRapid?.let {
                round(it).toInt()
            },
            activity = activity, illness = illness,
            highFatProtein = highFatProtein, fatG = fatG,
            proteinG = proteinG, fatProteinLevel = fatProteinLevel,
            tipDoneCount = tipDoneCount, tipCount = tipCount,
            lateEndGlucose = lateEndGlucose, lateMinutes = lateMinutes,
            lateResidual = lateResidual, lateCertain = lateCertain,
            lateOutcome = lateOutcome, unknownCarbs = unknownCarbs,
            itemsFa = itemsFa, items = itemNames,
            endGlucose = endGlucose, endAtMs = endpoint?.atMs,
            endMinutes = endpoint?.let {
                round((it.atMs - atMs) / 60000.0).toInt()
            },
            predictedEndGlucose = predictedEndGlucose,
            residual = residual, certain = certain,
            uncertainReasonFa = uncertainReasonFa, quality = quality,
            outcome = outcome, trustedIob = trustedIob,
            trustBefore = trustBefore, trustAfter = trust,
            coefficient = coeff,
            coefficientRecorded = e.coefficient != null,
        )
    }

    val certainEpisodes = episodes.filter { it.certain }
    val lastCertain = certainEpisodes.lastOrNull()
    if (lastCertain != null) {
        val ageDays = max(
            0.0, (beforeMs - lastCertain.atMs).toDouble() / DAY_MS,
        )
        trust = round3(1 + (trust - 1) * 0.5.pow(ageDays / 90))
    }
    val certainSnack = certainEpisodes.filter { it.meal == MealKey.SNACK }
    val errors = certainEpisodes
        .mapNotNull { it.residual?.let { r -> abs(r) } }
        .takeLast(20)
    val meanAbsError = if (errors.isNotEmpty()) {
        round(errors.average()).toInt()
    } else null
    val lastCertainAgeDays = if (lastCertain != null) {
        (beforeMs - lastCertain.atMs).toDouble() / DAY_MS
    } else Double.POSITIVE_INFINITY
    val confidence = when {
        lastCertainAgeDays > 14 -> Confidence.LOW
        certainEpisodes.size >= 8 && meanAbsError != null &&
            meanAbsError < 45 && lastCertainAgeDays <= 7 ->
            Confidence.HIGH
        certainEpisodes.size >= 3 -> Confidence.MEDIUM
        else -> Confidence.LOW
    }

    var similarHigh: SimilarHighEpisode? = null
    val currentFoodUnits = opts.currentFoodUnits
    if (currentFoodUnits != null && currentFoodUnits > 0) {
        val currentCarbs = currentFoodUnits * 15
        val latestSimilar = certainSnack.asReversed().firstOrNull { ep ->
            ep.quality >= 0.9 &&
                ep.insulinGiven < ep.rawDose - 0.01 &&
                ep.carbsG >= currentCarbs * 0.55 &&
                ep.carbsG <= currentCarbs * 1.8 &&
                ep.endGlucose != null &&
                beforeMs - ep.atMs <= 14 * DAY_MS
        }
        if (latestSimilar?.outcome == MealEpisode.Outcome.HIGH &&
            latestSimilar.endGlucose != null
        ) {
            similarHigh = SimilarHighEpisode(
                latestSimilar.startGlucose, latestSimilar.endGlucose,
                latestSimilar.carbsG, latestSimilar.atMs,
            )
        }
    }

    fun afterReset(ms: Long) = resetMs == null || ms > resetMs
    val recentReadings = readings.filter {
        it.atMs >= beforeMs - 14 * DAY_MS && it.atMs < beforeMs &&
            afterReset(it.atMs)
    }
    val fasting = patternStats(
        recentReadings, listOf("ناشتا / قبل صبحانه", "ناشتا"),
        opts.hypoThreshold,
    )
    val bedtime = patternStats(
        recentReadings, listOf("قبل خواب"), opts.hypoThreshold,
    )
    val night = patternStats(
        recentReadings, listOf("۳ بامداد"), opts.hypoThreshold,
    )

    val suggestions = mutableListOf<LearningSuggestion>()
    fun meanResidual(eps: List<MealEpisode>): Int = if (eps.isNotEmpty()) {
        round(eps.sumOf { it.residual ?: 0.0 } / eps.size).toInt()
    } else 0
    fun sinceLast(
        eps: List<MealEpisode>, outcome: MealEpisode.Outcome,
    ): Int {
        var n = 0
        for (i in eps.indices.reversed()) {
            if (eps[i].outcome == outcome) break
            n += 1
        }
        return n
    }
    val nightReadings = recentReadings.filter {
        it.label == "۳ بامداد" || it.label == "قبل خواب"
    }
    val fastingReadings = recentReadings.filter {
        it.label == "ناشتا / قبل صبحانه" || it.label == "ناشتا"
    }

    for (meal in listOf(
        MealKey.BREAKFAST, MealKey.LUNCH, MealKey.DINNER,
    )) {
        val currentCoeff = opts.coefficients[meal] ?: 0.0
        /* Only the CURRENT coefficient era: walk this meal's
           episodes backwards and stop at the first one that was
           not recorded with the current coefficient (a different
           stored value, or none stored). Equal values from an
           older era (1.2 -> 1.4 -> 1.2) never pool into the new
           run, and a missing stored coefficient is never imputed
           as current. Only meals actually injected count. */
        val era = mutableListOf<MealEpisode>()
        if (currentCoeff > 0) {
            for (ep in episodes.asReversed()) {
                if (ep.meal != meal) continue
                if (!ep.coefficientRecorded ||
                    kotlin.math.abs(ep.coefficient - currentCoeff) >= 0.001
                ) break
                era += ep
            }
            era.reverse()
        }
        val eps = era
            .filter {
                it.certain && !it.illness && !it.activity &&
                    it.insulinGiven > 0
            }
            .takeLast(8)
        /* Literal threshold counts for the message: HIGH also
           requires a rise/residual, so patternCount must count
           endGlucose > 180 itself, not the HIGH outcome. */
        val literalHighs = eps.filter {
            (it.endGlucose ?: 0.0) > 180
        }
        val literalLows = eps.filter {
            (it.endGlucose ?: Double.MAX_VALUE) < 90
        }
        val highs = eps.filter { it.outcome == MealEpisode.Outcome.HIGH }
        val lows = eps.filter { it.outcome == MealEpisode.Outcome.LOW }
        if (highs.size >= 3 && highs.size >= eps.size * 0.4 &&
            meanResidual(eps) >= 15 &&
            sinceLast(eps, MealEpisode.Outcome.HIGH) < 3
        ) {
            suggestions += LearningSuggestion(
                id = "coef-up-${meal.wire}",
                textFa = "قند بعد از ${meal.fa} با ضریب فعلی چند بار " +
                    "بالای ۱۸۰ مانده؛ این را در ویزیت بعدی به دکتر " +
                    "نشان بده. دوز را خودت عوض نکن.",
                evidenceFa = "در ${faNum(eps.size)} ${meal.fa} " +
                    "بررسی‌شده با ضریب فعلی، " +
                    "${faNum(literalHighs.size)} بار قند بعد از غذا " +
                    "بالای ۱۸۰ بوده.",
                confidence = evidenceConfidence(highs.size, eps.size),
                sampleCount = eps.size,
                patternCount = literalHighs.size,
                patternAtMs = literalHighs.map { it.atMs },
            )
        }
        if (lows.size >= 2 && lows.size >= eps.size * 0.3 &&
            meanResidual(eps) <= -15 &&
            sinceLast(eps, MealEpisode.Outcome.LOW) < 3
        ) {
            suggestions += LearningSuggestion(
                id = "coef-down-${meal.wire}",
                textFa = "قند بعد از ${meal.fa} با ضریب فعلی چند بار " +
                    "زیر ۹۰ آمده؛ این را در ویزیت بعدی به دکتر نشان " +
                    "بده. دوز را خودت عوض نکن.",
                evidenceFa = "در ${faNum(eps.size)} ${meal.fa} " +
                    "بررسی‌شده با ضریب فعلی، " +
                    "${faNum(literalLows.size)} بار قند بعد از غذا " +
                    "زیر ۹۰ بوده.",
                confidence = evidenceConfidence(lows.size, eps.size),
                sampleCount = eps.size,
                patternCount = literalLows.size,
                patternAtMs = literalLows.map { it.atMs },
            )
        }
    }
    val snackEps = certainSnack
        .filter { !it.illness && !it.activity }.takeLast(8)
    val snackHighs = snackEps
        .filter { it.outcome == MealEpisode.Outcome.HIGH }
    val snackLiteralHighs = snackEps.filter {
        (it.endGlucose ?: 0.0) > 180
    }
    if (snackHighs.size >= 2 && snackHighs.size >= snackEps.size * 0.4 &&
        meanResidual(snackEps) >= 15 &&
        sinceLast(snackEps, MealEpisode.Outcome.HIGH) < 2
    ) {
        suggestions += LearningSuggestion(
            id = "snack-pattern-high",
            textFa = "بعد از میان‌وعده چند بار قند بالا رفته؛ " +
                "این را در ویزیت بعدی به دکتر نشان بده. " +
                "دوز را خودت عوض نکن.",
            evidenceFa = "در ${faNum(snackEps.size)} میان‌وعده " +
                "بررسی‌شده، ${faNum(snackLiteralHighs.size)} بار " +
                "قند بعد از غذا بالای ۱۸۰ بوده.",
            confidence = evidenceConfidence(
                snackHighs.size, snackEps.size,
            ),
            sampleCount = snackEps.size,
            patternCount = snackLiteralHighs.size,
            patternAtMs = snackLiteralHighs.map { it.atMs },
        )
    }
    val foodMap = LinkedHashMap<String, MutableList<MealEpisode>>()
    for (ep in certainEpisodes) {
        if (ep.illness || ep.activity) continue
        for (name in ep.items.toSet()) {
            foodMap.getOrPut(name) { mutableListOf() } += ep
        }
    }
    val foodPatterns = foodMap.entries
        .filter { it.value.size >= 2 }
        .map { (nameFa, eps) ->
            FoodPattern(
                nameFa = nameFa, episodes = eps.size,
                highCount = eps.count {
                    it.outcome == MealEpisode.Outcome.HIGH
                },
                lowCount = eps.count {
                    it.outcome == MealEpisode.Outcome.LOW
                },
                meanResidual = meanResidual(eps),
                confidence = evidenceConfidence(
                    eps.count { it.outcome == MealEpisode.Outcome.HIGH },
                    eps.size,
                ),
                lastAtMs = eps.lastOrNull()?.atMs ?: 0,
            )
        }
        .sortedByDescending { it.meanResidual }
    var foodSuggestions = 0
    for ((nameFa, epsAll) in foodMap) {
        if (foodSuggestions >= 2) break
        val eps = epsAll.takeLast(8)
        val highs = eps.filter { it.outcome == MealEpisode.Outcome.HIGH }
        if (eps.size >= 3 && highs.size >= 2 &&
            highs.size >= eps.size * 0.5 &&
            meanResidual(eps) >= 30 &&
            sinceLast(eps, MealEpisode.Outcome.HIGH) < 2
        ) {
            foodSuggestions += 1
            suggestions += LearningSuggestion(
                id = "food-pattern-$nameFa",
                textFa = "بعد از «$nameFa» چند بار قند بالا رفته؛ " +
                    "مقدارش را با دکتر بررسی کن. این فقط همراهی در " +
                    "دفتر است، علت قطعی نیست. دوز را خودت عوض نکن.",
                evidenceFa = "در ${faNum(eps.size)} وعده اخیر با " +
                    "«$nameFa»، ${faNum(highs.size)} بار قند دو ساعت " +
                    "بعد بالای ۱۸۰ بوده.",
                confidence = evidenceConfidence(highs.size, eps.size),
                sampleCount = eps.size, patternCount = highs.size,
            )
        }
    }
    /* Sol audit: three tests one morning are one witness, not
       three days. Keep the first fasting reading per Tehran date. */
    val recentFasting = fastingReadings
        .distinctBy { tehranDateKey(it.atMs) }.takeLast(7)
    val recentFastingHigh = recentFasting.filter { it.glucose > 180 }
    val fastingResolved = recentFasting.size >= 3 &&
        recentFasting.takeLast(3).all { it.glucose <= 180 }
    if (recentFasting.size >= 3 && recentFastingHigh.size >= 3 &&
        !fastingResolved
    ) {
        suggestions += LearningSuggestion(
            id = "basal-fasting-high",
            textFa = "قند ناشتا چند روز بالاست؛ درباره انسولین پایه " +
                "با دکتر صحبت کن. دوز را خودت عوض نکن.",
            evidenceFa = "در ${faNum(recentFasting.size)} تست ناشتای " +
                "اخیر، ${faNum(recentFastingHigh.size)} بار قند بالای " +
                "۱۸۰ بوده.",
            confidence = evidenceConfidence(
                recentFastingHigh.size, recentFasting.size,
            ),
            sampleCount = recentFasting.size,
            patternCount = recentFastingHigh.size,
        )
    }
    if (fasting.lowCount >= 2 || night.lowCount >= 1) {
        suggestions += LearningSuggestion(
            id = "basal-night-low",
            textFa = "قند ناشتا یا شب چند بار پایین ثبت شده؛ برنامه " +
                "طبق دستور پزشک با ناشتای زیر ۸۰ پایه را یک واحد " +
                "کم می‌کند، ولی تکرار افت را با دکتر در میان بگذار.",
            evidenceFa = "در ۱۴ روز اخیر ناشتای پایین " +
                "${faNum(fasting.lowCount)} بار از ${faNum(fasting.count)} " +
                "بار و تست شب پایین ${faNum(night.lowCount)} بار از " +
                "${faNum(night.count)} بار ثبت شده.",
            confidence = Confidence.MEDIUM,
            sampleCount = fasting.count + night.count,
            patternCount = fasting.lowCount + night.lowCount,
        )
    }
    val shrunkCorrection = round3(
        1 + (correctionSensitivity - 1) *
            correctionEpisodes / (correctionEpisodes + 3),
    )
    if (correctionEpisodes >= 4 &&
        (shrunkCorrection < 0.8 || shrunkCorrection > 1.25)
    ) {
        suggestions += LearningSuggestion(
            id = "correction-sensitivity",
            textFa = if (shrunkCorrection < 0.8) {
                "اثر اصلاحی کمتر از انتظار بوده؛ با دکتر بررسی کن. " +
                    "دوز را خودت عوض نکن."
            } else {
                "اثر اصلاحی بیشتر از انتظار بوده؛ با دکتر بررسی کن. " +
                    "دوز را خودت عوض نکن."
            },
            evidenceFa = "در ${faNum(correctionEpisodes)} وعده اخیر " +
                "با بخش اصلاحی، این فرق دیده شده.",
            confidence = evidenceConfidence(
                correctionEpisodes, correctionEpisodes,
            ),
            sampleCount = correctionEpisodes,
            patternCount = correctionEpisodes,
        )
    }
    if (trust < 0.7 && certainSnack.isNotEmpty()) {
        suggestions += LearningSuggestion(
            id = "snack-iob-trust",
            textFa = "اثر انسولین قبلی در میان‌وعده با انتظار فرق " +
                "داشته؛ با دکتر بررسی کن. دوز را خودت عوض نکن.",
            evidenceFa = "در ${faNum(certainSnack.size)} میان‌وعده " +
                "اخیر با اندازه‌گیری بعدی، این فرق دیده شده.",
            confidence = evidenceConfidence(
                certainSnack.size, certainSnack.size,
            ),
            sampleCount = certainSnack.size,
            patternCount = certainSnack.size,
        )
    }

    val lateCertainEps = episodes.filter { it.lateCertain }
    val lateHighCount = lateCertainEps.count {
        it.lateOutcome == MealEpisode.Outcome.HIGH
    }
    data class TipGroup(
        val episodes: Int, val lateHigh: Int, val avgLateRise: Int?,
    )
    fun tipGroup(withTip: Boolean): TipGroup {
        val eps = lateCertainEps.filter { (it.tipDoneCount > 0) == withTip }
        return TipGroup(
            episodes = eps.size,
            lateHigh = eps.count {
                it.lateOutcome == MealEpisode.Outcome.HIGH
            },
            avgLateRise = if (eps.isNotEmpty()) {
                round(
                    eps.sumOf {
                        (it.lateEndGlucose ?: it.startGlucose) -
                            it.startGlucose
                    } / eps.size,
                ).toInt()
            } else null,
        )
    }
    val tipWith = tipGroup(true)
    val tipWithout = tipGroup(false)
    val lateWindow = lateCertainEps.takeLast(8)
    val lateWindowHigh = lateWindow.filter {
        it.lateOutcome == MealEpisode.Outcome.HIGH
    }
    var sinceLateHigh = 0
    for (i in lateWindow.indices.reversed()) {
        if (lateWindow[i].lateOutcome == MealEpisode.Outcome.HIGH) break
        sinceLateHigh += 1
    }
    if (lateWindowHigh.size >= 2 &&
        lateWindowHigh.size >= lateWindow.size * 0.4 &&
        sinceLateHigh < 3
    ) {
        suggestions += LearningSuggestion(
            id = "fat-protein-late-rise",
            textFa = "بعد از غذای چرب قند چند بار دیرتر بالا رفته؛ " +
                "چک قند ۳ تا ۴ ساعت بعدش یادت نرود و با دکتر صحبت " +
                "کن. دوز را خودت عوض نکن.",
            evidenceFa = "در ${faNum(lateWindow.size)} وعده چرب اخیر، " +
                "${faNum(lateWindowHigh.size)} بار قند ۳ تا ۵ ساعت " +
                "بعد بالا بوده.",
            confidence = evidenceConfidence(
                lateWindowHigh.size, lateWindow.size,
            ),
            sampleCount = lateWindow.size,
            patternCount = lateWindowHigh.size,
        )
    }
    if (tipWith.episodes >= 3 && tipWithout.episodes >= 3 &&
        tipWith.avgLateRise != null && tipWithout.avgLateRise != null &&
        abs(tipWith.avgLateRise - tipWithout.avgLateRise) >= 30
    ) {
        suggestions += LearningSuggestion(
            id = "fat-protein-tip-effect",
            textFa = if (tipWith.avgLateRise < tipWithout.avgLateRise) {
                "وقتی پیشنهادهای ساده مثل خالی‌کردن روغن انجام شده، بالا " +
                    "رفتن دیررس کمتر بوده است؛ همان کار ساده را ادامه دهید."
            } else {
                "انجام پیشنهادهای ساده هنوز بالا رفتن دیررس را کمتر " +
                    "نکرده است؛ اندازه‌گیری دیررس را نگه دارید و با دکتر " +
                    "صحبت کنید."
            },
            evidenceFa = "در ${faNum(tipWith.episodes)} وعده با " +
                "پیشنهاد ساده و ${faNum(tipWithout.episodes)} وعده " +
                "بدون آن، این فرق دیده شده.",
            confidence = Confidence.MEDIUM,
            sampleCount = tipWith.episodes + tipWithout.episodes,
            patternCount = min(tipWith.episodes, tipWithout.episodes),
        )
    }

    data class MrPair(val rise: Double, val fastingGlucose: Double, val atMs: Long)
    val mrPairList = mutableListOf<MrPair>()
    val usedFasting = mutableSetOf<Long>()
    for (n in nightReadings.sortedByDescending { it.atMs }) {
        val f = fastingReadings.firstOrNull { x ->
            x.atMs !in usedFasting && x.atMs > n.atMs &&
                x.atMs <= n.atMs + 14 * 3600000
        } ?: continue
        usedFasting += f.atMs
        mrPairList += MrPair(f.glucose - n.glucose, f.glucose, f.atMs)
    }
    mrPairList.sortBy { it.atMs }
    val mrPairs = mrPairList.size
    val mrRises = mrPairList.count { it.rise >= 50 }
    val mrHighRises = mrPairList.count {
        it.rise >= 50 && it.fastingGlucose > 180
    }
    val morningAvg = if (mrPairs > 0) {
        round(mrPairList.sumOf { it.rise } / mrPairs).toInt()
    } else null
    val morningResolved = mrPairs >= 3 &&
        mrPairList.takeLast(3).all { it.rise < 50 }
    if (mrPairs >= 3 && mrRises >= 2 && mrHighRises >= 2 &&
        !morningResolved
    ) {
        suggestions += LearningSuggestion(
            id = "morning-rise",
            textFa = "قند از شب تا صبح چند بار زیاد بالا رفته؛ " +
                "درباره ساعت و مقدار انسولین پایه با دکتر صحبت کن. " +
                "دوز را خودت عوض نکن.",
            evidenceFa = "در ${faNum(mrPairs)} شب اخیر، " +
                "${faNum(mrRises)} بار قند تا صبح زیاد بالا رفته و " +
                "${faNum(mrHighRises)} بار ناشتا بالای ۱۸۰ بوده.",
            confidence = evidenceConfidence(mrHighRises, mrPairs),
            sampleCount = mrPairs, patternCount = mrHighRises,
        )
    }
    val hypoTimes = entries
        .filter {
            it.kind == EntryKind.HYPO &&
                it.occurredAtMs >= beforeMs - 14 * DAY_MS &&
                afterReset(it.occurredAtMs)
        }
        .map { it.occurredAtMs }
    val lowEventTimes = (hypoTimes + recentReadings
        .filter { it.glucose < opts.hypoThreshold }
        .map { it.atMs }).sorted()
    val hypoCount14d = lowEventTimes.filterIndexed { i, t ->
        i == 0 || t - lowEventTimes[i - 1] > 3600000
    }.size
    if (hypoCount14d >= 2) {
        suggestions += LearningSuggestion(
            id = "hypo-pattern",
            textFa = "افت قند در دو هفته اخیر تکرار شده؛ برنامه " +
                "درمان افت و گلوکاگون را با دکتر قطعی کن. " +
                "دوز را خودت عوض نکن.",
            evidenceFa = "در ۱۴ روز اخیر ${faNum(hypoCount14d)} بار " +
                "افت قند یا عدد زیر ${faNum(opts.hypoThreshold)} " +
                "ثبت شده.",
            confidence = evidenceConfidence(hypoCount14d, hypoCount14d),
            sampleCount = hypoCount14d, patternCount = hypoCount14d,
        )
    }
    val basalMinutes = entries
        .filter {
            it.kind == EntryKind.BASAL && it.status == "done" &&
                it.occurredAtMs >= beforeMs - 14 * DAY_MS &&
                afterReset(it.occurredAtMs)
        }
        .map { tehranMinutesOfDay(it.occurredAtMs) }
    fun circularDev(a: Int, b: Int): Int {
        val d = abs(a - b) % 1440
        return min(d, 1440 - d)
    }
    val sortedBasal = basalMinutes.sorted()
    val medianBasal = if (sortedBasal.isNotEmpty()) {
        sortedBasal[sortedBasal.size / 2]
    } else 0
    val basalSpread = if (basalMinutes.size >= 2) {
        basalMinutes.maxOf { circularDev(it, medianBasal) }
    } else null
    if (basalMinutes.size >= 4 && basalSpread != null && basalSpread > 60) {
        suggestions += LearningSuggestion(
            id = "basal-timing-spread",
            textFa = "ساعت انسولین پایه در روزهای اخیر خیلی جابه‌جا " +
                "شده؛ هر روز همان ساعت بزن و با دکتر صحبت کن. " +
                "دوز را خودت عوض نکن.",
            evidenceFa = "در ${faNum(basalMinutes.size)} تزریق پایه " +
                "در ۱۴ روز، ساعت یک تزریق ${faNum(basalSpread)} " +
                "دقیقه با ساعت معمول فاصله داشته.",
            confidence = Confidence.MEDIUM,
            sampleCount = basalMinutes.size, patternCount = 1,
        )
    }
    val dataState = when {
        certainEpisodes.size >= 8 -> DataState.ENOUGH
        certainEpisodes.size >= 3 -> DataState.BUILDING
        else -> DataState.INSUFFICIENT
    }
    fun shrunkCarb(meal: MealKey) = round3(
        1 + (carbResponse[meal]!! - 1) *
            biasCount[meal]!! / (biasCount[meal]!! + 3),
    )
    val shrunkLateBias = round3(
        fatProteinBias * lateBiasCount / (lateBiasCount + 2),
    )
    val enabled = opts.settings.enabled
    return LearningState(
        enabled = enabled,
        iobTrust = if (enabled) trust else 1.0,
        episodes = episodes,
        certainEpisodes = certainEpisodes.size,
        certainSnackEpisodes = certainSnack.size,
        meanAbsError = meanAbsError, confidence = confidence,
        mealBias = if (enabled) shrunkBias()
        else MealKey.entries.associateWith { 0.0 },
        carbResponse = MealKey.entries.associateWith { shrunkCarb(it) },
        fatProteinBias = shrunkLateBias,
        lateFatProteinBias = shrunkLateBias,
        lateEpisodes = lateCertainEps.size, lateHighCount = lateHighCount,
        tipWithEpisodes = tipWith.episodes,
        tipWithLateHigh = tipWith.lateHigh,
        tipWithAvgLateRise = tipWith.avgLateRise,
        tipWithoutEpisodes = tipWithout.episodes,
        tipWithoutLateHigh = tipWithout.lateHigh,
        tipWithoutAvgLateRise = tipWithout.avgLateRise,
        activityBias = shrunkActivityBias(),
        illnessBias = shrunkIllnessBias(),
        correctionSensitivity = shrunkCorrection,
        correctionEpisodes = correctionEpisodes,
        fasting = fasting, bedtime = bedtime, night = night,
        similarHigh = if (enabled) similarHigh else null,
        suggestions = if (enabled) suggestions else emptyList(),
        foodPatterns = foodPatterns,
        dataState = dataState,
        morningRisePairs = mrPairs, morningRiseRises = mrRises,
        morningRiseAvg = morningAvg,
        hypoCount14d = hypoCount14d,
        basalTimingCount = basalMinutes.size,
        basalTimingSpreadMinutes = basalSpread,
    )
}

/** Bounded bias term (insulin units) for the snack suggestion. Only
 *  after at least two certain snack episodes. */
fun snackBiasUnits(
    certainSnackEpisodes: Int,
    snackMealBias: Double,
    correctionDivisor: Double,
    snackCoefficient: Double,
): Double {
    if (certainSnackEpisodes < 2) return 0.0
    val perUnit = correctionDivisor /
        // test68: coefficient is validated > 0 in settings on app
        // and server; the 1.0 fallback only guards a corrupt zero.
        (if (snackCoefficient != 0.0) snackCoefficient else 1.0)
    return min(1.0, max(-0.5, snackMealBias / perUnit))
}

/** Build the dose-engine learning input from a computed state.
 *  Suggestion-only unless BOTH manager apply + doctor confirmed. */
fun learningDoseInput(
    state: LearningState,
    settings: LearningSettings,
    correctionDivisor: Double,
    snackCoefficient: Double,
): LearningDoseInput? {
    if (!state.enabled) return null
    /* test68 server coordination: real bounded bias/trust reach the
       snack engine, but SnackRule applies them to the actionable
       dose ONLY when applyToDose AND doctorConfirmed are both on
       (manager switches, PIN-gated, mirrored and re-validated by
       the server). Otherwise they only shape the suggestion-only
       comparison. The applied dose never exceeds the doctor
       formula (SnackRule caps at normalFinalUnits). */
    return LearningDoseInput(
        iobTrust = state.iobTrust,
        biasUnits = snackBiasUnits(
            state.certainSnackEpisodes,
            state.mealBias[MealKey.SNACK] ?: 0.0,
            correctionDivisor, snackCoefficient,
        ),
        similarHigh = state.similarHigh?.let {
            SimilarHigh(it.startGlucose, it.endGlucose, it.carbsG)
        },
        applyToDose = settings.applyToDose,
        doctorConfirmed = settings.doctorConfirmed,
    )
}
