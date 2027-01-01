package ir.ckar.diabetesapp.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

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
        /* Cancelled occurrence (completed on another phone and
           synced): a queued broadcast must not resurrect it from
           extras. Only a truly lost registry falls back. */
        if (registered == null &&
            AlarmScheduler.wasCancelled(context, id)
        ) {
            AlarmScheduler.dismissNotification(context, id)
            return
        }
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
        /* test48: an IMMEDIATE alarm (hypo/ketone recheck) fires
           at once from the local registry — never behind a sync.
           Sync and reconciliation run after firing and dismiss it
           if another phone already completed the check.
           test55: insulin confirmation is NOT immediate: it takes
           the bounded pre-fire pull below (test35) so a dose
           already logged injected on the server / another phone
           cancels the card+notification BEFORE it rings on this
           phone; timeout/offline still fires it (fail-safe). */
        if (alarm.kind == "test") {
            fire(context, alarm, id)
            return
        }
        if (isImmediateAlarm(alarm.kind, alarm.urgent, alarm.actionKinds)) {
            fire(context, alarm, id, registered = registered != null)
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val controller = ir.ckar.diabetesapp.integration
                        .AppFactory.controller(
                            context.applicationContext,
                            CoroutineScope(Dispatchers.Default),
                        )
                    runCatching {
                        controller.preFireSync(
                            NON_URGENT_PRE_FIRE_SYNC_TIMEOUT_MS)
                    }
                    runCatching { controller.refreshAlarmsBlocking() }
                } finally {
                    pending.finish()
                }
            }
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val controller = ir.ckar.diabetesapp.integration
                    .AppFactory.controller(
                        context.applicationContext,
                        CoroutineScope(Dispatchers.Default),
                    )
                runCatching {
                    controller.preFireSync(
                        NON_URGENT_PRE_FIRE_SYNC_TIMEOUT_MS)
                }
                /* Bounded refresh too: the whole pre-fire path has
                   a deadline, then the alarm fires regardless. */
                runCatching {
                    controller.refreshAlarmsBlocking(
                        NON_URGENT_PRE_FIRE_SYNC_TIMEOUT_MS)
                }
                val stillWanted = AlarmScheduler.byId(context, id)
                if (stillWanted == null) {
                    AlarmScheduler.dismissNotification(context, id)
                    return@launch
                }
                fire(context, stillWanted, id)
            } finally {
                pending.finish()
            }
        }
    }

    private fun fire(
        context: Context, alarm: ScheduledAlarm, id: String,
        registered: Boolean = true,
    ) {
        val now = System.currentTimeMillis()
        /* test48: claim + post atomically against the registry.
           A cancellation that landed after this receiver read the
           occurrence wins: nothing posts, no follow-up is armed
           from the stale copy. The unregistered test alarm posts
           directly. */
        val fired = if (alarm.kind == "test" || !registered) {
            /* Unregistered occurrence (registry lost, PendingIntent
               survived): a safety alarm still fires and re-arms. */
            alarm.copy(attempt = alarm.attempt + 1).also {
                AlarmNotifications.post(context, it)
            }
        } else {
            AlarmScheduler.claimAndPost(context, alarm) ?: return
        }
        val next = nextAlarmFollowUpMs(
            kind = fired.kind,
            dueAtMs = fired.dueAtMs,
            firedAtMs = now,
            attempt = fired.attempt,
            repeatMinutes = fired.repeatMinutes,
        )
        if (next != null) {
            if (fired.kind == "test" || !registered) {
                AlarmScheduler.schedule(
                    context, fired.copy(triggerAtMillis = next))
            } else {
                AlarmScheduler.scheduleIfCurrent(context, fired, next)
            }
        } else if (fired.kind == "test") {
            AlarmScheduler.cancel(context, fired.id)
            // The test notification itself must stay visible.
            AlarmNotifications.post(context, fired)
        } else {
            // Receiver chain exhausted: keep the occurrence known
            // (trigger in the past) so boot/worker reconciliation
            // re-derives it from the log instead of forgetting a
            // check the domain may still want.
            if (registered) {
                AlarmScheduler.rememberIfCurrent(
                    context, fired.copy(triggerAtMillis = now))
            } else {
                AlarmScheduler.remember(
                    context, fired.copy(triggerAtMillis = now))
            }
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
        if (intent.action ==
            AlarmNotifications.ACTION_UPDATE_DISMISSED
        ) {
            val code = intent.getLongExtra(
                AlarmNotifications.EXTRA_UPDATE_VERSION, 0)
            if (code > 0) {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val controller = ir.ckar.diabetesapp
                            .integration.AppFactory.controller(
                                context.applicationContext,
                                CoroutineScope(Dispatchers.Default),
                            )
                        controller.ensureLoaded()
                        controller.onUpdateNoticeSeen(code)
                    } finally {
                        pending.finish()
                    }
                }
            }
            return
        }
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
            /* test49: only if still current — a sync may have
               cancelled it after this read; never resurrect. */
            AlarmScheduler.scheduleIfCurrent(context, alarm, sooner)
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
                        /* test49: re-read; a cancelled ketone alarm
                           must not be reposted from the stale copy. */
                        AlarmScheduler.byId(context, id)?.let {
                            AlarmScheduler.postIfCurrent(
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
                        AlarmScheduler.postIfCurrent(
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
                /* test47: bind the answer to the record in the
                   alarm id (confirm-<entryKey>[@<atMs>]). */
                val entryId = id.removePrefix("confirm-")
                    .substringBefore("@")
                    .takeIf { id.startsWith("confirm-") && it.isNotBlank() }
                if (controller.confirmFromNotificationSuspend(
                        injected, entryId)) {
                    AlarmScheduler.dismissNotification(context, id)
                } else {
                    // Duplicate-dose / warning guard refused the
                    // shortcut: keep پیگیری alive and say plainly
                    // that the app must be opened.
                    AlarmScheduler.byId(context, id)?.let { alarm ->
                        AlarmScheduler.postIfCurrent(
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
