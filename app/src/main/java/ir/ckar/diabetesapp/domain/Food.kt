package ir.ckar.diabetesapp.domain

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/* Food bank model + picker/search/suggestion logic (port of 1.8.21
 * food-list.ts, food-search.ts, snack-suggestions.ts).
 * 15 g carbohydrate = 1 food unit. Unknown carbohydrate is never
 * represented here as zero; it travels as hasUnknownCarbs. */

data class FoodMultiplier(
    val factor: Double,
    val labelFa: String,
    val carbsG: Double,
    val carbsMinG: Double,
    val carbsMaxG: Double,
    val foodUnits: Double,
    val foodUnitsMin: Double,
    val foodUnitsMax: Double,
)

data class FoodItem(
    val id: String,
    val nameFa: String,
    val categoryFa: String,
    val referenceLabelFa: String,
    val referenceGrams: Double? = null,
    val referenceMilliliters: Double? = null,
    val carbsTypicalG: Double,
    val carbsMinG: Double,
    val carbsMaxG: Double,
    val carbsApproximate: Boolean = true,
    val foodUnitsTypical: Double,
    val foodUnitsMin: Double,
    val foodUnitsMax: Double,
    val multipliers: List<FoodMultiplier> = emptyList(),
    val confidenceFa: String = "",
    val uncertaintyNoteFa: String = "",
    val familyRule: Boolean = false,
    /* test47: countable carbs when they differ from total carbs
       (sugar alcohols); value and range share one basis. */
    val countableCarbsTypicalG: Double? = null,
    val fatTypicalG: Double? = null,
    val fatMinG: Double? = null,
    val fatMaxG: Double? = null,
    val proteinTypicalG: Double? = null,
    val proteinMinG: Double? = null,
    val proteinMaxG: Double? = null,
    val lateEffectLevel: FatProteinLevel = FatProteinLevel.UNKNOWN,
    val tipFa: String? = null,
    val tipFatReduction: Double = 0.0,
    val tipProteinReduction: Double = 0.0,
    val fatProteinNoteFa: String = "",
    /* Custom foods may carry an explicit household amount. */
    val amountPerRef: Double? = null,
    val amountUnitFa: String? = null,
    /* Manager/backstage layer only; never shown in the caregiver picker.
     * doctor_rule | package_label | iranian_academic | usda |
     * family_recipe | low_confidence_fallback */
    val sourceLayer: String = "usda",
    val sourceNoteFa: String = "",
) {
    fun fatProteinInput(factor: Double, tipDone: Boolean = false) =
        FatProteinItemInput(
            name = nameFa,
            fatPerReferenceG = fatTypicalG,
            proteinPerReferenceG = proteinTypicalG,
            factor = factor, tipFa = tipFa, tipDone = tipDone,
            tipFatReduction = tipFatReduction,
            tipProteinReduction = tipProteinReduction,
        )
}

/* ---------- paging ----------
 * The picker never shows the whole bank at once: one page of
 * [FOOD_PAGE_SIZE] foods, «نمایش بیشتر» adds one more page, until
 * the end. Selected foods are pinned to the top INSIDE the page
 * budget, so a chosen food is never buried and the visible count
 * still grows by exactly one page per tap. The only exception is
 * selecting more foods than one page holds: every selected food
 * stays visible (its +/- must remain reachable). */

const val FOOD_PAGE_SIZE = 6


/** Customary household unit of a food (spoon, glass, piece, palm…)
 *  derived from its reference label, with the natural +/- step in
 *  reference portions. Weight entry stays optional below it. */
data class CustomaryUnit(val labelFa: String, val step: Double)

fun customaryUnitOf(food: FoodItem): CustomaryUnit {
    val label = food.referenceLabelFa
    val amount = food.amountPerRef
    val unit = food.amountUnitFa
    if (amount != null && amount > 0 && !unit.isNullOrBlank()) {
        return CustomaryUnit(unit, 1.0 / amount)
    }
    /* test47: derive from the structured reference amount —
       «۶ عدد متوسط» steps by one piece (1/6), never «۱ عدد» = the
       whole reference. */
    val info = foodAmountInfo(food)
    val infoAmount = info.amountPerRef
    if (infoAmount != null && infoAmount > 0 &&
        info.amountUnitFa in setOf(
            "قاشق", "لیوان", "عدد", "برش", "حبه", "مشت", "کاسه",
            "پیمانه", "کف دست")
    ) {
        return CustomaryUnit(info.amountUnitFa, 1.0 / infoAmount)
    }
    return when {
        "قاشق" in label -> CustomaryUnit("قاشق", 0.2)
        "لیوان" in label -> CustomaryUnit("لیوان", 0.5)
        "کف دست" in label -> CustomaryUnit("کف دست", 0.5)
        "عدد" in label -> CustomaryUnit("عدد", 1.0)
        "برش" in label -> CustomaryUnit("برش", 1.0)
        "حبه" in label -> CustomaryUnit("حبه", 1.0)
        "مشت" in label -> CustomaryUnit("مشت", 0.5)
        "کاسه" in label -> CustomaryUnit("کاسه", 0.5)
        "پیمانه" in label -> CustomaryUnit("پیمانه", 0.5)
        else -> CustomaryUnit("سهم معمول", 0.5)
    }
}

