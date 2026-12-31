package ir.ckar.diabetesapp.domain

import java.time.Instant
import java.time.ZoneId

/** Clinician titration rule, proposal-only in the app:
 *  a manager confirms before any setting changes. The idempotency key
 *  is derived from the triggering readings, so the same evidence can
 *  never be applied twice. */
data class DoctorTitrationSettings(
    val enabled: Boolean = true,
    val targetLow: Double = DoctorDefaults.TARGET_LOW,
    val targetHigh: Double = DoctorDefaults.TARGET_HIGH,
    val coefficientSteps: List<Double> = listOf(1.5, 1.7, 2.0, 2.2, 2.5),
    val basalStepUnits: Double = 1.0,
    val appliedKeys: List<String> = emptyList(),
    val orderVersion: String = "2026-12-27",
)

enum class TitrationKind { BASAL_UP, BASAL_DOWN, COEFFICIENT_UP }

data class TitrationProposal(
    val kind: TitrationKind,
    val key: String,
    val fromValue: Double,
    val toValue: Double,
    val reasonFa: String,
    val shortFa: String = "",
)

/**
 * Coefficient step watch (test13): post-meal highs are counted per
 * MEAL from the current coefficient only — a meal dosed with the
 * previous coefficient never counts, and calendar days do not
 * matter. Two consecutive highs = a plain warning (the next meal
 * decides); three = a proposal the family/manager must confirm.
 * Nothing ever changes automatically, and when basal changed the
 * same day while fever/illness is present the proposal is held:
 * fever itself raises glucose and the dose need can fall when the
 * fever ends, so stacking two changes would risk a hypo.
 */
data class CoefficientWatch(
    val streak: Int,
    val fromCoefficient: Double,
    val toCoefficient: Double,
    val shortFa: String,
    val detailFa: String,
    val heldForFeverAndBasal: Boolean,
    val readingKeys: List<String>,
) {
    val proposalReady: Boolean
        get() = streak >= 3 && !heldForFeverAndBasal
}

