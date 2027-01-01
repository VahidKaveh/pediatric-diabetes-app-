package ir.ckar.diabetesapp.domain

import kotlin.math.max

/** Independent correction after a glucose check.
 *
 * Scope honesty (J2): the recorded doctor order covers correction
 * WITH a meal's insulin and at the two-hour check after a main meal.
 * A standalone correction outside those points is NOT in that text;
 * the reason text says so and the family/doctor decision is still
 * required. This function never invents a medical rule: it only
 * applies the recorded formula, with safety gates.
 *
 * Gates: illness/symptoms (now or in the last 12 h) or a large
 * ketone result (now or in the last 4 h) block the automatic dose
 * (X1); a pending rapid blocks it; a rapid inside the anti-stacking
 * window blocks it. The window is at least 180 min and never less
 * than the manager's duplicateHours setting, so the app and the
 * server duplicate guard agree (J4). Before-meal/fasting highs
 * combine with that meal's insulin; bedtime/night highs get their
 * own message, never the meal message (J3). Remaining insulin from
 * the previous rapid is shown with the server's quadratic model and
 * is NOT subtracted; the text says so plainly (X2/J9). */
/** 22:30-04:59 Tehran: no automatic correction dose (test34).
 * Bedtime/night checks follow the doctor plan, not a formula dose. */
fun isNightCorrectionBlockedMs(ms: Long): Boolean {
    val m = tehranMinutesOfDay(ms)
    return m >= 22 * 60 + 30 || m < 5 * 60
}

