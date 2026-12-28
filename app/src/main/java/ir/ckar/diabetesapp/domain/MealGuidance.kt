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
 *  - estimated active rapid insulin (IOB, linear decay)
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
 * Estimate remaining active rapid insulin (IOB) using linear decay over
 * [durationHours]. Informational only — never alters DoseEngine.
 */
fun activeRapidInsulinUnits(
    entries: List<LogEntry>,
    atMs: Long,
    durationHours: Double = 4.0,
): Double {
    val durMs = (durationHours.coerceIn(1.0, 8.0) * 3_600_000.0)
    var total = 0.0
    for (e in entries) {
        if (!e.trusted || e.deletedAtMs != null) continue
        if (e.kind != EntryKind.MEAL || e.status != "injected") continue
        val units = e.actualUnits ?: e.finalUnits ?: continue
        if (units <= 0.0 || units > 50.0) continue
        val elapsedMs = atMs - e.occurredAtMs
        if (elapsedMs < 0L || elapsedMs >= durMs) continue
        val remaining = units * (1.0 - elapsedMs / durMs)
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

    val latestGlucoseEntry = trusted
        .filter {
            (it.kind == EntryKind.GLUCOSE || it.kind == EntryKind.MEAL) &&
                !it.isContextOnly &&
                it.glucose != null &&
                nowMs - it.occurredAtMs in 0..recentWindowMs
        }
        .maxByOrNull { it.occurredAtMs }
    val lastGlucose = latestGlucoseEntry?.glucose

    val recentHypo = trusted.any {
        it.kind == EntryKind.HYPO && nowMs - it.occurredAtMs in 0..90 * 60_000L
    }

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

    val lowSafetyBound = maxOf(settings.hypoThreshold + 15.0, 85.0)
    // 1. Safety first: low / near-low glucose or recent hypo.
    if (recentHypo || (lastGlucose != null && lastGlucose <= lowSafetyBound)) {
        return MealGuidance(
            titleFa = "پیشنهاد ایمنی قند پایین",
            messageFa = "قند پایین یا نزدیک افت است. خوراکی شیرین زودجذب کنار دستت باشد.",
            suggestionFa = "پیشنهاد امن: آب‌میوه، قند یا خرما طبق دستور پزشک.",
            isLowSafety = true,
            activeInsulinUnits = iob,
        )
    }

    // 2. High active insulin while glucose is not elevated.
    if (iob >= 1.0 && (lastGlucose == null || lastGlucose < 130.0)) {
        return MealGuidance(
            titleFa = "انسولین فعال بالاست",
            messageFa = "هنوز انسولین قبلی در بدن کار می‌کند و ممکن است قند پایین بیاید.",
            suggestionFa = "خوراکی متعادل بده و اگر نشانه افت دیدی قند را دوباره چک کن.",
            isLowSafety = true,
            activeInsulinUnits = iob,
        )
    }

    // 3. Elevated glucose or previous high-carb meal with upper-normal glucose.
    val lastTwoHourHigh = trusted
        .filter {
            it.kind == EntryKind.GLUCOSE &&
                !it.isContextOnly &&
                it.glucose != null &&
                it.label.contains("دو ساعت") &&
                nowMs - it.occurredAtMs in 0..recentWindowMs
        }
        .maxByOrNull { it.occurredAtMs }
        ?.glucose
        ?.let { it > settings.threshold } == true

    val prevHighCarb = (previousMeal?.foodUnits ?: 0.0) >= 4.0

    if ((lastGlucose != null && lastGlucose > settings.threshold) || lastTwoHourHigh) {
        return MealGuidance(
            titleFa = "پیشنهاد برای این ${meal.fa}",
            messageFa = "قند هنوز بالاست. خوراکی شیرین قند را بالاتر نگه می‌دارد.",
            suggestionFa = "گزینه کم‌کربوهیدرات: خیار، پنیر، تخم‌مرغ، ماست ساده یا مغزها.",
            isLowSafety = false,
            activeInsulinUnits = iob,
        )
    }

    if (prevHighCarb && lastGlucose != null && lastGlucose > 130.0) {
        return MealGuidance(
            titleFa = "پیشنهاد سبک‌تر",
            messageFa = "وعده قبلی پرکربوهیدرات بود. خوراکی سبک‌تر قند را آرام‌تر نگه می‌دارد.",
            suggestionFa = "گزینه کم‌کربوهیدرات: خیار، پنیر، تخم‌مرغ یا ماست ساده.",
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
            titleFa = "نزدیک ساعت خواب",
            messageFa = "نزدیک خواب، خوراکی سبک‌تر قند شب را آرام‌تر نگه می‌دارد.",
            suggestionFa = "گزینه سبک: پنیر، تخم‌مرغ یا ماست ساده.",
            isLowSafety = false,
            activeInsulinUnits = iob,
        )
    }

    return null
}
