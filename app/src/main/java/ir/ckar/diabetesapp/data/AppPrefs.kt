package ir.ckar.diabetesapp.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Non-sensitive per-phone preferences (DataStore). The endpoint is
 * manager-entered configuration, never a baked-in default; the token
 * is NOT here (SecureStore). Hypo session and alarm snooze live here so
 * they survive process death exactly like their localStorage versions.
 */
private val Context.dataStore by preferencesDataStore(name = "app-prefs")

class AppPrefs(private val context: Context) {

    data class SyncConfig(
        val endpoint: String = "",
        val alternateEndpoint: String = "",
        val deviceName: String = "",
        val deviceId: String? = null,
        val wasPaired: Boolean = false,
        val lastSyncAtMs: Long? = null,
        val lastSyncErrorFa: String? = null,
        val migrationDone: Boolean = false,
    )

    val syncConfig: Flow<SyncConfig> = context.dataStore.data.map { p ->
        SyncConfig(
            endpoint = p[ENDPOINT].orEmpty(),
            alternateEndpoint = p[ALT_ENDPOINT].orEmpty(),
            deviceName = p[DEVICE_NAME].orEmpty(),
            deviceId = p[DEVICE_ID],
            wasPaired = p[WAS_PAIRED] ?: false,
            lastSyncAtMs = p[LAST_SYNC_AT],
            lastSyncErrorFa = p[LAST_SYNC_ERROR],
            migrationDone = p[MIGRATION_DONE] ?: false,
        )
    }

    suspend fun syncConfigNow(): SyncConfig = syncConfig.first()

    /**
     * Persist endpoint+device after the token is durably stored.
     * Order matters (1.8.21 saveApiConfigAsync): token first, endpoint
     * second, so a storage failure never leaves a half-paired phone.
     */
    suspend fun saveConnection(
        endpoint: String,
        alternateEndpoint: String,
        deviceName: String,
        deviceId: String?,
    ) {
        context.dataStore.edit { p ->
            p[ENDPOINT] = endpoint.trim()
            p[ALT_ENDPOINT] = alternateEndpoint.trim()
            p[DEVICE_NAME] = deviceName
            if (deviceId != null) p[DEVICE_ID] = deviceId else p.remove(DEVICE_ID)
            p[WAS_PAIRED] = endpoint.isNotBlank()
        }
    }

    /** Disconnect/revoke: clear connection only; log and queue stay. */
    suspend fun clearConnection() {
        context.dataStore.edit { p ->
            p.remove(ENDPOINT); p.remove(ALT_ENDPOINT); p.remove(DEVICE_ID)
            p[WAS_PAIRED] = false
            p.remove(LAST_SYNC_AT); p.remove(LAST_SYNC_ERROR)
        }
    }

    suspend fun saveSyncStatus(lastSyncAtMs: Long?, errorFa: String?) {
        context.dataStore.edit { p ->
            if (lastSyncAtMs != null) p[LAST_SYNC_AT] = lastSyncAtMs
            if (errorFa != null) p[LAST_SYNC_ERROR] = errorFa
            else p.remove(LAST_SYNC_ERROR)
        }
    }

    suspend fun setMigrationDone() {
        context.dataStore.edit { it[MIGRATION_DONE] = true }
    }

    /* Opaque JSON blobs owned by their feature layers. */
    suspend fun blob(key: String): String? =
        context.dataStore.data.map { it[stringPreferencesKey(key)] }.first()

    suspend fun putBlob(key: String, value: String?) {
        context.dataStore.edit { p ->
            val k = stringPreferencesKey(key)
            if (value == null) p.remove(k) else p[k] = value
        }
    }

    /* Synchronous mirror for small state that must not be lost if
     * the process dies right after a tap (daily-tip rotation). */
    fun blobSync(key: String): String? =
        context.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE)
            .getString(key, null)

    fun putBlobSync(key: String, value: String?): Boolean {
        val editor = context
            .getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE).edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        return editor.commit()
    }

    companion object {
        const val KEY_HYPO_SESSION = "hypo-session-json"
        const val KEY_ALARM_SNOOZE = "alarm-snooze-json"
        const val KEY_FONT_SCALES = "font-scales-json"
        const val KEY_MEAL_DRAFT = "meal-draft-json"
        const val KEY_SETTINGS_DRAFT = "settings-draft-json"
        private const val SYNC_PREFS = "app-prefs-sync"

        private val ENDPOINT = stringPreferencesKey("sync-endpoint")
        private val ALT_ENDPOINT = stringPreferencesKey("sync-alternate-endpoint")
        private val DEVICE_NAME = stringPreferencesKey("device-name")
        private val DEVICE_ID = stringPreferencesKey("device-id")
        private val WAS_PAIRED = booleanPreferencesKey("was-paired")
        private val LAST_SYNC_AT = longPreferencesKey("last-sync-at-ms")
        private val LAST_SYNC_ERROR = stringPreferencesKey("last-sync-error-fa")
        private val MIGRATION_DONE = booleanPreferencesKey("legacy-migration-done")
    }
}
