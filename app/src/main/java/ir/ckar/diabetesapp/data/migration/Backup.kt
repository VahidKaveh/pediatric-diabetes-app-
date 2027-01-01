package ir.ckar.diabetesapp.data.migration

import ir.ckar.diabetesapp.sync.Json
import ir.ckar.diabetesapp.sync.asList
import ir.ckar.diabetesapp.sync.asObject
import ir.ckar.diabetesapp.sync.bool
import ir.ckar.diabetesapp.sync.list
import ir.ckar.diabetesapp.sync.num
import ir.ckar.diabetesapp.sync.obj
import ir.ckar.diabetesapp.sync.str

/**
 * Backup file format v3, byte-compatible with 1.8.21 export so a backup
 * taken on the old app restores on the native app and vice versa:
 *
 * { app:"ckar-diabetes", version:3, exportedAt, settings, unknownFoods,
 *   customFoods, favorites, usualMeals:[{name,items}], educationRead,
 *   entries:[{kind,status,occurredAt,payload,clientMutationId}] }
 *
 * The file contains medical data and NO token/endpoint/PIN: restore
 * never reconnects a phone or resurrects credentials. Settings restore
 * is opt-in, goes through PIN + CAS, and doctor-confirmation flags in
 * the file are stripped (a file cannot carry doctor confirmation).
 */

const val BACKUP_APP_ID = "ckar-diabetes"
const val BACKUP_VERSION = 3

/** Current or legacy ("<word>-diabetes") backup identifier. */
fun isBackupAppId(value: Any?): Boolean =
    value == BACKUP_APP_ID || value == "diabetes-app" ||
        (value is String && value.matches(Regex("[a-z]+-diabetes")))

fun buildBackupJson(
    exportedAtIso: String,
    settings: Map<String, Any?>?,
    entries: List<Map<String, Any?>>,
    customFoods: List<Map<String, Any?>>,
    unknownFoods: List<Map<String, Any?>>,
    favorites: List<String>,
    usualMeals: List<Map<String, Any?>>,
    educationRead: List<String>,
    educationProgress: Map<String, Any?> = emptyMap(),
): String = Json.stringify(
    linkedMapOf<String, Any?>(
        "app" to BACKUP_APP_ID,
        "version" to BACKUP_VERSION,
        "exportedAt" to exportedAtIso,
        "settings" to settings,
        "unknownFoods" to unknownFoods,
        "customFoods" to customFoods,
        "favorites" to favorites,
        "usualMeals" to usualMeals.map {
            mapOf("name" to it["name"], "items" to it["items"])
        },
        "educationRead" to educationRead,
        "educationProgress" to educationProgress,
        "entries" to entries
            .filter { it["deletedAt"] == null }
            .map {
                linkedMapOf<String, Any?>(
                    "kind" to it["kind"],
                    "status" to it["status"],
                    "occurredAt" to it["occurredAt"],
                    "payload" to it["payload"],
                    "clientMutationId" to it["clientMutationId"],
                )
            },
    ),
)

/** Status whitelist per kind: a crafted file must not import an
 *  arbitrary status as a trusted dose record (1.8.21 restore). */
val VALID_ENTRY_STATUSES: Map<String, Set<String>> = mapOf(
    "meal" to setOf("injected", "pending", "not_injected", "no_insulin"),
    "glucose" to setOf("done"),
    "basal" to setOf("done"),
    "hypo" to setOf("done"),
    "note" to setOf("done"),
)

/* Batch caps mirroring the server schema (importBackup): an unbounded
   crafted backup must not exhaust phone storage in one call. Restore
   proceeds in batches; re-running the same file is idempotent. */
const val RESTORE_BATCH_ENTRIES = 2000
const val RESTORE_BATCH_FOODS = 500
const val RESTORE_BATCH_MEALS = 100

data class RestorePlan(
    /** Entries to insert, ascending occurredAt (dependency order). */
    val entriesToImport: List<Map<String, Any?>>,
    /** Entries kept but flagged unverifiedImport (domain check failed). */
    val unverifiedCount: Int,
    val skippedDuplicate: Int,
    val skippedInvalid: Int,
    val customFoodsToImport: List<Map<String, Any?>>,
    val unknownFoodsToImport: List<Map<String, Any?>>,
    val favoritesToAdd: List<String>,
    val usualMealsToImport: List<Map<String, Any?>>,
    val educationToAdd: List<String>,
    val educationProgressToMerge: Map<String, Any?> = emptyMap(),
    /** Settings from file with doctor flags stripped; null if absent.
     *  Applied only on explicit manager opt-in via PIN + CAS. */
    val settingsCandidate: Map<String, Any?>?,
    val errorFa: String? = null,
)

