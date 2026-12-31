package ir.ckar.diabetesapp.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

/* Fat/protein late-effect model (port of the identical 1.8.21
 * client/server copies).
 *
 * Carbohydrate remains the dose driver. Fat and protein are modelled
 * separately because a fatty/protein-heavy meal can make glucose rise
 * later and for longer (roughly 3-5 hours), after the usual two-hour
 * check. By default this layer only informs the family, predicts the
 * late window, schedules one extra check and feeds the report. It adds
 * insulin ONLY when the manager has explicitly enabled a doctor-
 * confirmed extra-units setting; learning never changes that setting
 * or the main meal coefficient.
 *
 * Unknown label values stay unknown (null), never zero. */

enum class FatProteinLevel(val wire: String, val fa: String) {
    LOW("low", "کم"), MODERATE("moderate", "متوسط"),
    HIGH("high", "زیاد"), UNKNOWN("unknown", "نامشخص");

    companion object {
        fun fromWire(wire: String?): FatProteinLevel =
            entries.firstOrNull { it.wire == wire } ?: UNKNOWN
    }
}

data class FatProteinSettings(
    val enabled: Boolean = true,
    val lateCheckEnabled: Boolean = true,
    val lateCheckMinutes: Int = 210,
    val doseAdjustmentEnabled: Boolean = false,
    val doctorConfirmed: Boolean = false,
    val extraInsulinUnits: Double = 0.0,
)

data class FatProteinItemInput(
    val name: String? = null,
    /* Grams in one reference amount; null = not printed / unknown. */
    val fatPerReferenceG: Double? = null,
    val proteinPerReferenceG: Double? = null,
    val factor: Double = 1.0,
    val tipFa: String? = null,
    val tipDone: Boolean = false,
    val tipFatReduction: Double = 0.0,
    val tipProteinReduction: Double = 0.0,
)

data class FatProteinSummary(
    /* Known totals eaten. Null when any selected item is unknown, so
       an unknown is never presented as a complete total or as zero. */
    val fatG: Double?,
    val proteinG: Double?,
    val knownFatG: Double,
    val knownProteinG: Double,
    val unknownCount: Int,
    val level: FatProteinLevel,
    val high: Boolean,
    val manualHigh: Boolean,
    val tipDoneCount: Int,
    val tipCount: Int,
    val tipReduction: Double,
    val lateCheckMinutes: Int,
    val extraInsulinUnits: Double,
    val messageFa: String,
    val unknownMessageFa: String,
    val detailFa: String,
    val settings: FatProteinSettings,
)

private fun round1(v: Double): Double = round(v * 10) / 10
private fun validGram(v: Double?): Boolean =
    v != null && v.isFinite() && v >= 0 && v <= 1000

/** Level for one reference amount or one whole meal, from total grams.
 *  High: fat >=20 g, or fat >=12 g with fat share >=0.25 of
 *  fat+protein. Moderate: fat >=5 g or protein >=15 g. Lean protein
 *  alone (grilled chicken breast) is moderate, not high. */
fun fatProteinLevel(fatG: Double, proteinG: Double): FatProteinLevel {
    val fatShare = if (fatG + proteinG > 0) fatG / (fatG + proteinG) else 0.0
    if (fatG >= 20 || (fatG >= 12 && fatShare >= 0.25)) {
        return FatProteinLevel.HIGH
    }
    if (fatG >= 5 || proteinG >= 15) return FatProteinLevel.MODERATE
    return FatProteinLevel.LOW
}

/** Extra insulin is zero unless every explicit gate is on. */
fun fatProteinExtraUnits(high: Boolean, settings: FatProteinSettings): Double {
    if (!settings.enabled || !high || !settings.doseAdjustmentEnabled ||
        !settings.doctorConfirmed
    ) return 0.0
    val units = settings.extraInsulinUnits
    return if (units.isFinite() && units > 0 && units <= 5) units else 0.0
}

