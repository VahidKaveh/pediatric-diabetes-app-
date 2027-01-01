package ir.ckar.diabetesapp.domain

import java.time.Instant
import java.time.ZoneId

/** Clinician titration rule (test57): the deterministic doctor
 *  rules apply AUTOMATICALLY — basal up after two consecutive high
 *  fasting readings, coefficient up after three consecutive high
 *  two-hour readings, and today's basal one step less after a
 *  FASTING low today (C54-08: a night/bedtime/post-meal low alone
 *  never reduces basal). No manager PIN and no family confirmation gate
 *  these; the app notifies every phone once per applied key and
 *  the explanation page shows the exact evidence. The server
 *  re-validates the evidence before applying BASAL_UP /
 *  COEFFICIENT_UP, and the idempotency key is derived from the
 *  triggering readings, so the same evidence can never be applied
 *  twice. Coefficient DOWN and a permanent basal DOWN are NOT
 *  doctor rules here: they stay discussion suggestions only. */
data class DoctorTitrationSettings(
    val enabled: Boolean = true,
    val targetLow: Double = DoctorDefaults.TARGET_LOW,
    val targetHigh: Double = DoctorDefaults.TARGET_HIGH,
    val coefficientSteps: List<Double> = DOCTOR_COEFFICIENT_LADDER,
    val basalStepUnits: Double = 1.0,
    val appliedKeys: List<String> = emptyList(),
    val orderVersion: String = "2026-12-27",
    /* test57: last change the server actually applied
       (doctorTitration.lastApplied). Drives the one-time
       notification on every phone and the explanation page,
       including a change applied from the other phone. */
    val lastApplied: TitrationApplied? = null,
)

/** Doctor sheet ladder (test68): 0.7 to 2.7. */
val DOCTOR_COEFFICIENT_LADDER =
    listOf(0.5, 0.7, 1.0, 1.2, 1.5, 1.7, 2.0, 2.2, 2.5, 2.7, 3.0)

enum class TitrationKind {
    BASAL_UP, BASAL_DOWN, COEFFICIENT_UP, COEFFICIENT_DOWN
}

/** One applied deterministic change, as the server reports it:
 *  {key, kind, from, to, atMs, reasonFa}. */
data class TitrationApplied(
    val key: String,
    val kind: TitrationKind,
    val fromValue: Double,
    val toValue: Double,
    val atMs: Long,
    val reasonFa: String,
)

/** One glucose reading behind a change, for the explanation page. */
data class TitrationEvidence(
    val atMs: Long,
    val glucose: Double,
    val labelFa: String,
)

data class TitrationProposal(
    val kind: TitrationKind,
    val key: String,
    val fromValue: Double,
    val toValue: Double,
    val reasonFa: String,
    val shortFa: String = "",
    val evidence: List<TitrationEvidence> = emptyList(),
    /* test68: settings-writing proposals the server may apply.
       The same-day basal reduction (fasting low today) is NOT one:
       it only changes today's shown amount. A fasting-low basal
       step IS one, per the doctor sheet. */
    val autoApply: Boolean = false,
)

/** test57: which proposals the app may send to the server's
 *  applyDoctorTitration by itself. BASAL_DOWN is a same-day
 *  effective amount (never a settings write), an unpaired phone
 *  cannot apply anything, and a key already applied or already
 *  attempted this session is never retried in a loop — a network
 *  failure waits for the next session/sync instead of spinning. */
fun autoApplyTitrationProposals(
    proposals: List<TitrationProposal>,
    appliedKeys: List<String>,
    attemptedKeys: Set<String>,
    paired: Boolean,
    lastApplied: TitrationApplied? = null,
): List<TitrationProposal> {
    if (!paired) return emptyList()
    return proposals.filter { proposal ->
        /* Session signature guard: if a reading's key mutates
           (local-only row enqueued during pull), the same
           kind/from/to step is still never sent twice. */
        val signature = "sig:${proposal.kind.name}:" +
            "${proposal.fromValue}->${proposal.toValue}"
        /* Evidence that already produced the last applied change
           can never trigger another step, even under a new key. */
        val evidenceAlreadyApplied = lastApplied != null &&
            lastApplied.kind == proposal.kind &&
            proposal.evidence.isNotEmpty() &&
            proposal.evidence.maxOf { it.atMs } <=
                lastApplied.atMs
        proposal.autoApply &&
            proposal.key !in appliedKeys &&
            proposal.key !in attemptedKeys &&
            signature !in attemptedKeys &&
            !evidenceAlreadyApplied
    }
}

