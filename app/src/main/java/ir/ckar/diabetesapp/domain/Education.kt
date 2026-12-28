package ir.ckar.diabetesapp.domain

/** Simple education lessons, ordered by importance for the main
 * caregiver. Short sentences only, one clear action per line,
 * no dose numbers or technical jargon. */
data class EducationLesson(
    val id: String,
    val titleFa: String,
    val bodyFa: String,
    val keyActionFa: String = "",
)

val EDUCATION_LESSONS_FA = listOf(
    EducationLesson(
        "hypo", "افت قند",
        "اگر لرزش، عرق یا بی‌حالی دارد، همین حالا قند را بگیر. " +
            "اگر پایین بود، صفحه «افت قند» را باز کن و قدم‌به‌قدم پیش برو.",
        keyActionFa = "همیشه آب‌میوه کوچک دم دست باشد.",
    ),
    EducationLesson(
        "ketone-sick", "قند بالا، تب و کتون",
        "در تب یا قند بالا، قند را بیشتر چک کن و نوار کتون آماده بگذار. " +
            "اگر تهوع، دل‌درد یا نفس تند دارد، منتظر نمان و با پزشک یا اورژانس تماس بگیر.",
        keyActionFa = "در بیماری، قند را زودتر چک کن.",
    ),
    EducationLesson(
        "wash-hands", "تست قند درست",
        "قبل تست، دست را بشور و کامل خشک کن. " +
            "رطوبت یا شیرینی روی انگشت عدد را اشتباه نشان می‌دهد.",
        keyActionFa = "دست شسته و خشک قبل از هر تست.",
    ),
    EducationLesson(
        "injection", "تزریق درست",
        "برای هر تزریق سر سوزن تازه بگذار. " +
            "هر بار جای تزریق را کمی عوض کن تا پوست سفت نشود.",
        keyActionFa = "هر تزریق: سوزن تازه و جای تازه.",
    ),
    EducationLesson(
        "carb-label", "خواندن برچسب غذا",
        "روی برچسب، «کربوهیدرات کل» را ببین و قند را جدا اضافه نکن. " +
            "اگر مقدارش معلوم نیست، حدس نزن و وزن یا برچسب را پیدا کن.",
        keyActionFa = "فقط «کربوهیدرات کل» روی برچسب مهم است.",
    ),
    EducationLesson(
        "record", "ثبت همان وقت",
        "قند، غذا و انسولین را همان لحظه ثبت کن تا فراموش نشود.",
        keyActionFa = "همان لحظه ثبت کن.",
    ),
    EducationLesson(
        "pen-storage", "نگهداری قلم انسولین",
        "قلم بازشده را در گرمای زیاد یا فریزر نگذار. " +
            "تاریخ شروع را روی قلم بنویس.",
        keyActionFa = "تاریخ باز شدن را روی قلم بنویس.",
    ),
    EducationLesson(
        "fatty-food", "غذای چرب",
        "غذای چرب ممکن است قند را دیرتر بالا ببرد. " +
            "یادآوری چک بعدی را از دست نده.",
        keyActionFa = "بعد از غذای چرب، چک بعدی را بزن.",
    ),
    EducationLesson(
        "activity", "بازی و راه رفتن",
        "بعد غذا کمی راه رفتن کمک می‌کند قند آرام‌تر بماند. " +
            "موقع بازی و ورزش آب‌میوه کوچک همراه داشته باش.",
        keyActionFa = "آب‌میوه را همراهش بگذار.",
    ),
    EducationLesson(
        "night", "قبل خواب و چک شب",
        "قبل خواب کارت «قدم بعدی» را نگاه کن. " +
            "زمان چک شب همان‌جا نوشته شده است.",
        keyActionFa = "قبل خواب، «قدم بعدی» را ببین.",
    ),
)