fun summarizeFatProtein(
    items: List<FatProteinItemInput>,
    settingsIn: FatProteinSettings = FatProteinSettings(),
    manualHigh: Boolean = false,
): FatProteinSummary {
    val configuredLateMinutes = min(
        300, max(180, if (settingsIn.lateCheckMinutes == 0) 210
        else settingsIn.lateCheckMinutes),
    )
    val settings = settingsIn.copy(lateCheckMinutes = configuredLateMinutes)
    var knownFatG = 0.0
    var knownProteinG = 0.0
    var unknownCount = 0
    var tipDoneCount = 0
    var tipCount = 0
    var fatBeforeTips = 0.0
    var fatRemovedByTips = 0.0
    for (item in items) {
        val factor = if (item.factor.isFinite() && item.factor > 0) {
            item.factor
        } else 0.0
        if (item.tipFa != null) tipCount += 1
        if (item.tipDone) tipDoneCount += 1
        /* test47: NaN ratios become 0, never reach roundToInt. */
        val fatReduction = if (item.tipDone &&
            item.tipFatReduction.isFinite()
        ) {
            min(0.85, max(0.0, item.tipFatReduction))
        } else 0.0
        val proteinReduction = if (item.tipDone &&
            item.tipProteinReduction.isFinite()
        ) {
            min(0.5, max(0.0, item.tipProteinReduction))
        } else 0.0
        if (!validGram(item.fatPerReferenceG) ||
            !validGram(item.proteinPerReferenceG)
        ) {
            unknownCount += 1
            if (validGram(item.fatPerReferenceG)) {
                val before = item.fatPerReferenceG!! * factor
                fatBeforeTips += before
                fatRemovedByTips += before * fatReduction
                knownFatG += before * (1 - fatReduction)
            }
            if (validGram(item.proteinPerReferenceG)) {
                knownProteinG += item.proteinPerReferenceG!! * factor *
                    (1 - proteinReduction)
            }
            continue
        }
        val beforeFat = item.fatPerReferenceG!! * factor
        fatBeforeTips += beforeFat
        fatRemovedByTips += beforeFat * fatReduction
        knownFatG += beforeFat * (1 - fatReduction)
        knownProteinG += item.proteinPerReferenceG!! * factor *
            (1 - proteinReduction)
    }
    knownFatG = round1(knownFatG)
    knownProteinG = round1(knownProteinG)
    val knownLevel = fatProteinLevel(knownFatG, knownProteinG)
    val high = settings.enabled && (manualHigh ||
        knownLevel == FatProteinLevel.HIGH)
    val level = when {
        !settings.enabled ->
            if (unknownCount > 0) FatProteinLevel.UNKNOWN else knownLevel
        high -> FatProteinLevel.HIGH
        unknownCount > 0 -> FatProteinLevel.UNKNOWN
        else -> knownLevel
    }
    val tipReduction = if (fatBeforeTips > 0) {
        round(fatRemovedByTips / fatBeforeTips * 1000) / 1000
    } else 0.0
    /* A completed tip that lowers the load also brings the extra check
       earlier (never before 3 h). */
    val effectiveLateMinutes = max(
        180, configuredLateMinutes - (tipReduction * 60).roundToInt(),
    )
    val extraInsulinUnits = fatProteinExtraUnits(high, settings)
    /* The spoken hour must match the scheduled late check. */
    val messageFa = if (settings.enabled && high) {
        /* test47: spoken time derives from effective minutes. */
        "ممکن است قند دیرتر بالا برود؛ حدود " +
            "${faNum(effectiveLateMinutes / 60.0, 1)} ساعت بعد یک تست بگیر."
    } else ""
    val unknownMessageFa = if (settings.enabled && unknownCount > 0) {
        "چربی یا پروتئین یکی از خوراکی‌ها روی برچسب معلوم نیست؛ اثر " +
            "اثر دیررسش معلوم نیست و صفر حساب نشده."
    } else ""
    val detailFa = if (unknownCount > 0) {
        "چربی و پروتئینِ معلوم دست‌کم حدود $knownFatG و $knownProteinG " +
            "گرم است؛ $unknownCount خوراکی نامشخص دارد."
    } else {
        "چربی حدود $knownFatG گرم و پروتئین حدود $knownProteinG گرم؛ " +
            "سطح اثر دیررس: ${level.fa}."
    }
    return FatProteinSummary(
        fatG = if (unknownCount > 0) null else knownFatG,
        proteinG = if (unknownCount > 0) null else knownProteinG,
        knownFatG = knownFatG, knownProteinG = knownProteinG,
        unknownCount = unknownCount, level = level, high = high,
        manualHigh = manualHigh,
        tipDoneCount = tipDoneCount, tipCount = tipCount,
        tipReduction = tipReduction,
        lateCheckMinutes = effectiveLateMinutes,
        extraInsulinUnits = extraInsulinUnits,
        messageFa = messageFa, unknownMessageFa = unknownMessageFa,
        detailFa = detailFa, settings = settings,
    )
}