/** Session-attempt signature stored beside the key. */
fun titrationAttemptSignature(proposal: TitrationProposal): String =
    "sig:${proposal.kind.name}:" +
        "${proposal.fromValue}->${proposal.toValue}"

/**
 * Coefficient step watch (test13): post-meal highs are counted per
 * MEAL from the current coefficient only — a meal dosed with the
 * previous coefficient never counts, and calendar days do not
 * matter. Two consecutive highs = a plain warning (the next meal
 * decides); three = the deterministic doctor rule, applied
 * automatically from the next meal and notified (test57). The
 * one hold: when basal changed the same day or fever/illness is
 * present the step waits — fever itself raises glucose and the
 * dose need can fall when the fever ends, so stacking two
 * changes would risk a hypo.
 */
data class CoefficientWatch(
    val streak: Int,
    val fromCoefficient: Double,
    val toCoefficient: Double,
    val shortFa: String,
    val detailFa: String,
    val heldForFeverAndBasal: Boolean,
    val readingKeys: List<String>,
    val evidence: List<TitrationEvidence> = emptyList(),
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
    /* Doctor sheet ladder ends at 2.7 (test68). */
    val next = DOCTOR_COEFFICIENT_LADDER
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
        // C34-11: only an injected linked meal carries a usable
        // coefficient. A legacy reading with NO linked meal row is
        // excluded (null), never counted at the current coefficient;
        // a linked meal that was not injected is excluded too.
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
            nowMs - e.occurredAtMs <= 48L * 3600 * 1000 &&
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
        } ||
        /* Applied today even when the evidence days in the key are
           older (sync delay): the change day is what holds. */
        (rule.lastApplied != null &&
            rule.lastApplied.kind !in setOf(TitrationKind.COEFFICIENT_UP, TitrationKind.COEFFICIENT_DOWN) &&
            rule.lastApplied.atMs > 0 &&
            dayOf(rule.lastApplied.atMs) == today) ||
        /* A fasting low today already makes today's basal one
           step less (pending injection): coefficient must not
           stack on it. A non-fasting low does not change basal
           (C54-08), so it does not hold the coefficient either. */
        (basalToday == null &&
            fastingLowReadingsOnDay(
                entries, today, nowMs, rule.targetLow).isNotEmpty())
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
                "بالای ${faNum(rule.targetHigh)} ماند، برنامه طبق دستور " +
                "پزشک خودش از وعده بعد ضریب را از ${faNum(fixedCoefficient, 1)} " +
                "به ${faNum(next, 1)} می‌کند و خبر می‌دهد.$heldFa"
        held ->
            "${faNum(streak)} نوبت پشت سر هم بالا بوده، ولی فعلاً ضریب " +
                "عوض نمی‌شود.$heldFa"
        else ->
            "${faNum(streak)} نوبت پشت سر هم بالا بوده. برنامه طبق " +
                "دستور پزشک خودش ضریب را از ${faNum(fixedCoefficient, 1)} به " +
                "${faNum(next, 1)} می‌کند؛ از وعده بعد با ضریب تازه " +
                "حساب می‌شود و خبرش می‌آید."
    }
    val detailFa = "قند دو ساعت بعد غذا ${faNum(streak)} نوبت پشت سر هم " +
        "بالای ${faNum(rule.targetHigh)} بوده ($valuesFa). شمارش از تغییر " +
        "ضریب شروع شده و وعده‌های ضریب قبلی شمرده نشده‌اند؛ روزهای " +
        "تقویمی ملاک نیست، خود وعده‌ها ملاک‌اند. پلکان ضریب: " +
        DOCTOR_COEFFICIENT_LADDER.joinToString(" ← ") { faNum(it, 1) } +
        ". طبق دستور پزشک، وقتی قند دو ساعت بعد غذا سه نوبت پشت سر هم " +
        "بالای ${faNum(rule.targetHigh)} بماند، ضریب یک پله بیشتر می‌شود؛ " +
        "برنامه همین را خودش از وعده بعد اعمال می‌کند و همان موقع خبر " +
        "می‌دهد. تب و بیماری خودش قند را بالا می‌برد و وقتی تب قطع شود " +
        "نیاز به انسولین می‌تواند کم شود و خطر افت بالا برود؛ برای همین " +
        "وقتی تب/بیماری هست یا پایه همان روز عوض شده، این پله نگه داشته " +
        "می‌شود تا اثر دو تغییر با هم قاطی نشود." + heldFa
    return CoefficientWatch(
        streak = streak,
        fromCoefficient = fixedCoefficient,
        toCoefficient = next,
        shortFa = shortFa,
        detailFa = detailFa,
        heldForFeverAndBasal = held,
        readingKeys = streakReadings.map { it.key },
        evidence = streakReadings.map { r ->
            val mealFa = linkedMealOf(r)?.meal?.fa
            TitrationEvidence(
                atMs = r.occurredAtMs,
                glucose = r.glucose!!,
                labelFa = if (mealFa != null) {
                    "قند دو ساعت بعد $mealFa"
                } else "قند دو ساعت بعد غذا",
            )
        },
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

/** C54-08 doctor rule: FASTING glucose below 80 today -> today's
 *  basal one step less (and the permanent fasting step below).
 *  A 03:00 / bedtime / post-meal low alone does NOT reduce basal.
 *  Never double-applies: an applied basal-down key for today, or
 *  a basal already recorded today, stops it. */
data class EffectiveBasal(
    val units: Double,
    val reduced: Boolean,
    val lowGlucose: Double? = null,
    val lowAtMs: Long? = null,
)


/** All glucose readings on [day] by their own timestamps, nested
 * hypo readings included. Historical evidence reconstruction for
 * legacy same-day basal-down keys only — new reductions are
 * fasting-only (fastingLowReadingsOnDay). */
private fun lowReadingsOnDay(
    entries: List<LogEntry>, day: java.time.LocalDate, nowMs: Long,
): List<Pair<Long, Double>> = entries.flatMap { e ->
    if (!e.trusted || e.deletedAtMs != null) {
        emptyList()
    } else {
        /* The reading's own measurement time decides its day: a
           23:55 low stored on a 00:10 meal row belongs to the
           previous day, never to today's basal. */
        val measuredMs = e.glucoseMeasuredAtMs ?: e.occurredAtMs
        val own = if (e.glucose != null && e.glucose.isFinite() &&
            !e.isContextOnly && measuredMs <= nowMs &&
            dayOf(measuredMs) == day &&
            e.kind in setOf(
                EntryKind.GLUCOSE, EntryKind.MEAL, EntryKind.HYPO)
        ) listOf(measuredMs to e.glucose) else emptyList()
        own + e.readings.filter {
            it.glucose.isFinite() && dayOf(it.atMs) == day &&
                it.atMs <= nowMs
        }.map { it.atMs to it.glucose }
    }
}.sortedBy { it.first }

/** C54-08: fasting-labelled readings only, by measured day. */
private val FASTING_LABELS =
    setOf("ناشتا / قبل صبحانه", "ناشتا", "قبل صبحانه")

private fun fastingLowReadingsOnDay(
    entries: List<LogEntry>, day: java.time.LocalDate,
    nowMs: Long, targetLow: Double,
): List<Pair<Long, Double>> = entries.mapNotNull { e ->
    val measuredMs = e.glucoseMeasuredAtMs ?: e.occurredAtMs
    if (e.trusted && e.deletedAtMs == null &&
        e.kind == EntryKind.GLUCOSE &&
        e.label.trim() in FASTING_LABELS &&
        e.glucose != null && e.glucose.isFinite() &&
        e.glucose < targetLow && !e.glucoseContextOnly &&
        measuredMs <= nowMs && dayOf(measuredMs) == day
    ) measuredMs to e.glucose else null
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
    /* C54-08: fasting low today only. Night/bedtime/post-meal
       lows, nested hypo readings included, never reduce basal. */
    val lows = fastingLowReadingsOnDay(
        entries, today, nowMs, rule.targetLow)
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
    /* C54-08 basal-up guard: only a FASTING low today holds the
       basal-up step. A non-fasting low does not change basal, so
       it must not silently cancel the doctor's fasting-high rule
       either (it drives its own coefficient/hypo paths). */
    val fastingLowToday = fastingLowReadingsOnDay(
        entries, dayOf(nowMs), nowMs, rule.targetLow).isNotEmpty()
    if (effBasal.reduced) {
        /* Key carries the day only: if the basal value syncs in
           later, the same low must not notify a second time. */
        val key = "basal-down:low:${dayOf(nowMs)}"
        if (key !in rule.appliedKeys) out += TitrationProposal(
            TitrationKind.BASAL_DOWN, key, dose.basalUnits,
            effBasal.units,
            "قند ناشتای امروز ${faNum(effBasal.lowGlucose ?: 0.0)} و زیر ${faNum(rule.targetLow)} بوده است؛ طبق دستور پزشک انسولین پایه امروز ${faNum(rule.basalStepUnits)} واحد کمتر است: ${faNum(effBasal.units)} واحد به‌جای ${faNum(dose.basalUnits)} واحد. برنامه همین مقدار کمتر را نشان می‌دهد و ثبت می‌کند.",
            evidence = listOfNotNull(
                if (effBasal.lowAtMs != null &&
                    effBasal.lowGlucose != null
                ) TitrationEvidence(
                    effBasal.lowAtMs, effBasal.lowGlucose,
                    "قند ناشتای امروز",
                ) else null,
            ),
        )
    } else if (!fastingLowToday && fasting.size >= 2) {
        val prev = fasting[fasting.size - 2]
        val last = fasting.last()
        val lastDay = dayOf(last.occurredAtMs)
        val today = dayOf(nowMs)
        val basalDoneToday = entries.any {
            it.trusted && it.deletedAtMs == null &&
                it.kind == EntryKind.BASAL && it.status == "done" &&
                dayOf(it.occurredAtMs) == today
        }
        /* Evidence already consumed by an applied basal-up can
           never pair with a newer fasting to ratchet again; both
           readings must postdate that application. Stale pairs
           (last fasting before yesterday) and pairs superseded by
           today's already-injected basal do not auto-apply. */
        val evidenceFresh =
            (lastDay == today || lastDay == today.minusDays(1)) &&
            !(basalDoneToday && lastDay < today) &&
            (rule.lastApplied?.kind != TitrationKind.BASAL_UP ||
                prev.occurredAtMs > rule.lastApplied.atMs)
        if (evidenceFresh &&
            lastDay == dayOf(prev.occurredAtMs).plusDays(1) &&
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
                "قند ناشتا دو روز پشت سر هم بالای ${faNum(rule.targetHigh)} بوده (${faNum(prev.glucose)} و ${faNum(last.glucose)})؛ طبق دستور پزشک انسولین پایه ${faNum(rule.basalStepUnits)} واحد بیشتر می‌شود: از ${faNum(dose.basalUnits)} به ${faNum(dose.basalUnits + rule.basalStepUnits)} واحد. برنامه خودش اعمال می‌کند و خبر می‌دهد.",
                evidence = listOf(prev, last).map {
                    TitrationEvidence(
                        it.occurredAtMs, it.glucose!!, "قند ناشتا",
                    )
                },
                autoApply = true,
            )
        }
    }
    // Coefficient: two consecutive post-meal highs only warn
    // (coefficientWatch); the third is the deterministic rule the
    // app applies automatically via the server (test57).
    val watch = coefficientWatch(entries, dose, fixedCoefficient, rule, nowMs)
    /* Same-snapshot stacking: a basal-up being applied today holds
       the coefficient step until a later re-evaluation sees the
       applied change (lastApplied today then keeps holding it). */
    val basalUpPending = out.any { it.kind == TitrationKind.BASAL_UP }
    if (watch != null && watch.proposalReady && !basalUpPending) {
        val key = "coeff-up:" + watch.readingKeys.takeLast(3)
            .joinToString(":")
        if (key !in rule.appliedKeys) out += TitrationProposal(
            TitrationKind.COEFFICIENT_UP, key,
            watch.fromCoefficient, watch.toCoefficient,
            watch.detailFa, shortFa = watch.shortFa,
            evidence = watch.evidence.takeLast(3),
            autoApply = true,
        )
    }
    /* test68 doctor sheet, basal down: even ONE fasting day below
       targetLow steps basal down one unit (settings step, server
       re-validates). The same-day fasting-low reduction above
       stays as today's shown amount until the step lands; the applied
       key carries the fasting day so effectiveBasalToday does not
       subtract a second time after the settings value drops. */
    val fastingLow = latestFasting?.takeIf {
        it.glucose!! < rule.targetLow &&
            (dayOf(it.occurredAtMs) == dayOf(nowMs) ||
                dayOf(it.occurredAtMs) == dayOf(nowMs).minusDays(1)) &&
            dose.basalUnits > rule.basalStepUnits &&
            (rule.lastApplied?.kind != TitrationKind.BASAL_DOWN ||
                it.occurredAtMs > rule.lastApplied.atMs)
    }
    if (fastingLow != null) {
        val key = "basal-down:fasting:${dayOf(fastingLow.occurredAtMs)}:" +
            fastingLow.key
        if (key !in rule.appliedKeys) {
            /* The permanent fasting step replaces the same-day
               card: one reduction, never two. */
            out.removeAll { it.kind == TitrationKind.BASAL_DOWN }
            out += TitrationProposal(
            TitrationKind.BASAL_DOWN, key, dose.basalUnits,
            dose.basalUnits - rule.basalStepUnits,
            "قند ناشتا ${faNum(fastingLow.glucose!!)} و زیر " +
                "${faNum(rule.targetLow)} بوده است؛ طبق برگه آموزشی " +
                "پزشک حتی یک روز ناشتای زیر ${faNum(rule.targetLow)} " +
                "یعنی انسولین پایه ${faNum(rule.basalStepUnits)} واحد " +
                "کمتر: از ${faNum(dose.basalUnits)} به " +
                "${faNum(dose.basalUnits - rule.basalStepUnits)} واحد. " +
                "برنامه خودش اعمال می‌کند و خبر می‌دهد.",
            evidence = listOf(TitrationEvidence(
                fastingLow.occurredAtMs, fastingLow.glucose!!,
                "قند ناشتا",
            )),
            autoApply = true,
            )
        }
    }
    /* test68 doctor sheet, NovoRapid down: even ONE two-hour
       post-meal reading below targetLow steps the coefficient
       down one ladder step, applied automatically via the server
       from the next meal. Latest eligible reading only; a newer
       two-hour reading at/above targetLow ends it. */
    val coeffDown = coefficientDownProposal(
        entries, fixedCoefficient, rule, nowMs)
    if (coeffDown != null && coeffDown.key !in rule.appliedKeys &&
        out.none { it.kind == TitrationKind.COEFFICIENT_UP }
    ) out += coeffDown
    return out
}

