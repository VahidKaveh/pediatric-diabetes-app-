package ir.ckar.diabetesapp.domain

import kotlin.math.max
import kotlin.math.roundToInt

/* Smart ketone guidance (port of 1.8.21 ketone-guidance.ts).
 *
 * One high reading is NOT a ketone alarm. Test ketones now when the
 * recheck is still >=threshold (two consecutive / >=2 h persistence),
 * glucose is not falling, >300 at 3 h despite correction, illness /
 * symptoms at any glucose, or missed/uncertain insulin. A single
 * >=threshold in a well child with correction given = calm watch +
 * recheck glucose in 2 hours, no ketone alarm. The doctor's plan
 * always overrides. No ketone insulin dose is ever prescribed here. */

enum class KetoneSymptom(val wire: String, val fa: String) {
    FEVER("fever", "تب دارد"),
    NAUSEA_VOMITING("nausea_vomiting", "تهوع / استفراغ"),
    ABDOMINAL_PAIN("abdominal_pain", "دل‌درد"),
    FAST_BREATHING("fast_breathing", "نفسش تند است"),
    FRUITY_BREATH("fruity_breath", "بوی میوه‌ای دهان"),
    DROWSINESS("drowsiness", "خواب‌آلود است یا بی‌حال"),
    POOR_INTAKE("poor_intake", "کم می‌خورد یا نمی‌نوشد"),
    DEHYDRATION("dehydration", "کم‌آب شده"),
    MISSED_INSULIN("missed_insulin", "معلوم نیست انسولین زده شده یا نه");

    val isDanger: Boolean
        get() = this in DANGER

    companion object {
        val DANGER = setOf(
            NAUSEA_VOMITING, ABDOMINAL_PAIN, FAST_BREATHING,
            FRUITY_BREATH, DROWSINESS,
        )

        fun fromWire(wire: String?): KetoneSymptom? =
            entries.firstOrNull { it.wire == wire }
    }
}

data class KetoneReadingLite(
    val glucose: Double,
    val atMs: Long,
    val ketoneResult: String? = null,
)

data class KetoneDecisionInput(
    val glucose: Double?,
    val nowMs: Long,
    val threshold: Double = DoctorDefaults.KETONE_THRESHOLD,
    val persistenceMinutes: Int = DoctorDefaults.KETONE_PERSISTENCE_MINUTES,
    val testOnFirstHigh: Boolean = false,
    val priorReadings: List<KetoneReadingLite> = emptyList(),
    val correctionGiven: Boolean = false,
    val sick: Boolean = false,
    val symptoms: List<KetoneSymptom> = emptyList(),
    val doctorPlanFa: String = "",
    val ageYears: Double? = null,
)

enum class KetoneLevel { NONE, WATCH, CLOSED, TEST_NOW, URGENT }

data class KetoneDecision(
    val level: KetoneLevel,
    val messageFa: String,
    val reason: String,
    val recheckGlucoseMinutes: Int?,
    /* One short line for the caregiver; detail in messageFa. */
    val shortFa: String = "",
) {
    val needsStrip: Boolean
        get() = level == KetoneLevel.TEST_NOW || level == KetoneLevel.URGENT
}

/** «نوار ندارم» must never be a dead end: a practical next step. */
const val KETONE_NO_STRIP_SHORT_FA =
    "امروز از داروخانه نوار کتون بگیر. تا آن وقت قند و حالش را چک کن."

const val KETONE_NO_STRIP_DETAIL_FA =
    "امروز نوار کتون از داروخانه بگیر و همان موقع تست کن. " +
        "تا رسیدن نوار، آب جرعه‌جرعه بده و قند را چک کن. " +
        "اگر تهوع، دل‌درد، نفس تند یا خواب‌آلودگی داشت، منتظر نمان و با پزشک یا اورژانس تماس بگیر."