/** Quantity in customary units for display (e.g. 10 spoons). */
fun customaryAmountOf(food: FoodItem, quantity: Double): Double {
    val amount = food.amountPerRef
    if (amount != null && amount > 0) return quantity * amount
    val info = foodAmountInfo(food)
    val infoAmount = info.amountPerRef
    if (infoAmount != null && infoAmount > 0 &&
        info.amountUnitFa in setOf(
            "قاشق", "لیوان", "عدد", "برش", "حبه", "مشت", "کاسه",
            "پیمانه", "کف دست")
    ) return quantity * infoAmount
    return quantity / customaryUnitOf(food).step *
        when (customaryUnitOf(food).labelFa) {
            "قاشق" -> 1.0
            else -> customaryUnitOf(food).step
        }
}

fun nextShowCount(current: Int, total: Int): Int {
    val cur = if (current > 0) current else FOOD_PAGE_SIZE
    val tot = if (total > 0) total else 0
    return min(tot, max(FOOD_PAGE_SIZE, cur) + FOOD_PAGE_SIZE)
}

data class FoodPage(
    val visible: List<FoodItem>,
    val totalCount: Int,
    val hasMore: Boolean,
    val remainingCount: Int,
)

fun paginateFoods(
    foods: List<FoodItem>, showCount: Int, selectedIds: Set<String>,
): FoodPage {
    val budget = max(FOOD_PAGE_SIZE, showCount)
    /* Scroll stability (test33): selecting a food must never move a
     * food that is already on screen. The old code pulled every
     * selected food to the top, so tapping + made the page appear
     * to jump up. Keep the first page in its original order and
     * append only selected foods that fall beyond it, in original
     * order, below everything already visible. */
    val head = foods.take(budget)
    val headIds = head.mapTo(HashSet()) { it.id }
    val extraSelected = foods.drop(budget)
        .filter { it.id in selectedIds && it.id !in headIds }
    val visible = head + extraSelected
    return FoodPage(
        visible = visible,
        totalCount = foods.size,
        hasMore = visible.size < foods.size,
        remainingCount = foods.size - visible.size,
    )
}

/* ---------- household amount ---------- */

data class FoodAmountInfo(
    val amountPerRef: Double?,
    val amountUnitFa: String,
    val stepFactor: Double,
    val stepLabelFa: String,
)

private fun parseFaNumber(text: String): Double? {
    val normalized = text.map { c ->
        val i = FA_DIGITS.indexOf(c)
        if (i >= 0) '0' + i else c
    }.joinToString("").replace('٫', '.')
    val value = normalized.toDoubleOrNull() ?: return null
    return if (value.isFinite() && value > 0) value else null
}

private fun faAmount(n: Double): String {
    val rounded = when {
        n >= 20 -> round(n)
        n >= 2 -> round(n * 10) / 10
        else -> round(n * 100) / 100
    }
    val s = if (rounded == rounded.toLong().toDouble()) {
        rounded.toLong().toString()
    } else rounded.toString()
    return faDigits(s).replace('.', '٫')
}

private val FRACTIONS = mapOf(
    "یک" to 1.0, "دو" to 2.0, "نیم" to 0.5, "نصف" to 0.5, "ربع" to 0.25,
    "یک‌سوم" to 1.0 / 3, "یک سوم" to 1.0 / 3,
    "دوسوم" to 2.0 / 3, "دو سوم" to 2.0 / 3,
    "یک‌چهارم" to 0.25, "یک چهارم" to 0.25,
    "سه‌چهارم" to 0.75, "سه چهارم" to 0.75,
    "یک‌ونیم" to 1.5, "یک و نیم" to 1.5,
    "دوونیم" to 2.5, "دو و نیم" to 2.5,
)

/** One primary household unit per food: spoon/glass/piece when the
 *  reference says so, otherwise grams or milliliters. The step is at
 *  most half the reference and at most 0.5 food unit. */