fun coefficientWatch(
    entries: List<LogEntry>,
    dose: DoseSettings,
    fixedCoefficient: Double,
    rule: DoctorTitrationSettings,
    nowMs: Long = entries.maxOfOrNull { it.occurredAtMs } ?: 0L,
): CoefficientWatch? {
    if (!rule.enabled) return null
    val next = rule.coefficientSteps
        .firstOrNull { it > fixedCoefficient + 1e-9 } ?: return null
    val meals = entries.filter {
        it.trusted && it.deletedAtMs == null &&
            it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
            it.meal in setOf(MealKey.BREAKFAST, MealKey.LUNCH, MealKey.DINNER)
    }
    fun linkedMealOf(reading: LogEntry): LogEntry? = meals
        .filter {
            it.occurredAtMs <= reading.occurredAtMs &&
                reading.occurredAtMs - it.occurredAtMs in
                /* test47: the two-hour check window is 90..150 min; a
           reading 45 min after a meal is not two-hour evidence. */
        90L * 60000..150L * 60000
        }.maxByOrNull { it.occurredAtMs }
    fun mealCoefficientOf(reading: LogEntry): Double? {
        val meal = linkedMealOf(reading)
        // test34: a linked meal that was not injected is not a
        // complete meal; no linked meal row at all (legacy reading)
        // still counts at the current coefficient.
        return when {
            meal == null -> null
            meal.status == "injected" -> meal.coefficient
            else -> null
        }
    }
    // One reading per meal (rechecks within 90 min replace, not add;
    // distinct meals' two-hour checks can be under 3 h apart);
    // only the latest evidence may raise a card, the streak itself
    // is counted by meals, not by calendar days.
    val postAll = readings(entries, setOf("دو ساعت بعد غذا"))
        .filter { it.occurredAtMs <= nowMs }
        .filter {
            val c = mealCoefficientOf(it)
            c != null && kotlin.math.abs(c - fixedCoefficient) < 1e-9
        }
    /* test28: one reading per MEAL, by linked meal identity —
       two readings 90 min apart after the same lunch are one
       evidence, never two streak steps. */
    val post = mutableListOf<LogEntry>()
    for (r in postAll) {
        val mealMs = linkedMealOf(r)?.occurredAtMs
        val lastMealMs = post.lastOrNull()
            ?.let { linkedMealOf(it)?.occurredAtMs }
        if (post.isEmpty() || mealMs != lastMealMs) post += r
        else post[post.lastIndex] = r
    }
    val latest = post.lastOrNull() ?: return null
    /* test47: a newer two-hour reading at/below target ends the
       card even when its meal is unusable for counting (not
       injected / previous coefficient) — it must not vanish from
       the end-of-card logic. */
    val latestRawPost = readings(entries, setOf("دو ساعت بعد غذا"))
        .filter { it.occurredAtMs <= nowMs }
        .maxByOrNull { it.occurredAtMs }
    if (latestRawPost != null &&
        latestRawPost.occurredAtMs > latest.occurredAtMs &&
        latestRawPost.glucose!! <= rule.targetHigh
    ) return null
    /* test38: the watch card ends when its evidence goes stale
       (48 h without a newer two-hour reading), when a reading at
       or below target breaks the streak, or when the proposal
       takes over. The streak count itself is unchanged. */
    if (nowMs - latest.occurredAtMs > 48L * 3600 * 1000) return null
    /* test49: a normal two-hour reading breaks the streak even
       when its meal is ineligible for counting (no_insulin /
       old coefficient): high, high, normal, high is not three
       consecutive highs. Walk the raw readings backwards; count
       only eligible highs until the first normal reading. */
    val eligibleKeys = post.map { it.key }.toSet()
    val rawPost = readings(entries, setOf("دو ساعت بعد غذا"))
        .filter { it.occurredAtMs <= nowMs }
        .sortedBy { it.occurredAtMs }
    val streakReadings = mutableListOf<LogEntry>()
    for (r in rawPost.asReversed()) {
        if (r.glucose!! <= rule.targetHigh) break
        if (r.key in eligibleKeys) streakReadings += r
    }
    streakReadings.reverse()
    val streak = streakReadings.size
    if (streak < 2) return null

    val feverOrIllness = entries.any { e ->
        e.trusted && e.deletedAtMs == null &&
            e.occurredAtMs <= nowMs &&
            nowMs - e.occurredAtMs <= 24L * 3600 * 1000 &&
            (e.sickDay || e.snackContext.illness ||
                e.snackContext.fever || e.symptoms.isNotEmpty())
    }
    val today = dayOf(nowMs)
    val basalDone = entries.filter {
        it.trusted && it.deletedAtMs == null &&
            it.kind == EntryKind.BASAL && it.status == "done" &&
            it.basalUnits != null && it.occurredAtMs <= nowMs
    }.sortedBy { it.occurredAtMs }
    val basalToday = basalDone.lastOrNull { dayOf(it.occurredAtMs) == today }
    val basalBefore = basalDone.lastOrNull { dayOf(it.occurredAtMs) < today }
    val basalChangedToday =
        (basalToday != null && basalBefore != null &&
            kotlin.math.abs(basalToday.basalUnits!! - basalBefore.basalUnits!!) > 1e-9) ||
        (basalToday != null &&
            kotlin.math.abs(basalToday.basalUnits!! - dose.basalUnits) > 1e-9) ||
        rule.appliedKeys.any {
            (it.startsWith("basal-up:") || it.startsWith("basal-down:")) &&
                it.contains(today.toString())
        }
    val held = feverOrIllness || basalChangedToday
    val valuesFa = streakReadings.joinToString("، ") { faNum(it.glucose!!) }
    val heldFa = when {
        feverOrIllness && basalChangedToday ->
            " امروز انسولین پایه (لانتوس) هم عوض شده و تب/بیماری هست؛ " +
                "فعلاً ضریب خودکار عوض نمی‌شود. این‌طوری اثر هر دو با هم قاطی نمی‌شود."
        feverOrIllness ->
            " امروز تب/بیماری ثبت شده؛ تب خودش قند را بالا می‌برد و بعد از قطع تب " +
                "خطر افت قند هست. برای همین فعلاً افزایش ضریب را نگه داشته‌ایم."
        basalChangedToday ->
            " امروز انسولین پایه (لانتوس) عوض شده؛ فعلاً افزایش ضریب نگه داشته " +
                "تا اثر هر دو تغییر با هم قاطی نشود."
        else -> ""
    }
    val shortFa = when {
        streak == 2 ->
            "دو نوبت پشت سر هم بالا بوده؛ اگر این وعده هم دو ساعت بعد " +
                "بالای ${faNum(rule.targetHigh)} ماند، از وعده بعد ضریب " +
                "${faNum(next, 1)} می‌شود.$heldFa"
        held ->
            "${faNum(streak)} نوبت پشت سر هم بالا بوده، ولی فعلاً ضریب " +
                "عوض نمی‌شود.$heldFa"
        else ->
            "${faNum(streak)} نوبت پشت سر هم بالا بوده. ضریب از " +
                "${faNum(fixedCoefficient, 1)} به ${faNum(next, 1)} شود؟ " +
                "خانواده باید تأیید کند."
    }
    val detailFa = "قند دو ساعت بعد غذا ${faNum(streak)} نوبت پشت سر هم " +
        "بالای ${faNum(rule.targetHigh)} بوده ($valuesFa). شمارش از تغییر " +
        "ضریب شروع شده و وعده‌های ضریب قبلی شمرده نشده‌اند؛ روزهای " +
        "تقویمی ملاک نیست، خود وعده‌ها ملاک‌اند. پلکان ضریب: " +
        rule.coefficientSteps.joinToString(" ← ") { faNum(it, 1) } +
        ". تب و بیماری خودش قند را بالا می‌برد و وقتی تب قطع شود نیاز " +
        "به انسولین می‌تواند کم شود و خطر افت بالا برود؛ برای همین " +
        "برنامه هیچ تغییری را خودکار و بی‌توضیح نمی‌دهد و افزایش ضریب " +
        "افزایش ضریب فقط با تأیید خانواده/مدیر، از وعده بعد اعمال می‌شود." + heldFa
    return CoefficientWatch(
        streak = streak,
        fromCoefficient = fixedCoefficient,
        toCoefficient = next,
        shortFa = shortFa,
        detailFa = detailFa,
        heldForFeverAndBasal = held,
        readingKeys = streakReadings.map { it.key },
    )
}

