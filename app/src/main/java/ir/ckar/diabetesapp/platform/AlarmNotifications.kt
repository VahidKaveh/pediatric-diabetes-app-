package ir.ckar.diabetesapp.platform

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import ir.ckar.diabetesapp.MainActivity

/*
 * Alarm notification construction, shared by the firing receiver
 * and the action receiver (invalid-value repost).
 *
 * Phone-away behaviour:
 * - HIGH-importance channel with alarm-usage sound + vibration
 *   (family sound/vibrate settings pick the channel variant).
 * - Full-screen intent when the platform grants it (first alert
 *   and every urgent repeat); otherwise heads-up. The same
 *   PendingIntent is the tap target.
 * - Ongoing + not auto-cancelled while پیگیری continues: the
 *   alert stays until the value is entered / insulin confirmed
 *   (reconciliation then dismisses it) — swiping it away only
 *   brings the next follow-up sooner (deleteIntent).
 * - Every follow-up re-alerts (onlyAlertOnce = false): updating
 *   the same notification must buzz the phone and the watch
 *   again, not silently edit the shade entry.
 *
 * Watch behaviour: nothing here is local-only, so the
 * notification bridges from the phone to a paired Wear OS watch
 * through the phone's notification service. Actions are added
 * both to the notification (phone shade, max 3 shown) and to a
 * WearableExtender (watch), including a RemoteInput glucose
 * entry that can be answered from the watch itself.
 */
object AlarmNotifications {
    const val ACTION_GLUCOSE_INPUT =
        "ir.ckar.diabetesapp.action.GLUCOSE_INPUT"
    const val ACTION_CONFIRM =
        "ir.ckar.diabetesapp.action.CONFIRM_INSULIN"
    const val ACTION_DISMISSED =
        "ir.ckar.diabetesapp.action.ALARM_DISMISSED"
    const val EXTRA_CHOICE = "confirm_choice"
    const val EXTRA_HYPO = "glucose_hypo"
    const val REMOTE_INPUT_GLUCOSE = "glucose_value"
    const val ACTION_UPDATE_DISMISSED =
        "ir.ckar.diabetesapp.action.UPDATE_NOTICE_DISMISSED"
    const val EXTRA_UPDATE_VERSION = "update_version_code"

    fun post(context: Context, alarm: ScheduledAlarm, errorFa: String? = null) {
        /* test28: a follow-up past its horizon is stale; never
           (re)post it as if current. */
        if (alarm.kind != "test" && errorFa == null &&
            System.currentTimeMillis() > alarm.dueAtMs +
            alarmFollowUpHorizonMinutes(alarm.kind) * 60_000L
        ) {
            AlarmScheduler.dismissNotification(context, alarm.id)
            return
        }
        NotificationChannels.ensure(context)
        val channel = NotificationChannels.channelForKind(
            alarm.kind, alarm.sound, alarm.vibrate,
            alarm.bypassSilentDnd)
        val followUp = alarm.kind != "test"
        val title = when {
            errorFa != null -> alarm.titleFa
            alarm.attempt > 1 && !alarm.titleFa.startsWith("یادآوری دوباره:") ->
                "یادآوری دوباره: " + alarm.titleFa
            else -> alarm.titleFa
        }
        val body = errorFa ?: alarm.bodyFa

        val openPending = openPendingIntent(context, alarm)
        val publicVersion = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("یادآوری قند")
            .setContentText("برنامه را باز کن.")
            .build()

        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(openPending)
            .setAutoCancel(!followUp)
            .setOngoing(followUp)
            .setOnlyAlertOnce(false)
            .setWhen(alarm.dueAtMs)
            .setShowWhen(true)
            .setDeleteIntent(dismissedPendingIntent(context, alarm))
        /* test26: even if the app never runs again, the alert
           expires at the end of its follow-up horizon instead of
           sitting in the shade for hours as if current. */
        if (followUp) {
            val horizonMs = alarmFollowUpHorizonMinutes(alarm.kind) *
                60_000L
            val remainingMs = alarm.dueAtMs + horizonMs -
                System.currentTimeMillis()
            if (remainingMs > 0) builder.setTimeoutAfter(remainingMs)
        }

        // Full-screen only where the platform grants it; otherwise
        // this degrades to a heads-up notification. Ordinary
        // repeats stay heads-up so the screen is not hijacked
        // every few minutes; urgent repeats keep waking it.
        if (followUp && (alarm.attempt <= 1 || alarm.urgent) &&
            canUseFullScreenIntent(context)
        ) {
            builder.setFullScreenIntent(openPending, true)
        }

        val actions = actions(context, alarm, openPending)
        actions.take(3).forEach { builder.addAction(it) }
        if (actions.isNotEmpty()) {
            val wearable = NotificationCompat.WearableExtender()
            actions.forEach { wearable.addAction(it) }
            builder.extend(wearable)
        }

        val manager = context.getSystemService(
            NotificationManager::class.java) ?: return
        manager.notify(
            alarm.id, AlarmScheduler.NOTIFICATION_ID, builder.build())
    }

