package ir.ckar.diabetesapp.domain

import kotlin.math.abs

/* Gentle, non-blocking meal & snack guidance (Phase 5 — pure domain).
 *
 * Hierarchy: clinician order first, then standard pediatric T1D safety
 * guidance. This module NEVER bans a food, NEVER blocks saving, and
 * NEVER modifies any dose or titration calculation.
 *
 * Inputs considered:
 *  - previous meal (carb load / time)
 *  - latest glucose / 2-hour post-meal glucose
 *  - estimated active rapid insulin (same quadratic model as the
 *    dose engine, so the card never disagrees with the dose math)
 *  - current Tehran wall time relative to bedtime
 */

data class MealGuidance(
    val titleFa: String,
    val messageFa: String,
    val suggestionFa: String,
    val isLowSafety: Boolean,
    val activeInsulinUnits: Double = 0.0,
)

/**
 * Estimate remaining active rapid insulin using the SAME quadratic
 * decay as SnackRule/DoseEngine: units x (1 - elapsed/duration)^2.
 * Informational only — never alters DoseEngine. (test26/K04: the old
 * linear model overstated active insulin vs the dose engine.)
 */
fun activeRapidInsulinUnits(
    entries: List<LogEntry>,
    atMs: Long,
    durationHours: Double = 4.0,
): Double {
    val durMs = (durationHours.coerceIn(1.0, 8.0) * 3_600_000.0)
    var total = 0.0
    for (e in entries.distinctBy { it.key }) {
        if (!e.trusted || e.deletedAtMs != null) continue
        if (e.kind != EntryKind.MEAL || e.status != "injected") continue
        val units = e.actualUnits ?: e.finalUnits ?: continue
        if (units <= 0.0 || units > 50.0) continue
        val elapsedMs = atMs - e.occurredAtMs
        if (elapsedMs < 0L || elapsedMs >= durMs) continue
        val tau = elapsedMs / durMs
        val remaining = units * (1.0 - tau) * (1.0 - tau)
        if (remaining > 0.0) total += remaining
    }
    return total
}

/**
 * Produce at most ONE concise, plain-Persian guidance card for the
 * current food/snack entry. Returns null when no special note is needed.
 */
