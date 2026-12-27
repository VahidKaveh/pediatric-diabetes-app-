package ir.ckar.diabetesapp.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/**
 * Exact alarms with a persisted registry, so BootReceiver / time-change
 * can restore every future alarm after reboot without the data layer.
 * The domain layer decides WHAT and WHEN; this class only delivers.
 */
data class ScheduledAlarm(
    val id: String,
    val kind: String,           // basal/twoHour/bedtime/night/hypoRetest/confirmInsulin/...
    val triggerAtMillis: Long,
    val titleFa: String,
    val bodyFa: String,
    val destination: String,    // Destination.name to open on tap
)

object AlarmScheduler {
    private const val PREFS = "platform_alarms"
    private const val KEY = "registry_json"
    const val EXTRA_ID = "alarm_id"
    const val EXTRA_KIND = "alarm_kind"
    const val EXTRA_TITLE = "alarm_title"
    const val EXTRA_BODY = "alarm_body"
    const val EXTRA_DESTINATION = "destination"

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }

    /** Returns true when an exact alarm was set, false on inexact fallback. */
    fun schedule(context: Context, alarm: ScheduledAlarm): Boolean {
        NotificationChannels.ensure(context)
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        // Persist first (commit): a kill/reboot right after scheduling
        // must not lose a medical alarm from the registry.
        save(context, load(context).filter { it.id != alarm.id } + alarm)
        val pending = pendingIntent(context, alarm)
        return try {
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, alarm.triggerAtMillis, pending)
                true
            } else {
                am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, alarm.triggerAtMillis, pending)
                false
            }
        } catch (e: SecurityException) {
            // Exact permission revoked between check and set: inexact
            // fallback, never crash, never silently drop.
            runCatching {
                am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, alarm.triggerAtMillis, pending)
            }
            false
        }
    }

    fun cancel(context: Context, id: String) {
        val am = context.getSystemService(AlarmManager::class.java)
        val existing = load(context).firstOrNull { it.id == id }
            ?: ScheduledAlarm(id, "", 0, "", "", "HOME")
        if (am != null) am.cancel(pendingIntent(context, existing))
        save(context, load(context).filter { it.id != id })
    }

    fun cancelKind(context: Context, kind: String) {
        load(context).filter { it.kind == kind }.forEach { cancel(context, it.id) }
    }

    /** Re-arm all future alarms (boot, app update, clock/timezone change). */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        val all = load(context)
        // Missed medical alarms (phone off / late unlock) are delivered
        // late with a clear title, never silently deleted. Window 12h.
        val missed = all.filter {
            it.triggerAtMillis in (now - 12 * 3600_000)..now
        }
        val future = all.filter { it.triggerAtMillis > now }
        save(context, future)
        missed.forEach { a ->
            // Distinct :late id/kind so the next refreshAll (which
            // cancels domain alarms not in its wanted set) cannot
            // cancel this late delivery before it fires.
            schedule(context, a.copy(
                id = a.id + ":late",
                kind = a.kind + ":late",
                triggerAtMillis = now + 5_000,
                titleFa = "دیر شده: " + a.titleFa,
            ))
        }
        future.forEach { schedule(context, it) }
    }

    fun scheduled(context: Context): List<ScheduledAlarm> = load(context)

    private fun pendingIntent(context: Context, alarm: ScheduledAlarm): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = "ir.ckar.diabetesapp.action.ALARM"
            data = Uri.parse("diabetes-alarm:///" + Uri.encode(alarm.id))
            putExtra(EXTRA_ID, alarm.id)
            putExtra(EXTRA_KIND, alarm.kind)
            putExtra(EXTRA_TITLE, alarm.titleFa)
            putExtra(EXTRA_BODY, alarm.bodyFa)
            putExtra(EXTRA_DESTINATION, alarm.destination)
        }
        return PendingIntent.getBroadcast(
            context, alarm.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun load(context: Context): List<ScheduledAlarm> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                runCatching {
                    val o = arr.getJSONObject(i)
                    ScheduledAlarm(
                        id = o.getString("id"), kind = o.getString("kind"),
                        triggerAtMillis = o.getLong("at"),
                        titleFa = o.getString("title"),
                        bodyFa = o.getString("body"),
                        destination = o.getString("dest"),
                    )
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, alarms: List<ScheduledAlarm>) {
        val arr = JSONArray()
        alarms.forEach { a ->
            arr.put(JSONObject().apply {
                put("id", a.id); put("kind", a.kind); put("at", a.triggerAtMillis)
                put("title", a.titleFa); put("body", a.bodyFa); put("dest", a.destination)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).commit()
    }
}
