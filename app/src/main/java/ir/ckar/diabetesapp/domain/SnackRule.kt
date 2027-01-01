package ir.ckar.diabetesapp.domain

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/* Snack decision: one clear line for the mother — «نزن، لازم نیست»,
 * «این‌قدر بزن» or «اول قند را دوباره بگیر / از … بپرس» — with a
 * one-sentence reason. Numbers live in the details fold.
 * (Port of 1.8.21 snack-rule.ts; behaviour identical.)
 *
 * Model: IOB fades quadratically over insulinDurationHours.
 * IOB = units x max(0, 1 - elapsed / duration)^2, summed over every
 * recent rapid. Default mode SUBTRACT: coverage = raw snack dose -
 * IOB, rounded like the normal formula; zero remainder means no
 * separate insulin. Mode COVER: zero only when IOB covers the whole
 * raw dose. A snack up to maxFoodUnits with glucose in range can also
 * be recorded without separate insulin when the next meal is within
 * ~2 hours and still unlogged. Unknown history, illness, unknown
 * carbs, pending insulin or a too-recent dose never silently become
 * zero: outcome ASK. A calculable overlap is analysed here, even
 * minutes after the previous rapid: the quadratic IOB estimate is
 * subtracted (tapered at high glucose) and the card gives one clear
 * reduced dose or zero with a recheck time. ASK is reserved for
 * genuinely missing/ambiguous data, illness and unknown carbs.
 * Learning is suggestion-only unless applyToDose AND doctorConfirmed. */

data class SnackRuleSettings(
    val enabled: Boolean = true,
    val doctorConfirmed: Boolean = false,
    val maxFoodUnits: Double = 1.0,
    val glucoseMin: Double = 90.0,
    val glucoseMax: Double = 180.0,
    val minMinutesSinceRapid: Double = 60.0,
    val insulinDurationHours: Double = 4.0,
    val mode: Mode = Mode.SUBTRACT,
) {
    enum class Mode { COVER, SUBTRACT }
}

data class SimilarHigh(
    val startGlucose: Double,
    val endGlucose: Double,
    val carbsG: Double,
)

data class LearningDoseInput(
    val iobTrust: Double,
    val biasUnits: Double,
    val similarHigh: SimilarHigh? = null,
    val applyToDose: Boolean = false,
    val doctorConfirmed: Boolean = false,
)

enum class Trend { FALLING, RISING, STEADY }

data class SnackAdviceInput(
    val glucose: Double,
    val foodUnits: Double,
    val rawDose: Double,
    val normalFinalUnits: Double,
    val roundingStep: Double,
    val glucoseForRounding: Double = glucose,
    val hasUnknownCarbs: Boolean,
    val hypoThreshold: Double,
    /* Doctor correction threshold: dose-reducing exemptions never
       apply above it. */
    val correctionThreshold: Double = DoctorDefaults.CORRECTION_THRESHOLD,
    val lastRapid: RapidDose? = null,
    val recentRapids: List<RapidDose> = emptyList(),
    val entryMs: Long,
    val rule: SnackRuleSettings = SnackRuleSettings(),
    val nextMealWithin2h: Boolean = false,
    val askContactName: String = "",
    val activity: Boolean = false,
    val illness: Boolean = false,
    val trend: Trend? = null,
    val learning: LearningDoseInput? = null,
    val nextMealUnlogged: Boolean = false,
    val pendingInsulin: Boolean = false,
    /* test29: zero-food correction spacing = standalone limit. */
    val standaloneMinMinutes: Double = 180.0,
    /* A merged correction was already gated when it was decided;
       the zero-food gate must not re-block it (2 h post-meal). */
    val mergedCorrection: Boolean = false,
    val mergedCorrectionDecidedAtMs: Long? = null,
    val wallNowMs: Long? = null,
)

enum class SnackOutcome { NO_SEPARATE, NORMAL, RECHECK, ASK }

data class LearningSuggestionDose(
    val units: Double,
    val outcome: SnackOutcome,
    val reasonFa: String,
)

