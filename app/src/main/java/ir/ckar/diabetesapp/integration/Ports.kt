package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.platform.WidgetSnapshot
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome

/* Seams between the pure app controller and Android / network.
 * Production impls live in AndroidPorts.kt; unit tests use fakes and
 * synthetic data only — the live family server is never called here. */

/** One stored log row: identity columns + open-ended payload map. */
data class StoredEntry(
    val localId: Long = 0,
    val serverId: Long? = null,
    val clientMutationId: String? = null,
    val kind: String,
    val status: String,
    val occurredAtIso: String,
    val occurredAtMs: Long,
    val payload: Map<String, Any?> = emptyMap(),
    val history: List<Map<String, Any?>> = emptyList(),
    val deletedAtIso: String? = null,
    val corrupt: Boolean = false,
    /** SYNCED | QUEUED | FAILED | LOCAL_ONLY */
    val syncState: String = "LOCAL_ONLY",
    /* test29: server updatedAt this local copy is based on, when the
       server sends one. Sent back as expectedVersion on update/delete
       (unknown fields are ignored by the live server today; full CAS
       needs a server change). */
    val baseUpdatedAtIso: String? = null,
)

interface LogStore {
    suspend fun allEntries(): List<StoredEntry>
    /** Insert or update by clientMutationId/localId; returns stored row. */
    suspend fun upsert(entry: StoredEntry): StoredEntry
    suspend fun deleteLocalEntry(clientMutationId: String): Boolean = false
    suspend fun settings(): Pair<Map<String, Any?>?, String?> // json, updatedAt
    suspend fun saveSettings(
        settings: Map<String, Any?>, updatedAtIso: String?,
        reasonFa: String, doctorConfirmed: Boolean,
        before: Map<String, Any?>?,
    )
    suspend fun customFoods(): List<Map<String, Any?>>
    suspend fun saveCustomFood(food: Map<String, Any?>)
    suspend fun unknownFoods(): List<Map<String, Any?>>
    suspend fun favorites(): List<String>
    suspend fun usualMeals(): List<Map<String, Any?>>
    suspend fun educationRead(): List<String>
    suspend fun markEducationRead(cardId: String) {}
    suspend fun importBackupRows(
        entries: List<StoredEntry>,
        customFoods: List<Map<String, Any?>>,
        unknownFoods: List<Map<String, Any?>>,
        favorites: List<String>,
        usualMeals: List<Map<String, Any?>>,
        educationRead: List<String>,
    )
}

data class SyncConfigState(
    val endpoint: String = "",
    val alternateEndpoint: String = "",
    val deviceName: String = "",
    val deviceId: String? = null,
    val wasPaired: Boolean = false,
    val lastSyncAtMs: Long? = null,
    val lastSyncErrorFa: String? = null,
    val migrationDone: Boolean = false,
)

interface PrefsStore {
    suspend fun syncConfig(): SyncConfigState
    suspend fun blob(key: String): String?
    suspend fun putBlob(key: String, value: String?)
    suspend fun setMigrationDone()
    /** Synchronous durable blob (commit, not apply). Used for the
     * daily-tip rotation so «خواندم» / shown state survives the
     * app being closed immediately after. */
    fun blobSync(key: String): String? = null
    fun putBlobSync(key: String, value: String?): Boolean = false
}

sealed interface SecretRead {
    data class Present(val value: String) : SecretRead
    data object Absent : SecretRead
    data object Unreadable : SecretRead
}

interface SecretStore {
    fun readToken(): SecretRead
    fun readPinHash(): SecretRead
    fun writePinHash(hash: String?): Boolean
}

/** Pairing / queue / read actions. Implemented over SyncRepository. */
interface SyncPort {
    suspend fun pair(
        endpoint: String, alternate: String, code: String, deviceName: String,
    ): PairOutcome
    suspend fun disconnect()
    /** Enqueue a write (PIN writes are refused by the queue itself). */
    suspend fun enqueue(
        action: String, args: Map<String, Any?>,
        localEntry: Map<String, Any?>?,
    ): String? // clientMutationId, null if refused
    suspend fun flush(
        includeFailed: Boolean = false,
        excludeActions: Set<String> = emptySet(),
    ): MutationQueue.FlushReport?
    suspend fun queueCounts(): Pair<Int, Int> // pending, failed
    suspend fun callRead(action: String, args: Map<String, Any?>): ActionOutcome?
    /** Online-only PIN write; never queued, PIN never persisted. */
    suspend fun callPinWrite(action: String, args: Map<String, Any?>): ActionOutcome?
    /** Persist last successful sync time / last plain error for UI. */
    suspend fun saveSyncStatus(atMs: Long?, errorFa: String?)
    /** Fill server ids into held updateEntry queue items. */
    suspend fun resolveUpdateIds(
        serverIdsByMutation: Map<String, Any?>,
        versionsByMutation: Map<String, String?> = emptyMap(),
    ): Int
    /** Mutation ids still PENDING / FAILED in the offline queue. */
    suspend fun queuePendingIds(): Set<String> = emptySet()
    suspend fun queueFailedIds(): Set<String> = emptySet()
    /** Read-only view of parked/failed queue mutations for the Sync screen. */
    suspend fun failedItems(): List<FailedQueueItem> = emptyList()
    /** Retry one parked mutation (if [id] != null) or all parked mutations. */
    suspend fun retryFailed(id: String? = null): MutationQueue.FlushReport? =
        flush(includeFailed = true)
    /** Actions still PENDING, for pull-before-flush conflict checks. */
    suspend fun queuePendingActions(): List<String> = emptyList()
    /** test42: attach the written duplicate-window reason to a
     *  parked meal mutation before retrying it. */
    suspend fun addFailedDuplicateReason(
        id: String, reason: String,
    ): Boolean = false
    suspend fun deleteFailed(id: String): Boolean = false
    suspend fun deleteQueuedOrFailed(id: String): Boolean = false
}