/**
 * Pure restore planner. [validateEntry] is the domain layer's check
 * (dose/regimen/duplicate rules against current settings and existing
 * entries): returns null when trusted, else the reason. A failing
 * entry that is still structurally a dose record is imported flagged
 * unverifiedImport — kept for the family, excluded from dose math and
 * learning — mirroring 1.8.21 importBackup. Structurally invalid rows
 * are skipped. Existing rows are never modified or deleted.
 */
fun planRestore(
    backupJson: String,
    existingClientMutationIds: Set<String>,
    existingEntryFingerprints: Set<String>,
    existingCustomFoodKeys: Set<String>,
    existingUnknownFoodNames: Set<String>,
    existingFavorites: Set<String>,
    existingUsualMealNames: Set<String>,
    existingEducation: Set<String>,
    validateEntry: (entry: Map<String, Any?>) -> String?,
): RestorePlan {
    if (backupJson.length > 10_000_000) {
        return RestorePlan(emptyList(),0,0,0,emptyList(),emptyList(),
            emptyList(),emptyList(),emptyList(),emptyMap(),null,
            errorFa = "فایل پشتیبان خیلی بزرگ است و خوانده نشد.")
    }
    val root = Json.parseOrNull(backupJson).asObject()
    val entriesRaw = root?.list("entries")
    if (root == null || !isBackupAppId(root["app"]) || entriesRaw == null) {
        return RestorePlan(
            emptyList(), 0, 0, 0, emptyList(), emptyList(), emptyList(),
            emptyList(), emptyList(), emptyMap(), null,
            errorFa = "این فایل پشتیبان این برنامه نیست.",
        )
    }

    var skippedDuplicate = 0
    var skippedInvalid = 0
    var unverified = 0
    val seenIds = HashSet(existingClientMutationIds)
    val seenFingerprints = HashSet(existingEntryFingerprints)
    val toImport = ArrayList<Map<String, Any?>>()

    val sorted = entriesRaw.mapNotNull { it.asObject() }
        .sortedBy { it.str("occurredAt") ?: "" }
    if (sorted.size != entriesRaw.size) skippedInvalid += entriesRaw.size - sorted.size

    for (e in sorted) {
        val kind = e.str("kind")
        val status = e.str("status")
        val occurredAt = e.str("occurredAt")
        val payload = e.obj("payload")
        if (kind == null || status == null || occurredAt == null ||
            payload == null || status !in (VALID_ENTRY_STATUSES[kind] ?: emptySet())
        ) {
            skippedInvalid++; continue
        }
        val mutationId = e.str("clientMutationId")
        if (mutationId != null) {
            if (!seenIds.add(mutationId)) { skippedDuplicate++; continue }
        } else {
            val fp = entryFingerprint(e)
            if (!seenFingerprints.add(fp)) { skippedDuplicate++; continue }
        }
        val reason = validateEntry(e)
        if (reason == null) {
            val clean = LinkedHashMap(e)
            val cleanPayload = LinkedHashMap(payload)
            cleanPayload.remove("unverifiedImport")
            cleanPayload.remove("contextChangedWhileOffline")
            cleanPayload.remove("settingsChangedWhileOffline")
            clean["payload"] = cleanPayload
            toImport.add(clean)
        } else if (isStructurallyDoseRecord(kind, payload)) {
            val flagged = LinkedHashMap(e)
            flagged["payload"] = LinkedHashMap(payload)
                .apply { put("unverifiedImport", true) }
            toImport.add(flagged)
            unverified++
        } else {
            skippedInvalid++
            // Release the dedupe slot: nothing was imported under it.
            if (mutationId != null) seenIds.remove(mutationId)
        }
    }

    val seenCustomKeys = HashSet(existingCustomFoodKeys)
    val customFoods = (root.list("customFoods") ?: emptyList())
        .mapNotNull { it.asObject() }
        .filter { f ->
            val key = f.str("clientKey")
            /* test48: validate the REAL label fields the dose math
               divides by, and dedupe within the file itself. */
            key != null && key.length in 8..80 &&
                seenCustomKeys.add(key) &&
                (f.str("name")?.trim()?.length ?: 0) in 2..80 &&
                (f.num("units")?.let { it > 0 && it <= 20 } ?: true) &&
                (f.num("carbsG")?.let { it >= 0 && it <= 300 } ?: true) &&
                (f.num("fatG")?.let { it >= 0 && it <= 200 } ?: true) &&
                (f.num("proteinG")?.let { it >= 0 && it <= 200 } ?: true) &&
                (f.num("labelCarbsG")?.let {
                    it.isFinite() && it in 0.0..1000.0
                } ?: true) &&
                (f.num("labelAmount")?.let {
                    it.isFinite() && it > 0 && it <= 100000.0
                } ?: true)
        }.take(RESTORE_BATCH_FOODS)
    val seenUnknown = HashSet(existingUnknownFoodNames)
    val unknownFoods = (root.list("unknownFoods") ?: emptyList())
        .mapNotNull { it.asObject() }
        .filter { u ->
            val name = u.str("name")?.trim()
            !name.isNullOrEmpty() && name.length <= 80 &&
                seenUnknown.add(name)
        }.take(RESTORE_BATCH_FOODS)
    val favorites = (root.list("favorites") ?: emptyList())
        .mapNotNull { it as? String }
        .filter { it.length in 1..80 && it !in existingFavorites }
        .distinct().take(500)
    val seenMeals = HashSet(existingUsualMealNames)
    val usualMeals = (root.list("usualMeals") ?: emptyList())
        .mapNotNull { it.asObject() }
        .filter { m ->
            val name = m.str("name")?.trim()
            !name.isNullOrEmpty() && seenMeals.add(name) &&
                name.length <= 80 && (m.list("items")?.size ?: 0) in 1..30
        }.take(RESTORE_BATCH_MEALS)
    val education = (root.list("educationRead") ?: emptyList())
        .mapNotNull { it as? String }
        .filter { it.length in 1..80 && it !in existingEducation }
        .distinct().take(500)

    return RestorePlan(
        entriesToImport = toImport,
        unverifiedCount = unverified,
        skippedDuplicate = skippedDuplicate,
        skippedInvalid = skippedInvalid,
        customFoodsToImport = customFoods,
        unknownFoodsToImport = unknownFoods,
        favoritesToAdd = favorites,
        usualMealsToImport = usualMeals,
        educationToAdd = education,
        educationProgressToMerge = root.obj("educationProgress")
            ?: root.obj("settings")?.obj("educationProgress")
            ?: emptyMap(),
        settingsCandidate = root.obj("settings")?.let { stripDoctorFlags(it) },
    )
}