fun foodAmountInfo(food: FoodItem): FoodAmountInfo {
    /* A parenthetical alternative is not the reference amount. */
    val label = food.referenceLabelFa.replace(Regex("\\([^)]*\\)"), " ")
    val fracAlt = FRACTIONS.keys.sortedByDescending { it.length }
        .joinToString("|") { Regex.escape(it).replace("‌", "[‌ ]") }
    val compound = Regex(
        "(?:^|\\s)([0-9۰-۹]+)\\s*و\\s*($fracAlt)\\s*(قاشق|لیوان|عدد)",
    ).find(label)
    val rangeMatch = Regex(
        "(?:^|\\s)([0-9۰-۹]+(?:[٫.][0-9۰-۹]+)?)\\s*تا\\s*" +
            "([0-9۰-۹]+(?:[٫.][0-9۰-۹]+)?)\\s*(قاشق|لیوان|عدد)",
    ).find(label)
    val numMatch = Regex(
        "(?:^|\\s)([0-9۰-۹]+(?:[٫.][0-9۰-۹]+)?)\\s*(قاشق|لیوان|عدد)",
    ).find(label)
    val wordMatch = Regex(
        "(?:^|\\s)($fracAlt)\\s*(قاشق|لیوان|عدد)",
    ).find(label)
    fun fracValue(s: String?): Double? =
        s?.let { FRACTIONS[it.replace(' ', '‌')] }
    val householdPerRef: Double? = when {
        compound != null ->
            (parseFaNumber(compound.groupValues[1]) ?: 0.0) +
                (fracValue(compound.groupValues[2]) ?: 0.0)
        rangeMatch != null ->
            ((parseFaNumber(rangeMatch.groupValues[1]) ?: 0.0) +
                (parseFaNumber(rangeMatch.groupValues[2]) ?: 0.0)) / 2
        numMatch != null -> parseFaNumber(numMatch.groupValues[1])
        wordMatch != null -> fracValue(wordMatch.groupValues[1])
        else -> null
    }
    val householdUnit = compound?.groupValues?.get(3)
        ?: rangeMatch?.groupValues?.get(3)
        ?: numMatch?.groupValues?.get(2)
        ?: wordMatch?.groupValues?.get(2)
    fun positive(v: Double?): Double? =
        if (v != null && v.isFinite() && v > 0) v else null
    val grams = positive(food.referenceGrams)
    val milliliters = positive(food.referenceMilliliters)
    val amountPerRef = positive(food.amountPerRef)
        ?: positive(householdPerRef) ?: grams ?: milliliters
    val amountUnitFa = food.amountUnitFa
        ?: (householdUnit ?: if (grams != null) "گرم" else "میلی‌لیتر")
    var stepFactor = when {
        householdPerRef != null -> min(1 / householdPerRef, 0.5)
        grams != null && grams <= 60 -> 15 / grams
        else -> 0.5
    }
    val typical = food.foodUnitsTypical
    if (typical > 0) stepFactor = min(stepFactor, 0.5 / typical)
    stepFactor = max(min(stepFactor, 0.5), 0.01)
    val stepAmount = amountPerRef?.let { it * stepFactor }
    val stepLabelFa = if (stepAmount != null) {
        "${faAmount(stepAmount)} $amountUnitFa"
    } else "نصف مقدار"
    return FoodAmountInfo(amountPerRef, amountUnitFa, stepFactor, stepLabelFa)
}

/* ---------- effective units ---------- */

/** Cumulative free allowance for «zero-unit» foods. */
const val ZERO_FOOD_FREE_CARBS_G = 7.0

/** Effective food units for one food at a factor. Family-rounded
 *  references (milk/yogurt/doogh): rounding applies to the first
 *  reference only, excess scales by real carbs. Zero-unit foods are
 *  0 per item; cumulative excess is added by the selection total. */
fun effectiveFoodUnits(food: FoodItem, factor: Double): Double {
    val typical = food.foodUnitsTypical
    if (!factor.isFinite() || factor <= 0 ||
        !typical.isFinite() || typical <= 0
    ) return 0.0
    val carbs = food.countableCarbsTypicalG ?: food.carbsTypicalG
    val carbUnits = (if (carbs.isFinite() && carbs > 0) carbs else 0.0) / 15
    /* test47: ordinary foods scale from exact countable carbs with
       NO intermediate rounding (peanuts 45.3 g = 7.55/15, not
       0.33 x 1.51). Documented family exceptions keep the typical
       value for the first reference; excess scales by real carbs. */
    if (!food.familyRule) return carbUnits * factor
    if (typical > carbUnits + 0.05 && factor > 1) {
        return typical + (factor - 1) * carbUnits
    }
    return typical * factor
}

data class SelectedFood(val food: FoodItem, val factor: Double)

data class SelectedUnits(
    val units: Double,
    val zeroCarbsG: Double,
    val zeroExcessUnits: Double,
    /* Real carbohydrate grams of the whole selection. */
    val carbsG: Double,
)

/* test67: unusual-amount recheck for EVERY food/snack, not one
 * item. These are input-error warnings (acknowledge to continue),
 * never a food restriction and never a doctor dose rule: a single
 * item beyond 6 reference portions, 1 kg, 1.5 L or 150 g carb, or
 * a whole selection beyond 2 kg / 3 L, is far outside a child's
 * ordinary meal and usually a typing slip (12 glasses of milk). */
const val UNUSUAL_ITEM_FACTOR = 6.0
const val UNUSUAL_ITEM_GRAMS = 1000.0
const val UNUSUAL_ITEM_MILLILITERS = 1500.0
const val UNUSUAL_ITEM_CARBS_G = 150.0
const val UNUSUAL_TOTAL_GRAMS = 2000.0
const val UNUSUAL_TOTAL_MILLILITERS = 3000.0

