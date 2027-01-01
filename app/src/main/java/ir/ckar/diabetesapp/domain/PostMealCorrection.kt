package ir.ckar.diabetesapp.domain

/* Doctor order (clarified by the family):
 * at the two-hour check after breakfast/lunch/dinner, glucose above
 * 150 gets a fresh rapid correction:
 *   (glucose - 150) / 100 * current coefficient
 * rounded to the nearest pen step (fraction <half down, >half up;
 * exactly half is the family rule in roundDoctor). The meal dose itself is expected to still be
 * active and is shown, not used to cancel the doctor's correction:
 * full IOB subtraction would zero this correction almost always.
 * test38 exception: when another rapid was injected less than
 * 120 min BEFORE the meal dose (the two injections overlap), the
 * correction drops ONE pen step, never below one step when the
 * formula reached one step. That reduction is a stacking guard,
 * not a doctor order, and the text says so.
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
    /* Rounded doctor-formula units BEFORE any overlap reduction. */
    val formulaUnits: Double = 0.0,
    /* Final units to inject (suggestedUnits). */
    val suggestedUnits: Double = 0.0,
    /* Still-active insulin at decision time when an overlap
       reduction was considered; null when not applicable. */
    val activeInsulin: Double? = null,
    /* Pen units actually removed for overlap (formula - final). */
    val deductionUnits: Double = 0.0,
    /* test38 review: the overlapping rapid before the meal, so the
       server can verify the stacked pair instead of trusting any
       active-insulin number. */
    val overlapRapidUnits: Double? = null,
    val overlapRapidAtMs: Long? = null,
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
    /* test49: identity/time of the actual fingerstick. */
    glucoseMeasuredAtMs: Long? = null,
): PostMealCorrectionDecision {
    val wallMs = maxOf(wallNowMs, nowMs)
    if (!glucose.isFinite() || glucose <= dose.threshold) {
        return PostMealCorrectionDecision(PostMealCorrectionOutcome.NONE)
    }
    val mainMeals = setOf(MealKey.BREAKFAST, MealKey.LUNCH, MealKey.DINNER)
    val measuredMs = glucoseMeasuredAtMs ?: nowMs
    /* test49: eligibility is the real main meal, not its injection
       status — a no_insulin dinner still has a doctor-ordered
       two-hour check. Previous-rapid accounting below stays
       injected-only. */
    val meal = entries.filter { e ->
        e.safetyRecord && e.deletedAtMs == null &&
            !e.isPostMealCorrection &&
            e.kind == EntryKind.MEAL && e.meal in mainMeals &&
            e.status in listOf("injected", "no_insulin", "not_injected") &&
            ((e.foodUnits ?: 0.0) > 0 || e.status == "injected") &&
            e.occurredAtMs <= measuredMs
    }.maxByOrNull { it.occurredAtMs }
        ?: return PostMealCorrectionDecision(PostMealCorrectionOutcome.NONE)

    val elapsedMinutes = (measuredMs - meal.occurredAtMs) / 60000.0
    // Doctor order is the two-hour check: 90..150 min for a 120-min
    // target. A bedtime reading hours later is NOT this correction.
    val windowStart = maxOf(60, twoHourMinutes - 30).toDouble()
    val windowEnd = (twoHourMinutes + 30).toDouble()
    if (elapsedMinutes !in windowStart..windowEnd) {
        return PostMealCorrectionDecision(PostMealCorrectionOutcome.NONE)
    }

    /* Food eaten after the meal starts a new cycle: the old
       meal's correction must not stack on it. */
    val foodAfter = entries.filter { e ->
        e.safetyRecord && e.deletedAtMs == null && !e.isPostMealCorrection &&
            e.kind == EntryKind.MEAL && e.key != meal.key &&
            e.status in listOf("injected", "no_insulin", "not_injected") &&
            ((e.foodUnits ?: 0.0) > 0 || e.status == "injected") &&
            e.occurredAtMs > meal.occurredAtMs &&
            e.occurredAtMs <= nowMs
    }.maxByOrNull { it.occurredAtMs }
    if (foodAfter != null) {
        return PostMealCorrectionDecision(
            outcome = PostMealCorrectionOutcome.BLOCKED,
            meal = meal.meal,
            mealEntryKey = meal.key,
            mealAtMs = meal.occurredAtMs,
            glucose = glucose,
            reasonFa = "بعد از ${meal.meal!!.fa} خوراکی دیگری ساعت " +
                "${tehranTimeFa(foodAfter.occurredAtMs)} ثبت شده؛ الان " +
                "اصلاحی جدا نزن تا با انسولین و اثر همان خوراکی روی هم " +
                "نیفتد. ساعت ${tehranTimeFa(foodAfter.occurredAtMs + 2 * 3600000L)} " +
                "یا قبل از وعده بعد، هرکدام زودتر است، قند را دوباره بگیر " +
                "تا با عدد تازه حساب شود. اگر کتون یا علامت خطر بود با " +
                "تیم درمان تماس بگیر.",
            shortFa = "الان اصلاحی جدا نزن؛ بعد از خوراکی تازه قند را دوباره بگیر.",
        )
    }
    val mealCoeff = dose.coefficients[meal.meal] ?: Double.NaN
    /* test47: one shared coefficient; a separate correction
       coefficient never changes the doctor formula. */
    val coeff = mealCoeff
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
        formula: Double = 0.0,
        active: Double? = null,
        deduction: Double = 0.0,
        overlapUnits: Double? = null,
        overlapAt: Long? = null,
    ) = PostMealCorrectionDecision(
        outcome = outcome,
        meal = meal.meal,
        mealEntryKey = meal.key,
        mealAtMs = meal.occurredAtMs,
        glucose = glucose,
        coefficient = coeff,
        rawCorrection = raw,
        formulaUnits = formula,
        suggestedUnits = suggested,
        activeInsulin = active,
        deductionUnits = deduction,
        overlapRapidUnits = overlapUnits,
        overlapRapidAtMs = overlapAt,
        previousRapidUnits = previousUnits,
        previousRapidAtMs = previousAt,
        reasonFa = reason,
        shortFa = short.ifBlank { reason },
    )
    /* test47: a historical manual record never creates a current
       injection instruction. */
    if (wallMs - nowMs > 30 * 60000L || wallMs - measuredMs > 30 * 60000L) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "این قند با ساعت قدیمی ثبت شده؛ برای تزریق الان " +
                "قند تازه بگیر. ثبت تاریخی دستور تزریق فعلی نمی‌سازد.",
            short = "قند تازه بگیر؛ این ثبت قدیمی است.",
        )
    }
    if (!coeff.isFinite() || coeff <= 0 ||
        (dose.correctionCoefficient != null &&
            kotlin.math.abs(dose.correctionCoefficient - coeff) > 1e-9) ||
        !dose.threshold.isFinite() ||
        dose.threshold <= 0 || !dose.correctionDivisor.isFinite() ||
        dose.correctionDivisor <= 0 || !dose.roundingStep.isFinite() ||
        dose.roundingStep <= 0
    ) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "ضریب اصلاحی در تنظیمات درست نیست؛ الان انسولین نزن. ضریب دستور پزشک را در تنظیمات درست کن، بعد قند را دوباره وارد کن.",
        )
    }

    // test35: official 2h post-meal correction stays available at night
    // per doctor order; night block applies only to standalone/snack.

    if (hypoInProgress) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "افت قند هنوز تمام نشده؛ اصلاحی دو ساعت بعد غذا خودکار داده نمی‌شود. اول افت را طبق برنامه تمام کن و قند را دوباره بگیر.",
            short = "افت قند هنوز تمام نشده؛ اصلاحی نزن.",
        )
    }
    /* test47: illness/ketone state is judged at wall-clock now,
       not at a manual past stamp — a sick entry logged after the
       manual time still blocks a dose given now. */
    val illRecent = illnessNow || ketoneNow == "large" || entries.any { e ->
        e.safetyRecord && e.deletedAtMs == null &&
            e.occurredAtMs <= wallMs + 5 * 60000L &&
            (((e.sickDay || e.symptoms.isNotEmpty() ||
                e.snackContext.illness || e.snackContext.fever) &&
                e.occurredAtMs >= wallMs - 12 * 3600000L) ||
                (e.ketoneResult == "large" &&
                    e.occurredAtMs >= wallMs - 4 * 3600000L))
    }
    if (illRecent) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "امروز تب، بیماری، علائم خطر یا کتون زیاد ثبت شده؛ اصلاحی خودکار دو ساعت بعد غذا داده نمی‌شود. طبق برنامه روز بیماری و نظر پزشک یا تیم درمان عمل کن و قند و کتون را دوباره چک کن.",
            short = "تب، بیماری یا کتون بالاست؛ اصلاحی خودکار نزن، طبق نظر پزشک عمل کن.",
        )
    }

    val pending = entries.openPendingMeals().firstOrNull { e ->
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
        e.safetyRecord && e.deletedAtMs == null && e.isPostMealCorrection &&
            e.correctionForEntryKey == meal.key &&
            e.status in listOf("pending", "injected", "not_injected")
    }.maxByOrNull { it.occurredAtMs }
    if (already != null) {
        val units = already.actualUnits ?: already.finalUnits
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "برای همین ${meal.meal!!.fa} اصلاحی قبلاً ثبت شده" +
                (units?.let { " (${faNum(it)} واحد ساعت ${tehranTimeFa(already.occurredAtMs)})" } ?: "") +
                "؛ الان اصلاحی دیگری نزن. ساعت ${tehranTimeFa(already.occurredAtMs + 2 * 3600000L)} یا قبل از وعده بعد، هرکدام زودتر است، قند را دوباره بگیر. اگر کتون یا علامت خطر بود با تیم درمان تماس بگیر.",
        )
    }

    val otherRapid = entries.filter { e ->
        /* DeepSeek test49: unverified imported rapid also blocks. */
        e.deletedAtMs == null && e.key != meal.key &&
            e.kind == EntryKind.MEAL && e.status == "injected" &&
            /* test47: a distinct rapid stamped at the same minute
               as the meal is still another injection. */
            e.rapidAtMs >= meal.occurredAtMs && e.rapidAtMs <= wallMs &&
            ((e.actualUnits ?: e.finalUnits ?: 0.0) > 0)
    }.maxByOrNull { it.rapidAtMs }
    if (otherRapid != null) {
        val units = otherRapid.actualUnits ?: otherRapid.finalUnits
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "بعد از ${meal.meal!!.fa} یک انسولین سریع دیگر ثبت شده" +
                (units?.let { " (${faNum(it)} واحد ساعت ${tehranTimeFa(otherRapid.rapidAtMs)})" } ?: "") +
                " و هنوز اثر دارد؛ الان اصلاحی جدا نزن تا انسولین‌ها روی هم نیفتند. ساعت ${tehranTimeFa(otherRapid.rapidAtMs + 2 * 3600000L)} یا قبل از وعده بعد، هرکدام زودتر است، قند را دوباره بگیر تا با عدد تازه حساب شود. اگر کتون یا علامت خطر بود با تیم درمان تماس بگیر.",
        )
    }

    /* DeepSeek test49 r2: unverified rapid before the meal is
       still possibly-active insulin at correction time. */
    val unverifiedRapid = entries.any { e ->
        e.unverifiedImport && e.deletedAtMs == null &&
            e.key != meal.key && e.kind == EntryKind.MEAL &&
            e.status == "injected" &&
            ((e.actualUnits ?: e.finalUnits ?: 0.0) > 0) &&
            wallMs - e.rapidAtMs in 0..4 * 3600000L
    }
    if (unverifiedRapid) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            reason = "یک انسولین سریع واردشده و بازبینی‌نشده در " +
                "دفتر هست؛ اول در دفتر مشخص کن واقعاً زده شده یا اشتباه " +
                "است، بعد قند را دوباره وارد کن تا اصلاحی پشت سر هم نشود.",
        )
    }

    val raw = computeCorrectionRaw(
        glucose, dose.threshold, dose.correctionDivisor, coeff,
    )
    val formulaUnits = roundDoctor(raw, dose.roundingStep, glucose, dose.threshold)
    /* test61: same hard plausibility gate as meal dosing. A critical
       glucose or an implausible correction never becomes INJECT. */
    val (safetyLevel, safetyReasons) = doseSafetyLevel(
        glucose, 0.0, maxOf(raw, formulaUnits))
    if (safetyLevel == DoseSafetyLevel.HARD) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            raw = raw, suggested = 0.0,
            reason = doseHardBlockFa(
                glucose, 0.0, formulaUnits, safetyReasons),
            short = if (DoseSafetyReason.GLUCOSE in safetyReasons) {
                "قند خیلی بالاست؛ اصلاحی خودکار نزن، کتون را چک کن و فوری با تیم درمان تماس بگیر."
            } else {
                "این حساب استاندارد نیست؛ قند را دوباره بگیر و مقدار را چک کن. اگر همان بود و کتون یا علامت خطر داشتی با تیم درمان تماس بگیر."
            },
            formula = formulaUnits,
        )
    }
    /* test38 overlap: another injected rapid less than 120 min
       before this meal's dose. Only then does the correction drop
       one pen step, with a one-step floor when the formula reached
       one step; a formula that rounded to zero stays zero. */
    val overlapRapids = if (previousUnits != null && previousUnits > 0) {
        entries.filter { e ->
            e.safetyRecord && e.deletedAtMs == null && e.key != meal.key &&
                e.kind == EntryKind.MEAL && e.status == "injected" &&
                e.rapidAtMs < meal.occurredAtMs &&
                meal.occurredAtMs - e.rapidAtMs <
                (OVERLAP_WINDOW_MINUTES * 60000).toLong() &&
                ((e.actualUnits ?: e.finalUnits ?: 0.0) > 0)
        }
    } else emptyList()
    val hasOverlap = overlapRapids.isNotEmpty()
    val latestOverlap = overlapRapids.maxByOrNull { it.rapidAtMs }
    val suggested = if (hasOverlap && formulaUnits >= dose.roundingStep) {
        maxOf(dose.roundingStep, formulaUnits - dose.roundingStep)
    } else formulaUnits
    val deductionUnits = formulaUnits - suggested
    /* Still-active insulin now: the meal dose plus the overlapping
       earlier dose(s), quadratic model. Shown for the record and
       the plain explanation; it is NOT subtracted in full. */
    val activeInsulin = if (hasOverlap) {
        val durationHours = dose.snackRule.insulinDurationHours
        quadraticActiveInsulin(
            previousUnits ?: 0.0,
            (nowMs - meal.occurredAtMs) / 60000.0, durationHours,
        ) + overlapRapids.sumOf { e ->
            quadraticActiveInsulin(
                e.actualUnits ?: e.finalUnits ?: 0.0,
                (nowMs - e.rapidAtMs) / 60000.0, durationHours,
            )
        }
    } else null
    val previousFa = if (previousUnits != null && previousAt != null) {
        " انسولین ${meal.meal!!.fa} ${faNum(previousUnits)} واحد ساعت ${tehranTimeFa(previousAt)} بوده؛ فرمول این اصلاحی طبق دستور پزشک است."
    } else {
        " برای ${meal.meal!!.fa} انسولین سریع ثبت نشده؛ این اصلاحی طبق دستور پزشک است."
    }
    val overlapFa = when {
        deductionUnits > 0 ->
            " ولی چون تزریق سریع قبلی کمتر از دو ساعت پیش از وعده " +
                "بوده و انسولین‌ها روی هم افتاده‌اند (هنوز حدود " +
                "${faNum(activeInsulin ?: 0.0, 1)} واحد اثر فعال حساب " +
                "می‌شود)، ${faNum(deductionUnits)} واحد کم شد و دوز نهایی " +
                "${faNum(suggested)} واحد است. این کم‌کردن دستور " +
                "پزشک نیست؛ برای روی‌هم نیفتادن انسولین‌هاست."
        hasOverlap && formulaUnits > 0 ->
            " تزریق سریع قبلی کمتر از دو ساعت پیش از وعده بوده و " +
                "انسولین‌ها روی هم افتاده‌اند، ولی فرمول فقط " +
                "${faNum(formulaUnits)} واحد است و از ${faNum(dose.roundingStep)} واحد کمتر " +
                "نمی‌شود؛ دوز نهایی همان ${faNum(suggested)} واحد است."
        else -> ""
    }
    val roundingFa = " " + roundingExplanationFa(raw, dose.roundingStep, glucose)
    val formulaFa = "قند دو ساعت بعد ${meal.meal!!.fa} (${faNum(elapsedMinutes)} دقیقه بعد از وعده) ${faNum(glucose)} و بالای ${faNum(dose.threshold)} است. " +
        "حساب اصلاحی: (${faNum(glucose)}−${faNum(dose.threshold)})÷${faNum(dose.correctionDivisor)}×${faNum(coeff, 1)} = ${faNum(raw, 2)} واحد؛ " +
        "فرمول بعد از گرد کردن ${faNum(formulaUnits)} واحد شد."
    return if (suggested > 0) {
        base(
            PostMealCorrectionOutcome.INJECT,
            raw = raw,
            suggested = suggested,
            reason = (if (safetyLevel == DoseSafetyLevel.HIGH) {
                doseHighWarningFa(glucose, 0.0, formulaUnits, safetyReasons) + " "
            } else "") + formulaFa + overlapFa + previousFa + roundingFa +
                " فقط همین یک اصلاحی را بزن و «زدم» را ثبت کن؛ دوباره پشت سر هم نزن.",
            short = "قند ${faNum(glucose)} بالاست. اصلاحی ${faNum(suggested)} واحد بزن.",
            formula = formulaUnits,
            active = activeInsulin,
            deduction = deductionUnits,
            overlapUnits = latestOverlap?.let {
                it.actualUnits ?: it.finalUnits
            },
            overlapAt = latestOverlap?.rapidAtMs,
        )
    } else {
        base(
            PostMealCorrectionOutcome.NO_INJECT_ROUNDED_ZERO,
            raw = raw,
            suggested = 0.0,
            reason = formulaFa + overlapFa + previousFa + roundingFa +
                " با قلم واحدی صفر می‌شود؛ الان اصلاحی نزن. قند را " +
                "قبل از وعده بعد دوباره بگیر؛ اگر خوراکی خورد، اصلاحی " +
                "با انسولین همان غذا حساب می‌شود.",
            short = "الان اصلاحی نزن؛ قبل از وعده بعد قند را دوباره بگیر.",
            formula = formulaUnits,
            active = activeInsulin,
            deduction = deductionUnits,
            overlapUnits = latestOverlap?.let {
                it.actualUnits ?: it.finalUnits
            },
            overlapAt = latestOverlap?.rapidAtMs,
        )
    }
}
