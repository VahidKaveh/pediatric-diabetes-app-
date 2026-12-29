package ir.ckar.diabetesapp.domain

import kotlin.math.abs

/* Home «قدم بعدی» decision + bedtime-check decision (port of 1.8.21
 * next-step.ts / bedtime-check.ts).
 *
 * One clear next stage only, derived from what is already logged —
 * never from the clock alone. A meal registered today is done; its
 * start card never shows again that day. Due-now items are all shown;
 * a future stage is never stacked under them. Hypo / pending-insulin
 * confirmation are rendered by their own urgent cards; the caller
 * hides this card then. All times are Tehran wall time. */

data class NextStepInput(
    val nowMs: Long,
    val entries: List<LogEntry>,
    val basalTime: String,
    val bedtimeTime: String,
    val twoHourMinutes: Int,
    val nightCheckEnabled: Boolean,
    val nightCheckTime: String = DoctorDefaults.NIGHT_CHECK_TIME,
    val remindBasal: Boolean = true,
    val remindTwoHour: Boolean = true,
    val remindBedtime: Boolean = true,
    val remindNight: Boolean = true,
    val remindBeforeMeal: Boolean = true,
    /* Earliest future alarm, already excluding a done basal. */
    val nextAlarm: TimedAlarm? = null,
    /* Full upcoming list (preferred): merged-away alarms are skipped
       here too, so a stale caller list can never resurrect the
       duplicate post-meal wake-up after a bedtime reading. */
    val nextAlarms: List<TimedAlarm> = emptyList(),
    val hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    val hypoRetestEnabled: Boolean = true,
    val ketoneThreshold: Double = DoctorDefaults.KETONE_THRESHOLD,
    /* Same sleep boundary inputs as checkAlarms (X8). */
    val fastingTime: String = DoctorDefaults.FASTING_WINDOW_START,
    val fastingEnabled: Boolean = true,
    val nightAlarmEnabled: Boolean = true,
    /* Manager/learned routine meal times (Tehran). Meal-start cards
       anchor to these, never to a hardcoded wide window: a fixed
       18:30 dinner window showed «وقت شام است» at 18:55 while the
       family routine dinner is 20:00 and food was just eaten. */
    val lunchTime: String = "12:45",
    val snackTime: String = "16:30",
    val dinnerTime: String = "20:00",
    /* Per-slot reminder switches (test40): a reminder the manager
       turned off must not keep nagging as a home card either. */
    val remindBreakfast: Boolean = true,
    val remindLunch: Boolean = true,
    val remindSnack: Boolean = true,
    val remindDinner: Boolean = true,
)

enum class DueKind { BASAL, NIGHT, TWO_HOUR, BEDTIME, CHECK }

data class NextStepDecision(
    val due: List<DueKind>,
    val mealStart: MealKey?,
    val futureTitleFa: String?,
    val futureAtMs: Long?,
    val futureTomorrow: Boolean,
    /* Plain title when due contains CHECK (an overdue safety
       recheck: hypo/ketone/sick/high/late-fat), else null. */
    val dueTitleFa: String? = null,
)

/* A meal-start card may show from 30 min before its routine time
 * until 2 h after it, and only while no newer food cycle is open:
 * after any food the next step is that food's two-hour check, not
 * the next meal (evening food 18:54 must not raise a dinner card
 * at 18:55 or at the 20:00 routine while its check is pending). */
private const val MEAL_CARD_EARLY_MINUTES = 30
private const val MEAL_CARD_LATE_MINUTES = 120

/** Future-step wording for the home card and widget.
 *  Alarm titles are written for the due moment («وقت تست … است»);
 *  shown hours early with a future clock time they contradict
 *  themselves and confuse the family. Before the due time the card
 *  names the step plainly («قند دو ساعت بعد میان‌وعده، ساعت ۲۰:۵۴»);
 *  the due-now card says «الان قند را بگیر». */
