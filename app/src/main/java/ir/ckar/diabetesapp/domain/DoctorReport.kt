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
    /* test48: keep the empty side visible («— / ۲»), so an
       after-only correction never reads as a before dose. */
    if (before == null && after == null) "—"
    else listOf(before, after).joinToString(" / ") {
        it?.let { v -> faNumTrim(v) } ?: "—"
    }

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
        /* Generic role words only — no real family names in
           source; a clause naming who acted is internal. */
        "مادر", "پدر", "کودک",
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
            if (!isClinical) continue
            val clean = displayDatesFa(clause,
                tehranParts(e.occurredAtMs).year)
                .replace(Regex("\\(entry[^)]*\\)"), "")
                .replace(Regex("\\s+"), " ").trim()
                .take(45)
            if (clean.length < 4) continue
            // Skip near-duplicates (same first words).
            val head = clean.take(24)
            if (out.any { it.take(24) == head }) continue
            out += clean
        }
    }
    /* test48: important clinical events (vomiting, ketones,
       fever, illness, hypo) are never the ones dropped by the
       cap; they sort first, cap is 3 short clauses. */
    val important = listOf(
        "استفراغ", "کتون", "تب", "بیماری", "افت قند", "بستری",
    )
    return out.sortedByDescending { clause ->
        important.any { clause.contains(it) }
    }.take(3)
}

private fun tehranHour(ms: Long): Int =
    java.time.Instant.ofEpochMilli(ms).atZone(TEHRAN_ZONE).hour

