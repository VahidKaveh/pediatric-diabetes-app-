package ir.example.diabetesapp.ui

/**
 * Pure text rules for accordion cards (no Compose dependency, unit
 * tested). A long warning/explanation card starts collapsed: title +
 * one short summary line. The full text is one tap away and the same
 * control collapses it again, so a long card can never push the
 * screen's buttons off the phone (real-device defect 2026-12-27).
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
