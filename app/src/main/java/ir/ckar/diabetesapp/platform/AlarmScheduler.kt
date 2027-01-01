package ir.ckar.diabetesapp.platform

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import ir.ckar.diabetesapp.MainActivity
import org.json.JSONArray
import org.json.JSONObject

/**
 * One alarm occurrence. [id] is occurrence-scoped
 * («leaderBaseId@dueAtMs») so tomorrow's basal can never be
 * confused with today's, and completing today's check cancels
 * exactly today's پیگیری chain and notification.
 *
 * [triggerAtMillis] is the NEXT firing (due time first, then each
 * follow-up); [dueAtMs] never moves. [attempt] counts firings so
 * far. The registry is persisted (commit) before every
 * AlarmManager call: a kill/reboot right after scheduling must
 * not lose a medical alarm.
 */
data class ScheduledAlarm(
    val id: String,
    val kind: String,           // basal/twoHour/hypoRetest/confirmInsulin/...
    val triggerAtMillis: Long,
    val titleFa: String,
    val bodyFa: String,
    val destination: String,    // Destination.name to open on tap
    val dueAtMs: Long = triggerAtMillis,
    /** All domain check ids merged into this occurrence. */
    val baseIds: List<String> = listOf(id),
    /** Action kinds for notification buttons (glucose/basal/...). */
    val actionKinds: List<String> = listOf(kind),
    val urgent: Boolean = false,
    val repeatMinutes: Int = 15,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    val bypassSilentDnd: Boolean = true,
    val attempt: Int = 0,
)

object AlarmScheduler {
    /* test48: every registry load-modify-save and every
       cancel-vs-fire decision is serialized on this lock. A sync
       cancelling an occurrence while its receiver fires can no
       longer be overwritten by the receiver's stale copy, and two
       concurrent updates cannot erase each other. */
    private val lock = Any()
    private const val PREFS = "platform_alarms"
    private const val KEY = "registry_json"
    private const val TOMBSTONE_KEY = "cancelled_json"
    const val EXTRA_ID = "alarm_id"
    const val EXTRA_KIND = "alarm_kind"
    const val EXTRA_TITLE = "alarm_title"
    const val EXTRA_BODY = "alarm_body"
    const val EXTRA_DESTINATION = "destination"
    const val EXTRA_DUE_AT = "alarm_due_at"
    const val EXTRA_BASE_IDS = "alarm_base_ids"
    const val EXTRA_ACTION_KINDS = "alarm_action_kinds"
    const val EXTRA_URGENT = "alarm_urgent"
    const val EXTRA_REPEAT = "alarm_repeat"
    const val EXTRA_SOUND = "alarm_sound"
    const val EXTRA_VIBRATE = "alarm_vibrate"
    const val EXTRA_BYPASS_DND = "alarm_bypass_dnd"
    const val EXTRA_ATTEMPT = "alarm_attempt"

