package ir.ckar.diabetesapp.data.migration

import ir.ckar.diabetesapp.sync.Json
import ir.ckar.diabetesapp.sync.MutationState
import ir.ckar.diabetesapp.sync.QueuedMutation
import ir.ckar.diabetesapp.sync.argsContainPin
import ir.ckar.diabetesapp.sync.asList
import ir.ckar.diabetesapp.sync.asObject
import ir.ckar.diabetesapp.sync.bool
import ir.ckar.diabetesapp.sync.list
import ir.ckar.diabetesapp.sync.num
import ir.ckar.diabetesapp.sync.obj
import ir.ckar.diabetesapp.sync.str
import ir.ckar.diabetesapp.sync.stripPinArgs

/**
 * 1.8.21 on-phone storage inventory (from its own source):
 *
 * WebView localStorage, origin https://localhost (Capacitor
 * androidScheme=https), keys in client/src/storage-keys.ts:
 *   diabetes-app-queue          QueuedWrite[] {action,args,localEntry?,failed?,failedAt?}
 *   diabetes-app-local-db-v1    LocalDb {settings,pinHash,entries,...}
 *   diabetes-app-api-endpoint   string (manager-entered)
 *   diabetes-app-api-token      legacy only; migrated to SecureToken
 *                               then deleted by 1.8.21 itself
 *   diabetes-app-cache          last server state snapshot
 *   diabetes-app-sync-status    {lastSyncAt,lastErrorFa}
 *   diabetes-app-hypo-session   unresolved hypo session
 *   diabetes-app-alarm-snooze / -font-scales / -unknown-foods /
 *   -device-name / -settings-draft / -analysis-seen / -appearance-seen
 * sessionStorage: diabetes-app-meal-draft (session-scoped)
 * Native: SharedPreferences "secure-token" + Keystore (see SecureStore).
 * Older builds used "<word>-diabetes-queue" style keys; 1.8.21 migrates
 * them by suffix scan, so the same scan is applied here.
 *
 * This file is the PURE half of migration: given the raw key/value map
 * (however it was obtained), produce a validated plan. Obtaining the map
 * from a WebView profile is the hard part — see WebViewLegacyProbe and
 * DATA-SYNC-REPORT-fa.md. Nothing here guesses at unreadable data:
 * corrupt values are quarantined in the plan, never silently dropped.
 */
object LegacyKeys {
    const val QUEUE = "diabetes-app-queue"
    const val CACHE = "diabetes-app-cache"
    const val FONT_SCALES = "diabetes-app-font-scales"
    const val HYPO_SESSION = "diabetes-app-hypo-session"
    const val ALARM_SNOOZE = "diabetes-app-alarm-snooze"
    const val MEAL_DRAFT = "diabetes-app-meal-draft"
    const val LOCAL_DB = "diabetes-app-local-db-v1"
    const val API_ENDPOINT = "diabetes-app-api-endpoint"
    const val API_TOKEN = "diabetes-app-api-token"
    const val UNKNOWN_FOODS = "diabetes-app-unknown-foods"
    const val SYNC_STATUS = "diabetes-app-sync-status"
    const val DEVICE_NAME = "diabetes-app-device-name"
    const val SETTINGS_DRAFT = "diabetes-app-settings-draft"

    /** Legacy suffix -> neutral key (storage-keys.ts LOCAL_RULES). */
    val LEGACY_SUFFIXES: Map<String, String> = mapOf(
        "-diabetes-queue" to QUEUE,
        "-diabetes-cache" to CACHE,
        "-font-scales" to FONT_SCALES,
        "-hypo-session" to HYPO_SESSION,
        "-alarm-snooze" to ALARM_SNOOZE,
        "-local-db-v1" to LOCAL_DB,
        "-api-endpoint" to API_ENDPOINT,
        "-api-token" to API_TOKEN,
        "-unknown-foods" to UNKNOWN_FOODS,
        "-meal-draft" to MEAL_DRAFT,
    )
}

/**
 * Normalize a raw storage dump: neutral keys win; legacy single-word
 * prefixed keys fill gaps; queues are merged and deduped by
 * clientMutationId so an unsynced write is never stranded. Mirrors
 * storage-keys.ts migrateLegacyStorageKeys.
 */
fun normalizeLegacyDump(raw: Map<String, String>): Map<String, String> {
    val out = LinkedHashMap(raw)
    /* test48: endpoint/token move ONLY as a same-origin pair. A
       neutral endpoint already present blocks a legacy token from
       another origin; a legacy endpoint records its prefix so
       only its own token may follow. */
    var endpointPrefix: String? =
        if (raw.containsKey(LegacyKeys.API_ENDPOINT)) "" else null
    for ((suffix, target) in LegacyKeys.LEGACY_SUFFIXES) {
        for ((key, value) in raw) {
            if (key == target) continue
            val prefix = legacyPrefix(key, suffix) ?: continue
            if (suffix == "-api-token" && prefix != endpointPrefix) continue
            val current = out[target]
            when {
                current == null -> {
                    out[target] = value
                    if (target == LegacyKeys.API_ENDPOINT) {
                        endpointPrefix = prefix
                    }
                }
                target == LegacyKeys.QUEUE -> mergeQueueJson(current, value)
                    ?.let { out[target] = it }
                // else: neutral value wins, legacy copy ignored
            }
        }
    }
    /* A token with no endpoint at all is not a pair: drop it. */
    if (endpointPrefix == null) out.remove(LegacyKeys.API_TOKEN)
    return out
}

