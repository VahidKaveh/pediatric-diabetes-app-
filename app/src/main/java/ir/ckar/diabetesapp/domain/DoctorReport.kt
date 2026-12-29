package ir.ckar.diabetesapp.domain

/**
 * Doctor's table (RTL): date | insulin | glucose | 03:00 | notes.
 * Insulin: morning Lantus + NovoRapid, noon and night before/after.
 * Glucose: morning/noon/night before/after.
 * One row per Tehran day, recent days only, confirmed doses only.
 *
 * test33: values stay structured (one field per table cell) so the
 * PDF renderer can draw a real grid. The old pipe-joined text lines
 * reordered numbers inside RTL text and wrapped across columns.
 */
data class DoctorTableRow(
    val dateFa: String,
    val basalMorning: Double?,
    val rapidMorning: Double?,
    val insulinNoonBefore: Double?,
    val insulinNoonAfter: Double?,
    val insulinNightBefore: Double?,
    val insulinNightAfter: Double?,
    val glucoseMorningBefore: List<Double> = emptyList(),
    val glucoseMorningAfter: List<Double> = emptyList(),
    val glucoseNoonBefore: List<Double> = emptyList(),
    val glucoseNoonAfter: List<Double> = emptyList(),
    val glucoseNightBefore: List<Double> = emptyList(),
    val glucoseNightAfter: List<Double> = emptyList(),
    val night3: Double?,
    val noteFa: String,
)

/** Legacy text row kept for the on-screen report summary. */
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

private fun faNumTrim(value: Double): String =
    if (value % 1.0 == 0.0) faNum(value) else faNum(value, 1)

private fun pairFa(before: Double?, after: Double?): String =
    listOfNotNull(before, after).joinToString(" / ") { faNum(it) }
        .ifEmpty { "—" }

private fun pairFaTrim(before: Double?, after: Double?): String =
    listOfNotNull(before, after).joinToString(" / ") { faNumTrim(it) }
        .ifEmpty { "—" }

