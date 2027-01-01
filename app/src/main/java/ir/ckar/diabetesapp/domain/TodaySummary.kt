package ir.ckar.diabetesapp.domain

data class TodaySummary(
    val glucoseLinesFa: List<String>,
    val foodLinesFa: List<String>,
    val injectionLinesFa: List<String>,
    val injectionWarningFa: String?,
)

fun todaySummary(
    entries: List<LogEntry>, nowMs: Long,
    insulinDurationHours: Double = 4.0,
    simpleForMother: Boolean = false,
): TodaySummary {
    val today = tehranDayKey(nowMs)
    val rows = entries.filter {
        it.trusted && it.deletedAtMs == null &&
            tehranDayKey(it.occurredAtMs) == today
    }.sortedBy { it.occurredAtMs }
    /* test43: every real reading measured today shows at its own
       measured time, including a pre-meal reading stored inside a
       meal row with a glucose age (isContextOnly). Excluding those
       hid real readings while only standalone glucose rows
       and age-0 meal rows showed. A reused reading measured
       yesterday belongs to yesterday, not to today's list; a
       context reading with no known measured time makes no line.
       One fingerstick, one line: the same value within 20 minutes
       on a glucose row and a meal/correction row is one reading;
       the glucose row's own label wins. */
    data class Reading(
        val entry: LogEntry, val measuredAtMs: Long,
        val value: Double, val labelFa: String,
    )
    val candidates = mutableListOf<Reading>()
    for (e in entries.filter {
        it.trusted && it.deletedAtMs == null && !it.unconfirmedDraft &&
            (it.kind == EntryKind.GLUCOSE || it.kind == EntryKind.MEAL)
    }) {
        val value = e.glucose?.takeIf { it.isFinite() && it > 0 }
            ?: continue
        val measuredAtMs = e.glucoseMeasuredAtMs ?: (
            if (e.isContextOnly) {
                e.glucoseAgeMinutes?.takeIf { it.isFinite() && it >= 0 }
                    ?.let { e.occurredAtMs - (it * 60000).toLong() }
            } else e.occurredAtMs
            ) ?: continue
        /* Day filter by measured time first: a reading measured
           today shows even if a same-value reading yesterday is
           within the dedupe window; a meal carrying yesterday's
           reading is excluded by its measured day. */
        if (tehranDayKey(measuredAtMs) != today) continue
        candidates += Reading(e, measuredAtMs, value, e.label)
    }
    /* test48: hypo-event readings (64 at 03:00, 89 retest) are
       real readings at their own times even when the event row
       carries no top-level glucose. */
    for (e in entries.filter {
        it.trusted && it.deletedAtMs == null && !it.unconfirmedDraft
    }) {
        for (r in e.readings) {
            if (!r.glucose.isFinite() || r.glucose <= 0) continue
            if (tehranDayKey(r.atMs) != today) continue
            candidates += Reading(
                e, r.atMs, r.glucose,
                e.label.ifBlank { "افت قند" },
            )
        }
    }
    /* Dedupe in measured-time order: a meal row saved late can
       carry an earlier reading than a standalone row saved
       before it, and occurred order would merge the wrong pair. */
    val readings = mutableListOf<Reading>()
    for (cand in candidates.sortedBy { it.measuredAtMs }) {
        val e = cand.entry
        /* test48: dedupe ONLY the same fingerstick reused (same
           value at the same measured minute on a meal row and a
           glucose row). Two independent 140 tests 15 min apart are
           two lines, not one. */
        /* Same fingerstick reused: a meal row carrying an earlier
           reading (explicit measured time / age) matches the
           standalone row of the same value near that measured
           time. Two standalone tests never merge. */
        fun carried(x: Reading) = x.entry.kind == EntryKind.MEAL &&
            (x.entry.glucoseMeasuredAtMs != null ||
                (x.entry.glucoseAgeMinutes ?: 0.0) > 0 ||
                x.entry.isPostMealCorrection)
        val dupIdx = readings.indexOfFirst { prev ->
            prev.value == cand.value &&
                prev.entry.key != e.key &&
                (carried(prev) || carried(cand)) &&
                kotlin.math.abs(cand.measuredAtMs - prev.measuredAtMs) <=
                45 * 60000
        }
        if (dupIdx < 0) readings += cand
        else if (readings[dupIdx].entry.kind == EntryKind.MEAL &&
            e.kind == EntryKind.GLUCOSE
        ) readings[dupIdx] = cand
    }
    val glucose = readings.sortedBy { it.measuredAtMs }.map {
        "ساعت ${tehranTimeFa(it.measuredAtMs)} — قند " +
            faNum(it.value) +
            if (it.labelFa.isNotBlank()) " (${it.labelFa})" else ""
    }
    val foods = rows.filter {
        it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
            !it.unconfirmedDraft &&
            it.status in listOf("injected", "no_insulin", "not_injected")
    }.map { e ->
        val names = e.items.joinToString("، ") { it.name }
            .ifBlank { e.meal?.fa ?: "خوراکی" }
        "ساعت ${tehranTimeFa(e.occurredAtMs)} — ${e.meal?.fa ?: "غذا"}: $names" +
            (e.foodUnits?.let { " (${faNum(it, 1)} واحد غذا)" } ?: "")
    }
    /* test74 (C73-10): an injected dose whose sync queue failed
       was still really injected; it shows in today's injections. */
    val rapid = entries.filter {
        it.safetyRecord && it.deletedAtMs == null &&
            tehranDayKey(it.occurredAtMs) == today &&
            it.kind == EntryKind.MEAL && it.status == "injected" &&
            ((it.actualUnits ?: it.finalUnits ?: 0.0) > 0)
    }.sortedBy { it.occurredAtMs }
    val injections = (rapid.map {
        it.occurredAtMs to "ساعت ${tehranTimeFa(it.occurredAtMs)} — انسولین سریع " +
            "${faNum(it.actualUnits ?: it.finalUnits ?: 0.0)} واحد" +
            if (it.isPostMealCorrection) " (اصلاحی)" else ""
    } + rows.filter { it.kind == EntryKind.BASAL && it.status == "done" }
        .map {
            it.occurredAtMs to "ساعت ${tehranTimeFa(it.occurredAtMs)} — لانتوس " +
                "${faNum(it.basalUnits ?: 0.0)} واحد"
        }).sortedBy { it.first }.map { it.second }
    /* Rolling window, not calendar day: 23:30 + 00:30 is still two
       rapids an hour apart. The doctor-ordered two-hour correction
       (90-150 min after its meal) is exempt; other close pairs warn. */
    val rolling = entries.distinctBy { it.key }.filter {
        it.safetyRecord && it.deletedAtMs == null &&
            it.kind == EntryKind.MEAL && it.status == "injected" &&
            ((it.actualUnits ?: it.finalUnits ?: 0.0) > 0) &&
            it.occurredAtMs <= nowMs + 5 * 60000 &&
            it.occurredAtMs >= nowMs - 24 * 3600000
    }.sortedBy { it.occurredAtMs }
    /* test28/test38 warning lifecycle — the spacing card lives
       ONLY while the overlap still matters for the next dose:
       latest pair closer than 120 min, second injection at most
       120 min ago, and the FIRST dose still meaningfully active
       (>= 0.5u quadratic). It ends when that effect fades, when
       2 h pass after the second injection (the next decision
       point, whose own logic accounts for overlap), or when a
       correction decision / two-hour check after the pair
       supersedes it. Witnessed stale at 15:34 for an 11:47 +
       13:16 pair whose first dose had ~0.02u left. */
    var warning: String? = null
    if (rolling.size >= 2) {
        val prev = rolling[rolling.size - 2]
        val cur = rolling.last()
        val gapMs = cur.occurredAtMs - prev.occurredAtMs
        val gap = gapMs / 60000
        /* test48: exemption only for the correction OF THIS meal
           (linked by id) in its 90-150 window. A correction for
           lunch must not silence the warning about an unrelated
           12:20 injection. */
        val orderedCorrection =
            cur.dosePurpose ==
                LogEntry.POST_MEAL_CORRECTION_PURPOSE &&
            !prev.isPostMealCorrection && gap in 90..150 &&
            prev.meal != null && prev.meal != MealKey.SNACK &&
            (cur.correctionForEntryKey == prev.key ||
                (cur.correctionForEntryKey == null &&
                    cur.meal == prev.meal))
        val prevActive = quadraticActiveInsulin(
            prev.actualUnits ?: prev.finalUnits ?: 0.0,
            (nowMs - prev.occurredAtMs) / 60000.0,
            insulinDurationHours,
        )
        /* Review round 2: judge the pair's summed active insulin,
           not only the first dose — a small first dose must not end
           the card while the second is still strongly active. */
        val curActive = quadraticActiveInsulin(
            cur.actualUnits ?: cur.finalUnits ?: 0.0,
            (nowMs - cur.occurredAtMs) / 60000.0,
            insulinDurationHours,
        )
        /* Sol audit: card number = ALL still-active rapids, not
           only the last pair (3 injections understated the total). */
        val pairActive = rolling.sumOf { e ->
            quadraticActiveInsulin(
                e.actualUnits ?: e.finalUnits ?: 0.0,
                (nowMs - e.occurredAtMs) / 60000.0,
                insulinDurationHours,
            )
        }
        val superseded = entries.any { e ->
            e.trusted && e.deletedAtMs == null && e.key != cur.key &&
                e.occurredAtMs > cur.occurredAtMs &&
                e.occurredAtMs <= nowMs + 5 * 60000L &&
                ((e.kind == EntryKind.MEAL &&
                    (e.isPostMealCorrection ||
                        e.dosePurpose ==
                        LogEntry.STANDALONE_CORRECTION_PURPOSE) &&
                    /* test52 review: a not-injected correction
                       delivered no insulin and must not hide the
                       pair's still-active total. */
                    e.status in listOf(
                        "pending", "injected",
                    )) ||
                    (e.kind == EntryKind.GLUCOSE &&
                        e.label == "دو ساعت بعد غذا"))
        }
        /* Exact boundary: warn at 120:00 (quarter effect left),
           not at 120:59 — millisecond precision, no truncation. */
        if (gapMs in 0..120 * 60000L && !orderedCorrection &&
            nowMs - cur.occurredAtMs in 0..120 * 60000L &&
            pairActive >= 0.5 && !superseded
        ) {
            /* Two close doses: showing only the first dose's
               remainder understates active insulin while the
               second is still strongly active. Show the pair
               total with its breakdown so the card
               never understates active insulin. */
            warning = if (simpleForMother) {
                "دو انسولین نزدیک هم زده شده‌اند و هنوز اثرشان هست. " +
                    "برای غذای بعدی، اول با برنامه حساب کن. " +
                    "خودت انسولین اضافه نزن."
            } else {
                "انسولین‌های سریع با فاصله ${faNum(gap.toDouble())} دقیقه زده شده‌اند " +
                    "(ساعت ${tehranTimeFa(prev.occurredAtMs)} و " +
                    "${tehranTimeFa(cur.occurredAtMs)}). مجموع اثرشان هنوز " +
                    "حدود ${faNum(pairActive, 1)} واحد است؛ " +
                    "برای تزریق بعدی اول با برنامه حساب کن. " +
                    "این کارت وقتی اثرش کم شود خودش پاک می‌شود."
            }
        }
    }
    /* A pending correction already has its own «هنوز تزریق نشده»
       card; repeating it here as the spacing card is the duplicate
       witnessed on the dose page. Plain pending meals keep it. */
    /* test44: the local pre-confirm draft is not a diary record
       and must not warn on its own result screen; a real pending
       row (not a draft) still warns. Merged/closed corrections
       are not pending and correction purposes stay excluded. */
    /* test55: a plain pending already logged injected on the
       server / another phone is closed — this warning must die
       with its card and notification, not outlive them. */
    if (warning == null && rows.any {
            it.kind == EntryKind.MEAL && it.status == "pending" &&
                !it.unconfirmedDraft &&
                !it.isPostMealCorrection &&
                it.dosePurpose != LogEntry.STANDALONE_CORRECTION_PURPOSE &&
                it.pendingClosedBy(entries) == null
        }
    ) warning = "انسولین زده شده یا نه؟ اول همین را مشخص کن؛ یک انسولین هنوز تأیید نشده است."
    return TodaySummary(glucose, foods, injections, warning)
}

