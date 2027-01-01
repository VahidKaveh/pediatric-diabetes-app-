package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.EntryItem
import ir.ckar.diabetesapp.domain.EntryKind
import ir.ckar.diabetesapp.domain.FatProteinSnapshot
import ir.ckar.diabetesapp.domain.HypoReading
import ir.ckar.diabetesapp.domain.LogEntry
import ir.ckar.diabetesapp.domain.MealKey
import ir.ckar.diabetesapp.domain.PredictionSnapshot
import ir.ckar.diabetesapp.domain.SnackContext
import ir.ckar.diabetesapp.domain.isoOf
import ir.ckar.diabetesapp.domain.parseIsoMs
import ir.ckar.diabetesapp.sync.asList
import ir.ckar.diabetesapp.sync.asObject
import ir.ckar.diabetesapp.sync.bool
import ir.ckar.diabetesapp.sync.list
import ir.ckar.diabetesapp.sync.num
import ir.ckar.diabetesapp.sync.obj
import ir.ckar.diabetesapp.sync.str

/* StoredEntry <-> domain LogEntry. Unknown payload fields are kept in
 * the stored map untouched; only known fields are read into the typed
 * model. Unknown values stay null — never silently zero. */

fun StoredEntry.toLogEntry(): LogEntry {
    val p = payload
    val items = p.list("items")?.mapNotNull { it.asObject() }?.map { m ->
        EntryItem(
            name = m.str("name") ?: "",
            description = m.str("description") ?: "",
            foodId = m.str("foodId"),
            factor = m.num("factor") ?: 1.0,
        )
    } ?: emptyList()
    val readings = p.list("readings")?.mapNotNull { it.asObject() }
        ?.mapNotNull { m ->
            val g = m.num("glucose") ?: return@mapNotNull null
            val at = m.num("atMs")?.toLong()
                ?: m.str("at")?.let { parseIsoMs(it) }
                ?: return@mapNotNull null
            HypoReading(g, at)
        } ?: emptyList()
    val ctx = p.obj("snackContext")
    val fp = p.obj("fatProtein")
    val pred = p.obj("prediction")
    return LogEntry(
        id = serverId?.toString() ?: clientMutationId ?: "local-$localId",
        clientMutationId = clientMutationId,
        kind = EntryKind.fromWire(kind),
        status = status,
        occurredAtMs = occurredAtMs,
        deletedAtMs = deletedAtIso?.let { parseIsoMs(it) },
        unverifiedImport = p.bool("unverifiedImport") == true || corrupt,
        queueFailed = syncState == "FAILED",
        unconfirmedDraft = p.bool("unconfirmedDraft") == true,
        meal = MealKey.fromWire(p.str("meal")),
        /* Server/legacy rows may carry a machine context instead of
           the Persian label; without this a synced bedtime reading
           is invisible to bedtime logic. An explicit label wins. */
        label = normalizeGlucoseLabel(p.str("label"), p.str("context")),
        glucose = p.num("glucose"),
        glucoseMeasuredAtMs = p.num("glucoseMeasuredAtMs")?.toLong()
            ?: p.str("glucoseMeasuredAt")?.let { parseIsoMs(it) },
        glucoseContextOnly = p.bool("glucoseContextOnly") == true,
        glucoseAgeMinutes = p.num("glucoseAgeMinutes"),
        foodUnits = p.num("foodUnits"),
        hasUnknownCarbs = p.bool("hasUnknownCarbs") == true,
        items = items,
        actualUnits = p.num("actualUnits"),
        finalUnits = p.num("finalUnits"),
        rawDose = p.num("rawDose"),
        coefficient = p.num("plannedCoefficient") ?: p.num("coefficient"),
        correction = p.num("correction"),
        dosePurpose = p.str("dosePurpose"),
        mergedCorrection = p.bool("mergedCorrection") == true,
        mergedCorrectionEntryId = p.str("mergedCorrectionEntryId"),
        pendingRemindAtMs = p.num("pendingRemindAtMs")?.toLong(),
        actualInjectedAtMs = p.num("actualInjectedAtMs")?.toLong(),
        correctionForEntryKey = p.str("correctionForEntryKey"),
        previousRapidUnits = p.num("previousRapidUnits"),
        previousRapidAtMs = p.num("previousRapidAtMs")?.toLong()
            ?: p.str("previousRapidAt")?.let { parseIsoMs(it) },
        basalUnits = p.num("basalUnits") ?: p.num("units")
            ?.takeIf { kind == "basal" },
        basalReducedForLowGlucose =
            p.bool("reducedForLowGlucose") == true,
        basalLowGlucose = p.num("lowGlucose")
            ?.takeIf { kind == "basal" },
        snackContext = SnackContext(
            activity = ctx?.bool("activity") == true,
            illness = ctx?.bool("illness") == true,
            fever = ctx?.bool("fever") == true,
            highFatProtein = ctx?.bool("highFatProtein") == true,
        ),
        fatProtein = fp?.let {
            FatProteinSnapshot(
                high = it.bool("high") == true,
                level = it.str("level") ?: "unknown",
                knownFatG = it.num("knownFatG"),
                knownProteinG = it.num("knownProteinG"),
                unknownCount = it.num("unknownCount")?.toInt() ?: 0,
                tipDoneCount = it.num("tipDoneCount")?.toInt() ?: 0,
                tipCount = it.num("tipCount")?.toInt() ?: 0,
                lateCheckMinutes = it.num("lateCheckMinutes")?.toInt(),
            )
        },
        prediction = pred?.let {
            PredictionSnapshot(
                predictedEndGlucose = it.num("predictedEndGlucose"),
                predictedLateGlucose = it.num("predictedLateGlucose"),
            )
        },
        ketoneResult = p.str("ketoneResult"),
        ketoneCheckedAtMs = p.num("ketoneCheckedAtMs")?.toLong()
            ?: p.str("ketoneCheckedAt")?.let { parseIsoMs(it) },
        sickDay = p.bool("sickDay") == true,
        symptoms = p.list("symptoms")?.mapNotNull { it as? String }
            ?: emptyList(),
        readings = readings,
        finalGlucose = p.num("finalGlucose"),
        note = p.str("note") ?: p.str("text") ?: "",
        userNoteFa = p.str("userNoteFa") ?: "",
    )
}

