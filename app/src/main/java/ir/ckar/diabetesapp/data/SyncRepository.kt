package ir.ckar.diabetesapp.data

import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.EndpointRules
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome
import ir.ckar.diabetesapp.sync.SyncClient
import ir.ckar.diabetesapp.sync.SyncQueueTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest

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
    /* test48: pair/disconnect/read/flush snapshot are serialized
       on one lock, and the token carries its connection binding
       (SecureStore.writeTokenBound). A reader therefore sees one
       complete connection generation — never token B with
       address A — and a failed save leaves the old one intact. */
    private val connectionMutex = Mutex()

    companion object {
        /** Stable family/server identity: endpoint AND token.
            Same endpoint with another family's token is another
            connection (DeepSeek review test48); queued writes
            bound to one must never flush under the other. */
        fun connectionIdFor(endpoint: String, token: String? = null): String? {
            val v = endpoint.trim().trimEnd('/').lowercase()
            if (v.isBlank()) return null
            val material = if (token.isNullOrBlank()) v
                else "${v.length}:$v\n$token"
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(material.toByteArray(Charsets.UTF_8))
            return "conn-" + digest.joinToString("") {
                "%02x".format(it)
            }.take(24)
        }
    }

    /** One consistent (config, token) generation, or null token
     *  when unpaired / binding mismatch (never cross-send). */
    private suspend fun snapshot(): Pair<AppPrefs.SyncConfig, String?> {
        val cfg = prefs.syncConfigNow()
        if (cfg.endpoint.isBlank()) return cfg to null
        val (read, boundTo) = secure.readTokenBound()
        val token = (read as? SecureStore.ReadResult.Present)?.value
            ?: return cfg to null
        val expected = connectionIdFor(cfg.endpoint, token)
        val legacyExpected = connectionIdFor(cfg.endpoint)
        if (boundTo != null && boundTo != expected &&
            boundTo != legacyExpected) return cfg to null
        if (boundTo != expected && expected != null) {
            /* Legacy unbound / endpoint-only binding on a working
               pairing: upgrade it to endpoint+token now, and move
               its queued writes with it (same proven token) so
               they are not stranded under the retired identity. */
            secure.writeTokenBound(token, expected)
            queue.rebind(legacyExpected, expected)
            queue.bindUnbound(expected)
        }
        return cfg to token
    }

    /** Enqueue bound to the current connection (or local-only). */
    suspend fun enqueueBound(
        action: String,
        args: Map<String, Any?>,
        localEntry: Map<String, Any?>?,
    ) = connectionMutex.withLock {
        withContext(Dispatchers.IO) {
            /* test49: one locked snapshot generation — never
               address A bound to token B. */
            val (cfg, token) = snapshot()
            queue.enqueue(
                action, args, localEntry,
                connectionId = connectionIdFor(cfg.endpoint, token),
            )
        }
    }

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

    suspend fun connectionState(): ConnectionState =
        connectionMutex.withLock {
            val (cfg, token) = snapshot()
            when {
                cfg.endpoint.isBlank() -> ConnectionState.LOCAL_ONLY
                token != null -> ConnectionState.PAIRED
                cfg.wasPaired -> ConnectionState.RE_PAIR_NEEDED
                else -> ConnectionState.UNPAIRED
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
    ): PairOutcome = connectionMutex.withLock {
        withContext(Dispatchers.IO) {
            EndpointRules.errorFa(alternateEndpoint)?.let {
                return@withContext PairOutcome.Failed(it)
            }
            val (oldCfg, oldToken) = snapshot()
            val oldConnection = connectionIdFor(oldCfg.endpoint, oldToken)
            when (val r = client.pair(
                endpoint, code, deviceName,
                alternateEndpointOverride = alternateEndpoint,
            )) {
                is PairOutcome.Failed -> r
                is PairOutcome.Paired -> {
                    val newConnection = connectionIdFor(endpoint, r.token)
                    /* test49: bind the queue only AFTER the new
                       connection is durably saved; binding first
                       stranded it on a dead identity when the
                       token save failed. */
                    if (!secure.writeTokenBound(r.token, newConnection)) {
                        PairOutcome.Failed(
                            "توکن روی این گوشی ذخیره نشد؛ جفت‌سازی کامل نشد. " +
                                "ثبت و محاسبه روی گوشی ادامه دارد.",
                        )
                    } else {
                        try {
                            prefs.saveConnection(
                                endpoint, alternateEndpoint,
                                deviceName, r.deviceId,
                            )
                            /* Unbound queue belongs to the old
                               connection (or, first pairing, this
                               one). Re-pairing the SAME endpoint
                               with a fresh token is the same family
                               server: its queued writes follow, or
                               they would strand forever. */
                            queue.bindUnbound(
                                if (oldCfg.endpoint.isNotBlank()) {
                                    oldConnection
                                } else {
                                    newConnection
                                },
                            )
                            if (oldConnection != null &&
                                newConnection != null &&
                                oldCfg.endpoint.trim().trimEnd('/')
                                    .lowercase() ==
                                    endpoint.trim().trimEnd('/')
                                        .lowercase()
                            ) {
                                queue.rebind(oldConnection, newConnection)
                            }
                            r
                        } catch (e: Exception) {
                            /* Roll the token back: the previous
                               connection stays whole. */
                            if (oldToken != null) {
                                secure.writeTokenBound(
                                    oldToken, oldConnection,
                                )
                            } else {
                                secure.clearToken()
                            }
                            PairOutcome.Failed(
                                "جفت‌سازی ذخیره نشد؛ اتصال قبلی سر جایش ماند.",
                            )
                        }
                    }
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
    suspend fun disconnect() = connectionMutex.withLock {
        withContext(Dispatchers.IO) {
            /* Bind the pending queue to THIS connection before
               clearing, so it cannot ride the next pairing. */
            val cfg = prefs.syncConfigNow()
            val token = (secure.readToken() as?
                SecureStore.ReadResult.Present)?.value
            queue.bindUnbound(connectionIdFor(cfg.endpoint, token))
            secure.clearToken()
            prefs.clearConnection()
        }
    }

    /** test70 B54-08: pending/failed for the current
        connection only. */
    suspend fun queueCounts(): Pair<Int, Int> =
        connectionMutex.withLock {
            withContext(Dispatchers.IO) {
                val (cfg, token) = snapshot()
                queue.countsFor(connectionIdFor(cfg.endpoint, token))
            }
        }

    suspend fun pendingForCurrent(): List<ir.ckar.diabetesapp.sync.QueuedMutation> =
        connectionMutex.withLock {
            withContext(Dispatchers.IO) {
                val (cfg, token) = snapshot()
                queue.pendingFor(connectionIdFor(cfg.endpoint, token))
            }
        }

    suspend fun failedForCurrent(): List<ir.ckar.diabetesapp.sync.QueuedMutation> =
        connectionMutex.withLock {
            withContext(Dispatchers.IO) {
                val (cfg, token) = snapshot()
                queue.failedFor(connectionIdFor(cfg.endpoint, token))
            }
        }

    suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) =
        prefs.saveSyncStatus(atMs, errorFa)

    /** Read action (e.g. getState). Null message = not paired. */
    suspend fun callReadAction(
        action: String,
        args: Map<String, Any?>,
    ): ActionOutcome? = connectionMutex.withLock {
        withContext(Dispatchers.IO) {
            val (cfg, token) = snapshot()
            if (token == null || cfg.endpoint.isBlank()) {
                return@withContext null
            }
            client.callAction(cfg.endpoint, token, action, args)
        }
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
        excludeActions: Set<String> = emptySet(),
    ): MutationQueue.FlushReport? = flushMutex.withLock {
        connectionMutex.withLock {
        withContext(Dispatchers.IO) {
            val (cfg, token) = snapshot()
            if (token == null || cfg.endpoint.isBlank()) {
                return@withContext null
            }
            val transport = SyncQueueTransport(
                client, { cfg.endpoint }, { token },
            )
            val report = queue.flush(
                transport, includeFailed, onlyFailedId, excludeActions,
                connectionId = connectionIdFor(cfg.endpoint, token),
            )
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
}
