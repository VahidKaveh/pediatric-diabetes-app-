package ir.ckar.diabetesapp.domain

/**
 * Doctor's table (RTL): date | insulin | glucose | 03:00 | notes.
 * Insulin: morning Lantus (ل) + NovoRapid (ن), noon and night
 * before/after. Glucose: morning/noon/night before/after.
 * One row per Tehran day, recent days only, confirmed doses only.
 */
data class DoctorDayRow(
    val dateFa: String,
    val insulinMorningFa: String,
    val insulinNoonFa: String,
    val insulinNightFa: String,
    val glucoseMorningFa: String,
    val glucoseNoonFa: String,
    val glucoseNightFa: String,
    val night3Fa: String,
    val noteFa: String,
)

private fun pairFa(before: Double?, after: Double?): String =
    listOfNotNull(before, after).joinToString(" / ") { faNum(it) }
        .ifEmpty { "—" }

fun doctorReportRows(
    logs: List<LogEntry>, fromMs: Long, toMs: Long,
): List<DoctorDayRow> {
    val usable = logs.filter {
        it.deletedAtMs == null && it.trusted &&
            it.occurredAtMs in fromMs..toMs
    }.sortedBy { it.occurredAtMs }
    val byDay = usable.groupBy { tehranDayKey(it.occurredAtMs) }
    return byDay.keys.sorted().map { day ->
        val dayLogs = byDay[day].orEmpty()
        fun meal(key: MealKey) = dayLogs.filter {
            it.kind == EntryKind.MEAL && it.meal == key &&
                !it.isPostMealCorrection
        }
        fun rapidOf(entries: List<LogEntry>): Double? =
            entries.mapNotNull { it.actualUnits ?: it.finalUnits }
                .takeIf { it.isNotEmpty() }?.sum()
        fun glucoseBefore(key: MealKey): Double? =
            meal(key).firstOrNull { !it.isContextOnly }?.glucose
        fun glucoseAfter(key: MealKey): Double? {
            val mealAt = meal(key).firstOrNull()?.occurredAtMs
                ?: return null
            return dayLogs.filter {
                it.glucose != null && !it.isContextOnly &&
                    it.occurredAtMs > mealAt &&
                    it.occurredAtMs - mealAt in 45 * 60_000L..210 * 60_000L
            }.minByOrNull {
                kotlin.math.abs(it.occurredAtMs - mealAt - 120 * 60_000L)
            }?.glucose
        }
        val basal = dayLogs.filter { it.kind == EntryKind.BASAL }
            .mapNotNull { it.basalUnits }.sum()
            .takeIf { it > 0 }
        val morningRapid = rapidOf(meal(MealKey.BREAKFAST))
        val insulinMorning = buildString {
            basal?.let { append("ل ${faNum(it)}") }
            morningRapid?.let {
                if (isNotEmpty()) append("، ")
                append("ن ${faNum(it)}")
            }
        }.ifEmpty { "—" }
        fun insulinPair(key: MealKey): String {
            val main = rapidOf(meal(key))
            val mealAt = meal(key).firstOrNull()?.occurredAtMs
            val correction = if (mealAt == null) null else dayLogs
                .filter {
                    it.isPostMealCorrection &&
                        it.occurredAtMs > mealAt &&
                        it.occurredAtMs - mealAt <= 4 * 3600_000L
                }.mapNotNull { it.actualUnits ?: it.finalUnits }
                .takeIf { it.isNotEmpty() }?.sum()
            return pairFa(main, correction)
        }
        val night3 = dayLogs.filter {
            tehranMinutesOfDay(it.occurredAtMs) in 120..270 &&
                it.glucose != null
        }.minByOrNull {
            kotlin.math.abs(tehranMinutesOfDay(it.occurredAtMs) - 180)
        }?.glucose
        val notes = dayLogs.map { it.note.trim() }
            .filter { it.isNotEmpty() }.distinct()
            .joinToString("؛ ").take(120)
        DoctorDayRow(
            dateFa = formatJalaliFa(dayLogs.first().occurredAtMs),
            insulinMorningFa = insulinMorning,
            insulinNoonFa = insulinPair(MealKey.LUNCH),
            insulinNightFa = insulinPair(MealKey.DINNER),
            glucoseMorningFa = pairFa(
                glucoseBefore(MealKey.BREAKFAST),
                glucoseAfter(MealKey.BREAKFAST)),
            glucoseNoonFa = pairFa(
                glucoseBefore(MealKey.LUNCH),
                glucoseAfter(MealKey.LUNCH)),
            glucoseNightFa = pairFa(
                glucoseBefore(MealKey.DINNER),
                glucoseAfter(MealKey.DINNER)),
            night3Fa = night3?.let { faNum(it) } ?: "—",
            noteFa = notes,
        )
    }
}

/** Doctor table as RTL text lines for PDF/share. */
fun doctorReportLines(
    logs: List<LogEntry>, fromMs: Long, toMs: Long,
): List<String> {
    val rows = doctorReportRows(logs, fromMs, toMs)
    if (rows.isEmpty()) return listOf("در این بازه ثبتی نیست.")
    return listOf(
        "جدول قند و انسولین",
        "تاریخ | انسولین صبح (ل/ن) | انسولین ظهر (قبل/بعد) | " +
            "انسولین شب (قبل/بعد) | قند صبح (قبل/بعد) | " +
            "قند ظهر (قبل/بعد) | قند شب (قبل/بعد) | ساعت ۳ | یادداشت",
    ) + rows.map { r ->
        "${r.dateFa} | ${r.insulinMorningFa} | ${r.insulinNoonFa} | " +
            "${r.insulinNightFa} | ${r.glucoseMorningFa} | " +
            "${r.glucoseNoonFa} | ${r.glucoseNightFa} | " +
            "${r.night3Fa} | ${r.noteFa}"
    }
}

/** Separate food report lines. */
fun foodReportLines(
    logs: List<LogEntry>, fromMs: Long, toMs: Long,
): List<String> {
    val meals = logs.filter {
        it.deletedAtMs == null && it.trusted &&
            it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
            it.occurredAtMs in fromMs..toMs
    }.sortedBy { it.occurredAtMs }
    if (meals.isEmpty()) return listOf("گزارش غذا: در این بازه غذایی ثبت نشده.")
    return listOf("گزارش غذا") + meals.map { e ->
        val items = e.items.joinToString("، ") { it.name }
            .ifEmpty { e.label }
        val carbs = e.foodUnits?.let {
            "${faNum(it, 1)} واحد غذا (${faNum(it * 15, 0)} گرم کربوهیدرات)"
        } ?: "کربوهیدرات نامشخص"
        val glucose = e.glucose?.let { "قند ${faNum(it)}" } ?: ""
        val insulin = (e.actualUnits ?: e.finalUnits)
            ?.let { "انسولین ${faNum(it)} واحد" } ?: ""
        val coeff = e.coefficient?.let { "ضریب ${faNum(it, 1)}" } ?: ""
        listOf(
            "${formatJalaliFa(e.occurredAtMs)} ${tehranTimeFa(e.occurredAtMs)}",
            e.meal?.fa ?: "", items, carbs, glucose, insulin, coeff,
        ).filter { it.isNotBlank() }.joinToString(" | ")
    }
}