    /**
     * One-shot high-importance advice after a watch/shade entry
     * (correction due, still low, ketone step). Bridges to the
     * watch like alarm notifications; tapping opens the exact
     * screen that carries the instruction.
     */
    fun postAdvice(
        context: Context, titleFa: String, bodyFa: String,
        destination: String,
        sound: Boolean = true, vibrate: Boolean = true,
        bypassSilentDnd: Boolean = true,
    ) {
        NotificationChannels.ensure(context)
        val channel = NotificationChannels.channelForKind(
            if (destination == "HYPO") "hypoRetest" else "twoHour",
            sound, vibrate, bypassSilentDnd,
        )
        val openIntent = Intent(context, MainActivity::class.java)
            .apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(AlarmScheduler.EXTRA_DESTINATION, destination)
                data = Uri.parse("diabetes-advice:///$destination")
            }
        val openPending = PendingIntent.getActivity(
            context, destination.hashCode() xor 0xad, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val publicVersion = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("یادآوری قند")
            .setContentText("برنامه را باز کن.")
            .build()
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(titleFa)
            .setContentText(bodyFa)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyFa))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setTimeoutAfter(ADVICE_NOTIFICATION_MAX_AGE_MS)
        val openAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_view, "باز کن",
            openPending,
        ).build()
        builder.addAction(openAction)
        builder.extend(
            NotificationCompat.WearableExtender()
                .addAction(openAction))
        context.getSystemService(NotificationManager::class.java)
            ?.notify("advice-$destination", 1002, builder.build())
    }

    /**
     * Family message heads-up. Own channel and unique id per
     * message, no timeout: it stays until seen or tapped, even
     * when the app was closed and the background sync found it.
     */
    fun postFamilyMessage(
        context: Context, messageId: String,
        titleFa: String, bodyFa: String,
    ) {
        NotificationChannels.ensure(context)
        val openIntent = Intent(context, MainActivity::class.java)
            .apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(AlarmScheduler.EXTRA_DESTINATION, "HOME")
                data = Uri.parse("diabetes-family:///$messageId")
            }
        val openPending = PendingIntent.getActivity(
            context, messageId.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val publicVersion = NotificationCompat.Builder(
            context, NotificationChannels.FAMILY)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("پیام خانواده")
            .setContentText("برنامه را باز کن.")
            .build()
        val notification = NotificationCompat.Builder(
            context, NotificationChannels.FAMILY)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(titleFa)
            .setContentText(bodyFa)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyFa))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java)
            ?.notify("family-$messageId", 1003, notification)
    }

    /** test51: "new version available" — one notification, tap
     *  opens the app on Home where the update card/install button
     *  is. Auto-cancels on tap; the controller also cancels it
     *  once the installed version catches up. */
    fun postAppUpdate(
        context: Context, versionName: String?, versionCode: Long,
    ) {
        NotificationChannels.ensure(context)
        val openIntent = Intent(context, MainActivity::class.java)
            .apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(AlarmScheduler.EXTRA_DESTINATION, "HOME")
                putExtra(EXTRA_UPDATE_VERSION, versionCode)
                data = Uri.parse("diabetes-update:///$versionCode")
            }
        val openPending = PendingIntent.getActivity(
            context, 1004, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val bodyFa = "نسخه تازه" +
            (versionName?.let { " ($it)" } ?: "") +
            " آماده است. بزن تا برنامه باز شود و از همان‌جا آپدیت کنی."
        val publicVersion = NotificationCompat.Builder(
            context, NotificationChannels.APP_UPDATE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("به‌روزرسانی برنامه")
            .setContentText("برنامه را باز کن.")
            .build()
        val notification = NotificationCompat.Builder(
            context, NotificationChannels.APP_UPDATE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("نسخه تازه برنامه آماده است")
            .setContentText(bodyFa)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyFa))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(openPending)
            .setDeleteIntent(PendingIntent.getBroadcast(
                context, 1005,
                Intent(context, AlarmActionReceiver::class.java)
                    .setAction(ACTION_UPDATE_DISMISSED)
                    .putExtra(EXTRA_UPDATE_VERSION, versionCode),
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE,
            ))
            .setAutoCancel(true)
            .addExtras(android.os.Bundle().apply {
                putLong(EXTRA_UPDATE_VERSION, versionCode)
            })
            .build()
        context.getSystemService(NotificationManager::class.java)
            ?.notify("app-update", 1004, notification)
    }

    fun cancelAppUpdate(context: Context) {
        context.getSystemService(NotificationManager::class.java)
            ?.cancel("app-update", 1004)
    }

    fun cancelFamilyMessage(context: Context, messageId: String) {
        context.getSystemService(NotificationManager::class.java)
            ?.cancel("family-$messageId", 1003)
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val manager = context.getSystemService(
            NotificationManager::class.java) ?: return false
        return manager.canUseFullScreenIntent()
    }

    private fun openPendingIntent(
        context: Context, alarm: ScheduledAlarm,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmScheduler.EXTRA_DESTINATION, alarm.destination)
            putExtra(AlarmScheduler.EXTRA_ID, alarm.id)
            data = Uri.parse(
                "diabetes-alarm-open:///" + Uri.encode(alarm.id))
        }
        return PendingIntent.getActivity(
            context, alarm.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun dismissedPendingIntent(
        context: Context, alarm: ScheduledAlarm,
    ): PendingIntent {
        val intent = Intent(context, AlarmActionReceiver::class.java)
            .apply {
                action = ACTION_DISMISSED
                data = Uri.parse(
                    "diabetes-alarm-dismissed:///" +
                        Uri.encode(alarm.id))
                putExtra(AlarmScheduler.EXTRA_ID, alarm.id)
            }
        return PendingIntent.getBroadcast(
            context, alarm.id.hashCode() xor 0xd15,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionBroadcast(
        context: Context,
        alarm: ScheduledAlarm,
        action: String,
        salt: Int,
        mutable: Boolean = false,
        extras: Intent.() -> Unit = {},
    ): PendingIntent {
        val intent = Intent(context, AlarmActionReceiver::class.java)
            .apply {
                this.action = action
                data = Uri.parse(
                    "diabetes-alarm-action:///" +
                        Uri.encode(alarm.id) + "/" + salt)
                putExtra(AlarmScheduler.EXTRA_ID, alarm.id)
                putExtra(AlarmScheduler.EXTRA_KIND, alarm.kind)
                putStringArrayListExtra(
                    AlarmScheduler.EXTRA_ACTION_KINDS,
                    ArrayList(alarm.actionKinds),
                )
                extras()
            }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (mutable) PendingIntent.FLAG_MUTABLE
            else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(
            context, alarm.id.hashCode() xor salt, intent, flags)
    }

    private fun glucoseInputAction(
        context: Context, alarm: ScheduledAlarm, hypo: Boolean,
    ): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(REMOTE_INPUT_GLUCOSE)
            .setLabel("عدد قند")
            .build()
        val pending = actionBroadcast(
            context, alarm, ACTION_GLUCOSE_INPUT,
            salt = if (hypo) 0x41 else 0x42, mutable = true,
        ) { putExtra(EXTRA_HYPO, hypo) }
        return NotificationCompat.Action.Builder(
            android.R.drawable.ic_input_add,
            "ثبت قند",
            pending,
        ).addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .build()
    }

    private fun actions(
        context: Context,
        alarm: ScheduledAlarm,
        openPending: PendingIntent,
    ): List<NotificationCompat.Action> {
        if (alarm.kind == "test") return emptyList()
        val kinds = alarm.actionKinds.toSet()
        val out = mutableListOf<NotificationCompat.Action>()
        // Value entry first: answering from the watch shade is
        // the fastest way to stop the پیگیری.
        if ("hypoRetest" in kinds) {
            out += glucoseInputAction(context, alarm, hypo = true)
        } else if ("glucose" in kinds) {
            out += glucoseInputAction(context, alarm, hypo = false)
        }
        if ("confirmInsulin" in kinds) {
            // Guarded in the controller: duplicate-dose warnings
            // or unacknowledged warnings refuse the shortcut and
            // the notification then asks to open the app instead
            // of recording blindly.
            out += NotificationCompat.Action.Builder(
                android.R.drawable.checkbox_on_background, "زدم",
                actionBroadcast(
                    context, alarm, ACTION_CONFIRM, salt = 0x51,
                ) { putExtra(EXTRA_CHOICE, "injected") },
            ).build()
            out += NotificationCompat.Action.Builder(
                android.R.drawable.checkbox_off_background, "نزدم",
                actionBroadcast(
                    context, alarm, ACTION_CONFIRM, salt = 0x52,
                ) { putExtra(EXTRA_CHOICE, "not_injected") },
            ).build()
        }
        if ("basal" in kinds) {
            // Basal is never recorded from the shade/watch: the
            // dose confirmation screen in the app is the guard.
            val basalIntent = Intent(
                context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(AlarmScheduler.EXTRA_DESTINATION, "BASAL")
                putExtra(AlarmScheduler.EXTRA_ID, alarm.id)
                data = Uri.parse(
                    "diabetes-alarm-basal:///" + Uri.encode(alarm.id))
            }
            out += NotificationCompat.Action.Builder(
                android.R.drawable.ic_input_add, "ثبت پایه",
                PendingIntent.getActivity(
                    context, alarm.id.hashCode() xor 0x53, basalIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_IMMUTABLE,
                ),
            ).build()
        }
        out += NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_view, "باز کن",
            openPending,
        ).build()
        return out
    }
}
