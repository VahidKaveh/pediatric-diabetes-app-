package ir.ckar.diabetesapp.domain

/*
 * Illness-day food warning (بیمار / تب / سرماخوردگی).
 *
 * This is a WARNING with a simpler alternative, never a ban and
 * never a dose change: the caregiver can still continue with the
 * chosen food. No food is labelled «ممنوع» here — sick-day
 * guidance does not forbid these foods; it prefers easily
 * digestible carbohydrate and fluids, and it explicitly keeps
 * sugar-containing food/fluid available when appetite is poor,
 * the child cannot eat, or glucose is low (starvation-ketosis /
 * hypo prevention). Every message therefore carries that
 * exception, so the warning can never talk a caregiver out of
 * needed carbohydrate.
 *
 * Sources (see docs/ILLNESS-FOOD-fa.md):
 * - ISPAD Clinical Practice Consensus Guidelines 2022, Ch. 13
 *   «Sick day management in children and adolescents with
 *   diabetes»: easily digestible food / sugar-containing fluids
 *   when appetite is decreased; carbohydrate fluids below
 *   250 mg/dL, carbohydrate-free above; carbonation can add
 *   indigestion/bloating.
 * - ISPAD 2022, Ch. 10 «Nutritional management»: high-fat meals
 *   delay gastric emptying and can raise glucose late and for
 *   longer; limit sugary drinks / fried fatty food in general.
 * - NHS paediatric diabetes sick-day leaflets (Worcestershire
 *   Acute Hospitals, 2024; Sandwell & West Birmingham handbook):
 *   keep carbohydrate intake up, sugary fluids when low/normal
 *   or unable to eat, sugar-free fluids when high.
 */

enum class IllnessFoodKind(val reasonFa: String) {
    FATTY_HEAVY(
        "چرب و سنگین است؛ هضمش دیرتر است و قند ممکن است دیرتر و " +
            "طولانی‌تر بالا بماند",
    ),
    FRIED("سرخ‌کرده است و هضمش سنگین‌تر می‌شود"),
    SWEET("شیرین است و قند را سریع بالا می‌برد"),
    SUGARY_DRINK("نوشیدنی شیرین است و قند را سریع بالا می‌برد"),
}

data class IllnessFoodWarning(
    val foodId: String,
    val nameFa: String,
    val kinds: Set<IllnessFoodKind>,
    val alternativeFa: String,
    val messageFa: String,
)

/** Fat load (grams) in the SELECTED amount that counts as a
 *  heavy, slow-digesting portion on its own. */
const val ILLNESS_HEAVY_FAT_G = 15.0

/* Bank ids whose preparation is frying, whatever the portion. */
private val FRIED_IDS = setOf(
    "french-fries", "fried-chicken", "nugget", "sambuseh",
    "falafel", "falafel-sandwich", "chips", "potato-sticks",
    "corn-chips", "pofak", "kuku-sibzamini", "kotlet", "tahdig",
    "zoolbia", "bamieh-sweet", "banana-chips",
)

/* Sweetened drinks (juice included: its sugar acts fast).
 * Diet/unsweetened drinks are deliberately absent. */
private val SUGARY_DRINK_IDS = setOf(
    "soda", "delester", "orange-juice", "apple-juice",
    "grape-juice", "carrot-juice", "pomegranate-juice",
    "khakshir", "sekanjabin", "sweet-tea", "lemonade",
    "energy-drink", "sports-drink", "iced-tea", "milkshake",
    "fruit-smoothie", "banana-milk", "chocolate-milk",
    "nescafe-3in1",
)
private val CARBONATED_IDS = setOf("soda", "delester", "energy-drink")

/* Clearly sweet foods outside the sweets category. Plain
 * crackers/biscuits/popcorn are NOT here: ISPAD lists crackers
 * among easily digestible sick-day foods. Fresh fruit is not
 * here either — it is one of the simple alternatives. */
private val SWEET_IDS = setOf(
    "honey", "jam", "sugar", "shireh", "chocolate-spread",
    "halva-ardeh", "fruit-yogurt", "shirmal", "dried-cherry",
    "lavashak", "tamarind", "fruit-compote", "sweet-applesauce",
    "jelly", "pudding", "ice-pop", "cream-biscuit", "wafer",
    "small-cake", "yazdi-cake", "koloocheh",
    "cookie", "brownie", "muffin", "donut", "croissant",
    "danish-pastry", "cream-puff", "cream-roll", "granola-bar",
)
/* Crackers and rice porridge are easily digestible sick-day
 * carbohydrate (ISPAD), not «sweets» to warn about. */
private val NOT_SWEET_IDS = setOf(
    "chips", "pofak", "popcorn", "petit-beurre", "saghe-talaei",
    "shir-berenj", "fereni",
)

/* Name keywords so a caregiver-added custom food («کیک خانگی»,
 * «نوشابه») is caught too. Negated phrases are stripped first,
 * so «میگو بدون پوشش سوخاری» and «نوشابه رژیمی» stay clean. */
private val FRIED_WORDS = listOf(
    "سرخ‌کرده", "سرخ کرده", "سوخاری", "چیپس", "پفک", "سمبوسه",
    "فلافل", "ناگت",
)
private val DRINK_WORDS = listOf(
    "نوشابه", "شربت", "چای شیرین", "آب‌میوه", "آبمیوه", "دلستر",
    "ماءالشعیر", "لیموناد", "میلک‌شیک", "اسموتی", "شیرموز",
    "شیر کاکائو", "انرژی‌زا",
)
private val SWEET_WORDS = listOf(
    "شیرینی", "کیک", "شکلات", "آبنبات", "بستنی", "حلوا",
    "زولبیا", "گز", "سوهان", "باقلوا", "دونات", "کروسان",
    "نان خامه‌ای", "رولت", "کلوچه", "کوکی", "براونی", "مافین",
    "عسل", "مربا", "شیره", "نبات", "پشمک", "فالوده", "شله‌زرد",
)
private val HEAVY_WORDS = listOf(
    "پیتزا", "همبرگر", "هات‌داگ", "الویه", "فسنجان",
    "حلیم بادمجان", "کله‌پاچه", "کالباس", "سوسیس", "مایونز",
    "خامه", "سرشیر", "کره", "پرچرب", "چرب",
)

