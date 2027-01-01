package ir.ckar.diabetesapp.platform

import kotlin.math.max
import kotlin.math.min

/*
 * Follow-up («پیگیری») policy for medical alarms — pure logic, no
 * Android imports, unit tested.
 *
 * An alarm occurrence is NOT done when it fires. It is done only
 * when the domain layer stops wanting it (the glucose value was
 * entered, basal was recorded, insulin was confirmed, or the
 * doctor-ordered check window itself expired in the domain).
 * Until then the platform re-alerts: first at the due time, then
 * on this schedule. The receiver chain alone is bounded by a
 * per-kind horizon so a dead worker can never nag forever; while
 * the app/worker lives, reconciliation re-derives the occurrence
 * from the log and keeps the chain alive as long as the domain
 * still wants the check — a necessary check is never deleted by
 * the platform, and a completed one is never re-alerted.
 */

/** How long the receiver-only chain keeps re-alerting, per kind. */
fun alarmFollowUpHorizonMinutes(kind: String): Int = when (kind) {
    // Mirrors the domain validity windows in checkAlarms/dueAlarms.
    "hypoRetest" -> 180
    "ketoneRecheck" -> 240
    "twoHour", "lateFatProtein", "sickRecheck" -> 240
    "highRecheck" -> 720
    "basal" -> 720
    // A pending insulin confirmation never expires in the domain;
    // a full day of receiver-only follow-up, then the worker /
    // next app open re-derives it from the pending entry.
    "confirmInsulin" -> 24 * 60
    "staleGlucose" -> 720
    // Daily slots stay due 4 h (night 3 h) in dueAlarms.
    "fasting", "beforeLunch", "beforeSnack", "beforeDinner",
    "bedtime" -> 240
    "night" -> 180
    "test" -> 0
    else -> 240
}

/**
 * Delay before the next re-alert. [attempt] is how many times the
 * occurrence has already fired (1 after the first alert).
 *
 * Urgent kinds keep a short fixed step whatever the family repeat
 * setting says (a 60-minute repeat must never delay a hypo
 * retest). Ordinary checks repeat at the family step three times,
 * then back off (×2, ×4) capped at an hour — still پیگیری until
 * done, without buzzing the watch every few minutes for hours.
 */
fun alarmFollowUpDelayMinutes(
    kind: String, attempt: Int, repeatMinutes: Int,
): Int {
    val repeat = repeatMinutes.coerceIn(1, 120)
    return when (kind) {
        "hypoRetest" -> min(repeat, 15)
        "ketoneRecheck", "confirmInsulin" -> min(repeat, 30)
        else -> when {
            attempt <= 3 -> repeat
            attempt == 4 -> min(repeat * 2, 60)
            else -> min(repeat * 4, 60)
        }
    }
}

/**
 * Next re-alert time after a firing at [firedAtMs], or null when
 * the receiver chain ends (test alarm, or past the horizon). The
 * domain may still re-arm the occurrence on the next refresh if
 * the check is genuinely still due.
 */
fun nextAlarmFollowUpMs(
    kind: String,
    dueAtMs: Long,
    firedAtMs: Long,
    attempt: Int,
    repeatMinutes: Int,
): Long? {
    val horizon = alarmFollowUpHorizonMinutes(kind)
    if (horizon <= 0) return null
    val next = firedAtMs +
        alarmFollowUpDelayMinutes(kind, attempt, repeatMinutes) * 60000L
    return if (next <= dueAtMs + horizon * 60000L) next else null
}

/** Stable occurrence identity: leader check + its due time. */
fun alarmOccurrenceId(leaderBaseId: String, dueAtMs: Long): String =
    "$leaderBaseId@$dueAtMs"

/** What reconciliation decided for one occurrence. */
data class AlarmReconcilePlan(
    /** Existing occurrences to cancel (done / superseded). */
    val cancelIds: List<String>,
    /** Occurrences to (re)schedule at their stored trigger. */
    val schedule: List<ScheduledAlarm>,
)

/**
 * Reconcile the persisted registry against what the domain wants
 * now. Pure: the caller performs the AlarmManager / notification
 * side effects.
 *
 * Rules that protect the family from both failure modes:
 * - wanted + already fired + follow-up still in the future:
 *   keep the chain exactly as it is (metadata refreshed, trigger
 *   and attempt preserved) — a refresh must never reset the
 *   پیگیری clock or re-alert a check that is already alerting.
 * - wanted + overdue + never fired: fire immediately.
 * - wanted + chain exhausted but domain still wants it: re-arm
 *   one capped step out instead of deleting a necessary check.
 * - not wanted any more: cancel (the caller also dismisses the
 *   notification) — a completed check never alerts again.
 * - the manual test alarm is managed elsewhere and never
 *   cancelled here.
 */
fun reconcileAlarms(
    wanted: List<ScheduledAlarm>,
    existing: List<ScheduledAlarm>,
    nowMs: Long,
): AlarmReconcilePlan {
    val wantedById = wanted.associateBy { it.id }
    val existingById = existing.associateBy { it.id }
    val cancel = existing
        .filter { it.id !in wantedById && it.kind != "test" }
        .map { it.id }
    val schedule = wanted.map { want ->
        val have = existingById[want.id]
        when {
            have == null -> want.copy(
                triggerAtMillis = max(want.dueAtMs, nowMs + 3_000),
                attempt = 0,
            )
            have.attempt > 0 && have.triggerAtMillis > nowMs ->
                // Mid-پیگیری: preserve trigger + attempt, refresh
                // title/body/settings from the domain.
                want.copy(
                    triggerAtMillis = have.triggerAtMillis,
                    attempt = have.attempt,
                )
            have.attempt > 0 -> {
                // Follow-up time already passed without firing
                // (phone off / Doze): fire now, keep counting.
                want.copy(
                    triggerAtMillis = nowMs + 3_000,
                    attempt = have.attempt,
                )
            }
            else -> want.copy(
                triggerAtMillis = max(want.dueAtMs, nowMs + 3_000),
                attempt = 0,
            )
        }
    }
    return AlarmReconcilePlan(cancel, schedule)
}