/**
 * test38 duplicate-dose warning lifecycle for a pending dose.
 * A doctor-ordered two-hour post-meal correction is EXPECTED
 * 90-150 min after its meal, inside the duplicate window: the
 * meal dose (and any earlier overlapping dose the correction
 * already accounted for) must not raise a duplicate alarm or
 * demand a reason. Only another rapid AFTER that meal, inside
 * the window, warns. Other pending doses keep the plain
 * duplicate-window rule.
 */
fun pendingDuplicateWarning(
    pending: LogEntry, entries: List<LogEntry>, duplicateHours: Double,
): Boolean {
    val pendingUnits = pending.actualUnits ?: pending.finalUnits ?: 0.0
    if (pending.kind != EntryKind.MEAL || pendingUnits <= 0) return false
    val windowMs = (duplicateHours * 3600000).toLong()
    if (windowMs <= 0) return false
    /* test48: the exemption is earned only by a correction linked
       by id to a MAIN meal, 90-150 min after that meal. A
       correction 30 min after lunch, or one whose meal link does
       not resolve, warns like any other close rapid. */
    /* test49: exemption only for the linked main meal itself,
       still present and injected — a deleted meal row must not
       exempt an unrelated rapid. */
    val linkedMeal = if (pending.isPostMealCorrection) {
        entries.firstOrNull {
            it.key == pending.correctionForEntryKey &&
                it.kind == EntryKind.MEAL && it.meal != MealKey.SNACK &&
                !it.isPostMealCorrection && it.deletedAtMs == null &&
                it.safetyRecord && it.status == "injected"
        }
    } else null
    val mealAtMs = linkedMeal?.occurredAtMs?.takeIf {
        (pending.occurredAtMs - it) / 60000 in 90..150
    }
    return entries.any { e ->
        /* test71: a queueFailed injected row really happened
           (test49 safetyRecord); excluding it via trusted let the
           lunch confirm through with no reason and the server
           parked it as unsaved. */
        e.safetyRecord && e.deletedAtMs == null && e.key != pending.key &&
            e.kind == EntryKind.MEAL && e.status == "injected" &&
            ((e.actualUnits ?: e.finalUnits ?: 0.0) > 0) &&
            /* test42: the server window is absolute — a rapid
               stamped after this pending dose (manual time moved
               it earlier, or another phone logged later) also
               refuses without a reason. */
            kotlin.math.abs(pending.occurredAtMs - e.occurredAtMs) <
                windowMs &&
            (mealAtMs == null || e.key != linkedMeal?.key) &&
            /* test71: a planned pending MAIN meal (lunch recorded
               before injection) 90+ min after a DIFFERENT meal is
               the routine next meal, not a duplicate dose; the
               server accepts its confirm at the proposed dose
               without a typed reason. Same-meal, snack, correction
               and after-stamped rapids still warn. */
            !(pending.status == "pending" && !pending.unconfirmedDraft &&
                !pending.isPostMealCorrection &&
                pending.meal != null && pending.meal != MealKey.SNACK &&
                e.meal != null && e.meal != pending.meal &&
                pending.occurredAtMs - e.occurredAtMs >= 90L * 60000L)
    }
}
