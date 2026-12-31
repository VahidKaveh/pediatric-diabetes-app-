package ir.ckar.diabetesapp.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/* Report statistics: pure functions over the family's real log
 * (port of 1.8.21 report-stats.ts). Nothing here invents data:
 * averages come only from recorded readings, coverage is stated
 * explicitly, and the HbA1c estimate appears only with enough
 * readings, labeled approximate. */

data class ReportReading(
    val value: Double,
    val atMs: Long,
    val label: String,
    val entryId: String,
    val kind: EntryKind,
)

fun ketoneResultFa(result: String): String =
    KetoneResult.fromWire(result)?.fa ?: result

/** Every measured reading exactly once. A same-value reading within
 *  20 minutes where at least one side is a meal entry is that one
 *  test counted once (standalone wins, meal slot label inherited).
 *  Context-only counts at its real measured-at time, or not at all.
 *  Implausible values, duplicate ids and unverified imports never
 *  enter statistics. */
fun extractReadings(entries: List<LogEntry>): List<ReportReading> {
    val raw = mutableListOf<ReportReading>()
    val seenIds = mutableSetOf<String>()
    for (e in entries) {
        val idKey = "${e.kind.wire}:${e.id}"
        if (!seenIds.add(idKey)) continue
        if (e.deletedAtMs != null) continue
        if (!e.trusted) continue
        when (e.kind) {
            EntryKind.GLUCOSE, EntryKind.MEAL -> {
                val g = e.glucose ?: continue
                if (!g.isFinite() || g < 20 || g > 800) continue
                /* test48: measured time always wins when known,
                   context-only or not. */
                val readingMs = e.glucoseMeasuredAtMs
                    ?: e.glucoseAgeMinutes?.let {
                        e.occurredAtMs - (it * 60000).toLong()
                    }
                    ?: if (e.isContextOnly) continue
                    else e.occurredAtMs
                raw += ReportReading(
                    value = g, atMs = readingMs, entryId = e.id,
                    kind = e.kind,
                    label = e.label.ifEmpty {
                        if (e.kind == EntryKind.MEAL) {
                            "قبل ${e.meal?.fa ?: "غذا"}"
                        } else ""
                    },
                )
            }
            EntryKind.HYPO -> {
                val seenHypo = mutableSetOf<String>()
                for (r in e.readings) {
                    if (r.glucose.isFinite() && r.glucose in 20.0..800.0) {
                        val key = "${r.glucose}:${r.atMs}"
                        if (!seenHypo.add(key)) continue
                        raw += ReportReading(
                            r.glucose, r.atMs, "افت قند", e.id,
                            EntryKind.HYPO,
                        )
                    }
                }
            }
            else -> Unit
        }
    }
    raw.sortBy { it.atMs }
    data class Anchored(val reading: ReportReading, val anchorMs: Long)
    val out = mutableListOf<Anchored>()
    for (r in raw) {
        var best = -1
        var bestDist = Long.MAX_VALUE
        out.forEachIndexed { i, k ->
            val dist = abs(k.anchorMs - r.atMs)
            val corrected = abs(k.reading.value - r.value) <= 2 &&
                dist <= 2 * 60000 &&
                (k.reading.kind == EntryKind.MEAL) !=
                    (r.kind == EntryKind.MEAL)
            if (k.reading.value != r.value && !corrected)
                return@forEachIndexed
            if (k.reading.kind != EntryKind.MEAL &&
                r.kind != EntryKind.MEAL && dist > 5 * 60000)
                return@forEachIndexed
            /* test48: meal-carried + standalone same value near
               in time = same fingerstick reused; two standalone
               same-value tests both count (kind check above). */
            if (dist <= 20 * 60000 && dist < bestDist) {
                best = i
                bestDist = dist
            }
        }
        if (best == -1) {
            out += Anchored(r, r.atMs)
        } else {
            val kept = out[best]
            val winner = if (kept.reading.value != r.value) {
                if (r.kind == EntryKind.MEAL) r else kept.reading
            } else if (kept.reading.kind == EntryKind.MEAL &&
                r.kind != EntryKind.MEAL
            ) r else kept.reading
            val loser = if (winner === r) kept.reading else r
            out[best] = Anchored(
                winner.copy(
                    label = if (winner.label.isNotEmpty() &&
                        winner.label != "دیگر"
                    ) winner.label else loser.label,
                ),
                kept.anchorMs,
            )
        }
    }
    return out.map { it.reading }.sortedBy { it.atMs }
}

