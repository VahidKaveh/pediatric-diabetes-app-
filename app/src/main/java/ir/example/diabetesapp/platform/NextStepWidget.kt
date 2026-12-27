package ir.example.diabetesapp.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import ir.example.diabetesapp.MainActivity
import ir.example.diabetesapp.R

/**
 * Simple home-screen widget: the single next step, nothing else.
 * The data layer calls [update] whenever the next step changes.
 */
class NextStepWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { render(context, manager, it) }
    }

    companion object {
        private const val PREFS = "platform_widget"
        private const val KEY_TITLE = "next_step_title"
        private const val KEY_DETAIL = "next_step_detail"

        fun update(context: Context, titleFa: String, detailFa: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_TITLE, titleFa).putString(KEY_DETAIL, detailFa).apply()
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NextStepWidget::class.java))
            ids.forEach { render(context, manager, it) }
        }

        private fun render(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val views = RemoteViews(context.packageName, R.layout.widget_next_step)
            views.setTextViewText(R.id.widget_title, prefs.getString(KEY_TITLE, "قدم بعدی"))
            views.setTextViewText(
                R.id.widget_detail,
                prefs.getString(KEY_DETAIL, "برنامه را باز کن تا قدم بعدی را ببینی."),
            )
            val open = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AlarmScheduler.EXTRA_DESTINATION, "HOME")
            }
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, widgetId, open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            manager.updateAppWidget(widgetId, views)
        }
    }
}