/** test68: coefficient-down evidence, mirroring coefficientWatch
 *  attribution (injected main meal 90-150 min before, dosed with
 *  the current coefficient, one reading per meal). */
private fun coefficientDownProposal(
    entries: List<LogEntry>,
    fixedCoefficient: Double,
    rule: DoctorTitrationSettings,
    nowMs: Long,
): TitrationProposal? {
    val prevStep = DOCTOR_COEFFICIENT_LADDER
        .lastOrNull { it < fixedCoefficient - 1e-9 } ?: return null
    val meals = entries.filter {
        it.trusted && it.deletedAtMs == null &&
            it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
            it.meal in setOf(
                MealKey.BREAKFAST, MealKey.LUNCH, MealKey.DINNER)
    }
    fun linkedMealOf(reading: LogEntry): LogEntry? = meals
        .filter {
            it.occurredAtMs <= reading.occurredAtMs &&
                reading.occurredAtMs - it.occurredAtMs in
                90L * 60000..150L * 60000
        }.maxByOrNull { it.occurredAtMs }
    val rawPost = readings(entries, setOf("دو ساعت بعد غذا"))
        .filter { it.occurredAtMs <= nowMs }
    val latestRaw = rawPost.maxByOrNull { it.occurredAtMs }
        ?: return null
    if (latestRaw.glucose!! >= rule.targetLow) return null
    if (nowMs - latestRaw.occurredAtMs > 48L * 3600 * 1000) {
        return null
    }
    val meal = linkedMealOf(latestRaw) ?: return null
    if (meal.status != "injected" ||
        meal.coefficient == null ||
        kotlin.math.abs(meal.coefficient - fixedCoefficient) > 1e-9
    ) return null
    if (rule.lastApplied?.kind == TitrationKind.COEFFICIENT_DOWN &&
        latestRaw.occurredAtMs <= rule.lastApplied.atMs
    ) return null
    val mealFa = meal.meal?.fa ?: "غذا"
    return TitrationProposal(
        TitrationKind.COEFFICIENT_DOWN,
        "coeff-down:" + latestRaw.key,
        fixedCoefficient, prevStep,
        "قند دو ساعت بعد $mealFa ${faNum(latestRaw.glucose)} و زیر " +
            "${faNum(rule.targetLow)} بوده است؛ طبق برگه آموزشی پزشک " +
            "حتی یک وعده قند دو ساعت بعد غذا زیر " +
            "${faNum(rule.targetLow)} یعنی مقدار انسولین سریع یک " +
            "پله کمتر: از ${faNum(fixedCoefficient, 1)} به " +
            "${faNum(prevStep, 1)}. برنامه خودش از وعده بعد اعمال " +
            "می‌کند و خبر می‌دهد.",
        evidence = listOf(TitrationEvidence(
            latestRaw.occurredAtMs, latestRaw.glucose,
            "قند دو ساعت بعد $mealFa",
        )),
        autoApply = true,
    )
}