fun unusualFoodAmountsFa(
    items: List<SelectedFood>, mother: Boolean = false,
): List<String> {
    val out = mutableListOf<String>()
    var totalGrams = 0.0
    var totalMl = 0.0
    for (it in items) {
        if (!it.factor.isFinite() || it.factor <= 0) continue
        val grams = (it.food.referenceGrams ?: 0.0) * it.factor
        val ml = (it.food.referenceMilliliters ?: 0.0) * it.factor
        val carbs = (it.food.carbsTypicalG.takeIf { c ->
            c.isFinite() && c > 0
        } ?: 0.0) * it.factor
        totalGrams += grams
        totalMl += ml
        if (it.factor > UNUSUAL_ITEM_FACTOR ||
            grams > UNUSUAL_ITEM_GRAMS ||
            ml > UNUSUAL_ITEM_MILLILITERS ||
            carbs > UNUSUAL_ITEM_CARBS_G
        ) {
            out += if (mother) {
                "مقدار «${it.food.nameFa}» خیلی زیاده؛ مطمئنی درست وارد کردی؟ قبل از تزریق دوباره چک کن."
            } else {
                "مقدار «${it.food.nameFa}» غیرعادی است " +
                    "(${faNum(it.factor, 1)} برابر مقدار مرجع" +
                    (if (grams > 0) "، حدود ${faNum(grams)} گرم" else "") +
                    (if (ml > 0) "، حدود ${faNum(ml)} میلی‌لیتر" else "") +
                    ")؛ مطمئنی درست وارد کردی؟ قبل از تزریق مقدارش را دوباره چک کن و تیک بازبینی را بزن."
            }
        }
    }
    if (totalGrams > UNUSUAL_TOTAL_GRAMS ||
        totalMl > UNUSUAL_TOTAL_MILLILITERS
    ) {
        out += if (mother) {
            "جمع خوراکی‌ها خیلی زیاده؛ مطمئنی درست وارد کردی؟ قبل از تزریق دوباره چک کن."
        } else {
            "جمع مقدار خوراکی‌ها غیرعادی است؛ مطمئنی درست وارد کردی؟ " +
                "قبل از تزریق همه مقدارها را دوباره چک کن و تیک بازبینی را بزن."
        }
    }
    return out
}

/** Total effective units incl. the zero-food cumulative guard. */
fun selectedEffectiveFoodUnits(items: List<SelectedFood>): SelectedUnits {
    var units = 0.0
    var zeroCarbsG = 0.0
    var carbsG = 0.0
    for (it in items) {
        if (!it.factor.isFinite() || it.factor <= 0) continue
        val carbs = it.food.carbsTypicalG
        val realCarbs = (if (carbs.isFinite() && carbs > 0) carbs else 0.0) *
            it.factor
        carbsG += realCarbs
        if (it.food.foodUnitsTypical <= 0) {
            zeroCarbsG += realCarbs
        } else {
            units += effectiveFoodUnits(it.food, it.factor)
        }
    }
    val zeroExcessUnits = max(0.0, zeroCarbsG - ZERO_FOOD_FREE_CARBS_G) / 15
    return SelectedUnits(
        units + zeroExcessUnits, zeroCarbsG, zeroExcessUnits, carbsG,
    )
}

/* ---------- Persian search ---------- */

fun normalizeFa(s: String): String {
    val base = s
        .replace(Regex("[يىئ]"), "ی").replace('ك', 'ک').replace('ة', 'ه')
        .replace('ؤ', 'و').replace(Regex("[إأآ]"), "ا").replace('ۀ', 'ه')
        .replace(Regex("[ً-ٰٟ]"), "").replace("ـ", "")
        .replace(Regex("[‌‍]"), " ")
        .map { c ->
            val fa = FA_DIGITS.indexOf(c)
            val ar = "٠١٢٣٤٥٦٧٨٩".indexOf(c)
            when {
                fa >= 0 -> '0' + fa
                ar >= 0 -> '0' + ar
                else -> c
            }
        }.joinToString("")
        .replace(Regex("[/()،:؛\\-–—+]"), " ")
        .lowercase().replace(Regex("\\s+"), " ").trim()
    /* Plurals are the same food; «تنها» is a word and stays. */
    return base.split(" ")
        .filter { it != "ها" && it != "های" }
        .map { t ->
            when {
                t.length > 5 && t.endsWith("های") -> t.dropLast(3)
                t.length > 4 && t.endsWith("ها") -> t.dropLast(2)
                else -> t
            }
        }
        .joinToString(" ")
}

val SEARCH_SYNONYMS: Map<String, List<String>> = mapOf(
    "اوریو" to listOf("بیسکویت کرم دار"),
    "کوکا" to listOf("نوشابه"), "کوکاکولا" to listOf("نوشابه"),
    "پپسی" to listOf("نوشابه"),
    "ابمیوه" to listOf("اب پرتقال", "اب سیب", "اب انگور"),
    "اب میوه" to listOf("اب پرتقال", "اب سیب", "اب انگور"),
    "مویز" to listOf("کشمش"), "قیسی" to listOf("برگه زردالو"),
    "پاستیل" to listOf("ابنبات"), "نیمرو" to listOf("تخم مرغ"),
    "سوپ" to listOf("اش"), "نودل" to listOf("ماکارونی"),
    "اسپاگتی" to listOf("ماکارونی"),
    "لاته" to listOf("قهوه"), "هات چاکلت" to listOf("شیر کاکائو"),
    "لبو" to listOf("سیب زمینی اب پز"), "اناناس" to listOf("چیپس میوه خشک"),
    "البالو" to listOf("البالو خشک", "البالو پلو"),
    "تخم مرغ اب پز" to listOf("تخم مرغ"), "کوبیده" to listOf("کباب گوشت"),
    "کباب کوبیده" to listOf("کباب گوشت"),
    "چلوکباب" to listOf("چلو"),
)