/**
 * test26/C11: safety alarms fire IMMEDIATELY, never behind a network
 * sync. Hypo recheck and ketone recheck are time-critical; a
 * slow/offline sync (15 s + 15 s timeouts, beyond the ~10 s
 * BroadcastReceiver budget) must not delay or swallow them.
 * Sync/reconcile runs after firing and dismisses the alert if
 * another phone already completed the check.
 *
 * test55: insulin confirmation is safety-class for پیگیری, but
 * NOT immediate-fire. It is a 15-minute-after reminder asking
 * about a dose that may already be logged injected on the server
 * / another phone: firing before
 * the pull rang «انسولین را زدی؟» on every phone first and only
 * dismissed it after sync. A confirm-only occurrence therefore
 * takes the bounded pre-fire pull (<=3 s, fail-safe: timeout or
 * offline still fires); hypo/ketone merged into the same
 * occurrence keep it immediate.
 */
val SAFETY_ALARM_KINDS = setOf("hypoRetest", "ketoneRecheck", "confirmInsulin")

val IMMEDIATE_ALARM_KINDS = setOf("hypoRetest", "ketoneRecheck")

fun isSafetyAlarm(
    kind: String,
    urgent: Boolean = false,
    actionKinds: List<String> = emptyList(),
): Boolean =
    kind in SAFETY_ALARM_KINDS ||
        actionKinds.any { it in SAFETY_ALARM_KINDS } ||
        (urgent && kind != "test")

/** Fire now, sync after. Confirm-insulin alone is excluded. */
fun isImmediateAlarm(
    kind: String,
    urgent: Boolean = false,
    actionKinds: List<String> = emptyList(),
): Boolean =
    kind in IMMEDIATE_ALARM_KINDS ||
        actionKinds.any { it in IMMEDIATE_ALARM_KINDS } ||
        (urgent && kind != "test" && kind != "confirmInsulin" &&
            actionKinds.none { it == "confirmInsulin" })

/** Non-urgent reminders may pre-check the server, briefly. */
const val NON_URGENT_PRE_FIRE_SYNC_TIMEOUT_MS = 3_000L

/**
 * test26 stale-notification sweep: active alarm notifications whose
 * occurrence is no longer wanted (completed on this or another
 * phone, superseded, window expired) must be cancelled on every
 * refresh — i.e. after every glucose entry and every sync. The
 * manual test alarm is never swept. Witnessed defect: 14:35 and
 * 17:39 notifications still visible at 19:41.
 */
fun staleAlarmNotificationTags(
    activeTags: List<String?>,
    wantedIds: Set<String>,
): List<String> = activeTags.filterNotNull().filter { tag ->
    tag != "test-alarm" && tag !in wantedIds
}

/**
 * test28: notifications posted by older builds used a hash id and
 * NO tag, so the tag sweep never saw them and they sat in the
 * shade for hours (14:35 / 17:39 still visible at 22:19). Any
 * active notification on an alarm channel that is not a wanted
 * occurrence is stale, whatever id/tag shape it has.
 */
fun isStaleAlarmNotification(
    id: Int, tag: String?, channelId: String?,
    wantedIds: Set<String>, notificationId: Int,
    postTimeMs: Long = 0L, nowMs: Long = 0L,
): Boolean {
    if (tag == "test-alarm") return false
    /* test55: family/update notifications have their own
       lifecycle (read receipt / installed version); the alarm
       sweep must never cancel them. */
    if (id == 1003 || id == 1004 ||
        tag?.startsWith("family-") == true || tag == "app-update"
    ) return false
    // test34: one-shot advice (id 1002, tag advice-*) lives on an
    // alarm channel but is not an alarm occurrence; the sweep used
    // to cancel it on the first refresh. It expires by age only.
    if (id == 1002 || tag?.startsWith("advice-") == true) {
        return postTimeMs > 0 && nowMs > 0 &&
            isStaleAdviceNotification(postTimeMs, nowMs)
    }
    if (id == notificationId && tag != null && tag in wantedIds) {
        return false
    }
    /* test55: the confirm channel was missing here — a legacy
       hash-id «انسولین را زدی؟» notification (no occurrence tag)
       was never swept and sat in the shade after the dose was
       logged on the server. */
    val alarmChannel = channelId?.startsWith("alarms") == true ||
        channelId?.startsWith("hypo") == true ||
        channelId?.startsWith("confirm") == true ||
        channelId?.contains("alarm") == true
    return alarmChannel || id == notificationId
}

/** One-shot advice notifications older than this are stale. */
const val ADVICE_NOTIFICATION_MAX_AGE_MS = 90 * 60_000L

fun isStaleAdviceNotification(postTimeMs: Long, nowMs: Long): Boolean =
    nowMs - postTimeMs > ADVICE_NOTIFICATION_MAX_AGE_MS
