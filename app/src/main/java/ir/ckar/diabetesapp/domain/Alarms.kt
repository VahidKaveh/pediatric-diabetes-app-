package ir.ckar.diabetesapp.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/* Alarm engine (pure logic port of 1.8.21 alarms.ts): alarms are
 * derived from real records — the mother never sets them by hand.
 * The platform layer mirrors this schedule into AlarmManager /
 * notifications; this file only decides WHAT is due and WHEN.
 *
 * - A recorded meal/snack creates its two-hour follow-up, keyed by
 *   that entry: edit moves it, delete cancels it, duplicate save
 *   never duplicates it.
 * - A low glucose / hypo session creates the retest alarm (R2: a
 *   later reading inside the same hypo event clears it).
 * - Basal, bedtime, night and pre-meal slots follow settings.
 * All times are Tehran wall time. */

/* A real fingerstick up to 30 min before the two-hour due
 * time completes that check — a reading logged with a snack
 * shortly before the due time must not let the «وقت تست قند
 * دو ساعت بعد» notification fire anyway (the early-cover
 * window was once only 15 min). 90+ min after
 * the meal is the family's two-hour value for the correction
 * decision; a reading earlier than due-30 does NOT clear the
 * official check. One rule for alarm, notification and card. */
const val TWO_HOUR_EARLY_COVER_MINUTES = 30

/* When lunch starts before a snack's two-hour check falls
 * due, the snack check card must not still fire. A snack's
 * two-hour check is an app
 * reminder, not the doctor's official main-meal check: when the
 * next food cycle starts BEFORE the snack check falls due, that
 * check is superseded and the next step is the new meal's own
 * two-hour check. A main meal's official check is never
 * superseded this way (test48). */
fun snackCheckSuperseded(
    e: LogEntry, entries: List<LogEntry>, dueMs: Long,
): Boolean {
    if (e.meal != MealKey.SNACK) return false
    return entries.any { n ->
        n.key != e.key && n.kind == EntryKind.MEAL && n.trusted &&
            n.deletedAtMs == null && !n.isPostMealCorrection &&
            !n.unconfirmedDraft &&
            n.status in listOf("injected", "no_insulin", "not_injected") &&
            (n.status == "injected" || (n.foodUnits ?: 0.0) > 0) &&
            n.occurredAtMs > e.occurredAtMs &&
            n.occurredAtMs < dueMs
    }
}

data class AlarmSlot(val enabled: Boolean, val time: String)

data class AlarmSettings(
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    /** Alarm sound even in silent / Do Not Disturb (default on). */
    val bypassSilentDnd: Boolean = true,
    val repeatMinutes: Int = 15,
    val fasting: AlarmSlot = AlarmSlot(true, DoctorDefaults.FASTING_WINDOW_START),
    val beforeLunch: AlarmSlot = AlarmSlot(true, "12:45"),
    val beforeSnack: AlarmSlot = AlarmSlot(true, "16:30"),
    val beforeDinner: AlarmSlot = AlarmSlot(true, "20:00"),
    val bedtime: AlarmSlot = AlarmSlot(true, "23:30"),
    val night: AlarmSlot = AlarmSlot(true, "03:00"),
    val basalEnabled: Boolean = true,
    val twoHourAfterMealEnabled: Boolean = true,
    val hypoRetestEnabled: Boolean = true,
    /* test65: every alarm/notification type has its own switch,
       all default ON so an upgrade changes nothing. Critical
       switches (night slot, basal, hypoRetest, ketoneRecheck)
       need the manager PIN to turn OFF; the rest are PIN-free. */
    val lateFatProteinEnabled: Boolean = true,
    val sickRecheckEnabled: Boolean = true,
    val ketoneRecheckEnabled: Boolean = true,
    val highRecheckEnabled: Boolean = true,
    val staleGlucoseEnabled: Boolean = true,
    val confirmInsulinEnabled: Boolean = true,
    val familyMessageNotifEnabled: Boolean = true,
    val appUpdateNotifEnabled: Boolean = true,
    val titrationNotifEnabled: Boolean = true,
    val adviceNotifEnabled: Boolean = true,
)

enum class CheckAlarmKind {
    TWO_HOUR, HYPO_RETEST, LATE_FAT_PROTEIN,
    SICK_RECHECK, KETONE_RECHECK, HIGH_RECHECK,
}

data class DueAlarm(
    val id: String,
    val titleFa: String,
    val action: String,
    /** When this occurrence fell due (stable identity anchor). */
    val atMs: Long = 0,
    val urgent: Boolean = false,
    /** Platform kind: basal/twoHour/hypoRetest/bedtime/... */
    val kind: String = "",
)

data class CheckAlarm(
    val id: String,
    val titleFa: String,
    val action: String,
    val dueAtMs: Long,
    val kind: CheckAlarmKind,
)

data class TimedAlarm(
    val id: String,
    val titleFa: String,
    val atMs: Long,
    val urgent: Boolean = false,
    val repeatDaily: Boolean = false,
    /** Platform kind of the leading check in a merged group. */
    val kind: String = "",
)

/** Platform wire kind for a check alarm. */
fun checkKindWire(kind: CheckAlarmKind): String = when (kind) {
    CheckAlarmKind.TWO_HOUR -> "twoHour"
    CheckAlarmKind.HYPO_RETEST -> "hypoRetest"
    CheckAlarmKind.LATE_FAT_PROTEIN -> "lateFatProtein"
    CheckAlarmKind.SICK_RECHECK -> "sickRecheck"
    CheckAlarmKind.KETONE_RECHECK -> "ketoneRecheck"
    CheckAlarmKind.HIGH_RECHECK -> "highRecheck"
}

private data class AlarmReading(
    val atMs: Long, val key: String,
    val glucose: Double, val entry: LogEntry,
)

/* ---------- bedtime merge (test9) ----------
 * Once a bedtime glucose is recorded, the child is going to sleep:
 * a post-meal two-hour check for a meal eaten BEFORE that reading,
 * due during the sleep window, is the same wake-up twice. It merges
 * into the bedtime reading and the next step becomes the doctor's
 * night check (03:00) — e.g. a late bedtime reading after dinner must
 * not leave a midnight «two hours after dinner» alarm behind.
 *
 * Never merged away: hypo retest, ketone recheck, sick-day recheck,
 * late fat/protein check (explicit «keep the late alarm» guidance),
 * a pending-insulin confirmation, and any check for food eaten
 * AFTER the bedtime reading. A high bedtime recheck merges into the
 * night check only when that night check is enabled; with no night
 * check in settings the high recheck stays. Illness/symptoms or a
 * large ketone result block merging entirely. */

/** Latest bedtime glucose that can anchor the merge: explicitly
 *  labelled «قبل خواب» (early bedtime counts), or an unlabelled
 *  evening reading at/after the bedtime slot (server-synced rows may
 *  carry no label). Within the last 14 h, never future-stamped. */
fun bedtimeAnchorEntry(
    entries: List<LogEntry>, nowMs: Long, bedtimeMinutes: Int,
): LogEntry? = entries
    .filter { e ->
        if (!e.trusted || e.deletedAtMs != null ||
            e.kind != EntryKind.GLUCOSE || e.isContextOnly ||
            e.glucose == null || !e.glucose.isFinite() ||
            e.occurredAtMs > nowMs + 5 * 60000 ||
            e.occurredAtMs < nowMs - 14 * 3600000
        ) return@filter false
        val mins = tehranMinutesOfDay(e.occurredAtMs)
        val eveningBedtime = bedtimeMinutes in 18 * 60..23 * 60 + 59
        when {
            /* Labelled bedtime counts only in a night window: a
               daytime row mislabelled «قبل خواب» (or a 00:30
               bedtime setting) must not swallow daytime checks. */
            e.label == "قبل خواب" ->
                mins >= 20 * 60 || mins < 6 * 60 ||
                    (eveningBedtime && mins >= bedtimeMinutes - 120)
            /* Unlabelled evening reading only; a labelled
               before-dinner / two-hour reading is never the anchor. */
            e.label.isEmpty() -> eveningBedtime &&
                mins >= bedtimeMinutes - 30
            else -> false
        }
    }
    .maxByOrNull { it.occurredAtMs }

/** test39: a real fingerstick taken shortly before the bedtime
 * slot satisfies that slot whatever its label is. Tonight's case:
 * 245 at 22:47 labelled «دو ساعت بعد غذا», bedtime slot 23:30 —
 * the family was told again at 23:41 to take bedtime glucose.
 * Only the bedtime prompt is cleared; night (03:00), hypo and
 * ketone alarms keep their own rules. A reading older than
 * 60 minutes before the slot does not clear it. */
fun bedtimeSlotSatisfiedByFreshReading(
    entries: List<LogEntry>, slotMs: Long, nowMs: Long,
): Boolean = entries.any { e ->
    if (!e.trusted || e.deletedAtMs != null || e.unconfirmedDraft ||
        e.status == "pending"
    ) return@any false
    val topMs = if ((e.kind == EntryKind.GLUCOSE ||
            e.kind == EntryKind.MEAL) &&
        e.glucose != null && e.glucose.isFinite()
    ) e.glucoseMeasuredAtMs
        ?: if (e.isContextOnly) null else e.occurredAtMs
    else null
    val measured = listOfNotNull(topMs) +
        e.readings.filter { it.glucose.isFinite() }.map { it.atMs }
    measured.any { ms ->
        ms >= slotMs - 60 * 60000L &&
            ms <= slotMs + 240 * 60000L &&
            ms <= nowMs + 5 * 60000L
    }
}

