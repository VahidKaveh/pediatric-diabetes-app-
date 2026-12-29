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
    val glucoseMorningBefore: Double?,
    val glucoseMorningAfter: Double?,
    val glucoseNoonBefore: Double?,
    val glucoseNoonAfter: Double?,
    val glucoseNightBefore: Double?,
    val glucoseNightAfter: Double?,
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
        fun glucoseBefore(key: MealKey): Double? {
            meal(key).firstOrNull { !it.isContextOnly }?.glucose
                ?.let { return it }
            val mealAt = meal(key).firstOrNull()?.occurredAtMs
                ?: return null
            return dayLogs.filter {
                it.kind == EntryKind.GLUCOSE && it.glucose != null &&
                    !it.isContextOnly &&
                    (it.label.contains("ناشتا") || it.label.trim() in setOf("قبل صبحانه", "قبل ناهار", "قبل شام", "قبل غذا")) &&
                    mealAt - it.occurredAtMs in 0..90 * 60_000L
            }.maxByOrNull { it.occurredAtMs }?.glucose
        }
        fun glucoseAfter(key: MealKey): Double? {
            val mealAt = meal(key).firstOrNull()?.occurredAtMs
                ?: return null
            val nextMealAt = dayLogs.filter {
                it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
                    it.status in setOf(
                        "injected", "no_insulin", "not_injected") &&
                    it.occurredAtMs > mealAt
            }.minOfOrNull { it.occurredAtMs } ?: Long.MAX_VALUE
            val candidates = dayLogs.filter {
                it.glucose != null && !it.isContextOnly &&
                    it.occurredAtMs > mealAt &&
                    it.occurredAtMs < nextMealAt &&
                    it.occurredAtMs - mealAt in 90 * 60_000L..180 * 60_000L
            }
            val labelled = candidates.filter {
                it.label.contains("دو ساعت بعد")
            }
            return (labelled.ifEmpty { candidates }).minByOrNull {
                kotlin.math.abs(it.occurredAtMs - mealAt - 120 * 60_000L)
            }?.glucose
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
        val night3 = dayLogs.filter {
            tehranMinutesOfDay(it.occurredAtMs) in 120..270 &&
                it.glucose != null
        }.minByOrNull {
            kotlin.math.abs(tehranMinutesOfDay(it.occurredAtMs) - 180)
        }?.glucose
        val notes = dayLogs.map { it.note.trim() }
            .filter { it.isNotEmpty() }.distinct()
            .joinToString("؛ ")
        DoctorTableRow(
            dateFa = formatJalaliFa(dayLogs.first().occurredAtMs),
            basalMorning = basal,
            rapidMorning = rapidOf(meal(MealKey.BREAKFAST)),
            insulinNoonBefore = rapidOf(meal(MealKey.LUNCH)),
            insulinNoonAfter = correctionAfter(MealKey.LUNCH),
            insulinNightBefore = rapidOf(meal(MealKey.DINNER)),
            insulinNightAfter = correctionAfter(MealKey.DINNER),
            glucoseMorningBefore = glucoseBefore(MealKey.BREAKFAST),
            glucoseMorningAfter = glucoseAfter(MealKey.BREAKFAST),
            glucoseNoonBefore = glucoseBefore(MealKey.LUNCH),
            glucoseNoonAfter = glucoseAfter(MealKey.LUNCH),
            glucoseNightBefore = glucoseBefore(MealKey.DINNER),
            glucoseNightAfter = glucoseAfter(MealKey.DINNER),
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
        glucoseMorningFa = pairFa(
            r.glucoseMorningBefore, r.glucoseMorningAfter),
        glucoseNoonFa = pairFa(r.glucoseNoonBefore, r.glucoseNoonAfter),
        glucoseNightFa = pairFa(
            r.glucoseNightBefore, r.glucoseNightAfter),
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