private val TEHRAN: ZoneId = ZoneId.of("Asia/Tehran")
private fun dayOf(ms: Long) =
    Instant.ofEpochMilli(ms).atZone(TEHRAN).toLocalDate()

private fun readings(entries: List<LogEntry>, labels: Set<String>) =
    entries.filter {
        it.trusted && it.deletedAtMs == null &&
            it.kind == EntryKind.GLUCOSE && it.glucose != null &&
            it.glucose.isFinite() && it.label in labels
    }.sortedBy { it.occurredAtMs }

/** test34: doctor rule «glucose below 80 -> today's basal one
 *  step less». The 03:00 night check is NOT labelled fasting, so
 *  the old fasting-only trigger missed it and the app showed the
 *  full basal. Any trusted low reading today, before today's
 *  basal is recorded, lowers today's effective basal. Never
 *  double-applies: an applied basal-down key for today, or a
 *  basal already recorded today, stops it. */
data class EffectiveBasal(
    val units: Double,
    val reduced: Boolean,
    val lowGlucose: Double? = null,
    val lowAtMs: Long? = null,
)


/** All glucose readings on [day] by their own timestamps, nested
 * hypo readings included (test47 shared low detection). */
private fun lowReadingsOnDay(
    entries: List<LogEntry>, day: java.time.LocalDate, nowMs: Long,
): List<Pair<Long, Double>> = entries.flatMap { e ->
    if (!e.trusted || e.deletedAtMs != null) {
        emptyList()
    } else {
        val own = if (e.glucose != null && e.glucose.isFinite() &&
            !e.isContextOnly && e.occurredAtMs <= nowMs &&
            dayOf(e.occurredAtMs) == day &&
            e.kind in setOf(
                EntryKind.GLUCOSE, EntryKind.MEAL, EntryKind.HYPO)
        ) listOf(e.occurredAtMs to e.glucose) else emptyList()
        own + e.readings.filter {
            it.glucose.isFinite() && dayOf(it.atMs) == day &&
                it.atMs <= nowMs
        }.map { it.atMs to it.glucose }
    }
}.sortedBy { it.first }

fun effectiveBasalToday(
    entries: List<LogEntry>,
    dose: DoseSettings,
    rule: DoctorTitrationSettings,
    nowMs: Long,
): EffectiveBasal {
    val base = dose.basalUnits
    if (!rule.enabled || base <= rule.basalStepUnits) {
        return EffectiveBasal(base, false)
    }
    val today = dayOf(nowMs)
    val basalDoneToday = entries.any {
        it.trusted && it.deletedAtMs == null &&
            it.kind == EntryKind.BASAL && it.status == "done" &&
            dayOf(it.occurredAtMs) == today
    }
    if (basalDoneToday) return EffectiveBasal(base, false)
    val appliedToday = rule.appliedKeys.any {
        it.startsWith("basal-down:") &&
            it.split(":").getOrNull(2) == today.toString()
    }
    if (appliedToday) return EffectiveBasal(base, false)
    /* test47: nested hypo readings carry their own time — a
       session started yesterday 23:50 with a 00:05 reading today
       still lowers today's basal. The parent row's day must not
       hide today's nested reading. */
    val lows = lowReadingsOnDay(entries, today, nowMs)
        .filter { it.second < rule.targetLow }
    val low = lows.firstOrNull() ?: return EffectiveBasal(base, false)
    return EffectiveBasal(
        units = base - rule.basalStepUnits,
        reduced = true,
        lowGlucose = low.second,
        lowAtMs = low.first,
    )
}

