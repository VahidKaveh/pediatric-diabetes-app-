package ir.ckar.diabetesapp.domain

/** Plain mother-facing copy helpers. Keeps medical logic and doctor
 * titration untouched while guaranteeing zero technical jargon on
 * mother-facing screens. */

/* test51: the fixed sentence under every learning suggestion.
   The dose is the doctor's; a suggestion never changes it. */
const val LEARNING_NOT_AUTO_APPLIED_FA =
    "دوز را خودت عوض نکن."

/** test51: simple-ratio evidence for the mother — «۴ بار از ۶ بار»,
 *  never a percent and never a model term. Counts come from the
 *  suggestion's own pattern/sample counts; where the two are the
 *  same number by construction (correction / snack-trust / hypo /
 *  basal-timing) a plain count sentence is used instead of a
 *  meaningless ratio. */
fun simpleSuggestionEvidenceFa(suggestion: LearningSuggestion): String {
    val p = faNum(suggestion.patternCount)
    val s = faNum(suggestion.sampleCount)
    val id = suggestion.id
    return when {
        id.startsWith("coef-up-") ->
            "در $s وعده اخیر، $p بار قند دو ساعت بعد بالا بوده."
        id.startsWith("coef-down-") ->
            "در $s وعده اخیر، $p بار قند دو ساعت بعد پایین بوده."
        id == "snack-pattern-high" ->
            "در $s میان‌وعده اخیر، $p بار قند بعدش بالا بوده."
        id.startsWith("food-pattern-") ->
            "در $s وعده اخیر با این خوراکی، $p بار قند بالا بوده."
        id == "basal-fasting-high" ->
            "در $s تست ناشتای اخیر، $p بار قند بالا بوده."
        id == "basal-night-low" ->
            "قند شب یا ناشتا $p بار پایین ثبت شده."
        id == "correction-sensitivity" ->
            "در $s وعده اخیر، اثر اصلاحی با انتظار فرق داشته."
        id == "snack-iob-trust" ->
            "در $s میان‌وعده اخیر، اثر انسولین قبلی فرق داشته."
        id == "fat-protein-late-rise" ->
            "در $s وعده چرب اخیر، $p بار قند دیرتر بالا رفته."
        id == "fat-protein-tip-effect" ->
            "در $s وعده چرب اخیر این الگو دیده شده."
        id == "morning-rise" ->
            "در $s شب اخیر، $p بار قند تا صبح زیاد بالا رفته."
        id == "hypo-pattern" ->
            "در دو هفته اخیر $p بار افت قند ثبت شده."
        id == "basal-timing-spread" ->
            "در $s تزریق پایه اخیر، ساعت تزریق جابه‌جا بوده."
        else -> "این الگو $p بار از $s بار دیده شده."
    }
}

/* ---------- test51 suggestion feedback (hide / doctor) ---------- */

/** What the family did with a suggestion: raised it with the
 *  doctor, or asked not to see it for now. Both hide it the same
 *  way; the action is kept so the record stays honest. */
enum class SuggestionFeedbackAction { DOCTOR_DONE, HIDE_FOR_NOW }

data class SuggestionFeedback(
    val suggestionId: String,
    val action: SuggestionFeedbackAction,
    val atMs: Long,
    /* Pattern/sample counts at feedback time: the baseline for
       «a meaningful new pattern brings it back». Null patternCount
       = baseline unknown (old/partial record): the early-return
       rule then never fires and only the 21 days apply. */
    val patternCount: Int?,
    val sampleCount: Int,
)

const val SUGGESTION_HIDE_DAYS = 21
/* More than 2 NEW pattern cases since the feedback = a meaningful
   new pattern; the suggestion returns even inside the 21 days. */
const val SUGGESTION_NEW_PATTERN_CASES = 3

/** Hidden while inside 21 days of the feedback AND no meaningful
 *  new pattern (≥3 new pattern cases) has appeared since. A
 *  resolved pattern produces no suggestion at all, so nothing here
 *  can resurrect a stale card. Feedback never touches dose,
 *  coefficient, basal or any alarm. */