/* ---------- test57: explanation + notification copy ---------- */

/** Which insulin a change touches, in plain words. */
fun titrationInsulinFa(kind: TitrationKind): String = when (kind) {
    TitrationKind.BASAL_UP, TitrationKind.BASAL_DOWN ->
        "انسولین پایه (طولانی‌اثر)"
    TitrationKind.COEFFICIENT_UP, TitrationKind.COEFFICIENT_DOWN ->
        "انسولین سریع‌اثر برای غذا"
}

/** «از ۲۲ به ۲۳ واحد» / «مقدار انسولین سریع از ۲٫۰ به ۲٫۲».
 *  Plain words only — no «ضریب» on mother-facing surfaces. */
fun titrationFromToFa(
    kind: TitrationKind, fromValue: Double, toValue: Double,
): String = when (kind) {
    TitrationKind.COEFFICIENT_UP, TitrationKind.COEFFICIENT_DOWN ->
        "مقدار انسولین سریع از ${faNum(fromValue, 1)} به " +
            faNum(toValue, 1)
    TitrationKind.BASAL_UP, TitrationKind.BASAL_DOWN ->
        "از ${faNum(fromValue)} به ${faNum(toValue)} واحد"
}

/** One plain sentence: why this change happened. Generated from
 *  the rule itself so mother-facing text never carries technical
 *  wording from a server/proposal reason string. */