fun doctorTableRows(
    logs: List<LogEntry>, fromMs: Long, toMs: Long,
): List<DoctorTableRow> {
    val usable = logs.filter {
        it.deletedAtMs == null && it.trusted &&
            !it.unconfirmedDraft && it.status != "pending" &&
            it.occurredAtMs in fromMs..toMs
    }.sortedBy { it.occurredAtMs }
    val byDay = usable.groupBy { tehranDayKey(it.occurredAtMs) }
    return byDay.keys.sorted().map { day ->
        val dayLogs = byDay[day].orEmpty()
        fun meal(key: MealKey) = dayLogs.filter {
            it.kind == EntryKind.MEAL && it.meal == key &&
                !it.isPostMealCorrection
        }
        // test34: only insulin actually injected counts. A
        // not_injected/pending row keeps finalUnits as the proposal;
        // reporting it would tell the doctor a dose was given.
        fun givenUnits(e: LogEntry): Double? =
            if (e.status == "injected") e.actualUnits ?: e.finalUnits
            else null
        fun rapidOf(entries: List<LogEntry>): Double? =
            entries.mapNotNull { givenUnits(it) }
                .takeIf { it.isNotEmpty() }?.sum()
        // test36: every real reading, at its measured time. A meal
        // carrying a fingerstick from minutes earlier is contextOnly
        // by age, but the reading is real and belongs in the table.
        data class Reading(val atMs: Long, val value: Double, val key: String, val label: String, val meal: MealKey?)
        val readings = dayLogs.mapNotNull { e ->
            val atMs = e.glucoseMeasuredAtMs
                ?: if (e.isContextOnly) null else e.occurredAtMs
            if (e.glucose != null && e.glucose.isFinite() && atMs != null &&
                (e.kind == EntryKind.GLUCOSE || e.kind == EntryKind.MEAL))
                Reading(atMs, e.glucose, e.key, e.label, e.meal) else null
        }.sortedByDescending { it.meal != null }
            .distinctBy { it.atMs to it.value }
            .sortedBy { it.atMs }
        val used = mutableSetOf<String>()
        fun take(list: List<Reading>): List<Double> {
            val fresh = list.filter { it.key !in used }
            used += fresh.map { it.key }
            return fresh.map { it.value }
        }
        fun glucoseBefore(key: MealKey): List<Double> {
            val mealAt = meal(key).firstOrNull()?.occurredAtMs
            val labels = when (key) {
                MealKey.BREAKFAST -> setOf("ناشتا / قبل صبحانه", "ناشتا", "قبل صبحانه")
                MealKey.LUNCH -> setOf("قبل ناهار", "قبل غذا")
                MealKey.DINNER -> setOf("قبل شام", "قبل غذا")
                else -> setOf("قبل غذا")
            }
            return take(readings.filter { r ->
                r.meal == key && !dayLogs.first { it.key == r.key }.isPostMealCorrection ||
                (r.label.trim() in labels &&
                    (mealAt == null || mealAt - r.atMs in 0..180 * 60_000L))
            })
        }
        fun glucoseAfter(key: MealKey): List<Double> {
            val mealAt = meal(key).firstOrNull()?.occurredAtMs ?: return emptyList()
            val nextMainAt = dayLogs.filter {
                it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
                    it.meal != MealKey.SNACK && it.occurredAtMs > mealAt
            }.minOfOrNull { it.occurredAtMs } ?: Long.MAX_VALUE
            return take(readings.filter { r ->
                r.atMs > mealAt && r.atMs < nextMainAt &&
                    (!r.label.trim().startsWith("قبل") || r.label.trim() == "قبل خواب") && (
                    r.atMs - mealAt in 60 * 60_000L..300 * 60_000L ||
                    r.label.contains("دو ساعت بعد") ||
                    (key == MealKey.DINNER && r.label.trim() == "قبل خواب"))
            })
        }
        fun correctionAfter(key: MealKey): Double? {
            val mealAt = meal(key).firstOrNull()?.occurredAtMs
                ?: return null
            return dayLogs.filter {
                it.isPostMealCorrection &&
                    it.occurredAtMs > mealAt &&
                    it.occurredAtMs - mealAt <= 4 * 3600_000L
            }.mapNotNull { givenUnits(it) }
                .takeIf { it.isNotEmpty() }?.sum()
        }
        val basal = dayLogs.filter {
            it.kind == EntryKind.BASAL && it.status == "done"
        }.mapNotNull { it.basalUnits }.sum()
            .takeIf { it > 0 }
        val night3Reading = readings.filter {
            tehranMinutesOfDay(it.atMs) in 120..270
        }.minByOrNull {
            kotlin.math.abs(tehranMinutesOfDay(it.atMs) - 180)
        }
        val night3 = night3Reading?.value
        // Before cells first: a reading carried by lunch is
        // before-lunch even if it is also 2h after breakfast.
        val gMorningBefore = glucoseBefore(MealKey.BREAKFAST)
        val gNoonBefore = glucoseBefore(MealKey.LUNCH)
        val gNightBefore = glucoseBefore(MealKey.DINNER)
        val gMorningAfter = glucoseAfter(MealKey.BREAKFAST)
        val gNoonAfter = glucoseAfter(MealKey.LUNCH)
        val gNightAfter = glucoseAfter(MealKey.DINNER)
        if (night3Reading != null) used += night3Reading.key
        val leftover = readings.filter { it.key !in used }
        val extraFa = if (leftover.isEmpty()) "" else
            "قندهای دیگر: " + leftover.joinToString("، ") {
                "${faNum(it.value)} ساعت ${tehranTimeFa(it.atMs)}"
            }
        val notes = (dayLogs.map { it.note.trim() }
            .filter { it.isNotEmpty() }.distinct() +
            listOfNotNull(extraFa.ifBlank { null }))
            .joinToString("؛ ")
        DoctorTableRow(
            dateFa = formatJalaliFa(dayLogs.first().occurredAtMs),
            basalMorning = basal,
            rapidMorning = rapidOf(meal(MealKey.BREAKFAST)),
            insulinNoonBefore = rapidOf(meal(MealKey.LUNCH)),
            insulinNoonAfter = correctionAfter(MealKey.LUNCH),
            insulinNightBefore = rapidOf(meal(MealKey.DINNER)),
            insulinNightAfter = correctionAfter(MealKey.DINNER),
            glucoseMorningBefore = gMorningBefore,
            glucoseMorningAfter = gMorningAfter,
            glucoseNoonBefore = gNoonBefore,
            glucoseNoonAfter = gNoonAfter,
            glucoseNightBefore = gNightBefore,
            glucoseNightAfter = gNightAfter,
            night3 = night3,
            noteFa = notes,
        )
    }
}

