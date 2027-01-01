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
            "در $s ${mealNameFa(id)} بررسی‌شده با ضریب فعلی، $p بار قند بعد از غذا بالای ۱۸۰ بوده."
        id.startsWith("coef-down-") ->
            "در $s ${mealNameFa(id)} بررسی‌شده با ضریب فعلی، $p بار قند بعد از غذا زیر ۹۰ بوده."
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
    /* Distinct NEW pattern episodes after the feedback reopen
       it: older episodes synced late (atMs before the feedback)
       never do, and new episodes replacing aged-out ones still
       count even when the net window count is unchanged. */
    if (suggestion.patternAtMs.isNotEmpty()) {
        val newCases = suggestion.patternAtMs.count {
            it > feedback.atMs
        }
        return newCases < SUGGESTION_NEW_PATTERN_CASES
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
    /* Newest feedback per suggestion wins, never list order
       (a late sync must not resurrect an older hide/doctor). */
    val byId = feedbacks.groupBy { it.suggestionId }
        .mapValues { (_, list) -> list.maxByOrNull { it.atMs }!! }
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
            "قند بعد ${mealNameFa(id)} با دوز فعلی چند بار بالای ۱۸۰ مونده؛ با دکتر صحبت کن."
        id.startsWith("coef-down-") ->
            "قند بعد ${mealNameFa(id)} با دوز فعلی چند بار زیر ۹۰ اومده؛ با دکتر صحبت کن."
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

/** Plain, jargon-free Home card text for the deterministic doctor
 *  rules (test57). These changes apply AUTOMATICALLY and the app
 *  notifies; the card says the exact from→to values and never
 *  asks a manager to confirm. «ضریب» stays out of mother copy —
 *  «مقدار انسولین سریع» carries the same numbers. */
fun simplifyMotherTitrationFa(
    proposal: TitrationProposal?,
    watch: CoefficientWatch?,
): Pair<String, String>? {
    if (proposal != null) {
        return when (proposal.kind) {
            TitrationKind.BASAL_DOWN -> if (
                proposal.key.startsWith("basal-down:fasting:")
            ) {
                /* C54-08: fasting low = permanent doctor step. */
                ("قند ناشتا پایین بوده؛ پایه از " +
                    "${faNum(proposal.fromValue)} به " +
                    "${faNum(proposal.toValue)} واحد کمتر می‌شود.") to
                    ("برنامه طبق دستور پزشک خودش این تغییر را اعمال " +
                        "می‌کند و خبر می‌دهد؛ لازم نیست کسی تأیید " +
                        "کند. برای دیدن قندها و دلیل «توضیح تغییر» " +
                        "را بزن.")
            } else {
                /* Same-day fasting-low amount already in effect. */
                ("قند ناشتای امروز پایین بوده؛ پایه امروز " +
                    "${faNum(proposal.toValue)} واحد است به‌جای " +
                    "${faNum(proposal.fromValue)} واحد.") to
                    ("طبق دستور پزشک امروز همین مقدار کمتر را " +
                        "بزن. برای دیدن دلیل و قندها «توضیح تغییر» " +
                        "را بزن.")
            }
            TitrationKind.BASAL_UP ->
                ("قند ناشتا دو روز بالا بوده؛ پایه از " +
                    "${faNum(proposal.fromValue)} به " +
                    "${faNum(proposal.toValue)} واحد می‌شود.") to
                    ("برنامه طبق دستور پزشک خودش این تغییر را اعمال " +
                        "می‌کند و خبر می‌دهد؛ لازم نیست کسی تأیید " +
                        "کند. برای دیدن قندها و دلیل «توضیح تغییر» " +
                        "را بزن.")
            TitrationKind.COEFFICIENT_DOWN ->
                ("قند بعد غذا پایین بوده؛ مقدار انسولین سریع از " +
                    "${faNum(proposal.fromValue, 1)} به " +
                    "${faNum(proposal.toValue, 1)} می‌شود.") to
                    ("برنامه طبق دستور پزشک خودش این تغییر را اعمال " +
                        "می‌کند و خبر می‌دهد؛ از وعده بعد با مقدار " +
                        "تازه حساب می‌شود و لازم نیست کسی تأیید " +
                        "کند. برای دیدن قندها و دلیل «توضیح تغییر» " +
                        "را بزن.")
            TitrationKind.COEFFICIENT_UP ->
                ("قند بعد غذا چند بار بالا بوده؛ مقدار انسولین " +
                    "سریع از ${faNum(proposal.fromValue, 1)} به " +
                    "${faNum(proposal.toValue, 1)} می‌شود.") to
                    ("برنامه طبق دستور پزشک خودش این تغییر را اعمال " +
                        "می‌کند و خبر می‌دهد؛ از وعده بعد با مقدار " +
                        "تازه حساب می‌شود و لازم نیست کسی تأیید " +
                        "کند. برای دیدن قندها و دلیل «توضیح تغییر» " +
                        "را بزن.")
        }
    }
    if (watch != null) {
        val heldNote = if (watch.heldForFeverAndBasal) {
            "فعلاً مقدار انسولین سریع عوض نمی‌شود تا اثر تب/بیماری " +
                "یا تغییر پایه با آن قاطی نشود."
        } else {
            "اگر این وعده هم دو ساعت بعد بالا ماند، مقدار انسولین " +
                "سریع از ${faNum(watch.fromCoefficient, 1)} به " +
                "${faNum(watch.toCoefficient, 1)} می‌شود و برنامه " +
                "خودش اعمال می‌کند و خبر می‌دهد."
        }
        val countFa = if (watch.streak == 2) "دو بار"
            else "${faNum(watch.streak)} بار"
        return "قند بعد غذا $countFa بالا بوده." to heldNote
    }
    return null
}

/** test57: Home card for a change already applied (possibly on
 *  the other phone), shown while it is fresh. Same plain numbers,
 *  no manager action. */
fun simplifyMotherAppliedTitrationFa(
    applied: TitrationApplied,
): Pair<String, String> = when (applied.kind) {
    TitrationKind.BASAL_DOWN ->
        ("انسولین پایه از ${faNum(applied.fromValue)} به " +
            "${faNum(applied.toValue)} واحد شد.") to
            "طبق دستور پزشک اعمال شد و از الان همین مقدار حساب " +
            "می‌شود. برای دیدن دلیل و قندها «توضیح تغییر» را بزن."
    TitrationKind.BASAL_UP ->
        ("انسولین پایه از ${faNum(applied.fromValue)} به " +
            "${faNum(applied.toValue)} واحد شد.") to
            "طبق دستور پزشک اعمال شد و از الان همین مقدار حساب " +
            "می‌شود. برای دیدن دلیل و قندها «توضیح تغییر» را بزن."
    TitrationKind.COEFFICIENT_UP, TitrationKind.COEFFICIENT_DOWN ->
        ("مقدار انسولین سریع از ${faNum(applied.fromValue, 1)} " +
            "به ${faNum(applied.toValue, 1)} شد.") to
            "طبق دستور پزشک اعمال شد؛ از وعده بعد با مقدار تازه " +
            "حساب می‌شود. برای دیدن دلیل و قندها «توضیح تغییر» " +
            "را بزن."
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

private fun mealNameFa(suggestionId: String): String =
    when (suggestionId.substringAfterLast('-')) {
        "breakfast" -> "صبحانه"
        "lunch" -> "ناهار"
        "dinner" -> "شام"
        else -> "وعده"
    }

/* ---------- test63: confirm-button gate + plain sync copy ----------
 * The confirm card must not demand a written reason when the
 * typed actual units EQUAL the proposal, nor when the record
 * already carries a written
 * duplicateReason — the button stayed grey with no hint why.
 * One pure gate now decides, shared by the result card and the
 * pending-confirm card, and always says what is missing. */
data class ConfirmGate(val enabled: Boolean, val hintFa: String?)

fun confirmInjectGate(
    actualText: String,
    proposedUnits: Double?,
    duplicateWarning: Boolean,
    reason: String,
    warningsAcked: Boolean,
): ConfirmGate {
    if (!warningsAcked) return ConfirmGate(
        false, "اول هشدارها را بخوان و تیک تأیید را بزن.")
    val actual = if (actualText.isBlank()) null
        else parseDecimalInput(actualText)
    if (actualText.isNotBlank() &&
        (actual == null || actual <= 0 || actual > 30)
    ) return ConfirmGate(
        false,
        "عدد واقعی درست نیست؛ بین ۱ تا ۳۰ واحد بنویس یا خالی بگذار.")
    val differs = actual != null &&
        (proposedUnits == null ||
            kotlin.math.abs(actual - proposedUnits) > 1e-9)
    if ((duplicateWarning || differs) && reason.trim().length < 2) {
        return ConfirmGate(
            false,
            if (differs && !duplicateWarning)
                "عدد واقعی با پیشنهاد فرق دارد؛ دلیلش را در کادر " +
                    "«دلیل» بنویس تا دکمه فعال شود."
            else
                "برای فعال‌شدن دکمه، دلیل را در کادر «دلیل» بنویس؛ " +
                    "مثلاً: اصلاحی با میان‌وعده یکجا شد.")
    }
    return ConfirmGate(true, null)
}

/** Warnings shown on the pending-confirm card: exact repeats are
 *  dropped, and the generic «previous rapid still active» warning
 *  is superseded by the duplicate-dose card + reason field (the
 *  same text twice only confuses). */
fun visiblePendingWarnings(
    warnings: List<String>, duplicateWarning: Boolean,
): List<String> = warnings.distinct().filterNot {
    duplicateWarning && it.contains("انسولین سریع قبلی")
}

/** Warnings may arrive from another client/server writer as one
 * string instead of a JSON list. UI and confirm logic must parse
 * them identically; otherwise the controller can demand a tick
 * that the screen never renders. */
fun payloadWarningsFa(value: Any?): List<String> = when (value) {
    is String -> listOf(value.trim()).filter { it.isNotEmpty() }
    is List<*> -> value.mapNotNull {
        (it as? String)?.trim()?.takeIf { text -> text.isNotEmpty() }
    }.distinct()
    else -> emptyList()
}

/* test63: one plain sync-failure sentence for the mother — what
 * happened, that nothing is lost, the exact next tap, and the
 * safety line (never re-inject because sync failed). */
const val SYNC_FAILED_MOTHER_FA =
    "یک ثبت هنوز به سرور نرسیده؛ روی همین گوشی ذخیره است و پاک " +
        "نشده. اینترنت را چک کن و دکمهٔ «همین حالا همگام کن» را " +
        "بزن. اگر باز نشد، به مدیر بگو. انسولین را دوباره نزن."

/** Plain version of a parked-record reason for the sync screen.
 *  Known technical server reasons become one clear action; an
 *  unknown reason is kept (manager diagnosis) with the action. */
fun failedSyncReasonMotherFa(raw: String?): String {
    val r = raw?.trim().orEmpty()
    return when {
        r.isEmpty() -> SYNC_FAILED_MOTHER_FA
        r.contains("انسولین فعال") || r.contains("بازه هشدار") ||
            r.contains("دوز تکراری") ->
            "این ثبت روی گوشی ذخیره است و پاک نشده. دکمهٔ «تلاش " +
                "دوباره» را بزن؛ اگر باز نشد، به مدیر بگو. " +
                "انسولین را دوباره نزن."
        else -> "$r روی گوشی ذخیره است و پاک نشده؛ «تلاش دوباره» " +
            "را بزن و اگر باز نشد به مدیر بگو."
    }
}
