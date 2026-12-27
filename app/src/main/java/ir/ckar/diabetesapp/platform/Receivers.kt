package ir.ckar.diabetesapp.platform

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import ir.ckar.diabetesapp.MainActivity

/** Fires a scheduled alarm as a high-importance notification. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationChannels.ensure(context)
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_ID) ?: return
        val kind = intent.getStringExtra(AlarmScheduler.EXTRA_KIND) ?: "alarm"
        val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "یادآوری"
        val body = intent.getStringExtra(AlarmScheduler.EXTRA_BODY) ?: ""
        val destination = intent.getStringExtra(AlarmScheduler.EXTRA_DESTINATION) ?: "HOME"

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmScheduler.EXTRA_DESTINATION, destination)
            putExtra(AlarmScheduler.EXTRA_ID, id)
        }
        val openPending = PendingIntent.getActivity(
            context, id.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val publicVersion = NotificationCompat.Builder(
            context, NotificationChannels.channelForKind(kind))
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("یادآوری CKAR")
            .setContentText("برای دیدن، برنامه را باز کن.")
            .build()
        val builder = NotificationCompat.Builder(context, NotificationChannels.channelForKind(kind))
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            // Full-screen only where the platform grants it; otherwise
            // this degrades to a heads-up notification.
            .setFullScreenIntent(openPending, true)
        if (kind.startsWith("confirmInsulin")) {
            // Actions open the confirm screen (warnings + duplicate
            // guard live there); they never inject-record directly.
            fun actionPending(label: String, code: Int): PendingIntent {
                val ai = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(AlarmScheduler.EXTRA_DESTINATION, "CONFIRM_PENDING")
                    putExtra("confirm_choice", label)
                }
                return PendingIntent.getActivity(context, code, ai,
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_IMMUTABLE)
            }
            builder.addAction(0, "زدم", actionPending("injected", id.hashCode() + 1))
            builder.addAction(0, "نزدم", actionPending("not_injected", id.hashCode() + 2))
        }
        val notification = builder.build()

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.notify(id.hashCode(), notification)
        // One-shot: drop from the persisted registry.
        AlarmScheduler.cancel(context, id)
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
                PlatformWorkers.enqueueSync(context)
            }
        }
    }
}
