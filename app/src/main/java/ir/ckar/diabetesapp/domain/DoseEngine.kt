package ir.ckar.diabetesapp.domain

import kotlin.math.ceil
import kotlin.math.max

/* Unified dose engine: the one place meal/snack/correction/rounding/
 * active-insulin decisions are computed (port of 1.8.21
 * dose-engine.ts, behaviour identical).
 *
 * All child-specific numbers come from manager settings (doctor
 * order), never from constants scattered in the UI. This family
 * build ships the current clinician order as its configured
 * defaults (DoctorDefaults); stored/server settings govern after
 * pairing and any manager-confirmed change. Fat/protein-heavy food only adds a recheck warning
 * — never an automatic dose change — unless the manager explicitly
 * enabled a doctor-confirmed extra. */

data class DoseSettings(
    val coefficients: Map<MealKey, Double> = MealKey.entries.associateWith {
        DoctorDefaults.COEFFICIENT
    },
    val correctionCoefficient: Double? = null,
    val threshold: Double = DoctorDefaults.CORRECTION_THRESHOLD,
    val correctionDivisor: Double = DoctorDefaults.CORRECTION_DIVISOR,
    val roundingStep: Double = DoctorDefaults.ROUNDING_STEP,
    val exactThresholdUp: Boolean = false,
    val exactThresholdDoctorConfirmed: Boolean = false,
    val hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    val ketoneThreshold: Double = DoctorDefaults.KETONE_THRESHOLD,
    val ketoneDoctorConfirmed: Boolean = false,
    val askContactName: String = "",
    val duplicateHours: Double = DoctorDefaults.DUPLICATE_HOURS,
    val bedtimeTime: String = DoctorDefaults.BEDTIME_TIME,
    val basalUnits: Double = DoctorDefaults.BASAL_UNITS,
    val basalTime: String = DoctorDefaults.BASAL_TIME,
    val snackRule: SnackRuleSettings = SnackRuleSettings(),
    val fatProtein: FatProteinSettings = FatProteinSettings(),
)

data class DoseContext(
    val hasUnknownCarbs: Boolean = false,
    val activity: Boolean = false,
    val illness: Boolean = false,
    val highFatProtein: Boolean = false,
    val fatProteinHigh: Boolean = false,
    val trend: Trend? = null,
    /* Zero-unit snack reusing an older reading as context only: that
       reading must not generate a correction dose. */
    val glucoseContextOnly: Boolean = false,
    val lastRapid: RapidDose? = null,
    val recentRapids: List<RapidDose> = emptyList(),
    val entryMs: Long,
    val learning: LearningDoseInput? = null,
    val nextMealUnlogged: Boolean = false,
    val pendingInsulin: Boolean = false,
    /* Carbs (g) of recent zero-dose carb snacks in the insulin window. */
    val recentZeroDoseCarbG: Double = 0.0,
    /* Correction card merged into this food: food + correction are
       rounded ONCE together and snack IOB subtraction must not eat
       the doctor correction. */
    val mergedCorrection: Boolean = false,
    /* test38: overlap reduction already decided on the correction
       card (one pen step). Merging that correction into food must
       not resurrect the full formula correction. */
    val mergedCorrectionDeductionUnits: Double = 0.0,
    val mergedCorrectionActiveInsulin: Double? = null,
    /* test47: raw correction decided on the correction card, with
       the meal coefficient. Merging must reuse THIS number, never
       rebuild it with the snack coefficient. */
    val mergedCorrectionRawUnits: Double? = null,
    val mergedCorrectionEntryId: String? = null,
    /* test49: when the correction card was decided, and whether
       revalidation found it consumed/invalidated since (another
       rapid, or the same correction logged on another phone). */
    val mergedCorrectionDecidedAtMs: Long? = null,
    val mergedCorrectionInvalidated: Boolean = false,
    /* DeepSeek test49: an unverified imported rapid may be a real
       injection; it must ask, never silently allow stacking. */
    val unverifiedRecentRapid: Boolean = false,
    /* test47: a correction for this reading/meal was already
       injected (any path); a new dose must not add it again. */
    val correctionAlreadyGiven: Boolean = false,
    /* test29: entryMs may be a manual past stamp; safety gates use
       wall-clock now. A rapid/pending after the manual stamp and up
       to wall now must never be invisible to the gate. */
    val wallNowMs: Long? = null,
    val pendingInsulinAtMs: Long? = null,
    /* test29: a hypo treatment session is still open. */
    val hypoInProgress: Boolean = false,
)

enum class DoseOutcome { HYPO, NO_SEPARATE, NORMAL, RECHECK, ASK }

/* test61 dose-plausibility safeguard. Guidelines do not define one
 * universal maximum meal bolus: total daily insulin is individualized
 * (commonly about 0.4-1.0 U/kg/day, higher in puberty/illness), and
 * pumps use a clinician-set max-bolus safeguard. These are therefore
 * APP input-error gates, not a doctor dose rule: above the high line
 * the caregiver must recheck the inputs; above the hard line the app
 * issues no automatic injection instruction at all. 600 mg/dL is the
 * ISPAD HHS biochemical threshold and needs urgent ketone/clinical
 * assessment if real. 300 g carbohydrate in one meal is far above a
 * typical adolescent's whole-day mean intake (~213 g/day). */
const val DOSE_HIGH_GLUCOSE = 400.0
const val DOSE_HARD_GLUCOSE = 600.0
const val DOSE_HIGH_FOOD_UNITS = 10.0       // 150 g carbohydrate
const val DOSE_HARD_FOOD_UNITS = 20.0       // 300 g carbohydrate
const val DOSE_HIGH_UNITS = 20.0
const val DOSE_HARD_UNITS = 35.0

enum class DoseSafetyLevel { NONE, HIGH, HARD }
enum class DoseSafetyReason { GLUCOSE, FOOD, DOSE }

fun doseSafetyLevel(
    glucose: Double, foodUnits: Double, formulaUnits: Double,
): Pair<DoseSafetyLevel, List<DoseSafetyReason>> {
    val hard = mutableListOf<DoseSafetyReason>()
    val high = mutableListOf<DoseSafetyReason>()
    when {
        glucose.isFinite() && glucose >= DOSE_HARD_GLUCOSE ->
            hard += DoseSafetyReason.GLUCOSE
        glucose.isFinite() && glucose >= DOSE_HIGH_GLUCOSE ->
            high += DoseSafetyReason.GLUCOSE
    }
    when {
        foodUnits.isFinite() && foodUnits > DOSE_HARD_FOOD_UNITS ->
            hard += DoseSafetyReason.FOOD
        foodUnits.isFinite() && foodUnits > DOSE_HIGH_FOOD_UNITS ->
            high += DoseSafetyReason.FOOD
    }
    when {
        formulaUnits.isFinite() && formulaUnits > DOSE_HARD_UNITS ->
            hard += DoseSafetyReason.DOSE
        formulaUnits.isFinite() && formulaUnits > DOSE_HIGH_UNITS ->
            high += DoseSafetyReason.DOSE
    }
    return when {
        hard.isNotEmpty() -> DoseSafetyLevel.HARD to (hard + high).distinct()
        high.isNotEmpty() -> DoseSafetyLevel.HIGH to high
        else -> DoseSafetyLevel.NONE to emptyList()
    }
}

