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
        val rest = text.removePrefix(summary)
            .trimStart(' ', '؛', '.', ':', '\n')
        if (rest.isNotEmpty()) return rest
    }
    return text
}
