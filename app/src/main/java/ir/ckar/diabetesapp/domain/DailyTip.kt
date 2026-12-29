package ir.ckar.diabetesapp.domain

/** Short, simple education tips for Home, ordered by importance
 * (hypo and ketone first). Context-aware selection picks tips
 * matching today's situation first, then rotates through the
 * important tips. After «خواندم» the next tip shows at once; a
 * read tip returns only after the whole cycle has been shown. */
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

private fun activeTipTags(context: DailyTipContext): List<String> = buildList {
    if (context.hadHypoRecently || context.glucoseFalling) add("hypo")
    if (context.sickToday) add("illness")
    if (context.hadHighGlucose || context.hadCorrection) add("ketone")
    if (context.hadHighGlucose || context.glucoseRising) add("high")
    if (context.hadFattyMeal) add("fatty")
    if (context.hadActivity) add("activity")
    if (context.hadFoodToday) add("food")
    if (context.nearBedtime) add("night")
}

private val TIP_TAG_PRIORITY = mapOf(
    "hypo" to 0, "illness" to 1, "ketone" to 2, "high" to 3,
    "fatty" to 4, "activity" to 5, "food" to 6, "night" to 7,
)

/**
 * Full rotation order for the current situation: tips matching the
 * child's state first (most urgent tag, then importance order),
 * then every remaining tip in importance order. With no special
 * state this is simply the important tips rotating in order.
 */
fun orderedContextualTipIndices(context: DailyTipContext): List<Int> {
    val active = activeTipTags(context).toSet()
    if (active.isEmpty()) return DAILY_TIPS_FA.indices.toList()
    val matching = DAILY_TIP_TAGS.indices
        .filter { idx -> DAILY_TIP_TAGS[idx].any { it in active } }
        .sortedWith(compareBy(
            { idx: Int -> DAILY_TIP_TAGS[idx].filter { it in active }
                .minOf { TIP_TAG_PRIORITY[it] ?: 99 } },
            { idx: Int -> idx },
        ))
    return (matching + DAILY_TIPS_FA.indices).distinct()
}

/**
 * Next tip in the rotation. Tips read today are skipped; tips
 * already shown in this cycle are skipped while any unseen tip
 * remains. When every tip has been read today (or shown in the
 * cycle) a fresh cycle starts, still never repeating the tip that
 * was just shown/read.
 */
fun nextRotatingTipIndex(
    context: DailyTipContext,
    readToday: Set<Int>,
    cycleSeen: Set<Int>,
    lastShown: Int?,
): Int {
    val ordered = orderedContextualTipIndices(context)
    val notRead = ordered.filter { it !in readToday }
    val pool = notRead.ifEmpty {
        ordered.filter { it != lastShown }.ifEmpty { ordered }
    }
    val unseen = pool.filter { it !in cycleSeen }
    val candidates = unseen.ifEmpty {
        pool.filter { it != lastShown }
    }
    // Never empty: if the only unread tip is the one just shown,
    // start a fresh cycle with the most relevant other tip.
    return candidates.firstOrNull()
        ?: ordered.firstOrNull { it != lastShown }
        ?: ordered.first()
}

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

/** Legacy visibility helper kept for older tests/callers. The Home
 * card itself no longer hides after «خواندم»: the next rotating
 * tip is shown immediately. */
const val TIP_NEXT_DELAY_MS = 10 * 60_000L

fun tipVisible(nextTipAtMs: Long, nowMs: Long, newSession: Boolean): Boolean =
    newSession || nowMs >= nextTipAtMs