private val PREFERRED_FIRST = mapOf(
    "پنیر" to "plain-cheese", "ماست" to "yogurt-small", "چیپس" to "chips",
    "مرغ" to "chicken", "سبزی" to "sabzi-khordan",
    "سالاد" to "shirazi-salad", "کدو" to "zucchini",
    "جو" to "barley-bread", "بادام" to "almond",
    "شیر" to "milk", "نان" to "sangak", "برنج" to "cooked-rice",
    "تخم مرغ" to "egg", "اب" to "water", "چای" to "unsweetened-tea",
    "نوشابه" to "diet-soda", "حلیم" to "halim", "لواش" to "lavash",
)

private val DERIVATIVE_SUFFIXES =
    listOf("ینی", "ه", "مال", "ازی", "ین", "ک", "چه", "ی")

private fun tokenScore(
    words: List<String>, segments: List<String>, token: String,
): Double {
    if (segments.any { it == token }) return 0.0
    val first = words.firstOrNull() ?: ""
    if (first == token) return 1.0
    if (first.startsWith(token)) {
        return if (first.drop(token.length) in DERIVATIVE_SUFFIXES) 4.5
        else 2.0
    }
    var best = Double.POSITIVE_INFINITY
    for (w in words) {
        val inWithout = segments.any {
            it.startsWith("بدون ") && w in it.split(" ")
        }
        val penalty = if (inWithout) 3.0 else 0.0
        when {
            w == token -> best = min(best, 3 + penalty)
            w.startsWith(token) -> best = min(
                best,
                (if (w.drop(token.length) in DERIVATIVE_SUFFIXES) 5.5
                else 4.0) + penalty,
            )
            w.length > 2 && token.startsWith(w) &&
                token.drop(w.length) in DERIVATIVE_SUFFIXES ->
                best = min(best, 4 + penalty)
            token.length > 2 && w.contains(token) ->
                best = min(best, 6 + penalty)
        }
    }
    return best
}

/** Lower is better; +Infinity means "not a match". */
fun foodSearchRank(food: FoodItem, queryNorm: String): Double {
    val nameNorm = normalizeFa(food.nameFa)
    val segments = food.nameFa.split(Regex("[/()]"))
        .map { normalizeFa(it) }.filter { it.isNotEmpty() }
    val words = nameNorm.split(" ").filter { it.isNotEmpty() }
    fun scoreFor(q: String): Double {
        val tokens = q.split(" ").filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return Double.POSITIVE_INFINITY
        var total = 0.0
        for (token in tokens) {
            val sc = tokenScore(words, segments, token)
            if (!sc.isFinite()) {
                if (token in normalizeFa(food.categoryFa).split(" ")) {
                    total += 8
                    continue
                }
                return Double.POSITIVE_INFINITY
            }
            total += sc
        }
        when {
            nameNorm == q -> total -= 10
            segments.any { it == q } -> total -= 9
            nameNorm.startsWith("$q ") -> total -= 5
        }
        return total
    }
    var best = scoreFor(queryNorm)
    /* Glued spelling (عدسپلو) must find the food. */
    val qNoSpace = queryNorm.replace(" ", "")
    if (qNoSpace.length >= 3) {
        val nameNoSpace = nameNorm.replace(" ", "")
        when {
            nameNoSpace == qNoSpace -> best = min(best, -8.0)
            segments.any { it.replace(" ", "") == qNoSpace } ->
                best = min(best, -7.0)
            else -> {
                fun spansSpace(hay: String): Boolean {
                    val flat = hay.replace(" ", "")
                    var at = flat.indexOf(qNoSpace)
                    while (at >= 0) {
                        var flatAt = 0
                        for (word in hay.split(" ")) {
                            if (at < flatAt + word.length &&
                                at + qNoSpace.length > flatAt + word.length
                            ) return true
                            flatAt += word.length
                        }
                        at = flat.indexOf(qNoSpace, at + 1)
                    }
                    return false
                }
                if (nameNoSpace.startsWith(qNoSpace) && spansSpace(nameNorm)) {
                    best = min(best, 0.5)
                } else if (nameNoSpace.contains(qNoSpace) &&
                    (spansSpace(nameNorm) || segments.any { spansSpace(it) })
                ) {
                    best = min(best, 2.5)
                }
            }
        }
    }
    if (PREFERRED_FIRST[queryNorm] == food.id) best = min(best, -11.0)
    (SEARCH_SYNONYMS[queryNorm] ?: emptyList()).forEachIndexed { i, alt ->
        val altNorm = normalizeFa(alt)
        val sc = scoreFor(altNorm)
        val direct = nameNorm == altNorm ||
            nameNorm.startsWith("$altNorm ") ||
            segments.any { it == altNorm || it.startsWith("$altNorm ") }
        if (sc.isFinite() && direct) {
            best = min(best, -4 + i + max(0.0, sc) * 0.01)
        }
    }
    val firstToken = queryNorm.split(" ").firstOrNull() ?: ""
    if (firstToken != queryNorm) {
        for (alt in SEARCH_SYNONYMS[firstToken] ?: emptyList()) {
            best = min(best, scoreFor(normalizeFa(alt)) + 0.5)
        }
    }
    if (!best.isFinite()) {
        /* Modifier-only fallback: شیر کم چرب must find the food. */
        val stripped = " $queryNorm "
            .replace(
                Regex(
                    " (کم چرب|پرچرب|بدون شکر افزوده|بدون شکر|بدون قند|" +
                        "سرخ شده|سرخ کرده|قهوه ای|قرمز|سبز|زرد|سفید|تازه) ",
                ), " ",
            )
            .replace(Regex("\\s+"), " ").trim()
        if (stripped.isNotEmpty() && stripped != queryNorm) {
            val sc = if (PREFERRED_FIRST[stripped] == food.id) -11.0
            else scoreFor(stripped)
            if (sc.isFinite()) best = sc + 7
        }
    }
    return best
}