/** Father/full wording for a hard block. Numbers stay visible. */
fun doseHardBlockFa(
    glucose: Double, foodUnits: Double, formulaUnits: Double,
    reasons: List<DoseSafetyReason>,
): String {
    val causes = reasons.joinToString("؛ ") {
        when (it) {
            DoseSafetyReason.GLUCOSE ->
                "قند ${faNum(glucose)} به مرز بحرانی ۶۰۰ رسیده یا از آن گذشته"
            DoseSafetyReason.FOOD ->
                "کربوهیدرات غذا ${faNum(foodUnits * 15, 1)} گرم است و از ۳۰۰ گرم بیشتر است"
            DoseSafetyReason.DOSE ->
                "دوز حساب‌شده ${faNum(formulaUnits, 1)} واحد است و از سقف ایمنی برنامه (۳۵ واحد) بیشتر است"
        }
    }
    val urgent = if (DoseSafetyReason.GLUCOSE in reasons) {
        " همین حالا قند را دوباره بگیر؛ اگر باز ۶۰۰ یا بالاتر بود یا دستگاه HI نشان داد، فوراً کتون را چک کن و با تیم درمان تماس بگیر. اگر استفراغ، نفس‌کشیدن سخت یا خواب‌آلودگی غیرعادی دارد، منتظر تست نمان و با اورژانس تماس بگیر."
    } else ""
    return "مطمئنی درست وارد کردی؟ این دوز استاندارد نیست و برنامه دوز خودکار نمی‌دهد؛ نزن. علت: $causes. مقدار غذا و قند را دوباره چک کن؛ اگر واقعاً همین است، برای دوز از پزشک یا تیم درمان بپرس.$urgent"
}

/** Mother wording: one simple action, no formula jargon. */
fun doseHardBlockMotherFa(reasons: List<DoseSafetyReason>): String =
    if (DoseSafetyReason.GLUCOSE in reasons) {
        "قند خیلی بالاست؛ دوز برنامه رو نزن. همین حالا دوباره قند رو بگیر. اگه باز همین‌قدر بالاست، کتون رو چک کن و فوری با تیم درمان تماس بگیر. اگه استفراغ، نفس‌کشیدن سخت یا خواب‌آلودگی غیرعادی داره، منتظر نمون و با اورژانس تماس بگیر."
    } else {
        "برنامه دوز نمی‌ده؛ این حساب رو نزن. مقدار غذا و قند رو دوباره چک کن. اگه درست وارد کردی، برای دوز از تیم درمان بپرس."
    }

fun doseHighWarningFa(
    glucose: Double, foodUnits: Double, formulaUnits: Double,
    reasons: List<DoseSafetyReason>, mother: Boolean = false,
): String {
    if (mother) {
        return "اول دوباره چک کن: قند یا مقدار غذا از معمول بالاتره. قبل از تزریق، قند و مقدار غذا رو دوباره چک کن. این دوز معمول نیست."
    }
    val causes = reasons.joinToString("؛ ") {
        when (it) {
            DoseSafetyReason.GLUCOSE -> "قند ${faNum(glucose)}"
            DoseSafetyReason.FOOD ->
                "کربوهیدرات ${faNum(foodUnits * 15, 1)} گرم"
            DoseSafetyReason.DOSE ->
                "دوز حساب‌شده ${faNum(formulaUnits, 1)} واحد"
        }
    }
    return "مطمئنی درست وارد کردی؟ $causes از محدوده معمول برنامه بالاتر است و این دوز استانداردِ معمول نیست. قبل از تزریق، قند، مقدار غذا و واحدها را دوباره چک کن و تیک بازبینی را بزن."
}

data class DoseResult(
    val outcome: DoseOutcome,
    val suggestedUnits: Double,
    val formulaUnits: Double,
    val learningSuggestion: LearningSuggestionDose?,
    val normalFinalUnits: Double,
    val foodInsulin: Double,
    val correction: Double,
    val fatProteinExtraUnits: Double,
    val raw: Double,
    val roundedUp: Boolean,
    val exactThreshold: Boolean,
    val reasonFa: String,
    val activeInsulin: Double?,
    val minutesSinceRapid: Double?,
    val duplicateWarning: Boolean,
    val iobTrust: Double,
    val ketoneAlert: Boolean,
    val warningsFa: List<String>,
    val safetyLevel: DoseSafetyLevel = DoseSafetyLevel.NONE,
    val safetyReasons: List<DoseSafetyReason> = emptyList(),
)

/**
 * One wording standard for every meal/snack dose card.
 *
 * The rounded FORMULA value and the ACTIONABLE value are different
 * concepts: ASK/RECHECK deliberately carry suggestedUnits=0, and an
 * active-insulin reduction can lower the final dose. The card must
 * never call either of those values «بعد از گرد کردن»; rounding is
 * always raw -> normalFinalUnits (minus any fat/protein step, which
 * is added after rounding). This was the 2026-12-31 screenshot bug:
 * raw 0.73 correctly rounded to 1, but the ASK gate's actionable 0
 * was printed as the rounding result.
 */
