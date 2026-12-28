package ir.ckar.diabetesapp.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

/**
 * High-importance channels per alarm family. Sound/vibration are
 * channel properties on Android 8+ and a created channel's sound
 * cannot be changed by the app afterwards, so the family's
 * sound/vibrate settings select among channel variants instead
 * of being silently ignored. The both-on variant keeps the
 * original channel id, preserving any tuning the family already
 * did in system settings. Importance stays HIGH in every
 * variant: turning sound off must not bury the alert.
 */
object NotificationChannels {
    const val ALARMS = "alarms"          // scheduled checks / basal
    const val HYPO = "hypo"              // hypo retest, most urgent
    const val CONFIRM = "confirm"        // insulin confirmation pending
    const val SYNC = "sync"              // quiet sync/analysis status

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(
            NotificationManager::class.java) ?: return
        val alarmSound = RingtoneManager.getDefaultUri(
            RingtoneManager.TYPE_ALARM)
        val audio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        fun channel(
            id: String, nameFa: String, descFa: String,
            importance: Int, sound: Boolean, vibrate: Boolean,
        ) {
            val ch = NotificationChannel(id, nameFa, importance).apply {
                description = descFa
                enableVibration(vibrate)
                if (vibrate) {
                    vibrationPattern =
                        longArrayOf(0, 400, 200, 400, 200, 700)
                }
                if (sound) setSound(alarmSound, audio)
                else setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setShowBadge(true)
            }
            manager.createNotificationChannel(ch)
        }

        val families = listOf(
            Triple(ALARMS, "آلارم‌های قند و انسولین",
                "یادآوری تست قند، غذای بعدی و انسولین پایه"),
            Triple(HYPO, "افت قند",
                "یادآوری تست دوباره بعد از افت قند"),
            Triple(CONFIRM, "تأیید انسولین",
                "وقتی باید بگویی انسولین را زدی یا نزدی"),
        )
        for ((base, nameFa, descFa) in families) {
            for (sound in listOf(true, false)) {
                for (vibrate in listOf(true, false)) {
                    channel(
                        channelId(base, sound, vibrate),
                        nameFa + variantSuffixFa(sound, vibrate),
                        descFa,
                        NotificationManager.IMPORTANCE_HIGH,
                        sound, vibrate,
                    )
                }
            }
        }
        channel(SYNC, "همگام‌سازی و تحلیل",
            "وضعیت ارسال دفتر و آماده شدن تحلیل",
            NotificationManager.IMPORTANCE_LOW,
            sound = false, vibrate = false)
    }

    private fun variantSuffixFa(sound: Boolean, vibrate: Boolean): String =
        when {
            sound && vibrate -> ""
            sound -> " (بدون لرزش)"
            vibrate -> " (بدون صدا)"
            else -> " (بی‌صدا)"
        }

    fun channelId(base: String, sound: Boolean, vibrate: Boolean): String =
        when {
            sound && vibrate -> base
            sound -> base + "_novibrate"
            vibrate -> base + "_nosound"
            else -> base + "_quiet"
        }

    fun baseChannelForKind(kind: String): String = when {
        kind.startsWith("hypoRetest") -> HYPO
        kind.startsWith("confirmInsulin") -> CONFIRM
        kind == "sync" || kind == "analysis" -> SYNC
        else -> ALARMS
    }

    fun channelForKind(kind: String): String = baseChannelForKind(kind)

    fun channelForKind(
        kind: String, sound: Boolean, vibrate: Boolean,
    ): String {
        val base = baseChannelForKind(kind)
        return if (base == SYNC) base else channelId(base, sound, vibrate)
    }
}