/** Separate late-window prediction term (mg/dL), never folded into the
 *  carb coefficient. [learnedBias] comes from 3-5 h outcomes only. */
fun lateRisePredictionMgDl(
    knownFatG: Double, knownProteinG: Double,
    level: FatProteinLevel?, high: Boolean,
    learnedBias: Double = 0.0,
): Int {
    if (!high && level != FatProteinLevel.HIGH) return 0
    val fat = if (knownFatG.isFinite()) knownFatG else 0.0
    val protein = if (knownProteinG.isFinite()) knownProteinG else 0.0
    val bias = if (learnedBias.isFinite()) learnedBias else 0.0
    val score = fat + protein * 0.6
    val base = min(70.0, max(15.0, (score - 12) * 1.6))
    return min(110.0, max(0.0, base + bias)).roundToInt()
}

data class BedtimeFatProteinAdvice(
    val messageFa: String,
    val suggestionsFa: List<String>,
    val minutesToBedtime: Int,
    val lateCheckMinutes: Int,
)

/** Near-bedtime guidance for a high fat/protein food WITH carbohydrate.
 *  Never leaves the child hungry and never simply says «do not eat»;
 *  with a low glucose it does not suggest eating less at all. */
fun bedtimeFatProteinAdvice(
    entryMs: Long,
    bedtimeTime: String,
    glucose: Double?,
    foodUnits: Double,
    high: Boolean,
    lateCheckMinutes: Int,
): BedtimeFatProteinAdvice? {
    if (!high || foodUnits < 1) return null
    val nowMin = tehranMinutesOfDay(entryMs)
    val bedMin = timeToMinutes(bedtimeTime) ?: return null
    var minutesToBedtime = bedMin - nowMin
    if (minutesToBedtime < -720) minutesToBedtime += 1440
    if (minutesToBedtime > 180 || minutesToBedtime < -120) return null
    val lowGlucose = glucose != null && glucose < 90
    val highGlucose = glucose != null && glucose >= 180
    val suggestionsFa = if (lowGlucose) {
        listOf(
            "گرسنه نماند. همین خوراکی یا یک جایگزین سیرکننده کم‌چرب بخورد.",
            "قبل خواب قند را بگیر و آلارم دیررس را نگه دار.",
        )
    } else {
        listOf(
            if (highGlucose) {
                "اگر می‌شود مقدار کمتر، یا جایگزین کم‌چرب و سیرکننده مثل " +
                    "ماست کم‌چرب، تخم‌مرغ، پنیر کم‌چرب یا سبزی با پروتئین کم‌چرب."
            } else {
                "اگر می‌شود مقدار کمتر، یا جایگزین کم‌چرب و سیرکننده. گرسنه نماند."
            },
            if (minutesToBedtime > 45) {
                "اگر می‌شود همین حالا بخورد، نه نزدیک خواب."
            } else "قبل خواب قند را بگیر.",
            "آلارم اندازه‌گیری دیررس را نگه دار؛ بالا رفتن ممکن است به " +
                "ساعت خواب یا نیمه‌شب برسد.",
        )
    }
    return BedtimeFatProteinAdvice(
        messageFa = "این خوراکی پرچرب/پرپروتئین نزدیک خواب است؛ قند ممکن " +
            "است دیرتر، حتی بعد از خواب، بالا برود.",
        suggestionsFa = suggestionsFa,
        minutesToBedtime = minutesToBedtime,
        lateCheckMinutes = lateCheckMinutes,
    )
}
