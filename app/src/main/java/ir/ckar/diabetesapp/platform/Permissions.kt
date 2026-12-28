package ir.ckar.diabetesapp.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import ir.ckar.diabetesapp.ui.PermissionsUiState

/** Permission status + the exact system screens to fix each one. */
object PlatformPermissions {

    fun status(context: Context): PermissionsUiState = PermissionsUiState(
        notificationsGranted = notificationsGranted(context),
        exactAlarmGranted = AlarmScheduler.canScheduleExact(context),
        batteryUnrestricted = batteryUnrestricted(context),
        fullScreenGranted = fullScreenGranted(context),
        dndAccessGranted = dndAccessGranted(context),
    )
    fun dndAccessGranted(context: Context): Boolean {
        val nm = context.getSystemService(
            android.app.NotificationManager::class.java) ?: return false
        return nm.isNotificationPolicyAccessGranted
    }
    fun dndAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    fun fullScreenGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val nm = context.getSystemService(
            android.app.NotificationManager::class.java) ?: return true
        return nm.canUseFullScreenIntent()
    }
    fun fullScreenSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= 34) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.parse("package:${context.packageName}"))
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"))
        }

    fun notificationsGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun batteryUnrestricted(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /** Android 12+ exact-alarm grant lives in system settings. */
    fun exactAlarmSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }

    fun batterySettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))

    fun appNotificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    /** One-minute test alarm so the family can prove delivery closed-app. */
    fun scheduleTestAlarm(context: Context): Boolean = AlarmScheduler.schedule(
        context,
        ScheduledAlarm(
            id = "test-alarm",
            kind = "test",
            triggerAtMillis = System.currentTimeMillis() + 60_000,
            titleFa = "آلارم آزمایشی",
            bodyFa = "اگر این را می‌بینی و صدا و لرزش آمد، آلارم‌ها درست کار می‌کنند.",
            destination = "ALARMS_PERMISSIONS",
        ),
    )
}