fun doctorTableRows(
    logs: List<LogEntry>, fromMs: Long, toMs: Long,
): List<DoctorTableRow> {
    /* test48: a pending meal's real glucose still belongs in the
       table (its dose does not — givenUnits stays injected-only),
       and a reading belongs to its MEASURED day/range even when
       the carrying meal was saved after midnight / range end. */
    fun measuredMs(e: LogEntry): Long? = e.glucoseMeasuredAtMs
        ?: e.glucoseAgeMinutes?.let {
            e.occurredAtMs - (it * 60000).toLong()
        }
        ?: if (e.isContextOnly) null else e.occurredAtMs
    val usable = logs.distinctBy { "${it.kind}:${it.key}" }.filter { e ->
        e.deletedAtMs == null && e.trusted && !e.unconfirmedDraft &&
            (e.occurredAtMs in fromMs..toMs ||
                measuredMs(e)?.let { it in fromMs..toMs } == true ||
                e.readings.any { it.atMs in fromMs..toMs })
    }.sortedBy { it.occurredAtMs }
    val days = usable.flatMap { e ->
        listOfNotNull(
            tehranDayKey(e.occurredAtMs).takeIf {
                e.occurredAtMs in fromMs..toMs
            },
            measuredMs(e)?.takeIf { it in fromMs..toMs }
                ?.let { tehranDayKey(it) },
        ) + e.readings.filter { it.atMs in fromMs..toMs }
            .map { tehranDayKey(it.atMs) }
    }.toSortedSet()
    return days.map { day ->
        val dayLogs = usable.filter { e ->
            tehranDayKey(e.occurredAtMs) == day ||
                measuredMs(e)?.let { tehranDayKey(it) } == day ||
                e.readings.any { tehranDayKey(it.atMs) == day }
        }
        val occurredDayLogs = dayLogs.filter {
            tehranDayKey(it.occurredAtMs) == day &&
                it.occurredAtMs in fromMs..toMs
        }
        fun meal(key: MealKey) = occurredDayLogs.filter {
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
        /* test48: hypo-event readings (64 at 03:00, 89 retest)
           enter at their real times even with no top-level
           glucose; dedupe is by identity / same measured minute
           reuse only — independent same-value tests both show. */
        val rawReadings = (dayLogs.mapNotNull { e ->
            val atMs = measuredMs(e)
            if (e.glucose != null && e.glucose.isFinite() && atMs != null &&
                tehranDayKey(atMs) == day && atMs in fromMs..toMs &&
                (e.kind == EntryKind.GLUCOSE || e.kind == EntryKind.MEAL ||
                    e.kind == EntryKind.HYPO))
                Reading(atMs, e.glucose, e.key, e.label, e.meal) else null
        } + dayLogs.flatMap { e ->
            e.readings.filter {
                it.glucose.isFinite() &&
                    tehranDayKey(it.atMs) == day &&
                    it.atMs in fromMs..toMs
            }.map { r ->
                Reading(
                    r.atMs, r.glucose, "${e.key}@${r.atMs}",
                    e.label.ifBlank { "افت قند" }, null,
                )
            }
        }).distinctBy { Triple(it.key, it.atMs, it.value) }
            .sortedBy { it.atMs }
        val readings = mutableListOf<Reading>()
        for (r in rawReadings) {
            val dupIdx = readings.indexOfFirst { kept ->
                val dt = kotlin.math.abs(kept.atMs - r.atMs)
                val sameValue = kept.value == r.value
                val correctedValue = kotlin.math.abs(kept.value - r.value) <= 2 &&
                    dt <= 2 * 60_000L &&
                    (kept.meal == null) != (r.meal == null)
                sameValue && (
                    dt <= 5 * 60_000L ||
                    /* test53 live check: a snack reusing the
                       two-hour fingerstick 7 min later (no age
                       recorded) is the same reading; two
                       standalone rows stay independent. */
                    (dt <= 20 * 60_000L &&
                        (kept.meal != null || r.meal != null))
                ) || correctedValue
            }
            if (dupIdx < 0) readings += r
            else if (readings[dupIdx].meal == null && r.meal != null) {
                /* Meal-carried identity wins: the reading is the
                   before-meal value of that meal. A corrected
                   value carried by the dose (317) also wins over
                   the superseded standalone row (318). */
                val kept = readings[dupIdx]
                readings[dupIdx] = r.copy(
                    label = when {
                        kept.label.contains("دو ساعت بعد") ->
                            kept.label
                        r.label.isBlank() -> kept.label
                        else -> r.label
                    },
                )
            }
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
                r.meal == key && dayLogs.firstOrNull {
                    it.key == r.key
                }?.isPostMealCorrection != true &&
                    (mealAt == null || mealAt - r.atMs in 0..180 * 60_000L) ||
                (r.label.trim() in labels &&
                    (mealAt == null || mealAt - r.atMs in 0..180 * 60_000L))
            })
        }
        fun glucoseAfter(key: MealKey): List<Reading> {
            val mealAt = meal(key).firstOrNull()?.occurredAtMs ?: run {
                // Meal itself missing but a labelled two-hour test
                // exists: attribute by Tehran time of day.
                return take(readings.filter { r ->
                    r.label.contains("دو ساعت بعد") &&
                        when (key) {
                            MealKey.BREAKFAST -> tehranHour(r.atMs) in 10..12
                            MealKey.LUNCH -> tehranHour(r.atMs) in 13..17
                            MealKey.DINNER -> tehranHour(r.atMs) in 21..23
                            else -> false
                        }
                })
            }
            val nextMainAt = occurredDayLogs.filter {
                it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
                    it.meal != MealKey.SNACK && it.occurredAtMs > mealAt
            }.minOfOrNull { it.occurredAtMs } ?: Long.MAX_VALUE
            /* S54-06: the after-meal cell is the two-hour check
               only, 90..150 min after the meal (same window as
               titration). Earlier/later readings — bedtime check
               included — are not silently relabelled two-hour;
               they fall through to «قندهای دیگر» in the notes. */
            return take(readings.filter { r ->
                r.atMs > mealAt && r.atMs < nextMainAt &&
                    (!r.label.trim().startsWith("قبل") ||
                        r.label.trim() == "قبل خواب") &&
                    r.atMs - mealAt in 90 * 60_000L..150 * 60_000L
            })
        }
        /* test48: each correction is attributed EXACTLY once —
           to its linked meal, else to the latest main meal before
           it within 4 h. Breakfast 09:00 + lunch 12:00 + one 2u
           correction 12:30 is noon-after only, never also
           morning rapid. Unlinked/orphan corrections fall to the
           «انسولین دیگر» note. */
        val assignedCorrections: Map<MealKey, List<LogEntry>> = run {
            val byKey = mutableMapOf<MealKey, MutableList<LogEntry>>()
            val mainMeals = listOf(
                MealKey.BREAKFAST, MealKey.LUNCH, MealKey.DINNER,
            ).flatMap { k -> meal(k).map { k to it } }
            for (c in occurredDayLogs.filter {
                it.isPostMealCorrection && givenUnits(it) != null
            }) {
                val linked = mainMeals.firstOrNull { (_, m) ->
                    c.correctionForEntryKey != null &&
                        c.correctionForEntryKey == m.key
                }
                val owner = linked?.first ?: mainMeals
                    .filter { (_, m) ->
                        c.occurredAtMs > m.occurredAtMs &&
                            c.occurredAtMs - m.occurredAtMs <=
                            4 * 3600_000L
                    }
                    .maxByOrNull { it.second.occurredAtMs }?.first
                if (owner != null) {
                    byKey.getOrPut(owner) { mutableListOf() } += c
                }
            }
            byKey
        }
        fun correctionEntries(key: MealKey): List<LogEntry> =
            assignedCorrections[key].orEmpty()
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
        val basalEntries = occurredDayLogs.filter {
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
        val correctionKeys = assignedCorrections.values
            .flatten().map { it.key }.toSet()
        val extraInsulinFa = occurredDayLogs.filter { e ->
            e.key !in mainMealKeys && e.key !in correctionKeys &&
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
        /* Structured insulin/reading notes are never silently
           cut; if the cap ever bites it is marked. */
        /* S54-15: a reduced basal must explain itself in the
           report; a missed basal is a clinical fact, not an
           empty row. */
        val basalReducedFa = basalEntries
            .filter { it.basalReducedForLowGlucose }
            .joinToString("، ") { e ->
                "پایه به‌خاطر قند پایین" +
                    (e.basalLowGlucose?.let { " (${faNum(it)})" }
                        ?: "") +
                    " کمتر شد: ${faNumTrim(e.basalUnits!!)} واحد"
            }
        val basalMissedFa = if (basalEntries.isEmpty() &&
            occurredDayLogs.any {
                it.kind == EntryKind.BASAL && it.status == "missed"
            }
        ) "پایه زده نشد" else ""
        val structuredNotes = listOf(
            basalReducedFa, basalMissedFa, extraInsulinFa, extraFa,
        ).filter { it.isNotBlank() }.distinct()
        val clinicalNotes = compactClinicalNotes(occurredDayLogs)
            .filter { it !in structuredNotes }
        val notesFull = (structuredNotes + clinicalNotes)
            .joinToString("؛ ")
        val notes = if (notesFull.length <= 420) notesFull
        else structuredNotes.joinToString("؛ ") +
            if (clinicalNotes.isEmpty()) "" else
                "؛ " + clinicalNotes.first()
        DoctorTableRow(
            dateFa = formatJalaliFa(
                occurredDayLogs.firstOrNull()?.occurredAtMs
                    ?: readings.firstOrNull()?.atMs
                    ?: dayLogs.first().occurredAtMs,
            ),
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
    }.filter { r ->
        /* S54-15: a day carrying only an internal/note row must
           not print as a blank doctor-table row; when every day
           is blank the empty-branch text is shown instead. */
        r.basalMorning != null || r.rapidMorning != null ||
            r.insulinNoonBefore != null ||
            r.insulinNoonAfter != null ||
            r.insulinNightBefore != null ||
            r.insulinNightAfter != null ||
            r.glucoseMorningBefore.isNotEmpty() ||
            r.glucoseMorningAfter.isNotEmpty() ||
            r.glucoseNoonBefore.isNotEmpty() ||
            r.glucoseNoonAfter.isNotEmpty() ||
            r.glucoseNightBefore.isNotEmpty() ||
            r.glucoseNightAfter.isNotEmpty() ||
            r.night3Readings.isNotEmpty() ||
            r.noteFa.isNotBlank()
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
        night3Fa = if (r.night3Values.isNotEmpty()) {
            r.night3Values.joinToString("، ") {
                "${faNum(it.value)} ساعت ${it.timeFa}"
            }
        } else r.night3?.let { faNum(it) } ?: "—",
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
): List<FoodReportRow> = logs.distinctBy { "${it.kind}:${it.key}" }.filter {
    !it.unconfirmedDraft &&
    it.deletedAtMs == null && it.trusted &&
        it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
        it.correctionForEntryKey == null &&
        !it.label.trim().startsWith("اصلاحی") &&
        it.status in setOf("injected", "no_insulin") &&
        it.occurredAtMs in fromMs..toMs
}.sortedBy { it.occurredAtMs }.map { e ->
    FoodReportRow(
        dateTimeFa = "${formatJalaliFa(e.occurredAtMs)} " +
            tehranTimeFa(e.occurredAtMs),
        mealFa = (e.meal?.fa ?: "") +
            if (e.status == "pending") " (در انتظار تأیید)" else "",
        itemsFa = e.items.joinToString("، ") { item ->
            item.name.substringBefore(" (").trim()
        }.ifEmpty { e.label }.take(150),
        foodUnits = e.foodUnits?.takeIf { it.isFinite() },
        carbsG = e.foodUnits?.takeIf { it.isFinite() }?.times(15),
        glucose = e.glucose?.takeIf { it.isFinite() },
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