fun titrationSimpleReasonFa(
    kind: TitrationKind, rule: DoctorTitrationSettings,
): String = when (kind) {
    TitrationKind.BASAL_UP ->
        "قند ناشتا دو روز پشت سر هم بالای ${faNum(rule.targetHigh)} بوده است."
    TitrationKind.BASAL_DOWN ->
        "قند ناشتا پایین بوده است (زیر ${faNum(rule.targetLow)})."
    TitrationKind.COEFFICIENT_UP ->
        "قند دو ساعت بعد غذا سه نوبت پشت سر هم بالای " +
            "${faNum(rule.targetHigh)} مانده است."
    TitrationKind.COEFFICIENT_DOWN ->
        "قند دو ساعت بعد غذا زیر ${faNum(rule.targetLow)} بوده است."
}

/** The doctor's rule behind one kind, one plain sentence. */
fun titrationRuleFa(
    kind: TitrationKind, rule: DoctorTitrationSettings,
): String = when (kind) {
    TitrationKind.BASAL_UP ->
        "دستور پزشک: اگر قند ناشتا دو روز پشت سر هم بالای " +
            "${faNum(rule.targetHigh)} باشد، انسولین پایه " +
            "${faNum(rule.basalStepUnits)} واحد بیشتر می‌شود."
    TitrationKind.BASAL_DOWN ->
        "دستور پزشک: اگر قند ناشتا حتی یک روز زیر " +
            "${faNum(rule.targetLow)} باشد، انسولین پایه " +
            "${faNum(rule.basalStepUnits)} واحد کمتر می‌شود."
    TitrationKind.COEFFICIENT_UP ->
        "دستور پزشک: اگر قند دو ساعت بعد غذا سه نوبت پشت سر هم " +
            "بالای ${faNum(rule.targetHigh)} بماند، مقدار انسولین " +
            "سریع یک پله بیشتر می‌شود."
    TitrationKind.COEFFICIENT_DOWN ->
        "دستور پزشک: اگر قند دو ساعت بعد غذا حتی یک وعده زیر " +
            "${faNum(rule.targetLow)} باشد، مقدار انسولین سریع " +
            "یک پله کمتر می‌شود."
}