fun doseCalculationDetailFa(
    result: DoseResult,
    carbsG: Double,
    foodUnits: Double,
    glucose: Double,
    roundingStep: Double,
    mergedCorrection: Boolean = false,
): String {
    val roundedFormula = (result.normalFinalUnits -
        result.fatProteinExtraUnits).coerceAtLeast(0.0)
    val fatFa = if (result.fatProteinExtraUnits > 0) {
        "؛ اضافه چربی/پروتئین ${faNum(result.fatProteinExtraUnits)} " +
            "واحد بعد از گرد کردن اضافه شد و فرمول کامل " +
            "${faNum(result.normalFinalUnits)} واحد شد"
    } else ""
    val finalFa = when {
        result.safetyLevel == DoseSafetyLevel.HARD ->
            " این عدد فقط برای چک‌کردن ورودی‌هاست و دستور تزریق " +
                "نیست؛ الان هیچ واحدی نزن تا قند و مقدار غذا دوباره " +
                "روشن شود."
        result.outcome == DoseOutcome.HYPO ->
            " این عدد فقط حساب غذاست و دستور تزریق نیست؛ الان " +
                "هیچ واحدی نزن، اول افت را درمان کن و بعد از قند " +
                "تازه دوباره حساب کن."
        result.outcome == DoseOutcome.ASK ||
            result.outcome == DoseOutcome.RECHECK ->
            " این صفرِ اقدام است، نه نتیجه گرد کردن؛ تا روشن‌شدن " +
                "دلیل بالا خودکار تزریق نکن."
        result.outcome == DoseOutcome.NO_SEPARATE &&
            (result.activeInsulin ?: 0.0) <= 0.0 ->
            " انسولین جدا لازم نیست؛ این معافیت میان‌وعده است، " +
                "نه کم‌کردن به‌خاطر انسولین قبلی."
        result.suggestedUnits != result.normalFinalUnits -> {
            val activeFa = result.activeInsulin?.takeIf { it > 0 }?.let {
                " چون انسولین قبلی هنوز حدود ${faNum(it, 1)} واحد " +
                    "اثر فعال دارد،"
            } ?: ""
            "$activeFa دوز نهایی اقدام ${faNum(result.suggestedUnits)} " +
                "واحد است؛ این کم‌کردن برای روی‌هم نیفتادن " +
                "انسولین‌هاست، نه نتیجه گرد کردن و نه دستور " +
                "جداگانه پزشک."
        }
        else -> ""
    }
    return "جمع کربوهیدرات ${faNum(carbsG, 1)} گرم" +
        " (${faNum(foodUnits, 1)} واحد غذا). " +
        "فرمول: غذا ${faNum(result.foodInsulin, 2)} واحد" +
        (if (result.correction > 0) {
            " + اصلاحی ${faNum(result.correction, 2)} واحد برای " +
                "قند ${faNum(glucose)}؛ اصلاحی داخل همین عدد است و " +
                "جدا تزریق نمی‌شود"
        } else {
            "؛ اصلاحی داخل این عدد نیست، چون قند اصلاحی نمی‌خواهد"
        }) +
        "؛ جمع خام ${faNum(result.raw, 2)} واحد و بعد از گرد کردن " +
        "${faNum(roundedFormula)} واحد$fatFa. " +
        roundingExplanationFa(result.raw, roundingStep, glucose) +
        finalFa +
        (if (mergedCorrection) {
            " اصلاحی کارت قبلی جدا تزریق نشد و همین‌جا با غذا " +
                "یکجا حساب شد."
        } else "")
}

/**
 * Single shared correction formula for all dose paths (with meal,
 * 2-hour post-meal, standalone). Returns raw unrounded units:
 * 0.0 when glucose is at/below threshold or any input is invalid.
 */
fun computeCorrectionRaw(
    glucose: Double,
    threshold: Double,
    divisor: Double,
    coefficient: Double,
): Double {
    if (!glucose.isFinite() || !threshold.isFinite() || threshold <= 0 ||
        !divisor.isFinite() || divisor <= 0 ||
        !coefficient.isFinite() || coefficient <= 0
    ) return 0.0
    if (glucose <= threshold) return 0.0
    return ((glucose - threshold) / divisor) * coefficient
}