/** A stale «take bedtime glucose» card is satisfied by tonight's
 * bedtime reading, however it arrived (local label or server
 * context mapped to «قبل خواب»). Safety advice after a low/high
 * reading is not this exact prompt and is never cleared here. */
fun staleBedtimePromptSatisfied(
    entries: List<LogEntry>, nowMs: Long, bedtimeMinutes: Int,
    adviceFa: String?,
): Boolean {
    val advice = adviceFa ?: return false
    val stalePrompt = advice.contains("قبل خواب قند را بگیر و ثبت کن") ||
        advice.contains("قند را اندازه بگیر و بعد بخواب") ||
        advice.contains("قبل خواب قند را اندازه بگیر")
    return stalePrompt &&
        (bedtimeAnchorEntry(entries, nowMs, bedtimeMinutes) != null ||
            bedtimeSlotSatisfiedByFreshReading(
                entries, tehranSlotMs(nowMs, bedtimeMinutes), nowMs,
            ))
}

/** Any glucose advice is superseded by a newer trusted reading:
 * a card written for an older value must never survive sync. */
fun glucoseAdviceSuperseded(
    entries: List<LogEntry>, adviceAtMs: Long, nowMs: Long = Long.MAX_VALUE,
): Boolean {
    if (adviceAtMs <= 0) return false
    /* test48: a newer REAL reading supersedes advice wherever it
       was logged — standalone, inside a meal row at its measured
       time, or in a hypo event's readings. Age-only expiry left
       «correction needed» in the shade after a synced 110. */
    return entries.any { e ->
        if (!e.trusted || e.deletedAtMs != null ||
            e.unconfirmedDraft || e.status == "pending"
        ) return@any false
        val topMs = if ((e.kind == EntryKind.GLUCOSE ||
                e.kind == EntryKind.MEAL) &&
            e.glucose != null && e.glucose.isFinite()
        ) e.glucoseMeasuredAtMs
            ?: if (e.isContextOnly) null else e.occurredAtMs
        else null
        (listOfNotNull(topMs) +
            e.readings.filter { it.glucose.isFinite() }.map { it.atMs })
            .any { ms ->
                ms > adviceAtMs &&
                    (nowMs == Long.MAX_VALUE ||
                        ms <= nowMs + 5 * 60000)
            }
    }
}

/** Illness, symptoms or a large ketone result: keep every check. */
fun bedtimeMergeBlocked(
    anchor: LogEntry, entries: List<LogEntry>,
): Boolean {
    if (anchor.sickDay || anchor.symptoms.isNotEmpty() ||
        anchor.ketoneResult == "large"
    ) return true
    return entries.any { e ->
        e.trusted && e.deletedAtMs == null &&
            e.occurredAtMs <= anchor.occurredAtMs + 5 * 60000 &&
            ((e.sickDay || e.symptoms.isNotEmpty()) &&
                e.occurredAtMs >= anchor.occurredAtMs - 12 * 3600000 ||
                e.ketoneResult == "large" &&
                e.occurredAtMs >= anchor.occurredAtMs - 4 * 3600000)
    }
}

/** First daily slot (Tehran minutes-of-day) strictly after [fromMs]. */
fun nextSlotAfterMs(fromMs: Long, minutesOfDay: Int): Long {
    val at = tehranSlotMs(fromMs, minutesOfDay)
    return if (at > fromMs) at else at + 86400000
}

/** True when a two-hour check due at [dueMs] for a meal at [mealMs]
 *  is covered by the bedtime reading: meal before the reading, due
 *  after it, and due no later than [boundaryMs] (the night check,
 *  or the morning fasting slot when no night check is enabled). */
fun twoHourMergedIntoBedtime(
    anchor: LogEntry?, blocked: Boolean,
    mealMs: Long, dueMs: Long, boundaryMs: Long,
    hypoThreshold: Double, hypoRetestEnabled: Boolean,
): Boolean {
    if (anchor == null || blocked) return false
    if (mealMs > anchor.occurredAtMs) return false
    if (dueMs <= anchor.occurredAtMs || dueMs > boundaryMs) return false
    /* Food eaten minutes before the bedtime reading: that reading
       says nothing about the two-hour value, so the check stays.
       Only a reading at least 45 minutes after the meal covers it. */
    /* test48: an early bedtime test is not the official two-hour
       check. Dinner 21:30 + bedtime 130 at 22:30 (60 min after the
       meal, due 23:30) must keep its 23:30 check — especially with
       no night check to fold into (boundary == anchor then). Only
       a reading at least 70 min after the meal whose due time is
       at most 50 min later folds into the night check. */
    if (anchor.occurredAtMs - mealMs < 70 * 60000) return false
    if (dueMs - anchor.occurredAtMs > 50 * 60000) return false
    /* A low bedtime reading with the hypo retest disabled keeps the
       two-hour check as its safety net. */
    if ((anchor.glucose ?: Double.MAX_VALUE) < hypoThreshold &&
        !hypoRetestEnabled
    ) return false
    return true
}

/* ---------- night snack merge (test40) ----------
 * A SNACK is not a main meal: its two-hour follow-up is an
 * app-generated check, not the doctor's official post-meal
 * correction check (breakfast/lunch/dinner, never merged here).
 * When that follow-up falls inside the sleep window, waking the
 * child only for it — snack 22:57, «check at 00:57», then the
 * doctor's 03:00 night check anyway — is a duplicate wake-up.
 * The snack check folds into the already-scheduled night check
 * (or, for a snack eaten around that check, into the morning
 * fasting check). It merges ONLY when every safety signal is
 * calm; any real risk keeps the separate check:
 * illness/symptoms/fever, a positive ketone, a low or low-ish
 * (<90) or ketone-threshold-high latest reading, a recent hypo,
 * unknown carbs, a dose that was needed but not injected,
 * evening activity, or no real reading near the snack at all.
 * Hypo retest, ketone recheck, sick recheck, late fat/protein
 * and high recheck keep their own rules and are never removed
 * by this merge. Without the night check there is no scheduled
 * wake-up to fold into, so the snack check stays. */
