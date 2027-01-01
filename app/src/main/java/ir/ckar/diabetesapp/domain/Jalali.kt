package ir.ckar.diabetesapp.domain

/* Jalali calendar (standard arithmetic conversion, same algorithm as
 * the 1.8.21 report engine) plus Tehran-day helpers. Pure Kotlin. */

data class JalaliDate(val year: Int, val month: Int, val day: Int)

val JALALI_MONTHS_FA = listOf(
    "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
    "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
)

private val JALALI_BREAKS = intArrayOf(
    -61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181,
    1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178,
)

private fun div(a: Int, b: Int): Int = a / b // truncates toward zero
private fun mod(a: Int, b: Int): Int = a - div(a, b) * b

private data class JalCal(val leap: Int, val gy: Int, val march: Int)

private fun jalCal(jy: Int): JalCal {
    val bl = JALALI_BREAKS.size
    val gy = jy + 621
    var leapJ = -14
    var jp = JALALI_BREAKS[0]
    var jump = 0
    for (i in 1 until bl) {
        val jm = JALALI_BREAKS[i]
        jump = jm - jp
        if (jy < jm) break
        leapJ += div(jump, 33) * 8 + div(mod(jump, 33), 4)
        jp = jm
    }
    var n = jy - jp
    leapJ += div(n, 33) * 8 + div(mod(n, 33) + 3, 4)
    if (mod(jump, 33) == 4 && jump - n == 4) leapJ += 1
    val leapG = div(gy, 4) - div((div(gy, 100) + 1) * 3, 4) - 150
    val march = 20 + leapJ - leapG
    if (jump - n < 6) n = n - jump + div(jump + 4, 33) * 33
    var leap = mod(mod(n + 1, 33) - 1, 4)
    if (leap == -1) leap = 4
    return JalCal(leap, gy, march)
}

private fun g2d(gy: Int, gm: Int, gd: Int): Int {
    var d = div((gy + div(gm - 8, 6) + 100100) * 1461, 4) +
        div(153 * mod(gm + 9, 12) + 2, 5) + gd - 34840408
    d = d - div(div(gy + 100100 + div(gm - 8, 6), 100) * 3, 4) + 752
    return d
}

private data class GregDate(val gy: Int, val gm: Int, val gd: Int)

private fun d2g(jdn: Int): GregDate {
    var j = 4 * jdn + 139361631
    j += div(div(4 * jdn + 183187720, 146097) * 3, 4) * 4 - 3908
    val i = div(mod(j, 1461), 4) * 5 + 308
    val gd = div(mod(i, 153), 5) + 1
    val gm = mod(div(i, 153), 12) + 1
    val gy = div(j, 1461) - 100100 + div(8 - gm, 6)
    return GregDate(gy, gm, gd)
}

private fun j2d(jy: Int, jm: Int, jd: Int): Int {
    val r = jalCal(jy)
    return g2d(r.gy, 3, r.march) + (jm - 1) * 31 - div(jm, 7) * (jm - 7) + jd - 1
}

private fun d2j(jdn: Int): JalaliDate {
    val gy = d2g(jdn).gy
    var jy = gy - 621
    val r = jalCal(jy)
    val jdn1f = g2d(gy, 3, r.march)
    var k = jdn - jdn1f
    if (k >= 0) {
        if (k <= 185) return JalaliDate(jy, 1 + div(k, 31), mod(k, 31) + 1)
        k -= 186
    } else {
        jy -= 1
        k += 179
        if (r.leap == 1) k += 1
    }
    return JalaliDate(jy, 7 + div(k, 30), mod(k, 30) + 1)
}

fun isJalaliLeap(year: Int): Boolean = jalCal(year).leap == 0

fun jalaliMonthDays(year: Int, month: Int): Int = when {
    month in 1..6 -> 31
    month in 7..11 -> 30
    month == 12 -> if (isJalaliLeap(year)) 30 else 29
    else -> 0
}

fun isValidJalali(d: JalaliDate): Boolean =
    d.year in 1300..1500 && d.month in 1..12 &&
        d.day in 1..jalaliMonthDays(d.year, d.month)

/** Tehran calendar date of an instant, as Jalali. */
fun jalaliOf(epochMs: Long): JalaliDate {
    val p = tehranParts(epochMs)
    return d2j(g2d(p.year, p.month, p.day))
}

fun formatJalaliFa(epochMs: Long, withYear: Boolean = true): String {
    val j = jalaliOf(epochMs)
    val base = "${faNum(j.day)} ${JALALI_MONTHS_FA.getOrElse(j.month - 1) { "" }}"
    return if (withYear) "$base ${faNum(j.year)}" else base
}

