package ir.ckar.diabetesapp.domain

import kotlin.math.abs

/*
 * Pure domain conflict detector for concurrent multi-device entries (Phase 8).
 *
 * Never deletes or alters any medical record and never changes dose math.
 * Surfaces a short, plain Persian message when two phones recorded
 * conflicting or duplicate entries near the same time so parents can
 * review the shared log cleanly.
 */

enum class SyncConflictKind {
    REMOTE_EDIT_CONFLICT,
    DUPLICATE_BASAL,
    DUPLICATE_MEAL_INJECTION,
    DUPLICATE_CORRECTION,
    CONFLICTING_GLUCOSE,
}

data class SyncConflict(
    val kind: SyncConflictKind,
    val titleFa: String,
    val messageFa: String,
    val entryKeys: List<String> = emptyList(),
)

/**
 * test64: the server copy already resolved this meal (injected,
 * no-insulin, or explicitly not injected) while this phone still
 * holds it open (pending / not_injected) with a queued or parked
 * edit. The recorded resolution stands: the phone adopts the
 * server copy and drops its stale queue item instead of nagging
 * «معلوم نیست تزریق شده یا نه» forever. A local edit that itself
 * carries a resolution (injected with a different dose) is NOT
 * superseded — that stays a real conflict for the parents.
 */
fun serverResolutionSupersedesLocal(
    localStatus: String,
    serverStatus: String,
    localActualUnits: Double? = null,
    serverActualUnits: Double? = null,
): Boolean {
    /* The local queued confirm
       itself says injected with the SAME dose the server
       already recorded — the same fact, not a conflict. Adopt
       the server copy and drop the stale queue item so the
       unsaved card clears on sync. A different dose stays a
       real conflict for the parents. */
    if (localStatus == "injected" &&
        serverStatus == "injected"
    ) {
        return localActualUnits != null &&
            serverActualUnits != null &&
            localActualUnits == serverActualUnits
    }
    if (localStatus == "no_insulin" &&
        serverStatus == "no_insulin"
    ) return true
    val localOpen = localStatus == "pending" ||
        localStatus == "not_injected"
    if (!localOpen) return false
    return serverStatus == "injected" ||
        serverStatus == "no_insulin" ||
        (serverStatus == "not_injected" &&
            localStatus == "pending")
}

private const val NEAR_MEAL_MS = 15 * 60_000L
private const val NEAR_GLUCOSE_MS = 5 * 60_000L
private const val GLUCOSE_DIFF_MGDL = 15.0
private const val LOOKBACK_MS = 24 * 3600_000L

/**
 * Inspect recent active entries and report any concurrent conflicts.
 * Identical records (same [LogEntry.key]) are never flagged.
 */
