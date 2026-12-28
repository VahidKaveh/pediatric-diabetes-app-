package ir.ckar.diabetesapp.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fires one alarm occurrence and arms its next پیگیری.
 *
 * Firing is not completion: the occurrence stays in the registry
 * with a follow-up trigger until domain reconciliation cancels
 * it (value entered / basal recorded / insulin confirmed / check
 * window expired in the domain). A refresh is also enqueued so
 * the widget and the wanted-set catch up with the due state even
 * if nobody opens the app.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationChannels.ensure(context)
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_ID) ?: return
        val registered = AlarmScheduler.byId(context, id)
        val alarm = registered ?: ScheduledAlarm(
            id = id,
            kind = intent.getStringExtra(AlarmScheduler.EXTRA_KIND)
                ?: "alarm",
            triggerAtMillis = System.currentTimeMillis(),
            titleFa = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE)
                ?: "یادآوری",
            bodyFa = intent.getStringExtra(AlarmScheduler.EXTRA_BODY)
                ?: "",
            destination = intent.getStringExtra(
                AlarmScheduler.EXTRA_DESTINATION) ?: "HOME",
            dueAtMs = intent.getLongExtra(
                AlarmScheduler.EXTRA_DUE_AT,
                System.currentTimeMillis()),
            baseIds = intent.getStringArrayListExtra(
                AlarmScheduler.EXTRA_BASE_IDS) ?: listOf(id),
            actionKinds = intent.getStringArrayListExtra(
                AlarmScheduler.EXTRA_ACTION_KINDS) ?: emptyList(),
            urgent = intent.getBooleanExtra(
                AlarmScheduler.EXTRA_URGENT, false),
            repeatMinutes = intent.getIntExtra(
                AlarmScheduler.EXTRA_REPEAT, 15),
            sound = intent.getBooleanExtra(
                AlarmScheduler.EXTRA_SOUND, true),
            vibrate = intent.getBooleanExtra(
                AlarmScheduler.EXTRA_VIBRATE, true),
            bypassSilentDnd = intent.getBooleanExtra(
                AlarmScheduler.EXTRA_BYPASS_DND, true),
            attempt = intent.getIntExtra(
                AlarmScheduler.EXTRA_ATTEMPT, 0),
        )
        /* test26/C11: safety alarms (hypo recheck, ketone recheck,
           insulin confirmation) and the test alarm fire IMMEDIATELY.
           They never wait behind a network sync — sync timeouts
           (15 s + 15 s) exceed the BroadcastReceiver budget and a
           delayed hypo retest is a safety defect. fire() enqueues
           sync+refresh afterwards, which dismisses the alert if
           another phone already completed the check.
           Non-urgent reminders may pre-check the server so a check
           recorded elsewhere does not alarm here, but only with a
           short timeout; on timeout/failure they still fire. */
        val safety = isSafetyAlarm(
            alarm.kind, alarm.urgent, alarm.actionKinds,
        )
        if (alarm.kind != "test" && !safety) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val controller = ir.ckar.diabetesapp.integration
                        .AppFactory.controller(
                            context.applicationContext,
                            CoroutineScope(Dispatchers.Default),
                        )
                    val synced = withTimeoutOrNull(
                        NON_URGENT_PRE_FIRE_SYNC_TIMEOUT_MS,
                    ) {
                        runCatching { controller.syncBlocking() }
                            .getOrDefault(false)
                    } ?: false
                    if (synced) {
                        runCatching { controller.refreshAlarmsBlocking() }
                        val stillWanted = AlarmScheduler.byId(context, id)
                        if (stillWanted == null) {
                            AlarmScheduler.dismissNotification(context, id)
                            return@launch
                        }
                    }
                    fire(context, alarm, id)
                } finally {
                    pending.finish()
                }
            }
            return
        }
        fire(context, alarm, id)
    }

    private fun fire(context: Context, alarm: ScheduledAlarm, id: String) {
        val now = System.currentTimeMillis()
        val fired = alarm.copy(attempt = alarm.attempt + 1)
        AlarmNotifications.post(context, fired)

        val next = nextAlarmFollowUpMs(
            kind = fired.kind,
            dueAtMs = fired.dueAtMs,
            firedAtMs = now,
            attempt = fired.attempt,
            repeatMinutes = fired.repeatMinutes,
        )
        if (next != null) {
            AlarmScheduler.schedule(
                context, fired.copy(triggerAtMillis = next))
        } else if (fired.kind == "test") {
            AlarmScheduler.cancel(context, fired.id)
            // The test notification itself must stay visible.
            AlarmNotifications.post(context, fired)
        } else {
            // Receiver chain exhausted: keep the occurrence known
            // (trigger in the past) so boot/worker reconciliation
            // re-derives it from the log instead of forgetting a
            // check the domain may still want.
            AlarmScheduler.remember(
                context, fired.copy(triggerAtMillis = now))
        }
        PlatformWorkers.enqueueRefreshNow(context)
        PlatformWorkers.enqueueSync(context)
    }
}

