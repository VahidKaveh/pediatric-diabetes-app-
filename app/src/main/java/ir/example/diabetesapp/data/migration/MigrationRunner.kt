package ir.example.diabetesapp.data.migration

import ir.example.diabetesapp.data.AppDatabase
import ir.example.diabetesapp.data.AppPrefs
import ir.example.diabetesapp.data.CustomFoodEntity
import ir.example.diabetesapp.data.EducationReadEntity
import ir.example.diabetesapp.data.EntryEntity
import ir.example.diabetesapp.data.FavoriteEntity
import ir.example.diabetesapp.data.RoomQueueStore
import ir.example.diabetesapp.data.SecureStore
import ir.example.diabetesapp.data.SettingsEntity
import ir.example.diabetesapp.data.UnknownFoodEntity
import ir.example.diabetesapp.data.UsualMealEntity
import ir.example.diabetesapp.sync.EndpointRules
import ir.example.diabetesapp.sync.Json
import ir.example.diabetesapp.sync.list
import ir.example.diabetesapp.sync.num
import ir.example.diabetesapp.sync.str
import java.time.Instant

/**
 * Applies a [LegacyMigrationPlan] (from a backup-assisted dump or an
 * approved one-time reader) into Room/DataStore/SecureStore.
 *
 * Safety rules:
 *  - Idempotent: queue insert ignores existing ids; entries dedupe by
 *    clientMutationId; re-running after a crash mid-migration is safe.
 *  - Existing native data wins: settings are written only when the
 *    native settings row is absent/unconfigured.
 *  - The legacy plaintext token (if any) is used only when SecureStore
 *    has no token, and is then stored encrypted; it is never logged.
 *  - Endpoint is accepted only if it passes EndpointRules.
 *  - migrationDone is set last, after everything else succeeded.
 * Call off the main thread.
 */