/* ---------- learning from previous picks ----------
 * How often each food was actually eaten (trusted meal entries
 * that were injected or needed no insulin). Deleted entries and
 * post-meal correction doses never teach the picker. This only
 * reorders comparable matches; it never changes a dose. */

data class FoodUsage(
    val count: Int,
    val lastAtMs: Long,
    val lastFactor: Double = 1.0,
)

fun foodUsageStats(entries: List<LogEntry>): Map<String, FoodUsage> {
    val byId = LinkedHashMap<String, FoodUsage>()
    for (e in entries.sortedByDescending { it.occurredAtMs }) {
        if (e.kind != EntryKind.MEAL) continue
        /* A pending / not-injected meal was not eaten. */
        if (e.status != "injected" && e.status != "no_insulin") continue
        if (!e.trusted || e.deletedAtMs != null) continue
        if (e.isPostMealCorrection) continue
        val seenInMeal = mutableSetOf<String>()
        for (item in e.items) {
            val foodId = item.foodId ?: continue
            if (foodId.isEmpty() || foodId.startsWith("unknown:")) continue
            if (!seenInMeal.add(foodId)) continue
            val cur = byId[foodId]
            byId[foodId] = if (cur != null) {
                cur.copy(count = cur.count + 1)
            } else {
                val factor = if (item.factor.isFinite() &&
                    item.factor > 0
                ) item.factor else 1.0
                FoodUsage(1, e.occurredAtMs, factor)
            }
        }
    }
    return byId
}

/** Bounded so learning reorders comparable matches but can never
 *  push a derivative above the exact food (see tiers below). */
private fun usageBoost(usage: FoodUsage?, nowMs: Long): Double {
    if (usage == null || usage.count <= 0) return 0.0
    var boost = 0.32 * ln(1.0 + usage.count)
    if (nowMs > 0 && usage.lastAtMs > 0) {
        val ageDays = (nowMs - usage.lastAtMs) / 86_400_000.0
        if (ageDays in 0.0..7.0) boost += 0.18
        else if (ageDays in 0.0..30.0) boost += 0.09
    }
    return min(0.9, boost)
}

/* Match classes, best first. Learning only reorders inside one
 * class: شیر always stays above شیر کاکائو, which stays above
 * شیرموز, which stays above شیرینی — but the family's frequent
 * pick rises to the top of its own class. */
private fun searchTier(rank: Double): Int = when {
    rank < -6 -> 0 // exact / preferred / glued-exact (شیر، شیرموز)
    rank < 0 -> 1 // starts with the query as a word (شیر کاکائو)
    rank < 3 -> 2 // glued derivative (شیرموز for شیر)
    else -> 3 // word elsewhere / derivative suffix (شیرینی) / category
}

/** Ranked matches for a raw query, best first: exact match, then
 *  derivatives, frequent previous picks higher inside each class. */
fun searchFoods(
    foods: List<FoodItem>,
    rawQuery: String,
    usage: Map<String, FoodUsage> = emptyMap(),
    nowMs: Long = 0,
): List<FoodItem> {
    val q = normalizeFa(rawQuery)
    if (q.isEmpty()) return emptyList()
    return foods
        .map { it to foodSearchRank(it, q) }
        .filter { it.second.isFinite() }
        .sortedWith(
            compareBy<Pair<FoodItem, Double>> { searchTier(it.second) }
                .thenBy {
                    it.second - usageBoost(usage[it.first.id], nowMs)
                }
                .thenByDescending { usage[it.first.id]?.count ?: 0 }
                .thenByDescending { usage[it.first.id]?.lastAtMs ?: 0L }
                .thenBy { it.first.nameFa.length }
                .thenBy { it.first.nameFa },
        )
        .map { it.first }
}

