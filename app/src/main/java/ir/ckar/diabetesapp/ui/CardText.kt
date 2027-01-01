package ir.ckar.diabetesapp.ui

/**
 * Pure text rules for accordion cards (no Compose dependency, unit
 * tested). A long warning/explanation card starts collapsed: title +
 * one short summary line. The full text is one tap away and the same
 * control collapses it again, so a long card can never push the
 * screen's buttons off the phone.
 */

/** Above this length a card becomes an accordion. */
const val LONG_CARD_CHARS = 130

fun isLongCardText(textFa: String): Boolean =
    textFa.trim().length > LONG_CARD_CHARS

/**
 * Short summary for a collapsed card: the caller's explicit summary
 * when given, otherwise the first sentence (or a word-boundary cut).
 * Never invents new meaning — it only shortens the same text.
 */
fun cardSummaryFa(textFa: String, explicitFa: String? = null): String {
    explicitFa?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val text = textFa.trim().replace(Regex("\\s+"), " ")
    if (text.length <= LONG_CARD_CHARS) return text
    val sentenceEnd = text.indexOfFirst { it == '؛' || it == '.' || it == '؟' || it == '!' }
    if (sentenceEnd in 20..150) return text.substring(0, sentenceEnd + 1)
    val cut = text.lastIndexOf(' ', 110)
    return text.substring(0, if (cut > 40) cut else 110).trim() + "…"
}

/** Expanded body without repeating the summary already shown above
 *  it. If the full text starts with the summary sentence, only the
 *  remainder shows; otherwise the full text shows unchanged. */
fun cardBodyFa(textFa: String, summaryFa: String): String {
    val text = textFa.trim()
    val summary = summaryFa.trim().removeSuffix("…").trim()
    if (summary.isEmpty()) return text
    if (text.startsWith(summary)) {
        // test67: summary == whole text means the heading already
        // shows everything; repeating it as the body was the
        // duplicate-text screenshot bug.
        return text.removePrefix(summary)
            .trimStart(' ', '؛', '.', ':', '\n')
    }
    return text
}

/**
 * test67: the one body-text rule for InfoCard. The summary line is
 * only rendered separately on a collapsed titled card, so:
 * - titled + alwaysExpanded/short: body is the FULL text once
 *   (stripping the summary prefix hid the reason sentence);
 * - titled + expanded accordion: body is the remainder after the
 *   summary the user already saw while collapsed;
 * - untitled: heading IS the summary, body is only the remainder
 *   (empty when the summary is the whole text — never a repeat).
 */
fun cardBodyDisplayFa(
    textFa: String,
    titleFa: String?,
    summaryFa: String,
    expandable: Boolean,
    expanded: Boolean,
    alwaysExpanded: Boolean,
): String {
    val text = textFa.trim()
    if (titleFa == null) return cardBodyFa(text, summaryFa)
    if (alwaysExpanded || !expandable) return text
    return if (expanded) cardBodyFa(text, summaryFa) else ""
}