fun nightSnackTwoHourMerged(
    snack: LogEntry,
    dueMs: Long,
    entries: List<LogEntry>,
    nowMs: Long,
    bedtimeMinutes: Int,
    nightCheckEnabled: Boolean,
    nightMinutes: Int,
    fastingMinutes: Int,
    hypoThreshold: Double,
    ketoneThreshold: Double,
): Boolean {
    if (snack.kind != EntryKind.MEAL || snack.meal != MealKey.SNACK ||
        snack.isPostMealCorrection || !snack.trusted ||
        snack.deletedAtMs != null
    ) return false
    /* A dose that was needed but not given, or an unconfirmed
       dose, keeps its check; injected / deliberately no-insulin
       snacks may fold. */
    if (snack.status !in listOf("injected", "no_insulin")) return false
    /* The bedtime REMINDER toggle does not matter here: the
       configured bedtime still marks the sleep window, and the
       covering night check is what must exist. */
    if (!nightCheckEnabled) return false
    if (snack.hasUnknownCarbs || snack.sickDay ||
        snack.symptoms.isNotEmpty() || snack.snackContext.illness ||
        snack.snackContext.fever || snack.snackContext.activity ||
        (!snack.ketoneResult.isNullOrEmpty() &&
            snack.ketoneResult != "negative")
    ) return false
    /* Sleep window: from tonight's bedtime slot until the fasting
       window opens. A snack check due before bedtime is a waking
       check and stays. */
    val bedtimeSlotMs = tehranSlotMs(dueMs, bedtimeMinutes)
    val sleepStartMs = if (bedtimeSlotMs <= dueMs) bedtimeSlotMs
    else bedtimeSlotMs - 86400000
    if (dueMs < sleepStartMs) return false
    val fastingMs = nextSlotAfterMs(sleepStartMs, fastingMinutes)
    if (dueMs >= fastingMs) return false
    /* The night check must actually cover this snack: it is the
       next wake-up at/after the due time, or it falls between
       the snack and its due time (that reading already shows
       most of the snack's effect), or the snack was eaten in
       the two hours right after it (fold into fasting). A snack
       long after the night check keeps its own morning check. */
    val nightAfterSnackMs = nextSlotAfterMs(
        snack.occurredAtMs - 1, nightMinutes,
    )
    /* Same sleep cycle only: tomorrow's night check never covers
       a snack eaten after tonight's, and a snack after the night
       check keeps its own check (folding it into fasting would
       delay it by hours). Lateness is bounded: a due more than
       150 min before the night check is a waking/bedtime check,
       not a duplicate of 03:00. A night reading between snack
       and due covers only when it is at least an hour after the
       snack, so it actually shows the snack's effect. */
    val coveredByNight = nightAfterSnackMs < fastingMs && (
        (dueMs <= nightAfterSnackMs &&
            nightAfterSnackMs - dueMs <= 150 * 60000L) ||
            (nightAfterSnackMs in snack.occurredAtMs..dueMs &&
                nightAfterSnackMs - snack.occurredAtMs >=
                60 * 60000L &&
                dueMs - nightAfterSnackMs <= 60 * 60000L)
        )
    if (!coveredByNight) return false
    /* test49: if a pre-snack reading already satisfied tonight's
       night check, that wake-up will not happen again — folding
       the snack check into it loses both. Keep the snack check. */
    /* Same completion predicate as the night slot itself: a
       real measured reading (standalone, inside a meal row, or
       nested) within an hour before the slot satisfies it, so
       that wake-up will not happen again. */
    val nightAlreadyDone = entries.any { e ->
        if (!e.trusted || e.deletedAtMs != null ||
            e.unconfirmedDraft || e.status == "pending" ||
            e.key == snack.key
        ) false else {
            val topMs = if (e.glucose != null &&
                e.glucose.isFinite() &&
                (e.kind == EntryKind.GLUCOSE ||
                    e.kind == EntryKind.MEAL)
            ) {
                e.glucoseMeasuredAtMs
                    ?: if (e.isContextOnly) null else e.occurredAtMs
            } else null
            (listOfNotNull(topMs) +
                e.readings.filter { it.glucose.isFinite() }
                    .map { it.atMs }).any { ms ->
                ms < snack.occurredAtMs &&
                    nightAfterSnackMs - ms in
                    -180 * 60000L..60 * 60000L
            }
        }
    }
    if (nightAlreadyDone && dueMs > nightAfterSnackMs) return false
    /* Safety scan over the trusted log around the snack. */
    val trusted = entries.filter { it.trusted && it.deletedAtMs == null }
    val danger = trusted.any { e ->
        e.occurredAtMs <= nowMs + 5 * 60000 &&
            (((e.sickDay || e.symptoms.isNotEmpty() ||
                e.snackContext.illness || e.snackContext.fever) &&
                e.occurredAtMs >= snack.occurredAtMs - 12 * 3600000) ||
                (!e.ketoneResult.isNullOrEmpty() &&
                    e.ketoneResult != "negative" &&
                    e.occurredAtMs >= snack.occurredAtMs - 4 * 3600000))
    }
    if (danger) return false
    /* Real readings near the snack (measured time, any label). */
    val readings = trusted.flatMap { e ->
        val topMs = if ((e.kind == EntryKind.GLUCOSE ||
                e.kind == EntryKind.MEAL) &&
            e.glucose != null && e.glucose.isFinite()
        ) e.glucoseMeasuredAtMs
            ?: if (e.isContextOnly) null else e.occurredAtMs
        else null
        (listOfNotNull(topMs?.let { it to e.glucose!! }) +
            if (!e.unconfirmedDraft && e.status != "pending") {
                e.readings.filter { it.glucose.isFinite() }
                    .map { it.atMs to it.glucose }
            } else emptyList())
            .filter { it.first <= nowMs + 5 * 60000 }
    }
    /* No real reading near the snack: never fold blind. */
    val nearSnack = readings.any {
        it.first >= snack.occurredAtMs - 90 * 60000 &&
            it.first <= snack.occurredAtMs + 30 * 60000
    }
    if (!nearSnack) return false
    /* A recent hypo keeps the check even if glucose recovered. */
    if (readings.any {
            it.second < hypoThreshold &&
                it.first >= snack.occurredAtMs - 3 * 3600000
        }
    ) return false
    /* Latest reading low-ish or ketone-threshold high: keep. */
    val latest = readings.maxByOrNull { it.first } ?: return false
    if (latest.second < maxOf(hypoThreshold, 90.0) ||
        latest.second >= ketoneThreshold
    ) return false
    return true
}

/**
 * test55: a hypo session started on THIS phone is recovered when
 * the log (this phone, another phone, or the server) carries a
 * real reading at/above the hypo threshold at or after the
 * retest due time, or a completed hypo entry covering the
 * session. Without this, Mother treating and recovering the low
 * left Father's phone showing «ادامه افت قند» forever even
 * though its retest alarm had already cleared. A reading before
 * the retest is due never closes the session early.
 */
fun hypoSessionRecovered(
    entries: List<LogEntry>,
    startedAtMs: Long,
    retestDueMs: Long?,
    hypoMinutes: Int,
    hypoThreshold: Double,
    nowMs: Long,
): Boolean {
    val dueMs = retestDueMs ?: (startedAtMs + hypoMinutes * 60000L)
    return entries.any { e ->
        if (!e.trusted || e.deletedAtMs != null ||
            e.unconfirmedDraft || e.status == "pending"
        ) false else {
            val completedHypo = e.kind == EntryKind.HYPO &&
                (e.finalGlucose ?: 0.0) >= hypoThreshold &&
                e.occurredAtMs >= startedAtMs - 5 * 60000L &&
                e.occurredAtMs <= nowMs + 5 * 60000L
            val topMs = if ((e.kind == EntryKind.GLUCOSE ||
                    e.kind == EntryKind.MEAL) &&
                e.glucose != null && e.glucose.isFinite() &&
                e.glucose >= hypoThreshold
            ) {
                e.glucoseMeasuredAtMs
                    ?: if (e.isContextOnly) null else e.occurredAtMs
            } else null
            val readingDone = listOfNotNull(topMs)
                .plus(e.readings.filter {
                    it.glucose.isFinite() &&
                        it.glucose >= hypoThreshold
                }.map { it.atMs })
                .any { ms ->
                    ms >= dueMs - 5 * 60000L &&
                        ms > startedAtMs &&
                        ms <= nowMs + 5 * 60000L
                }
            completedHypo || readingDone
        }
    }
}

