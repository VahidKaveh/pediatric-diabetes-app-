package ir.ckar.diabetesapp.platform

import ir.ckar.diabetesapp.R

/**
 * Home-screen widget model (pure, unit tested).
 *
 * Privacy by default: the widget never shows the last glucose value
 * unless the parent explicitly turns it on in the widget's own
 * configuration, and the widget is home-screen only (never on the
 * lock screen). Next-step / basal / sync lines carry no dose
 * instruction beyond what the app already decided.
 */
data class WidgetSnapshot(
    /** Jalali date line, e.g. «۶ دی ۱۴۰۵». */
    val dateFa: String = "",
    val nextStepTitleFa: String = "قدم بعدی",
    val nextStepDetailFa: String = "برنامه را باز کن تا قدم بعدی را ببینی.",
    /** Destination enum name the next-step card opens. */
    val nextStepDestination: String = "HOME",
    /** MealKind name when the next step is a meal, else null. */
    val nextStepMeal: String? = null,
    val urgent: Boolean = false,
    /** e.g. «۱۱۶ — ساعت ۱۲:۳۰»; null when nothing logged. */
    val lastGlucoseFa: String? = null,
    /** e.g. «امروز ساعت ۱۱:۰۰» / «فردا ساعت ۱۱:۰۰» / «ثبت شده». */
    val nextBasalFa: String = "دستور پایه وارد نشده",
    /** e.g. «همگام شد — ۶ دی ساعت ۱۲:۴۰» / «در صف ارسال». */
    val syncFa: String = "فقط روی همین گوشی",
    /** When this snapshot was produced (Jalali + time). */
    val updatedFa: String = "",
)

/** The parent-chosen third shortcut on the widget. */
enum class WidgetShortcut(
    val labelFa: String,
    val destination: String,
    val iconRes: Int,
) {
    BASAL("انسولین پایه", "BASAL", R.drawable.ic_basal),
    LOG("دفتر", "LOG", R.drawable.ic_book),
    REPORT("گزارش پزشک", "REPORT", R.drawable.ic_report),
    HOME("خانه", "HOME", R.drawable.ic_home),
}

/** Per-widget personalization, chosen in the configuration screen. */
data class WidgetConfig(
    /** Default OFF: no sensitive value on the home screen. */
    val showLastGlucose: Boolean = false,
    val shortcut: WidgetShortcut = WidgetShortcut.BASAL,
)

/** What the glucose line shows for a given config — privacy gate.
 *  [glucoseLoaded] is false between the parent turning the line on
 *  and the first fresh snapshot landing: say «در حال به‌روزرسانی»,
 *  never the false «هنوز ثبت نشده». */
fun widgetGlucoseLineFa(
    snapshot: WidgetSnapshot,
    config: WidgetConfig,
    glucoseLoaded: Boolean = true,
    stale: Boolean = false,
): String =
    when {
        !config.showLastGlucose -> "آخرین قند: پنهان است"
        stale -> "آخرین قند: در برنامه ببین"
        !glucoseLoaded -> "آخرین قند: در حال به‌روزرسانی"
        snapshot.lastGlucoseFa == null -> "آخرین قند: هنوز ثبت نشده"
        else -> "آخرین قند: ${snapshot.lastGlucoseFa}"
    }

/** Large layout only when there is height for it too: a wide but
 *  short (4x1) widget must get the compact layout, not a clipped
 *  large one. */
fun widgetUseLargeLayout(minWidthDp: Int, minHeightDp: Int): Boolean =
    minWidthDp >= 180 && (minHeightDp >= 170 ||
        (minWidthDp >= 250 && minHeightDp >= 110))

/** A snapshot older than this, or from before today, must not keep
 *  presenting its next step / basal line as current: the widget
 *  switches to «open the app» instead of risking a repeated or
 *  missed dose from stale text. */
const val WIDGET_STALE_AFTER_MS: Long = 6L * 60 * 60 * 1000

fun widgetIsStale(
    producedAtMs: Long,
    nowMs: Long,
    startOfTodayMs: Long,
): Boolean =
    producedAtMs <= 0L ||
        producedAtMs < startOfTodayMs ||
        nowMs - producedAtMs > WIDGET_STALE_AFTER_MS
