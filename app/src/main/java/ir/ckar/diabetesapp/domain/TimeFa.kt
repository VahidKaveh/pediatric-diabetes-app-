package ir.ckar.diabetesapp.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/* All clock logic is Asia/Tehran, never the device timezone: display,
 * day grouping, meal suggestion and reminders alike. Pure JVM
 * (java.time), no Android dependency, so unit tests run anywhere. */

val TEHRAN_ZONE: ZoneId = ZoneId.of("Asia/Tehran")

const val FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹"

/** Latin digits -> Persian digits, everything else untouched. */
fun faDigits(text: String): String =
    text.map { c -> if (c in '0'..'9') FA_DIGITS[c - '0'] else c }.joinToString("")

fun faNum(value: Double, decimals: Int = 0): String {
    /* test48: non-finite values render as «نامشخص», never crash
       a report (NaN.roundToInt throws). */
    if (!value.isFinite()) return "نامشخص"
    val s = if (decimals <= 0) value.roundToInt().toString()
    else "%.${decimals}f".format(java.util.Locale.US, value)
    return faDigits(s).replace('.', '٫')
}

fun faNum(value: Int): String = faDigits(value.toString())

data class TehranParts(
    val year: Int, val month: Int, val day: Int,
    val hour: Int, val minute: Int, val second: Int,
) {
    val minutesOfDay: Int get() = hour * 60 + minute
    val dayKey: String
        get() = "%04d-%02d-%02d".format(year, month, day)
}

fun tehranParts(epochMs: Long): TehranParts {
    val dt = Instant.ofEpochMilli(epochMs).atZone(TEHRAN_ZONE)
    return TehranParts(dt.year, dt.monthValue, dt.dayOfMonth,
        dt.hour, dt.minute, dt.second)
}

fun tehranDayKey(epochMs: Long): String = tehranParts(epochMs).dayKey

fun tehranMinutesOfDay(epochMs: Long): Int = tehranParts(epochMs).minutesOfDay

/** «۱۵:۱۰» Tehran wall time with Persian digits. */
fun tehranTimeFa(epochMs: Long): String {
    val p = tehranParts(epochMs)
    return faDigits("%02d:%02d".format(p.hour, p.minute))
}

/** Parse an ISO instant ("...Z" or with offset); null when invalid. */
fun parseIsoMs(iso: String?): Long? {
    if (iso.isNullOrBlank()) return null
    return try {
        Instant.parse(iso).toEpochMilli()
    } catch (e: Exception) {
        try {
            java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli()
        } catch (e2: Exception) {
            null
        }
    }
}

fun isoOf(epochMs: Long): String = Instant.ofEpochMilli(epochMs).toString()

/** "HH:MM" -> minutes of day, null when malformed/out of range. */
fun timeToMinutes(time: String?): Int? {
    if (time == null) return null
    /* test48: Persian/Arabic digits parse like Latin («۱۰:۳۰»). */
    val normalized = time.trim().map { c ->
        when (c) {
            in '۰'..'۹' -> '0' + (c - '۰')
            in '٠'..'٩' -> '0' + (c - '٠')
            '：' -> ':'
            else -> c
        }
    }.joinToString("")
    val m = Regex("""^(\d{1,2}):(\d{2})$""").matchEntire(normalized) ?: return null
    val h = m.groupValues[1].toInt()
    val min = m.groupValues[2].toInt()
    return if (h in 0..23 && min in 0..59) h * 60 + min else null
}

/** True only for a real calendar date (2026-02-30 is not). */
fun isRealDate(year: Int, month: Int, day: Int): Boolean {
    if (year !in 2000..2100 || month !in 1..12 || day !in 1..31) return false
    return try {
        LocalDate.of(year, month, day); true
    } catch (e: Exception) {
        false
    }
}

/**
 * A manually entered Tehran wall time ("yyyy-MM-ddTHH:mm[:ss]")
 * converted to epoch ms. Null for anything incomplete, unreal, or in
 * a DST gap: callers must show an error, never fall back to "now".
 */