/** Follow-up check alarms derived from the log itself. */
fun checkAlarms(
    nowMs: Long,
    alarms: AlarmSettings,
    twoHourMinutes: Int,
    entries: List<LogEntry>,
    hypoMinutes: Int = DoctorDefaults.HYPO_MINUTES,
    hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    fatProtein: FatProteinSettings? = null,
    hypoStartedAtMs: Long? = null,
    ketoneThreshold: Double = DoctorDefaults.KETONE_THRESHOLD,
    ketonePersistenceMinutes: Int =
        DoctorDefaults.KETONE_PERSISTENCE_MINUTES,
    nightCheckEnabled: Boolean = true,
    /** Retest due anchored to treatment time when known. */
    hypoRetestDueMs: Long? = null,
): List<CheckAlarm> {
    /* Deleted / unverified / queue-failed rows drive nothing: a
       deleted meal must not create its two-hour alarm (header
       contract) and a deleted reading must not clear one. */
    val entries = entries.filter { it.trusted && it.deletedAtMs == null }
    /* Bedtime merge anchor + sleep-window boundary (see above). */
    val bedtimeAnchor = bedtimeAnchorEntry(
        entries, nowMs, timeToMinutes(alarms.bedtime.time) ?: 22 * 60,
    )
    val bedtimeBlocked = bedtimeAnchor != null &&
        bedtimeMergeBlocked(bedtimeAnchor, entries)
    val nightMs = if (bedtimeAnchor != null && nightCheckEnabled &&
        alarms.night.enabled
    ) {
        nextSlotAfterMs(
            bedtimeAnchor.occurredAtMs,
            timeToMinutes(alarms.night.time) ?: 3 * 60,
        )
    } else null
    /* test48: folding needs a real covering wake-up. With the
       night check off, the fasting slot hours later is NOT a
       substitute for the official two-hour check, so the boundary
       collapses to the anchor and nothing merges. */
    val sleepBoundaryMs = if (bedtimeAnchor == null) Long.MAX_VALUE
    else if (nightMs == null) bedtimeAnchor.occurredAtMs
    else minOf(
        nightMs,
        if (alarms.fasting.enabled) nextSlotAfterMs(
            bedtimeAnchor.occurredAtMs,
            timeToMinutes(alarms.fasting.time) ?: 9 * 60,
        ) else bedtimeAnchor.occurredAtMs + 8 * 3600000,
    )
    val out = mutableListOf<CheckAlarm>()
    /* Every REAL fingerstick: top-level glucose/meal readings (never
       context-only) plus hypo-event readings. Future stamps clear
       nothing (5 min skew grace). */
    val readings = (
        entries.filter {
            it.trusted && it.deletedAtMs == null &&
                !it.unconfirmedDraft && it.status != "pending"
        }.mapNotNull { e ->
            // test36: a meal may carry a real fingerstick measured
            // minutes before the meal (glucoseAgeMinutes > 0 makes
            // isContextOnly). That reading is real at its measured
            // time and must clear checks due around it; only a
            // context value with no measured time is excluded.
            val atMs = e.glucoseMeasuredAtMs
                ?: if (e.isContextOnly) null else e.occurredAtMs
            if ((e.kind == EntryKind.GLUCOSE ||
                    e.kind == EntryKind.MEAL) &&
                e.glucose != null && e.glucose.isFinite() &&
                atMs != null
            ) AlarmReading(atMs, e.key, e.glucose, e) else null
        } + entries.filter {
            it.trusted && it.deletedAtMs == null &&
                !it.unconfirmedDraft && it.status != "pending"
        }.flatMap { e ->
            e.readings.filter { it.glucose.isFinite() }.map { r ->
                AlarmReading(r.atMs, e.key, r.glucose, e)
            }
        }
        ).filter { it.atMs <= nowMs + 5 * 60000 }

    fun checkedAfter(mealKey: String, fromMs: Long, originMs: Long): Boolean =
        readings.any { it.key != mealKey && it.atMs >= fromMs &&
            it.atMs > originMs }

    fun isCheckableMeal(e: LogEntry): Boolean {
        if (e.kind != EntryKind.MEAL || e.isPostMealCorrection) return false
        if (e.status !in listOf("injected", "no_insulin", "not_injected")) {
            return false
        }
        if (e.status != "injected" &&
            !((e.foodUnits ?: 0.0) > 0)
        ) return false
        return true
    }

    if (alarms.twoHourAfterMealEnabled) {
        /* test48: saving NEW food never deletes an unchecked
           official check. Lunch 12:00 due 14:00 with no test, then
           a snack saved 14:05: the lunch check stays until a real
           reading in its window or its 4 h validity ends. Each
           checkable meal owns its check; a reading at/after
           due-15 clears every earlier uncovered check at once. */
        for (e in entries) {
            if (!isCheckableMeal(e)) continue
            if (e.occurredAtMs > nowMs + 5 * 60000) continue
            val dueMs = e.occurredAtMs + twoHourMinutes * 60000L
            if (dueMs < nowMs - 240 * 60000) continue
            if (snackCheckSuperseded(e, entries, dueMs)) continue
            if (checkedAfter(
                    e.key,
                    dueMs - TWO_HOUR_EARLY_COVER_MINUTES * 60000,
                    e.occurredAtMs,
                )
            ) {
                continue
            }
            /* Covered by the bedtime reading: no duplicate wake-up
               between bedtime and the night check. */
            /* test49: a snack folds ONLY through the strict
               night-snack rule below; the generic bedtime merge
               must not swallow a not_injected snack check. */
            if (e.meal != MealKey.SNACK && twoHourMergedIntoBedtime(
                    bedtimeAnchor, bedtimeBlocked,
                    e.occurredAtMs, dueMs, sleepBoundaryMs,
                    hypoThreshold, alarms.hypoRetestEnabled,
                )
            ) continue
            /* test40: a calm night snack folds into the doctor's
               night check instead of waking the child twice.
               Main meals never take this path. */
            if (nightSnackTwoHourMerged(
                    e, dueMs, entries, nowMs,
                    timeToMinutes(alarms.bedtime.time) ?: 22 * 60,
                    nightCheckEnabled && alarms.night.enabled,
                    timeToMinutes(alarms.night.time) ?: 3 * 60,
                    timeToMinutes(alarms.fasting.time) ?: 9 * 60,
                    hypoThreshold, ketoneThreshold,
                )
            ) continue
            val mealFa = e.meal?.fa ?: "غذا"
            out += CheckAlarm(
                id = "twoHour:${e.key}", kind = CheckAlarmKind.TWO_HOUR,
                titleFa = "وقت تست قند دو ساعت بعد $mealFa است.",
                action = "glucose:دو ساعت بعد غذا", dueAtMs = dueMs,
            )
        }
    }

    /* Extra late check after a high fat/protein meal. A two-hour
       reading does NOT clear it. */
    val fp = fatProtein
    if (alarms.lateFatProteinEnabled && fp != null && fp.enabled &&
        fp.lateCheckEnabled) {
        for (e in entries) {
            if (e.kind != EntryKind.MEAL || e.isPostMealCorrection) continue
            if (e.status !in listOf("injected", "no_insulin",
                    "not_injected")) continue
            val snap = e.fatProtein
            if (snap?.high != true &&
                snap?.level != FatProteinLevel.HIGH.wire &&
                !e.snackContext.highFatProtein
            ) continue
            val minutes = min(
                300, max(180, snap?.lateCheckMinutes
                    ?: fp.lateCheckMinutes),
            )
            val dueMs = e.occurredAtMs + minutes * 60000L
            if (dueMs < nowMs - 240 * 60000) continue
            if (checkedAfter(e.key, dueMs - 30 * 60000, e.occurredAtMs)) {
                continue
            }
            val mealFa = e.meal?.fa ?: "غذا"
            out += CheckAlarm(
                id = "lateFatProtein:${e.key}",
                kind = CheckAlarmKind.LATE_FAT_PROTEIN,
                titleFa = "وقت چک دوباره قند بعد غذای چرب است.",
                action = "glucose:دیررس بعد غذای چرب", dueAtMs = dueMs,
            )
        }
    }

    if (alarms.hypoRetestEnabled) {
        /* An unresolved low stays due in-app for 3 h. */
        var sessionAlarmActive = false
        if (hypoStartedAtMs != null) {
            val dueMs = hypoRetestDueMs
                ?: (hypoStartedAtMs + hypoMinutes * 60000L)
            sessionAlarmActive =
                hypoStartedAtMs <= nowMs + 5 * 60000 &&
                    hypoStartedAtMs >= nowMs - 180 * 60000 &&
                    readings.none {
                        it.atMs >= max(dueMs - 5 * 60000, hypoStartedAtMs + 1)
                    }
            if (sessionAlarmActive) {
                out += CheckAlarm(
                    id = "hypoRetest:session",
                    kind = CheckAlarmKind.HYPO_RETEST,
                    titleFa = "وقت تست دوباره افت قند است.",
                    action = "hypo", dueAtMs = dueMs,
                )
            }
        }
        val lowReadings = readings
            .filter { it.glucose < hypoThreshold }
            .map { it.atMs to it.key }
        for ((lowMs, lowKey) in lowReadings) {
            /* Closely spaced lows are one episode: latest retests. */
            if (lowReadings.any {
                    it.first > lowMs && it.first - lowMs <= 30 * 60000
                }) continue
            if (lowMs < nowMs - 180 * 60000) continue
            val dueMs = lowMs + hypoMinutes * 60000L
            /* R2: a later reading inside the SAME hypo event is the
               retest and clears; the low itself never clears. */
            val cutMs = max(dueMs - 5 * 60000, lowMs + 1)
            if (readings.any {
                    it.atMs >= cutMs &&
                        (it.key != lowKey || it.atMs > lowMs)
                }) continue
            if (sessionAlarmActive && hypoStartedAtMs != null &&
                kotlin.math.abs(hypoStartedAtMs - lowMs) < 30 * 60000
            ) continue
            out += CheckAlarm(
                id = "hypoRetest:$lowKey",
                kind = CheckAlarmKind.HYPO_RETEST,
                titleFa = "وقت تست دوباره افت قند است.",
                action = "hypo", dueAtMs = dueMs,
            )
        }
    }

    /* Sick day: glucose+ketone every 1-2 h while ill. test48: a
       glucose-only reading does NOT complete the «glucose and
       ketone» check, and a completed check starts the next cycle
       even when the completing row carries no sickDay flag. */
    val sickEntries = entries.filter { it.sickDay }
    if (alarms.sickRecheckEnabled && sickEntries.isNotEmpty()) {
        val latest = sickEntries.maxByOrNull { it.occurredAtMs }!!
        if (latest.occurredAtMs >= nowMs - 24 * 3600000) {
            val ketoneTimes = entries
                .filter {
                    !it.ketoneResult.isNullOrEmpty() &&
                        it.occurredAtMs <= nowMs + 5 * 60000
                }
                .map { it.occurredAtMs }
            /* A complete check: glucose reading and ketone result
               within 30 min of each other, after the sick anchor. */
            val lastCompleteMs = readings
                .filter { it.atMs > latest.occurredAtMs }
                .filter { r ->
                    ketoneTimes.any {
                        kotlin.math.abs(it - r.atMs) <= 30 * 60000
                    }
                }
                .maxOfOrNull { it.atMs }
            val anchorMs = maxOf(
                latest.occurredAtMs, lastCompleteMs ?: 0L,
            )
            val dueMs = anchorMs + SICK_RECHECK_MINUTES * 60000L
            val glucoseDone = readings.any {
                it.atMs >= dueMs - 15 * 60000 && it.atMs > anchorMs
            }
            val ketoneDone = ketoneTimes.any {
                it >= dueMs - 15 * 60000 && it > anchorMs
            }
            if (dueMs >= nowMs - 240 * 60000 &&
                !(glucoseDone && ketoneDone)
            ) {
                out += CheckAlarm(
                    id = "sickRecheck:${latest.key}",
                    kind = CheckAlarmKind.SICK_RECHECK,
                    titleFa = if (glucoseDone && !ketoneDone)
                        "روز بیماری: قند ثبت شد؛ کتون را هم چک کن و ثبت کن."
                    else
                        "روز بیماری: وقت چک دوباره قند و کتون است.",
                    action = "glucose:دیگر", dueAtMs = dueMs,
                )
            }
        }
    }

    /* Ketone recheck after a positive small/moderate result. */
    val ketoneEntries = entries
        .filter {
            !it.ketoneResult.isNullOrEmpty() &&
                it.occurredAtMs <= nowMs + 5 * 60000
        }
        .sortedBy { it.occurredAtMs }
    val lastKetone = ketoneEntries.lastOrNull()
    if (alarms.ketoneRecheckEnabled && lastKetone != null &&
        lastKetone.ketoneResult in listOf("small", "moderate")
    ) {
        val dueMs = lastKetone.occurredAtMs +
            (if (lastKetone.sickDay) 90 else 120) * 60000L
        if (dueMs >= nowMs - 240 * 60000) {
            out += CheckAlarm(
                id = "ketoneRecheck:${lastKetone.key}",
                kind = CheckAlarmKind.KETONE_RECHECK,
                titleFa = "وقت چک دوباره کتون است؛ نتیجه را ثبت کن.",
                action = "glucose:دیگر", dueAtMs = dueMs,
            )
        }
    }

    /* Single high reading, well child: recheck GLUCOSE at
       +persistence. Never a ketone alarm. */
    val lastReading = readings.maxByOrNull { it.atMs }
    /* test49: a ketone result (even negative) is not a glucose
       recheck: 317 at 03:00 + negative ketone 03:05 still needs
       the glucose recheck to confirm the fall. Only a later
       glucose reading completes it (then it is lastReading). */
    if (alarms.highRecheckEnabled && lastReading != null &&
        lastReading.glucose >= ketoneThreshold &&
        !lastReading.entry.sickDay
    ) {
        /* Anchor to the FIRST high reading of this episode: the
           correction row minutes later repeats the same value and
           must not push the recheck (03:00 high + 03:09 correction
           rechecks 05:00, not 05:09). */
        var anchorMs = lastReading.atMs
        for (r in readings.sortedByDescending { it.atMs }) {
            if (r.atMs >= anchorMs) continue
            if (r.glucose >= ketoneThreshold &&
                anchorMs - r.atMs <= 60 * 60000
            ) anchorMs = r.atMs else break
        }
        val dueMs = anchorMs + ketonePersistenceMinutes * 60000L
        /* A high BEDTIME reading rechecks at the doctor's night
           check instead of waking the family twice — only when the
           night check is enabled and nothing blocks the merge
           (illness/symptoms/large ketone keep this recheck, and a
           positive ketone keeps its own ketone recheck above).
           With no night check in settings this recheck stays. */
        val mergedIntoNight = (bedtimeAnchor != null && !bedtimeBlocked &&
            lastReading.key == bedtimeAnchor.key &&
            lastReading.atMs == bedtimeAnchor.occurredAtMs &&
            nightMs != null && dueMs <= nightMs &&
            nightMs - dueMs <= 90 * 60000) ||
            /* test40: the same fold for a high reading taken in
               the sleep window under another label (e.g. «دو ساعت
               بعد غذا» at 23:40, recheck 01:40, night check
               03:00): one wake-up, not two. Illness/symptoms or
               a positive ketone keep the separate recheck, and
               without the night check it always stays. */
            run {
                val bedtimeMin =
                    timeToMinutes(alarms.bedtime.time) ?: 22 * 60
                val slotMs = tehranSlotMs(lastReading.atMs, bedtimeMin)
                val sleepStartMs = if (slotMs <= lastReading.atMs) {
                    slotMs
                } else slotMs - 86400000
                val nightAfterMs = if (nightCheckEnabled &&
                    alarms.night.enabled
                ) {
                    nextSlotAfterMs(
                        lastReading.atMs,
                        timeToMinutes(alarms.night.time) ?: 3 * 60,
                    )
                } else null
                val danger = entries.any { e ->
                    e.occurredAtMs <= nowMs + 5 * 60000 &&
                        (((e.sickDay || e.symptoms.isNotEmpty() ||
                            e.snackContext.illness ||
                            e.snackContext.fever) &&
                            e.occurredAtMs >=
                            lastReading.atMs - 12 * 3600000) ||
                            (!e.ketoneResult.isNullOrEmpty() &&
                                e.ketoneResult != "negative" &&
                                e.occurredAtMs >=
                                lastReading.atMs - 4 * 3600000))
                }
                !danger && nightAfterMs != null &&
                    lastReading.atMs >= sleepStartMs &&
                    dueMs <= nightAfterMs &&
                    nightAfterMs - dueMs <= 90 * 60000
            }
        if (!mergedIntoNight && dueMs >= nowMs - 12 * 3600000) {
            out += CheckAlarm(
                id = "highRecheck:${lastReading.key}",
                kind = CheckAlarmKind.HIGH_RECHECK,
                /* Plain reason on the card/alarm: a high value at
                   the night check (e.g. 317 at 03:00, correction
                   given) must be rechecked in ~2 h to confirm it
                   is falling and ketone risk is passing; merging
                   it into the 09:00-09:30 fasting window would
                   leave ~6 h unverified. Safety check, kept. */
                titleFa = "چک دوباره قند (${faNum(lastReading.glucose)} بالا بود) و خطر کتون؛ این چک با ناشتای صبح یکی نمی‌شود.",
                action = "glucose:دیگر", dueAtMs = dueMs,
            )
        }
    }

    val seen = mutableSetOf<String>()
    val deduped = out
        .filter { seen.add(it.id) }
        .sortedBy { it.dueAtMs }
    val merged = mergeNearbyAlarms(
        deduped.map {
            TimedAlarm(
                it.id, it.titleFa, it.dueAtMs,
                urgent = it.kind == CheckAlarmKind.HYPO_RETEST ||
                    it.kind == CheckAlarmKind.KETONE_RECHECK,
                kind = checkKindWire(it.kind),
            )
        },
    )
    val byId = deduped.associateBy { it.id }
    return merged.map { m ->
        val first = byId[m.id.split("+").first()]!!
        first.copy(id = m.id, titleFa = m.titleFa, dueAtMs = m.atMs)
    }
}

