package ir.ckar.diabetesapp.platform

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Hooks the data layer registers at app start. Kept as plain lambdas so
 * the platform layer never depends on domain/data classes.
 * syncNow returns true when the offline queue is fully sent.
 */
object PlatformHooks {
    @Volatile var syncNow: (() -> Boolean)? = null
    @Volatile var refreshAlarms: (() -> Unit)? = null
}

/** Safety net: re-arm exact alarms and flush the queue periodically. */
class ReminderCheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        NotificationChannels.ensure(applicationContext)
        /* test55: sync FIRST, then reconcile. Re-arming the
           persisted registry before the pull (the old order)
           fired occurrences another phone had already completed
           on the server; the receiver pre-fire pull saved the
           ordinary ones, but the registry itself must never be
           treated as truth ahead of the log. rescheduleAll is
           only the fallback when sync/refresh cannot run at all
           (fresh process, controller failure), so a necessary
           alarm is still never lost. */
        // Fresh process after boot: hooks may be unregistered, so
        // build the real controller/repository directly.
        val synced = runCatching {
            val syncHook = PlatformHooks.syncNow
            if (syncHook != null) {
                syncHook()
            } else {
                ir.ckar.diabetesapp.integration.AppFactory.controller(
                    applicationContext,
                    kotlinx.coroutines.CoroutineScope(
                        kotlinx.coroutines.Dispatchers.Default
                    ),
                ).syncBlocking()
            }
        }.isSuccess
        val refreshed = runCatching {
            val hook = PlatformHooks.refreshAlarms
            if (hook != null) hook() else {
                ir.ckar.diabetesapp.integration.AppFactory.controller(
                    applicationContext,
                    kotlinx.coroutines.CoroutineScope(
                        kotlinx.coroutines.Dispatchers.Default
                    ),
                ).refreshAlarmsBlocking()
            }
        }.isSuccess
        if (!synced && !refreshed) {
            AlarmScheduler.rescheduleAll(applicationContext)
        }
        return Result.success()
    }
}

/** Offline-queue sync with network constraint and exponential backoff. */
class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        return runCatching {
            val hook = PlatformHooks.syncNow
            val ok = if (hook != null) hook() else {
                ir.ckar.diabetesapp.integration.AppFactory.controller(
                    applicationContext,
                    kotlinx.coroutines.CoroutineScope(
                        kotlinx.coroutines.Dispatchers.Default
                    ),
                ).syncBlocking()
            }
            if (ok) {
                runCatching {
                    val hook = PlatformHooks.refreshAlarms
                    if (hook != null) hook() else {
                        ir.ckar.diabetesapp.integration.AppFactory.controller(
                            applicationContext,
                            kotlinx.coroutines.CoroutineScope(
                                kotlinx.coroutines.Dispatchers.Default
                            ),
                        ).refreshAlarmsBlocking()
                    }
                }
                Result.success()
            } else Result.retry()
        }.getOrElse { Result.retry() }
    }
}

object PlatformWorkers {
    private const val PERIODIC = "reminder-check"
    private const val SYNC = "offline-sync"

    fun enqueuePeriodicChecks(context: Context) {
        val request = PeriodicWorkRequestBuilder<ReminderCheckWorker>(15, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request,
        )
    }

    fun enqueueRefreshNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<ReminderCheckWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "refresh-now", ExistingWorkPolicy.REPLACE, request)
    }
    fun enqueueSync(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        /* test55: APPEND, not KEEP. A sync requested while one is
           already running may carry news that run started too
           early to see (a dose just logged on the server); KEEP
           dropped it and the stale card/notification survived
           until the 15-minute periodic check. */
        WorkManager.getInstance(context).enqueueUniqueWork(
            SYNC, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}
