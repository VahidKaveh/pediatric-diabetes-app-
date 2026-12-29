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
/** One numbered cell value with its exact time. */
data class DoctorCellValue(val value: Double, val timeFa: String)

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
    /** All readings around 03:00 incl. hypo recheck (64 then 89). */
    val night3Readings: List<Double> = emptyList(),
    val basalValues: List<DoctorCellValue> = emptyList(),
    val rapidMorningValues: List<DoctorCellValue> = emptyList(),
    val insulinNoonBeforeValues: List<DoctorCellValue> = emptyList(),
    val insulinNoonAfterValues: List<DoctorCellValue> = emptyList(),
    val insulinNightBeforeValues: List<DoctorCellValue> = emptyList(),
    val insulinNightAfterValues: List<DoctorCellValue> = emptyList(),
    val glucoseMorningBeforeValues: List<DoctorCellValue> = emptyList(),
    val glucoseMorningAfterValues: List<DoctorCellValue> = emptyList(),
    val glucoseNoonBeforeValues: List<DoctorCellValue> = emptyList(),
    val glucoseNoonAfterValues: List<DoctorCellValue> = emptyList(),
    val glucoseNightBeforeValues: List<DoctorCellValue> = emptyList(),
    val glucoseNightAfterValues: List<DoctorCellValue> = emptyList(),
    val night3Values: List<DoctorCellValue> = emptyList(),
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

/**
 * Compact clinical notes for the doctor: hypo treatment, fever,
 * illness, ketones, medicine, symptoms, activity. Raw calculation
 * logs, server/entry references and internal wording never reach
 * the report (they stretched the table across pages).
 */