/** Next occurrence of each daily slot (Tehran). */
fun upcomingDailyAlarms(
    alarms: AlarmSettings, basalTime: String, nowMs: Long,
    nightCheckEnabled: Boolean = true,
): List<TimedAlarm> {
    fun nextAt(time: String): Long {
        val mins = timeToMinutes(time) ?: 0
        val at = tehranSlotMs(nowMs, mins)
        return if (at > nowMs) at else at + 86400000
    }
    val slots = listOf(
        Triple("fasting", alarms.fasting, "بازه قند ناشتا و بیداری است؛ قند ناشتا را بگیر."),
        Triple("beforeLunch", alarms.beforeLunch,
            "وقت تست قند قبل ناهار است."),
        Triple("beforeSnack", alarms.beforeSnack,
            "وقت تست قند قبل میان‌وعده است."),
        Triple("beforeDinner", alarms.beforeDinner,
            "وقت تست قند قبل شام است."),
        Triple("bedtime", alarms.bedtime, "قبل خواب قند را بگیر."),
        Triple("night", alarms.night,
            "وقت تست قند شب است (طبق برنامه پزشک)."),
    )
    val out = slots
        .filter { (id, slot, _) ->
            slot.enabled && (id != "night" || nightCheckEnabled)
        }
        .map { (id, slot, titleFa) ->
            /* Fasting is a wake WINDOW (09:00-09:30 by default):
               the alarm waits until the window ends so sleep is
               not cut at its first minute. */
            val at = if (id == "fasting") {
                /* test48: today's window end directly. At 09:10 the
                   09:00-09:30 window is still open and today's
                   alarm must be scheduled, not tomorrow's. */
                val todayStart = tehranSlotMs(
                    nowMs, timeToMinutes(slot.time) ?: 0,
                )
                val end = todayStart +
                    DoctorDefaults.FASTING_WINDOW_MINUTES * 60000L
                if (end > nowMs) end else end + 86400000
            } else nextAt(slot.time)
            TimedAlarm(
                id, titleFa, at,
                repeatDaily = true, kind = id,
            )
        }
        .toMutableList()
    if (alarms.basalEnabled) {
        out += TimedAlarm(
            "basal", "وقت انسولین پایه است.", nextAt(basalTime),
            repeatDaily = true, kind = "basal",
        )
    }
    return out.sortedBy { it.atMs }
}

/**
 * Apply learned routine times ONLY to daily routine slots and basal.
 * Never alters medical checks (twoHour, lateFatProtein, hypoRetest,
 * sickRecheck, ketoneRecheck, highRecheck).
 */
fun applyLearnedRoutineTimes(
    alarms: AlarmSettings,
    basalTime: String,
    learnedTimes: Map<String, String>,
): Pair<AlarmSettings, String> {
    if (learnedTimes.isEmpty()) return alarms to basalTime
    /* test26/K01 defense in depth: even a stale or hand-built learned
       map must never move the doctor-ordered night check or basal. */
    val patchedAlarms = alarms.copy(
        fasting = learnedTimes["fasting"]?.let { alarms.fasting.copy(time = it) } ?: alarms.fasting,
        beforeLunch = learnedTimes["beforeLunch"]?.let { alarms.beforeLunch.copy(time = it) } ?: alarms.beforeLunch,
        beforeSnack = learnedTimes["beforeSnack"]?.let { alarms.beforeSnack.copy(time = it) } ?: alarms.beforeSnack,
        beforeDinner = learnedTimes["beforeDinner"]?.let { alarms.beforeDinner.copy(time = it) } ?: alarms.beforeDinner,
        bedtime = learnedTimes["bedtime"]?.let { alarms.bedtime.copy(time = it) } ?: alarms.bedtime,
    )
    return patchedAlarms to basalTime
}

/** Nearby glucose-check alarms merge into ONE at the earliest time.
 *  Hypo retest is urgent and never merges. Window 25 minutes from the
 *  group's first alarm (no chaining). */
const val ALARM_MERGE_WINDOW_MINUTES = 25