/**
 * Notification actions, including answers bridged back from a
 * paired watch: direct glucose entry (RemoteInput), guarded
 * insulin confirmation, and swipe-dismiss handling.
 */
class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_ID)
            ?: return
        when (intent.action) {
            AlarmNotifications.ACTION_DISMISSED -> onDismissed(context, id)
            AlarmNotifications.ACTION_GLUCOSE_INPUT ->
                onGlucoseInput(context, intent, id)
            AlarmNotifications.ACTION_CONFIRM ->
                onConfirm(context, intent, id)
        }
    }

    /**
     * Swiping the alert away is not completion. If the check is
     * still wanted, bring the next پیگیری closer (2 minutes)
     * instead of letting the dismissal delete a necessary check.
     */
    private fun onDismissed(context: Context, id: String) {
        val alarm = AlarmScheduler.byId(context, id) ?: return
        if (alarm.kind == "test") return
        val sooner = System.currentTimeMillis() + 2 * 60000L
        if (alarm.triggerAtMillis > sooner) {
            AlarmScheduler.schedule(
                context, alarm.copy(triggerAtMillis = sooner))
        }
    }

    private fun onGlucoseInput(
        context: Context, intent: Intent, id: String,
    ) {
        val text = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(AlarmNotifications.REMOTE_INPUT_GLUCOSE)
            ?.toString()?.trim().orEmpty()
        val hypo = intent.getBooleanExtra(
            AlarmNotifications.EXTRA_HYPO, false)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val controller = ir.ckar.diabetesapp.integration
                    .AppFactory.controller(
                        context.applicationContext,
                        CoroutineScope(Dispatchers.Default),
                    )
                controller.ensureLoaded()
                val alarm = AlarmScheduler.byId(context, id)
                val alarmKind = alarm?.kind ?: intent.getStringExtra(
                    AlarmScheduler.EXTRA_KIND)
                val actionKinds = alarm?.actionKinds
                    ?: intent.getStringArrayListExtra(
                        AlarmScheduler.EXTRA_ACTION_KINDS)
                    ?: emptyList()
                /* test29: await persistence before dismissing, pass
                   alarm identity/context, and a ketone check is NOT
                   completed by a glucose value alone. */
                val accepted =
                    controller.saveGlucoseFromNotificationSuspend(
                        text, hypo, alarmId = id,
                        alarmKind = alarmKind,
                    )
                if (accepted) {
                    if (alarmKind == "ketoneRecheck" ||
                        "ketoneRecheck" in actionKinds
                    ) {
                        alarm?.let {
                            AlarmNotifications.post(
                                context, it,
                                errorFa = "قند ثبت شد؛ کتون را هم " +
                                    "تست کن و در برنامه ثبت کن.",
                            )
                        }
                    } else {
                        AlarmScheduler.dismissNotification(context, id)
                    }
                } else {
                    AlarmScheduler.byId(context, id)?.let { alarm ->
                        AlarmNotifications.post(
                            context, alarm,
                            errorFa = "عدد قند درست نبود؛ " +
                                "بین ۲۰ تا ۸۰۰ بنویس یا برنامه را باز کن.",
                        )
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun onConfirm(context: Context, intent: Intent, id: String) {
        val injected = intent.getStringExtra(
            AlarmNotifications.EXTRA_CHOICE) == "injected"
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val controller = ir.ckar.diabetesapp.integration
                    .AppFactory.controller(
                        context.applicationContext,
                        CoroutineScope(Dispatchers.Default),
                    )
                controller.ensureLoaded()
                if (controller.confirmFromNotificationSuspend(injected)) {
                    AlarmScheduler.dismissNotification(context, id)
                } else {
                    // Duplicate-dose / warning guard refused the
                    // shortcut: keep پیگیری alive and say plainly
                    // that the app must be opened.
                    AlarmScheduler.byId(context, id)?.let { alarm ->
                        AlarmNotifications.post(
                            context, alarm,
                            errorFa = "این تأیید را از اعلان نمی‌شود " +
                                "ثبت کرد؛ برنامه را باز کن و آنجا " +
                                "«زدم/نزدم» را بزن.",
                        )
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Restores alarms and background checks after reboot/update/clock change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> {
                NotificationChannels.ensure(context)
                AlarmScheduler.rescheduleAll(context)
                PlatformWorkers.enqueuePeriodicChecks(context)
                PlatformWorkers.enqueueRefreshNow(context)
                PlatformWorkers.enqueueSync(context)
            }
        }
    }
}
