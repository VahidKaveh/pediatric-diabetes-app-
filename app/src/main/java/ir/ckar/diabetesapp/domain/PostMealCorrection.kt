package ir.ckar.diabetesapp.domain

/* Doctor order (clarified by the family):
 * at the two-hour check after breakfast/lunch/dinner, glucose above
 * 150 gets a fresh rapid correction:
 *   (glucose - 150) / 100 * current coefficient
 * rounded to the nearest pen step (fraction <half down, >half up;
 * exactly half is the family rule in roundDoctor). The meal dose itself is expected to still be
 * active and is shown, not used to cancel the doctor's correction.
 * A second correction for the same meal, another rapid after the
 * meal, or an unconfirmed rapid blocks a new automatic instruction. */

enum class PostMealCorrectionOutcome {
    NONE, INJECT, NO_INJECT_ROUNDED_ZERO, BLOCKED
}

data class PostMealCorrectionDecision(
    val outcome: PostMealCorrectionOutcome,
    val meal: MealKey? = null,
    val mealEntryKey: String? = null,
    val mealAtMs: Long? = null,
    val glucose: Double? = null,
    val coefficient: Double? = null,
    val rawCorrection: Double = 0.0,
    val suggestedUnits: Double = 0.0,
    val previousRapidUnits: Double? = null,
    val previousRapidAtMs: Long? = null,
    val reasonFa: String = "",
    /* One short line for the caregiver; calculation in reasonFa. */
    val shortFa: String = "",
)