fun futureStepTitleFa(alarmTitleFa: String): String {
    fun one(part: String): String {
        var t = part.trim().removeSuffix(".").substringBefore("؛")
        t = t.replace("روز بیماری: وقت ", "روز بیماری: ")
        t = t.removePrefix("وقت تست قند ")
        t = t.removePrefix("وقت ")
        t = t.removeSuffix(" است (طبق برنامه پزشک)")
        t = t.removeSuffix(" است")
        t = t.substringBefore(" و خطر کتون")
        if (t.startsWith("بازه قند ناشتا")) return "قند ناشتا"
        if (t == "قبل خواب قند را بگیر") return "قند قبل خواب"
        return if (t.startsWith("قبل ") || t.startsWith("دو ساعت بعد") ||
            t == "شب") "قند $t" else t
    }
    return alarmTitleFa.split(" + ").joinToString(" + ") { one(it) }
}

fun decideNextStep(input: NextStepInput): NextStepDecision {
    val nowMs = input.nowMs
    /* A deleted row is gone: it must not clear basal/bedtime/night,
       create a two-hour due, or block today's meal-start card. */
    val entries = input.entries.filter { it.deletedAtMs == null }
    val nowMin = tehranMinutesOfDay(nowMs)
    val today = tehranDayKey(nowMs)
    fun minutesOf(e: LogEntry) = tehranMinutesOfDay(e.occurredAtMs)
    fun dayOf(e: LogEntry) = tehranDayKey(e.occurredAtMs)
    val basalMin = timeToMinutes(input.basalTime) ?: 0

    /* Only a DONE basal clears the due card. */
    val basalToday = entries.any {
        it.kind == EntryKind.BASAL && it.trusted && it.status == "done" &&
            dayOf(it) == today && minutesOf(it) >= basalMin - 240
    }
    val basalDue = input.remindBasal && !basalToday && nowMin >= basalMin

    /* Bedtime merge (test9): a recorded bedtime glucose covers the
       post-meal two-hour check of a meal eaten before it when that
       check falls in the sleep window; the next step is then the
       night check. See Alarms.kt for the full rule and exemptions. */
    val bedtimeMin = timeToMinutes(input.bedtimeTime) ?: 22 * 60
    val bedtimeAnchor = bedtimeAnchorEntry(entries, nowMs, bedtimeMin)
    val bedtimeBlocked = bedtimeAnchor != null &&
        bedtimeMergeBlocked(bedtimeAnchor, entries)
    val nightBoundaryMs = if (bedtimeAnchor != null &&
        input.nightCheckEnabled && input.nightAlarmEnabled
    ) {
        nextSlotAfterMs(
            bedtimeAnchor.occurredAtMs,
            timeToMinutes(input.nightCheckTime) ?: 3 * 60,
        )
    } else null
    /* Identical boundary to checkAlarms: the earlier of the night
       check and the morning fasting slot (anchor + 8 h when fasting
       is disabled). Without an anchor nothing merges. */
    val sleepBoundaryMs = if (bedtimeAnchor == null) Long.MAX_VALUE
    else minOf(
        nightBoundaryMs ?: Long.MAX_VALUE,
        if (input.fastingEnabled) nextSlotAfterMs(
            bedtimeAnchor.occurredAtMs,
            timeToMinutes(input.fastingTime) ?: 9 * 60,
        ) else bedtimeAnchor.occurredAtMs + 8 * 3600000,
    )

    /* test40: same night-snack fold as checkAlarms, so the card,
       the alarm and the notification can never disagree. */
    fun snackMerged(e: LogEntry, dueMs: Long): Boolean =
        nightSnackTwoHourMerged(
            e, dueMs, entries, nowMs, bedtimeMin,
            input.nightCheckEnabled && input.nightAlarmEnabled,
            timeToMinutes(input.nightCheckTime) ?: 3 * 60,
            timeToMinutes(input.fastingTime) ?: 9 * 60,
            input.hypoThreshold, input.ketoneThreshold,
        )

    val readings = entries
        .filter {
            (it.kind == EntryKind.GLUCOSE || it.kind == EntryKind.MEAL) &&
                it.trusted && !it.isContextOnly &&
                it.glucose != null && it.glucose.isFinite()
        }
        .map { it.occurredAtMs to it.key } +
        entries.filter { it.trusted }.flatMap { e ->
            e.readings.filter { it.glucose.isFinite() }.map { r ->
                r.atMs to e.key
            }
        }
    /* Only the LATEST checkable meal drives the two-hour card.
       An older meal whose check was never synced/recorded must not
       resurrect hours later after a newer meal/snack started a new
       cycle (stale-card defect: lunch card shown after a snack). */
    val latestCheckableMealMs = entries.filter { e ->
        e.kind == EntryKind.MEAL && e.trusted &&
            !e.isPostMealCorrection &&
            e.status in listOf("injected", "no_insulin", "not_injected") &&
            (e.status == "injected" || (e.foodUnits ?: 0.0) > 0) &&
            e.occurredAtMs <= nowMs + 5 * 60000
    }.maxOfOrNull { it.occurredAtMs }
    val latestMainMealMs = entries.filter { e ->
        e.kind == EntryKind.MEAL && e.trusted &&
            !e.isPostMealCorrection && e.meal != MealKey.SNACK &&
            e.status in listOf("injected", "no_insulin", "not_injected") &&
            (e.status == "injected" || (e.foodUnits ?: 0.0) > 0) &&
            e.occurredAtMs <= nowMs + 5 * 60000
    }.maxOfOrNull { it.occurredAtMs }
    val twoHourDueMs = if (!input.remindTwoHour) null else
        entries.mapNotNull { e ->
        if (e.kind != EntryKind.MEAL || !e.trusted ||
            e.deletedAtMs != null ||
            e.isPostMealCorrection) return@mapNotNull null
        if (e.status !in listOf("injected", "no_insulin",
                "not_injected")) return@mapNotNull null
        if (e.status != "injected" && !((e.foodUnits ?: 0.0) > 0)) {
            return@mapNotNull null
        }
        if (e.occurredAtMs != latestCheckableMealMs && (e.occurredAtMs != latestMainMealMs || latestMainMealMs == null || latestCheckableMealMs == null || latestMainMealMs + input.twoHourMinutes * 60000L <= latestCheckableMealMs)) return@mapNotNull null
        val dueMs = e.occurredAtMs + input.twoHourMinutes * 60000L
        /* Covered by the bedtime reading: never due again tonight. */
        if (twoHourMergedIntoBedtime(
                bedtimeAnchor, bedtimeBlocked,
                e.occurredAtMs, dueMs, sleepBoundaryMs,
                input.hypoThreshold, input.hypoRetestEnabled,
            )
        ) return@mapNotNull null
        if (snackMerged(e, dueMs)) return@mapNotNull null
        /* Never early: «وقت تست» only at/after the real due time
           (meal time + twoHourMinutes). An early card trains the
           family to test at the wrong time. */
        if (nowMs < dueMs) return@mapNotNull null
        if (nowMs > dueMs + 240 * 60000) return@mapNotNull null
        /* A future-stamped reading cannot cover the check. */
        if (readings.none { (ms, key) ->
                key != e.key &&
                    ms >= dueMs - 15 * 60000 && ms <= nowMs + 5 * 60000
            }
        ) dueMs else null
    }.minOrNull()
    val twoHourDue = twoHourDueMs != null

    val bedtimeDone = entries.any {
        it.kind == EntryKind.GLUCOSE && it.trusted && !it.isContextOnly &&
            dayOf(it) == today &&
            it.occurredAtMs <= nowMs + 5 * 60000 &&
            ((it.label == "قبل خواب" && minutesOf(it) >= bedtimeMin - 120) ||
                (it.label.isEmpty() && minutesOf(it) >= bedtimeMin - 30))
    } || (bedtimeAnchor?.label == "قبل خواب" &&
        nowMs - bedtimeAnchor.occurredAtMs <= 12 * 3600000) ||
        /* test39: fresh reading with any label shortly before the
           slot (245 at 22:47, slot 23:30) already covers bedtime. */
        bedtimeSlotSatisfiedByFreshReading(
            entries, tehranSlotMs(nowMs, bedtimeMin), nowMs,
        )
    val bedtimeDue = input.remindBedtime && nowMin >= bedtimeMin &&
        !bedtimeDone

    val nightMin = timeToMinutes(input.nightCheckTime) ?: 3 * 60
    val nightDone = entries.any {
        it.kind == EntryKind.GLUCOSE && it.trusted && !it.isContextOnly &&
            dayOf(it) == today &&
            it.occurredAtMs <= nowMs + 5 * 60000 &&
            (it.label == "۳ بامداد" || it.label == "چک شب" ||
                abs(minutesOf(it) - nightMin) <= 90)
    }
    val nightDue = input.nightCheckEnabled && input.remindNight &&
        nowMin >= nightMin && nowMin < nightMin + 180 && !nightDone

    /* test40: an overdue safety recheck (hypo/ketone/sick/high/
       late-fat) is a due step, not invisible behind tomorrow's
       fasting card. The caller's full alarm list carries it with
       its original due time; daily slots and the pending-insulin
       confirmation have their own cards and are excluded. */
    val overdueCheck = input.nextAlarms
        .filter { it.atMs <= nowMs }
        .sortedBy { it.atMs }
        .firstOrNull { alarm ->
            alarm.id.split("+").any { id ->
                id.startsWith("hypoRetest:") ||
                    id.startsWith("ketoneRecheck:") ||
                    id.startsWith("sickRecheck:") ||
                    id.startsWith("highRecheck:") ||
                    id.startsWith("lateFatProtein:")
            }
        }
    /* Priority (test40): the doctor's night check and the
       official two-hour correction check come before a basal
       card that may have been due since 11:00 — an unlogged
       basal must never hide the evening checks. Urgent safety
       rechecks (hypo/ketone) come first of all. */
    val due = mutableListOf<DueKind>()
    if (overdueCheck?.urgent == true) due += DueKind.CHECK
    /* Night / two-hour / safety recheck order by their real due
       time, so an overdue official correction check is never
       hidden behind a just-due night card (or vice versa). */
    val timedDue = mutableListOf<Pair<DueKind, Long>>()
    if (nightDue) {
        timedDue += DueKind.NIGHT to tehranSlotMs(nowMs, nightMin)
    }
    if (twoHourDueMs != null) {
        timedDue += DueKind.TWO_HOUR to twoHourDueMs
    }
    if (overdueCheck != null && !overdueCheck.urgent) {
        timedDue += DueKind.CHECK to overdueCheck.atMs
    }
    due += timedDue.sortedBy { it.second }.map { it.first }
    if (bedtimeDue) due += DueKind.BEDTIME
    if (basalDue) due += DueKind.BASAL
    if (due.isNotEmpty()) {
        return NextStepDecision(
            due, null, null, null, false,
            dueTitleFa = overdueCheck?.let {
                futureStepTitleFa(it.titleFa)
            },
        )
    }

    var mealStart: MealKey? = null
    /* After tonight's bedtime reading there is no meal-start card:
       the next step is the night check (food eaten after bedtime is
       logged manually and drives its own two-hour check). */
    val sleptTonight = bedtimeAnchor != null &&
        nowMs - bedtimeAnchor.occurredAtMs in 0..6 * 3600000
    /* Open food cycle: latest checkable meal whose two-hour check
       is still pending (not yet due, or due but uncovered — the due
       case already returned above). While it is open the next step
       is that check, never the next meal card. */
    val latestCheckableMeal = entries.firstOrNull {
        it.occurredAtMs == latestCheckableMealMs &&
            it.kind == EntryKind.MEAL && it.trusted &&
            !it.isPostMealCorrection
    }
    val openFoodCycle = latestCheckableMealMs != null &&
        !(latestCheckableMeal != null && snackMerged(
            latestCheckableMeal,
            latestCheckableMealMs + input.twoHourMinutes * 60000L,
        )) &&
        nowMs < latestCheckableMealMs + input.twoHourMinutes * 60000L &&
        readings.none { (ms, key) ->
            ms >= latestCheckableMealMs +
                input.twoHourMinutes * 60000L - 15 * 60000 &&
                ms <= nowMs + 5 * 60000
        }
    if (input.remindBeforeMeal && !sleptTonight && !openFoodCycle) {
        val routine = listOf(
            Triple(
                MealKey.BREAKFAST,
                timeToMinutes(input.fastingTime) ?: 9 * 60,
                input.remindBreakfast,
            ),
            Triple(
                MealKey.LUNCH,
                timeToMinutes(input.lunchTime) ?: 12 * 60 + 45,
                input.remindLunch,
            ),
            Triple(
                MealKey.SNACK,
                timeToMinutes(input.snackTime) ?: 16 * 60 + 30,
                input.remindSnack,
            ),
            Triple(
                MealKey.DINNER,
                timeToMinutes(input.dinnerTime) ?: 20 * 60,
                input.remindDinner,
            ),
        )
        for ((meal, atMin, remind) in routine) {
            if (!remind) continue
            if (nowMin < atMin - MEAL_CARD_EARLY_MINUTES ||
                nowMin >= atMin + MEAL_CARD_LATE_MINUTES
            ) continue
            val logged = entries.any {
                it.kind == EntryKind.MEAL && it.trusted &&
                    !it.isPostMealCorrection &&
                    it.meal == meal && dayOf(it) == today
            }
            if (!logged) mealStart = meal
            break
        }
    }
    if (mealStart != null) {
        return NextStepDecision(due, mealStart, null, null, false)
    }

    val candidates = input.nextAlarms.ifEmpty {
        listOfNotNull(input.nextAlarm)
    }.filter { it.atMs > nowMs }.sortedBy { it.atMs }
    /* The caller's upcomingAlarms list already applied the bedtime
       merge with full entry identity; filtering it again by id
       prefix hid real earlier alarms (snack after bedtime, a later
       high reading). Only the legacy single-alarm path is filtered. */
    val next = if (input.nextAlarms.isNotEmpty()) {
        candidates.firstOrNull()
    } else candidates.firstOrNull { alarm ->
        val ids = alarm.id.split("+")
        /* test40: a stale caller list must not resurrect the
           folded night-snack check as the future card. */
        val mergedSnack = ids.any { id ->
            id.startsWith("twoHour:") && entries.any { e ->
                e.key == id.removePrefix("twoHour:") &&
                    snackMerged(e, alarm.atMs)
            }
        }
        if (mergedSnack) return@firstOrNull false
        if (bedtimeAnchor == null || bedtimeBlocked) return@firstOrNull true
        if (alarm.urgent) return@firstOrNull true
        val mergedTwoHour = ids.any { it.startsWith("twoHour:") } &&
            alarm.atMs > bedtimeAnchor.occurredAtMs &&
            alarm.atMs <= sleepBoundaryMs &&
            !((bedtimeAnchor.glucose ?: Double.MAX_VALUE) <
                input.hypoThreshold && !input.hypoRetestEnabled)
        val mergedHigh = ids.any { it.startsWith("highRecheck:") } &&
            nightBoundaryMs != null &&
            nightBoundaryMs - alarm.atMs in 0..90 * 60000 &&
            (bedtimeAnchor.glucose ?: 0.0) >= input.ketoneThreshold
        val satisfiedBedtime = ids.contains("bedtime") &&
            alarm.atMs - bedtimeAnchor.occurredAtMs in
            0..(if (bedtimeAnchor.label == "قبل خواب") 120 else 30) *
            60000L
        !mergedTwoHour && !mergedHigh && !satisfiedBedtime
    }
    if (next != null) {
        return NextStepDecision(
            due, null, next.titleFa, next.atMs,
            tehranDayKey(next.atMs) != today,
        )
    }
    return NextStepDecision(due, null, null, null, false)
}