fun tehranWallToMs(wall: String): Long? {
    val m = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$""")
        .matchEntire(wall.trim()) ?: return null
    val year = m.groupValues[1].toInt()
    val month = m.groupValues[2].toInt()
    val day = m.groupValues[3].toInt()
    val hour = m.groupValues[4].toInt()
    val minute = m.groupValues[5].toInt()
    val second = m.groupValues[6].ifEmpty { "0" }.toInt()
    if (!isRealDate(year, month, day)) return null
    if (hour > 23 || minute > 59 || second > 59) return null
    val local = LocalDateTime.of(year, month, day, hour, minute, second)
    val zoned = local.atZone(TEHRAN_ZONE)
    /* DST gap: java.time silently shifts forward; refuse instead. */
    if (zoned.toLocalDateTime() != local) return null
    return zoned.toInstant().toEpochMilli()
}

fun entryTimeErrorFa(manual: Boolean, wall: String, nowMs: Long): String? {
    if (!manual) return null
    if (wall.isBlank()) return "تاریخ و ساعت دستی رو کامل وارد کن."
    val ms = tehranWallToMs(wall)
        ?: return "این تاریخ یا ساعت درست نیست؛ مثلاً روز یا ساعت وجود نداره. تاریخ و ساعت تهران رو دوباره چک کن."
    if (ms > nowMs + 5 * 60000) {
        return "ساعتی که دستی وارد کردی در آینده‌ست. تاریخ و ساعت تهران رو دوباره چک کن."
    }
    return null
}

/** Tehran midnight (epoch ms) of a Gregorian date, DST-safe. */
fun tehranDayStartMs(year: Int, month: Int, day: Int): Long =
    LocalDate.of(year, month, day).atStartOfDay(TEHRAN_ZONE)
        .toInstant().toEpochMilli()

/** Instant of a Tehran wall time on the Tehran date of [epochMs]. */
fun tehranSlotMs(epochMs: Long, minutesOfDay: Int): Long {
    val p = tehranParts(epochMs)
    val local = LocalDateTime.of(p.year, p.month, p.day,
        minutesOfDay / 60, minutesOfDay % 60)
    return local.atZone(TEHRAN_ZONE).toInstant().toEpochMilli()
}

private val ISO_LOCAL: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

/** Wall-clock string (datetime-local) of an instant, Tehran time. */
fun msToTehranWall(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(TEHRAN_ZONE).format(ISO_LOCAL)

/** Offset Tehran had at an instant (for tests/diagnostics). */
fun tehranOffsetAt(epochMs: Long): ZoneOffset =
    TEHRAN_ZONE.rules.getOffset(Instant.ofEpochMilli(epochMs))

/**
 * Resolve an optional manual HH:mm string (Persian or Latin digits) on
 * today's Tehran date. If the chosen time is > 5 minutes ahead of [nowMs],
 * it rolls back to yesterday (e.g. entering 23:30 at 00:20).
 */
fun resolveManualTimeMs(hhMm: String?, nowMs: Long): Long? {
    val clean = hhMm?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val mins = timeToMinutes(clean) ?: return null
    val todayMs = tehranSlotMs(nowMs, mins)
    return if (todayMs > nowMs + 5 * 60_000L) {
        todayMs - 86_400_000L
    } else todayMs
}

/**
 * Resolve basal injection timestamp. It must NEVER be in the future:
 * tapping «زدم» before the scheduled hour records the tap time, not
 * today's scheduled hour (test26/C03 — a future basal entry also
 * suppresses the real basal alarm and poisons IOB/next-step math).
 *  - Manual pick: used as picked, except picking the scheduled hour
 *    itself while it is still ahead means "now" (not yesterday).
 *  - Default: the scheduled hour today when it has already passed
 *    (late tap keeps the doctor-ordered time), otherwise now.
 */
fun resolveBasalTimeMs(
    scheduledHhMm: String,
    manualHhMm: String?,
    nowMs: Long,
): Long {
    val scheduledMins = timeToMinutes(scheduledHhMm) ?: (11 * 60)
    val manualMins = manualHhMm?.let { timeToMinutes(it.trim()) }
    if (manualMins != null) {
        val manualTodayMs = tehranSlotMs(nowMs, manualMins)
        if (manualMins == scheduledMins &&
            manualTodayMs > nowMs + 5 * 60_000L
        ) return nowMs
        resolveManualTimeMs(manualHhMm, nowMs)?.let { return it }
    }
    /* Established family rule (test26): no manual pick = the
       doctor-scheduled hour today (never future); a different
       actual time is entered manually. */
    val todayMs = tehranSlotMs(nowMs, scheduledMins)
    return minOf(todayMs, nowMs)
}
