package ir.ckar.diabetesapp.domain

/** Short, simple education tips for Home, ordered by importance
 * (hypo and ketone first). Context-aware selection picks tips
 * matching today's situation first; after «خواندم» the card hides
 * for 10 minutes (or until next app entry) before showing the next tip. */
val DAILY_TIPS_FA = listOf(
    "آب‌میوه کوچک را همیشه برای افت قند دم دست بگذار.",
    "اگر نشانه افت قند دیدی، اول قند را بگیر؛ حدس نزن.",
    "در تب یا بیماری، قند را بیشتر چک کن.",
    "نوار کتون را دم دست بگذار تا وقت نیاز معطل نشوی.",
    "قبل تست قند، دست را بشور و کامل خشک کن.",
    "برای هر تزریق، سر سوزن تازه بگذار.",
    "هر بار جای تزریق را کمی عوض کن.",
    "روی برچسب خوراکی فقط «کربوهیدرات کل» مهم است.",
    "اگر مقدار خوراکی معلوم نیست، حدس نزن. برچسب یا وزنش را ببین.",
    "قند و انسولین را همان وقت ثبت کن.",
    "قلم بازشده را در گرمای زیاد نگذار. تاریخ شروعش را روی قلم بنویس.",
    "بعد غذای چرب، چک قند بعدی را فراموش نکن.",
    "موقع بازی و راه رفتن، آب‌میوه کوچک همراهش باشد.",
    "قبل خواب، کارت قدم بعدی را نگاه کن.",
)

/** Context tags aligned by index with DAILY_TIPS_FA. */
private val DAILY_TIP_TAGS: List<Set<String>> = listOf(
    setOf("hypo"),              // 0
    setOf("hypo"),              // 1
    setOf("illness", "ketone"), // 2
    setOf("ketone", "high"),    // 3
    setOf("testing"),           // 4
    setOf("injection"),         // 5
    setOf("injection"),         // 6
    setOf("food"),              // 7
    setOf("food"),              // 8
    setOf("record"),            // 9
    setOf("injection"),         // 10
    setOf("fatty", "high"),     // 11
    setOf("activity", "hypo"),  // 12
    setOf("night"),             // 13
)

/** Today's situation signals used to prioritize relevant tips. */
data class DailyTipContext(
    val hadHypoRecently: Boolean = false,
    val sickToday: Boolean = false,
    val hadHighGlucose: Boolean = false,
    val hadFattyMeal: Boolean = false,
    val nearBedtime: Boolean = false,
    val hadCorrection: Boolean = false,
    val glucoseFalling: Boolean = false,
    val glucoseRising: Boolean = false,
    val hadActivity: Boolean = false,
    val hadFoodToday: Boolean = false,
)

/** Pick the most relevant tip index for today's situation, rotating
 * smoothly through matching tips using [baseIndex]. Falls back to
 * standard importance order when no special condition is active. */
fun contextualTipIndex(baseIndex: Int, context: DailyTipContext): Int {
    val activeTags = buildList {
        if (context.hadHypoRecently) add("hypo")
        if (context.sickToday) add("illness")
        if (context.hadHighGlucose || context.hadCorrection) add("ketone")
        if (context.hadHighGlucose) add("high")
        if (context.hadFattyMeal) add("fatty")
        if (context.nearBedtime) add("night")
        if (context.glucoseFalling) add("hypo")
        if (context.glucoseRising) add("high")
        if (context.hadActivity) add("activity")
        if (context.hadFoodToday) add("food")
    }
    if (activeTags.isEmpty()) {
        return Math.floorMod(baseIndex, DAILY_TIPS_FA.size)
    }
    val matching = DAILY_TIP_TAGS.indices.filter { idx ->
        DAILY_TIP_TAGS[idx].any { it in activeTags }
    }
    if (matching.isEmpty()) {
        return Math.floorMod(baseIndex, DAILY_TIPS_FA.size)
    }
    return matching[Math.floorMod(baseIndex, matching.size)]
}

/**
 * Context-first tip that never repeats a tip read today.
 * Priority: matching context tips (importance order, rotated by
 * [baseIndex]); then the most important remaining tips.
 */
fun contextualTipIndexExcluding(
    baseIndex: Int, context: DailyTipContext,
    readToday: Set<Int>,
): Int? {
    val first = contextualTipIndex(baseIndex, context)
    if (first !in readToday) return first
    val activeTags = buildList {
        if (context.hadHypoRecently || context.glucoseFalling) add("hypo")
        if (context.sickToday) add("illness")
        if (context.hadHighGlucose || context.hadCorrection) add("ketone")
        if (context.hadHighGlucose || context.glucoseRising) add("high")
        if (context.hadFattyMeal) add("fatty")
        if (context.nearBedtime) add("night")
        if (context.hadActivity) add("activity")
        if (context.hadFoodToday) add("food")
    }
    val matching = DAILY_TIP_TAGS.indices.filter { idx ->
        DAILY_TIP_TAGS[idx].any { it in activeTags }
    }
    val ordered = (matching + DAILY_TIPS_FA.indices).distinct()
    val start = Math.floorMod(baseIndex, ordered.size)
    for (step in ordered.indices) {
        val idx = ordered[(start + step) % ordered.size]
        if (idx !in readToday) return idx
    }
    return null
}

/** Tip text chosen by today's context and rotation index. */
fun contextualTipFa(baseIndex: Int, context: DailyTipContext): String =
    DAILY_TIPS_FA[contextualTipIndex(baseIndex, context)]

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

/** After «خواندم»: card hides, next tip appears after 10 minutes
 * in the same session, or immediately on the next app entry. */
const val TIP_NEXT_DELAY_MS = 10 * 60_000L

fun tipVisible(nextTipAtMs: Long, nowMs: Long, newSession: Boolean): Boolean =
    newSession || nowMs >= nextTipAtMs