fun isSuggestionHidden(
    suggestion: LearningSuggestion,
    feedback: SuggestionFeedback?,
    nowMs: Long,
): Boolean {
    if (feedback == null || feedback.suggestionId != suggestion.id) {
        return false
    }
    /* Clock skew: a feedback stamped in the future (clock set
       forward, then corrected) must not hide for atMs+21d. Beyond
       a small tolerance it is ignored — showing the suggestion is
       the safe direction. */
    if (feedback.atMs > nowMs + 5 * 60000L) return false
    if (nowMs - feedback.atMs >= SUGGESTION_HIDE_DAYS * 86400000L) {
        return false
    }
    val baseline = feedback.patternCount
    if (baseline != null &&
        suggestion.patternCount - baseline >=
        SUGGESTION_NEW_PATTERN_CASES
    ) {
        return false
    }
    return true
}

/** Pattern counts are window counts and can DECREASE as old cases
 *  age out. Lower a feedback baseline to the current count when it
 *  drops, so «3 new cases» is measured from the trough, not from a
 *  stale peak that new cases must first climb back to. */
fun rebaseSuggestionFeedbacks(
    suggestions: List<LearningSuggestion>,
    feedbacks: List<SuggestionFeedback>,
): List<SuggestionFeedback> = feedbacks.map { fb ->
    val current = suggestions.firstOrNull { it.id == fb.suggestionId }
    val baseline = fb.patternCount
    if (current != null && baseline != null &&
        current.patternCount < baseline
    ) {
        fb.copy(patternCount = current.patternCount)
    } else {
        fb
    }
}

fun visibleSuggestions(
    suggestions: List<LearningSuggestion>,
    feedbacks: List<SuggestionFeedback>,
    nowMs: Long,
): List<LearningSuggestion> {
    val byId = feedbacks.associateBy { it.suggestionId }
    return suggestions.filter {
        !isSuggestionHidden(it, byId[it.id], nowMs)
    }
}

/** Convert a domain LearningSuggestion into one short, jargon-free
 * Persian sentence for the mother. */
fun simplifyMotherSuggestion(suggestion: LearningSuggestion): String {
    val id = suggestion.id
    return when {
        id.startsWith("coef-up-") ->
            "قند بعد این وعده چند بار بالا مونده؛ با دکتر صحبت کن."
        id.startsWith("coef-down-") ->
            "قند بعد این وعده چند بار پایین اومده؛ با دکتر صحبت کن."
        id == "snack-pattern-high" ->
            "قند بعد میان‌وعده چند بار بالا رفته؛ با دکتر بررسی کن."
        id.startsWith("food-pattern-") -> {
            val foodName = id.removePrefix("food-pattern-").trim()
            if (foodName.isNotEmpty()) {
                "بعد از «$foodName» قند چند بار بیشتر بالا رفته؛ با پزشک بررسی کن."
            } else {
                "بعد از این خوراکی قند چند بار بیشتر بالا رفته؛ با دکتر بررسی کن."
            }
        }
        id == "basal-fasting-high" ->
            "قند ناشتا چند روز بالا بوده؛ درباره انسولین پایه با دکتر صحبت کن."
        id == "basal-night-low" ->
            "قند شب یا ناشتا پایین اومده؛ با دکتر صحبت کن."
        id == "correction-sensitivity" ->
            "اثر اصلاحی با انتظار فرق داشته؛ با دکتر بررسی کن."
        id == "snack-iob-trust" ->
            "اثر انسولین قبلی در میان‌وعده فرق داشته؛ با دکتر بررسی کن."
        id == "fat-protein-late-rise" ->
            "بعد غذای چرب قند دیرتر بالا رفته؛ چک بعدی رو از دست نده."
        id == "fat-protein-tip-effect" ->
            "بررسی غذای چرب در دفتر ثبت شده؛ با دکتر در میون بذار."
        id == "morning-rise" ->
            "قند از شب تا صبح چند بار بالا رفته؛ با دکتر صحبت کن."
        id == "hypo-pattern" ->
            "افت قند چند بار تکرار شده؛ برنامه افت رو با دکتر بررسی کن."
        id == "basal-timing-spread" ->
            "ساعت انسولین پایه جابه‌جا شده؛ هر روز همون ساعت بزن."
        else ->
            "یک الگوی تکراری دیده شده؛ با دکتر بررسی کن."
    }
}