fun mergeNearbyAlarms(alarms: List<TimedAlarm>): List<TimedAlarm> {
    val sorted = alarms.sortedBy { it.atMs }
    val out = mutableListOf<TimedAlarm>()
    for (alarm in sorted) {
        /* An urgent alarm in between (hypo retest 02:55) must not
           break coalescing of the non-urgent checks around it
           (two-hour 02:50 + night 03:00): merge into the latest
           compatible non-urgent group, urgent stays separate. */
        val lastIndex = if (alarm.urgent) -1 else
            out.indexOfLast { !it.urgent }
        val last = out.getOrNull(lastIndex)
        /* test48: basal insulin is not a glucose check. A two-hour
           check 10:40 must not absorb the 11:00 basal and announce
           it early under kind=twoHour; basal keeps its own
           identity and due time. */
        if (last != null && !alarm.urgent &&
            last.kind != "basal" && alarm.kind != "basal" &&
            alarm.atMs - last.atMs <= ALARM_MERGE_WINDOW_MINUTES * 60000
        ) {
            val titles = last.titleFa.split(" + ").toMutableList()
            if (alarm.titleFa !in titles) titles += alarm.titleFa
            out[lastIndex] = last.copy(
                id = if (alarm.id in last.id.split("+")) last.id
                else "${last.id}+${alarm.id}",
                titleFa = titles.joinToString(" + "),
            )
        } else {
            out += alarm
        }
    }
    return out
}

/** All upcoming alarms (daily slots + log-derived checks), merged. */
fun upcomingAlarms(
    nowMs: Long,
    alarms: AlarmSettings,
    basalTime: String,
    twoHourMinutes: Int,
    entries: List<LogEntry>,
    hypoMinutes: Int = DoctorDefaults.HYPO_MINUTES,
    hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    fatProtein: FatProteinSettings? = null,
    hypoStartedAtMs: Long? = null,
    nightCheckEnabled: Boolean = true,
    ketoneThreshold: Double = DoctorDefaults.KETONE_THRESHOLD,
    ketonePersistenceMinutes: Int =
        DoctorDefaults.KETONE_PERSISTENCE_MINUTES,
    hypoRetestDueMs: Long? = null,
    learnedTimes: Map<String, String> = emptyMap(),
    learnedTimesTomorrow: Map<String, String> = emptyMap(),
): List<TimedAlarm> {
    /* Learned routine times apply ONLY to daily routine slots and
       basal; medical checks below always receive raw settings & logs. */
    val (effAlarms, effBasalTime) = applyLearnedRoutineTimes(
        alarms, basalTime, learnedTimes,
    )
    /* A routine slot already satisfied today (early reading, meal, or
       basal) moves to tomorrow instead of waking or nagging the family
       for a check already recorded. */
    val trusted = entries.filter { it.trusted && it.deletedAtMs == null }
    val todayKey = tehranDateKey(nowMs)
    val anchor = bedtimeAnchorEntry(
        trusted, nowMs, timeToMinutes(effAlarms.bedtime.time) ?: 22 * 60,
    )
    val nightMin = timeToMinutes(effAlarms.night.time) ?: 3 * 60
    /* test48: a labelled reading satisfies only ITS slot and only
       near it. A generic «قبل غذا» at 09:00 must not cancel the
       12:45 lunch and 20:00 dinner slots, and an exact label
       hours early is not this slot's check. Exact label: up to
       3 h before the slot; generic: 90 min (same as dueAlarms). */
    fun loggedGlucoseLabelNearSlot(
        slotAtMs: Long, vararg labels: String,
    ): Boolean = trusted.any { e ->
        val windowMin = if (e.label.trim() == "قبل غذا") 90 else 180
        e.kind == EntryKind.GLUCOSE && !e.isContextOnly &&
            e.glucose != null && !e.unconfirmedDraft &&
            e.status != "pending" &&
            e.occurredAtMs <= nowMs + 5 * 60000L &&
            e.label.trim() in labels &&
            slotAtMs - e.occurredAtMs in
            -30 * 60000L..windowMin * 60000L
    }
    fun loggedMealToday(meal: MealKey): Boolean =
        trusted.any { e ->
            e.kind == EntryKind.MEAL && e.meal == meal &&
                !e.isPostMealCorrection &&
                !e.unconfirmedDraft &&
                e.status != "not_injected" &&
                e.status != "pending" &&
                e.occurredAtMs <= nowMs + 5 * 60000L &&
                tehranDateKey(e.occurredAtMs) == todayKey
        }
    /* Food eaten shortly before a pre-meal slot opens its own
       two-hour cycle; the pre-meal alarm must not fire on top of it
       (evening food 18:54, before-dinner slot 20:00). */
    /* test35: a glucose taken shortly before the slot (any label,
       e.g. «قبل غذا» or attached to the meal) satisfies the slot;
       exact-label-only matching re-alarmed after a logged reading. */
    fun glucoseNearSlot(slotAtMs: Long): Boolean =
        trusted.any { e ->
            val atMs = e.glucoseMeasuredAtMs
                ?: if (e.isContextOnly) null else e.occurredAtMs
            atMs != null && e.glucose != null &&
                !e.unconfirmedDraft && e.status != "pending" &&
                (e.kind == EntryKind.GLUCOSE ||
                    e.kind == EntryKind.MEAL) &&
                atMs <= nowMs + 5 * 60000L &&
                !e.label.contains("بعد") &&
                slotAtMs - atMs in -30 * 60000L..45 * 60000L
        }
    fun recentFoodBefore(slotAtMs: Long): Boolean =
        trusted.any { e ->
            e.kind == EntryKind.MEAL && !e.isPostMealCorrection &&
                !e.unconfirmedDraft &&
                e.status != "not_injected" &&
                e.status != "pending" &&
                e.occurredAtMs <= nowMs + 5 * 60000L &&
                slotAtMs - e.occurredAtMs in
                0..twoHourMinutes * 60000L
        }
    val daily = upcomingDailyAlarms(
        effAlarms, effBasalTime, nowMs, nightCheckEnabled,
    ).map { slot ->
        val slotToday = tehranDateKey(slot.atMs) == todayKey
        val satisfied = when (slot.id) {
            "fasting" -> slotToday && (
                loggedGlucoseLabelNearSlot(
                    slot.atMs, "ناشتا / قبل صبحانه", "ناشتا") ||
                    glucoseNearSlot(slot.atMs) ||
                    loggedMealToday(MealKey.BREAKFAST)
                )
            "beforeLunch" -> slotToday && (
                loggedGlucoseLabelNearSlot(
                    slot.atMs, "قبل ناهار", "قبل غذا") ||
                    glucoseNearSlot(slot.atMs) ||
                    loggedMealToday(MealKey.LUNCH) ||
                    recentFoodBefore(slot.atMs)
                )
            "beforeSnack" -> slotToday && (
                loggedGlucoseLabelNearSlot(
                    slot.atMs, "قبل میان‌وعده", "قبل غذا") ||
                    glucoseNearSlot(slot.atMs) ||
                    loggedMealToday(MealKey.SNACK) ||
                    recentFoodBefore(slot.atMs)
                )
            "beforeDinner" -> slotToday && (
                loggedGlucoseLabelNearSlot(
                    slot.atMs, "قبل شام", "قبل غذا") ||
                    glucoseNearSlot(slot.atMs) ||
                    loggedMealToday(MealKey.DINNER) ||
                    recentFoodBefore(slot.atMs)
                )
            "basal" -> slotToday && trusted.any { e ->
                e.kind == EntryKind.BASAL && e.status == "done" &&
                    e.occurredAtMs <= nowMs + 5 * 60000L &&
                    tehranDateKey(e.occurredAtMs) == todayKey
            }
            "bedtime" -> (anchor != null &&
                slot.atMs - anchor.occurredAtMs in
                0..(if (anchor.label == "قبل خواب") 180 else 30) *
                60000L) ||
                bedtimeSlotSatisfiedByFreshReading(
                    trusted, slot.atMs, nowMs,
                )
            /* test49: a 01:35 test is not the 03:00 check. Only a
               reading within an hour before the slot (or after it)
               satisfies the night check. */
            "night" -> trusted.any { e ->
                if (e.unconfirmedDraft || e.status == "pending") {
                    false
                } else {
                    val topMs = if (e.glucose != null &&
                        e.glucose.isFinite() &&
                        (e.kind == EntryKind.GLUCOSE ||
                            e.kind == EntryKind.MEAL)
                    ) {
                        e.glucoseMeasuredAtMs
                            ?: if (e.isContextOnly) null
                            else e.occurredAtMs
                    } else null
                    (listOfNotNull(topMs) +
                        e.readings.filter { it.glucose.isFinite() }
                            .map { it.atMs }).any { atMs ->
                        atMs <= nowMs + 5 * 60000 &&
                            slot.atMs - atMs in
                            -180 * 60000L..60 * 60000L
                    }
                }
            }
            else -> false
        }
        if (satisfied) slot.copy(atMs = slot.atMs + 86400000) else slot
    }
    /* Overdue checks stay in the list with their original due
       time: dropping them here deleted a necessary check the
       moment its minute passed without the app open. The
       platform fires overdue occurrences immediately and keeps
       پیگیری until the domain stops wanting them. */
    /* Medical merge boundaries (bedtime/night/fasting) come
       from RAW settings: a learned routine bedtime must not
       fold away an official two-hour check. */
    val checks = checkAlarms(
        nowMs, alarms, twoHourMinutes, entries, hypoMinutes,
        hypoThreshold, fatProtein, hypoStartedAtMs, ketoneThreshold,
        ketonePersistenceMinutes, nightCheckEnabled, hypoRetestDueMs,
    ).map {
        TimedAlarm(
            it.id, it.titleFa, it.dueAtMs,
            urgent = it.kind == CheckAlarmKind.HYPO_RETEST ||
                it.kind == CheckAlarmKind.KETONE_RECHECK,
            kind = checkKindWire(it.kind),
        )
    }
    // Pending insulin confirmation: remind 15 min after the pending
    // meal was recorded, urgent (never merged away).
    /* test45/test55: a pending correction merged into an injected
       meal/snack, or a plain pending meal/snack already logged
       injected on another phone / the server, is closed — no
       confirm alarm, and the stale-notification sweep then
       cancels its posted notification everywhere. */
    val confirm = if (!alarms.confirmInsulinEnabled) null
    else entries.openPendingMeals()
        .maxByOrNull { it.occurredAtMs }?.let { e ->
        TimedAlarm(
            "confirm-${e.clientMutationId ?: e.id}",
            /* test49: status check only — this alarm may be stale
               (other phone already injected/merged); it must never
               order an injection, standalone included. */
            if (e.dosePurpose != null)
                "اصلاحی هنوز تأیید نشده؛ برنامه را باز کن و بگو " +
                    "زده شده یا نه. دوباره خودکار نزن."
            else "انسولین را زدی؟ تأییدش کن.",
            /* Deferred correction reminds at the chosen time;
               otherwise 15 min after the decision. */
            e.pendingRemindAtMs ?: (e.occurredAtMs + 15 * 60000L),
            urgent = true, kind = "confirmInsulin",
        )
    }
    /* Sol audit: a slot landing tomorrow uses tomorrow's learned
       time (its own day-type), not today's rolled forward. */
    /* Learned times move routine slots only: a stale/hand-built
       map must never move tomorrow's night check or basal. */
    val dailyAdjusted = if (learnedTimesTomorrow.isEmpty()) daily
    else daily.map { slot ->
        val tomorrowTime = if (slot.id in setOf(
                "fasting", "beforeLunch", "beforeSnack",
                "beforeDinner", "bedtime",
            )
        ) learnedTimesTomorrow[slot.id] else null
        if (tomorrowTime == null ||
            tehranDateKey(slot.atMs) == todayKey
        ) slot else {
            val min = timeToMinutes(tomorrowTime)
            if (min == null) slot else {
                var at = tehranSlotMs(slot.atMs, min)
                if (slot.id == "fasting") {
                    at += DoctorDefaults.FASTING_WINDOW_MINUTES * 60000L
                }
                slot.copy(atMs = at)
            }
        }
    }
    return mergeNearbyAlarms(
        dailyAdjusted + checks + listOfNotNull(confirm),
    )
}