/** Food-entry default: clock meal only while not yet registered
 *  today; after dinner is logged, default to snack. */
fun smartMealDefault(
    nowMs: Long, entries: List<LogEntry>, clockMeal: MealKey,
): MealKey {
    if (clockMeal == MealKey.SNACK) return MealKey.SNACK
    val today = tehranDayKey(nowMs)
    val logged = entries.any {
        it.kind == EntryKind.MEAL && it.trusted && it.deletedAtMs == null &&
            !it.isPostMealCorrection && it.meal == clockMeal &&
            tehranDayKey(it.occurredAtMs) == today
    }
    return if (logged) MealKey.SNACK else clockMeal
}

/** Glucose label default: 90-150 min after a MAIN meal is its
 *  two-hour check. A snack never creates this label (titration and
 *  post-meal correction are main-meal rules). */
fun smartGlucoseLabel(
    nowMs: Long, entries: List<LogEntry>, clockLabel: String,
): String {
    val meal = entries
        .filter {
            it.kind == EntryKind.MEAL && it.status != "pending" &&
                it.trusted && it.deletedAtMs == null &&
                !it.isPostMealCorrection &&
                it.meal in setOf(MealKey.BREAKFAST, MealKey.LUNCH, MealKey.DINNER)
        }
        .maxByOrNull { it.occurredAtMs } ?: return clockLabel
    val mins = (nowMs - meal.occurredAtMs) / 60000.0
    return if (mins in 90.0..150.0) "دو ساعت بعد غذا" else clockLabel
}

