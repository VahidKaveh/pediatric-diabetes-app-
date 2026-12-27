package ir.ckar.diabetesapp.domain

import java.time.Instant
import java.time.ZoneId

/** Clinician titration rule (2026-12-27), proposal-only in the app:
 *  a manager confirms before any setting changes. The idempotency key
 *  is derived from the triggering readings, so the same evidence can
 *  never be applied twice. */
data class DoctorTitrationSettings(
    val enabled: Boolean = true,
    val targetLow: Double = DoctorDefaults.TARGET_LOW,
    val targetHigh: Double = DoctorDefaults.TARGET_HIGH,
    val coefficientSteps: List<Double> = listOf(1.5, 1.7, 2.0, 2.2, 2.5),
    val basalStepUnits: Double = 1.0,
    val appliedKeys: List<String> = emptyList(),
    val orderVersion: String = "2026-12-27",
)

enum class TitrationKind { BASAL_UP, BASAL_DOWN, COEFFICIENT_UP }

data class TitrationProposal(
    val kind: TitrationKind,
    val key: String,
    val fromValue: Double,
    val toValue: Double,
    val reasonFa: String,
)

private val TEHRAN: ZoneId = ZoneId.of("Asia/Tehran")
private fun dayOf(ms: Long) =
    Instant.ofEpochMilli(ms).atZone(TEHRAN).toLocalDate()

private fun readings(entries: List<LogEntry>, labels: Set<String>) =
    entries.filter {
        it.trusted && it.deletedAtMs == null &&
            it.kind == EntryKind.GLUCOSE && it.glucose != null &&
            it.glucose.isFinite() && it.label in labels
    }.sortedBy { it.occurredAtMs }

fun titrationProposals(
    entries: List<LogEntry>,
    dose: DoseSettings,
    fixedCoefficient: Double,
    rule: DoctorTitrationSettings,
    nowMs: Long = entries.maxOfOrNull { it.occurredAtMs } ?: 0L,
): List<TitrationProposal> {
    if (!rule.enabled) return emptyList()
    val out = mutableListOf<TitrationProposal>()
    val fasting = readings(entries, setOf("ناشتا / قبل صبحانه", "ناشتا", "قبل صبحانه"))
        .groupBy { dayOf(it.occurredAtMs) }.values.map { it.last() }
        .sortedBy { it.occurredAtMs }
        .filter { nowMs - it.occurredAtMs <= 3L * 24 * 3600 * 1000 }
    val latestFasting = fasting.lastOrNull()
    if (latestFasting != null && dayOf(latestFasting.occurredAtMs) == dayOf(nowMs) &&
        latestFasting.glucose!! < rule.targetLow &&
        dose.basalUnits > rule.basalStepUnits
    ) {
        val key = "basal-down:${latestFasting.key}:${dayOf(latestFasting.occurredAtMs)}:${dose.basalUnits}->${dose.basalUnits - rule.basalStepUnits}"
        if (key !in rule.appliedKeys) out += TitrationProposal(
            TitrationKind.BASAL_DOWN, key, dose.basalUnits,
            dose.basalUnits - rule.basalStepUnits,
            "قند ناشتا ${faNum(latestFasting.glucose)} و زیر ${faNum(rule.targetLow)} است؛ طبق دستور پزشک انسولین پایه فقط همان روز یک واحد کمتر شود و روز بعد مدیر آن را به مقدار قبلی برگرداند مگر پزشک خلافش را گفته باشد؛ کاهش شود: از ${faNum(dose.basalUnits)} به ${faNum(dose.basalUnits - rule.basalStepUnits)} واحد.",
        )
    } else if (fasting.size >= 2) {
        val prev = fasting[fasting.size - 2]
        val last = fasting.last()
        if (dayOf(last.occurredAtMs) == dayOf(prev.occurredAtMs).plusDays(1) &&
            prev.glucose!! > rule.targetHigh && last.glucose!! > rule.targetHigh
        ) {
            val key = "basal-up:${prev.key}:${last.key}:${dose.basalUnits}->${dose.basalUnits + rule.basalStepUnits}"
            if (key !in rule.appliedKeys) out += TitrationProposal(
                TitrationKind.BASAL_UP, key, dose.basalUnits,
                dose.basalUnits + rule.basalStepUnits,
                "قند ناشتا دو روز پشت سر هم بالای ${faNum(rule.targetHigh)} بوده (${faNum(prev.glucose)} و ${faNum(last.glucose)})؛ طبق دستور پزشک انسولین پایه یک واحد بیشتر شود: از ${faNum(dose.basalUnits)} به ${faNum(dose.basalUnits + rule.basalStepUnits)} واحد.",
            )
        }
    }
    // Two separate meals, recent evidence only: readings minutes
    // apart are one meal, months-old pairs are stale.
    val postAll = readings(entries, setOf("دو ساعت بعد غذا"))
        .filter { nowMs - it.occurredAtMs <= 7L * 24 * 3600 * 1000 }
    val post = mutableListOf<LogEntry>()
    for (r in postAll) {
        if (post.isEmpty() ||
            r.occurredAtMs - post.last().occurredAtMs >= 3L * 3600 * 1000
        ) post += r else post[post.lastIndex] = r
    }
    if (post.size >= 2) {
        val prev = post[post.size - 2]
        val last = post.last()
        val next = rule.coefficientSteps.firstOrNull { it > fixedCoefficient + 1e-9 }
        if (next != null && prev.glucose!! > rule.targetHigh &&
            last.glucose!! > rule.targetHigh
        ) {
            val key = "coeff-up:${prev.key}:${last.key}:${fixedCoefficient}->$next"
            if (key !in rule.appliedKeys) out += TitrationProposal(
                TitrationKind.COEFFICIENT_UP, key, fixedCoefficient, next,
                "قند دو ساعت بعد غذا دو بار پشت سر هم بالای ${faNum(rule.targetHigh)} بوده (${faNum(prev.glucose)} و ${faNum(last.glucose)})؛ طبق دستور پزشک ضریب غذا و اصلاحی از ${faNum(fixedCoefficient, 1)} به ${faNum(next, 1)} برسد.",
            )
        }
    }
    return out
}