fun titrationProposals(
    entries: List<LogEntry>,
    dose: DoseSettings,
    fixedCoefficient: Double,
    rule: DoctorTitrationSettings,
    nowMs: Long = entries.maxOfOrNull { it.occurredAtMs } ?: 0L,
): List<TitrationProposal> {
    if (!rule.enabled) return emptyList()
    val out = mutableListOf<TitrationProposal>()
    val fasting = readings(entries, setOf("ناشتا / قبل صبحانه", "ناشتا", "قبل صبحانه"))
        .filter { it.occurredAtMs <= nowMs && nowMs - it.occurredAtMs <= 3L * 24 * 3600 * 1000 }
        .groupBy { dayOf(it.occurredAtMs) }.values.map { it.last() }
        .sortedBy { it.occurredAtMs }
    val latestFasting = fasting.lastOrNull()
    val effBasal = effectiveBasalToday(entries, dose, rule, nowMs)
    val lowToday = lowReadingsOnDay(entries, dayOf(nowMs), nowMs)
        .any { it.second < rule.targetLow }
    if (effBasal.reduced) {
        val key = "basal-down:low:${dayOf(nowMs)}:" +
            "${dose.basalUnits}->${effBasal.units}"
        if (key !in rule.appliedKeys) out += TitrationProposal(
            TitrationKind.BASAL_DOWN, key, dose.basalUnits,
            effBasal.units,
            "قند امروز ${faNum(effBasal.lowGlucose ?: 0.0)} و زیر ${faNum(rule.targetLow)} بوده است؛ طبق دستور پزشک انسولین پایه امروز ${faNum(rule.basalStepUnits)} واحد کمتر است: ${faNum(effBasal.units)} واحد به‌جای ${faNum(dose.basalUnits)} واحد. برنامه همین مقدار کمتر را نشان می‌دهد و ثبت می‌کند.",
        )
    } else if (!lowToday && fasting.size >= 2) {
        val prev = fasting[fasting.size - 2]
        val last = fasting.last()
        if (dayOf(last.occurredAtMs) == dayOf(prev.occurredAtMs).plusDays(1) &&
            prev.glucose!! > rule.targetHigh && last.glucose!! > rule.targetHigh
        ) {
            /* test26: date in the key so basalChangedToday can see
               it; the legacy key is still honoured so an already
               applied step never re-proposes. */
            val key = "basal-up:${dayOf(last.occurredAtMs)}:" +
                "${prev.key}:${last.key}"
            val legacyKey = "basal-up:${prev.key}:${last.key}"
            if (key !in rule.appliedKeys &&
                legacyKey !in rule.appliedKeys
            ) out += TitrationProposal(
                TitrationKind.BASAL_UP, key, dose.basalUnits,
                dose.basalUnits + rule.basalStepUnits,
                "قند ناشتا دو روز پشت سر هم بالای ${faNum(rule.targetHigh)} بوده (${faNum(prev.glucose)} و ${faNum(last.glucose)})؛ طبق دستور پزشک انسولین پایه ${faNum(rule.basalStepUnits)} واحد بیشتر شود: از ${faNum(dose.basalUnits)} به ${faNum(dose.basalUnits + rule.basalStepUnits)} واحد.",
            )
        }
    }
    // Coefficient: two consecutive post-meal highs only warn
    // (coefficientWatch); the third makes a confirmable proposal.
    val watch = coefficientWatch(entries, dose, fixedCoefficient, rule, nowMs)
    if (watch != null && watch.proposalReady) {
        val key = "coeff-up:" + watch.readingKeys.takeLast(3)
            .joinToString(":")
        if (key !in rule.appliedKeys) out += TitrationProposal(
            TitrationKind.COEFFICIENT_UP, key,
            watch.fromCoefficient, watch.toCoefficient,
            watch.detailFa, shortFa = watch.shortFa,
        )
    }
    return out
}