fun decideKetone(input: KetoneDecisionInput): KetoneDecision {
    /* Corrupt settings fall back to the encoded standard. */
    val threshold = if (input.threshold.isFinite() && input.threshold > 0) {
        input.threshold
    } else DoctorDefaults.KETONE_THRESHOLD
    val persistence = if (input.persistenceMinutes > 0) {
        input.persistenceMinutes
    } else DoctorDefaults.KETONE_PERSISTENCE_MINUTES
    val symptoms = input.symptoms
    val danger = symptoms.filter { it.isDanger }
    val plan = input.doctorPlanFa.trim()
    val planSuffix = if (plan.isNotEmpty()) " برنامه پزشک: $plan" else ""

    if (danger.isNotEmpty()) {
        return KetoneDecision(
            KetoneLevel.URGENT,
            "این علامت‌ها مهم‌اند. همین حالا کتون را تست کن و منتظر نمان؛ " +
                "با پزشک یا اورژانس تماس بگیر.$planSuffix",
            "danger_symptoms", null,
            shortFa = "همین حالا با پزشک یا اورژانس تماس بگیر؛ کتون هم تست شود. نوار داری؟",
        )
    }
    if (KetoneSymptom.MISSED_INSULIN in symptoms) {
        return KetoneDecision(
            KetoneLevel.TEST_NOW,
            "ممکن است انسولین نرسیده باشد. همین حالا کتون را تست کن و " +
                "نتیجه‌اش را اینجا بزن.$planSuffix",
            "missed_insulin", null,
            shortFa = "کتون را تست کن. نوار داری؟",
        )
    }
    /* test49: unresolved ketone outranks illness/no-glucose exits; an unresolved moderate/large ketone result stays
       actionable even when glucose fell below the threshold; only
       a later negative/trace result closes it. */
    val latestKetone = input.priorReadings
        .filter {
            it.ketoneResult != null && it.atMs < input.nowMs &&
                input.nowMs - it.atMs <= 12 * 3600000L
        }
        .maxByOrNull { it.atMs }
    if (latestKetone != null &&
        latestKetone.ketoneResult in listOf("moderate", "large")
    ) {
        val large = latestKetone.ketoneResult == "large"
        return KetoneDecision(
            if (large) KetoneLevel.URGENT else KetoneLevel.TEST_NOW,
            if (large) {
                "کتون زیاد هنوز حل نشده است؛ حتی با پایین‌آمدن قند " +
                    "منتظر نمان و همین حالا با پزشک یا اورژانس تماس " +
                    "بگیر و کتون را دوباره تست کن.$planSuffix"
            } else {
                "کتون متوسط هنوز حل نشده است؛ کتون را دوباره تست کن " +
                    "و با پزشک تماس بگیر، حتی اگر قند پایین آمده باشد.$planSuffix"
            },
            "ketone_unresolved", null,
            shortFa = if (large) {
                "کتون زیاد حل نشده؛ همین حالا با پزشک یا اورژانس تماس بگیر."
            } else "کتون متوسط حل نشده؛ دوباره تست کن و با پزشک تماس بگیر.",
        )
    }

    if (input.sick || symptoms.isNotEmpty()) {
        return KetoneDecision(
            KetoneLevel.TEST_NOW,
            "چون بیمار است، کتون را تست کن؛ حتی اگر قند بالا نیست. " +
                "نتیجه‌اش را اینجا بزن.$planSuffix",
            "illness", null,
            shortFa = "چون بیمار است کتون را تست کن. نوار داری؟",
        )
    }

    val g = input.glucose
    /* A recent POSITIVE ketone result never resets to calm watch. */
    if (g != null && g.isFinite() && g >= threshold) {
        val recentPositive = input.priorReadings
            .filter {
                it.atMs < input.nowMs &&
                    input.nowMs - it.atMs <= 4 * 3600000 &&
                    it.ketoneResult in listOf("small", "moderate", "large")
            }
            .maxByOrNull { it.atMs }
        if (recentPositive != null) {
            val large = recentPositive.ketoneResult == "large"
            return KetoneDecision(
                if (large) KetoneLevel.URGENT else KetoneLevel.TEST_NOW,
                if (large) {
                    "کتون زیاد بود و قند هنوز بالاست. منتظر نمان؛ همین " +
                        "حالا اورژانس یا پزشک را بگیر.$planSuffix"
                } else {
                    "کتون مثبت بود و قند هنوز بالاست. همین حالا کتون را " +
                        "دوباره تست کن و نتیجه را بزن؛ اگر متوسط یا زیاد " +
                        "شد با پزشک تماس بگیر.$planSuffix"
                },
                "ketone_positive_still_high", null,
                shortFa = if (large) "همین حالا با پزشک یا اورژانس تماس بگیر." else "کتون را دوباره تست کن. نوار داری؟",
            )
        }
    }
    if (g == null || !g.isFinite()) {
        return KetoneDecision(KetoneLevel.NONE, "", "no_glucose", null)
    }

    val prior = input.priorReadings
        .filter { it.glucose.isFinite() && it.atMs < input.nowMs }
        .sortedByDescending { it.atMs }
    /* Episode start: walk back over consecutive highs with no ketone
       result and no below-threshold reading after them. */
    var episodeStart: KetoneReadingLite? = null
    var prevHighAtMs = input.nowMs
    for (r in prior) {
        if (r.ketoneResult != null || r.glucose < threshold) break
        /* test47: highs days apart with no reading between are not
           one continuous episode. */
        if (prevHighAtMs - r.atMs > 4 * 3600000L) break
        episodeStart = r
        prevHighAtMs = r.atMs
    }
    val minsSinceStart = episodeStart?.let {
        (input.nowMs - it.atMs) / 60000.0
    }

    if (g < threshold) {
        if (episodeStart != null && g < episodeStart.glucose) {
            return KetoneDecision(
                KetoneLevel.CLOSED,
                "قند پایین آمده. ادامه بده و طبق برنامه چک کن؛ فعلاً تست " +
                    "کتون لازم نیست.",
                "recheck_fell", null,
            )
        }
        return KetoneDecision(
            KetoneLevel.NONE, "", "below_threshold", null,
        )
    }

    if (input.testOnFirstHigh) {
        return KetoneDecision(
            KetoneLevel.TEST_NOW,
            "طبق دستور پزشک، همین حالا کتون را تست کن و نتیجه‌اش را " +
                "اینجا بزن.$planSuffix",
            "doctor_first_high", null,
            shortFa = "کتون را تست کن. نوار داری؟",
        )
    }
    if (episodeStart != null && minsSinceStart != null) {
        val latestPriorHigh = prior.firstOrNull { it.glucose >= threshold }
        if (latestPriorHigh != null && g >= latestPriorHigh.glucose &&
            minsSinceStart >= persistence
        ) {
            return KetoneDecision(
                KetoneLevel.TEST_NOW,
                if (input.correctionGiven) {
                    "قند با اصلاحی پایین نیامده. همین حالا کتون را تست کن " +
                        "و نتیجه‌اش را اینجا بزن.$planSuffix"
                } else {
                    "قند پایین نیامده. همین حالا کتون را تست کن و " +
                        "نتیجه‌اش را اینجا بزن.$planSuffix"
                },
                "not_falling", null,
            shortFa = "قند پایین نیامده؛ کتون را تست کن. نوار داری؟",
            )
        }
        if (g > 300 && minsSinceStart >= 180) {
            return KetoneDecision(
                KetoneLevel.TEST_NOW,
                "قند هنوز بالای ${faNum(300)} است. همین حالا کتون را تست " +
                    "کن و نتیجه‌اش را اینجا بزن.$planSuffix",
                "over300_3h", null,
            shortFa = "قند هنوز بالاست؛ کتون را تست کن. نوار داری؟",
            )
        }
        if (minsSinceStart >= persistence) {
            return KetoneDecision(
                KetoneLevel.TEST_NOW,
                "قند هنوز بالاست و پایین نیامده. همین حالا کتون را تست " +
                    "کن و نتیجه‌اش را اینجا بزن.$planSuffix",
                "persistent_high", null,
            shortFa = "قند هنوز بالاست؛ کتون را تست کن. نوار داری؟",
            )
        }
        return KetoneDecision(
            KetoneLevel.WATCH,
            if (g < episodeStart.glucose) {
                "قند هنوز بالاست ولی در حال پایین‌آمدن است. آب بخورد و در " +
                    "ساعت یادآوری قند را دوباره بگیر؛ فعلاً هشدار کتون نیست."
            } else {
                "قند هنوز بالاست. آب بخورد و در ساعت یادآوری قند را " +
                    "دوباره بگیر؛ اگر آن وقت هم بالا بود، کتون تست می‌شود."
            },
            "falling_within_window",
            max(15, (persistence - minsSinceStart).roundToInt()),
        )
    }

    /* Single transient high, well child: calm watch, no ketone alarm. */
    val waitFa = if (persistence % 60 == 0) {
        "${faNum(persistence / 60)} ساعت"
    } else "${faNum(persistence)} دقیقه"
    return KetoneDecision(
        KetoneLevel.WATCH,
        /* test29: neutral. Whether a correction is given is decided
           (and worded) by the correction decision, not here — this
           text must never say «give correction» when that decision
           blocked or gave none. */
        if (input.correctionGiven) {
            "قند ${faNum(g)} بالاست. اصلاحی داده شد؛ آب بخورد و $waitFa " +
                "دیگر قند را دوباره بگیر. فعلاً هشدار کتون نیست."
        } else {
            "قند ${faNum(g)} بالاست. آب بخورد و $waitFa دیگر قند را " +
                "دوباره بگیر. فعلاً هشدار کتون نیست."
        },
        "single_high", persistence,
    )
}

/** Age note: no separate ketone threshold in childhood/adolescence. */
fun ketoneAgeNoteFa(ageYears: Double?): String? {
    if (ageYears == null || !ageYears.isFinite()) return null
    if (ageYears < 5) {
        return "برای زیر ۵ سال احتیاط بیشتر است؛ با علامت یا استفراغ " +
            "زودتر با پزشک تماس بگیر."
    }
    if (ageYears < 18) {
        return "برای این سن آستانه جداگانه‌ای برای کتون نیست؛ همان " +
            "قاعده کودک و نوجوان اجرا می‌شود."
    }
    return null
}