fun decideStandaloneCorrection(
    glucose: Double, nowMs: Long, entries: List<LogEntry>,
    dose: DoseSettings, coefficient: Double, labelFa: String,
    illnessNow: Boolean = false, ketoneNow: String? = null,
    /* test29: nowMs may be a manual past stamp; gates use wall now. */
    wallNowMs: Long = nowMs,
    hypoInProgress: Boolean = false,
): PostMealCorrectionDecision {
    val wallMs = maxOf(wallNowMs, nowMs)
    fun base(outcome: PostMealCorrectionOutcome, reason: String,
             raw: Double = 0.0, suggested: Double = 0.0,
             prevUnits: Double? = null, prevAt: Long? = null,
             short: String = "", active: Double? = null,
             formula: Double = suggested) =
        PostMealCorrectionDecision(
            outcome = outcome, meal = MealKey.SNACK, glucose = glucose,
            coefficient = coefficient, rawCorrection = raw,
            formulaUnits = formula,
            suggestedUnits = suggested, activeInsulin = active,
            previousRapidUnits = prevUnits,
            previousRapidAtMs = prevAt, reasonFa = reason,
            shortFa = short.ifBlank { reason },
        )
    if (!glucose.isFinite() || glucose <= dose.threshold) {
        return base(PostMealCorrectionOutcome.NONE, "")
    }
    if (wallMs - nowMs > 30 * 60000L) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "این قند با ساعت قدیمی ثبت شده؛ برای تصمیم الان قند تازه " +
                "بگیر. ثبت تاریخی دستور تزریق فعلی نمی‌سازد.",
            short = "قند تازه بگیر؛ این ثبت قدیمی است.",
        )
    }
    if (dose.correctionCoefficient != null &&
        kotlin.math.abs(dose.correctionCoefficient - coefficient) > 1e-9
    ) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "ضریب اصلاحی با ضریب مشترک غذا نمی‌خواند؛ الان خودکار نزن. دستور پزشک را در تنظیمات دوباره ذخیره کن، بعد قند را دوباره وارد کن.",
        )
    }
    if (labelFa.contains("ناشتا") ||
        labelFa.startsWith("قبل ناهار") ||
        labelFa.startsWith("قبل شام") ||
        labelFa.startsWith("قبل میان") ||
        labelFa.startsWith("قبل صبحانه")
    ) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "قند ${faNum(glucose)} بالاست؛ اصلاحی را جدا نزن، با انسولین همان وعده حساب می‌شود.",
        )
    }
    if (labelFa == "۳ بامداد" || labelFa == "چک شب") {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "قند ${faNum(glucose)} در چک شب بالاست؛ اصلاحی خودکار جدا داده نمی‌شود. کتون و علامت‌ها را چک کن و طبق برنامه چک شب دوباره قند بگیر. اگر کتون یا علامت خطر بود فوری با تیم درمان تماس بگیر.",
        )
    }
    /* test47: the «قبل خواب» label never bypasses the night gate,
       and a standalone correction is not an automatic instruction
       at any hour (see the final decision below). */
    /* test26/C05: the label alone must never decide at night. An
       unlabelled high reading between 00:00 and 04:59 Tehran time
       (outside the ±90-minute night-label window, e.g. 00:30 or
       04:45) used to reach an automatic INJECT. Night corrections
       are a doctor/family decision, never an automatic dose. */
    if (isNightCorrectionBlockedMs(nowMs) ||
        isNightCorrectionBlockedMs(wallMs)) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "قند ${faNum(glucose)} نیمه‌شب بالاست؛ اصلاحی خودکار نزن. کتون و علامت‌ها را چک کن و طبق برنامه چک شب دوباره قند بگیر. اگر کتون یا علامت خطر بود فوری با تیم درمان تماس بگیر.",
            short = "قند نیمه‌شب بالاست؛ اصلاحی خودکار نزن.",
        )
    }
    if (hypoInProgress) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "افت قند هنوز تمام نشده؛ اصلاحی خودکار نزن. اول افت را طبق برنامه تمام کن و قند را دوباره بگیر.",
            short = "افت قند هنوز تمام نشده؛ اصلاحی نزن.",
        )
    }
    if (!coefficient.isFinite() || coefficient <= 0 ||
        dose.correctionDivisor <= 0 || dose.roundingStep <= 0
    ) return base(
        PostMealCorrectionOutcome.BLOCKED,
        "ضریب اصلاحی در تنظیمات درست نیست؛ الان خودکار نزن. ضریب دستور پزشک را در تنظیمات درست کن، بعد قند را دوباره وارد کن.",
    )
    val illRecent = illnessNow || entries.any { e ->
        e.safetyRecord && e.deletedAtMs == null &&
            e.occurredAtMs <= nowMs + 5 * 60000 &&
            ((e.sickDay || e.symptoms.isNotEmpty() ||
                e.snackContext.illness || e.snackContext.fever) &&
                e.occurredAtMs >= nowMs - 12 * 3600000 ||
                e.ketoneResult == "large" &&
                e.occurredAtMs >= nowMs - 4 * 3600000)
    } || ketoneNow == "large"
    if (illRecent) return base(
        PostMealCorrectionOutcome.BLOCKED,
        "امروز بیمار/علامت‌داره یا کتون زیاد بوده؛ اصلاحی خودکار نزن. طبق برنامه روز بیماری و تیم درمان عمل کن و قند و کتون رو دوباره چک کن.",
    )
    val pending = entries.openPendingMeals().firstOrNull {
        !it.unconfirmedDraft &&
            (nowMs - it.occurredAtMs in 0..6 * 3600000L ||
                (it.occurredAtMs > nowMs && it.occurredAtMs <= wallMs))
    }
    if (pending != null) return base(
        PostMealCorrectionOutcome.BLOCKED,
        "یک انسولین هنوز تأیید نشده؛ اول بگو زده شده یا نه. پشت سر هم نزن.",
    )
    /* test29: a rapid stamped after the manual time (up to wall
       now) is a real prior injection for a dose given now. */
    val rapidAfterManual = entries.filter {
        it.safetyRecord && it.deletedAtMs == null && it.kind == EntryKind.MEAL &&
            it.status == "injected" && it.rapidAtMs > nowMs &&
            it.rapidAtMs <= wallMs &&
            ((it.actualUnits ?: it.finalUnits ?: 0.0) > 0)
    }.maxByOrNull { it.rapidAtMs }
    if (rapidAfterManual != null) return base(
        PostMealCorrectionOutcome.BLOCKED,
        "بعد از ساعتی که نوشتی یک انسولین سریع ثبت شده؛ الان اصلاحی " +
            "خودکار نزن. قند تازه بگیر تا برنامه با آخرین تزریق دوباره حساب کند.",
        prevUnits = rapidAfterManual.actualUnits
            ?: rapidAfterManual.finalUnits,
        prevAt = rapidAfterManual.rapidAtMs,
    )
    val lastRapid = entries.filter {
        it.safetyRecord && it.deletedAtMs == null && it.kind == EntryKind.MEAL &&
            it.status == "injected" && it.rapidAtMs <= nowMs &&
            ((it.actualUnits ?: it.finalUnits ?: 0.0) > 0)
    }.maxByOrNull { it.rapidAtMs }
    val prevUnits = lastRapid?.let { it.actualUnits ?: it.finalUnits }
    val prevAt = lastRapid?.rapidAtMs
    val gapMin = prevAt?.let { (nowMs - it) / 60000.0 }
    val minGapMin = max(180.0, dose.duplicateHours * 60.0)
    if (lastRapid != null && gapMin != null && gapMin < minGapMin) {
        val what = if (lastRapid.isPostMealCorrection) {
            "اصلاحی قبلی"
        } else "آخرین انسولین سریع"
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "$what ${faNum(prevUnits ?: 0.0)} واحد ساعت " +
                "${tehranTimeFa(prevAt!!)} بوده (${faNum(gapMin)} دقیقه پیش) و هنوز اثر دارد؛ " +
                "الان نزنید؛ ساعت ${tehranTimeFa(prevAt!! + (minGapMin * 60000).toLong())} دوباره قند بگیرید تا اصلاحی دوباره حساب شود.",
            prevUnits = prevUnits, prevAt = prevAt,
        )
    }
    val raw = computeCorrectionRaw(
        glucose, dose.threshold, dose.correctionDivisor, coefficient,
    )
    val suggested = roundDoctor(raw, dose.roundingStep, glucose, dose.threshold)
    val (safetyLevel, safetyReasons) = doseSafetyLevel(
        glucose, 0.0, maxOf(raw, suggested))
    if (safetyLevel == DoseSafetyLevel.HARD) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            doseHardBlockFa(glucose, 0.0, suggested, safetyReasons),
            raw, 0.0, prevUnits, prevAt,
            short = "قند یا دوز خارج از محدوده استاندارد است؛ خودکار نزن، کتون را چک کن و با تیم درمان تماس بگیر.",
            formula = suggested,
        )
    }
    val remainingActive = if (prevUnits != null && gapMin != null &&
        gapMin < 240
    ) {
        quadraticActiveInsulin(prevUnits, gapMin, 4.0)
    } else null
    val activeFa = if (remainingActive != null) {
        " از انسولین سریع قبلی حدود ${faNum(remainingActive, 1)} واحد هنوز اثر دارد؛ این اثر از این اصلاحی کم نشد و اصلاحی جدا حساب شد."
    } else " انسولین سریع فعالی از قبل نیست."
    val scopeFa = " این اصلاحی مستقل در متن دستور پزشکِ ثبت‌شده (همراه وعده و دو ساعت بعد وعده) نیست، پس برنامه آن را خودکار دستور نمی‌دهد و تصمیم خانواده/پزشک لازم است."
    val formula = "قند ${faNum(glucose)} بالای ${faNum(dose.threshold)} است. " +
        "حساب اصلاحی: (${faNum(glucose)}−${faNum(dose.threshold)})÷" +
        "${faNum(dose.correctionDivisor)}×${faNum(coefficient, 1)} = " +
        "${faNum(raw, 2)} واحد؛ بعد از گرد کردن ${faNum(suggested)} واحد. " +
        roundingExplanationFa(raw, dose.roundingStep, glucose)
    /* test47: standalone correction is NON-ACTIONABLE. The recorded
       doctor order covers correction with a meal's insulin and at
       the two-hour post-meal check; outside those points the app
       shows the formula for the family/doctor decision and never
       issues an injection instruction, card or notification. */
    return base(
        PostMealCorrectionOutcome.BLOCKED,
        formula + activeFa + scopeFa +
            " اگر می‌خواهد بخورد، خوراکی را انتخاب کن تا اصلاحی با " +
            "انسولین همان غذا حساب شود. اگر نمی‌خورد، الان اصلاحی تنها " +
            "نزن و قند را قبل از وعده بعد دوباره بگیر؛ اگر کتون یا " +
            "علامت خطر بود با تیم درمان تماس بگیر.",
        raw, 0.0, prevUnits, prevAt,
        short = "الان اصلاحی جدا نزن؛ با غذا حساب می‌شود یا قبل از وعده بعد دوباره قند بگیر.",
        active = remainingActive, formula = suggested,
    )
}
