package ir.ckar.diabetesapp.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.RemoteViews
import ir.ckar.diabetesapp.MainActivity
import ir.ckar.diabetesapp.R

/**
 * Professional home-screen widget (native RemoteViews; responsive
 * large/compact layouts by size, updated by the app whenever the
 * next step changes, plus the system's 30-minute refresh for the
 * Jalali date line).
 *
 * Shows: Jalali date, sync state, the single next step (tap opens
 * the right screen), last glucose (hidden by default — privacy),
 * next basal, and quick actions ثبت قند / غذا / parent-chosen
 * shortcut. Home-screen only, never lock screen. Each widget
 * instance keeps its own personalization (see WidgetConfigActivity).
 */
class NextStepWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { render(context, manager, it) }
        /* The 30-minute system tick must not just repaint a stale
           snapshot: recompute the next step from the log (a check
           may have fallen due, or been entered on another phone). */
        PlatformWorkers.enqueueRefreshNow(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        newOptions: Bundle,
    ) {
        render(context, manager, widgetId)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val editor = prefs(context).edit()
        ids.forEach { id ->
            editor.remove("show_glucose_$id").remove("shortcut_$id")
        }
        editor.apply()
        // No remaining widget may show glucose: drop the stored value.
        val manager = AppWidgetManager.getInstance(context)
        val remaining = manager.getAppWidgetIds(
            ComponentName(context, NextStepWidget::class.java)
        ).filter { it !in ids }
        if (remaining.none { configOf(context, it).showLastGlucose }) {
            prefs(context).edit().remove("glucose").apply()
        }
    }

    companion object {
        const val EXTRA_MEAL = "meal_kind"
        private const val PREFS = "platform_widget"

        private fun prefs(context: Context) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        /** Called by the data layer whenever the snapshot changes. */
        fun update(context: Context, snapshot: WidgetSnapshot) {
            val manager0 = AppWidgetManager.getInstance(context)
            val anyShow = manager0.getAppWidgetIds(
                ComponentName(context, NextStepWidget::class.java)
            ).any { configOf(context, it).showLastGlucose }
            val editor = prefs(context).edit()
            if (!anyShow) editor.remove("glucose")
            editor
                .putString("date", snapshot.dateFa)
                .putString("title", snapshot.nextStepTitleFa)
                .putString("detail", snapshot.nextStepDetailFa)
                .putString("destination", snapshot.nextStepDestination)
                .putString("meal", snapshot.nextStepMeal)
                .putBoolean("urgent", snapshot.urgent)
                .putString("glucose",
                    if (anyShow) snapshot.lastGlucoseFa else null)
                .putString("basal", snapshot.nextBasalFa)
                .putString("sync", snapshot.syncFa)
                .putString("updated", snapshot.updatedFa)
                .apply()
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, NextStepWidget::class.java)
            )
            ids.forEach { render(context, manager, it) }
        }

        fun configOf(context: Context, widgetId: Int): WidgetConfig {
            val p = prefs(context)
            return WidgetConfig(
                showLastGlucose = p.getBoolean("show_glucose_$widgetId", false),
                shortcut = runCatching {
                    WidgetShortcut.valueOf(
                        p.getString("shortcut_$widgetId", null)
                            ?: WidgetShortcut.BASAL.name
                    )
                }.getOrDefault(WidgetShortcut.BASAL),
            )
        }

        fun saveConfig(context: Context, widgetId: Int, config: WidgetConfig) {
            prefs(context).edit()
                .putBoolean("show_glucose_$widgetId", config.showLastGlucose)
                .putString("shortcut_$widgetId", config.shortcut.name)
                .apply()
            val manager = AppWidgetManager.getInstance(context)
            render(context, manager, widgetId)
            // Fresh snapshot now (e.g. glucose just turned on must not
            // say "not recorded" until the next app refresh).
            PlatformWorkers.enqueueRefreshNow(context)
        }

        private fun snapshotOf(context: Context): WidgetSnapshot {
            val p = prefs(context)
            return WidgetSnapshot(
                dateFa = p.getString("date", "") ?: "",
                nextStepTitleFa = p.getString("title", "قدم بعدی") ?: "قدم بعدی",
                nextStepDetailFa = p.getString(
                    "detail", "برنامه را باز کن تا قدم بعدی را ببینی."
                ) ?: "",
                nextStepDestination = p.getString("destination", "HOME") ?: "HOME",
                nextStepMeal = p.getString("meal", null),
                urgent = p.getBoolean("urgent", false),
                lastGlucoseFa = p.getString("glucose", null),
                nextBasalFa = p.getString("basal", "دستور پایه وارد نشده") ?: "",
                syncFa = p.getString("sync", "فقط روی همین گوشی") ?: "",
                updatedFa = p.getString("updated", "") ?: "",
            )
        }

        private fun openIntent(
            context: Context,
            destination: String,
            meal: String? = null,
        ): Intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_DESTINATION, destination)
            if (meal != null) putExtra(EXTRA_MEAL, meal)
            // Distinct data URI per destination so PendingIntents
            // never collapse into each other.
            data = android.net.Uri.parse("diabetes-widget://$destination/${meal ?: "-"}")
        }

        private fun pending(
            context: Context,
            widgetId: Int,
            slot: Int,
            destination: String,
            meal: String? = null,
        ): PendingIntent = PendingIntent.getActivity(
            context,
            widgetId * 10 + slot,
            openIntent(context, destination, meal),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        fun render(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val snapshot = snapshotOf(context)
            val config = configOf(context, widgetId)
            val options = manager.getAppWidgetOptions(widgetId)
            val minW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320) ?: 320
            val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180) ?: 180
            val large = widgetUseLargeLayout(minW, minH)
            val views = RemoteViews(
                context.packageName,
                if (large) R.layout.widget_next_step
                else R.layout.widget_next_step_small,
            )
            views.setTextViewText(R.id.widget_title, snapshot.nextStepTitleFa)
            views.setTextViewText(R.id.widget_detail, snapshot.nextStepDetailFa)
            views.setInt(
                R.id.widget_next, "setBackgroundResource",
                if (snapshot.urgent) R.drawable.widget_warn_bg
                else R.drawable.widget_next_bg,
            )
            views.setContentDescription(
                R.id.widget_next,
                "قدم بعدی: ${snapshot.nextStepTitleFa}. " +
                    snapshot.nextStepDetailFa,
            )
            views.setContentDescription(
                R.id.widget_btn_glucose, "ثبت قند")
            views.setContentDescription(
                R.id.widget_btn_meal, "ثبت غذا")
            views.setOnClickPendingIntent(
                R.id.widget_next,
                pending(
                    context, widgetId, 0,
                    snapshot.nextStepDestination, snapshot.nextStepMeal,
                ),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_glucose,
                pending(context, widgetId, 1, "GLUCOSE"),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_meal,
                pending(context, widgetId, 2, "MEAL", "SNACK"),
            )
            // Icon tints: primary button icon on accent, others muted.
            views.setInt(
                R.id.widget_btn_glucose_icon, "setColorFilter",
                context.getColor(R.color.widget_on_btn),
            )
            views.setInt(
                R.id.widget_btn_meal_icon, "setColorFilter",
                context.getColor(R.color.widget_on_btn2),
            )
            if (large) {
                views.setTextViewText(
                    R.id.widget_date,
                    snapshot.dateFa.ifBlank { "دفتر قند و انسولین" },
                )
                views.setTextViewText(R.id.widget_sync, snapshot.syncFa)
                views.setTextViewText(
                    R.id.widget_glucose,
                    widgetGlucoseLineFa(snapshot, config),
                )
                views.setTextViewText(
                    R.id.widget_basal, "پایه بعدی: ${snapshot.nextBasalFa}",
                )
                views.setTextViewText(
                    R.id.widget_btn_shortcut_label, config.shortcut.labelFa,
                )
                views.setImageViewResource(
                    R.id.widget_btn_shortcut_icon, config.shortcut.iconRes,
                )
                views.setInt(
                    R.id.widget_btn_shortcut_icon, "setColorFilter",
                    context.getColor(R.color.widget_on_btn2),
                )
                views.setOnClickPendingIntent(
                    R.id.widget_btn_shortcut,
                    pending(context, widgetId, 3, config.shortcut.destination),
                )
                views.setOnClickPendingIntent(
                    R.id.widget_root,
                    pending(context, widgetId, 4, "HOME"),
                )
            }
            manager.updateAppWidget(widgetId, views)
        }
    }
}
