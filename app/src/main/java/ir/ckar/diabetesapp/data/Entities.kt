package ir.ckar.diabetesapp.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room schema v1 (native). Payloads stay JSON text: the entry payload is
 * an open-ended record shared with the family server, and unknown fields
 * must round-trip untouched. Columns exist only for what the app queries
 * by: identity, kind/status, time, sync state.
 *
 * Identity rules:
 *  - clientMutationId is the cross-device idempotency identity (unique).
 *  - serverId is the server's numeric id once known; local-only rows
 *    have serverId = null and a negative local id is never sent.
 *  - localId is this phone's row id only.
 */

@Entity(
    tableName = "entries",
    indices = [
        Index(value = ["clientMutationId"], unique = true),
        Index(value = ["occurredAtMs"]),
        Index(value = ["kind", "status"]),
    ],
)
data class EntryEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0,
    val serverId: Long? = null,
    val clientMutationId: String? = null,
    val kind: String,
    val status: String,
    val occurredAt: String,
    val occurredAtMs: Long,
    val payloadJson: String,
    val historyJson: String = "[]",
    val deletedAt: String? = null,
    val corrupt: Boolean = false,
    /** SYNCED | QUEUED | FAILED | LOCAL_ONLY */
    val syncState: String = "LOCAL_ONLY",
    val createdAt: String,
    val updatedAt: String,
    /** Server version this row is based on (CAS expectedVersion);
        kept apart from local updatedAt (schema v2, test48). */
    val baseUpdatedAtIso: String? = null,
)

@Entity(tableName = "mutation_queue")
data class MutationEntity(
    @PrimaryKey val clientMutationId: String,
    val action: String,
    val argsJson: String,
    val localEntryJson: String? = null,
    /** PENDING | FAILED */
    val state: String,
    val failedReasonFa: String? = null,
    val failedAtMs: Long? = null,
    val attempts: Int = 0,
    val createdAtMs: Long,
    val seq: Long,
)

/** Single-row settings (id = 1). settingsUpdatedAt is the CAS version. */
@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 1,
    val settingsJson: String,
    val settingsUpdatedAt: String? = null,
)

@Entity(tableName = "settings_history")
data class SettingsHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val changedAt: String,
    val actor: String,
    val reason: String,
    val doctorConfirmed: Boolean,
    val beforeJson: String,
    val afterJson: String,
)

@Entity(tableName = "custom_foods")
data class CustomFoodEntity(
    @PrimaryKey val clientKey: String,
    val name: String,
    val labelCarbsG: Double,
    val labelFatG: Double? = null,
    val labelProteinG: Double? = null,
    val labelAmount: Double,
    val labelUnit: String,
    val zeroConfirmed: Boolean = false,
)

@Entity(tableName = "unknown_foods")
data class UnknownFoodEntity(
    @PrimaryKey val clientKey: String,
    val name: String,
    val eaten: Double,
    val unitFa: String,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val foodId: String)

@Entity(tableName = "usual_meals")
data class UsualMealEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val itemsJson: String,
)

@Entity(tableName = "education_read")
data class EducationReadEntity(@PrimaryKey val cardId: String)

/**
 * Local idempotency ledger mirroring 1.8.21 `processed`: binds a
 * clientMutationId to the action + body fingerprint + result, so a
 * replayed local write returns the original result and a same-key
 * different-body write is a mismatch, never a silent duplicate.
 */
@Entity(tableName = "processed_mutations")
data class ProcessedMutationEntity(
    @PrimaryKey val clientMutationId: String,
    val action: String,
    val bodyFingerprint: String,
    val resultId: Long? = null,
    val processedAtMs: Long,
)