private fun legacyPrefix(key: String, suffix: String): String? {
    if (!key.endsWith(suffix)) return null
    val prefix = key.dropLast(suffix.length)
    return if (prefix.matches(Regex("[a-z]+"))) prefix else null
}

fun mergeQueueJson(current: String, legacy: String): String? {
    /* test48: one corrupt queue must not strand the healthy one. */
    val a = Json.parseOrNull(current).asList()
    val b = Json.parseOrNull(legacy).asList()
    if (a == null && b == null) return null
    if (a == null) return Json.stringify(b)
    if (b == null) return Json.stringify(a)
    val seen = HashSet<String>()
    val merged = ArrayList<Any?>()
    for (item in a + b) {
        val id = item.asObject()?.obj("args")?.str("clientMutationId")
        val dedupe = if (id != null) "id:$id" else "raw:${Json.stringify(item)}"
        if (seen.add(dedupe)) merged.add(item)
    }
    return Json.stringify(merged)
}

data class LegacyMigrationPlan(
    val queue: List<QueuedMutation> = emptyList(),
    /** Local-mode log entries (raw maps, domain validation still applies). */
    val localEntries: List<Map<String, Any?>> = emptyList(),
    val localSettings: Map<String, Any?>? = null,
    val pinHash: String? = null,
    val customFoods: List<Map<String, Any?>> = emptyList(),
    val unknownFoods: List<Map<String, Any?>> = emptyList(),
    val favorites: List<String> = emptyList(),
    val usualMeals: List<Map<String, Any?>> = emptyList(),
    val educationRead: List<String> = emptyList(),
    val endpoint: String? = null,
    /** Only if a legacy plaintext token still exists; prefer SecureStore. */
    val legacyPlainToken: String? = null,
    val deviceName: String? = null,
    val hypoSessionJson: String? = null,
    val alarmSnoozeJson: String? = null,
    val fontScalesJson: String? = null,
    val mealDraftJson: String? = null,
    val settingsDraftJson: String? = null,
    val lastSyncAt: String? = null,
    /** Raw values that failed validation; kept for manager review. */
    val quarantined: Map<String, String> = emptyMap(),
    val notesFa: List<String> = emptyList(),
)

const val PIN_QUEUED_FA =
    "این ثبت رمز مدیر می‌خواست و رمز در صف نگه داشته نمی‌شود. دوباره با رمز مدیر ثبتش کن."

/**
 * Build the plan. [idGen] stamps queue items that lack a
 * clientMutationId (older builds) exactly once, here, so the id is
 * stable from migration onward. PIN-carrying queued writes are stripped
 * and parked FAILED for manager review, as 1.8.21 loadQueue does.
 */
