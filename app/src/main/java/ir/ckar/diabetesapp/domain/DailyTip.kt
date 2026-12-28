package ir.ckar.diabetesapp.domain

/** Short, simple education tips for Home, ordered by importance
 * (hypo and ketone first). They rotate one per day in this order;
 * «دیدم» hides today's tip only. No dose advice: the doctor's
 * order and the app's next step always come first. */
val DAILY_TIPS_FA = listOf(
    "همیشه یک آب‌میوه معمولی کوچک برای افت قند دم دست داشته باش.",
    "اگر نشانه افت قند دارد، اول قند را بگیر؛ به حدس تکیه نکن.",
    "اگر بیمار است یا تب دارد، قند را بیشتر چک کن و طبق برنامه پزشک پیش برو.",
    "نوار کتون را دم دست نگه دار تا وقتی قند بالاست معطل نشوی.",
    "قبل تست قند، دست‌ها را بشور و کامل خشک کن تا عدد اشتباه نشود.",
    "برای هر تزریق، سر سوزن تازه بگذار.",
    "جای تزریق را هر بار کمی عوض کن تا پوست سفت نشود.",
    "روی برچسب خوراکی، «کربوهیدرات کل» مهم است؛ قند را جدا به آن اضافه نکن.",
    "اگر مقدار خوراکی معلوم نیست، حدس نزن؛ اول وزن یا برچسبش را پیدا کن.",
    "قند و انسولین را همان وقت ثبت کن تا بعداً فراموش نشود.",
    "انسولین در حال استفاده را در گرمای زیاد یا یخچال نگذار؛ روی قلم تاریخ شروع را بنویس.",
    "خوراکی چرب ممکن است قند را دیرتر بالا ببرد؛ چک بعدی را از دست نده.",
    "بعد از غذا کمی راه رفتن می‌تواند کمک کند؛ آب‌میوه را هم همراه داشته باش.",
    "قبل خواب، قدم بعدی برنامه را نگاه کن تا ساعت چک شب معلوم باشد.",
)

/** Stable tip for a Tehran day key (yyyy-MM-dd); next day = next tip
 * in importance order, wrapping after the last. */
fun dailyTipFa(dayKey: String, dismissedDayKey: String?): String? {
    if (dayKey == dismissedDayKey) return null
    val epochDay = runCatching {
        java.time.LocalDate.parse(dayKey).toEpochDay()
    }.getOrNull() ?: return DAILY_TIPS_FA.first()
    val index = Math.floorMod(epochDay, DAILY_TIPS_FA.size.toLong()).toInt()
    return DAILY_TIPS_FA[index]
}

/** Tip by rotation index (importance order, wraps). */
fun tipAtIndex(index: Int): String =
    DAILY_TIPS_FA[Math.floorMod(index, DAILY_TIPS_FA.size)]

/** After «خواندم»: card hides, next tip (next in importance order)
 * appears after this delay in the same session, or immediately on
 * the next app entry, whichever comes first. */
const val TIP_NEXT_DELAY_MS = 10 * 60_000L

fun tipVisible(nextTipAtMs: Long, nowMs: Long, newSession: Boolean): Boolean =
    newSession || nowMs >= nextTipAtMs