fun detectSyncConflicts(
    entries: List<LogEntry>,
    nowMs: Long,
    remoteEditConflictCount: Int = 0,
): List<SyncConflict> {
    val conflicts = mutableListOf<SyncConflict>()
    if (remoteEditConflictCount > 0) {
        conflicts += SyncConflict(
            kind = SyncConflictKind.REMOTE_EDIT_CONFLICT,
            titleFa = "تعارض در ویرایش ثبت",
            messageFa = "یک ثبت هم‌زمان روی دو گوشی عوض شده. دفتر رو ببین و نسخه درست رو نگه دار.",
        )
    }

    val active = entries.filter {
        it.deletedAtMs == null && it.trusted &&
            (nowMs - it.occurredAtMs) in -3_600_000L..LOOKBACK_MS
    }
    val today = tehranDayKey(nowMs)

    // 1. Two basal doses marked done on the same Tehran day
    val basalToday = active
        .filter {
            it.kind == EntryKind.BASAL && it.status == "done" &&
                tehranDayKey(it.occurredAtMs) == today
        }
        .distinctBy { it.key }
    if (basalToday.size >= 2) {
        conflicts += SyncConflict(
            kind = SyncConflictKind.DUPLICATE_BASAL,
            titleFa = "دو انسولین پایه امروز",
            messageFa = "دو انسولین پایه برای امروز ثبت شده. دفتر رو بررسی کن تا دوز تکراری نمونه.",
            entryKeys = basalToday.map { it.key },
        )
    }

    // 2. Two injected meal doses within 15 minutes (excluding explicit correction doses)
    val injectedMeals = active
        .filter {
            it.kind == EntryKind.MEAL && it.status == "injected" &&
                !it.isPostMealCorrection
        }
        .distinctBy { it.key }
        .sortedBy { it.occurredAtMs }
    for (i in 1 until injectedMeals.size) {
        val prev = injectedMeals[i - 1]
        val cur = injectedMeals[i]
        if (abs(cur.occurredAtMs - prev.occurredAtMs) <= NEAR_MEAL_MS) {
            conflicts += SyncConflict(
                kind = SyncConflictKind.DUPLICATE_MEAL_INJECTION,
                titleFa = "دو تزریق نزدیک به هم",
                messageFa = "دو تزریق نزدیک به هم روی گوشی‌ها ثبت شده. دفتر رو بررسی کن.",
                entryKeys = listOf(prev.key, cur.key),
            )
            break
        }
    }

    // 2b. test48: two injected CORRECTIONS for the same meal /
    // same reading are their own conflict — excluding corrections
    // from the meal-injection check must not hide a double dose.
    val corrections = active
        .filter {
            it.kind == EntryKind.MEAL && it.status == "injected" &&
                it.isPostMealCorrection &&
                ((it.actualUnits ?: it.finalUnits ?: 0.0) > 0)
        }
        .distinctBy { it.key }
        .sortedBy { it.occurredAtMs }
    correctionLoop@ for (i in corrections.indices) {
        for (j in i + 1 until corrections.size) {
            val a = corrections[i]
            val b = corrections[j]
            val sameMeal = a.correctionForEntryKey != null &&
                a.correctionForEntryKey == b.correctionForEntryKey
            val sameReading = a.glucose != null &&
                a.glucose == b.glucose &&
                abs(a.occurredAtMs - b.occurredAtMs) <= 30 * 60_000L
            val nearInTime =
                abs(a.occurredAtMs - b.occurredAtMs) <= NEAR_MEAL_MS
            if (sameMeal || sameReading || nearInTime) {
                conflicts += SyncConflict(
                    kind = SyncConflictKind.DUPLICATE_CORRECTION,
                    titleFa = "دو اصلاحی برای یک وعده",
                    messageFa = "دو تزریق اصلاحی نزدیک به هم ثبت شده. دفتر رو بررسی کن تا اصلاحی تکراری نمونه.",
                    entryKeys = listOf(a.key, b.key),
                )
                break@correctionLoop
            }
        }
    }

    // 2c. test49: merged correction in a meal vs a standalone /
    // post-meal correction for the SAME reading on another phone:
    // different groups, same correction counted twice.
    val mergedMeals = active.filter {
        it.kind == EntryKind.MEAL && it.status == "injected" &&
            !it.isPostMealCorrection &&
            (it.mergedCorrection || it.mergedCorrectionEntryId != null)
    }.distinctBy { it.key }
    crossLoop@ for (m in mergedMeals) {
        for (c in corrections) {
            if (c.key == m.key) continue
            val explicit = m.mergedCorrectionEntryId != null &&
                (m.mergedCorrectionEntryId == c.key ||
                    m.mergedCorrectionEntryId == c.id)
            val sameReading = m.glucose != null && c.glucose != null &&
                abs(m.glucose - c.glucose) < 0.5 &&
                abs((m.glucoseMeasuredAtMs ?: m.occurredAtMs) -
                    (c.glucoseMeasuredAtMs ?: c.occurredAtMs)) <=
                    30 * 60_000L
            if (explicit || sameReading) {
                conflicts += SyncConflict(
                    kind = SyncConflictKind.DUPLICATE_CORRECTION,
                    titleFa = "دو اصلاحی برای یک قند",
                    messageFa = "اصلاحی یک قند هم با غذا یکجا شده هم " +
                        "جدا ثبت شده. دفتر رو بررسی کن تا اصلاحی " +
                        "تکراری نمونه.",
                    entryKeys = listOf(m.key, c.key),
                )
                break@crossLoop
            }
        }
    }

    // 3. Glucose readings within 5 minutes that disagree by >= 15.
    // test48: ALL pairs in the window (140/150/160 at 0/2/4 min:
    // adjacent diffs are 10, the ends differ by 20), measured time.
    val readings = active
        .filter { it.kind == EntryKind.GLUCOSE && it.glucose != null }
        .distinctBy { it.key }
        .sortedBy { it.glucoseMeasuredAtMs ?: it.occurredAtMs }
    glucoseLoop@ for (i in readings.indices) {
        for (j in i + 1 until readings.size) {
            val a = readings[i]
            val b = readings[j]
            val t1 = a.glucoseMeasuredAtMs ?: a.occurredAtMs
            val t2 = b.glucoseMeasuredAtMs ?: b.occurredAtMs
            if (t2 - t1 > NEAR_GLUCOSE_MS) break
            val g1 = a.glucose ?: continue
            val g2 = b.glucose ?: continue
            if (abs(g1 - g2) >= GLUCOSE_DIFF_MGDL) {
                conflicts += SyncConflict(
                    kind = SyncConflictKind.CONFLICTING_GLUCOSE,
                    titleFa = "دو قند متفاوت",
                    messageFa = "دو عدد قند متفاوت در چند دقیقه ثبت شده. عدد درست رو در دفتر نگه دار.",
                    entryKeys = listOf(a.key, b.key),
                )
                break@glucoseLoop
            }
        }
    }

    return conflicts
}