/** Largest-remainder percents that always sum to 100. */
fun percentsSum100(counts: List<Int>): List<Int?> {
    val total = counts.sum()
    if (total == 0) return counts.map { null }
    val exact = counts.map { it.toDouble() / total * 100 }
    val base = exact.map { kotlin.math.floor(it).toInt() }.toMutableList()
    var rest = 100 - base.sum()
    val order = exact.indices.sortedByDescending {
        exact[it] - kotlin.math.floor(exact[it])
    }
    for (i in order) {
        if (rest <= 0) break
        base[i] += 1
        rest -= 1
    }
    return base
}

data class RangeBand(val label: String, val count: Int, val pct: Int?)
data class KetoneResultEntry(
    val atMs: Long, val result: String, val resultFa: String,
)
data class LabelAvg(val avg: Int?, val count: Int)
data class DailyStat(
    val dayKey: String, val labelFa: String, val avg: Int?,
    val count: Int, val rapid: Double, val basal: Double,
    val carbsG: Int,
)
data class HourStat(val hour: Int, val avg: Int?, val count: Int)
data class WeekdayStat(val dayFa: String, val avg: Int?, val count: Int)
data class Coverage(
    val daysWithReadings: Int, val daysTotal: Int,
    val pct: Int, val perDay: Double,
)
data class FatProteinEpisodeStat(
    val atMs: Long, val mealFa: String, val itemsFa: String,
    val fatG: Double?, val proteinG: Double?, val level: String,
    val tipDone: Boolean, val startGlucose: Double?,
    val lateGlucose: Double?, val lateMinutes: Int?,
    val lateRise: Double?, val lateHigh: Boolean,
)
data class FatProteinReport(
    val highMeals: Int, val unknownMeals: Int,
    val lateChecked: Int, val lateHigh: Int,
    val avgLateRise: Int?, val tipDoneMeals: Int,
    val episodes: List<FatProteinEpisodeStat>,
)

data class RangeStats(
    val fromMs: Long, val toMs: Long, val days: Int,
    val readings: List<ReportReading>,
    val avg: Int?, val median: Int?,
    val min: Double?, val max: Double?,
    val inRangePct: Int?, val belowPct: Int?, val abovePct: Int?,
    val hypoEvents: Int, val lowReadings: Int, val ketoneHighs: Int,
    val inRangeCount: Int, val below54Count: Int,
    val above250Count: Int,
    val below54Pct: Int?, val above250Pct: Int?,
    val bands: List<RangeBand>,
    val ketoneResults: List<KetoneResultEntry>,
    val sickDays: Int, val sickDayDates: List<String>,
    val pendingMeals: Int, val notInjectedMeals: Int,
    val unknownCarbsMeals: Int, val unverifiedCount: Int,
    val unknownInsulinEntries: Int,
    val labelAvg: Map<String, LabelAvg>,
    val totalCarbsG: Int, val rapidUnits: Double,
    val basalUnits: Double,
    val mealsCount: Int, val snacksCount: Int,
    val daily: List<DailyStat>,
    val hourPattern: List<HourStat>,
    val weekdayPattern: List<WeekdayStat>,
    val coverage: Coverage,
    val hba1cEstimate: Double?,
    val fatProtein: FatProteinReport,
    /** test48: doctor target 80-150, separate from the general
     *  70-180 band (75 and 165 are 100% in 70-180, 0% on target). */
    val doctorTargetCount: Int = 0,
    val doctorTargetPct: Int? = null,
)

private val WEEKDAYS_FA = listOf(
    "شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه",
)
private val EATEN = setOf("injected", "no_insulin")