/** Structured explanation of one change for the explanation page:
 *  which insulin, from X to Y, since when, why, the exact
 *  readings with dates, and the doctor's rule. [appliedAtMs] is
 *  null while the change is still being applied / only in effect
 *  today; [statusFa] says that plainly either way. */
data class TitrationExplanation(
    val key: String,
    val kind: TitrationKind,
    val titleFa: String,
    val insulinFa: String,
    val fromToFa: String,
    val statusFa: String,
    val sinceFa: String,
    val reasonFa: String,
    val evidenceLinesFa: List<String>,
    val ruleFa: String,
)

fun titrationExplanation(
    key: String,
    kind: TitrationKind,
    fromValue: Double,
    toValue: Double,
    reasonFa: String,
    evidence: List<TitrationEvidence>,
    rule: DoctorTitrationSettings,
    appliedAtMs: Long? = null,
    nowMs: Long,
    statusOverrideFa: String? = null,
    sinceOverrideFa: String? = null,
    titleOverrideFa: String? = null,
    reasonOverrideFa: String? = null,
): TitrationExplanation {
    val titleFa = titleOverrideFa ?: when (kind) {
        TitrationKind.BASAL_UP -> "انسولین پایه بیشتر شد"
        TitrationKind.BASAL_DOWN -> "انسولین پایه امروز کمتر است"
        TitrationKind.COEFFICIENT_UP -> "انسولین سریع‌اثر بیشتر شد"
        TitrationKind.COEFFICIENT_DOWN -> "انسولین سریع‌اثر کمتر شد"
    }
    val statusFa = statusOverrideFa ?: when {
        kind == TitrationKind.BASAL_DOWN &&
            !key.startsWith("basal-down:fasting:") ->
            "این کاهش فقط برای امروز است و برنامه همین مقدار " +
                "کمتر را نشان می‌دهد و ثبت می‌کند."
        appliedAtMs != null ->
            "این تغییر اعمال شده و از آن زمان همین مقدار تازه " +
                "حساب می‌شود."
        else ->
            "برنامه دارد این تغییر را طبق دستور پزشک اعمال " +
                "می‌کند؛ به محض اعمال شدن خبرش می‌آید. لازم نیست " +
                "کسی تأیید کند."
    }
    val sinceFa = sinceOverrideFa ?: when {
        kind == TitrationKind.BASAL_DOWN &&
            !key.startsWith("basal-down:fasting:") ->
            "برای امروز (${formatJalaliFa(nowMs)})"
        appliedAtMs != null ->
            "از ${formatJalaliFa(appliedAtMs)} ساعت " +
                tehranTimeFa(appliedAtMs)
        kind == TitrationKind.COEFFICIENT_UP ||
            kind == TitrationKind.COEFFICIENT_DOWN ->
            "از وعده بعدی که بعد از اعمال شدن ثبت شود"
        else -> "از همین حالا، به محض اعمال شدن"
    }
    val evidenceLines = evidence.sortedBy { it.atMs }.map { e ->
        "${e.labelFa}: ${faNum(e.glucose)} — " +
            "${formatJalaliFa(e.atMs)} ساعت ${tehranTimeFa(e.atMs)}"
    }
    return TitrationExplanation(
        key = key,
        kind = kind,
        titleFa = titleFa,
        insulinFa = titrationInsulinFa(kind),
        fromToFa = titrationFromToFa(kind, fromValue, toValue),
        statusFa = statusFa,
        sinceFa = sinceFa,
        /* Plain generated reason; the raw proposal/server reason
           may carry technical wording and stays off this page. */
        reasonFa = reasonOverrideFa
            ?: titrationSimpleReasonFa(kind, rule),
        evidenceLinesFa = evidenceLines,
        ruleFa = titrationRuleFa(kind, rule),
    )
}

