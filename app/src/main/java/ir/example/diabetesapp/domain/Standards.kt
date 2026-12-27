package ir.example.diabetesapp.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/* ISPAD/ADA pediatric type-1 standards helpers (port of 1.8.21
 * standards.ts). Doctor-regimen text in settings always overrides
 * these general plans; nothing here changes a prescribed dose. */

data class StandardsSettings(
    val hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    val hypoMinutes: Int = DoctorDefaults.HYPO_MINUTES,
    val ketoneThreshold: Double = DoctorDefaults.KETONE_THRESHOLD,
    val childWeightKg: Double? = null,
    val glucagonDoseFa: String = "",
    val glucagonExpiryDate: String = "",
    val sickDayPlanFa: String = "",
    val exercisePlanFa: String = "",
    val bedtimePlanFa: String = "",
)

/** ISPAD hypoglycemia: ~0.3 g/kg fast glucose (cap 15 g), recheck
 *  15 min. Without a manager-entered weight, ADA 15 g rule. */
fun hypoTreatmentGrams(weightKg: Double?): Int {
    if (weightKg == null || !(weightKg > 0)) return 15
    return min(15, max(5, (weightKg * 0.3).roundToInt()))
}

fun hypoPlanFa(s: StandardsSettings, doctorText: String = ""): String {
    if (doctorText.isNotBlank()) return doctorText.trim()
    val g = hypoTreatmentGrams(s.childWeightKg)
    return "${faNum(g)} گرم قند سریع بده (حدود ${faNum(g * 10)} " +
        "میلی‌لیتر آبمیوه معمولی)، ${faNum(s.hypoMinutes)} دقیقه صبر کن " +
        "و دوباره تست بگیر. اگر هنوز زیر ${faNum(s.hypoThreshold)} بود، " +
        "همین قدم را تکرار کن."
}

fun glucagonWarningFa(s: StandardsSettings, todayIso: String): String? {
    if (s.glucagonDoseFa.isBlank()) {
        return "دوز گلوکاگون در تنظیمات ثبت نشده؛ از دکتر بپرس و اینجا بنویس."
    }
    if (s.glucagonExpiryDate.isNotEmpty() &&
        s.glucagonExpiryDate < todayIso.take(10)
    ) {
        return "تاریخ گلوکاگون گذشته است؛ همین امروز جایگزین بگیر و با " +
            "دکتر چک کن."
    }
    return null
}

enum class KetoneResult(val wire: String, val fa: String) {
    NEGATIVE("negative", "منفی"),
    TRACE("trace", "ناچیز"),
    SMALL("small", "کم (+)"),
    MODERATE("moderate", "متوسط (++)"),
    LARGE("large", "زیاد (+++)");

    companion object {
        fun fromWire(wire: String?): KetoneResult? =
            entries.firstOrNull { it.wire == wire }
    }
}

fun ketoneAdviceFa(
    k: KetoneResult, sick: Boolean, s: StandardsSettings,
): String {
    val plan = s.sickDayPlanFa.trim()
    val planSuffix = if (plan.isNotEmpty()) " برنامه پزشک: $plan" else ""
    return when (k) {
        KetoneResult.LARGE ->
            "کتون زیاد است. منتظر نمان؛ همین حالا اورژانس. انسولین پایه " +
                "را قطع نکن.$planSuffix"
        KetoneResult.MODERATE ->
            "کتون متوسط است. همین حالا با پزشک یا تیم درمان تماس بگیر و " +
                "دستور بگیر؛ مایعات جرعه‌جرعه بده و انسولین پایه را قطع " +
                "نکن.$planSuffix"
        KetoneResult.SMALL ->
            if (plan.isNotEmpty() && sick) plan
            else "کتون کم دیده شد. مایعات بده، انسولین را قطع نکن، ۲ " +
                "ساعت دیگر دوباره تست کن. اگر بالا رفت با پزشک تماس بگیر."
        KetoneResult.TRACE ->
            if (plan.isNotEmpty() && sick) plan
            else if (sick) {
                "کتون ناچیز است؛ در بیماری قند هر ۱ تا ۲ ساعت و کتون هر " +
                    "۲ تا ۴ ساعت چک شود. انسولین پایه را قطع نکن."
            } else {
                "کتون ناچیز است؛ قند و حالش را زیر نظر بگیر."
            }
        KetoneResult.NEGATIVE ->
            if (plan.isNotEmpty() && sick) plan
            else if (sick) {
                "کتون منفی است؛ در بیماری هر ۱ تا ۲ ساعت قند را چک کن و " +
                    "مایعات بده. انسولین پایه را قطع نکن."
            } else {
                "کتون منفی است؛ طبق برنامه معمول ادامه بده."
            }
    }
}

