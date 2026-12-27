package ir.example.diabetesapp.data

import ir.example.diabetesapp.sync.ActionOutcome
import ir.example.diabetesapp.sync.EndpointRules
import ir.example.diabetesapp.sync.MutationQueue
import ir.example.diabetesapp.sync.PairOutcome
import ir.example.diabetesapp.sync.SyncClient
import ir.example.diabetesapp.sync.SyncQueueTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Coordinates pairing, queue flush and sync status. All network + Room
 * work runs on IO; a single mutex serializes flushes (the 1.8.21
 * syncingRef guard) so reconnect/focus/timer triggers cannot double-send.
 *
 * Flush triggers expected from the platform layer: app start, network
 * regain, foreground, and a periodic WorkManager job while pending > 0.
 * Server outage never blocks local recording or alarms.
 */
class SyncRepository(
    private val db: AppDatabase,
    private val prefs: AppPrefs,
    private val secure: SecureStore,
    private val client: SyncClient,
) {
    val queue = MutationQueue(RoomQueueStore(db.mutations()))
    private val flushMutex = Mutex()

    enum class ConnectionState {
        /** No endpoint: full local mode on this phone, not synced. */
        LOCAL_ONLY,
        /** Endpoint + readable token. */
        PAIRED,
        /** Endpoint set, token missing/unreadable, was paired before. */
        RE_PAIR_NEEDED,
        /** Endpoint set but never paired: treat as local, ask manager. */
        UNPAIRED,
    }

    suspend fun connectionState(): ConnectionState {
        val cfg = prefs.syncConfigNow()
        if (cfg.endpoint.isBlank()) return ConnectionState.LOCAL_ONLY
        return when (secure.readToken()) {
            is SecureStore.ReadResult.Present -> ConnectionState.PAIRED
            else -> if (cfg.wasPaired) ConnectionState.RE_PAIR_NEEDED
            else ConnectionState.UNPAIRED
        }
    }

    /**
     * Pair and persist atomically: token to Keystore first, endpoint to
     * DataStore only after the token is durable. The one-time code is
     * never stored. On any failure the previous config is untouched.
     */
    suspend fun pair(
        endpoint: String,
        alternateEndpoint: String,
        code: String,
        deviceName: String,
    ): PairOutcome = withContext(Dispatchers.IO) {
        EndpointRules.errorFa(alternateEndpoint)?.let {
            return@withContext PairOutcome.Failed(it)
        }
        // The alternate typed for this attempt is used for the pairing
        // request itself, not only stored for later: on a network that
        // filters the primary route, pairing is exactly when the
        // second route is needed.
        when (val r = client.pair(
            endpoint, code, deviceName,
            alternateEndpointOverride = alternateEndpoint,
        )) {
            is PairOutcome.Failed -> r
            is PairOutcome.Paired -> {
                if (!secure.writeToken(r.token)) {
                    PairOutcome.Failed(
                        "توکن روی این گوشی ذخیره نشد؛ جفت‌سازی کامل نشد. " +
                            "ثبت و محاسبه روی گوشی ادامه دارد.",
                    )
                } else {
                    prefs.saveConnection(
                        endpoint, alternateEndpoint, deviceName, r.deviceId,
                    )
                    r
                }
            }
        }
    }

    /**
     * Disconnect: local token + connection cleared, log and queue stay.
     * The family server has no self-revoke route, so the device token
     * remains valid server-side until the server manager revokes it
     * there; the UI wording must not claim otherwise.
     */
    suspend fun disconnect() {
        secure.clearToken()
        prefs.clearConnection()
    }

    suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) =
        prefs.saveSyncStatus(atMs, errorFa)

    /** Read action (e.g. getState). Null message = not paired. */
    suspend fun callReadAction(
        action: String,
        args: Map<String, Any?>,
    ): ActionOutcome? = withContext(Dispatchers.IO) {
        val cfg = prefs.syncConfigNow()
        val token = (secure.readToken() as? SecureStore.ReadResult.Present)?.value
            ?: return@withContext null
        if (cfg.endpoint.isBlank()) return@withContext null
        client.callAction(cfg.endpoint, token, action, args)
    }

    /**
     * Flush the offline queue once. Safe to call from every trigger;
     * concurrent calls collapse. Updates last-sync status for the UI:
     * last success time, queued count comes from the queue itself, and
     * a plain error — never "no internet" when the server answered.
     */
    suspend fun flushQueue(
        includeFailed: Boolean = false,
        onlyFailedId: String? = null,
    ): MutationQueue.FlushReport? = flushMutex.withLock {
        withContext(Dispatchers.IO) {
            val cfg = prefs.syncConfigNow()
            val token = (secure.readToken() as? SecureStore.ReadResult.Present)
                ?.value ?: return@withContext null
            if (cfg.endpoint.isBlank()) return@withContext null
            val transport = SyncQueueTransport(
                client, { cfg.endpoint }, { token },
            )
            val report = queue.flush(transport, includeFailed, onlyFailedId)
            val now = System.currentTimeMillis()
            when {
                report.sent > 0 && !report.stoppedEarly ->
                    prefs.saveSyncStatus(now, null)
                report.sent > 0 ->
                    prefs.saveSyncStatus(
                        now,
                        "بخشی از ثبت‌ها فرستاده شد؛ بقیه در صف ماندند. " +
                            (report.stopReasonFa ?: ""),
                    )
                report.stoppedEarly ->
                    prefs.saveSyncStatus(
                        cfg.lastSyncAtMs,
                        (report.stopReasonFa ?: "") +
                            " ثبت‌ها در صف ارسال ماندند و خودشان دوباره فرستاده می‌شوند.",
                    )
            }
            report
        }
    }
}
