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
        AlarmScheduler.rescheduleAll(applicationContext)
        // Fresh process after boot: hooks may be unregistered, so
        // build the real controller/repository directly.
        runCatching {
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
        }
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
        WorkManager.getInstance(context).enqueueUniqueWork(SYNC, ExistingWorkPolicy.KEEP, request)
    }
}