fun rangeStats(
    entries: List<LogEntry>, fromMs: Long, toMs: Long,
    hypoThreshold: Double = DoctorDefaults.HYPO_THRESHOLD,
    ketoneThreshold: Double = DoctorDefaults.KETONE_THRESHOLD,
): RangeStats {
    val seenRangeIds = mutableSetOf<String>()
    val inRangeAll = entries.filter { e ->
        if (e.occurredAtMs !in fromMs until toMs) return@filter false
        seenRangeIds.add("${e.kind.wire}:${e.id}")
    }
    val inRange = inRangeAll.filter { it.deletedAtMs == null && it.trusted && !it.unconfirmedDraft }
    val readings = extractReadings(entries)
        .filter { it.atMs in fromMs until toMs }
    val values = readings.map { it.value }
    val avg = if (values.isNotEmpty()) {
        round(values.average()).toInt()
    } else null
    val sortedVals = values.sorted()
    val median = if (sortedVals.isNotEmpty()) {
        if (sortedVals.size % 2 == 1) {
            sortedVals[(sortedVals.size - 1) / 2].toInt()
        } else {
            round(
                (sortedVals[sortedVals.size / 2 - 1] +
                    sortedVals[sortedVals.size / 2]) / 2,
            ).toInt()
        }
    } else null
    val days = max(1, round((toMs - fromMs) / 86400000.0).toInt())

    /* Continuous bands: a decimal reading (69.5 / 180.5, e.g. from
       another phone) must land in exactly one band, never vanish
       from the counts while staying in the average. */
    val bandDefs: List<Pair<String, (Double) -> Boolean>> = listOf(
        "زیر ۵۴" to { v -> v < 54 },
        "۵۴ تا ۶۹" to { v -> v >= 54 && v < 70 },
        "۷۰ تا ۱۸۰" to { v -> v in 70.0..180.0 },
        "۱۸۱ تا ۲۵۰" to { v -> v > 180 && v <= 250 },
        "بالای ۲۵۰" to { v -> v > 250 },
    )
    val bandCounts = bandDefs.map { (_, f) -> values.count(f) }
    val bandPcts = percentsSum100(bandCounts)
    val bands = bandDefs.mapIndexed { i, (label, _) ->
        RangeBand(label, bandCounts[i], bandPcts[i])
    }
    val triPcts = percentsSum100(
        listOf(
            bandCounts[0] + bandCounts[1], bandCounts[2],
            bandCounts[3] + bandCounts[4],
        ),
    )

    val labelGroups = linkedMapOf(
        "ناشتا" to listOf("ناشتا / قبل صبحانه", "ناشتا", "قبل صبحانه"),
        "قبل غذا" to listOf("قبل ناهار", "قبل شام"),
        "قبل میان‌وعده" to listOf("قبل میان‌وعده"),
        "دو ساعت بعد غذا" to listOf("دو ساعت بعد غذا"),
        "دیررس بعد غذای چرب" to listOf("دیررس بعد غذای چرب"),
        "قبل خواب" to listOf("قبل خواب"),
        "۳ بامداد" to listOf("۳ بامداد", "چک شب"),
    )
    val knownLabels = labelGroups.values.flatten().toSet()
    val labelAvg = LinkedHashMap<String, LabelAvg>()
    for ((name, labels) in labelGroups) {
        val sel = readings.filter { it.label in labels }
        labelAvg[name] = LabelAvg(
            if (sel.isNotEmpty()) round(sel.map { it.value }
                .average()).toInt() else null,
            sel.size,
        )
    }
    val other = readings.filter { it.label !in knownLabels }
    labelAvg["سایر / بدون برچسب"] = LabelAvg(
        if (other.isNotEmpty()) round(other.map { it.value }
            .average()).toInt() else null,
        other.size,
    )

    var totalCarbsG = 0.0
    var rapidUnits = 0.0
    var basalUnits = 0.0
    var mealsCount = 0
    var snacksCount = 0
    var pendingMeals = 0
    var notInjectedMeals = 0
    var unknownCarbsMeals = 0
    var unknownInsulinEntries = 0
    val ketoneResults = mutableListOf<KetoneResultEntry>()
    val sickDaySet = mutableSetOf<String>()

    class DayAcc(val dayKey: String, val labelFa: String) {
        var sum = 0.0; var count = 0
        var rapid = 0.0; var basal = 0.0; var carbsG = 0.0
    }
    val dailyMap = LinkedHashMap<String, DayAcc>()
    fun dayOf(ms: Long): DayAcc {
        val key = tehranDayKey(ms)
        return dailyMap.getOrPut(key) {
            DayAcc(key, formatJalaliFa(ms))
        }
    }
    /* test48: every Tehran calendar day of the range appears,
       empty days included (23:30-01:30 spans two days). */
    var dayStart = tehranSlotMs(fromMs, 0)
    if (dayStart > fromMs) dayStart -= 86400000L
    while (dayStart < toMs) {
        dayOf(max(dayStart, fromMs))
        dayStart += 86400000L
    }
    for (r in readings) {
        val d = dayOf(r.atMs)
        d.sum += r.value
        d.count += 1
    }
    for (e in inRange) {
        val d = dayOf(e.occurredAtMs)
        val ketone = e.ketoneResult
        if (!ketone.isNullOrEmpty()) {
            val checkedMs = e.ketoneCheckedAtMs ?: e.occurredAtMs
            if (checkedMs in fromMs until toMs) {
                ketoneResults += KetoneResultEntry(
                    checkedMs, ketone, ketoneResultFa(ketone),
                )
            }
        }
        if (e.sickDay || e.symptoms.isNotEmpty() ||
            e.snackContext.illness
        ) {
            sickDaySet += tehranDayKey(e.occurredAtMs)
        }
        when (e.kind) {
            EntryKind.MEAL -> {
                when {
                    e.status == "pending" -> pendingMeals += 1
                    e.status == "not_injected" -> notInjectedMeals += 1
                    e.status in EATEN -> {
                        val fuRaw = e.foodUnits
                        if (e.hasUnknownCarbs || fuRaw == null) {
                            unknownCarbsMeals += 1
                        }
                        val fu = max(0.0, fuRaw ?: 0.0)
                        if (!e.isPostMealCorrection &&
                            e.correctionForEntryKey == null &&
                            !e.label.trim().startsWith("اصلاحی")) {
                            totalCarbsG += fu * 15
                            d.carbsG += fu * 15
                        }
                        if (!e.isPostMealCorrection &&
                            e.correctionForEntryKey == null &&
                            !e.label.trim().startsWith("اصلاحی")) {
                            if (e.meal == MealKey.SNACK) snacksCount += 1
                            else mealsCount += 1
                        }
                        if (e.status == "injected") {
                            val uRaw = e.actualUnits ?: e.finalUnits
                            if (uRaw == null) unknownInsulinEntries += 1
                            val u = max(0.0, uRaw ?: 0.0)
                            rapidUnits += u
                            d.rapid += u
                        }
                    }
                }
            }
            EntryKind.BASAL -> {
                /* Only a DONE basal was injected. A missed/pending
                   basal row carries the planned units; counting it
                   overstates the doctor report by a full day's basal. */
                if (e.status == "done") {
                    val uRaw = e.basalUnits
                    if (uRaw == null) unknownInsulinEntries += 1
                    val u = max(0.0, uRaw ?: 0.0)
                    basalUnits += u
                    d.basal += u
                }
            }
            else -> Unit
        }
    }
    /* Ketone checked inside the range, attached just outside it. */
    for (e in entries) {
        if (e.deletedAtMs != null || !e.trusted) continue
        if (e.occurredAtMs in fromMs until toMs) continue
        val ketone = e.ketoneResult
        val checkedMs = e.ketoneCheckedAtMs ?: continue
        if (!ketone.isNullOrEmpty() && checkedMs in fromMs until toMs &&
            ketoneResults.none {
                it.atMs == checkedMs && it.result == ketone
            }
        ) {
            ketoneResults += KetoneResultEntry(
                checkedMs, ketone, ketoneResultFa(ketone),
            )
        }
    }
    val daily = dailyMap.values
        .sortedBy { it.dayKey }
        .map { d ->
            DailyStat(
                dayKey = d.dayKey, labelFa = d.labelFa,
                avg = if (d.count > 0) round(d.sum / d.count).toInt()
                else null,
                count = d.count,
                rapid = round(d.rapid * 10) / 10,
                basal = round(d.basal * 10) / 10,
                carbsG = round(d.carbsG).toInt(),
            )
        }

    val hourPattern = (0..23).map { hour ->
        val sel = readings.filter {
            tehranParts(it.atMs).hour == hour
        }
        HourStat(
            hour,
            if (sel.isNotEmpty()) round(sel.map { it.value }
                .average()).toInt() else null,
            sel.size,
        )
    }
    val weekdayPattern = WEEKDAYS_FA.mapIndexed { i, day ->
        val sel = readings.filter { r ->
            val p = tehranParts(r.atMs)
            val utcDay = java.time.LocalDate.of(p.year, p.month, p.day)
                .dayOfWeek.value % 7 // Sunday=0
            (utcDay + 1) % 7 == i
        }
        WeekdayStat(
            day,
            if (sel.isNotEmpty()) round(sel.map { it.value }
                .average()).toInt() else null,
            sel.size,
        )
    }

    val allReadings = extractReadings(entries)
    var fpHigh = 0
    var fpUnknown = 0
    var fpTipDone = 0
    val highMeals = mutableListOf<LogEntry>()
    for (e in inRange) {
        if (e.kind != EntryKind.MEAL || e.status !in EATEN) continue
        val fp = e.fatProtein
        val high = fp?.high == true || e.snackContext.highFatProtein
        if ((fp?.unknownCount ?: 0) > 0) fpUnknown += 1
        if (!high) continue
        fpHigh += 1
        if ((fp?.tipDoneCount ?: 0) > 0) fpTipDone += 1
        highMeals += e
    }
    val usedLate = mutableSetOf<String>()
    val lateByMeal = mutableMapOf<String, ReportReading?>()
    fun claimLate(e: LogEntry) {
        val candidates = allReadings.filter { r ->
            r.entryId != e.id &&
                "${r.entryId}:${r.atMs}" !in usedLate &&
                r.atMs >= e.occurredAtMs + 180 * 60000 &&
                r.atMs <= e.occurredAtMs + 300 * 60000
        }
        val late = candidates.firstOrNull {
            it.label == "دیررس بعد غذای چرب"
        } ?: candidates.firstOrNull()
        if (late != null) usedLate += "${late.entryId}:${late.atMs}"
        lateByMeal[e.id] = late
    }
    highMeals.filter { it.glucose != null }.forEach(::claimLate)
    highMeals.filter { it.glucose == null }.forEach(::claimLate)
    val fpEpisodes = highMeals.map { e ->
        val fp = e.fatProtein
        val late = lateByMeal[e.id]
        val start = e.glucose
        FatProteinEpisodeStat(
            atMs = e.occurredAtMs, mealFa = e.meal?.fa ?: "غذا",
            itemsFa = e.items.map {
                it.description.ifEmpty { it.name }
            }.filter { it.isNotEmpty() }.joinToString("؛ "),
            fatG = fp?.knownFatG, proteinG = fp?.knownProteinG,
            level = fp?.level ?: "high",
            tipDone = (fp?.tipDoneCount ?: 0) > 0,
            startGlucose = start,
            lateGlucose = late?.value,
            lateMinutes = late?.let {
                round((it.atMs - e.occurredAtMs) / 60000.0).toInt()
            },
            lateRise = if (late != null && start != null) {
                late.value - start
            } else null,
            lateHigh = late != null && start != null &&
                late.value > 180 && late.value - start >= 30,
        )
    }
    val fpChecked = fpEpisodes.filter { it.lateGlucose != null }
    val fpRises = fpEpisodes.filter { it.lateRise != null }
    val fatProteinReport = FatProteinReport(
        highMeals = fpHigh, unknownMeals = fpUnknown,
        lateChecked = fpChecked.size,
        lateHigh = fpChecked.count { it.lateHigh },
        avgLateRise = if (fpRises.isNotEmpty()) {
            round(fpRises.sumOf { it.lateRise!! } / fpRises.size).toInt()
        } else null,
        tipDoneMeals = fpTipDone,
        episodes = fpEpisodes,
    )

    val doctorTargetCount = values.count { it in 80.0..150.0 }
    val daysWithReadings = daily.count { it.count > 0 }
    val spanDays = if (readings.size >= 2) {
        (readings.last().atMs - readings.first().atMs) / 86400000.0
    } else 0.0
    val coveragePct = min(
        100, round(daysWithReadings.toDouble() / days * 100).toInt(),
    )
    return RangeStats(
        fromMs = fromMs, toMs = toMs, days = days, readings = readings,
        avg = avg, median = median,
        min = values.minOrNull(), max = values.maxOrNull(),
        belowPct = triPcts[0], inRangePct = triPcts[1],
        abovePct = triPcts[2],
        hypoEvents = run {
            val lowTimes = readings.filter {
                it.value < hypoThreshold
            }.map { it.atMs }.sorted()
            var episodes = 0
            var lastLow = Long.MIN_VALUE / 2
            for (t in lowTimes) {
                if (t - lastLow > 2 * 3600000L) episodes++
                lastLow = t
            }
            episodes
        },
        lowReadings = values.count { it < hypoThreshold },
        ketoneHighs = ketoneResults.count { it.result in setOf("moderate", "large") },
        inRangeCount = bandCounts[2],
        below54Count = bandCounts[0], above250Count = bandCounts[4],
        below54Pct = bandPcts[0], above250Pct = bandPcts[4],
        bands = bands,
        ketoneResults = ketoneResults.sortedBy { it.atMs },
        sickDays = sickDaySet.size,
        sickDayDates = sickDaySet.sorted(),
        pendingMeals = pendingMeals,
        notInjectedMeals = notInjectedMeals,
        unknownCarbsMeals = unknownCarbsMeals,
        unknownInsulinEntries = unknownInsulinEntries,
        unverifiedCount = inRangeAll.count {
            it.deletedAtMs == null && !it.trusted
        },
        labelAvg = labelAvg,
        totalCarbsG = round(totalCarbsG).toInt(),
        rapidUnits = round(rapidUnits * 10) / 10,
        basalUnits = round(basalUnits * 10) / 10,
        mealsCount = mealsCount, snacksCount = snacksCount,
        daily = daily, hourPattern = hourPattern,
        weekdayPattern = weekdayPattern,
        coverage = Coverage(
            daysWithReadings = daysWithReadings,
            daysTotal = daily.size,
            pct = if (daily.isNotEmpty()) {
                min(100, round(
                    daysWithReadings.toDouble() / daily.size * 100,
                ).toInt())
            } else coveragePct,
            perDay = round(values.size.toDouble() / days * 10) / 10,
        ),
        doctorTargetCount = doctorTargetCount,
        doctorTargetPct = if (values.isNotEmpty()) {
            round(doctorTargetCount.toDouble() / values.size * 100)
                .toInt()
        } else null,
        /* eAG estimate only with enough, spread-out data. */
        hba1cEstimate = if (avg != null && values.size >= 30 &&
            spanDays >= 14 && coveragePct >= 50
        ) round(((avg + 46.7) / 28.7) * 10) / 10 else null,
        fatProtein = fatProteinReport,
    )
}