private fun compactClinicalNotes(dayLogs: List<LogEntry>): List<String> {
    val clinical = listOf(
        "افت قند", "آب‌میوه", "آب پرتقال", "اوریو", "تب", "بیماری",
        "استفراغ", "دل‌درد", "شکم", "کتون", "استامینوفن", "دارو",
        "گلودرد", "سرفه", "سرماخوردگی", "بستری", "ترخیص", "ICU",
        "ورزش", "پیاده", "فعالیت", "خواب", "گرسنگی", "لرزش",
        "عرق", "رنگ‌پریدگی", "بی‌حالی", "تشنگی", "ادرار",
    )
    val internal = listOf(
        "محاسبه", "حساب:", "entry", "سرور", "ثبت شد", "تأیید کرد",
        "تایید کرد", "برنامه", "ضریب", "فرمول", "گرد شد", "اصلاحی =",
        "اصلاحی=", "گفته نشد", "دقیق تزریق", "دفتر", "همگام",
    )
    val out = mutableListOf<String>()
    for (e in dayLogs) {
        val raw = e.note.trim()
        if (raw.isEmpty()) continue
        // Split long raw logs into clauses; keep only clinical ones.
        val clauses = raw.split("؛", ".", "\n")
            .map { it.trim() }.filter { it.isNotEmpty() }
        for (clause in clauses) {
            if (internal.any { clause.contains(it) }) continue
            val isClinical = clinical.any { clause.contains(it) }
            if (!isClinical && clause.length > 70) continue
            val clean = clause
                .replace(Regex("\\(entry[^)]*\\)"), "")
                .replace(Regex("\\s+"), " ").trim()
                .take(70)
            if (clean.length < 4) continue
            // Skip near-duplicates (same first words).
            val head = clean.take(24)
            if (out.any { it.take(24) == head }) continue
            out += clean
            if (out.size >= 3) return out
        }
    }
    return out
}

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
        val rawReadings = dayLogs.mapNotNull { e ->
            val atMs = e.glucoseMeasuredAtMs
                ?: if (e.isContextOnly) null else e.occurredAtMs
            if (e.glucose != null && e.glucose.isFinite() && atMs != null &&
                (e.kind == EntryKind.GLUCOSE || e.kind == EntryKind.MEAL ||
                    e.kind == EntryKind.HYPO))
                Reading(atMs, e.glucose, e.key, e.label, e.meal) else null
        }.sortedByDescending { it.meal != null }
            .distinctBy { it.atMs to it.value }
            .sortedBy { it.atMs }
        // Same fingerstick carried by a meal/snack entry minutes
        // later is one reading, not two (240 / 240 in the PDF).
        val readings = mutableListOf<Reading>()
        for (r in rawReadings) {
            val dup = readings.any { kept ->
                kept.value == r.value &&
                    kotlin.math.abs(kept.atMs - r.atMs) <= 45 * 60_000L &&
                    (kept.meal == null) != (r.meal == null)
            }
            if (!dup) readings += r
        }
        val used = mutableSetOf<String>()
        fun take(list: List<Reading>): List<Reading> {
            val fresh = list.filter { it.key !in used }
            used += fresh.map { it.key }
            return fresh
        }
        fun glucoseBefore(key: MealKey): List<Reading> {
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
        fun glucoseAfter(key: MealKey): List<Reading> {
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
        fun correctionEntries(key: MealKey): List<LogEntry> {
            val mealAt = meal(key).firstOrNull()?.occurredAtMs
                ?: return emptyList()
            return dayLogs.filter {
                it.isPostMealCorrection &&
                    it.occurredAtMs > mealAt &&
                    it.occurredAtMs - mealAt <= 4 * 3600_000L &&
                    givenUnits(it) != null
            }
        }
        fun correctionAfter(key: MealKey): Double? =
            correctionEntries(key).mapNotNull { givenUnits(it) }
                .takeIf { it.isNotEmpty() }?.sum()
        fun doseValues(entries: List<LogEntry>): List<DoctorCellValue> =
            entries.mapNotNull { e ->
                givenUnits(e)?.let {
                    DoctorCellValue(it, tehranTimeFa(e.occurredAtMs))
                }
            }
        fun readingValues(list: List<Reading>): List<DoctorCellValue> =
            list.map { DoctorCellValue(it.value, tehranTimeFa(it.atMs)) }
        val basalEntries = dayLogs.filter {
            it.kind == EntryKind.BASAL && it.status == "done" &&
                it.basalUnits != null
        }
        val basal = basalEntries.mapNotNull { it.basalUnits }.sum()
            .takeIf { it > 0 }
        val night3List = readings.filter {
            tehranMinutesOfDay(it.atMs) in 120..270
        }
        val night3Reading = night3List.minByOrNull {
            kotlin.math.abs(tehranMinutesOfDay(it.atMs) - 180)
        }
        val night3 = night3Reading?.value
        // 03:00 check + hypo recheck belong to the night column,
        // never to leftover notes or the morning cells.
        used += night3List.map { it.key }
        // Before cells first: a reading carried by lunch is
        // before-lunch even if it is also 2h after breakfast.
        val gMorningBefore = glucoseBefore(MealKey.BREAKFAST)
        val gNoonBefore = glucoseBefore(MealKey.LUNCH)
        val gNightBefore = glucoseBefore(MealKey.DINNER)
        val gMorningAfter = glucoseAfter(MealKey.BREAKFAST)
        val gNoonAfter = glucoseAfter(MealKey.LUNCH)
        val gNightAfter = glucoseAfter(MealKey.DINNER)
        val leftover = readings.filter { it.key !in used }
        val extraFa = if (leftover.isEmpty()) "" else
            "قندهای دیگر: " + leftover.joinToString("، ") {
                "${faNum(it.value)} ساعت ${tehranTimeFa(it.atMs)}"
            }
        // Insulin outside the main-meal cells (snacks, standalone
        // corrections) must still reach the doctor, compactly.
        val mainMealKeys = listOf(
            MealKey.BREAKFAST, MealKey.LUNCH, MealKey.DINNER)
            .flatMap { meal(it) }.map { it.key }.toSet()
        val correctionKeys = dayLogs.filter { e ->
            e.isPostMealCorrection && listOf(
                MealKey.LUNCH, MealKey.DINNER,
            ).any { key ->
                val mealAt = meal(key).firstOrNull()?.occurredAtMs
                mealAt != null && e.occurredAtMs > mealAt &&
                    e.occurredAtMs - mealAt <= 4 * 3600_000L
            }
        }.map { it.key }.toSet()
        val breakfastCorrectionKeys =
            correctionEntries(MealKey.BREAKFAST).map { it.key }.toSet()
        val extraInsulinFa = dayLogs.filter { e ->
            e.key !in mainMealKeys && e.key !in correctionKeys &&
                e.key !in breakfastCorrectionKeys &&
                givenUnits(e) != null &&
                (e.kind == EntryKind.MEAL || e.isPostMealCorrection ||
                    e.dosePurpose ==
                    LogEntry.STANDALONE_CORRECTION_PURPOSE)
        }.joinToString("، ") { e ->
            val what = when {
                e.meal == MealKey.SNACK -> "میان‌وعده"
                e.isPostMealCorrection ||
                    e.dosePurpose ==
                    LogEntry.STANDALONE_CORRECTION_PURPOSE -> "اصلاحی"
                else -> e.meal?.fa ?: "انسولین"
            }
            "$what ${tehranTimeFa(e.occurredAtMs)}: " +
                "${faNumTrim(givenUnits(e)!!)} واحد"
        }.let { if (it.isBlank()) "" else "انسولین دیگر: $it" }
        val notes = (listOf(extraInsulinFa, extraFa) +
            compactClinicalNotes(dayLogs))
            .filter { it.isNotBlank() }.distinct()
            .joinToString("؛ ")
            .take(300)
        DoctorTableRow(
            dateFa = formatJalaliFa(dayLogs.first().occurredAtMs),
            basalMorning = basal,
            rapidMorning = rapidOf(meal(MealKey.BREAKFAST) + correctionEntries(MealKey.BREAKFAST)),
            insulinNoonBefore = rapidOf(meal(MealKey.LUNCH)),
            insulinNoonAfter = correctionAfter(MealKey.LUNCH),
            insulinNightBefore = rapidOf(meal(MealKey.DINNER)),
            insulinNightAfter = correctionAfter(MealKey.DINNER),
            glucoseMorningBefore = gMorningBefore.map { it.value },
            glucoseMorningAfter = gMorningAfter.map { it.value },
            glucoseNoonBefore = gNoonBefore.map { it.value },
            glucoseNoonAfter = gNoonAfter.map { it.value },
            glucoseNightBefore = gNightBefore.map { it.value },
            glucoseNightAfter = gNightAfter.map { it.value },
            night3 = night3,
            night3Readings = night3List.map { it.value },
            basalValues = basalEntries.map {
                DoctorCellValue(it.basalUnits!!, tehranTimeFa(it.occurredAtMs))
            },
            rapidMorningValues = doseValues(
                meal(MealKey.BREAKFAST) +
                    correctionEntries(MealKey.BREAKFAST)),
            insulinNoonBeforeValues = doseValues(meal(MealKey.LUNCH)),
            insulinNoonAfterValues =
                doseValues(correctionEntries(MealKey.LUNCH)),
            insulinNightBeforeValues = doseValues(meal(MealKey.DINNER)),
            insulinNightAfterValues =
                doseValues(correctionEntries(MealKey.DINNER)),
            glucoseMorningBeforeValues = readingValues(gMorningBefore),
            glucoseMorningAfterValues = readingValues(gMorningAfter),
            glucoseNoonBeforeValues = readingValues(gNoonBefore),
            glucoseNoonAfterValues = readingValues(gNoonAfter),
            glucoseNightBeforeValues = readingValues(gNightBefore),
            glucoseNightAfterValues = readingValues(gNightAfter),
            night3Values = readingValues(night3List),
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
        itemsFa = e.items.joinToString("، ") { item ->
            item.name.substringBefore(" (").trim()
        }.ifEmpty { e.label }.take(150),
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