fun doctorReportRows(
    logs: List<LogEntry>, fromMs: Long, toMs: Long,
): List<DoctorDayRow> = doctorTableRows(logs, fromMs, toMs).map { r ->
    val insulinMorning = buildString {
        r.basalMorning?.let { append("لانتوس ${faNumTrim(it)}") }
        r.rapidMorning?.let {
            if (isNotEmpty()) append("، ")
            append("نوورپید ${faNumTrim(it)}")
        }
    }.ifEmpty { "—" }
    DoctorDayRow(
        dateFa = r.dateFa,
        insulinMorningFa = insulinMorning,
        insulinNoonFa = pairFaTrim(r.insulinNoonBefore, r.insulinNoonAfter),
        insulinNightFa = pairFaTrim(r.insulinNightBefore, r.insulinNightAfter),
        glucoseMorningFa = (r.glucoseMorningBefore + r.glucoseMorningAfter)
            .joinToString(" / ") { faNum(it) }.ifEmpty { "—" },
        glucoseNoonFa = (r.glucoseNoonBefore + r.glucoseNoonAfter)
            .joinToString(" / ") { faNum(it) }.ifEmpty { "—" },
        glucoseNightFa = (r.glucoseNightBefore + r.glucoseNightAfter)
            .joinToString(" / ") { faNum(it) }.ifEmpty { "—" },
        night3Fa = r.night3?.let { faNum(it) } ?: "—",
        noteFa = r.noteFa,
    )
}

/** Doctor table as readable text lines for the report screen. */
fun doctorReportLines(
    logs: List<LogEntry>, fromMs: Long, toMs: Long,
): List<String> {
    val rows = doctorReportRows(logs, fromMs, toMs)
    if (rows.isEmpty()) return listOf("جدول پزشک: در این بازه ثبتی نیست.")
    return listOf("جدول قند و انسولین (جدول پزشک)") + rows.map { r ->
        "${r.dateFa} — انسولین صبح: ${r.insulinMorningFa}؛ " +
            "ظهر قبل/بعد: ${r.insulinNoonFa}؛ " +
            "شب قبل/بعد: ${r.insulinNightFa}؛ " +
            "قند صبح قبل/بعد: ${r.glucoseMorningFa}؛ " +
            "ظهر: ${r.glucoseNoonFa}؛ شب: ${r.glucoseNightFa}؛ " +
            "ساعت ۳: ${r.night3Fa}" +
            if (r.noteFa.isNotBlank()) "؛ یادداشت: ${r.noteFa}" else ""
    }
}

/** One meal of the separate food report, structured for the PDF. */
data class FoodReportRow(
    val dateTimeFa: String,
    val mealFa: String,
    val itemsFa: String,
    val foodUnits: Double?,
    val carbsG: Double?,
    val glucose: Double?,
    val insulinUnits: Double?,
    val coefficient: Double?,
)

fun foodReportRows(
    logs: List<LogEntry>, fromMs: Long, toMs: Long,
): List<FoodReportRow> = logs.filter {
    it.deletedAtMs == null && it.trusted &&
        it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
        it.occurredAtMs in fromMs..toMs
}.sortedBy { it.occurredAtMs }.map { e ->
    FoodReportRow(
        dateTimeFa = "${formatJalaliFa(e.occurredAtMs)} " +
            tehranTimeFa(e.occurredAtMs),
        mealFa = e.meal?.fa ?: "",
        itemsFa = e.items.joinToString("، ") { it.name }
            .ifEmpty { e.label },
        foodUnits = e.foodUnits,
        carbsG = e.foodUnits?.times(15),
        glucose = e.glucose,
        insulinUnits = if (e.status == "injected")
            e.actualUnits ?: e.finalUnits else null,
        coefficient = e.coefficient,
    )
}

/** Separate food report lines for the report screen. */
fun foodReportLines(
    logs: List<LogEntry>, fromMs: Long, toMs: Long,
): List<String> {
    val rows = foodReportRows(logs, fromMs, toMs)
    if (rows.isEmpty()) return listOf("گزارش غذا: در این بازه غذایی ثبت نشده.")
    return listOf("گزارش غذا (جدا از جدول پزشک)") + rows.map { r ->
        val carbs = r.foodUnits?.let {
            "${faNum(it, 1)} واحد غذا (${faNum(it * 15, 0)} گرم کربوهیدرات)"
        } ?: "کربوهیدرات نامشخص"
        val glucose = r.glucose?.let { "قند ${faNum(it)}" } ?: ""
        val insulin = r.insulinUnits
            ?.let { "انسولین ${faNumTrim(it)} واحد" } ?: ""
        val coeff = r.coefficient?.let { "ضریب ${faNum(it, 1)}" } ?: ""
        listOf(
            r.dateTimeFa, r.mealFa, r.itemsFa, carbs, glucose,
            insulin, coeff,
        ).filter { it.isNotBlank() }.joinToString(" — ")
    }
}