data class SnackAdvice(
    val outcome: SnackOutcome,
    /* Actionable units. Always 0 for ASK/RECHECK. */
    val suggestedUnits: Double,
    /* Plain-formula units, for details / manager override only. */
    val formulaUnits: Double,
    val learningSuggestion: LearningSuggestionDose?,
    val reasonFa: String,
    val activeInsulin: Double?,
    val minutesSinceRapid: Double?,
    val lastRapidUnits: Double?,
    val lastRapidAtMs: Long?,
    val iobTrust: Double,
)

/**
 * Nearest-step rounding (doctor rule — e.g. raw 2.49 rounds to 2, not 3):
 * fraction below half a step rounds DOWN, above half rounds UP.
 * Exactly half a step is the FAMILY rule, not the doctor's:
 * glucose above 180 rounds up, otherwise down. All four dose
 * points (meal, snack, post-meal and standalone correction) use
 * this one function.
 */
const val FAMILY_HALF_ROUND_GLUCOSE = 180.0

fun roundDoctor(
    raw: Double, step: Double, glucose: Double,
    @Suppress("UNUSED_PARAMETER")
    threshold: Double = DoctorDefaults.CORRECTION_THRESHOLD,
): Double {
    if (!raw.isFinite() || raw <= 0) return 0.0
    if (!step.isFinite() || step <= 0) return raw
    val scaled = raw / step
    val whole = floor(scaled + 1e-9)
    val fraction = scaled - whole
    val up = when {
        fraction > 0.5 + 1e-9 -> true
        fraction < 0.5 - 1e-9 -> false
        else -> glucose > FAMILY_HALF_ROUND_GLUCOSE
    }
    return max(0.0, (if (up) whole + 1 else whole) * step)
}

/* test38: two rapid injections closer than this overlap. The next
   main meal subtracts the still-active part, and the two-hour
   post-meal correction drops one pen step (never below one step
   when the doctor formula reached one). At/after this gap the
   doctor formula stands unchanged — full IOB subtraction there
   would cancel the doctor's two-hour correction almost always. */
const val OVERLAP_WINDOW_MINUTES = 120.0

/** Quadratic active-insulin model shared by snack/main-meal/
 *  correction paths: units x max(0, 1 - elapsed/duration)^2.
 *  A missing/invalid duration falls back to the 4-hour model. */
fun quadraticActiveInsulin(
    units: Double, elapsedMinutes: Double, durationHours: Double,
): Double {
    if (!units.isFinite() || units <= 0 ||
        !elapsedMinutes.isFinite() || elapsedMinutes < 0
    ) return 0.0
    val durationMinutes =
        (if (durationHours.isFinite() && durationHours > 0) {
            durationHours
        } else 4.0) * 60.0
    val tau = elapsedMinutes / durationMinutes
    if (tau >= 1) return 0.0
    return units * (1 - tau) * (1 - tau)
}

/** True when [raw] sits exactly on half a pen step. */
fun isExactHalfStep(raw: Double, step: Double): Boolean {
    if (!raw.isFinite() || !step.isFinite() || step <= 0) return false
    val fraction = raw / step - floor(raw / step + 1e-9)
    return kotlin.math.abs(fraction - 0.5) <= 1e-9
}

/** Plain rounding explanation for the «بیشتر بخوان» detail. */
fun roundingExplanationFa(
    raw: Double, step: Double, glucose: Double,
): String = if (isExactHalfStep(raw, step)) {
    if (glucose > FAMILY_HALF_ROUND_GLUCOSE) {
        "کسر دقیقاً نیم واحد است؛ طبق قاعده خانواده (نه دستور پزشک) " +
            "چون قند بالای ${faNum(FAMILY_HALF_ROUND_GLUCOSE)} است، به بالا گرد شد."
    } else {
        "کسر دقیقاً نیم واحد است؛ طبق قاعده خانواده (نه دستور پزشک) " +
            "چون قند ${faNum(FAMILY_HALF_ROUND_GLUCOSE)} یا پایین‌تر است، به پایین گرد شد."
    }
} else {
    "گرد کردن به نزدیک‌ترین واحد است: کسر کمتر از نیم به پایین و " +
        "بیشتر از نیم به بالا (دستور دکتر)."
}

/** Next-meal estimate on the Tehran clock: breakfast ~09:15 (wake window 09:00-09:30), lunch
 *  ~13:00, dinner ~19:30. Bedtime is NOT a meal: no insulin is given
 *  at bedtime to cover a snack, so an evening snack after dinner must
 *  never be exempted by the bedtime check being near (the 2-Oreo
 *  defect). */