/* ---------- «به‌زودی می‌خوابد» bedtime decision ---------- */

const val BEDTIME_FRESH_MINUTES = 60

sealed interface BedtimeDecision {
    data class Fresh(
        val value: Double, val measuredAtMs: Long, val ageMinutes: Int,
    ) : BedtimeDecision

    data class Test(
        val reason: Reason,
        val lastValue: Double?,
        val lastMeasuredAtMs: Long?,
        val ageMinutes: Int?,
    ) : BedtimeDecision {
        enum class Reason { NONE, STALE, MEAL_AFTER, MERGED_TWO_HOUR, LOW, HIGH }
    }
}

/** A reading is fresh for bedtime when at most 60 minutes old, no
 *  food was eaten after it, and no pending two-hour check merges.
 *  Hypo symptoms always override (UI keeps that button). */
fun decideBedtimeCheck(
    nowMs: Long,
    entries: List<LogEntry>,
    lastReading: LastGlucoseReading?,
    twoHourMinutes: Int,
    hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    ketoneThreshold: Double = DoctorDefaults.KETONE_THRESHOLD,
): BedtimeDecision {
    if (lastReading == null) {
        return BedtimeDecision.Test(
            BedtimeDecision.Test.Reason.NONE, null, null, null,
        )
    }
    val readMs = lastReading.measuredAtMs
    val exactAgeMinutes = (nowMs - readMs) / 60000.0
    val ageMinutes = maxOf(0, kotlin.math.round(exactAgeMinutes).toInt())
    fun test(reason: BedtimeDecision.Test.Reason) = BedtimeDecision.Test(
        reason, lastReading.value, readMs, ageMinutes,
    )

    /* Any food eaten after the reading invalidates it, including
       zero-unit/high-fat food; the meal whose own pre-meal reading
       this is (same instant, carb) does not. Future meals don't. */
    val carbMealAfter = entries.any { e ->
        if (e.kind != EntryKind.MEAL || !e.trusted ||
            e.deletedAtMs != null ||
            e.isPostMealCorrection) return@any false
        val t = e.occurredAtMs
        if (t > nowMs + 5 * 60000) return@any false
        t > readMs || (t >= readMs && (e.foodUnits ?: 0.0) > 0)
    }
    if (carbMealAfter) return test(BedtimeDecision.Test.Reason.MEAL_AFTER)

    val mergedDue = entries.any { e ->
        if (e.kind != EntryKind.MEAL || !e.trusted ||
            e.deletedAtMs != null ||
            e.isPostMealCorrection) return@any false
        if (e.status !in listOf("injected", "no_insulin",
                "not_injected")) return@any false
        if (e.status != "injected" && !((e.foodUnits ?: 0.0) > 0)) {
            return@any false
        }
        val dueMs = e.occurredAtMs + twoHourMinutes * 60000L
        readMs < dueMs - 30 * 60000 &&
            dueMs - nowMs <= 30 * 60000 &&
            dueMs - nowMs > -240 * 60000
    }
    if (mergedDue) {
        return test(BedtimeDecision.Test.Reason.MERGED_TWO_HOUR)
    }

    if (exactAgeMinutes > BEDTIME_FRESH_MINUTES || exactAgeMinutes < -5 ||
        !exactAgeMinutes.isFinite()
    ) {
        return test(BedtimeDecision.Test.Reason.STALE)
    }
    /* A fresh low/high reading never snoozes the bedtime alarm. */
    if (lastReading.value < maxOf(hypoThreshold, 90.0)) {
        return test(BedtimeDecision.Test.Reason.LOW)
    }
    if (lastReading.value >= ketoneThreshold) {
        return test(BedtimeDecision.Test.Reason.HIGH)
    }
    return BedtimeDecision.Fresh(lastReading.value, readMs, ageMinutes)
}