fun calculateDose(
    glucose: Double,
    foodUnits: Double,
    meal: MealKey,
    s: DoseSettings,
    ctx: DoseContext,
): DoseResult {
    val coefficient = s.coefficients[meal] ?: Double.NaN
    if (glucose.isFinite() && glucose >= DOSE_HARD_GLUCOSE) {
        /* test67 (glucose 850 test): the block is correct, but the
           card must show the REAL formula numbers for rechecking
           the inputs — zeroed food/correction/raw hid why it
           blocked and looked like a calculation bug. Suggested
           stays 0: the numbers are evidence, not an instruction. */
        val safeCoeff = coefficient.takeIf {
            it.isFinite() && it > 0
        } ?: 0.0
        val safeFoodUnits = foodUnits.takeIf {
            it.isFinite() && it >= 0
        } ?: 0.0
        val hardFoodInsulin = safeFoodUnits * safeCoeff
        val hardCorrection = if (ctx.glucoseContextOnly) 0.0 else {
            computeCorrectionRaw(
                glucose, s.threshold, s.correctionDivisor, safeCoeff)
        }
        val hardRaw = hardFoodInsulin + hardCorrection
        val hardNormal = if (s.roundingStep.isFinite() &&
            s.roundingStep > 0
        ) {
            max(0.0, roundDoctor(
                hardRaw, s.roundingStep, glucose, s.threshold))
        } else 0.0
        val (_, reasons) = doseSafetyLevel(
            glucose, safeFoodUnits, maxOf(hardRaw, hardNormal))
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = hardNormal, learningSuggestion = null,
            normalFinalUnits = hardNormal,
            foodInsulin = hardFoodInsulin, correction = hardCorrection,
            fatProteinExtraUnits = 0.0, raw = hardRaw,
            roundedUp = hardNormal > hardRaw,
            exactThreshold = false,
            reasonFa = doseHardBlockFa(
                glucose, safeFoodUnits, hardNormal, reasons),
            activeInsulin = null, minutesSinceRapid = null,
            duplicateWarning = false, ketoneAlert = true,
            warningsFa = emptyList(), iobTrust = 1.0,
            safetyLevel = DoseSafetyLevel.HARD, safetyReasons = reasons,
        )
    }
    /* Every number that can reach the suggested dose is validated: a
       corrupt setting becomes ASK, never a NaN/negative dose. */
    if (!coefficient.isFinite() || coefficient <= 0 ||
        !glucose.isFinite() || glucose < 0 ||
        !foodUnits.isFinite() || foodUnits < 0 ||
        (s.correctionCoefficient != null &&
            (!s.correctionCoefficient.isFinite() ||
                s.correctionCoefficient <= 0 ||
                /* test47: one shared coefficient per doctor order;
                   a separate correction coefficient is a corrupt
                   setting, never a different formula. */
                kotlin.math.abs(s.correctionCoefficient - coefficient) > 1e-9)) ||
        !s.hypoThreshold.isFinite() || s.hypoThreshold <= 0 ||
        !s.ketoneThreshold.isFinite() || s.ketoneThreshold <= 0 ||
        !s.duplicateHours.isFinite() || s.duplicateHours < 0 ||
        !s.roundingStep.isFinite() || s.roundingStep <= 0 ||
        !s.correctionDivisor.isFinite() || s.correctionDivisor <= 0 ||
        !s.threshold.isFinite() || s.threshold <= 0
    ) {
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = 0.0, learningSuggestion = null,
            normalFinalUnits = 0.0, foodInsulin = 0.0, correction = 0.0,
            fatProteinExtraUnits = 0.0, raw = 0.0, roundedUp = false,
            exactThreshold = false,
            reasonFa = "وعده یا ضریب غذا در تنظیمات معلوم نیست؛ الان انسولین نزن. ضریب دستور پزشک را در تنظیمات درست کن، بعد همین غذا را دوباره حساب کن.",
            activeInsulin = null, minutesSinceRapid = null,
            duplicateWarning = false, ketoneAlert = false,
            warningsFa = listOf(
                "وعده یا ضریب غذا معلوم نیست. این حساب قابل اعتماد نیست.",
            ),
            iobTrust = 1.0,
        )
    }
    val foodInsulin = foodUnits * coefficient
    val correction = when {
        ctx.mergedCorrection &&
            ctx.mergedCorrectionRawUnits != null &&
            ctx.mergedCorrectionRawUnits.isFinite() &&
            ctx.mergedCorrectionRawUnits >= 0 ->
            ctx.mergedCorrectionRawUnits
        ctx.glucoseContextOnly -> 0.0
        else -> computeCorrectionRaw(
            glucose, s.threshold, s.correctionDivisor, coefficient)
    }
    if (ctx.mergedCorrection &&
        (ctx.mergedCorrectionRawUnits == null ||
            !ctx.mergedCorrectionRawUnits.isFinite() ||
            ctx.mergedCorrectionRawUnits < 0) &&
        s.coefficients.values.distinct().size > 1
    ) {
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = 0.0, learningSuggestion = null,
            normalFinalUnits = 0.0, foodInsulin = foodInsulin,
            correction = 0.0, fatProteinExtraUnits = 0.0,
            raw = foodInsulin, roundedUp = false,
            exactThreshold = glucose == s.threshold,
            reasonFa = "مقدار خام اصلاحی یکجاشده معلوم نیست؛ با ضریب " +
                "این خوراکی دوباره ساخته نمی‌شود. اصلاحی یکجاشده را " +
                "لغو کن، قند تازه بگیر و غذا را دوباره حساب کن.",
            activeInsulin = null, minutesSinceRapid = null,
            duplicateWarning = false, ketoneAlert = false,
            warningsFa = emptyList(), iobTrust = 1.0,
        )
    }
    /* Zero-food main meal with a correction is a standalone
       correction in disguise: non-actionable. */
    if (meal != MealKey.SNACK && foodUnits <= 0 &&
        !ctx.mergedCorrection && !ctx.glucoseContextOnly &&
        glucose > s.threshold
    ) {
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = roundDoctor(correction, s.roundingStep,
                glucose, s.threshold),
            learningSuggestion = null,
            normalFinalUnits = roundDoctor(correction, s.roundingStep,
                glucose, s.threshold),
            foodInsulin = 0.0,
            correction = correction, fatProteinExtraUnits = 0.0,
            raw = correction, roundedUp = false,
            exactThreshold = false,
            reasonFa = "خوراکی واحد غذا ندارد و این اصلاحی مستقل است؛ " +
                "در متن دستور پزشک (همراه وعده و دو ساعت بعد وعده) " +
                "نیست و خودکار داده نمی‌شود. اگر می‌خورد خوراکی " +
                "انتخاب کن تا با غذا حساب شود.",
            activeInsulin = null, minutesSinceRapid = null,
            duplicateWarning = false, ketoneAlert = false,
            warningsFa = emptyList(), iobTrust = 1.0,
        )
    }
    val fatExtra = fatProteinExtraUnits(
        ctx.fatProteinHigh || ctx.highFatProtein, s.fatProtein,
    )
    val step = s.roundingStep
    /* Fat/protein extra is added AFTER formula rounding, in whole pen
       steps, exempt from snack IOB subtraction. */
    /* test47: a fat/protein extra the pen cannot dial (e.g. 0.1
       with a 1-unit pen) must never silently become a full step. */
    if (fatExtra > 0 &&
        kotlin.math.abs(fatExtra / step -
            kotlin.math.round(fatExtra / step)) > 1e-9
    ) {
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = 0.0, learningSuggestion = null,
            normalFinalUnits = 0.0, foodInsulin = foodInsulin,
            correction = correction, fatProteinExtraUnits = 0.0,
            raw = foodInsulin + correction, roundedUp = false,
            exactThreshold = glucose == s.threshold,
            reasonFa = "انسولین اضافه چربی/پروتئین در تنظیمات با گام " +
                "قلم نمی‌خواند؛ الان انسولین اضافه چربی/پروتئین را نزن. مقدار اضافه را در تنظیمات با گام قلم درست کن، بعد غذا را دوباره حساب کن.",
            activeInsulin = null, minutesSinceRapid = null,
            duplicateWarning = false, ketoneAlert = false,
            warningsFa = listOf(
                "مقدار اضافه چربی/پروتئین قابل تنظیم روی قلم نیست."),
            iobTrust = 1.0,
        )
    }
    val fatExtraStep = if (fatExtra > 0) fatExtra else 0.0
    val raw = foodInsulin + correction
    val exactThreshold = glucose == s.threshold
    /* Exactly at the threshold the regimen rounds DOWN with no
       correction; UP applies only when a doctor confirmed it. */
    val roundedRaw = roundDoctor(raw, step, glucose, s.threshold)
    val roundedUp = roundedRaw > raw + 1e-9
    val normalFinalUnits = max(0.0, roundedRaw) + fatExtraStep
    /* test38 merged-correction overlap guard: subtract the step
       already removed on the correction card, one-step floor. */
    val mergedDeduction = if (ctx.mergedCorrection &&
        ctx.mergedCorrectionDeductionUnits.isFinite() &&
        ctx.mergedCorrectionDeductionUnits > 0 &&
        normalFinalUnits >= step
    ) {
        minOf(
            ctx.mergedCorrectionDeductionUnits,
            normalFinalUnits - step,
        ).coerceAtLeast(0.0)
    } else 0.0
    val mergedSuggestedUnits = normalFinalUnits - mergedDeduction

    val warningsFa = mutableListOf<String>()
    val ketoneAlert = glucose >= s.ketoneThreshold
    if (ketoneAlert) {
        /* test29: neutral — whether a correction is given is the
           correction decision's sentence, never this warning's.
           test61: at/above the high-input line, ketone checking is
           now, not deferred to the two-hour recheck. */
        warningsFa += if (glucose >= DOSE_HIGH_GLUCOSE) {
            "قند خیلی بالاست؛ همین حالا کتون را چک کن و اگر علامت دارد یا کتون مثبت است با تیم درمان تماس بگیر."
        } else {
            "قند بالاست؛ ۲ ساعت دیگر قند را دوباره بگیر. " +
                "اگر آن موقع هم بالا بود یا بیمار بود یا علامت داشت، کتون تست می‌شود."
        }
    }
    val (safetyLevel, safetyReasons) = doseSafetyLevel(
        glucose, foodUnits, maxOf(raw, normalFinalUnits))
    if (safetyLevel == DoseSafetyLevel.HIGH) {
        warningsFa += doseHighWarningFa(
            glucose, foodUnits, normalFinalUnits, safetyReasons)
    }
    if (ctx.hasUnknownCarbs) {
        warningsFa += "خوراکی نامشخص در حساب نیامده و صفر حساب نشده است؛ " +
            "مقدار کربوهیدرات روی برچسب را وارد کن یا خوراکی مشخص انتخاب کن؛ حدس نزن."
    }
    if (ctx.highFatProtein || ctx.fatProteinHigh) {
        warningsFa += "این غذا چربی/پروتئین زیادی دارد؛ قند ممکن است " +
            "دیرتر و طولانی‌تر بالا برود."
    }
    if (fatExtraStep > 0) {
        warningsFa += "برای اثر دیررس، طبق تنظیم صریح مدیر/دکتر " +
            "${faNum(fatExtraStep)} واحد انسولین اضافه جدا از حساب غذا آمده است."
    }
    if (ctx.recentZeroDoseCarbG >= 15 && foodUnits > 0) {
        warningsFa += "در چند ساعت گذشته میان‌وعده‌های کربوهیدراتی بدون " +
            "انسولین جدا ثبت شده و جمعشان به حدود یک واحد غذا رسیده " +
            "است؛ این بار را با دقت حساب کن و اگر تکرار می‌شود از تیم " +
            "درمان بپرس."
    }
    if (ctx.pendingInsulin) {
        warningsFa += "یک انسولین ثبت شده ولی هنوز معلوم نیست زده شده یا " +
            "نه. اول همان را روشن کن."
    }
    if (exactThreshold && !ctx.glucoseContextOnly &&
        !s.exactThresholdDoctorConfirmed
    ) {
        warningsFa += "قند دقیقاً روی مرز ${faNum(s.threshold)} است؛ اصلاحی فقط بالای مرز داده می‌شود. عدد را دوباره چک کن و اگر درست است تیک هشدار را بزن."
    }

    val minutesSinceRapid = ctx.lastRapid?.let {
        (ctx.entryMs - it.atMs) / 60000.0
    }
    /* test42: ONE duplicate-window rule for every food path, exactly
       the server's rule: an injected rapid less than duplicateHours
       before this entry needs a written reason, or the server
       refuses the record. The merged-snack path used the snack
       minimum (60 min) instead, so a merged correction+snack about
       two hours after lunch got no warning, no reason was asked,
       and the server rejected the save. Nearest past rapid wins;
       a rapid stamped after this entry is handled by the manual-
       time gate above, never counted as a prior dose here. */
    val nearestPastRapidMinutes = (ctx.recentRapids +
        listOfNotNull(ctx.lastRapid))
        .filter { it.units > 0 && it.units.isFinite() }
        .map { (ctx.entryMs - it.atMs) / 60000.0 }
        .filter { it.isFinite() && it >= 0 }
        .minOrNull()
    fun duplicateWarningFor(suggestedUnits: Double): Boolean =
        suggestedUnits > 0 && nearestPastRapidMinutes != null &&
            nearestPastRapidMinutes < s.duplicateHours * 60

    if (safetyLevel == DoseSafetyLevel.HARD &&
        glucose >= s.hypoThreshold
    ) {
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = normalFinalUnits, learningSuggestion = null,
            normalFinalUnits = normalFinalUnits,
            foodInsulin = foodInsulin, correction = correction,
            fatProteinExtraUnits = fatExtraStep, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = doseHardBlockFa(
                glucose, foodUnits, normalFinalUnits, safetyReasons),
            activeInsulin = null, minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = false, ketoneAlert = ketoneAlert,
            warningsFa = emptyList(), iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }
    if (glucose < s.hypoThreshold) {
        return DoseResult(
            outcome = DoseOutcome.HYPO, suggestedUnits = 0.0,
            formulaUnits = normalFinalUnits, learningSuggestion = null,
            normalFinalUnits = normalFinalUnits,
            foodInsulin = foodInsulin, correction = correction,
            fatProteinExtraUnits = fatExtraStep, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = "قند ${faNum(glucose)} زیر حد افت " +
                "${faNum(s.hypoThreshold)} است؛ انسولین نزن. اول " +
                "حدود ۱۵ گرم کربوهیدرات سریع بده (مثلاً ۱۲۰ " +
                "میلی‌لیتر آبمیوه معمولی)، ۱۵ دقیقه بعد دوباره قند " +
                "بگیر و اگر هنوز زیر ${faNum(s.hypoThreshold)} بود " +
                "تکرار کن. بعد از برگشت قند، غذا و دوز را با قند " +
                "تازه دوباره حساب کن.",
            activeInsulin = null, minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = false, ketoneAlert = ketoneAlert,
            warningsFa = warningsFa, iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }

    /* test29: hypo treatment still open — no positive dose until
       it is finished and glucose is rechecked. */
    if (ctx.hypoInProgress && normalFinalUnits > 0) {
        return DoseResult(
            outcome = DoseOutcome.RECHECK, suggestedUnits = 0.0,
            formulaUnits = normalFinalUnits, learningSuggestion = null,
            normalFinalUnits = normalFinalUnits,
            foodInsulin = foodInsulin, correction = correction,
            fatProteinExtraUnits = fatExtraStep, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = "افت قند هنوز تمام نشده؛ اول همان را تمام کن و " +
                "دوباره قند بگیر. الان انسولین نزن.",
            activeInsulin = null, minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = false, ketoneAlert = ketoneAlert,
            warningsFa = warningsFa, iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }

    /* test29: manual past stamp must not blind the prior-injection
       gate. Any rapid or pending insulin after the manual time, up
       to wall-clock now, asks first. The entry stamp itself stays
       the manual time (callers keep entryMs). */
    val wallNowMs = maxOf(ctx.wallNowMs ?: ctx.entryMs, ctx.entryMs)
    if (wallNowMs > ctx.entryMs && normalFinalUnits > 0) {
        val rapidsAfter = (ctx.recentRapids + listOfNotNull(ctx.lastRapid))
            .filter { it.units > 0 && it.atMs > ctx.entryMs && it.atMs <= wallNowMs }
        val pendingAfter = ctx.pendingInsulinAtMs?.let {
            it > ctx.entryMs && it <= wallNowMs
        } ?: false
        if (rapidsAfter.isNotEmpty() || pendingAfter) {
            val latestRapidAt = rapidsAfter.maxOfOrNull { it.atMs }
            return DoseResult(
                outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
                formulaUnits = normalFinalUnits, learningSuggestion = null,
                normalFinalUnits = normalFinalUnits,
                foodInsulin = foodInsulin, correction = correction,
                fatProteinExtraUnits = fatExtraStep, raw = raw,
                roundedUp = roundedUp, exactThreshold = exactThreshold,
                reasonFa = "بعد از ساعتی که نوشتی یک انسولین ثبت شده؛ " +
                    "اول همان را روشن کن. الان خودکار انسولین نزن.",
                activeInsulin = null,
                minutesSinceRapid = latestRapidAt?.let {
                    (wallNowMs - it) / 60000.0
                } ?: minutesSinceRapid,
                duplicateWarning = true, ketoneAlert = ketoneAlert,
                warningsFa = warningsFa, iobTrust = 1.0,
            )
        }
    }

    /* test49: a merged card that was consumed or overtaken by
       another rapid since it was decided must not issue a dose. */
    val rapidAfterMergedDecision = ctx.mergedCorrection &&
        ctx.mergedCorrectionDecidedAtMs != null &&
        (ctx.recentRapids + listOfNotNull(ctx.lastRapid)).any {
            it.units > 0 && it.atMs > ctx.mergedCorrectionDecidedAtMs &&
                it.atMs <= wallNowMs
        }
    if (ctx.mergedCorrection &&
        (ctx.mergedCorrectionInvalidated || rapidAfterMergedDecision) &&
        normalFinalUnits > 0
    ) {
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = normalFinalUnits, learningSuggestion = null,
            normalFinalUnits = normalFinalUnits,
            foodInsulin = foodInsulin, correction = correction,
            fatProteinExtraUnits = fatExtraStep, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = "این اصلاحی دیگر معتبر نیست؛ یا روی گوشی " +
                "دیگری ثبت شده یا بعد از کارت اصلاحی یک انسولین " +
                "سریع دیگر زده شده است. قند تازه بگیر و از مدیر " +
                "خودکار نزن؛ قند تازه بگیر و غذا را با همان قند دوباره حساب کن.",
            activeInsulin = null, minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = true, ketoneAlert = ketoneAlert,
            warningsFa = warningsFa, iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }
    if (ctx.unverifiedRecentRapid && normalFinalUnits > 0) {
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = normalFinalUnits, learningSuggestion = null,
            normalFinalUnits = normalFinalUnits,
            foodInsulin = foodInsulin, correction = correction,
            fatProteinExtraUnits = fatExtraStep, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = "یک انسولین سریع واردشده و بازبینی‌نشده در " +
                "دفتر هست؛ اول در دفتر مشخص کن واقعاً زده شده یا اشتباه ثبت شده، بعد دوز تازه حساب می‌شود تا پشت سر هم نشود.",
            activeInsulin = null, minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = true, ketoneAlert = ketoneAlert,
            warningsFa = warningsFa, iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }
    /* test47: an unconfirmed insulin or an already-injected
       correction blocks EVERY new positive dose, main meals
       included — a warning alone is not a gate. A merged
       correction's own row is excluded by the caller. */
    if (normalFinalUnits > 0 &&
        (ctx.pendingInsulin || ctx.correctionAlreadyGiven)
    ) {
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = normalFinalUnits, learningSuggestion = null,
            normalFinalUnits = normalFinalUnits,
            foodInsulin = foodInsulin, correction = correction,
            fatProteinExtraUnits = fatExtraStep, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = if (ctx.pendingInsulin) {
                "یک انسولین ثبت شده ولی هنوز معلوم نیست زده شده یا نه. " +
                    "اول همان را روشن کن؛ الان خودکار انسولین نزن."
            } else {
                "اصلاحی این قند قبلاً تزریق شده است؛ دوباره اصلاحی " +
                    "حساب نمی‌شود. قند را دو ساعت بعد دوباره بگیر؛ اگر کتون یا علامت خطر بود با تیم درمان تماس بگیر."
            },
            activeInsulin = null, minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = true, ketoneAlert = ketoneAlert,
            warningsFa = warningsFa, iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }

    if (ctx.glucoseContextOnly && foodUnits > 0) {
        /* Context-only is defined for a zero-unit snack. With food
           present that stale value must not drive a dose. */
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = 0.0, learningSuggestion = null,
            normalFinalUnits = 0.0, foodInsulin = foodInsulin,
            correction = 0.0, fatProteinExtraUnits = 0.0, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = "قند این حساب تازه نیست و خوراکی واحد دارد؛ اول " +
                "قند تازه بگیر، بعد تصمیم بگیر.",
            activeInsulin = null, minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = false, ketoneAlert = false,
            warningsFa = warningsFa.filter { !it.startsWith("قند بالاست") },
            iobTrust = 1.0,
        )
    }

    if (meal != MealKey.SNACK && ctx.hasUnknownCarbs) {
        // Unknown carbs are never silently zero, main meals included.
        return DoseResult(
            outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
            formulaUnits = 0.0, learningSuggestion = null,
            normalFinalUnits = 0.0, foodInsulin = foodInsulin,
            correction = correction, fatProteinExtraUnits = 0.0,
            raw = raw, roundedUp = roundedUp,
            exactThreshold = exactThreshold,
            reasonFa = "کربوهیدرات یک خوراکی این وعده معلوم نیست و صفر " +
                "حساب نمی‌شود؛ کربوهیدرات روی برچسب را وارد کن یا خوراکی مشخص انتخاب کن، بعد دوز را حساب کن. حدس نزن.",
            activeInsulin = null, minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = false, ketoneAlert = ketoneAlert,
            warningsFa = warningsFa, iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }
    if (meal != MealKey.SNACK) {
        val recentMinutes = ctx.recentRapids
            .filter { it.units > 0 }
            .map { (ctx.entryMs - it.atMs) / 60000.0 }
            .filter { it.isFinite() }
        val anyActiveRapid = recentMinutes.any {
            it >= 0 && it < s.snackRule.insulinDurationHours * 60
        } || (minutesSinceRapid != null && minutesSinceRapid >= 0 &&
            minutesSinceRapid < s.snackRule.insulinDurationHours * 60)
        /* test38: a prior rapid less than 120 min before this main
           meal overlaps it, so its still-active part (quadratic
           model over insulinDurationHours) comes off the raw dose
           before nearest/family-half rounding. At/after 120 min
           the doctor formula is unchanged. A merged correction is
           exempt: it was already decided (and overlap-reduced)
           as a correction, and subtracting again would eat it. */
        val overlapRapids = if (ctx.mergedCorrection) emptyList() else {
            (ctx.recentRapids + listOfNotNull(ctx.lastRapid))
                .filter { it.units > 0 && it.units.isFinite() }
                .distinctBy { it.atMs to it.units }
                .filter {
                    val elapsed = (ctx.entryMs - it.atMs) / 60000.0
                    elapsed >= 0 && elapsed < OVERLAP_WINDOW_MINUTES
                }
        }
        val activeDeduction = overlapRapids.sumOf {
            quadraticActiveInsulin(
                it.units, (ctx.entryMs - it.atMs) / 60000.0,
                s.snackRule.insulinDurationHours,
            )
        }
        val hasOverlapDeduction = activeDeduction > 0
        val suggestedUnits = if (hasOverlapDeduction) {
            max(
                0.0,
                roundDoctor(
                    raw - activeDeduction, step, glucose, s.threshold,
                ),
            ) + fatExtraStep
        } else mergedSuggestedUnits
        if (anyActiveRapid && !hasOverlapDeduction &&
            mergedDeduction == 0.0
        ) {
            warningsFa += "هنوز از انسولین سریع قبلی اثر مانده است؛ چون " +
                "از تزریق قبلی دست‌کم دو ساعت گذشته، دوز این وعده طبق " +
                "دستور پزشک حساب شد و دوباره از آن کم نشد. قند دو " +
                "ساعت بعد وعده را بگیر تا اثر غذا و انسولین روشن شود."
        }
        val duplicateWarning = duplicateWarningFor(suggestedUnits)
        return DoseResult(
            outcome = if (suggestedUnits == 0.0) {
                DoseOutcome.NO_SEPARATE
            } else DoseOutcome.NORMAL,
            suggestedUnits = suggestedUnits,
            formulaUnits = normalFinalUnits, learningSuggestion = null,
            normalFinalUnits = normalFinalUnits,
            foodInsulin = foodInsulin, correction = correction,
            fatProteinExtraUnits = fatExtraStep, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = if (hasOverlapDeduction) {
                "حساب خام غذا و اصلاحی ${faNum(raw, 2)} واحد شد؛ چون " +
                    "تزریق سریع قبلی کمتر از دو ساعت پیش بوده و هنوز " +
                    "حدود ${faNum(activeDeduction, 1)} واحد از اثرش " +
                    "مانده، همان اثر از حساب کم شد و دوز نهایی " +
                    "${faNum(suggestedUnits)} واحد است." +
                    (if (suggestedUnits > 0) {
                        " فقط همین ${faNum(suggestedUnits)} واحد را بعد غذا بزن."
                    } else {
                        " الان انسولین جدا نزن."
                    }) +
                    " این کم‌کردن برای روی‌هم نیفتادن انسولین‌هاست، " +
                    "نه دستور جداگانه پزشک."
            } else if (normalFinalUnits == 0.0) {
                if (raw > 0) {
                    "حساب خام کمتر از یک واحد شد و با قلم واحدی صفر " +
                        "می‌شود؛ حدود ${faNum(foodUnits * 15)} گرم " +
                        "کربوهیدرات این وعده پوشش انسولین جدا نمی‌گیرد."
                } else {
                    "حساب طبق دستور پزشک صفر شد. انسولین لازم نیست."
                }
            } else if (ctx.mergedCorrection && mergedDeduction > 0) {
                "غذا و اصلاحی با هم حساب شد؛ فرمول " +
                    "${faNum(normalFinalUnits)} واحد بود و به‌خاطر " +
                    "روی‌هم‌افتادن انسولین‌ها ${faNum(mergedDeduction)} " +
                    "واحد کم شد و دوز نهایی ${faNum(suggestedUnits)} " +
                    "واحد است. اصلاحی جدا نزن؛ فقط همین یک تزریق. " +
                    "این کم‌کردن دستور پزشک نیست."
            } else if (ctx.mergedCorrection) {
                "غذا و اصلاحی با هم حساب شد. اصلاحی جدا نزن. فقط همین یک تزریق."
            } else {
                "طبق دستور پزشک و مقدار غذا حساب شد. بعد غذا بزن."
            },
            activeInsulin = when {
                overlapRapids.isNotEmpty() -> activeDeduction
                mergedDeduction > 0 -> ctx.mergedCorrectionActiveInsulin
                else -> null
            },
            minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = duplicateWarning,
            ketoneAlert = ketoneAlert, warningsFa = warningsFa,
            iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }

    if (ctx.glucoseContextOnly && foodUnits == 0.0 &&
        !ctx.hasUnknownCarbs && !ctx.illness
    ) {
        if (fatExtraStep > 0) {
            return DoseResult(
                outcome = DoseOutcome.ASK, suggestedUnits = 0.0,
                formulaUnits = fatExtraStep, learningSuggestion = null,
                normalFinalUnits = fatExtraStep,
                foodInsulin = foodInsulin, correction = correction,
                fatProteinExtraUnits = fatExtraStep, raw = raw,
                roundedUp = roundedUp,
                exactThreshold = exactThreshold,
                reasonFa = "برای این خوراکی پرچرب/پرپروتئین انسولین اضافه " +
                    "طبق تنظیم دکتر هست، ولی قند تازه نداریم؛ اول قند " +
                    "تازه بگیر، بعد تصمیم بگیر.",
                activeInsulin = null,
                minutesSinceRapid = minutesSinceRapid,
                duplicateWarning = false, ketoneAlert = ketoneAlert,
                warningsFa = warningsFa, iobTrust = 1.0,
            )
        }
        return DoseResult(
            outcome = DoseOutcome.NO_SEPARATE, suggestedUnits = 0.0,
            formulaUnits = 0.0, learningSuggestion = null,
            normalFinalUnits = 0.0, foodInsulin = foodInsulin,
            correction = correction,
            fatProteinExtraUnits = fatExtraStep, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = if (glucose >= s.ketoneThreshold) {
                "خوراکی بدون واحد است، ولی قند قبلی بالا بوده است؛ قند " +
                    "تازه بگیر تا اصلاحی و کتون روشن شود."
            } else {
                "خوراکی بدون واحد است و قند قبلی فقط برای اطلاع است؛ " +
                    "انسولین جدا نمی‌خواهد و تست تازه لازم نیست."
            },
            activeInsulin = null, minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = false, ketoneAlert = ketoneAlert,
            warningsFa = warningsFa, iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }

    if (ctx.mergedCorrection && meal == MealKey.SNACK) {
        /* test26/C04: merging a correction into a snack must NEVER
           bypass the snack safety gates. Illness, unknown carbs and
           a pending insulin ask first; low (70–89) or falling glucose
           rechecks first — even for a zero-food snack. Only a snack
           that passes every gate gets the merged single injection
           (food + correction rounded once, no IOB subtraction). */
        val gateAdvice = snackAdvice(
            SnackAdviceInput(
                glucose = glucose, foodUnits = foodUnits, rawDose = raw,
                normalFinalUnits = normalFinalUnits - fatExtraStep,
                roundingStep = step, glucoseForRounding = glucose,
                hasUnknownCarbs = ctx.hasUnknownCarbs,
                hypoThreshold = s.hypoThreshold,
                correctionThreshold = s.threshold,
                lastRapid = ctx.lastRapid,
                recentRapids = ctx.recentRapids,
                entryMs = ctx.entryMs, rule = s.snackRule,
                askContactName = s.askContactName,
                nextMealWithin2h = nextMealWithin2h(ctx.entryMs),
                activity = ctx.activity, illness = ctx.illness,
                trend = ctx.trend, learning = null,
                nextMealUnlogged = ctx.nextMealUnlogged,
                pendingInsulin = ctx.pendingInsulin,
                standaloneMinMinutes = max(180.0, s.duplicateHours * 60.0),
                mergedCorrection = true,
                mergedCorrectionDecidedAtMs =
                    ctx.mergedCorrectionDecidedAtMs,
                wallNowMs = ctx.wallNowMs,
            ),
        )
        val lowOrFalling = glucose < s.snackRule.glucoseMin ||
            (ctx.trend == Trend.FALLING &&
                glucose < s.snackRule.glucoseMin + 30)
        if (lowOrFalling || gateAdvice.outcome == SnackOutcome.ASK ||
            gateAdvice.outcome == SnackOutcome.RECHECK
        ) {
            val outcome = if (lowOrFalling ||
                gateAdvice.outcome == SnackOutcome.RECHECK
            ) DoseOutcome.RECHECK else DoseOutcome.ASK
            return DoseResult(
                outcome = outcome, suggestedUnits = 0.0,
                formulaUnits = normalFinalUnits,
                learningSuggestion = null,
                normalFinalUnits = normalFinalUnits,
                foodInsulin = foodInsulin, correction = correction,
                fatProteinExtraUnits = fatExtraStep, raw = raw,
                roundedUp = roundedUp,
                exactThreshold = exactThreshold,
                reasonFa = if (lowOrFalling &&
                    gateAdvice.outcome != SnackOutcome.ASK
                ) {
                    "قند پایین است یا دارد پایین می‌آید؛ اول قند را " +
                        "دوباره بگیر، بعد تصمیم بگیر."
                } else gateAdvice.reasonFa,
                activeInsulin = gateAdvice.activeInsulin,
                minutesSinceRapid = gateAdvice.minutesSinceRapid,
                duplicateWarning = false,
                ketoneAlert = ketoneAlert, warningsFa = warningsFa,
                iobTrust = 1.0,
            )
        }
        /* test42: merged correction+snack is still ONE rapid inside
           the server duplicate window after the previous meal, so
           it warns and asks the reason like every other path; the
           separate correction row stays closed (not_injected) and
           is never asked again. */
        val duplicateWarning = duplicateWarningFor(mergedSuggestedUnits)
        return DoseResult(
            outcome = if (mergedSuggestedUnits == 0.0) {
                DoseOutcome.NO_SEPARATE
            } else DoseOutcome.NORMAL,
            suggestedUnits = mergedSuggestedUnits,
            formulaUnits = normalFinalUnits, learningSuggestion = null,
            normalFinalUnits = normalFinalUnits,
            foodInsulin = foodInsulin, correction = correction,
            fatProteinExtraUnits = fatExtraStep, raw = raw,
            roundedUp = roundedUp, exactThreshold = exactThreshold,
            reasonFa = if (mergedDeduction > 0) {
                "غذا و اصلاحی با هم حساب شد؛ فرمول " +
                    "${faNum(normalFinalUnits)} واحد بود و به‌خاطر " +
                    "روی‌هم‌افتادن انسولین‌ها ${faNum(mergedDeduction)} " +
                    "واحد کم شد و دوز نهایی " +
                    "${faNum(mergedSuggestedUnits)} واحد است. اصلاحی " +
                    "جدا نزن؛ فقط همین یک تزریق. این کم‌کردن دستور " +
                    "پزشک نیست."
            } else {
                "غذا و اصلاحی با هم حساب شد؛ اصلاحی جدا نزن، " +
                    "فقط همین یک تزریق."
            },
            activeInsulin = if (mergedDeduction > 0) {
                ctx.mergedCorrectionActiveInsulin
            } else null,
            minutesSinceRapid = minutesSinceRapid,
            duplicateWarning = duplicateWarning,
            ketoneAlert = ketoneAlert, warningsFa = warningsFa,
            iobTrust = 1.0,
            safetyLevel = safetyLevel, safetyReasons = safetyReasons,
        )
    }

    val advice = snackAdvice(
        SnackAdviceInput(
            glucose = glucose, foodUnits = foodUnits, rawDose = raw,
            normalFinalUnits = normalFinalUnits - fatExtraStep,
            roundingStep = step, glucoseForRounding = glucose,
            hasUnknownCarbs = ctx.hasUnknownCarbs,
            hypoThreshold = s.hypoThreshold,
            correctionThreshold = s.threshold,
            lastRapid = ctx.lastRapid, recentRapids = ctx.recentRapids,
            entryMs = ctx.entryMs, rule = s.snackRule,
            askContactName = s.askContactName,
            nextMealWithin2h = nextMealWithin2h(ctx.entryMs),
            activity = ctx.activity, illness = ctx.illness,
            trend = ctx.trend, learning = ctx.learning,
            nextMealUnlogged = ctx.nextMealUnlogged,
            pendingInsulin = ctx.pendingInsulin,
            standaloneMinMinutes = max(180.0, s.duplicateHours * 60.0),
            wallNowMs = ctx.wallNowMs,
        ),
    )
    /* Doctor-confirmed fat/protein extra rides on top of the snack
       decision; ask/recheck never carry an actionable dose. */
    var suggested = advice.suggestedUnits
    var outcome = when (advice.outcome) {
        SnackOutcome.NO_SEPARATE -> DoseOutcome.NO_SEPARATE
        SnackOutcome.NORMAL -> DoseOutcome.NORMAL
        SnackOutcome.RECHECK -> DoseOutcome.RECHECK
        SnackOutcome.ASK -> DoseOutcome.ASK
    }
    var snackReasonFa = advice.reasonFa
    if (fatExtraStep > 0 &&
        (outcome == DoseOutcome.NORMAL || outcome == DoseOutcome.NO_SEPARATE)
    ) {
        suggested += fatExtraStep
        if (outcome == DoseOutcome.NO_SEPARATE) {
            outcome = DoseOutcome.NORMAL
            /* test47: the text must match the final decision — a
               «لازم نیست» beside a positive dose is a trap. */
            snackReasonFa = "خوراکی خودش انسولین جدا نمی‌خواست، ولی " +
                "برای اثر دیررس چربی/پروتئین طبق تنظیم صریح مدیر/دکتر " +
                "${faNum(fatExtraStep)} واحد اضافه حساب شد؛ فقط همین " +
                "را بزن."
        } else {
            snackReasonFa += " برای اثر دیررس چربی/پروتئین طبق تنظیم " +
                "صریح مدیر/دکتر ${faNum(fatExtraStep)} واحد هم اضافه شد."
        }
    }
    /* test42: do not trust advice.minutesSinceRapid here — some
       snack paths return it null while a rapid is still inside
       the window; the central rule above is the server's rule. */
    val duplicateWarning = duplicateWarningFor(
        maxOf(suggested, normalFinalUnits))
    return DoseResult(
        outcome = outcome, suggestedUnits = suggested,
        formulaUnits = advice.formulaUnits + fatExtraStep,
        learningSuggestion = advice.learningSuggestion,
        normalFinalUnits = normalFinalUnits,
        foodInsulin = foodInsulin, correction = correction,
        fatProteinExtraUnits = fatExtraStep, raw = raw,
        roundedUp = roundedUp, exactThreshold = exactThreshold,
        reasonFa = snackReasonFa,
        activeInsulin = advice.activeInsulin,
        minutesSinceRapid = advice.minutesSinceRapid,
        duplicateWarning = duplicateWarning, ketoneAlert = ketoneAlert,
        warningsFa = warningsFa, iobTrust = advice.iobTrust,
        safetyLevel = safetyLevel, safetyReasons = safetyReasons,
    )
}

/** Label food: total carbohydrate grams for a stated amount, scaled to
 *  what was eaten. 15 g carbohydrate = 1 food unit. Unknown
 *  carbohydrate is handled by callers as unknown, never zero. */
fun labelFoodUnits(
    labelCarbsG: Double, labelAmount: Double, eatenAmount: Double,
): Double? {
    if (!labelCarbsG.isFinite() || !labelAmount.isFinite() ||
        !eatenAmount.isFinite() || labelAmount <= 0 ||
        labelCarbsG < 0 || eatenAmount < 0
    ) return null
    return (labelCarbsG / 15) * (eatenAmount / labelAmount)
}