/** Start-of-day instant (Tehran) for a Jalali date, null if invalid. */
fun jalaliDayStartMs(jy: Int, jm: Int, jd: Int): Long? {
    if (!isValidJalali(JalaliDate(jy, jm, jd))) return null
    val g = d2g(j2d(jy, jm, jd))
    val back = d2j(g2d(g.gy, g.gm, g.gd))
    if (back != JalaliDate(jy, jm, jd)) return null
    return tehranDayStartMs(g.gy, g.gm, g.gd)
}

/** Gregorian ISO date (yyyy-MM-dd) of a Jalali date, null if invalid. */
fun jalaliToGregorianIso(d: JalaliDate): String? {
    if (!isValidJalali(d)) return null
    val g = d2g(j2d(d.year, d.month, d.day))
    return "%04d-%02d-%02d".format(g.gy, g.gm, g.gd)
}

fun gregorianToJalali(gy: Int, gm: Int, gd: Int): JalaliDate =
    d2j(g2d(gy, gm, gd))

/** Parse "1404-09-30" (Latin or Persian digits); null when invalid. */
fun parseJalali(text: String?): JalaliDate? {
    if (text.isNullOrBlank()) return null
    // test70 B54-12: Arabic-Indic digits too (shared grammar
    // with the server birthdate validation).
    val latin = text.map { c ->
        val i = FA_DIGITS.indexOf(c)
        val j = "٠١٢٣٤٥٦٧٨٩".indexOf(c)
        when {
            i >= 0 -> '0' + i
            j >= 0 -> '0' + j
            else -> c
        }
    }.joinToString("")
    val m = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})$""")
        .matchEntire(latin.trim()) ?: return null
    val d = JalaliDate(
        m.groupValues[1].toInt(), m.groupValues[2].toInt(),
        m.groupValues[3].toInt(),
    )
    return if (isValidJalali(d)) d else null
}

/** Whole years of age at [nowMs] from a Jalali birthdate. */
fun ageYearsFromJalali(birth: JalaliDate, nowMs: Long): Int? {
    if (!isValidJalali(birth)) return null
    val today = jalaliOf(nowMs)
    var age = today.year - birth.year
    if (today.month < birth.month ||
        (today.month == birth.month && today.day < birth.day)
    ) age -= 1
    return if (age in 0..120) age else null
}


/* test66: stored notes may contain Gregorian dates («۱ ژانویه»,
 * 2027-01-01). Every user-visible date is Jalali + Tehran time;
 * convert those mentions at display time, never rewrite records. */
private val GREG_MONTHS_FA = listOf(
    "ژانویه", "فوریه", "مارس", "آوریل", "مه", "ژوئن",
    "ژوئیه", "اوت", "سپتامبر", "اکتبر", "نوامبر", "دسامبر",
)
private fun latinDigits(text: String): String = text.map { c ->
    when (c) { in '۰'..'۹' -> '0' + (c - '۰'); in '٠'..'٩' -> '0' + (c - '٠'); else -> c }
}.joinToString("")
private fun jalaliText(gy: Int, gm: Int, gd: Int, withYear: Boolean): String? {
    if (!isRealDate(gy, gm, gd)) return null
    val j = gregorianToJalali(gy, gm, gd)
    val base = "${faNum(j.day)} ${JALALI_MONTHS_FA[j.month - 1]}"
    return if (withYear) "$base ${faNum(j.year)}" else base
}
fun displayDatesFa(text: String, defaultGregorianYear: Int = 2027): String {
    var out = text
    val months = GREG_MONTHS_FA.joinToString("|")
    out = Regex("""([0-9۰-۹٠-٩]{1,2})\s+($months)(?:\s+([0-9۰-۹٠-٩]{4}))?""")
        .replace(out) { m ->
            val gd = latinDigits(m.groupValues[1]).toInt()
            val gm = GREG_MONTHS_FA.indexOf(m.groupValues[2]) + 1
            val gy = m.groupValues[3].takeIf { it.isNotEmpty() }
                ?.let { latinDigits(it).toInt() } ?: defaultGregorianYear
            jalaliText(gy, gm, gd, m.groupValues[3].isNotEmpty()) ?: m.value
        }
    out = Regex("""\b(20[0-9]{2})[-/](0?[1-9]|1[0-2])[-/](0?[1-9]|[12][0-9]|3[01])\b""")
        .replace(out) { m -> jalaliText(m.groupValues[1].toInt(),
            m.groupValues[2].toInt(), m.groupValues[3].toInt(), true) ?: m.value }
    return out
}
