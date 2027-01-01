package ir.ckar.diabetesapp.domain

import kotlin.math.abs
import kotlin.math.round

/* Precise manager-settings validation (typed port of 1.8.21
 * settings-validation.ts). Every error names the exact field, its
 * current value, the correct range and what to do, in plain Persian.
 * Ranges mirror the server settings schema. */

data class SettingsFieldError(
    val field: String,
    val labelFa: String,
    val messageFa: String,
)

fun faValue(n: Double): String {
    val s = if (n == n.toLong().toDouble()) {
        n.toLong().toString()
    } else (round(n * 1000) / 1000).toString()
    return faDigits(s).replace('.', '٫')
}

/** Decimal input as typed on a Persian phone: Latin/Persian/Arabic
 *  digits and ".", "٫" or "," as separator all parse. */
fun parseDecimalInput(s: String): Double? {
    /* test48: ٬ is a thousands separator ONLY in valid 3-digit
       grouping (۱٬۵۰۰); «۱٬۵» must not silently become 15. */
    val trimmed = s.trim()
    if (trimmed.contains('٬') &&
        !Regex("^-?[0-9۰-۹٠-٩]{1,3}(٬[0-9۰-۹٠-٩]{3})+([٫.,][0-9۰-۹٠-٩]+)?$")
            .matches(trimmed)
    ) return null
    val norm = s.map { c ->
        val fa = FA_DIGITS.indexOf(c)
        val ar = "٠١٢٣٤٥٦٧٨٩".indexOf(c)
        when {
            fa >= 0 -> '0' + fa
            ar >= 0 -> '0' + ar
            c == '٬' -> '\u0000'
            c == '٫' || c == ',' -> '.'
            else -> c
        }
    }.joinToString("").replace("\u0000", "").trim()
    /* test74 (U73-05): «70.» is a finished integer typed with a
       trailing dot; accept it instead of keeping it in the field
       and rejecting on save. Lone dots still reject. */
    val cleaned = if (Regex("^-?\\d+\\.$").matches(norm)) {
        norm.dropLast(1)
    } else norm
    if (cleaned.isEmpty() || !Regex("^-?\\d*\\.?\\d*$").matches(cleaned) ||
        cleaned == "." || cleaned == "-" || cleaned.startsWith(".") || cleaned.endsWith(".") || cleaned.startsWith("-.")
    ) return null
    return cleaned.toDoubleOrNull()?.takeIf { it.isFinite() }
}

/** All manager settings in one typed value. Defaults = current
 *  doctor order, every field manager-adjustable. */
data class ManagerSettings(
    val childName: String = "",
    val childBirthdateJalali: String = "",
    val askContactName: String = "",
    val childWeightKg: Double? = null,
    val hypoTreatmentFa: String = "",
    val doctorQuestionsFa: String = "",
    val dose: DoseSettings = DoseSettings(),
    val penStepBasal: Double = 1.0,
    val useFixedCoefficient: Boolean = true,
    val fixedCoefficient: Double = DoctorDefaults.COEFFICIENT,
    val hypoMinutes: Int = DoctorDefaults.HYPO_MINUTES,
    val twoHourMinutes: Int = DoctorDefaults.TWO_HOUR_MINUTES,
    val ketonePersistenceMinutes: Int =
        DoctorDefaults.KETONE_PERSISTENCE_MINUTES,
    val ketoneTestOnFirstHigh: Boolean = false,
    val nightCheckEnabled: Boolean = true,
    val nightCheckTime: String = DoctorDefaults.NIGHT_CHECK_TIME,
    val remindNight: Boolean = true,
    val alarms: AlarmSettings = AlarmSettings(),
    val learning: LearningSettings = LearningSettings(),
    val routineLearning: RoutineSettings = RoutineSettings(),
    val doctorTitration: DoctorTitrationSettings = DoctorTitrationSettings(),
    val standards: StandardsSettings = StandardsSettings(),
    val supplies: SuppliesLite = SuppliesLite(),
    val glucagonExpiryDate: String = "",
    val suppliesPenOpenedDate: String = "",
    val suppliesPenExpiryDate: String = "",
    val suppliesStripExpiryDate: String = "",
)