fun decidePostMealCorrection(
    glucose: Double,
    nowMs: Long,
    entries: List<LogEntry>,
    dose: DoseSettings,
    twoHourMinutes: Int = DoctorDefaults.TWO_HOUR_MINUTES,
    illnessNow: Boolean = false,
    ketoneNow: String? = null,
    /* test29: nowMs may be a manual past stamp; gates use wall now. */
    wallNowMs: Long = nowMs,
    hypoInProgress: Boolean = false,
): PostMealCorrectionDecision {
    val wallMs = maxOf(wallNowMs, nowMs)
    if (!glucose.isFinite() || glucose <= dose.threshold) {
        return PostMealCorrectionDecision(PostMealCorrectionOutcome.NONE)
    }
    val mainMeals = setOf(MealKey.BREAKFAST, MealKey.LUNCH, MealKey.DINNER)
    val meal = entries.filter { e ->
        e.trusted && e.deletedAtMs == null && !e.isPostMealCorrection &&
            e.kind == EntryKind.MEAL && e.meal in mainMeals &&
            e.status in listOf("injected", "no_insulin", "not_injected") &&
            e.occurredAtMs <= nowMs
    }.maxByOrNull { it.occurredAtMs }
        ?: return PostMealCorrectionDecision(PostMealCorrectionOutcome.NONE)

    val elapsedMinutes = (nowMs - meal.occurredAtMs) / 60000.0
    // Doctor order is the two-hour check: 90..150 min for a 120-min
    // target. A bedtime reading hours later is NOT this correction.
    val windowStart = maxOf(60, twoHourMinutes - 30).toDouble()
    val windowEnd = (twoHourMinutes + 30).toDouble()
    if (elapsedMinutes !in windowStart..windowEnd) {
        return PostMealCorrectionDecision(PostMealCorrectionOutcome.NONE)
    }

    val mealCoeff = dose.coefficients[meal.meal] ?: Double.NaN
    val coeff = dose.correctionCoefficient ?: mealCoeff
    val previousUnits = if (meal.status == "injected") {
        meal.actualUnits ?: meal.finalUnits
    } else null
    val previousAt = if (previousUnits != null) meal.occurredAtMs else null
    fun base(
        outcome: PostMealCorrectionOutcome,
        raw: Double = 0.0,
        suggested: Double = 0.0,
        reason: String,
        short: String = "",
    ) = PostMealCorrectionDecision(
        outcome = outcome,
        meal = meal.meal,
        mealEntryKey = meal.key,
        mealAtMs = meal.occurredAtMs,
        glucose = glucose,
        coefficient = coeff,
        rawCorrection = raw,
        suggestedUnits = suggested,
        previousRapidUnits = previousUnits,
        previousRapidAtMs = previousAt,
        reasonFa = reason,
        shortFa = short.ifBlank { reason },
    )
    if (!coeff.isFinite() || coeff <= 0 || !dose.threshold.isFinite() ||
        dose.threshold <= 0 || !dose.correctionDivisor.isFinite() ||
        dose.correctionDivisor <= 0 || !dose.roundingStep.isFinite() ||
        dose.roundingStep <= 0
    ) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "ضریب اصلاحی در تنظیمات درست نیست؛ خودکار انسولین نزن و از مدیر یا تیم درمان بپرس.",
        )
    }

    if (isNightCorrectionBlockedMs(nowMs) ||
        isNightCorrectionBlockedMs(wallMs)) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "قند ${faNum(glucose)} نیمه‌شب بالاست؛ اصلاحی خودکار دو ساعت بعد غذا بین ۲۲:۳۰ تا ۰۴:۵۹ داده نمی‌شود. طبق برنامه چک شب عمل کن و اگر علامت دارد یا بالا ماند از تیم درمان بپرس.",
            short = "قند نیمه‌شب بالاست؛ اصلاحی خودکار نزن.",
        )
    }

    if (hypoInProgress) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "افت قند هنوز تمام نشده؛ اصلاحی دو ساعت بعد غذا خودکار داده نمی‌شود. اول افت را طبق برنامه تمام کن و قند را دوباره بگیر.",
            short = "افت قند هنوز تمام نشده؛ اصلاحی نزن.",
        )
    }
    val illRecent = illnessNow || ketoneNow == "large" || entries.any { e ->
        e.trusted && e.deletedAtMs == null &&
            e.occurredAtMs <= nowMs + 5 * 60000L &&
            (((e.sickDay || e.symptoms.isNotEmpty() ||
                e.snackContext.illness || e.snackContext.fever) &&
                e.occurredAtMs >= nowMs - 12 * 3600000L) ||
                (e.ketoneResult == "large" &&
                    e.occurredAtMs >= nowMs - 4 * 3600000L))
    }
    if (illRecent) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "امروز تب، بیماری، علائم خطر یا کتون زیاد ثبت شده؛ اصلاحی خودکار دو ساعت بعد غذا داده نمی‌شود. طبق برنامه روز بیماری و نظر پزشک یا تیم درمان عمل کن و قند و کتون را دوباره چک کن.",
            short = "تب، بیماری یا کتون بالاست؛ اصلاحی خودکار نزن، طبق نظر پزشک عمل کن.",
        )
    }

    val pending = entries.firstOrNull { e ->
        e.trusted && e.deletedAtMs == null && e.kind == EntryKind.MEAL &&
            e.status == "pending" &&
            ((e.occurredAtMs <= nowMs &&
                nowMs - e.occurredAtMs <= 6 * 3600000L) ||
                (e.occurredAtMs > nowMs && e.occurredAtMs <= wallMs))
    }
    if (pending != null) {
        val units = pending.actualUnits ?: pending.finalUnits
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "یک انسولین هنوز تأیید نشده" +
                (units?.let { " (${faNum(it)} واحد ساعت ${tehranTimeFa(pending.occurredAtMs)})" } ?: "") +
                "؛ اول بگو زده شده یا نه، بعد اصلاحی حساب می‌شود. پشت سر هم نزن.",
        )
    }

    val already = entries.filter { e ->
        e.trusted && e.deletedAtMs == null && e.isPostMealCorrection &&
            e.correctionForEntryKey == meal.key &&
            e.status in listOf("pending", "injected", "not_injected")
    }.maxByOrNull { it.occurredAtMs }
    if (already != null) {
        val units = already.actualUnits ?: already.finalUnits
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "برای همین ${meal.meal!!.fa} اصلاحی قبلاً ثبت شده" +
                (units?.let { " (${faNum(it)} واحد ساعت ${tehranTimeFa(already.occurredAtMs)})" } ?: "") +
                "؛ دوباره پشت سر هم نزن. اگر قند بالا ماند، طبق هشدار کتون یا تیم درمان عمل کن.",
        )
    }

    val otherRapid = entries.filter { e ->
        e.trusted && e.deletedAtMs == null && e.key != meal.key &&
            e.kind == EntryKind.MEAL && e.status == "injected" &&
            e.occurredAtMs > meal.occurredAtMs && e.occurredAtMs <= wallMs &&
            ((e.actualUnits ?: e.finalUnits ?: 0.0) > 0)
    }.maxByOrNull { it.occurredAtMs }
    if (otherRapid != null) {
        val units = otherRapid.actualUnits ?: otherRapid.finalUnits
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "بعد از ${meal.meal!!.fa} یک انسولین سریع دیگر ثبت شده" +
                (units?.let { " (${faNum(it)} واحد ساعت ${tehranTimeFa(otherRapid.occurredAtMs)})" } ?: "") +
                "؛ اصلاحی خودکار نمی‌دهم تا پشت سر هم نشود. از مدیر یا تیم درمان بپرس.",
        )
    }

    val raw = computeCorrectionRaw(
        glucose, dose.threshold, dose.correctionDivisor, coeff,
    )
    val suggested = roundDoctor(raw, dose.roundingStep, glucose, dose.threshold)
    val previousFa = if (previousUnits != null && previousAt != null) {
        " انسولین ${meal.meal!!.fa} ${faNum(previousUnits)} واحد ساعت ${tehranTimeFa(previousAt)} بوده؛ این اصلاحی جدا طبق دستور پزشک است."
    } else {
        " برای ${meal.meal!!.fa} انسولین سریع ثبت نشده؛ این اصلاحی طبق دستور پزشک است."
    }
    val roundingFa = " " + roundingExplanationFa(raw, dose.roundingStep, glucose)
    val formulaFa = "قند دو ساعت بعد ${meal.meal!!.fa} (${faNum(elapsedMinutes)} دقیقه بعد از وعده) ${faNum(glucose)} و بالای ${faNum(dose.threshold)} است. " +
        "حساب اصلاحی: (${faNum(glucose)}−${faNum(dose.threshold)})÷${faNum(dose.correctionDivisor)}×${faNum(coeff, 1)} = ${faNum(raw, 2)} واحد؛ " +
        "بعد از گرد کردن ${faNum(suggested)} واحد."
    return if (suggested > 0) {
        base(
            PostMealCorrectionOutcome.INJECT,
            raw = raw,
            suggested = suggested,
            reason = formulaFa + previousFa + roundingFa +
                " فقط همین یک اصلاحی را بزن و «زدم» را ثبت کن؛ دوباره پشت سر هم نزن.",
            short = "قند ${faNum(glucose)} بالاست. اصلاحی ${faNum(suggested)} واحد بزن.",
        )
    } else {
        base(
            PostMealCorrectionOutcome.NO_INJECT_ROUNDED_ZERO,
            raw = raw,
            suggested = 0.0,
            reason = formulaFa + previousFa + roundingFa +
                " با قلم واحدی صفر می‌شود؛ الان اصلاحی نزن.",
            short = "الان اصلاحی نزن؛ حسابش صفر واحد شد.",
        )
    }
}