/** Empty-query browsing (all foods or one category): frequent
 *  previous picks first, then the family's usual seeds, then
 *  bank order. The first page is what she actually eats. */
fun browseFoods(
    foods: List<FoodItem>,
    categoryFa: String?,
    usage: Map<String, FoodUsage> = emptyMap(),
): List<FoodItem> {
    val pool = if (categoryFa == null) foods
    else foods.filter { it.categoryFa == categoryFa }
    val seedRank = FREQUENT_SEED_IDS.withIndex()
        .associate { it.value to it.index }
    return pool.withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<FoodItem>> {
                usage[it.value.id]?.count ?: 0
            }
                .thenByDescending { usage[it.value.id]?.lastAtMs ?: 0L }
                .thenBy { seedRank[it.value.id] ?: Int.MAX_VALUE }
                .thenBy { it.index },
        )
        .map { it.value }
}

/* ---------- frequent foods ---------- */

data class FrequentFood(
    val foodId: String, val factor: Double,
    val count: Int, val lastAtMs: Long,
)

val FREQUENT_SEED_IDS = listOf(
    "barley-bread", "cooked-rice", "estamboli", "chicken", "doogh",
    "cucumber", "mixed-nuts", "egg", "plain-cheese",
)

/* test51 phase-1 smartness: frequent-food chips for one meal.
 * Ranked by time-decayed frequency (half-life ~21 days) from the
 * family's own trusted log, per meal. A chip only FINDS the food
 * on the food screen — it never sets an amount and never touches
 * the dose; the mother still picks the quantity herself. */
data class FrequentFoodChip(
    val foodId: String,
    val score: Double,
    val count: Int,
    val lastAtMs: Long,
)

const val FREQUENT_CHIP_HALF_LIFE_DAYS = 21.0
const val FREQUENT_CHIP_LIMIT = 3

fun frequentFoodChips(
    entries: List<LogEntry>,
    meal: MealKey,
    nowMs: Long,
    limit: Int = FREQUENT_CHIP_LIMIT,
    /* When given, only foods still in the bank are ranked, so
       stale ids can never consume chip slots (review51). */
    validFoodIds: Set<String>? = null,
): List<FrequentFoodChip> {
    if (limit <= 0) return emptyList()
    val scores = LinkedHashMap<String, Double>()
    val counts = LinkedHashMap<String, Int>()
    val lastAt = LinkedHashMap<String, Long>()
    for (e in entries) {
        if (e.kind != EntryKind.MEAL || e.meal != meal) continue
        /* Only food that was actually eaten teaches the chips:
           pending / not-injected / draft / deleted / correction
           rows and future-stamped rows never count. */
        if (e.status != "injected" && e.status != "no_insulin") continue
        if (!e.trusted || e.deletedAtMs != null) continue
        if (e.isPostMealCorrection || e.unconfirmedDraft) continue
        if (e.occurredAtMs > nowMs + 5 * 60000) continue
        val ageDays = maxOf(
            0.0, (nowMs - e.occurredAtMs) / 86400000.0,
        )
        val weight = Math.pow(
            0.5, ageDays / FREQUENT_CHIP_HALF_LIFE_DAYS,
        )
        val seenInMeal = mutableSetOf<String>()
        for (item in e.items) {
            val foodId = item.foodId ?: continue
            if (foodId.isEmpty() || foodId.startsWith("unknown:")) {
                continue
            }
            if (validFoodIds != null && foodId !in validFoodIds) {
                continue
            }
            if (!seenInMeal.add(foodId)) continue
            scores[foodId] = (scores[foodId] ?: 0.0) + weight
            counts[foodId] = (counts[foodId] ?: 0) + 1
            if (e.occurredAtMs > (lastAt[foodId] ?: 0L)) {
                lastAt[foodId] = e.occurredAtMs
            }
        }
    }
    return scores.entries
        .map { (foodId, score) ->
            FrequentFoodChip(
                foodId = foodId, score = score,
                count = counts[foodId] ?: 0,
                lastAtMs = lastAt[foodId] ?: 0L,
            )
        }
        .sortedWith(
            compareByDescending<FrequentFoodChip> { it.score }
                .thenByDescending { it.lastAtMs }
                .thenBy { it.foodId },
        )
        .take(limit)
}

fun frequentFoods(
    entries: List<LogEntry>, limit: Int = FOOD_PAGE_SIZE,
): List<FrequentFood> {
    val ranked = foodUsageStats(entries)
        .map { (id, u) -> FrequentFood(id, u.lastFactor, u.count, u.lastAtMs) }
        .sortedWith(
            compareByDescending<FrequentFood> { it.count }
                .thenByDescending { it.lastAtMs },
        )
    val out = ranked.take(limit).toMutableList()
    for (id in FREQUENT_SEED_IDS) {
        if (out.size >= limit) break
        if (out.none { it.foodId == id }) {
            out += FrequentFood(id, 1.0, 0, 0)
        }
    }
    return out
}

/* ---------- filling-snack suggestions («گرسنه است؟») ---------- */