/** Rebuild the exact evidence behind an applied key from the log,
 *  so a change applied on the other phone still explains itself
 *  here with readings and dates. Keys encode the reading keys
 *  (coeff-up / basal-up) or the low day (basal-down). */
fun titrationEvidenceForKey(
    entries: List<LogEntry>,
    key: String,
    rule: DoctorTitrationSettings,
    nowMs: Long,
): List<TitrationEvidence> {
    val byKey = entries.filter {
        it.trusted && it.deletedAtMs == null && it.glucose != null
    }.associateBy { it.key }
    fun evidenceOf(entryKey: String, labelFa: String) =
        byKey[entryKey]?.let {
            TitrationEvidence(it.occurredAtMs, it.glucose!!, labelFa)
        }
    return when {
        key.startsWith("coeff-up:") ->
            key.removePrefix("coeff-up:").split(":")
                .mapNotNull { evidenceOf(it, "قند دو ساعت بعد غذا") }
        key.startsWith("coeff-down:") ->
            listOfNotNull(evidenceOf(
                key.removePrefix("coeff-down:"),
                "قند دو ساعت بعد غذا",
            ))
        key.startsWith("basal-down:fasting:") ->
            listOfNotNull(evidenceOf(
                key.split(":").drop(3).joinToString(":"),
                "قند ناشتا",
            ))
        key.startsWith("basal-up:") -> {
            val parts = key.removePrefix("basal-up:").split(":")
            /* New key: basal-up:<date>:<k1>:<k2>; legacy has no
               date segment. Reading keys never contain ':' in
               this app (uuid / server id), so the tail is safe. */
            val readingKeys = if (parts.size >= 3) {
                parts.drop(1)
            } else parts
            readingKeys.mapNotNull { evidenceOf(it, "قند ناشتا") }
        }
        key.startsWith("basal-down:") -> {
            val day = key.split(":").getOrNull(2)
                ?.let { runCatching { java.time.LocalDate.parse(it) }
                    .getOrNull() }
                ?: dayOf(nowMs)
            lowReadingsOnDay(entries, day, nowMs)
                .firstOrNull { it.second < rule.targetLow }
                ?.let {
                    listOf(TitrationEvidence(
                        it.first, it.second, "قند پایین آن روز",
                    ))
                } ?: emptyList()
        }
        else -> emptyList()
    }
}