/** Sick-day repeat check: ISPAD glucose+ketone every 1-2 h while ill. */
const val SICK_RECHECK_MINUTES = 90

fun exercisePlanFa(glucose: Double?, s: StandardsSettings): String {
    if (s.exercisePlanFa.isNotBlank()) return s.exercisePlanFa.trim()
    if (glucose == null) {
        return "قبل ورزش قند را بگیر؛ خوراکی درمانی همراهش باشد. حین و " +
            "بعد ورزش هم تست بگیر؛ افت می‌تواند شب بعد از ورزش بیاید."
    }
    val hypo = s.hypoThreshold
    if (glucose < hypo) {
        return "قند زیر ${faNum(hypo)} است: اول افت را درمان کن، ورزش را " +
            "تا بالا آمدن قند عقب بینداز."
    }
    if (glucose < hypo + 20) {
        return "قند پایینِ نزدیک افت است: قبل ورزش خوراکی کربوهیدراتی " +
            "طبق برنامه دکتر بده و دوباره تست بگیر."
    }
    /* At the threshold itself the ketone check applies (>=). */
    if (glucose >= s.ketoneThreshold) {
        return "قند بالای ${faNum(s.ketoneThreshold)} است: اول کتون را " +
            "چک کن؛ با کتون متوسط/زیاد ورزش نکند و با دکتر تماس بگیر."
    }
    return "قند برای شروع ورزش در بازه قابل قبول است؛ خوراکی درمانی " +
        "همراهش باشد و حین/بعد ورزش و قبل خواب تست بگیر."
}

fun bedtimePlanFa(glucose: Double?, s: StandardsSettings): String {
    if (s.bedtimePlanFa.isNotBlank()) return s.bedtimePlanFa.trim()
    if (glucose == null) return "قبل خواب قند را بگیر."
    val hypo = s.hypoThreshold
    if (glucose < hypo) {
        return "قند زیر ${faNum(hypo)} است: اول افت را درمان کن و دوباره " +
            "تست بگیر؛ بدون بالا آمدن قند نخوابد."
    }
    if (glucose < hypo + 20) {
        return "قند قبل خواب پایین است: میان‌وعده قبل خواب فقط طبق " +
            "برنامه دکتر؛ اگر برنامه‌ای نوشته نشده از دکتر بپرس و شب " +
            "تست بگیر."
    }
    if (glucose <= 150) {
        return "قند قبل خواب در بازه معمول است؛ طبق برنامه معمول بخوابد."
    }
    return "قند قبل خواب بالاست؛ اصلاحی فقط طبق دستور پزشک و کتون را " +
        "در آستانه تنظیمات چک کن."
}

data class ActiveInsulin(
    val active: Double,
    val minutesSinceLast: Double?,
)

/** Sum active insulin from ALL recent rapid doses (quadratic fade). */
fun activeInsulinSum(
    doses: List<RapidDose>, entryMs: Long,
    durationHours: Double, trust: Double = 1.0,
): ActiveInsulin {
    var active = 0.0
    var last: Double? = null
    /* A corrupt duration/trust must not amplify insulin on board. */
    val duration = if (durationHours.isFinite() && durationHours > 0) {
        durationHours
    } else 4.0
    val safeTrust = if (trust.isFinite()) trust else 1.0
    for (d in doses) {
        val mins = (entryMs - d.atMs) / 60000.0
        if (mins < 0 || !(d.units > 0)) continue
        if (last == null || mins < last) last = mins
        val tau = mins / (duration * 60)
        if (tau < 1) active += d.units * (1 - tau) * (1 - tau)
    }
    return ActiveInsulin(
        active * min(1.15, max(0.65, safeTrust)), last,
    )
}