data class FailedQueueItem(
    val clientMutationId: String,
    val action: String,
    val failedReasonFa: String?,
    val failedAtMs: Long?,
    val localEntry: Map<String, Any?>? = null,
    /** test42: server refused only for the missing duplicate
     *  reason; the inbox asks for it before retry. */
    val needsDuplicateReason: Boolean = false,
)

/**
 * One alarm occurrence the domain wants armed. [id] is
 * occurrence-scoped (leader check + due time); [atMs] is the
 * original due time and never moves on refresh, so پیگیری
 * identity is stable until the domain stops wanting the check.
 */
data class PlatformAlarm(
    val id: String,
    val kind: String,
    val atMs: Long,
    val titleFa: String,
    val bodyFa: String,
    val destination: String,
    val baseIds: List<String> = listOf(id),
    val actionKinds: List<String> = listOf(kind),
    val urgent: Boolean = false,
    val repeatMinutes: Int = 15,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    val bypassSilentDnd: Boolean = true,
)

interface PlatformPort {
    fun scheduleAlarms(alarms: List<PlatformAlarm>)
    fun cancelAlarm(id: String)
    fun updateWidget(snapshot: WidgetSnapshot)
    fun enqueueSyncWork()
    fun notifySync(titleFa: String, bodyFa: String)
    /** test57: one-time notice that a deterministic doctor rule
     *  changed basal/coefficient (or today's basal is reduced).
     *  Tapping it must open the titration explanation page
     *  (Destination.TITRATION), never ANALYSIS. [changeKey] is the
     *  applied/daily key so each change keeps its own notice. */
    fun notifyTitrationChange(
        changeKey: String, titleFa: String, bodyFa: String,
    ) = notifySync(titleFa, bodyFa)
    /** High-importance follow-up advice (correction dose due,
     *  still-low hypo, ketone step) after a value entered from
     *  the notification/watch, where no screen is being watched. */
    fun notifyAdvice(
        titleFa: String, bodyFa: String, destination: String,
        sound: Boolean = true, vibrate: Boolean = true,
        bypassSilentDnd: Boolean = true,
    ) {}
    /** Heads-up for a new family message; stays until seen. */
    fun notifyFamilyMessage(messageId: String, titleFa: String, bodyFa: String) {}
    /** test48: cancel one-shot advice notifications (superseded). */
    fun cancelAdvice() {}
    fun cancelTitrationChange() {}
    fun cancelFamilyMessage(messageId: String) {}
    /** test51: one-shot "new version available" notification;
     *  tap opens Home (update card). Cancel after update. */
    fun notifyAppUpdate(versionName: String?, versionCode: Long) {}
    /** False when notifications are blocked (permission/channel):
     *  the one-time notice must not be consumed then. */
    fun appUpdateNoticeEligible(): Boolean = true
    /** Version code of our update notification in the tray, or 0;
     *  used to confirm a pending post of exactly that version
     *  without alerting twice. */
    fun appUpdateNoticeActiveVersion(): Long = 0
    fun cancelAppUpdateNotice() {}
    /** Legacy WebView data present on disk (detect only, never parse). */
    fun legacyWebViewPresent(): Boolean
    fun legacyTokenPresent(): Boolean
    fun appVersionCode(): Long = 0
    /** Download + verify (sha256, package, newer version, same
     *  signing certificate) + open system installer. Returns an
     *  error text, or null when installer was opened. Install
     *  itself always needs the user's confirmation there. */
    suspend fun downloadAndInstallUpdate(
        url: String, sha256: String, expectedVersionCode: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): String? = "به‌روزرسانی روی این گوشی در دسترس نیست."
}

/** One-shot effects the Activity performs (share sheet / SAF). */
sealed interface AppEffect {
    data class ShareTextFile(
        val fileName: String, val mimeType: String,
        val titleFa: String, val content: String,
        // Structured doctor-report PDF (test33): table rows, not
        // pipe-joined text lines.
        val pdfDoctorRows:
            List<ir.ckar.diabetesapp.domain.DoctorTableRow>? = null,
        val pdfFoodRows:
            List<ir.ckar.diabetesapp.domain.FoodReportRow> = emptyList(),
        val pdfStatsLinesFa: List<String> = emptyList(),
    ) : AppEffect
    data class SaveTextFile(
        val fileName: String, val mimeType: String, val content: String,
    ) : AppEffect
    data object PickBackupFile : AppEffect
}
