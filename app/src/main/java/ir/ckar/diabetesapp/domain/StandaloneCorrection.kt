package ir.ckar.diabetesapp.domain

/** Independent correction after a glucose check, doctor formula.
 * Anti-stacking: pending rapid, rapid <180 min ago (NovoRapid action
 * 3–5 h; doctor-ordered two-hour post-meal correction is the
 * separate post-meal path, never this standalone path) blocks a new automatic instruction. Before-meal /
 * fasting highs combine with that meal's insulin, never standalone. */
fun decideStandaloneCorrection(
    glucose: Double, nowMs: Long, entries: List<LogEntry>,
    dose: DoseSettings, coefficient: Double, labelFa: String,
): PostMealCorrectionDecision {
    fun base(outcome: PostMealCorrectionOutcome, reason: String,
             raw: Double = 0.0, suggested: Double = 0.0,
             prevUnits: Double? = null, prevAt: Long? = null) =
        PostMealCorrectionDecision(
            outcome = outcome, meal = MealKey.SNACK, glucose = glucose,
            coefficient = coefficient, rawCorrection = raw,
            suggestedUnits = suggested, previousRapidUnits = prevUnits,
            previousRapidAtMs = prevAt, reasonFa = reason,
        )
    if (!glucose.isFinite() || glucose <= dose.threshold) {
        return base(PostMealCorrectionOutcome.NONE, "")
    }
    if (labelFa.contains("ناشتا") || labelFa.startsWith("قبل ")) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "قند ${faNum(glucose)} بالاست؛ اصلاحی را جدا نزن، با انسولین همان وعده حساب می‌شود.",
        )
    }
    if (!coefficient.isFinite() || coefficient <= 0 ||
        dose.correctionDivisor <= 0 || dose.roundingStep <= 0
    ) return base(
        PostMealCorrectionOutcome.BLOCKED,
        "ضریب اصلاحی در تنظیمات درست نیست؛ خودکار نزن و از مدیر/تیم درمان بپرس.",
    )
    val pending = entries.firstOrNull {
        it.trusted && it.deletedAtMs == null && it.kind == EntryKind.MEAL &&
            it.status == "pending" && nowMs - it.occurredAtMs in 0..6 * 3600000L
    }
    if (pending != null) return base(
        PostMealCorrectionOutcome.BLOCKED,
        "یک انسولین هنوز تأیید نشده؛ اول بگو زده شده یا نه. پشت سر هم نزن.",
    )
    val lastRapid = entries.filter {
        it.trusted && it.deletedAtMs == null && it.kind == EntryKind.MEAL &&
            it.status == "injected" && it.occurredAtMs <= nowMs &&
            ((it.actualUnits ?: it.finalUnits ?: 0.0) > 0)
    }.maxByOrNull { it.occurredAtMs }
    val prevUnits = lastRapid?.let { it.actualUnits ?: it.finalUnits }
    val prevAt = lastRapid?.occurredAtMs
    val gapMin = prevAt?.let { (nowMs - it) / 60000.0 }
    if (lastRapid != null && gapMin != null && gapMin < 180) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "آخرین نوورپید ${faNum(prevUnits ?: 0.0)} واحد ساعت " +
                "${tehranTimeFa(prevAt!!)} بوده (${faNum(gapMin)} دقیقه پیش) و هنوز اثر دارد؛ " +
                "الان نزنید؛ ساعت ${tehranTimeFa(prevAt!! + 180 * 60000L)} دوباره قند بگیرید تا اصلاحی دوباره حساب شود.",
            prevUnits = prevUnits, prevAt = prevAt,
        )
    }
    if (lastRapid?.isPostMealCorrection == true && gapMin != null && gapMin < 180) {
        return base(
            PostMealCorrectionOutcome.BLOCKED,
            "اصلاحی قبلی ساعت ${tehranTimeFa(prevAt!!)} زده شده؛ الان نزنید، ساعت ${tehranTimeFa(prevAt!! + 180 * 60000L)} دوباره قند بگیرید.",
            prevUnits = prevUnits, prevAt = prevAt,
        )
    }
    val raw = ((glucose - dose.threshold) / dose.correctionDivisor) * coefficient
    val suggested = roundDoctor(raw, dose.roundingStep, glucose)
    val activeFa = if (prevUnits != null && gapMin != null && gapMin < 240) {
        val remaining = prevUnits * (1 - gapMin / 240.0)
        " از نوورپید قبلی حدود ${faNum(remaining, 1)} واحد هنوز اثر دارد؛ در نظر گرفته شد و فقط همین یک اصلاحی داده می‌شود."
    } else " نوورپید فعالی از قبل نیست."
    val formula = "قند ${faNum(glucose)} بالای ${faNum(dose.threshold)} است. " +
        "حساب اصلاحی: (${faNum(glucose)}−${faNum(dose.threshold)})÷" +
        "${faNum(dose.correctionDivisor)}×${faNum(coefficient, 1)} = " +
        "${faNum(raw, 2)} واحد؛ بعد از گرد کردن ${faNum(suggested)} واحد."
    return if (suggested > 0) base(
        PostMealCorrectionOutcome.INJECT, formula + activeFa +
            " فقط همین را بزن و «زدم» را ثبت کن؛ دوباره پشت سر هم نزن.",
        raw, suggested, prevUnits, prevAt,
    ) else base(
        PostMealCorrectionOutcome.NO_INJECT_ROUNDED_ZERO, formula + activeFa +
            " با قلم واحدی صفر می‌شود؛ الان اصلاحی نزن.",
        raw, 0.0, prevUnits, prevAt,
    )
}
