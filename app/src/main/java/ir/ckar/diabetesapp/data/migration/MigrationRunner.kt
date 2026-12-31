package ir.ckar.diabetesapp.data.migration

import ir.ckar.diabetesapp.data.AppDatabase
import ir.ckar.diabetesapp.data.AppPrefs
import ir.ckar.diabetesapp.data.CustomFoodEntity
import ir.ckar.diabetesapp.data.EducationReadEntity
import ir.ckar.diabetesapp.data.EntryEntity
import ir.ckar.diabetesapp.data.FavoriteEntity
import ir.ckar.diabetesapp.data.RoomQueueStore
import ir.ckar.diabetesapp.data.SecureStore
import ir.ckar.diabetesapp.data.SettingsEntity
import ir.ckar.diabetesapp.data.UnknownFoodEntity
import ir.ckar.diabetesapp.data.UsualMealEntity
import ir.ckar.diabetesapp.sync.EndpointRules
import ir.ckar.diabetesapp.sync.Json
import ir.ckar.diabetesapp.sync.list
import ir.ckar.diabetesapp.sync.num
import ir.ckar.diabetesapp.sync.str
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
        val identicalCounts = mutableMapOf<String, Int>()
        for (e in plan.localEntries) {
            /* test48: id-less entries get a stable content id;
               a crash before migrationDone re-runs into dedupe,
               not duplicates. */
            val mutationId = e.str("clientMutationId") ?: run {
                val hash = stableHashHex(
                    Json.stringify(e, canonical = true))
                val n = identicalCounts.getOrDefault(hash, 0)
                identicalCounts[hash] = n + 1
                if (n == 0) "legacy-entry-$hash"
                else "legacy-entry-$hash-$n"
            }
            if (db.entries().byClientMutationId(mutationId) != null) {
                continue
            }
            val kind = e.str("kind") ?: continue
            val status = e.str("status") ?: continue
            val occurredAt = e.str("occurredAt") ?: continue
            db.entries().insert(
                EntryEntity(
                    serverId = (e["id"] as? ir.ckar.diabetesapp.sync.JsonNumber)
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
            notes.add("تنظیمات قدیمی با تنظیمات فعلی فرق داشت و خودکار عوض نشد. مدیر باید انتخاب کند.")
        }

        // PIN hash into encrypted storage (never plaintext prefs).
        var pinFailed = false
        if (plan.pinHash != null &&
            secure.readPinHash() is SecureStore.ReadResult.Absent
        ) {
            if (!secure.writePinHash(plan.pinHash)) {
                pinFailed = true
                notes.add("رمز مدیر قدیمی ذخیره نشد؛ مهاجرت کامل حساب نشد و دوباره تلاش می‌شود.")
            }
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

        /* Connection moves only as a same-origin pair (test48):
           - an existing native endpoint never receives the legacy
             token;
           - the legacy endpoint is imported only with its own
             legacy token, or with no token at all (re-pair), or
             when the stored token IS that same legacy token. */
        var tokenImported = false
        var endpointImported = false
        val cfg = prefs.syncConfigNow()
        val existingToken = secure.readToken()
        if (cfg.endpoint.isBlank() && plan.endpoint != null &&
            EndpointRules.isUsable(plan.endpoint)
        ) {
            val storedMatchesLegacy = existingToken is
                SecureStore.ReadResult.Present &&
                plan.legacyPlainToken != null &&
                existingToken.value == plan.legacyPlainToken
            val noStoredToken = existingToken is
                SecureStore.ReadResult.Absent
            if (noStoredToken || storedMatchesLegacy) {
                if (noStoredToken && plan.legacyPlainToken != null) {
                    tokenImported =
                        secure.writeToken(plan.legacyPlainToken)
                }
                prefs.saveConnection(
                    endpoint = plan.endpoint,
                    alternateEndpoint = cfg.alternateEndpoint,
                    deviceName = plan.deviceName ?: cfg.deviceName,
                    deviceId = cfg.deviceId,
                )
                endpointImported = true
                if (!tokenImported && !storedMatchesLegacy) {
                    notes.add("آدرس سرور منتقل شد، ولی توکنی نبود. دوباره جفت‌سازی لازم است.")
                }
            } else {
                notes.add("توکن فعلی گوشی با آدرس قدیمی جفت نیست؛ هیچ‌کدام خودکار عوض نشد. دوباره جفت‌سازی کن.")
            }
        } else if (cfg.endpoint.isNotBlank() &&
            plan.legacyPlainToken != null &&
            existingToken is SecureStore.ReadResult.Absent
        ) {
            notes.add("اتصال فعلی گوشی نگه داشته شد و توکن قدیمی روی آن نصب نشد.")
        }

        // Per-phone blobs.
        plan.hypoSessionJson?.let { prefs.putBlob(AppPrefs.KEY_HYPO_SESSION, it) }
        plan.alarmSnoozeJson?.let { prefs.putBlob(AppPrefs.KEY_ALARM_SNOOZE, it) }
        plan.fontScalesJson?.let { prefs.putBlob(AppPrefs.KEY_FONT_SCALES, it) }
        plan.mealDraftJson?.let { prefs.putBlob(AppPrefs.KEY_MEAL_DRAFT, it) }
        plan.settingsDraftJson?.let {
            prefs.putBlob(AppPrefs.KEY_SETTINGS_DRAFT, it)
        }

        /* Incomplete migration (PIN save failed) must not be
           marked done; the next launch retries idempotently. */
        if (!pinFailed) prefs.setMigrationDone()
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
