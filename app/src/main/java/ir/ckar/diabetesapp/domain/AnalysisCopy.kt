package ir.ckar.diabetesapp.domain

/*
 * Family analysis copy (test61).
 *
 * This is deliberately NOT the doctor report: no day-by-day table, no
 * food table, no band table and no technical learning counters. The
 * family gets a few short sentences they can understand; the exact
 * tables stay in «گزارش پزشک».
 */

const val ANALYSIS_MAX_LINES = 6
const val ANALYSIS_MAX_CHARS = 900

private fun isTableLikeLine(line: String): Boolean {
    val s = line.trim()
    if (s.isEmpty()) return true
    if (s.contains('|') || s.contains('\t')) return true
    if (Regex("""^[-=_*•·\s]+$""").matches(s)) return true
    if (Regex("""^#{1,6}\s+""").containsMatchIn(s)) return true
    // A row packed with separators is a table/stat dump, not a sentence.
    val separators = s.count { it == '؛' || it == ';' }
    if (separators >= 3) return true
    // Doctor-table rows: a date followed by several compact cells.
    if (Regex("""^\S+\s+\S+\s+(ل|ن)\s*[:：]""").containsMatchIn(s)) return true
    return false
}

private fun cleanAnalysisLine(line: String): String =
    line.trim()
        .removePrefix("- ")
        .removePrefix("• ")
        .removePrefix("* ")
        .replace(Regex("""\*\*(.*?)\*\*"""), "$1")
        .replace(Regex("""\s+"""), " ")
        .trim()

/**
 * Make any stored/submitted analysis safe to show to the family:
 * drop table rows and markdown, keep at most six short prose lines.
 * Returns null when nothing understandable remains (for example an
 * old analysis that was only a table), so the caller can ask for a
 * fresh short analysis instead of showing the table again.
 */
fun normalizeAnalysisFa(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val lines = raw.lineSequence()
        .map(::cleanAnalysisLine)
        .filter { it.isNotBlank() && !isTableLikeLine(it) }
        .take(ANALYSIS_MAX_LINES)
        .toList()
    if (lines.isEmpty()) return null
    var text = lines.joinToString("\n")
    if (text.length > ANALYSIS_MAX_CHARS) {
        text = text.take(ANALYSIS_MAX_CHARS).trimEnd()
        val cut = maxOf(
            text.lastIndexOf('。'),
            text.lastIndexOf('.'),
            text.lastIndexOf('؛'),
            text.lastIndexOf('\n'),
        )
        if (cut >= ANALYSIS_MAX_CHARS / 2) {
            text = text.take(cut + 1).trimEnd()
        } else {
            text = text.trimEnd() + "…"
        }
    }
    return text.takeIf { it.isNotBlank() }
}

/** One short suggestion for the doctor; never a table or a dose order. */
fun normalizeAnalysisSuggestionFa(raw: String?): String? =
    normalizeAnalysisFa(raw)
        ?.replace("\n", " ")
        ?.take(240)
        ?.trim()
        ?.takeIf { it.isNotBlank() }

/**
 * Short, plain family analysis from already-computed statistics.
 * At most five lines. It explains the overall picture and the one
 * most important next step; it never changes or orders a dose.
 */
fun simpleAnalysisFa(
    stats: RangeStats,
    days: Int,
    hasTitrationProposal: Boolean,
): String {
    val lines = mutableListOf<String>()
    val count = stats.readings.size
    if (count == 0) {
        lines += "در ${faNum(days)} روز گذشته تست قند کافی ثبت نشده؛ برای تحلیل درست، قندها را طبق برنامه ثبت کنید."
        lines += "فعلاً از روی این داده‌ها نتیجه‌ای نمی‌شود گرفت و دوز را خودتان عوض نکنید."
        lines += "این تحلیل ساده برای خانواده است؛ جدول گزارش پزشک جداست."
        return lines.joinToString("\n")
    }

    val targetPct = stats.doctorTargetPct
    if (targetPct != null) {
        lines += "در ${faNum(days)} روز گذشته، از ${faNum(count)} تست قند، ${faNum(targetPct)}٪ داخل هدف پزشک (۸۰ تا ۱۵۰) بوده است."
    } else {
        lines += "در ${faNum(days)} روز گذشته ${faNum(count)} تست قند ثبت شده است."
    }

    val overall = when {
        count < 6 ->
            "تعداد تست‌ها هنوز کم است؛ این نتیجه قطعی نیست."
        stats.hypoEvents > 0 ->
            "مهم‌ترین نکته، افت قند است؛ آن را حتماً به پزشک بگویید."
        (targetPct ?: 0) >= 70 ->
            "در مجموع، بیشتر قندها داخل هدف بوده‌اند."
        (stats.abovePct ?: 0) >= 50 ->
            "در مجموع، قندهای بالا بیشتر از قندهای داخل هدف بوده‌اند."
        (stats.belowPct ?: 0) >= 20 ->
            "قندهای پایین چند بار دیده شده‌اند؛ مراقب افت قند باشید."
        else ->
            "قندها گاهی داخل هدف و گاهی بالاتر بوده‌اند."
    }
    lines += overall

    val safety = when {
        stats.hypoEvents > 0 ->
            "افت قند ${faNum(stats.hypoEvents)} بار ثبت شده است."
        stats.above250Count > 0 ->
            "قند بالای ۲۵۰، ${faNum(stats.above250Count)} بار دیده شده؛ اگر تکرار شد با پزشک مطرح کنید."
        count >= 6 ->
            "افت قند در این مدت ثبت نشده است."
        else -> null
    }
    if (safety != null && safety !in lines) lines += safety

    // One understandable pattern only, and only with repeated tests.
    val postMeal = stats.labelAvg["دو ساعت بعد غذا"]
    val fasting = stats.labelAvg["ناشتا"]
    val bedtime = stats.labelAvg["قبل خواب"]
    val pattern = when {
        postMeal?.avg != null && postMeal.count >= 3 && postMeal.avg > 180 ->
            "قند دو ساعت بعد غذا چند بار بالا بوده است."
        fasting?.avg != null && fasting.count >= 3 && fasting.avg > 150 ->
            "قند ناشتا چند بار بالاتر از هدف بوده است."
        bedtime?.avg != null && bedtime.count >= 3 && bedtime.avg > 180 ->
            "قند قبل خواب چند بار بالا بوده است."
        else -> null
    }
    if (pattern != null) lines += pattern

    lines += if (hasTitrationProposal) {
        "برنامه طبق دستور پزشک یک پیشنهاد تغییر دارد؛ در صفحه اصلی ببینید. خودتان دوز را عوض نکنید."
    } else {
        "فعلاً پیشنهاد تغییر دوز نیست؛ دوز را خودتان عوض نکنید."
    }
    lines += "این تحلیل ساده برای خانواده است؛ جدول گزارش پزشک جداست."
    return lines.take(ANALYSIS_MAX_LINES).joinToString("\n")
}
