package ir.example.diabetesapp.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

/** Separate channels so the family can tune each kind in system settings. */
object NotificationChannels {
    const val ALARMS = "alarms"          // scheduled checks / basal
    const val HYPO = "hypo"              // hypo retest, most urgent
    const val CONFIRM = "confirm"        // insulin confirmation pending
    const val SYNC = "sync"              // quiet sync/analysis status

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val audio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        fun channel(id: String, nameFa: String, descFa: String, importance: Int, sound: Boolean, vibrate: Boolean) {
            val ch = NotificationChannel(id, nameFa, importance).apply {
                description = descFa
                enableVibration(vibrate)
                if (vibrate) vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 700)
                if (sound) setSound(alarmSound, audio) else setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(ch)
        }

        channel(ALARMS, "آلارم‌های قند و انسولین", "یادآوری تست قند، غذای بعدی و انسولین پایه", NotificationManager.IMPORTANCE_HIGH, sound = true, vibrate = true)
        channel(HYPO, "افت قند", "یادآوری تست دوباره بعد از افت قند", NotificationManager.IMPORTANCE_HIGH, sound = true, vibrate = true)
        channel(CONFIRM, "تأیید انسولین", "وقتی باید بگویی انسولین را زدی یا نزدی", NotificationManager.IMPORTANCE_HIGH, sound = true, vibrate = true)
        channel(SYNC, "همگام‌سازی و تحلیل", "وضعیت ارسال دفتر و آماده شدن تحلیل", NotificationManager.IMPORTANCE_LOW, sound = false, vibrate = false)
    }

    fun channelForKind(kind: String): String = when (kind) {
        "hypoRetest" -> HYPO
        "confirmInsulin" -> CONFIRM
        "sync", "analysis" -> SYNC
        else -> ALARMS
    }
}