data class SnackSuggestion(
    val food: FoodItem,
    val units: Double,
    val tagFa: String,
)

data class SnackSuggestions(
    val headlineFa: String,
    val items: List<SnackSuggestion>,
    val hypoFirst: Boolean,
)

private val CURATED_ZERO = listOf(
    "تخم‌مرغ", "پنیر معمولی", "مرغ پخته", "تن ماهی", "گردو و بادام خام",
    "سبزی خوردن", "خیار، گوجه", "زیتون", "ماهی و میگو", "لبنه",
)
private val CURATED_LOW = listOf(
    "ماست یونانی", "ماست چکیده", "کره بادام‌زمینی", "آجیل مخلوط",
    "املت گوجه", "کشک مایع", "بادام درختی", "گردو",
)

/** Curated filling list ordered by glucose/time. Nothing here doses;
 *  the normal snack flow decides insulin after selection. Below the
 *  hypo threshold the list steps aside: treat the low first. */
fun fillingSnackSuggestions(
    foods: List<FoodItem>,
    glucose: Double?,
    hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    nowMinutes: Int,
    bedtimeTime: String = DoctorDefaults.BEDTIME_TIME,
    basisFa: String = "",
    limit: Int = FOOD_PAGE_SIZE,
): SnackSuggestions {
    if (glucose != null && glucose < hypoThreshold) {
        return SnackSuggestions(
            headlineFa = "قند پایینه؛ اول افت را درمان کن، میان‌وعده بعد " +
                "از بالا آمدن قند.",
            items = emptyList(), hypoFirst = true,
        )
    }
    fun pick(names: List<String>, maxUnits: Double): List<SnackSuggestion> {
        val out = mutableListOf<SnackSuggestion>()
        for (name in names) {
            val food = foods.firstOrNull {
                name in it.nameFa && it.foodUnitsTypical <= maxUnits &&
                    out.none { x -> x.food.id == it.id }
            } ?: continue
            val late = (food.fatTypicalG ?: 0.0) >= 12 ||
                food.lateEffectLevel == FatProteinLevel.HIGH
            out += SnackSuggestion(
                food = food, units = food.foodUnitsTypical,
                tagFa = if (food.foodUnitsTypical == 0.0) {
                    if (late) "بدون واحد، ولی دیراثر" else "بدون واحد"
                } else if (late) "کم‌واحد، دیراثر" else "کم‌واحد",
            )
        }
        return out
    }
    val zero = pick(CURATED_ZERO, 0.15)
    val low = pick(CURATED_LOW, 0.5).filter { it.units > 0 }

    val bedtime = timeToMinutes(bedtimeTime) ?: 22 * 60
    val untilBedtime = ((bedtime - nowMinutes) % 1440 + 1440) % 1440
    val nearBedtime = untilBedtime <= 120 || nowMinutes < 5 * 60
    val high = glucose != null && glucose >= 180
    val basis = if (basisFa.isNotEmpty()) " ($basisFa)" else ""

    if (high || nearBedtime) {
        val leanFirst = zero.sortedBy { it.food.fatTypicalG ?: 0.0 }
        return SnackSuggestions(
            headlineFa = (if (high) {
                "قند بالاست؛ این‌ها سیرکننده‌اند و واحد غذا ندارند یا خیلی " +
                    "کم دارند:"
            } else {
                "نزدیک خواب است؛ این‌ها سیرکننده‌اند و واحد غذا ندارند یا " +
                    "خیلی کم دارند:"
            }) + basis,
            items = leanFirst.take(limit), hypoFirst = false,
        )
    }
    return SnackSuggestions(
        headlineFa = (if (glucose == null) {
            "قند تازه نداریم؛ این‌ها سیرکننده‌اند، کم‌واحد و بدون‌واحد با " +
                "برچسبشان:"
        } else {
            "گرسنه است؟ این‌ها سیرکننده‌اند؛ روی یکی بزن:"
        }) + basis,
        items = (low.take(max(0, limit - 2)) + zero).take(limit),
        hypoFirst = false,
    )
}

/* ---------- family recipe layer (layer 5) ----------
 * Total carbohydrate of all weighed ingredients divided by the
 * final cooked weight. Unknown ingredient carbohydrate is never
 * zero: caller must pass null and the result stays unknown. */
fun recipeCarbsPer100g(
    ingredientCarbsG: List<Double?>,
    finalCookedWeightG: Double,
): Double? {
    if (finalCookedWeightG <= 0 || ingredientCarbsG.isEmpty()) return null
    if (ingredientCarbsG.any { it == null || it < 0 }) return null
    val total = ingredientCarbsG.filterNotNull().sum()
    return total / finalCookedWeightG * 100.0
}

fun recipeEatenCarbsG(
    ingredientCarbsG: List<Double?>,
    finalCookedWeightG: Double,
    eatenG: Double,
): Double? {
    val per100 = recipeCarbsPer100g(ingredientCarbsG, finalCookedWeightG)
        ?: return null
    if (eatenG < 0) return null
    return per100 * eatenG / 100.0
}