/** Alarms due right now (slots + basal + staleness + checks). */
fun dueAlarms(
    nowMs: Long,
    alarms: AlarmSettings,
    basalTime: String,
    twoHourMinutes: Int,
    entries: List<LogEntry>,
    snoozedUntilMs: Map<String, Long> = emptyMap(),
    fatProtein: FatProteinSettings? = null,
    hypoStartedAtMs: Long? = null,
    hypoMinutes: Int = DoctorDefaults.HYPO_MINUTES,
    hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    nightCheckEnabled: Boolean = true,
    ketoneThreshold: Double = DoctorDefaults.KETONE_THRESHOLD,
    ketonePersistenceMinutes: Int =
        DoctorDefaults.KETONE_PERSISTENCE_MINUTES,
    hypoRetestDueMs: Long? = null,
    learnedTimes: Map<String, String> = emptyMap(),
): List<DueAlarm> {
    val (effAlarms, effBasalTime) = applyLearnedRoutineTimes(
        alarms, basalTime, learnedTimes,
    )
    /* Same contract as checkAlarms: deleted/unverified rows neither
       clear a due slot/basal nor count as the last reading. */
    val entries = entries.filter { it.trusted && it.deletedAtMs == null }
    val nowMin = tehranMinutesOfDay(nowMs)
    data class Pending(
        val id: String, val titleFa: String, val action: String,
        val atMs: Long, val urgent: Boolean = false,
        val kind: String = "",
    )
    val due = mutableListOf<Pending>()
    fun push(
        id: String, titleFa: String, action: String,
        atMs: Long = nowMs, urgent: Boolean = false,
        kind: String = "",
    ) {
        /* Sol audit: safety checks can never be snoozed away. */
        val protected = urgent || kind in setOf(
            "night", "basal", "twoHour", "hypoRetest",
            "ketoneRecheck", "confirmInsulin",
        ) || id.split("+").any {
            it.startsWith("hypoRetest:") ||
                it.startsWith("ketoneRecheck:") ||
                it.startsWith("twoHour:") ||
                it == "night" || it == "basal"
        }
        if (!protected && (snoozedUntilMs[id] ?: 0) > nowMs) return
        due += Pending(id, titleFa, action, atMs, urgent, kind)
    }
    fun slotAt(minutes: Int): Long {
        val at = tehranSlotMs(nowMs, minutes)
        /* A 23:30 slot still due at 00:10 belongs to yesterday. */
        return if (minutes > nowMin) at - 86400000 else at
    }
    fun glucoseAfter(minutes: Int, grace: Int = 30): Boolean {
        val elapsed = (nowMin - minutes + 1440) % 1440
        val fromMs = nowMs - (elapsed + grace) * 60000L
        val untilMs = nowMs + 5 * 60000
        fun inRange(ms: Long) = ms in fromMs..untilMs
        return entries.any { e ->
            ((e.kind == EntryKind.GLUCOSE ||
                (e.kind == EntryKind.MEAL && e.glucose != null)) &&
                !e.unconfirmedDraft && e.status != "pending" &&
                (e.glucoseMeasuredAtMs
                    ?: if (e.isContextOnly) null else e.occurredAtMs)
                    ?.let { inRange(it) } == true) ||
                e.readings.any {
                    it.glucose.isFinite() && inRange(it.atMs)
                }
        }
    }

    val slots = listOf(
        arrayOf("fasting", "بازه قند ناشتا و بیداری تمام شد؛ قند ناشتا را بگیر.", "glucose:ناشتا / قبل صبحانه"),
        arrayOf("beforeLunch", "وقت تست قند قبل ناهار است.", "glucose:قبل ناهار"),
        arrayOf("beforeSnack", "وقت تست قند قبل میان‌وعده است.", "glucose:قبل میان‌وعده"),
        arrayOf("beforeDinner", "وقت تست قند قبل شام است.", "glucose:قبل شام"),
        arrayOf("bedtime", "قبل خواب قند را بگیر.", "glucose:قبل خواب"),
        arrayOf("night", "وقت تست قند شب است (طبق برنامه پزشک).", "glucose:۳ بامداد"),
    )
    val slotById = mapOf(
        "fasting" to effAlarms.fasting, "beforeLunch" to effAlarms.beforeLunch,
        "beforeSnack" to effAlarms.beforeSnack,
        "beforeDinner" to effAlarms.beforeDinner,
        "bedtime" to effAlarms.bedtime, "night" to effAlarms.night,
    )
    for ((id, title, action) in slots) {
        val slot = slotById[id]!!
        if (!slot.enabled) continue
        if (id == "night" && !nightCheckEnabled) continue
        val t = timeToMinutes(slot.time) ?: continue
        val elapsed = (nowMin - t + 1440) % 1440
        val inWindow = when (id) {
            "night" -> elapsed < 180
            /* Fasting due only after the wake window ends. */
            "fasting" -> elapsed in
                DoctorDefaults.FASTING_WINDOW_MINUTES until 240
            else -> elapsed < 240
        }
        /* An early labelled bedtime reading (up to 2 h before the
           slot) already satisfies tonight's bedtime slot. */
        val earlyBedtimeDone = id == "bedtime" && (entries.any { e ->
            e.kind == EntryKind.GLUCOSE && !e.isContextOnly &&
                e.glucose != null && e.label == "قبل خواب" &&
                e.occurredAtMs >= slotAt(t) - 120 * 60000 &&
                e.occurredAtMs <= nowMs + 5 * 60000
        } || bedtimeSlotSatisfiedByFreshReading(
            entries, slotAt(t), nowMs,
        ))
        /* Food shortly before a pre-meal slot opens its two-hour
           cycle; no pre-meal due on top of it. */
        val recentFood = id in setOf(
            "beforeLunch", "beforeSnack", "beforeDinner",
        ) && entries.any { e ->
            e.kind == EntryKind.MEAL && !e.isPostMealCorrection &&
                e.status != "not_injected" &&
                e.occurredAtMs <= nowMs + 5 * 60000 &&
                slotAt(t) - e.occurredAtMs in
                0..twoHourMinutes * 60000L
        }
        /* test35: a labelled reading up to 3 h before the slot, or
           any reading up to 90 min before a pre-meal slot, already
           satisfies it (logged pre-lunch glucose re-alarmed at the
           slot because grace was only 30 min and labels were exact). */
        val slotLabels = when (id) {
            "fasting" -> setOf("ناشتا / قبل صبحانه", "ناشتا")
            "beforeLunch" -> setOf("قبل ناهار", "قبل غذا")
            "beforeSnack" -> setOf("قبل میان‌وعده", "قبل غذا")
            "beforeDinner" -> setOf("قبل شام", "قبل غذا")
            "bedtime" -> setOf("قبل خواب")
            "night" -> setOf("۳ بامداد", "چک شب")
            else -> emptySet()
        }
        val earlyLabelledDone = entries.any { e ->
            // Exact slot label: up to 3 h early is family intent.
            // Generic «قبل غذا»: only 90 min, so an earlier meal's
            // reading cannot cancel this slot.
            val windowMin = when {
                e.label.trim() == "قبل غذا" -> 90
                id == "night" -> 60
                else -> 180
            }
            e.kind == EntryKind.GLUCOSE &&
                !e.unconfirmedDraft && e.status != "pending" &&
                e.glucose != null && e.glucose.isFinite() &&
                e.label.trim() in slotLabels &&
                (e.glucoseMeasuredAtMs
                    ?: if (e.isContextOnly) null
                    else e.occurredAtMs)?.let { ms ->
                    ms >= slotAt(t) - windowMin * 60000 &&
                        ms <= nowMs + 5 * 60000
                } == true
        }
        val mealDone = when (id) {
            "fasting" -> MealKey.BREAKFAST
            "beforeLunch" -> MealKey.LUNCH
            "beforeSnack" -> MealKey.SNACK
            "beforeDinner" -> MealKey.DINNER
            else -> null
        }?.let { meal ->
            entries.any { e ->
                e.kind == EntryKind.MEAL && e.meal == meal &&
                    !e.isPostMealCorrection && !e.unconfirmedDraft &&
                    e.status != "not_injected" &&
                    e.status != "pending" &&
                    e.occurredAtMs >= slotAt(t) - 180 * 60000 &&
                    e.occurredAtMs <= nowMs + 5 * 60000
            }
        } ?: false
        if (inWindow && !earlyBedtimeDone && !recentFood &&
            !earlyLabelledDone && !mealDone &&
            !glucoseAfter(t, when (id) {
                "night", "bedtime" -> 60
                "beforeLunch", "beforeSnack", "beforeDinner" -> 45
                else -> 30
            })
        ) {
            push(id, title, action, slotAt(t), kind = id)
        }
    }

    /* A missed basal stays due until the next slot; only a DONE basal
       since (slot - 4 h grace) clears it. Before the first slot of a
       fresh log it stays quiet. */
    val basalMin = timeToMinutes(effBasalTime) ?: 0
    val basalElapsed = (nowMin - basalMin + 1440) % 1440
    val basalSlotMs = slotAt(basalMin)
    if (effAlarms.basalEnabled &&
        (basalElapsed < 720 ||
            entries.any { it.occurredAtMs < basalSlotMs }) &&
        entries.none {
            /* test49: same rule as card/upcoming — DONE basal on
               the slot's Tehran day counts whenever recorded. */
            it.kind == EntryKind.BASAL && it.status == "done" &&
                tehranDateKey(it.occurredAtMs) ==
                    tehranDateKey(basalSlotMs) &&
                it.occurredAtMs <= nowMs + 5 * 60000
        }
    ) {
        push(
            "basal", "انسولین پایه هنوز ثبت نشده است.", "home",
            basalSlotMs, kind = "basal",
        )
    }

    /* Staleness guard: long silence since the last reading in waking
       hours is itself an alarm. */
    val lastReadingMs = entries.maxOfOrNull { e ->
        val candidates = mutableListOf<Long>()
        if ((e.kind == EntryKind.GLUCOSE || e.kind == EntryKind.MEAL) &&
            e.glucose != null
        ) (e.glucoseMeasuredAtMs
            ?: if (e.isContextOnly) null else e.occurredAtMs)
            ?.let { candidates += it }
        e.readings.filter { it.glucose.isFinite() }
            .forEach { candidates += it.atMs }
        candidates.filter { it <= nowMs + 5 * 60000 }.maxOrNull() ?: 0L
    } ?: 0L
    val staleMs = max(
        5 * 3600000L, twoHourMinutes * 60000L + 30 * 60000L,
    )
    val lastEntryMs = entries
        .map { it.occurredAtMs }
        .filter { it <= nowMs + 5 * 60000 }
        .maxOrNull() ?: 0L
    val staleBaseMs = if (lastReadingMs > 0) lastReadingMs else lastEntryMs
    if (alarms.staleGlucoseEnabled && staleBaseMs > 0 &&
        nowMin >= 9 * 60 + 30 && nowMin <= 22 * 60 + 30 &&
        nowMs - staleBaseMs > staleMs
    ) {
        push(
            "staleGlucose",
            "از آخرین تست قند بیشتر از ۵ ساعت گذشته است؛ همین حالا قند را بگیر.",
            "glucose:دیگر", staleBaseMs + staleMs,
            kind = "staleGlucose",
        )
    }

    for (alarm in checkAlarms(
        nowMs, alarms, twoHourMinutes, entries, hypoMinutes,
        hypoThreshold, fatProtein, hypoStartedAtMs, ketoneThreshold,
        ketonePersistenceMinutes, nightCheckEnabled, hypoRetestDueMs,
    )) {
        if (alarm.dueAtMs <= nowMs) {
            push(
                alarm.id, alarm.titleFa, alarm.action, alarm.dueAtMs,
                alarm.kind == CheckAlarmKind.HYPO_RETEST ||
                    alarm.kind == CheckAlarmKind.KETONE_RECHECK,
                kind = checkKindWire(alarm.kind),
            )
        }
    }
    val glucoseDue = due.filter { it.action.startsWith("glucose:") }
    val rest = due.filter { !it.action.startsWith("glucose:") }
    val merged = mergeNearbyAlarms(
        glucoseDue.map {
            TimedAlarm(it.id, it.titleFa, it.atMs, it.urgent)
        },
    ).filter { a ->
        val protected = a.urgent || a.id.split("+").any {
            it.startsWith("hypoRetest:") ||
                it.startsWith("ketoneRecheck:") ||
                it.startsWith("twoHour:") ||
                it == "night" || it == "basal"
        }
        protected ||
            (a.id.split("+").all { (snoozedUntilMs[it] ?: 0) <= nowMs } &&
                (snoozedUntilMs[a.id] ?: 0) <= nowMs)
    }
    val actionById = glucoseDue.flatMap {
        listOf(it.id to it.action, it.id.split("+").first() to it.action)
    }.toMap()
    val kindById = glucoseDue.flatMap {
        listOf(it.id to it.kind, it.id.split("+").first() to it.kind)
    }.toMap()
    val mergedPending = merged.map {
        Pending(
            it.id, it.titleFa,
            actionById[it.id.split("+").first()] ?: "glucose:دیگر",
            it.atMs, it.urgent,
            kind = kindById[it.id.split("+").first()] ?: "check",
        )
    }
    return (rest + mergedPending)
        .sortedBy { it.atMs }
        .map {
            DueAlarm(
                it.id, it.titleFa, it.action,
                atMs = it.atMs, urgent = it.urgent, kind = it.kind,
            )
        }
}