fun computeMealGuidance(
    nowMs: Long,
    meal: MealKey,
    entries: List<LogEntry>,
    settings: DoseSettings,
    bedtimeTime: String = settings.bedtimeTime,
): MealGuidance? {
    val trusted = entries.filter {
        it.trusted && it.deletedAtMs == null && it.occurredAtMs <= nowMs + 5 * 60_000L
    }
    val recentWindowMs = 4 * 3_600_000L
    val prevMealWindowMs = 5 * 3_600_000L

    /* test40: judge freshness by the MEASURED time, not the meal
       row's stamp — a reading taken 2 h ago and attached to a
       meal now must not be presented as the current state. */
    val latestGlucoseEntry = trusted
        .mapNotNull { e ->
            if ((e.kind != EntryKind.GLUCOSE &&
                    e.kind != EntryKind.MEAL) ||
                e.glucose == null || !e.glucose.isFinite()
            ) return@mapNotNull null
            val measuredMs = e.glucoseMeasuredAtMs
                ?: if (e.isContextOnly) null else e.occurredAtMs
            measuredMs?.let { e to it }
        }
        .filter { nowMs - it.second in 0..recentWindowMs }
        .maxByOrNull { it.second }
    /* test26: a reading older than 90 minutes must not be presented
       as the current state («قند هنوز بالاست» hours later). */
    val freshGlucoseEntry = latestGlucoseEntry?.takeIf {
        nowMs - it.second in 0..90 * 60_000L
    }
    val lastGlucose = freshGlucoseEntry?.first?.glucose
    val lastGlucoseTimeFa = freshGlucoseEntry?.let {
        tehranTimeFa(it.second)
    }

    val lowSafetyBound = maxOf(settings.hypoThreshold + 15.0, 85.0)
    val recentHypo = trusted.any {
        it.kind == EntryKind.HYPO && nowMs - it.occurredAtMs in 0..90 * 60_000L
    }
    /* Sol audit: a recovered hypo (newer reading back in range)
       must not keep the «قند پایین است» title. */
    val hypoRecovered = recentHypo && lastGlucose != null &&
        lastGlucose > lowSafetyBound

    val previousMeal = trusted
        .filter {
            it.kind == EntryKind.MEAL &&
                !it.isPostMealCorrection &&
                it.status != "not_injected" &&
                nowMs - it.occurredAtMs in 0..prevMealWindowMs
        }
        .maxByOrNull { it.occurredAtMs }

    val iob = activeRapidInsulinUnits(
        trusted, nowMs, settings.snackRule.insulinDurationHours,
    )

    // 1. Safety first: low / near-low glucose or recent hypo.
    if ((recentHypo && !hypoRecovered) ||
        (lastGlucose != null && lastGlucose <= lowSafetyBound)
    ) {
        return MealGuidance(
            titleFa = "قند پایین است",
            messageFa = "یک خوراکی شیرین کنار دستت باشد.",
            suggestionFa = "مثل آب‌میوه یا خرما، طبق دستور پزشک.",
            isLowSafety = true,
            activeInsulinUnits = iob,
        )
    }

    // 2. High active insulin while glucose is not elevated.
    if (iob >= 1.0 && (lastGlucose == null || lastGlucose < 130.0)) {
        return MealGuidance(
            titleFa = "انسولین قبلی هنوز اثر دارد",
            messageFa = "قند ممکن است پایین بیاید.",
            suggestionFa = "اگر نشانه افت دیدی، قند را دوباره بگیر.",
            isLowSafety = true,
            activeInsulinUnits = iob,
        )
    }

    // 3. Elevated glucose or previous high-carb meal with upper-normal glucose.
    val lastTwoHourEntry = trusted
        .filter {
            it.kind == EntryKind.GLUCOSE &&
                !it.isContextOnly &&
                it.glucose != null &&
                it.label.contains("دو ساعت") &&
                nowMs - (it.glucoseMeasuredAtMs ?: it.occurredAtMs) in
                0..90 * 60_000L
        }
        .maxByOrNull { it.glucoseMeasuredAtMs ?: it.occurredAtMs }
    /* test47: a newer valid reading at/below threshold supersedes
       the two-hour high — no «قند بالاست» beside «آخرین قند ۱۲۰». */
    val lastTwoHourHigh = lastTwoHourEntry != null &&
        lastTwoHourEntry.glucose!! > settings.threshold &&
        !(latestGlucoseEntry != null &&
            latestGlucoseEntry.second >
                (lastTwoHourEntry.glucoseMeasuredAtMs
                    ?: lastTwoHourEntry.occurredAtMs) &&
            latestGlucoseEntry.first.glucose!! <= settings.threshold)

    val prevHighCarb = (previousMeal?.foodUnits ?: 0.0) >= 4.0

    if ((lastGlucose != null && lastGlucose > settings.threshold) || lastTwoHourHigh) {
        return MealGuidance(
            titleFa = "قند بالاست",
            messageFa = if (lastGlucose != null && lastGlucoseTimeFa != null) {
                "آخرین قند ${faNum(lastGlucose)} در ساعت $lastGlucoseTimeFa بود."
            } else "قند دو ساعت بعد غذا بالا بوده.",
            suggestionFa = "خوراکی شیرین قند را بالاتر نگه می‌دارد.",
            isLowSafety = false,
            activeInsulinUnits = iob,
        )
    }

    if (prevHighCarb && lastGlucose != null && lastGlucose > 130.0) {
        return MealGuidance(
            titleFa = "خوراکی سبک‌تر",
            messageFa = "وعده قبلی زیاد بود.",
            suggestionFa = "یک خوراکی سبک انتخاب کن.",
            isLowSafety = false,
            activeInsulinUnits = iob,
        )
    }

    // 4. Close to bedtime in Tehran wall time.
    val bedMin = timeToMinutes(bedtimeTime) ?: (22 * 60)
    val nowMin = tehranMinutesOfDay(nowMs)
    val diffToBed = circularDiffMinutes(nowMin, bedMin)
    if (diffToBed in -60..60 && meal == MealKey.SNACK && abs(diffToBed) <= 60) {
        return MealGuidance(
            titleFa = "نزدیک خواب است",
            messageFa = "خوراکی سبک‌تر برای شب بهتر است.",
            suggestionFa = "یک خوراکی سبک انتخاب کن.",
            isLowSafety = false,
            activeInsulinUnits = iob,
        )
    }

    return null
}