/** Full plain note shown under the dose result card. */
fun formatLearningNoteFa(suggestion: LearningSuggestion): String =
    "${simplifyMotherSuggestion(suggestion)} $LEARNING_NOT_AUTO_APPLIED_FA"

/** Pick the single most relevant learning suggestion for a meal/dose
 * result screen (preferring current meal, then general high-value
 * patterns). Returns null when there are no suggestions. */
fun pickLearningSuggestionForMeal(
    suggestions: List<LearningSuggestion>,
    mealWire: String,
): LearningSuggestion? {
    if (suggestions.isEmpty()) return null
    return suggestions.firstOrNull { it.id == "coef-up-$mealWire" }
        ?: suggestions.firstOrNull { it.id == "coef-down-$mealWire" }
        ?: suggestions.firstOrNull {
            mealWire == "snack" && (it.id == "snack-pattern-high" || it.id == "snack-iob-trust")
        }
        ?: suggestions.firstOrNull { it.id == "hypo-pattern" }
        ?: suggestions.firstOrNull { it.id.startsWith("food-pattern-") }
        ?: suggestions.first()
}

/** Plain, jargon-free Home card text for clinician titration warnings/proposals. */
fun simplifyMotherTitrationFa(
    proposal: TitrationProposal?,
    watch: CoefficientWatch?,
): Pair<String, String>? {
    if (proposal != null) {
        return when (proposal.kind) {
            TitrationKind.BASAL_DOWN ->
                /* test48: cause may be any low today, not fasting. */
                "امروز قند پایین ثبت شده." to
                    "مدیر انسولین پایه رو بررسی کنه؛ خودکار عوض نمی‌شه."
            TitrationKind.BASAL_UP ->
                "قند ناشتا دو روز بالا بوده." to
                    "مدیر انسولین پایه رو بررسی کنه؛ خودکار عوض نمی‌شه."
            TitrationKind.COEFFICIENT_UP ->
                "قند بعد غذا چند بار بالا بوده." to
                    "مدیر مقدار انسولین را بررسی کند؛ خودکار عوض نمی‌شود."
        }
    }
    if (watch != null) {
        val heldNote = if (watch.heldForFeverAndBasal) {
            "فعلاً تغییری پیشنهاد نمی‌شود."
        } else {
            "اگر وعده بعد هم بالا ماند، مدیر بررسی می‌کند."
        }
        return "قند بعد غذا دو بار بالا بوده." to heldNote
    }
    return null
}

/** Replace any leftover technical terms in mother-facing labels. */
fun stripMotherJargon(text: String): String =
    text
        .replace("اصلاحیِ مستقل", "اصلاحی جدا")
        .replace("اصلاحی مستقل", "اصلاحی جدا")
        .replace("همگام‌سازی", "ذخیره در سرور")
        .replace("تیتراسیون", "تغییر پله‌ای")
        .replace("ضریب غذا و اصلاحی", "مقدار انسولین")
        .replace("ضریب اصلاحی", "مقدار اصلاحی")
        .replace("ضریب غذا", "مقدار انسولین غذا")
        .replace("ضریب", "مقدار انسولین")
        .replace("پایش هوشمند CKAR", "تحلیل دفتر")
        .replace("یادآوری CKAR", "یادآوری قند")
        .replace("انسولین فعال", "انسولین قبلی")
        .replace("کربوهیدرات", "قند غذا")
        .replace(" CKAR", "")
        .replace("CKAR ", "")
        .replace("CKAR", "")
        .replace("  ", " ")
        .trim()