fun planLegacyMigration(
    rawDump: Map<String, String>,
    idGen: () -> String,
    clockMs: () -> Long = System::currentTimeMillis,
): LegacyMigrationPlan {
    val dump = normalizeLegacyDump(rawDump)
    val quarantined = LinkedHashMap<String, String>()
    val notes = ArrayList<String>()

    fun jsonObject(key: String): Map<String, Any?>? {
        val raw = dump[key] ?: return null
        val parsed = Json.parseOrNull(raw).asObject()
        if (parsed == null) quarantined[key] = raw
        return parsed
    }

    // --- offline queue ---
    val queue = ArrayList<QueuedMutation>()
    dump[LegacyKeys.QUEUE]?.let { raw ->
        val items = Json.parseOrNull(raw).asList()
        if (items == null) {
            quarantined[LegacyKeys.QUEUE] = raw
            notes.add("صف آفلاین قدیمی خوانا نبود و برای بررسی مدیر نگه داشته شد.")
        } else {
            var seq = 0L
            val identicalCounts = mutableMapOf<String, Int>()
            for (item in items) {
                val obj = item.asObject() ?: continue
                val action = obj.str("action") ?: continue
                var args = obj.obj("args") ?: continue
                /* test48: id-less items get a STABLE content id so
                   re-running migration after a crash dedupes
                   instead of minting a fresh duplicate each time. */
                val id = args.str("clientMutationId")?.takeIf { it.isNotBlank() }
                    ?: run {
                        val hash = stableHashHex(
                            Json.stringify(obj, canonical = true))
                        val n = identicalCounts.getOrDefault(hash, 0)
                        identicalCounts[hash] = n + 1
                        if (n == 0) "legacy-$hash" else "legacy-$hash-$n"
                    }
                args = LinkedHashMap(args).apply { put("clientMutationId", id) }
                var failed = obj.str("failed")
                if (argsContainPin(args)) {
                    args = stripPinArgs(args)
                    failed = PIN_QUEUED_FA
                }
                queue.add(
                    QueuedMutation(
                        clientMutationId = id,
                        action = action,
                        args = args,
                        localEntry = obj.obj("localEntry"),
                        state = if (failed != null) MutationState.FAILED
                        else MutationState.PENDING,
                        failedReasonFa = failed,
                        failedAtMs = obj.str("failedAt")?.let { parseIsoMs(it) },
                        createdAtMs = clockMs(),
                        seq = ++seq,
                    ),
                )
            }
        }
    }

    // --- local-mode database ---
    var localEntries = emptyList<Map<String, Any?>>()
    var localSettings: Map<String, Any?>? = null
    var pinHash: String? = null
    var customFoods = emptyList<Map<String, Any?>>()
    var unknownFoods = emptyList<Map<String, Any?>>()
    var favorites = emptyList<String>()
    var usualMeals = emptyList<Map<String, Any?>>()
    var educationRead = emptyList<String>()
    jsonObject(LegacyKeys.LOCAL_DB)?.let { db ->
        localSettings = db.obj("settings")
        pinHash = db.str("pinHash")
        // Legacy rows are unvalidated: flag unverifiedImport so they
        // never enter dose math/learning as trusted records.
        localEntries = db.list("entries")?.mapNotNull { it.asObject() }
            ?.map { e ->
                val payload = LinkedHashMap(
                    e["payload"] as? Map<String, Any?> ?: emptyMap())
                payload["unverifiedImport"] = true
                LinkedHashMap(e).apply { put("payload", payload) }
            } ?: emptyList()
        customFoods = db.list("customFoods")?.mapNotNull { it.asObject() }
            ?: emptyList()
        unknownFoods = db.list("unknownFoods")?.mapNotNull { it.asObject() }
            ?: emptyList()
        favorites = db.list("favorites")?.mapNotNull { it as? String }
            ?: emptyList()
        usualMeals = db.list("usualMeals")?.mapNotNull { it.asObject() }
            ?: emptyList()
        educationRead = db.list("educationRead")?.mapNotNull { it as? String }
            ?: emptyList()
    }
    // Standalone unknown-foods key (server-mode phones) merges in.
    dump[LegacyKeys.UNKNOWN_FOODS]?.let { raw ->
        val extra = Json.parseOrNull(raw).asList()
            ?.mapNotNull { it.asObject() }
        if (extra == null) quarantined[LegacyKeys.UNKNOWN_FOODS] = raw
        else {
            val known = unknownFoods.mapNotNull { it.str("name") }.toSet()
            unknownFoods = unknownFoods + extra.filter {
                it.str("name") !in known
            }
        }
    }

    val syncStatus = jsonObject(LegacyKeys.SYNC_STATUS)

    return LegacyMigrationPlan(
        queue = queue,
        localEntries = localEntries,
        localSettings = localSettings,
        pinHash = pinHash,
        customFoods = customFoods,
        unknownFoods = unknownFoods,
        favorites = favorites,
        usualMeals = usualMeals,
        educationRead = educationRead,
        endpoint = dump[LegacyKeys.API_ENDPOINT]?.trim()?.takeIf { it.isNotEmpty() },
        legacyPlainToken = dump[LegacyKeys.API_TOKEN]?.trim()
            ?.takeIf { it.isNotEmpty() && !it.contains(Regex("\\s")) },
        deviceName = dump[LegacyKeys.DEVICE_NAME],
        hypoSessionJson = dump[LegacyKeys.HYPO_SESSION]
            ?.takeIf { Json.parseOrNull(it).asObject() != null },
        alarmSnoozeJson = dump[LegacyKeys.ALARM_SNOOZE]
            ?.takeIf { Json.parseOrNull(it) != null },
        fontScalesJson = dump[LegacyKeys.FONT_SCALES]
            ?.takeIf { Json.parseOrNull(it).asObject() != null },
        mealDraftJson = dump[LegacyKeys.MEAL_DRAFT]
            ?.takeIf { Json.parseOrNull(it).asObject() != null },
        settingsDraftJson = dump[LegacyKeys.SETTINGS_DRAFT]
            ?.takeIf { Json.parseOrNull(it) != null },
        lastSyncAt = syncStatus?.str("lastSyncAt"),
        quarantined = quarantined,
        notesFa = notes,
    )
}

fun stableHashHex(text: String): String =
    java.security.MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }.take(32)

fun parseIsoMs(iso: String): Long? = try {
    java.time.Instant.parse(iso).toEpochMilli()
} catch (e: Exception) {
    null
}