private fun illnessKinds(food: FoodItem, factor: Double): Set<IllnessFoodKind> {
    val kinds = linkedSetOf<IllnessFoodKind>()
    val rawName = food.nameFa
    val sugarFree = listOf(
        "بدون شکر", "بدون قند", "رژیمی", "زیرو",
    ).any { it in rawName }
    val name = rawName
        .replace("بدون پوشش سوخاری", " ")
        .replace("بدون پوشش", " ")
        /* Substring traps: burger BUN, rusk, pancake, rice cake,
         * dried-fruit chips and compote syrup are not the
         * fried/sweet foods their substrings suggest. */
        .replace("همبرگری", " ").replace("نان سوخاری", " ")
        .replace("خشک / سوخاری", " ").replace("پنکیک", " ")
        .replace("رایس‌کیک", " ").replace("چیپس میوه", " ")
        .replace("با شربت", " ")
        .replace("بدون شکر افزوده", " ")
        .replace("بدون شکر", " ").replace("بدون قند", " ")
        .replace("کم‌چرب", " ")
    if (food.id in FRIED_IDS || FRIED_WORDS.any { it in name }) {
        kinds += IllnessFoodKind.FRIED
    }
    if (!sugarFree &&
        (food.id in SUGARY_DRINK_IDS || DRINK_WORDS.any { it in name })
    ) {
        kinds += IllnessFoodKind.SUGARY_DRINK
    }
    if (!sugarFree && food.id !in NOT_SWEET_IDS &&
        (food.id in SWEET_IDS ||
            food.categoryFa == "شیرینی و تنقلات" ||
            SWEET_WORDS.any { it in name })
    ) {
        kinds += IllnessFoodKind.SWEET
    }
    val fatG = (food.fatTypicalG ?: 0.0) * factor
    val heavyDish = food.categoryFa == "فست‌فود" ||
        HEAVY_WORDS.any { it in name } ||
        fatG >= ILLNESS_HEAVY_FAT_G ||
        (food.lateEffectLevel == FatProteinLevel.HIGH && fatG >= 12.0 &&
            food.categoryFa in setOf("برنج و خورش‌ها", "فست‌فود"))
    if (heavyDish) kinds += IllnessFoodKind.FATTY_HEAVY
    return kinds
}

private fun alternativeFa(kinds: Set<IllnessFoodKind>): String = when {
    IllnessFoodKind.SUGARY_DRINK in kinds ->
        "آب، دوغ ساده یا چای تلخ؛ برای کربوهیدرات: میوه تازه یا نان ساده"
    IllnessFoodKind.FRIED in kinds || IllnessFoodKind.FATTY_HEAVY in kinds ->
        "سوپ یا آش سبک، برنج کته، سیب‌زمینی آب‌پز یا مرغ پخته بدون پوست"
    else -> "میوه تازه، ماست ساده یا نان ساده"
}

/**
 * Warning for one selected food, or null when illness is off,
 * nothing is selected, or the food is a simple sick-day choice.
 * The text always says «ممنوع نیست», offers a simple
 * alternative, and keeps needed carbohydrate available.
 */
fun illnessFoodWarning(
    food: FoodItem, factor: Double, illness: Boolean,
): IllnessFoodWarning? {
    if (!illness || !factor.isFinite() || factor <= 0) return null
    val kinds = illnessKinds(food, factor)
    if (kinds.isEmpty()) return null
    val alternative = alternativeFa(kinds)
    val reasons = kinds.joinToString("؛ ") { it.reasonFa }
    val carbonated = if (food.id in CARBONATED_IDS ||
        "نوشابه" in food.nameFa || "دلستر" in food.nameFa
    ) " گازش هم ممکن است نفخ و سوءهاضمه بدهد." else ""
    val sweet = IllnessFoodKind.SWEET in kinds ||
        IllnessFoodKind.SUGARY_DRINK in kinds
    val exception = if (sweet) {
        "اما اگر اشتها ندارد، نمی‌تواند غذا بخورد یا قندش پایین " +
            "است، خوراکی یا نوشیدنی شیرین ممکن است لازم باشد؛ " +
            "حذفش نکن و طبق دستور پزشک عمل کن."
    } else {
        "اگر اشتها ندارد یا نمی‌تواند بخورد، کربوهیدرات ساده را " +
            "حذف نکن؛ طبق دستور پزشک عمل کن و قند را نزدیک‌تر چک کن."
    }
    val message = "در بیماری، «${food.nameFa}» ممنوع نیست؛ ولی " +
        "$reasons.$carbonated اگر غذای معمولی می‌خورد، ساده‌تر: " +
        "$alternative. $exception"
    return IllnessFoodWarning(
        foodId = food.id, nameFa = food.nameFa, kinds = kinds,
        alternativeFa = alternative, messageFa = message,
    )
}

/** Warnings for the whole selection, in selection order. */
fun illnessFoodWarnings(
    selected: List<SelectedFood>, illness: Boolean,
): List<IllnessFoodWarning> = selected.mapNotNull {
    illnessFoodWarning(it.food, it.factor, illness)
}
