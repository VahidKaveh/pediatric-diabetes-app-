package ir.ckar.diabetesapp.domain

data class TodaySummary(
    val glucoseLinesFa: List<String>,
    val foodLinesFa: List<String>,
    val injectionLinesFa: List<String>,
    val injectionWarningFa: String?,
)

fun todaySummary(
    entries: List<LogEntry>, nowMs: Long,
    insulinDurationHours: Double = 4.0,
): TodaySummary {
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
    /* test28/test38 warning lifecycle — the spacing card lives
       ONLY while the overlap still matters for the next dose:
       latest pair closer than 120 min, second injection at most
       120 min ago, and the FIRST dose still meaningfully active
       (>= 0.5u quadratic). It ends when that effect fades, when
       2 h pass after the second injection (the next decision
       point, whose own logic accounts for overlap), or when a
       correction decision / two-hour check after the pair
       supersedes it. Witnessed stale at 15:34 for an 11:47 +
       13:16 pair whose first dose had ~0.02u left. */
    var warning: String? = null
    if (rolling.size >= 2) {
        val prev = rolling[rolling.size - 2]
        val cur = rolling.last()
        val gap = (cur.occurredAtMs - prev.occurredAtMs) / 60000
        val orderedCorrection = cur.isPostMealCorrection &&
            !prev.isPostMealCorrection && gap in 90..150
        val prevActive = quadraticActiveInsulin(
            prev.actualUnits ?: prev.finalUnits ?: 0.0,
            (nowMs - prev.occurredAtMs) / 60000.0,
            insulinDurationHours,
        )
        /* Review round 2: judge the pair's summed active insulin,
           not only the first dose — a small first dose must not end
           the card while the second is still strongly active. */
        val pairActive = prevActive + quadraticActiveInsulin(
            cur.actualUnits ?: cur.finalUnits ?: 0.0,
            (nowMs - cur.occurredAtMs) / 60000.0,
            insulinDurationHours,
        )
        val superseded = entries.any { e ->
            e.trusted && e.deletedAtMs == null && e.key != cur.key &&
                e.occurredAtMs > cur.occurredAtMs &&
                e.occurredAtMs <= nowMs + 5 * 60000L &&
                ((e.kind == EntryKind.MEAL &&
                    (e.isPostMealCorrection ||
                        e.dosePurpose ==
                        LogEntry.STANDALONE_CORRECTION_PURPOSE) &&
                    e.status in listOf(
                        "pending", "injected", "not_injected",
                    )) ||
                    (e.kind == EntryKind.GLUCOSE &&
                        e.label == "دو ساعت بعد غذا"))
        }
        if (gap in 0..120 && !orderedCorrection &&
            nowMs - cur.occurredAtMs in 0..120 * 60000L &&
            pairActive >= 0.5 && !superseded
        ) {
            warning = "دو نوورپید با فاصله ${faNum(gap.toDouble())} دقیقه زده شده " +
                "(ساعت ${tehranTimeFa(prev.occurredAtMs)} و " +
                "${tehranTimeFa(cur.occurredAtMs)}). انسولین قبلی هنوز اثر دارد " +
                "(حدود ${faNum(prevActive, 1)} واحد)؛ " +
                "برای تزریق بعدی اول با برنامه حساب کن. " +
                "این کارت وقتی اثرش کم شود خودش پاک می‌شود."
        }
    }
    /* A pending correction already has its own «هنوز تزریق نشده»
       card; repeating it here as the spacing card is the duplicate
       witnessed on the dose page. Plain pending meals keep it. */
    if (warning == null && rows.any {
            it.kind == EntryKind.MEAL && it.status == "pending" &&
                !it.isPostMealCorrection &&
                it.dosePurpose != LogEntry.STANDALONE_CORRECTION_PURPOSE
        }
    ) warning = "یک انسولین هنوز تأیید نشده؛ اول بگو زده شده یا نه."
    return TodaySummary(glucose, foods, injections, warning)
}

/**
 * test38 duplicate-dose warning lifecycle for a pending dose.
 * A doctor-ordered two-hour post-meal correction is EXPECTED
 * 90-150 min after its meal, inside the duplicate window: the
 * meal dose (and any earlier overlapping dose the correction
 * already accounted for) must not raise a duplicate alarm or
 * demand a reason. Only another rapid AFTER that meal, inside
 * the window, warns. Other pending doses keep the plain
 * duplicate-window rule.
 */
fun pendingDuplicateWarning(
    pending: LogEntry, entries: List<LogEntry>, duplicateHours: Double,
): Boolean {
    val pendingUnits = pending.actualUnits ?: pending.finalUnits ?: 0.0
    if (pending.kind != EntryKind.MEAL || pendingUnits <= 0) return false
    val windowMs = (duplicateHours * 3600000).toLong()
    if (windowMs <= 0) return false
    val mealAtMs = if (pending.isPostMealCorrection) {
        entries.firstOrNull { it.key == pending.correctionForEntryKey }
            ?.occurredAtMs ?: pending.previousRapidAtMs
    } else null
    return entries.any { e ->
        e.trusted && e.deletedAtMs == null && e.key != pending.key &&
            e.kind == EntryKind.MEAL && e.status == "injected" &&
            ((e.actualUnits ?: e.finalUnits ?: 0.0) > 0) &&
            /* test42: the server window is absolute — a rapid
               stamped after this pending dose (manual time moved
               it earlier, or another phone logged later) also
               refuses without a reason. */
            kotlin.math.abs(pending.occurredAtMs - e.occurredAtMs) <
                windowMs &&
            (mealAtMs == null || e.occurredAtMs > mealAtMs)
    }
}