class MigrationRunner(
    private val db: AppDatabase,
    private val prefs: AppPrefs,
    private val secure: SecureStore,
) {
    data class Result(
        val queuedImported: Int,
        val entriesImported: Int,
        val settingsImported: Boolean,
        val endpointImported: Boolean,
        val tokenImported: Boolean,
        val quarantinedKeys: List<String>,
        val notesFa: List<String>,
    )

    suspend fun apply(plan: LegacyMigrationPlan): Result {
        val notes = plan.notesFa.toMutableList()

        // Queue first: unsynced writes are the most perishable data.
        // Insert verbatim (state/reason/seq preserved); existing ids are
        // ignored, never overwritten, so re-running is safe.
        val store = RoomQueueStore(db.mutations())
        var queued = 0
        for (m in plan.queue) {
            if (store.insert(m)) queued++
        }

        // Local-mode entries.
        var entries = 0
        val nowIso = Instant.now().toString()
        for (e in plan.localEntries) {
            val mutationId = e.str("clientMutationId")
            if (mutationId != null &&
                db.entries().byClientMutationId(mutationId) != null
            ) continue
            val kind = e.str("kind") ?: continue
            val status = e.str("status") ?: continue
            val occurredAt = e.str("occurredAt") ?: continue
            db.entries().insert(
                EntryEntity(
                    serverId = (e["id"] as? ir.example.diabetesapp.sync.JsonNumber)
                        ?.toLongOrNull()?.takeIf { it > 0 },
                    clientMutationId = mutationId,
                    kind = kind, status = status,
                    occurredAt = occurredAt,
                    occurredAtMs = parseIsoMs(occurredAt) ?: 0L,
                    payloadJson = Json.stringify(e["payload"] ?: emptyMap<String, Any?>()),
                    historyJson = Json.stringify(e["history"] ?: emptyList<Any?>()),
                    deletedAt = e.str("deletedAt"),
                    corrupt = e["corrupt"] == true,
                    syncState = "LOCAL_ONLY",
                    createdAt = e.str("createdAt") ?: nowIso,
                    updatedAt = e.str("updatedAt") ?: nowIso,
                ),
            )
            entries++
        }

        // Settings only into an unconfigured native install.
        var settingsImported = false
        val existing = db.settings().get()
        if (plan.localSettings != null &&
            (existing == null || existing.settingsUpdatedAt == null)
        ) {
            val updatedAt = plan.localSettings["settingsUpdatedAt"] as? String
            if (updatedAt != null) {
                db.settings().put(
                    SettingsEntity(
                        settingsJson = Json.stringify(plan.localSettings),
                        settingsUpdatedAt = updatedAt,
                    ),
                )
                settingsImported = true
            }
        } else if (plan.localSettings != null) {
            notes.add("تنظیمات قدیمی با تنظیمات فعلی فرق داشت و خودکار عوض نشد؛ مدیر باید انتخاب کند.")
        }

        // PIN hash into encrypted storage (never plaintext prefs).
        if (plan.pinHash != null &&
            secure.readPinHash() is SecureStore.ReadResult.Absent
        ) {
            secure.writePinHash(plan.pinHash)
        }

        // Foods / favorites / meals / education.
        for (f in plan.customFoods) {
            val key = f.str("clientKey") ?: continue
            db.foods().putCustomFood(
                CustomFoodEntity(
                    clientKey = key,
                    name = f.str("name").orEmpty(),
                    labelCarbsG = f.num("labelCarbsG") ?: 0.0,
                    labelFatG = f.num("labelFatG"),
                    labelProteinG = f.num("labelProteinG"),
                    labelAmount = f.num("labelAmount") ?: 0.0,
                    labelUnit = f.str("labelUnit").orEmpty(),
                    zeroConfirmed = f["zeroConfirmed"] == true,
                ),
            )
        }
        for (u in plan.unknownFoods) {
            val name = u.str("name")?.trim().orEmpty()
            if (name.isEmpty()) continue
            db.foods().putUnknownFood(
                UnknownFoodEntity(
                    clientKey = u.str("clientKey")?.takeIf { it.length >= 8 }
                        ?: "legacy-${name.hashCode()}",
                    name = name,
                    eaten = u.num("eaten") ?: 0.0,
                    unitFa = u.str("unitFa").orEmpty(),
                ),
            )
        }
        plan.favorites.forEach { db.foods().addFavorite(FavoriteEntity(it)) }
        val existingMeals = db.foods().usualMeals().map { it.name }.toSet()
        for (m in plan.usualMeals) {
            val name = m.str("name")?.trim().orEmpty()
            if (name.isEmpty() || name in existingMeals) continue
            db.foods().insertUsualMeal(
                UsualMealEntity(
                    name = name,
                    itemsJson = Json.stringify(m.list("items") ?: emptyList<Any?>()),
                ),
            )
        }
        plan.educationRead.forEach {
            db.foods().markEducation(EducationReadEntity(it))
        }

        // Connection: endpoint from legacy config, token preferably the
        // surviving SecureStore one; plaintext legacy token last resort.
        var tokenImported = false
        if (secure.readToken() is SecureStore.ReadResult.Absent &&
            plan.legacyPlainToken != null
        ) {
            tokenImported = secure.writeToken(plan.legacyPlainToken)
        }
        var endpointImported = false
        val cfg = prefs.syncConfigNow()
        if (cfg.endpoint.isBlank() && plan.endpoint != null &&
            EndpointRules.isUsable(plan.endpoint)
        ) {
            val hasToken = secure.readToken() is SecureStore.ReadResult.Present
            prefs.saveConnection(
                endpoint = plan.endpoint,
                alternateEndpoint = cfg.alternateEndpoint,
                deviceName = plan.deviceName ?: cfg.deviceName,
                deviceId = cfg.deviceId,
            )
            endpointImported = true
            if (!hasToken) {
                notes.add("آدرس سرور منتقل شد ولی توکنی نبود؛ دوباره جفت‌سازی لازم است.")
            }
        }

        // Per-phone blobs.
        plan.hypoSessionJson?.let { prefs.putBlob(AppPrefs.KEY_HYPO_SESSION, it) }
        plan.alarmSnoozeJson?.let { prefs.putBlob(AppPrefs.KEY_ALARM_SNOOZE, it) }
        plan.fontScalesJson?.let { prefs.putBlob(AppPrefs.KEY_FONT_SCALES, it) }
        plan.mealDraftJson?.let { prefs.putBlob(AppPrefs.KEY_MEAL_DRAFT, it) }
        plan.settingsDraftJson?.let {
            prefs.putBlob(AppPrefs.KEY_SETTINGS_DRAFT, it)
        }

        prefs.setMigrationDone()
        return Result(
            queuedImported = queued,
            entriesImported = entries,
            settingsImported = settingsImported,
            endpointImported = endpointImported,
            tokenImported = tokenImported,
            quarantinedKeys = plan.quarantined.keys.toList(),
            notesFa = notes,
        )
    }
}