/** Native repeat horizon per check kind (minutes). */
fun nativeCheckHorizonMinutes(kind: CheckAlarmKind): Int = when (kind) {
    CheckAlarmKind.HYPO_RETEST -> 180
    CheckAlarmKind.HIGH_RECHECK -> 720
    else -> 240
}

/** Native repeat times for a check alarm, future repeats only. */
fun nativeCheckRepeatTimesMs(
    dueAtMs: Long, nowMs: Long, repeatMinutes: Int,
    kind: CheckAlarmKind,
): List<Long> {
    val horizonMin = nativeCheckHorizonMinutes(kind)
    val step = max(1, repeatMinutes) * 60000L
    val out = mutableListOf<Long>()
    var at = dueAtMs
    while (at <= dueAtMs + horizonMin * 60000L) {
        if (at > nowMs) out += at
        at += step
    }
    return out
}

/** Repeat slots to reserve per alarm when allocating native IDs. */
fun nativeCheckRepeatCount(
    repeatMinutes: Int, kinds: List<CheckAlarmKind> = emptyList(),
): Int {
    val horizonMin = if (kinds.isNotEmpty()) {
        kinds.maxOf { nativeCheckHorizonMinutes(it) }
    } else 240
    val stepMin = max(1, repeatMinutes)
    return horizonMin / stepMin + 1
}

/* ---------- supplies counted / legacy migration ---------- */

data class SuppliesLite(
    val rapidPens: Double = 0.0,
    val basalPens: Double = 0.0,
    val strips: Double = 0.0,
    val needles: Double = 0.0,
    val lowStrips: Double = 20.0,
    val lowNeedles: Double = 20.0,
    val countedAt: String = "",
)

/** True when low/empty supply warnings are armed. Legacy settings
 *  without countedAt but with entered counts / changed thresholds
 *  prove the manager did count. Fresh install stays unarmed. */
fun suppliesCounted(supplies: SuppliesLite): Boolean {
    if (supplies.countedAt.isNotEmpty()) return true
    val entered = listOf(
        supplies.rapidPens, supplies.basalPens,
        supplies.strips, supplies.needles,
    ).any { it != 0.0 }
    val thresholdChanged = supplies.lowStrips != 20.0 ||
        supplies.lowNeedles != 20.0
    return entered || thresholdChanged
}

/** Rounded repeat step helper kept for parity with settings UI. */
fun repeatMinutesOrDefault(value: Double?): Int =
    if (value != null && value.isFinite()) {
        max(1, value.roundToInt())
    } else 15