/** Fingerprint for id-less entries: kind+status+time+canonical payload
 *  (import flags stripped), so importing the same file twice is one row. */
fun entryFingerprint(entry: Map<String, Any?>): String {
    val payload = entry.obj("payload")?.let {
        LinkedHashMap(it).apply {
            remove("unverifiedImport")
            remove("contextChangedWhileOffline")
            remove("settingsChangedWhileOffline")
        }
    }
    return listOf(
        entry.str("kind"), entry.str("status"), entry.str("occurredAt"),
        Json.stringify(payload, canonical = true),
    ).joinToString("|")
}

private fun isStructurallyDoseRecord(
    kind: String,
    payload: Map<String, Any?>,
): Boolean = when (kind) {
    "meal" -> payload["glucose"] != null && payload["finalUnits"] != null &&
        payload.list("items") != null
    "basal", "glucose", "hypo", "note" -> true
    else -> false
}

/**
 * A backup file cannot carry doctor confirmation: strip every nested
 * confirmation flag and disable dose-applying features that need it
 * until the manager re-confirms with the doctor (1.8.21 restore).
 * Numbers themselves restore unchanged.
 */
fun stripDoctorFlags(settings: Map<String, Any?>): Map<String, Any?> {
    /* test48: recursive — a nested dose.* copy carried the flags
       straight past the root-only strip. Every representation is
       neutralized; the family rounding rule (a separate setting)
       is untouched. */
    fun walk(map: Map<String, Any?>): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((k, v) in map) {
            out[k] = when {
                k == "doctorConfirmed" ||
                    k == "exactThresholdDoctorConfirmed" ||
                    k == "ketoneDoctorConfirmed" -> false
                k == "exactThresholdBehavior" -> "down"
                k == "exactThresholdUp" -> false
                k == "applyToDose" -> false
                k == "doseAdjustmentEnabled" -> false
                v is Map<*, *> -> @Suppress("UNCHECKED_CAST")
                    walk(v as Map<String, Any?>)
                v is List<*> -> v.map { item ->
                    if (item is Map<*, *>) {
                        @Suppress("UNCHECKED_CAST")
                        walk(item as Map<String, Any?>)
                    } else item
                }
                else -> v
            }
        }
        return out
    }
    val out = LinkedHashMap(walk(settings))
    out["exactThresholdDoctorConfirmed"] = false
    out["exactThresholdBehavior"] = "down"
    out["ketoneDoctorConfirmed"] = false
    return out
}