/** Server/backup entry map: {kind,status,occurredAt,payload,...}. */
fun StoredEntry.toWireMap(): Map<String, Any?> = linkedMapOf(
    "kind" to kind,
    "status" to status,
    "occurredAt" to occurredAtIso,
    "payload" to payload,
    "clientMutationId" to clientMutationId,
    "deletedAt" to deletedAtIso,
    /* test48: backup/local round-trip keeps identity, CAS base
       and edit history instead of silently dropping them. */
    "id" to serverId,
    "updatedAt" to baseUpdatedAtIso,
    "history" to history,
)

/** Parse a server/backup/legacy entry map into a stored row. */
fun storedEntryFromWire(m: Map<String, Any?>): StoredEntry? {
    val kind = m.str("kind") ?: return null
    val occurredAt = m.str("occurredAt") ?: return null
    val ms = parseIsoMs(occurredAt) ?: return null
    val payload = m.obj("payload") ?: emptyMap()
    val serverId = m.num("id")?.toLong()
    return StoredEntry(
        serverId = serverId,
        clientMutationId = m.str("clientMutationId"),
        kind = kind,
        status = m.str("status") ?: "done",
        occurredAtIso = occurredAt,
        occurredAtMs = ms,
        payload = payload,
        history = m.list("history")?.mapNotNull { it.asObject() }
            ?: emptyList(),
        deletedAtIso = m.str("deletedAt"),
        syncState = if (serverId != null) "SYNCED" else "LOCAL_ONLY",
        baseUpdatedAtIso = m.str("updatedAt"),
    )
}

fun newStoredEntry(
    kind: String, status: String, atMs: Long,
    payload: Map<String, Any?>, clientMutationId: String?,
    syncState: String = "LOCAL_ONLY",
): StoredEntry = StoredEntry(
    clientMutationId = clientMutationId,
    kind = kind, status = status,
    occurredAtIso = isoOf(atMs), occurredAtMs = atMs,
    payload = payload, syncState = syncState,
)

/** addEntry args; the entry's own clientMutationId is the one identity
 * shared by local row, queue and server (queue keeps it verbatim). */
fun addEntryArgs(e: StoredEntry): Map<String, Any?> = linkedMapOf(
    "clientMutationId" to e.clientMutationId,
    "kind" to e.kind,
    "status" to e.status,
    "occurredAt" to e.occurredAtIso,
    "payload" to e.payload,
)

/** One canonical label for local, server and legacy rows. Explicit
 * Persian variants mean the same check; unknown stays unknown.
 * The machine-context table is only for possible legacy/other
 * clients: no current client writes `context` (verified), so it
 * must never be relied on for today's data. */
fun normalizeGlucoseLabel(label: String?, context: String?): String {
    when (label?.trim()) {
        "قبل خواب", "قبل از خواب", "پیش از خواب" -> return "قبل خواب"
        "۳ بامداد", "3 بامداد", "سه بامداد", "چک شب" -> return "۳ بامداد"
        "دو ساعت بعد غذا", "۲ ساعت بعد غذا" -> return "دو ساعت بعد غذا"
    }
    if (!label.isNullOrBlank()) return label.trim()
    val key = context.orEmpty().lowercase()
        .replace("_", "").replace("-", "").replace(" ", "")
    return when (key) {
        "bedtime", "beforesleep", "beforebed" -> "قبل خواب"
        "twohoursafterbreakfast", "twohoursafterlunch",
        "twohoursafterdinner", "twohoursaftersnack",
        "twohoursaftermeal", "2haftermeal" ->
            "دو ساعت بعد غذا"
        /* test49: bare postmeal is not the two-hour check. */
        "postmeal" -> "بعد غذا"
        "fasting", "beforebreakfast" -> "ناشتا / قبل صبحانه"
        "beforelunch" -> "قبل ناهار"
        "beforesnack" -> "قبل میان‌وعده"
        "beforedinner" -> "قبل شام"
        "night", "nightcheck", "threeam", "3am" -> "۳ بامداد"
        /* test48: a bare «after lunch» context is NOT evidence of
           the two-hour check (12:20 after a 12:00 lunch). Only an
           explicit two-hour label earns that category. */
        "afterbreakfast", "afterlunch", "afterdinner",
        "aftersnack", "aftermeal" -> "بعد غذا"
        "latefatprotein", "latecheck" -> "دیررس بعد غذای چرب"
        "other" -> "دیگر"
        else -> ""
    }
}
