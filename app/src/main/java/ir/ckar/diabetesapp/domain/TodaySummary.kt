package ir.ckar.diabetesapp.domain

data class TodaySummary(
    val glucoseLinesFa: List<String>,
    val foodLinesFa: List<String>,
    val injectionLinesFa: List<String>,
    val injectionWarningFa: String?,
)

fun todaySummary(entries: List<LogEntry>, nowMs: Long): TodaySummary {
    val today = tehranDayKey(nowMs)
    val rows = entries.filter {
        it.trusted && it.deletedAtMs == null &&
            tehranDayKey(it.occurredAtMs) == today
    }.sortedBy { it.occurredAtMs }
    /* One fingerstick, one line: the same value within 20 minutes
       on a glucose row and a meal/correction row is one reading;
       the glucose row's own label wins. */
    val glucoseRows = mutableListOf<LogEntry>()
    for (e in rows.filter {
        !it.unconfirmedDraft && it.status != "pending" &&
            it.glucose != null && !it.isContextOnly &&
            (it.kind == EntryKind.GLUCOSE || it.kind == EntryKind.MEAL)
    }) {
        val dupIdx = glucoseRows.indexOfFirst { prev ->
            prev.glucose == e.glucose &&
                kotlin.math.abs(e.occurredAtMs - prev.occurredAtMs) <=
                20 * 60000 &&
                (prev.kind == EntryKind.MEAL || e.kind == EntryKind.MEAL)
        }
        if (dupIdx < 0) glucoseRows += e
        else if (glucoseRows[dupIdx].kind == EntryKind.MEAL &&
            e.kind == EntryKind.GLUCOSE
        ) glucoseRows[dupIdx] = e
    }
    val glucose = glucoseRows.map {
        "ساعت ${tehranTimeFa(it.occurredAtMs)} — قند ${faNum(it.glucose!!)}" +
            if (it.label.isNotBlank()) " (${it.label})" else ""
    }
    val foods = rows.filter {
        it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
            !it.unconfirmedDraft &&
            it.status in listOf("injected", "no_insulin", "not_injected")
    }.map { e ->
        val names = e.items.joinToString("، ") { it.name }
            .ifBlank { e.meal?.fa ?: "خوراکی" }
        "ساعت ${tehranTimeFa(e.occurredAtMs)} — ${e.meal?.fa ?: "غذا"}: $names" +
            (e.foodUnits?.let { " (${faNum(it, 1)} واحد غذا)" } ?: "")
    }
    val rapid = rows.filter {
        it.kind == EntryKind.MEAL && it.status == "injected" &&
            ((it.actualUnits ?: it.finalUnits ?: 0.0) > 0)
    }
    val injections = (rapid.map {
        it.occurredAtMs to "ساعت ${tehranTimeFa(it.occurredAtMs)} — نوورپید " +
            "${faNum(it.actualUnits ?: it.finalUnits ?: 0.0)} واحد" +
            if (it.isPostMealCorrection) " (اصلاحی)" else ""
    } + rows.filter { it.kind == EntryKind.BASAL && it.status == "done" }
        .map {
            it.occurredAtMs to "ساعت ${tehranTimeFa(it.occurredAtMs)} — لانتوس " +
                "${faNum(it.basalUnits ?: 0.0)} واحد"
        }).sortedBy { it.first }.map { it.second }
    /* Rolling window, not calendar day: 23:30 + 00:30 is still two
       rapids an hour apart. The doctor-ordered two-hour correction
       (90-150 min after its meal) is exempt; other close pairs warn. */
    val rolling = entries.filter {
        it.trusted && it.deletedAtMs == null &&
            it.kind == EntryKind.MEAL && it.status == "injected" &&
            ((it.actualUnits ?: it.finalUnits ?: 0.0) > 0) &&
            it.occurredAtMs <= nowMs + 5 * 60000 &&
            it.occurredAtMs >= nowMs - 24 * 3600000
    }.sortedBy { it.occurredAtMs }
    /* test28: only the LATEST pair, and only while that insulin
       is still active. An afternoon pair must not warn all night
       after later entries (witnessed 22:13). */
    var warning: String? = null
    if (rolling.size >= 2) {
        val prev = rolling[rolling.size - 2]
        val cur = rolling.last()
        val gap = (cur.occurredAtMs - prev.occurredAtMs) / 60000
        val orderedCorrection = cur.isPostMealCorrection &&
            !prev.isPostMealCorrection && gap in 90..150
        if (gap in 0 until 120 && !orderedCorrection &&
            nowMs - cur.occurredAtMs in 0..180 * 60000L
        ) {
            warning = "دو نوورپید با فاصله ${faNum(gap.toDouble())} دقیقه زده شده " +
                "(ساعت ${tehranTimeFa(prev.occurredAtMs)} و " +
                "${tehranTimeFa(cur.occurredAtMs)}). انسولین قبلی هنوز اثر دارد؛ " +
                "برای تزریق بعدی اول با برنامه حساب کن."
        }
    }
    if (warning == null && rows.any {
            it.kind == EntryKind.MEAL && it.status == "pending"
        }
    ) warning = "یک انسولین هنوز تأیید نشده؛ اول بگو زده شده یا نه."
    return TodaySummary(glucose, foods, injections, warning)
}
