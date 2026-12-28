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
    CONFLICTING_GLUCOSE,
}

data class SyncConflict(
    val kind: SyncConflictKind,
    val titleFa: String,
    val messageFa: String,
    val entryKeys: List<String> = emptyList(),
)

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
            messageFa = "یک ثبت هم‌زمان روی دو گوشی عوض شده است. دفتر را ببین و نسخه درست را نگه دار.",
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
            messageFa = "دو انسولین پایه برای امروز ثبت شده است. دفتر را بررسی کن تا دوز تکراری نماند.",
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
                messageFa = "دو تزریق نزدیک به هم روی گوشی‌ها ثبت شده است. دفتر را بررسی کن.",
                entryKeys = listOf(prev.key, cur.key),
            )
            break
        }
    }

    // 3. Two glucose readings within 5 minutes that disagree by >= 15 mg/dL
    val readings = active
        .filter { it.kind == EntryKind.GLUCOSE && it.glucose != null }
        .distinctBy { it.key }
        .sortedBy { it.glucoseMeasuredAtMs ?: it.occurredAtMs }
    for (i in 1 until readings.size) {
        val prev = readings[i - 1]
        val cur = readings[i]
        val g1 = prev.glucose ?: continue
        val g2 = cur.glucose ?: continue
        val t1 = prev.glucoseMeasuredAtMs ?: prev.occurredAtMs
        val t2 = cur.glucoseMeasuredAtMs ?: cur.occurredAtMs
        if (abs(t2 - t1) <= NEAR_GLUCOSE_MS &&
            abs(g1 - g2) >= GLUCOSE_DIFF_MGDL
        ) {
            conflicts += SyncConflict(
                kind = SyncConflictKind.CONFLICTING_GLUCOSE,
                titleFa = "دو قند متفاوت",
                messageFa = "دو عدد قند متفاوت در چند دقیقه ثبت شده است. عدد درست را در دفتر نگه دار.",
                entryKeys = listOf(prev.key, cur.key),
            )
            break
        }
    }

    return conflicts
}