    /** Notification identity: tag = occurrence id. */
    const val NOTIFICATION_ID = 1001

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java)
            ?: return false
        return am.canScheduleExactAlarms()
    }

    /**
     * Arm one occurrence. Medical alarms use setAlarmClock when
     * exact alarms are granted: it is the strongest delivery the
     * platform offers (exempt from Doze/app-standby deferral) and
     * the status-bar alarm icon honestly shows the next check.
     * Without the grant we degrade exact → inexact, never drop.
     * Returns true when delivery is exact.
     */
    fun schedule(context: Context, alarm: ScheduledAlarm): Boolean {
        synchronized(lock) {
        NotificationChannels.ensure(context)
        val am = context.getSystemService(AlarmManager::class.java)
            ?: return false
        save(context, load(context).filter { it.id != alarm.id } + alarm)
        saveTombstones(
            context, loadTombstones(context).filter { it != alarm.id },
        )
        val pending = pendingIntent(context, alarm)
        val exact = canScheduleExact(context)
        return try {
            when {
                exact && alarm.kind != "test" -> {
                    val show = PendingIntent.getActivity(
                        context, alarm.id.hashCode() xor 0x5eed,
                        Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(EXTRA_DESTINATION, alarm.destination)
                            putExtra(EXTRA_ID, alarm.id)
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or
                            PendingIntent.FLAG_IMMUTABLE,
                    )
                    am.setAlarmClock(
                        AlarmManager.AlarmClockInfo(
                            alarm.triggerAtMillis, show),
                        pending,
                    )
                    true
                }
                exact -> {
                    am.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        alarm.triggerAtMillis, pending)
                    true
                }
                else -> {
                    am.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        alarm.triggerAtMillis, pending)
                    false
                }
            }
        } catch (e: SecurityException) {
            // Exact permission revoked between check and set:
            // inexact fallback, never crash, never silently drop.
            runCatching {
                am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    alarm.triggerAtMillis, pending)
            }
            false
        }
            }
    }

    /**
     * Cancel an occurrence AND dismiss its notification: once the
     * value is entered / insulin confirmed, no stale alert may
     * stay on the phone or the watch.
     */
    fun cancel(context: Context, id: String) {
        synchronized(lock) {
        val am = context.getSystemService(AlarmManager::class.java)
        val existing = load(context).firstOrNull { it.id == id }
            ?: ScheduledAlarm(id, "", 0, "", "", "HOME")
        if (am != null) am.cancel(pendingIntent(context, existing))
        save(context, load(context).filter { it.id != id })
        /* Tombstone: a broadcast already queued when this cancel
           landed (e.g. completion synced from another phone)
           must not resurrect from intent extras. Scheduling the
           same occurrence again clears its tombstone. */
        saveTombstones(
            context,
            (loadTombstones(context) + id).takeLast(64),
        )
        dismissNotification(context, id)
            }
    }

    fun dismissNotification(context: Context, id: String) {
        val manager = context.getSystemService(
            NotificationManager::class.java) ?: return
        manager.cancel(id, NOTIFICATION_ID)
        // Pre-occurrence-identity builds used notify(id.hashCode()).
        manager.cancel(id.hashCode())
    }

    /**
     * test26: sweep the shade itself, not only the registry. An
     * orphan notification (registry entry already gone, occurrence
     * completed on another phone, advice from hours ago) is
     * cancelled here; called on every scheduleAlarms, which runs
     * after every glucose entry and every sync.
     */
    fun dismissStaleNotifications(
        context: Context, wantedIds: Set<String>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        synchronized(lock) {
        val manager = context.getSystemService(
            NotificationManager::class.java) ?: return
        val active = runCatching { manager.activeNotifications }
            .getOrNull() ?: return
        for (n in active) {
            when {
                isStaleAlarmNotification(
                    n.id, n.tag, n.notification.channelId,
                    wantedIds, NOTIFICATION_ID, n.postTime, nowMs,
                ) -> manager.cancel(n.tag, n.id)
                n.id == 1002 &&
                    isStaleAdviceNotification(n.postTime, nowMs) ->
                    manager.cancel(n.tag, n.id)
            }
        }
            }
    }

    fun cancelKind(context: Context, kind: String) {
        synchronized(lock) {
        load(context).filter { it.kind == kind }
            .forEach { cancel(context, it.id) }
            }
    }

    /**
     * Re-arm after boot / app update / clock change. Missed
     * occurrences (phone off, late unlock) fire immediately with
     * a «دیر شده» title and their پیگیری chain continues — never
     * silently deleted. Occurrences missed by more than 12 h are
     * left to domain reconciliation (the worker re-derives what
     * is still due from the log); their stale notification, if
     * any, is dismissed so it cannot pretend to be current.
     */
    fun rescheduleAll(context: Context) {
        synchronized(lock) {
        val now = System.currentTimeMillis()
        val all = load(context)
        val missed = all.filter {
            it.triggerAtMillis in (now - 12 * 3600_000)..now
        }
        val future = all.filter { it.triggerAtMillis > now }
        val ancient = all.filter {
            it.triggerAtMillis < now - 12 * 3600_000
        }
        save(context, future)
        ancient.forEach { dismissNotification(context, it.id) }
        missed.forEach { a ->
            schedule(context, a.copy(
                triggerAtMillis = now + 5_000,
                titleFa = if (a.titleFa.startsWith("دیر شده: ")) {
                    a.titleFa
                } else {
                    "دیر شده: " + a.titleFa
                },
            ))
        }
        future.forEach { schedule(context, it) }
            }
    }

    fun scheduled(context: Context): List<ScheduledAlarm> =
        synchronized(lock) { load(context) }

    /** Persist without arming AlarmManager (chain exhausted; the
     *  occurrence stays known so boot/worker reconciliation can
     *  re-derive it instead of forgetting a necessary check). */
    fun remember(context: Context, alarm: ScheduledAlarm) {
        synchronized(lock) {
        save(context, load(context).filter { it.id != alarm.id } + alarm)
            }
    }

    fun byId(context: Context, id: String): ScheduledAlarm? =
        synchronized(lock) { load(context).firstOrNull { it.id == id } }

    /** True when this occurrence was explicitly cancelled (its
       registry entry is gone because it completed, not lost). */
    fun wasCancelled(context: Context, id: String): Boolean =
        synchronized(lock) { id in loadTombstones(context) }

    private fun loadTombstones(context: Context): List<String> =
        runCatching {
            val raw = context.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE,
            ).getString(TOMBSTONE_KEY, null) ?: return emptyList()
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it) }
                .filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())

    private fun saveTombstones(context: Context, ids: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(TOMBSTONE_KEY, JSONArray(ids).toString())
            .commit()
    }

    /** Post an action-reply repost only if the occurrence is
       still current: a sync cancel between the receiver's read
       and this post wins, atomically under the registry lock. */
    fun postIfCurrent(
        context: Context, expected: ScheduledAlarm,
        errorFa: String? = null,
    ): Boolean = synchronized(lock) {
        val current = load(context).firstOrNull { it.id == expected.id }
            ?: return@synchronized false
        if (current.attempt != expected.attempt ||
            current.dueAtMs != expected.dueAtMs
        ) return@synchronized false
        AlarmNotifications.post(context, current, errorFa)
        true
    }

    /** test48: atomically claim one firing and post it. If a sync
     *  cancelled (or superseded) the occurrence after the receiver
     *  read it, nothing posts and no follow-up is armed from the
     *  stale copy. Posting inside the lock means a concurrent
     *  cancel either runs first (no post) or after (dismisses the
     *  posted notification) — never in between. */
    fun claimAndPost(
        context: Context, expected: ScheduledAlarm,
    ): ScheduledAlarm? = synchronized(lock) {
        val current = load(context).firstOrNull { it.id == expected.id }
            ?: return@synchronized null
        if (current.attempt != expected.attempt ||
            current.dueAtMs != expected.dueAtMs
        ) return@synchronized null
        val fired = current.copy(attempt = current.attempt + 1)
        save(context, load(context).filter { it.id != fired.id } + fired)
        AlarmNotifications.post(context, fired)
        fired
    }

    /** Arm the follow-up only if this firing is still current. */
    fun scheduleIfCurrent(
        context: Context, fired: ScheduledAlarm, triggerAtMillis: Long,
    ): Boolean = synchronized(lock) {
        val current = load(context).firstOrNull { it.id == fired.id }
        if (current == null || current.attempt != fired.attempt) {
            return@synchronized false
        }
        schedule(context, fired.copy(triggerAtMillis = triggerAtMillis))
        true
    }

    fun rememberIfCurrent(
        context: Context, fired: ScheduledAlarm,
    ): Boolean = synchronized(lock) {
        val current = load(context).firstOrNull { it.id == fired.id }
        if (current == null || current.attempt != fired.attempt) {
            return@synchronized false
        }
        remember(context, fired)
        true
    }

    /** test48: cancel every one-shot advice notification (the
     *  advice was superseded by a newer reading / dismissed). */
    fun dismissAdviceNotifications(context: Context) {
        val manager = context.getSystemService(
            NotificationManager::class.java) ?: return
        val active = runCatching { manager.activeNotifications }
            .getOrNull() ?: return
        for (n in active) {
            if (n.id == 1002 || n.tag?.startsWith("advice-") == true) {
                manager.cancel(n.tag, n.id)
            }
        }
    }

    private fun pendingIntent(
        context: Context, alarm: ScheduledAlarm,
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = "ir.ckar.diabetesapp.action.ALARM"
            data = Uri.parse(
                "diabetes-alarm:///" + Uri.encode(alarm.id))
            putExtra(EXTRA_ID, alarm.id)
            putExtra(EXTRA_KIND, alarm.kind)
            putExtra(EXTRA_TITLE, alarm.titleFa)
            putExtra(EXTRA_BODY, alarm.bodyFa)
            putExtra(EXTRA_DESTINATION, alarm.destination)
            putExtra(EXTRA_DUE_AT, alarm.dueAtMs)
            putStringArrayListExtra(
                EXTRA_BASE_IDS, ArrayList(alarm.baseIds))
            putStringArrayListExtra(
                EXTRA_ACTION_KINDS, ArrayList(alarm.actionKinds))
            putExtra(EXTRA_URGENT, alarm.urgent)
            putExtra(EXTRA_REPEAT, alarm.repeatMinutes)
            putExtra(EXTRA_SOUND, alarm.sound)
            putExtra(EXTRA_VIBRATE, alarm.vibrate)
            putExtra(EXTRA_BYPASS_DND, alarm.bypassSilentDnd)
            putExtra(EXTRA_ATTEMPT, alarm.attempt)
        }
        return PendingIntent.getBroadcast(
            context, alarm.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun load(context: Context): List<ScheduledAlarm> {
        val raw = context.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                runCatching {
                    val o = arr.getJSONObject(i)
                    fun strings(key: String): List<String> {
                        val a = o.optJSONArray(key) ?: return emptyList()
                        return (0 until a.length()).map { a.getString(it) }
                    }
                    ScheduledAlarm(
                        id = o.getString("id"),
                        kind = o.getString("kind"),
                        triggerAtMillis = o.getLong("at"),
                        titleFa = o.getString("title"),
                        bodyFa = o.getString("body"),
                        destination = o.getString("dest"),
                        // Old registries have no due/attempt: the
                        // trigger was the due time, never fired.
                        dueAtMs = o.optLong("due", o.getLong("at")),
                        baseIds = strings("baseIds").ifEmpty {
                            listOf(o.getString("id"))
                        },
                        actionKinds = strings("actionKinds").ifEmpty {
                            listOf(o.getString("kind"))
                        },
                        urgent = o.optBoolean("urgent", false),
                        repeatMinutes = o.optInt("repeat", 15),
                        sound = o.optBoolean("sound", true),
                        vibrate = o.optBoolean("vibrate", true),
                        bypassSilentDnd = o.optBoolean("bypassDnd", true),
                        attempt = o.optInt("attempt", 0),
                    )
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, alarms: List<ScheduledAlarm>) {
        val arr = JSONArray()
        alarms.forEach { a ->
            arr.put(JSONObject().apply {
                put("id", a.id); put("kind", a.kind)
                put("at", a.triggerAtMillis)
                put("title", a.titleFa); put("body", a.bodyFa)
                put("dest", a.destination)
                put("due", a.dueAtMs)
                put("baseIds", JSONArray(a.baseIds))
                put("actionKinds", JSONArray(a.actionKinds))
                put("urgent", a.urgent)
                put("repeat", a.repeatMinutes)
                put("sound", a.sound); put("vibrate", a.vibrate)
                put("bypassDnd", a.bypassSilentDnd)
                put("attempt", a.attempt)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).commit()
    }
}