/* ---------- raw CSV export ---------- */

/** Entries as CSV (BOM + Persian header), formula-injection safe,
 *  duplicates removed, flags explicit. Pending/not-injected/context
 *  rows are labelled and never silently counted as eaten/injected. */
fun entriesCsv(entries: List<LogEntry>): String {
    fun esc(v: String): String {
        var s = v
        if (s.isNotEmpty() && s[0] in "=+-@\t\r") s = "'$s"
        return if (s.any { it in ",\"\n\r" }) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else s
    }
    fun numStr(v: Double?): String = when {
        v == null -> ""
        v == v.toLong().toDouble() -> v.toLong().toString()
        else -> v.toString()
    }
    val kindFa = mapOf(
        EntryKind.GLUCOSE to "قند", EntryKind.MEAL to "غذا و انسولین",
        EntryKind.BASAL to "انسولین پایه", EntryKind.HYPO to "افت قند",
        EntryKind.NOTE to "یادداشت",
    )
    val seen = mutableSetOf<String>()
    val unique = entries.filter { e ->
        val key = "${e.kind.wire}:${e.id}"
        val mut = e.clientMutationId?.let { "mut:$it" }
        if (key in seen || (mut != null && mut in seen)) {
            false
        } else {
            seen += key
            if (mut != null) seen += mut
            true
        }
    }
    val rows = unique.sortedBy { it.occurredAtMs }.map { e ->
        val items = e.items.map {
            it.description.ifEmpty { it.name }
        }.filter { it.isNotEmpty() }.joinToString("؛ ")
        val fu = e.foodUnits
        val fp = e.fatProtein
        val hypoReadings = if (e.kind == EntryKind.HYPO) {
            e.readings.map { it.glucose }
        } else emptyList()
        val hypoStart = hypoReadings.firstOrNull()
        val contextOnly = e.isContextOnly
        val eaten = e.deletedAtMs == null &&
            (e.kind != EntryKind.MEAL || e.status in EATEN) &&
            (e.kind != EntryKind.BASAL || e.status == "done")
        val flags = mutableListOf<String>()
        if (e.kind == EntryKind.MEAL && e.status == "pending") {
            flags += "تأییدنشده؛ در مجموع‌ها نیست"
        }
        if (e.kind == EntryKind.MEAL && e.status == "not_injected") {
            flags += "تزریق‌نشده؛ در مجموع‌ها نیست"
        }
        if (e.kind == EntryKind.BASAL && e.status != "done") {
            flags += "انسولین پایه زده نشده؛ در مجموع‌ها نیست"
        }
        if (contextOnly) flags += "قند قبلی؛ تست تازه نیست"
        if (e.hasUnknownCarbs) {
            flags += "کربوهیدرات نامعلوم دارد؛ مجموع کامل نیست"
        }
        if (e.unverifiedImport) flags += "وارداتی تأییدنشده؛ در آمار نیست"
        if (e.queueFailed) flags += "ارسال ناموفق؛ در آمار نیست"
        if (e.deletedAtMs != null) {
            flags += "حذف‌شده؛ در آمار و مجموع‌ها نیست"
        }
        val note = listOf(
            e.note,
            if (hypoReadings.size > 1) {
                "تست‌های افت: " +
                    hypoReadings.joinToString(" ← ") { numStr(it) }
            } else "",
            if (contextOnly && e.glucoseMeasuredAtMs != null) {
                "قند ${numStr(e.glucose)} ساعت " +
                    "${tehranTimeFa(e.glucoseMeasuredAtMs)} اندازه‌گیری شده بود"
            } else "",
            if (!eaten && fu != null) {
                "کربوهیدرات ثبت‌شده ${round(fu * 15).toInt()} گرم (تأییدنشده)"
            } else "",
        ).filter { it.isNotEmpty() }.joinToString("؛ ")
        val injectedRaw = when {
            e.kind == EntryKind.BASAL -> e.basalUnits
            e.status == "injected" -> e.actualUnits ?: e.finalUnits
            else -> null
        }
        val injectedUnits = if (eaten && injectedRaw != null) {
            numStr(max(0.0, injectedRaw))
        } else ""
        val suggestedUnits = if (e.kind == EntryKind.MEAL &&
            e.status != "injected"
        ) numStr(e.finalUnits) else ""
        listOf(
            formatJalaliFa(e.occurredAtMs),
            tehranDayKey(e.occurredAtMs),
            tehranTimeFa(e.occurredAtMs),
            kindFa[e.kind] ?: e.kind.wire,
            e.label.ifEmpty {
                if (e.kind == EntryKind.MEAL) e.meal?.fa ?: "غذا" else ""
            },
            if (contextOnly) "" else numStr(
                e.glucose ?: hypoStart ?: e.finalGlucose,
            ),
            if (e.kind == EntryKind.HYPO) numStr(
                e.finalGlucose ?: hypoReadings.lastOrNull(),
            ) else "",
            if (eaten && fu != null) {
                numStr(round(max(0.0, fu) * 15 * 10) / 10)
            } else "",
            if (eaten && fu != null) numStr(max(0.0, fu)) else "",
            injectedUnits,
            suggestedUnits,
            e.status,
            items,
            numStr(fp?.knownFatG),
            numStr(fp?.knownProteinG),
            fp?.level ?: "",
            if ((fp?.tipDoneCount ?: 0) > 0) "انجام شد" else "",
            e.ketoneResult?.let { ketoneResultFa(it) } ?: "",
            if (e.sickDay || e.symptoms.isNotEmpty()) {
                (listOf("بیمار") + e.symptoms).joinToString("؛ ")
            } else "",
            flags.joinToString("؛ "),
            note,
        ).joinToString(",") { esc(it) }
    }
    return "\uFEFF" + (
        listOf(
            "تاریخ شمسی,تاریخ میلادی,ساعت تهران,نوع,برچسب/وعده,قند," +
                "قند پایان افت,کربوهیدرات گرم,واحد غذا,انسولین تزریق‌شده " +
                "واحد,انسولین پیشنهادشده واحد,وضعیت,غذاها,چربی گرم," +
                "پروتئین گرم,سطح اثر دیررس,پیشنهاد عملی,نتیجه کتون," +
                "بیماری/علامت‌ها,پرچم‌ها,یادداشت",
        ) + rows
        ).joinToString("\n")
}