fun nextMealWithin2h(entryMs: Long): Boolean {
    val nowMin = tehranMinutesOfDay(entryMs)
    val meals = listOf(9 * 60 + 15, 13 * 60, 19 * 60 + 30)
    return meals.any { m -> m - nowMin in 1..120 }
}

/** Server-mirroring next-meal check: upcoming within 2h AND that
 *  meal not already logged today (Tehran day). */
fun nextMealUnlogged(entries: List<LogEntry>, entryMs: Long): Boolean {
    val nowMin = tehranMinutesOfDay(entryMs)
    val meals = listOf(
        MealKey.BREAKFAST to 9 * 60 + 15,
        MealKey.LUNCH to 13 * 60,
        MealKey.DINNER to 19 * 60 + 30,
    )
    val today = tehranDayKey(entryMs)
    return meals.any { (meal, m) ->
        m - nowMin in 1..120 && entries.none {
            it.kind == EntryKind.MEAL && it.trusted &&
                it.deletedAtMs == null &&
                !it.unconfirmedDraft &&
                it.status != "pending" &&
                !it.isPostMealCorrection && it.meal == meal &&
                tehranDayKey(it.occurredAtMs) == today
        }
    }
}

/** Glucose trend vs the previous trusted reading within 3h,
 *  mirroring the server: diff <= -30 falling, >= +30 rising. */
fun glucoseTrend(entries: List<LogEntry>, glucose: Double, nowMs: Long): Trend? {
    val prev = entries.filter {
        it.trusted && it.deletedAtMs == null && it.glucose != null &&
            !it.isContextOnly && it.occurredAtMs < nowMs &&
            nowMs - it.occurredAtMs <= 3L * 3600 * 1000
    }.maxByOrNull { it.occurredAtMs } ?: return null
    val diff = glucose - prev.glucose!!
    return when {
        diff <= -30 -> Trend.FALLING
        diff >= 30 -> Trend.RISING
        else -> Trend.STEADY
    }
}