/** One-time notification copy for an applied/in-effect change:
 *  title + body with X→Y and the reason, ending with where the
 *  full explanation lives (tapping the notification). */
fun titrationNotificationFa(
    kind: TitrationKind,
    fromValue: Double,
    toValue: Double,
    reasonFa: String,
    key: String = "",
): Pair<String, String> {
    val tapFa = "برای دیدن قندها و توضیح کامل روی این خبر بزن."
    val reason = reasonFa.trim()
    return when (kind) {
        TitrationKind.BASAL_UP ->
            "انسولین پایه (طولانی‌اثر) بیشتر شد" to
                "طبق دستور پزشک ${titrationFromToFa(kind, fromValue, toValue)} " +
                "شد و از الان همین مقدار حساب می‌شود. دلیل: $reason $tapFa"
        TitrationKind.COEFFICIENT_UP ->
            "انسولین سریع‌اثر بیشتر شد" to
                "طبق دستور پزشک ${titrationFromToFa(kind, fromValue, toValue)} " +
                "شد؛ از وعده بعد انسولین غذا با مقدار تازه حساب " +
                "می‌شود. دلیل: $reason $tapFa"
        TitrationKind.COEFFICIENT_DOWN ->
            "انسولین سریع‌اثر کمتر شد" to
                "طبق دستور پزشک ${titrationFromToFa(kind, fromValue, toValue)} " +
                "شد؛ از وعده بعد انسولین غذا با مقدار تازه حساب " +
                "می‌شود. دلیل: $reason $tapFa"
        TitrationKind.BASAL_DOWN -> if (
            key.startsWith("basal-down:fasting:")
        ) {
            /* Permanent doctor step, not a today-only amount. */
            "انسولین پایه کمتر شد" to
                "طبق دستور پزشک ${titrationFromToFa(kind, fromValue, toValue)} " +
                "شد و از الان همین مقدار حساب می‌شود. دلیل: $reason $tapFa"
        } else {
            "انسولین پایه کمتر شد" to
                "امروز به‌جای ${faNum(fromValue)} واحد، " +
                "${faNum(toValue)} واحد بزن؛ طبق دستور " +
                "پزشک. دلیل: $reason $tapFa"
        }
    }
}
