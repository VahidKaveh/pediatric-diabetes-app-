package ir.example.diabetesapp.platform

import ir.example.diabetesapp.R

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

/** What the glucose line shows for a given config — privacy gate. */
fun widgetGlucoseLineFa(snapshot: WidgetSnapshot, config: WidgetConfig): String =
    when {
        !config.showLastGlucose -> "آخرین قند: پنهان است"
        snapshot.lastGlucoseFa == null -> "آخرین قند: هنوز ثبت نشده"
        else -> "آخرین قند: ${snapshot.lastGlucoseFa}"
    }

/** Large layout at 4x2-ish sizes, compact layout below that. */
fun widgetUseLargeLayout(minWidthDp: Int, minHeightDp: Int): Boolean =
    minWidthDp >= 250 || (minWidthDp >= 180 && minHeightDp >= 170)