fun snackAdvice(input: SnackAdviceInput): SnackAdvice {
    val learningMayApply = input.learning?.applyToDose == true &&
        input.learning.doctorConfirmed
    if (input.learning != null && !learningMayApply) {
        val applied = snackAdvice(
            input.copy(
                learning = input.learning.copy(
                    applyToDose = true, doctorConfirmed = true,
                ),
            ),
        )
        val plain = snackAdvice(input.copy(learning = null))
        val differs = applied.suggestedUnits != plain.suggestedUnits ||
            applied.outcome != plain.outcome
        return if (differs) {
            plain.copy(
                learningSuggestion = LearningSuggestionDose(
                    units = if (applied.outcome == SnackOutcome.ASK ||
                        applied.outcome == SnackOutcome.RECHECK
                    ) applied.formulaUnits else applied.suggestedUnits,
                    outcome = applied.outcome,
                    reasonFa = applied.reasonFa,
                ),
            )
        } else plain
    }
    val rule = input.rule
    val askName = input.askContactName.trim().ifEmpty { "والد دیگر" }
    /* Non-finite learning values fall back to the fixed model. */
    val iobTrust = if (input.learning != null &&
        input.learning.iobTrust.isFinite()
    ) min(1.15, max(0.65, input.learning.iobTrust)) else 1.0
    val biasUnits = if (input.learning != null &&
        input.learning.biasUnits.isFinite()
    ) min(1.0, max(-0.5, input.learning.biasUnits)) else 0.0
    val similarHigh = input.learning?.similarHigh
    val similarFa = if (similarHigh != null) {
        "دفعه قبل همین میان‌وعده قند را از " +
            "${faNum(similarHigh.startGlucose)} به " +
            "${faNum(similarHigh.endGlucose)} رساند؛ "
    } else ""

    /* A most-recent entry with missing/0 units must not hide older
       valid doses; sort by instant, not text. */
    /* Sol food/dose review: one injection listed twice must count
       once, and the gate uses the newest valid rapid from either
       source (a stale lastRapid must not hide a fresher dose). */
    val validRapids = (input.recentRapids + listOfNotNull(input.lastRapid))
        .filter { it.units > 0 && it.units.isFinite() }
        .distinctBy { it.atMs to it.units }
        .sortedByDescending { it.atMs }
    val effectiveLastRapid = validRapids.firstOrNull()

    fun make(
        outcome: SnackOutcome, suggestedUnits: Double, reasonFa: String,
        activeInsulin: Double? = null, minutesSinceRapid: Double? = null,
    ) = SnackAdvice(
        outcome = outcome, suggestedUnits = suggestedUnits,
        formulaUnits = input.normalFinalUnits,
        learningSuggestion = null, reasonFa = reasonFa,
        activeInsulin = activeInsulin,
        minutesSinceRapid = minutesSinceRapid,
        lastRapidUnits = effectiveLastRapid?.units,
        lastRapidAtMs = effectiveLastRapid?.atMs,
        iobTrust = iobTrust,
    )

    /* Doctor-plausible caps even if stored settings are absurd. */
    val maxFoodUnits = min(max(rule.maxFoodUnits, 0.0), 2.0)
    val glucoseMax = min(rule.glucoseMax, 250.0)
    val exemptionCap = min(
        glucoseMax,
        if (input.correctionThreshold.isFinite() &&
            input.correctionThreshold > 0
        ) input.correctionThreshold
        else DoctorDefaults.CORRECTION_THRESHOLD,
    )
    val doseReducingAllowed = rule.enabled && rule.doctorConfirmed

    /* A similar snack that already ended high must never be met with a
       confident «نزن» again. */
    fun guardNoSeparate(
        reasonFa: String,
        activeInsulin: Double? = null, minutesSinceRapid: Double? = null,
    ): SnackAdvice {
        if (similarHigh != null && input.foodUnits >= 0.75 &&
            input.normalFinalUnits > 0
        ) {
            val suggested = min(
                input.normalFinalUnits,
                max(
                    input.roundingStep,
                    ceil(
                        (input.normalFinalUnits / 2) / input.roundingStep -
                            1e-9,
                    ) * input.roundingStep,
                ),
            )
            if (suggested < input.roundingStep) {
                return make(
                    SnackOutcome.ASK, 0.0,
                    "${similarFa}حساب این میان‌وعده کمتر از یک گام قلم " +
                        "است؛ الان انسولین جدا نزن و قند را دو ساعت " +
                        "بعد یا قبل از وعده بعد، هرکدام زودتر است، " +
                        "دوباره بگیر.",
                    activeInsulin, minutesSinceRapid,
                )
            }
            return make(
                SnackOutcome.NORMAL, suggested,
                "${similarFa}این بار انسولین جدا لازم است.",
                activeInsulin, minutesSinceRapid,
            )
        }
        return make(
            SnackOutcome.NO_SEPARATE, 0.0, reasonFa,
            activeInsulin, minutesSinceRapid,
        )
    }

    fun normal(
        reasonFa: String,
        activeInsulin: Double? = null, minutesSinceRapid: Double? = null,
    ) = make(
        SnackOutcome.NORMAL, input.normalFinalUnits, reasonFa,
        activeInsulin, minutesSinceRapid,
    )

    fun overlapDetailFa(
        active: Double, minutes: Double, suggested: Double,
        activeForDose: Double = active,
    ): String {
        val elapsedFa = if (minutes < 60) {
            "${faNum(minutes)} دقیقه"
        } else {
            "${faNum(minutes / 60, 1)} ساعت"
        }
        val previousFa = effectiveLastRapid?.let {
            "تزریق سریع قبلی ${faNum(it.units)} واحد، $elapsedFa پیش بوده"
        } ?: "تزریق سریع قبلی در دفتر هست"
        val actionFa = if (suggested > 0) {
            "فقط همین ${faNum(suggested)} واحد را بعد از غذا بزن؛ " +
                "اصلاحی جدا نزن."
        } else {
            "الان انسولین جدا نزن. قند را دو ساعت بعد این خوراکی " +
                "یا قبل از وعده بعد، هرکدام زودتر است، دوباره بگیر."
        }
        val taperFa = if (activeForDose < active - 0.001) {
            " چون قند بالاست، برای اینکه اصلاحی حذف نشود فقط " +
                "${faNum(activeForDose, 1)} واحد از اثر فعال در حساب کم شد."
        } else ""
        return "$previousFa و هنوز حدود ${faNum(active, 1)} واحد " +
            "اثر فعال تقریبی دارد. حساب خام این خوراکی " +
            "${faNum(input.rawDose, 2)} واحد و فرمول گرد‌شده " +
            "${faNum(input.normalFinalUnits)} واحد بود؛ اثر فعال از " +
            "حساب کم شد تا انسولین‌ها روی هم نیفتند.$taperFa " +
            "$actionFa این کم‌کردن قاعده خانواده است، نه دستور " +
            "پزشک؛ عدد اثر فعال تقریبی است."
    }

    if (input.pendingInsulin) {
        return make(
            SnackOutcome.ASK, 0.0,
            "یک انسولین ثبت شده ولی هنوز معلوم نیست زده شده یا نه؛ اول " +
                "در کارت همان تزریق بگو زده شده یا نه، بعد میان‌وعده " +
                "را دوباره حساب کن. الان انسولین جدا نزن.",
        )
    }
    if (input.glucose < input.hypoThreshold) {
        return make(
            SnackOutcome.RECHECK, 0.0,
            "قند زیر حد افت است؛ اول حالت افت قند، بعد میان‌وعده.",
        )
    }
    /* Unknown carbohydrate is never zero. Illness likewise asks. */
    if (input.hasUnknownCarbs) {
        return make(
            SnackOutcome.ASK, 0.0,
            "کربوهیدرات یکی از خوراکی‌ها نامشخص است؛ مقدار روی " +
                "برچسب را وارد کن یا خوراکی مشخص انتخاب کن. حدس نزن و " +
                "الان دوز خودکار نده.",
        )
    }
    if (input.illness) {
        return make(
            SnackOutcome.ASK, 0.0,
            "کودک بیمار است؛ الان دوز خودکار نده. طبق برنامه روز " +
                "بیماری قند و کتون را چک کن و برای دوز با تیم درمان " +
                "تماس بگیر.",
        )
    }
    /* A rapid injected AFTER the merged-correction card was
       decided voids the merge exemption in every branch,
       including zero-food (the guard below the food branch
       never saw zero-food corrections). */
    val rapidAfterMergedDecision = input.mergedCorrection &&
        input.mergedCorrectionDecidedAtMs != null &&
        effectiveLastRapid != null &&
        effectiveLastRapid.atMs > input.mergedCorrectionDecidedAtMs
    if (input.foodUnits <= 0) {
        val zeroMinutes = effectiveLastRapid?.let {
            (input.entryMs - it.atMs) / 60000.0
        }
        if (rapidAfterMergedDecision &&
            input.normalFinalUnits > 0
        ) {
            return make(
                SnackOutcome.ASK, 0.0,
                "بعد از تصمیم اصلاحی، انسولین سریع دیگری ثبت شده؛ " +
                    "اصلاحی را خودکار نزن؛ قند تازه بگیر و اگر خوراکی " +
                    "می‌خورد، اصلاحی را با همان غذا دوباره حساب کن.",
                null, zeroMinutes,
            )
        }
        if (input.normalFinalUnits > 0) {
            /* test29: a zero-unit snack correction is a standalone
               correction in disguise — same night and spacing gates,
               never a bypass. Merged corrections were already gated
               when decided and keep their single injection. */
            if (!input.mergedCorrection) {
                if (isNightCorrectionBlockedMs(input.entryMs) ||
                    (input.wallNowMs?.let {
                        isNightCorrectionBlockedMs(it)
                    } == true)) {
                    return make(
                        SnackOutcome.ASK, 0.0,
                        "قند نیمه‌شب بالاست؛ اصلاحی خودکار نزن. کتون و " +
                            "علامت‌ها را چک کن، طبق برنامه چک شب دوباره " +
                            "قند بگیر و اگر کتون یا علامت خطر بود فوری با " +
                            "تیم درمان تماس بگیر.",
                        null, zeroMinutes,
                    )
                }
                val minGap = max(
                    input.standaloneMinMinutes,
                    rule.minMinutesSinceRapid,
                )
                if (zeroMinutes != null && zeroMinutes < minGap) {
                    return make(
                        SnackOutcome.ASK, 0.0,
                        "از انسولین قبلی هنوز زیاد نگذشته؛ الان اصلاحی " +
                            "جدا نزن. قند را دو ساعت بعد غذا یا قبل از " +
                            "وعده بعد، هرکدام زودتر است، دوباره بگیر تا " +
                            "اصلاحی با عدد تازه حساب شود.",
                        null, zeroMinutes,
                    )
                }
            }
            if (!input.mergedCorrection) {
                /* test47: a zero-food «snack» correction is a
                   standalone correction. The recorded doctor order
                   covers correction with a meal and at the two-hour
                   check only, so this is never an automatic
                   injection instruction. */
                return make(
                    SnackOutcome.ASK, 0.0,
                    "خوراکی واحد غذا ندارد و این اصلاحی مستقل است؛ " +
                        "در متن دستور پزشک (همراه وعده و دو ساعت بعد " +
                        "وعده) نیست و خودکار داده نمی‌شود. اگر می‌خورد، " +
                        "خوراکی واحددار انتخاب کن تا اصلاحی با غذا حساب " +
                        "شود. اگر نمی‌خورد، الان نزن و قند را قبل از وعده " +
                        "بعد دوباره بگیر؛ اگر کتون یا علامت خطر بود با " +
                        "تیم درمان تماس بگیر.",
                    null, zeroMinutes,
                )
            }
            return make(
                SnackOutcome.NORMAL, input.normalFinalUnits,
                "خوراکی واحد غذا ندارد، ولی اصلاحی کارت قبلی با همین " +
                    "ثبت یکجا شد؛ اصلاحی جدا نزن.",
                null, zeroMinutes,
            )
        }
        val lowNote = if (input.glucose < rule.glucoseMin ||
            (input.trend == Trend.FALLING &&
                input.glucose < rule.glucoseMin + 30)
        ) {
            " قند پایین است یا دارد پایین می‌آید؛ قند را دوباره بگیر و " +
                "نشانه افت را زیر نظر داشته باش."
        } else ""
        return make(
            SnackOutcome.NO_SEPARATE, 0.0,
            "این خوراکی واحد غذا ندارد و قند اصلاحی نمی‌خواهد؛ انسولین " +
                "جدا لازم نیست." + lowNote,
            null, zeroMinutes,
        )
    }
    if (input.glucose < rule.glucoseMin ||
        (input.trend == Trend.FALLING &&
            input.glucose < rule.glucoseMin + 30)
    ) {
        return make(
            SnackOutcome.RECHECK, 0.0,
            "قند پایین است یا دارد پایین می‌آید؛ اول قند را دوباره بگیر، " +
                "بعد تصمیم بگیر.",
        )
    }
    /* test76: a recent rapid is calculable overlap, not a reason
       to ask the person holding the phone. The branches below use
       elapsed time + quadratic IOB and return a reduced dose or a
       clear zero. Only a rapid injected AFTER a merged-correction
       decision remains ASK: that card's correction may already be
       inside the new dose, so the data itself is ambiguous. */
    if (rapidAfterMergedDecision &&
        effectiveLastRapid != null && input.normalFinalUnits > 0
    ) {
        val sinceRapid = (input.entryMs - effectiveLastRapid.atMs) / 60000.0
        return make(
            SnackOutcome.ASK, 0.0,
            "بعد از تصمیم اصلاحی، انسولین سریع دیگری ثبت شده و معلوم " +
                "نیست اصلاحی داخل آن بوده یا نه؛ قند تازه بگیر و این " +
                "ابهام را روشن کن. الان خودکار انسولین نزن.",
            null, sinceRapid,
        )
    }
    if (effectiveLastRapid != null &&
        effectiveLastRapid.atMs > input.entryMs &&
        input.normalFinalUnits > 0
    ) {
        return make(
            SnackOutcome.ASK, 0.0,
            "ساعت این ثبت با تزریق قبلی نمی‌خواند؛ ساعت غذا و تزریق " +
                "را درست کن، بعد حساب کن.",
            null, (input.entryMs - effectiveLastRapid.atMs) / 60000.0,
        )
    }
    if (!doseReducingAllowed) {
        /* Family overlap rule (not a doctor instruction, labelled as
           such): a large snack dose is reduced by the still-active
           rapid insulin, exactly as the family calculates in chat
           and as the server accepts with a recorded deduction.
           Exemptions (no separate insulin) still need doctor
           confirmation and never happen here: the result is floored
           at one pen step. Learning never applies. */
        if (rule.enabled && effectiveLastRapid != null &&
            input.rawDose >= 2.0 && input.normalFinalUnits > 0
        ) {
            val minutes = (input.entryMs - effectiveLastRapid.atMs) / 60000.0
            if (minutes >= 0) {
                val active = validRapids.sumOf { d ->
                    quadraticActiveInsulin(
                        d.units,
                        (input.entryMs - d.atMs) / 60000.0,
                        rule.insulinDurationHours,
                    )
                }
                if (active > 0) {
                    /* Same high-glucose taper as the doctor-confirmed
                       branch: IOB subtraction fades from full at
                       glucoseMax to none 70 mg/dL above it, so a
                       needed correction is not silently cancelled. */
                    val iobFactor = if (input.glucose > glucoseMax) {
                        max(0.0, 1 - (input.glucose - glucoseMax) / 70)
                    } else 1.0
                    val activeForDose = active * iobFactor
                    /* test74 (C73-01): no one-step floor when the
                       still-active insulin already covers the whole
                       raw dose; that would stack insulin. */
                    val suggested = roundDoctor(
                        input.rawDose - activeForDose,
                        input.roundingStep,
                        input.glucoseForRounding,
                    ).coerceAtLeast(0.0)
                    if (suggested < input.normalFinalUnits) {
                        return make(
                            SnackOutcome.NORMAL, suggested,
                            overlapDetailFa(
                                active, minutes, suggested,
                                activeForDose,
                            ),
                            active, minutes,
                        )
                    }
                }
            }
        }
        val uncovered = if (input.normalFinalUnits == 0.0 &&
            input.rawDose > 0
        ) {
            " حساب خام کمتر از یک واحد شد و با قلم واحدی صفر می‌شود؛ حدود " +
                "${faNum(input.foodUnits * 15)} گرم کربوهیدرات این " +
                "میان‌وعده پوشش انسولین جدا نمی‌گیرد. اگر این خوراکی " +
                "تکرار می‌شود، در ویزیت بعدی از پزشک بپرس؛ الان " +
                "انسولین جدا نزن و قند را دو ساعت بعد دوباره بگیر."
        } else ""
        return normal(
            (if (rule.enabled) {
                "حساب دستور پزشک است؛ کم‌کردن میان‌وعده به‌خاطر انسولین " +
                    "قبلی، وعده بعدی یا بازی هنوز تأیید پزشک ندارد و از " +
                    "حساب کم نشد."
            } else {
                "حساب دستور پزشک است؛ قاعده کم‌کردن میان‌وعده خاموش است."
            }) + uncovered,
        )
    }
    val glucoseHigh = input.glucose > glucoseMax
    if (effectiveLastRapid == null) {
        if (glucoseHigh) {
            return normal("قند بالاست؛ حساب معمولی با بخش اصلاحی لازم است.")
        }
        if (input.glucose <= exemptionCap &&
            input.foodUnits <= maxFoodUnits && input.nextMealWithin2h &&
            input.nextMealUnlogged
        ) {
            return guardNoSeparate(
                "میان‌وعده کوچک است، قند در بازه است و وعده بعدی نزدیک و " +
                    "هنوز ثبت نشده است؛ انسولین جدا لازم نیست. قند قبل " +
                    "وعده بعد را بگیر.",
            )
        }
        return make(
            SnackOutcome.ASK, 0.0,
            "آخرین انسولین سریع در دفتر نیست؛ در سؤال پایین ساعت و " +
                "مقدار آخرین تزریق را انتخاب کن، یا بگو تزریق تازه‌ای " +
                "نبوده است. بعد برنامه خودش حساب می‌کند.",
        )
    }
    val minutes = (input.entryMs - effectiveLastRapid.atMs) / 60000.0
    if (minutes < 0) {
        return make(
            SnackOutcome.ASK, 0.0,
            "ساعت این ثبت با تزریق قبلی نمی‌خواند؛ ساعت غذا و تزریق " +
                "را درست کن، بعد دوباره حساب کن.",
        )
    }
    val durationMinutes =
        (if (rule.insulinDurationHours.isFinite() &&
            rule.insulinDurationHours > 0
        ) rule.insulinDurationHours else 4.0) * 60
    val active = validRapids.sumOf { d ->
        quadraticActiveInsulin(
            d.units,
            (input.entryMs - d.atMs) / 60000.0,
            rule.insulinDurationHours,
        )
    } * iobTrust
    if (minutes >= durationMinutes || active <= 0) {
        if (!glucoseHigh && input.glucose <= exemptionCap &&
            input.foodUnits <= maxFoodUnits && input.nextMealWithin2h &&
            input.nextMealUnlogged
        ) {
            return guardNoSeparate(
                "میان‌وعده کوچک است، قند در بازه است و وعده بعدی نزدیک و " +
                    "هنوز ثبت نشده است؛ انسولین جدا لازم نیست. قند قبل " +
                    "وعده بعد را بگیر.",
                active, minutes,
            )
        }
        return normal(
            "اثر انسولین قبلی تمام شده است؛ حساب معمولی لازم است.",
            active, minutes,
        )
    }

    /* Continuity at glucoseMax: IOB subtraction tapers from full at
       glucoseMax to none at +70. */
    val iobFactor = if (glucoseHigh) {
        max(0.0, 1 - (input.glucose - glucoseMax) / 70)
    } else 1.0
    val activeForDose = active * iobFactor
    val suggested = if (rule.mode == SnackRuleSettings.Mode.SUBTRACT) {
        min(
            input.normalFinalUnits,
            roundDoctor(
                input.rawDose - activeForDose + biasUnits,
                input.roundingStep, input.glucoseForRounding,
            ),
        )
    } else {
        if (activeForDose >= input.rawDose + biasUnits) 0.0
        else input.normalFinalUnits
    }
    /* test74 (C73-02): no one-step floor above the threshold.
       The correction is already inside rawDose; when active
       insulin covers it, a separate step would stack insulin. */
    if (suggested <= 0) {
        return guardNoSeparate(
            overlapDetailFa(active, minutes, 0.0, activeForDose) +
                (if (input.glucose > input.correctionThreshold) {
                    " قند ${faNum(input.glucose)} هنوز بالای مرز " +
                        "${faNum(input.correctionThreshold)} است."
                } else ""),
            active, minutes,
        )
    }
    if (input.activity && suggested <= 1 &&
        input.foodUnits <= max(maxFoodUnits, 2.0) &&
        input.rawDose <= 2 && input.glucose <= exemptionCap &&
        similarHigh == null
    ) {
        return make(
            SnackOutcome.NO_SEPARATE, 0.0,
            "بازی و فعالیت قند را پایین می‌آورد و حساب میان‌وعده کوچک " +
                "هست؛ انسولین جدا لازم نیست. قند قبل وعده بعد را بگیر.",
            active, minutes,
        )
    }
    if (similarHigh != null) {
        return make(
            SnackOutcome.NORMAL, suggested,
            "${similarFa}این بار انسولین جدا لازم است.",
            active, minutes,
        )
    }
    if (rule.mode == SnackRuleSettings.Mode.SUBTRACT &&
        suggested < input.normalFinalUnits
    ) {
        return make(
            SnackOutcome.NORMAL, suggested,
            when {
                iobFactor == 0.0 ->
                    "قند بالاست؛ اصلاحی طبق دستور پزشک حساب شد و از " +
                        "انسولین فعال کم نشد."
                iobTrust < 0.9 ->
                    "از نتیجه‌های قبلی معلوم شده اثر انسولین قبلی کمتر " +
                        "از مدل ثابت است؛ با همان تجربه حساب شد."
                else -> overlapDetailFa(
                    active, minutes, suggested, activeForDose,
                )
            },
            active, minutes,
        )
    }
    return normal(
        if (glucoseHigh) {
            if (iobFactor == 0.0) {
                "قند بالاست؛ اصلاحی طبق دستور پزشک حساب شد و از انسولین " +
                    "فعال کم نشد."
            } else {
                "قند بالاست؛ اصلاحی با کم‌کردن انسولین فعال طبق قاعده " +
                    "خانواده (نه دستور پزشک) حساب شد تا روی هم نیفتد."
            }
        } else {
            "انسولین فعال باقی‌مانده برای این میان‌وعده کافی نیست؛ حساب " +
                "معمولی لازم است."
        },
        active, minutes,
    )
}
