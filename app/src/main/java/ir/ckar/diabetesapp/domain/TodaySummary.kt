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
    val glucose = rows.filter {
        it.glucose != null && !it.isContextOnly &&
            (it.kind == EntryKind.GLUCOSE || it.kind == EntryKind.MEAL)
    }.distinctBy { "${it.occurredAtMs}:${it.glucose}" }
        .map {
            "ساعت ${tehranTimeFa(it.occurredAtMs)} — قند ${faNum(it.glucose!!)}" +
                if (it.label.isNotBlank()) " (${it.label})" else ""
        }
    val foods = rows.filter {
        it.kind == EntryKind.MEAL && !it.isPostMealCorrection &&
            it.status in listOf("injected", "no_insulin", "not_injected", "pending")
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
    var warning: String? = null
    for (i in 1 until rapid.size) {
        val gap = (rapid[i].occurredAtMs - rapid[i - 1].occurredAtMs) / 60000
        if (gap in 0 until 120) {
            warning = "هشدار: دو نوورپید با فاصله ${faNum(gap.toDouble())} دقیقه زده شده " +
                "(ساعت ${tehranTimeFa(rapid[i - 1].occurredAtMs)} و " +
                "${tehranTimeFa(rapid[i].occurredAtMs)}). انسولین قبلی هنوز اثر دارد؛ " +
                "بدون دستور روشن دوباره نزن."
            break
        }
    }
    if (warning == null && rows.any {
            it.kind == EntryKind.MEAL && it.status == "pending"
        }
    ) warning = "یک انسولین هنوز تأیید نشده؛ اول بگو زده شده یا نه."
    return TodaySummary(glucose, foods, injections, warning)
}