fun validateSettings(s: ManagerSettings, todayIso: String): List<SettingsFieldError> {
    val errors = mutableListOf<SettingsFieldError>()
    fun err(field: String, labelFa: String, messageFa: String) {
        errors += SettingsFieldError(field, labelFa, messageFa)
    }
    fun range(
        field: String, labelFa: String, value: Double?,
        min: Double, max: Double,
        integer: Boolean = false, exclusiveMin: Boolean = false,
    ) {
        val rangeFa = if (exclusiveMin) {
            "بیشتر از ${faValue(min)} و حداکثر ${faValue(max)}"
        } else "بین ${faValue(min)} تا ${faValue(max)}"
        if (value == null || !value.isFinite()) {
            err(field, labelFa,
                "«$labelFa» خالی یا خوانا نیست؛ یک عدد $rangeFa وارد کن.")
            return
        }
        if (integer && value != value.toLong().toDouble()) {
            err(field, labelFa,
                "«$labelFa» الان ${faValue(value)} است و باید عدد صحیح " +
                    "$rangeFa باشد؛ اعشارش را بردار.")
            return
        }
        val below = if (exclusiveMin) value <= min else value < min
        if (below || value > max) {
            err(field, labelFa,
                "«$labelFa» الان ${faValue(value)} است؛ باید $rangeFa " +
                    "باشد. عدد درستِ دستور پزشک را وارد کن.")
        }
    }
    fun time(field: String, labelFa: String, value: String) {
        if (!Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(value)) {
            err(field, labelFa,
                "«$labelFa» الان «${value.ifEmpty { "خالی" }}» است؛ ساعت " +
                    "را به شکل ۱۱:۰۰ وارد کن.")
        }
    }
    fun textCap(field: String, labelFa: String, value: String, max: Int) {
        if (value.length > max) {
            err(field, labelFa,
                "«$labelFa» باید متن حداکثر ${faValue(max.toDouble())} " +
                    "حرف باشد؛ خلاصه‌اش کن.")
        }
    }
    fun isoDate(
        field: String, labelFa: String, value: String,
        notFuture: Boolean = false,
    ) {
        if (value.isEmpty()) return
        val ok = Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(value) &&
            try {
                val p = value.split("-").map { it.toInt() }
                isRealDate(p[0], p[1], p[2])
            } catch (e: Exception) {
                false
            }
        if (!ok) {
            err(field, labelFa,
                "«$labelFa» خوانا نیست؛ تاریخ را دوباره از تقویم انتخاب " +
                    "کن تا هشدار انقضا کار کند.")
        } else if (notFuture && value > todayIso.take(10)) {
            err(field, labelFa,
                "«$labelFa» در آینده است؛ تاریخ بازکردن قلم نمی‌تواند بعد " +
                    "از امروز باشد.")
        }
    }

    if (s.hypoTreatmentFa.length > 500) {
        err("hypoTreatment", "متن درمان افت",
            "«متن درمان افت» بیش از ۵۰۰ حرف است؛ خلاصه‌اش کن تا هنگام " +
                "افت سریع خوانده شود.")
    } else if (s.hypoTreatmentFa.trim().length < 2) {
        err("hypoTreatment", "متن درمان افت",
            "«متن درمان افت» خالی است؛ برنامه پزشک برای افت قند را " +
                "بنویس تا هنگام افت، قدم اول خالی نباشد.")
    }
    if (s.childName.trim().length > 40) {
        err("childName", "نام کودک",
            "«نام کودک» باید حداکثر ۴۰ حرف باشد؛ نام کوتاه‌تری بنویس یا " +
                "خالی بگذار تا برنامه «کودک» بگوید.")
    }
    if (s.childBirthdateJalali.isNotEmpty()) {
        val birth = parseJalali(s.childBirthdateJalali)
        if (birth == null) {
            err("childBirthdateJalali", "تاریخ تولد",
                "«تاریخ تولد» درست نیست؛ روز، ماه و سال شمسی را کامل " +
                    "وارد کن. اسفند در سال غیرکبیسه ۲۹ روز دارد.")
        } else {
            val greg = jalaliToGregorianIso(birth)
            if (greg != null && greg > todayIso.take(10)) {
                err("childBirthdateJalali", "تاریخ تولد",
                    "«تاریخ تولد» در آینده است؛ سال تولد را دوباره چک کن.")
            }
        }
    }
    if (s.askContactName.trim().length > 40) {
        err("askContactName", "اسم در پیام «از … بپرس»",
            "«اسم در پیام از بپرس» باید حداکثر ۴۰ حرف باشد؛ اسم " +
                "کوتاه‌ترش کن یا خالی بذار.")
    }
    s.childWeightKg?.let {
        range("childWeightKg", "وزن کودک (کیلو)", it, 5.0, 200.0)
    }
    textCap("doctorQuestions", "سؤال‌های خانواده از دکتر",
        s.doctorQuestionsFa, 2000)
    textCap("glucagonDoseFa", "دوز گلوکاگون طبق نظر دکتر",
        s.standards.glucagonDoseFa, 200)
    textCap("sickDayPlanFa", "برنامه روز بیماری (طبق نظر دکتر)",
        s.standards.sickDayPlanFa, 1000)
    textCap("exercisePlanFa", "برنامه ورزش پزشک",
        s.standards.exercisePlanFa, 1000)
    textCap("bedtimePlanFa", "برنامه قبل خواب (طبق نظر دکتر)",
        s.standards.bedtimePlanFa, 1000)
    isoDate("glucagonExpiryDate", "انقضای گلوکاگون", s.glucagonExpiryDate)

    val d = s.dose
    if (d.basalUnits != 0.0) range("basalUnits", "مقدار پایه (واحد)", d.basalUnits, 0.5, 100.0) // 0 = clinician order not entered yet
    time("basalTime", "ساعت پایه", d.basalTime)
    if (s.useFixedCoefficient) {
        range("fixedCoefficient", "ضریب ثابت برای همه وعده‌ها",
            s.fixedCoefficient, 0.0, 5.0, exclusiveMin = true)
    } else {
        range("coefficient-breakfast", "ضریب صبحانه",
            d.coefficients[MealKey.BREAKFAST], 0.0, 5.0,
            exclusiveMin = true)
        range("coefficient-lunch", "ضریب ناهار",
            d.coefficients[MealKey.LUNCH], 0.0, 5.0, exclusiveMin = true)
        range("coefficient-dinner", "ضریب شام",
            d.coefficients[MealKey.DINNER], 0.0, 5.0, exclusiveMin = true)
        range("coefficient-snack", "ضریب میان‌وعده",
            d.coefficients[MealKey.SNACK], 0.0, 5.0, exclusiveMin = true)
    }
    d.correctionCoefficient?.let {
        range("correctionCoefficient", "ضریب اصلاحی جدا", it, 0.0, 5.0,
            exclusiveMin = true)
    }
    range("threshold", "مرز اصلاحی", d.threshold, 50.0, 400.0)
    range("correctionDivisor", "مخرج فرمول اصلاحی",
        d.correctionDivisor, 10.0, 1000.0)
    range("roundingStep", "کوچک‌ترین گام قلم انسولین سریع",
        d.roundingStep, 0.1, 5.0)
    range("penStepBasal", "کوچک‌ترین گام قلم انسولین پایه",
        s.penStepBasal, 0.1, 5.0)
    if (s.penStepBasal > 0 &&
        abs(d.basalUnits / s.penStepBasal -
            round(d.basalUnits / s.penStepBasal)) > 0.001
    ) {
        err("basalUnits", "مقدار پایه (واحد)",
            "«مقدار پایه» الان ${faValue(d.basalUnits)} واحد است و با " +
                "گام قلم پایه (${faValue(s.penStepBasal)} واحد) قابل " +
                "عدد را مضرب گام قلم وارد کن، نه هر عددی.")
    }

    val rule = d.snackRule
    range("snackMaxFoodUnits", "حداکثر واحد غذا", rule.maxFoodUnits,
        0.0, 2.0)
    range("snackInsulinDurationHours", "مدت اثر انسولین (ساعت)",
        rule.insulinDurationHours, 1.0, 6.0)
    range("snackGlucoseMin", "کمترین قند میان‌وعده", rule.glucoseMin,
        40.0, 150.0)
    range("snackGlucoseMax", "بیشترین قند میان‌وعده", rule.glucoseMax,
        80.0, 250.0)
    if (rule.glucoseMax <= rule.glucoseMin) {
        err("snackGlucoseMax", "بیشترین قند میان‌وعده",
            "«بیشترین قند میان‌وعده» الان ${faValue(rule.glucoseMax)} " +
                "است و باید از «کمترین قند میان‌وعده» " +
                "(${faValue(rule.glucoseMin)}) بیشتر باشد.")
    }
    range("snackMinMinutes", "کمترین فاصله از تزریق (دقیقه)",
        rule.minMinutesSinceRapid, 0.0, 360.0, integer = true)

    val fp = d.fatProtein
    range("fatLateCheckMinutes", "چند دقیقه تا تست دیررس",
        fp.lateCheckMinutes.toDouble(), 180.0, 300.0, integer = true)
    range("fatExtraInsulinUnits", "انسولین اضافه اثر دیررس (واحد)",
        fp.extraInsulinUnits, 0.0, 5.0)
    if (fp.doseAdjustmentEnabled && !fp.doctorConfirmed) {
        err("fatDoseAdjustment", "انسولین اضافه اثر دیررس",
            "انسولین اضافه غذای چرب فقط با تأیید پزشک ذخیره می‌شود؛ " +
                "تیک تأیید پزشک را بزن یا انسولین اضافه را خاموش کن.")
    }
    if (fp.doseAdjustmentEnabled && !fp.enabled) {
        err("fatDoseAdjustment", "انسولین اضافه اثر دیررس",
            "اثر دیررس خاموش است ولی انسولین اضافه‌اش روشن مانده؛ اول " +
                "اثر دیررس رو روشن کن یا انسولین اضافه رو خاموش کن.")
    }
    if (d.roundingStep > 0 && fp.extraInsulinUnits > 0 &&
        abs(fp.extraInsulinUnits / d.roundingStep -
            round(fp.extraInsulinUnits / d.roundingStep)) > 0.001
    ) {
        err("fatExtraInsulinUnits", "انسولین اضافه اثر دیررس (واحد)",
            "«انسولین اضافه اثر دیررس» الان " +
                "${faValue(fp.extraInsulinUnits)} است و با گام قلم " +
                "(${faValue(d.roundingStep)} واحد) قابل زدن نیست؛ مضربی " +
                "از گام قلم وارد کن.")
    }

    range("hypoThreshold", "حد افت قند", d.hypoThreshold, 40.0, 120.0)
    if (d.threshold >= 50 && d.hypoThreshold <= 120 &&
        d.threshold <= d.hypoThreshold
    ) {
        err("threshold", "مرز اصلاحی",
            "«مرز اصلاحی» الان ${faValue(d.threshold)} است و باید از " +
                "«حد افت قند» (${faValue(d.hypoThreshold)}) بیشتر باشد؛ " +
                "وگرنه یک قند هم افت حساب می‌شود هم اصلاحی می‌گیرد.")
    }
    range("hypoMinutes", "چند دقیقه تا تست دوباره افت",
        s.hypoMinutes.toDouble(), 5.0, 60.0, integer = true)
    range("duplicateHours", "بازه هشدار دوز تکراری (ساعت)",
        d.duplicateHours, 0.5, 12.0)
    range("twoHourMinutes", "چند دقیقه تا تست دو ساعت بعد غذا",
        s.twoHourMinutes.toDouble(), 30.0, 360.0, integer = true)
    range("ketoneThreshold", "آستانه هشدار کتون (قند)",
        d.ketoneThreshold, 140.0, 600.0, integer = true)
    range("ketonePersistenceMinutes",
        "چند دقیقه قند بالا بمونه تا تست کتون",
        s.ketonePersistenceMinutes.toDouble(), 30.0, 360.0,
        integer = true)
    time("bedtimeTime", "ساعت قبل خواب", d.bedtimeTime)
    time("nightCheckTime", "ساعت چک شب", s.nightCheckTime)
    /* Night check must never be half-on. */
    val nightInconsistent = s.remindNight != s.nightCheckEnabled ||
        s.alarms.night.enabled != s.nightCheckEnabled ||
        s.alarms.night.time != s.nightCheckTime
    if (nightInconsistent) {
        err("nightCheckEnabled", "چک شب طبق برنامه دکتر",
            "«چک شب» نیمه‌روشن است؛ برنامه پزشک، یادآوری و آلارم شب " +
                "باید هر سه با هم روشن یا هر سه خاموش باشند و ساعت آلارم " +
                "با ساعت چک شب یکی باشد. تیک «چک شب طبق برنامه پزشک» را " +
                "خاموش و روشن کن تا هر سه یکی بشن، بعد ذخیره کن.")
    }

    range("alarmRepeatMinutes", "تکرار آلارم عقب‌افتاده (دقیقه)",
        s.alarms.repeatMinutes.toDouble(), 1.0, 120.0, integer = true)
    time("alarm-fasting", "ساعت آلارم قند ناشتا", s.alarms.fasting.time)
    time("alarm-beforeLunch", "ساعت آلارم قند قبل ناهار",
        s.alarms.beforeLunch.time)
    time("alarm-beforeSnack", "ساعت آلارم قند قبل میان‌وعده",
        s.alarms.beforeSnack.time)
    time("alarm-beforeDinner", "ساعت آلارم قند قبل شام",
        s.alarms.beforeDinner.time)
    time("alarm-bedtime", "ساعت آلارم قند قبل خواب", s.alarms.bedtime.time)
    time("alarm-night", "ساعت آلارم قند ۳ بامداد", s.alarms.night.time)

    val sup = s.supplies
    range("suppliesRapidPens", "قلم انسولین سریع (عدد)", sup.rapidPens,
        0.0, 100.0, integer = true)
    range("suppliesBasalPens", "قلم انسولین پایه (عدد)", sup.basalPens,
        0.0, 100.0, integer = true)
    range("suppliesStrips", "نوار قند (عدد)", sup.strips, 0.0, 10000.0,
        integer = true)
    range("suppliesNeedles", "سوزن قلم (عدد)", sup.needles, 0.0, 10000.0,
        integer = true)
    range("suppliesLowStrips", "هشدار کم‌شدن نوار (زیر این عدد)",
        sup.lowStrips, 0.0, 1000.0, integer = true)
    range("suppliesLowNeedles", "هشدار کم‌شدن سوزن (زیر این عدد)",
        sup.lowNeedles, 0.0, 1000.0, integer = true)
    isoDate("suppliesPenOpenedDate", "تاریخ بازکردن قلم",
        s.suppliesPenOpenedDate, notFuture = true)
    isoDate("suppliesPenExpiryDate", "انقضای قلم", s.suppliesPenExpiryDate)
    isoDate("suppliesStripExpiryDate", "انقضای نوار",
        s.suppliesStripExpiryDate)

    if (d.exactThresholdUp && !d.exactThresholdDoctorConfirmed) {
        err("exactThresholdBehavior", "اصلاحی در قند دقیقاً روی مرز",
            "اصلاحی در قند دقیقاً روی مرز فقط با تأیید پزشک ذخیره " +
                "می‌شود؛ دستور فعلی اصلاحی را فقط بالای مرز می‌دهد.")
    }
    if (s.learning.applyToDose && !s.learning.enabled) {
        err("learningApplyToDose", "اعمال یادگیری روی دوز",
            "یادگیری خاموش است ولی «اعمال روی دوز» روشن مانده؛ اول " +
                "یادگیری رو روشن کن یا اعمال روی دوز رو خاموش کن.")
    }
    if (s.learning.applyToDose && !s.learning.doctorConfirmed) {
        err("learningApplyToDose", "اعمال یادگیری روی دوز",
            "اعمال یادگیری روی دوز فقط با تأیید پزشک ذخیره می‌شود؛ تا " +
                "اون وقت یادگیری فقط پیشنهاد نشون می‌ده و دوز رو عوض نمی‌کنه.")
    }
    return errors
}
