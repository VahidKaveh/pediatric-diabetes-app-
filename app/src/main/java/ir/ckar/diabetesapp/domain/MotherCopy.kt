package ir.ckar.diabetesapp.domain

/** Plain mother-facing copy helpers. Keeps medical logic and doctor
 * titration untouched while guaranteeing zero technical jargon on
 * mother-facing screens. */

const val LEARNING_NOT_AUTO_APPLIED_FA =
    "این پیشنهاد خودکار اعمال نشده؛ دوز همان دستور پزشک است."

/** Convert a domain LearningSuggestion into one short, jargon-free
 * Persian sentence for the mother. */
fun simplifyMotherSuggestion(suggestion: LearningSuggestion): String {
    val id = suggestion.id
    return when {
        id.startsWith("coef-up-") ->
            "قند بعد این وعده چند بار بالا مانده؛ با پزشک صحبت کن."
        id.startsWith("coef-down-") ->
            "قند بعد این وعده چند بار پایین آمده؛ با پزشک صحبت کن."
        id == "snack-pattern-high" ->
            "قند بعد میان‌وعده چند بار بالا رفته؛ با پزشک بررسی کن."
        id.startsWith("food-pattern-") -> {
            val foodName = id.removePrefix("food-pattern-").trim()
            if (foodName.isNotEmpty()) {
                "بعد از «$foodName» قند چند بار بیشتر بالا رفته؛ با پزشک بررسی کن."
            } else {
                "بعد از این خوراکی قند چند بار بیشتر بالا رفته؛ با پزشک بررسی کن."
            }
        }
        id == "basal-fasting-high" ->
            "قند ناشتا چند روز بالا بوده؛ درباره انسولین شبانه با پزشک صحبت کن."
        id == "basal-night-low" ->
            "قند شب یا ناشتا پایین آمده؛ با پزشک صحبت کن."
        id == "correction-sensitivity" ->
            "اثر اصلاحی با انتظار فرق داشته؛ با پزشک بررسی کن."
        id == "snack-iob-trust" ->
            "اثر انسولین قبلی در میان‌وعده فرق داشته؛ با پزشک بررسی کن."
        id == "fat-protein-late-rise" ->
            "بعد غذای چرب قند دیرتر بالا رفته؛ چک بعدی را از دست نده."
        id == "fat-protein-tip-effect" ->
            "بررسی غذای چرب در دفتر ثبت شده؛ با پزشک در میان بگذار."
        id == "morning-rise" ->
            "قند از شب تا صبح چند بار بالا رفته؛ با پزشک صحبت کن."
        id == "hypo-pattern" ->
            "افت قند چند بار تکرار شده؛ برنامه افت را با پزشک بررسی کن."
        id == "basal-timing-spread" ->
            "ساعت انسولین شبانه جابه‌جا شده؛ هر روز همان ساعت بزن."
        else ->
            "یک الگوی تکراری دیده شده؛ با پزشک بررسی کن."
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
                "قند ناشتا امروز پایین بوده؛ مدیر تنظیم انسولین شبانه را بررسی کند." to
                    "تا وقتی مدیر تأیید نکرده، هیچ مقداری خودکار عوض نمی‌شود."
            TitrationKind.BASAL_UP ->
                "قند ناشتا دو روز پشت سر هم بالا بوده؛ مدیر انسولین شبانه را بررسی کند." to
                    "تا وقتی مدیر تأیید نکرده، هیچ مقداری خودکار عوض نمی‌شود."
            TitrationKind.COEFFICIENT_UP ->
                "چند نوبت قند دو ساعت بعد غذا بالا بوده؛ مدیر مقدار انسولین غذا را بررسی کند." to
                    "هیچ تغییری خودکار انجام نمی‌شود؛ فقط با تأیید مدیر."
        }
    }
    if (watch != null) {
        val heldNote = if (watch.heldForFeverAndBasal) {
            "به‌خاطر تب یا تغییر انسولین شبانه، فعلاً تغییری پیشنهاد نمی‌شود."
        } else {
            "اگر وعده بعد هم بالا ماند، مدیر مقدار انسولین غذا را بررسی می‌کند."
        }
        return "دو نوبت قند دو ساعت بعد غذا بالا بوده." to heldNote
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
        .replace(" CKAR", "")
        .replace("CKAR ", "")
        .replace("CKAR", "")
        .replace("  ", " ")
        .trim()
