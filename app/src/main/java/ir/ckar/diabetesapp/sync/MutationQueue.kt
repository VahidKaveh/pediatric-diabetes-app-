package ir.ckar.diabetesapp.sync

import java.security.MessageDigest
import java.util.UUID

/**
 * Offline mutation queue: pure logic, storage and transport injected.
 *
 * Contract carried over from 1.8.21 (docs/SYNC-PROTOCOL-fa.md + App.tsx):
 *  - Every write gets ONE clientMutationId before the first attempt; the
 *    same id is reused on every resend, so the server's idempotency makes
 *    a retry after a lost answer safe (no duplicate record).
 *  - Writes carrying a manager PIN are NEVER queued and the PIN is never
 *    persisted; they are online-only.
 *  - A hard server refusal (business ok=false, or HTTP 4xx other than
 *    401/403/408/429) parks the item in the failed inbox with the reason
 *    and the rest of the queue continues. Network failure, auth, rate
 *    limit and 5xx stop the flush: the next item would fail the same way.
 *  - A meal that depends on a custom food whose save hard-failed is
 *    parked with that root cause instead of being sent to be refused.
 *  - Nothing is silently dropped: removal happens only on server accept
 *    or an explicit manager delete.
 *
 * Improvement over 1.8.21: flush mutates the store per item (delete /
 * update by id) instead of rewriting a whole-queue snapshot, so a write
 * enqueued while a flush is awaiting the network can neither be lost nor
 * resurrected by the flush.
 */

enum class MutationState { PENDING, FAILED }

data class QueuedMutation(
    val clientMutationId: String,
    val action: String,
    /** Args exactly as sent, including clientMutationId. Never contains a PIN. */
    val args: Map<String, Any?>,
    /** Optimistic local entry shown in the log while queued, if any. */
    val localEntry: Map<String, Any?>? = null,
    val state: MutationState = MutationState.PENDING,
    val failedReasonFa: String? = null,
    val failedAtMs: Long? = null,
    val attempts: Int = 0,
    val createdAtMs: Long = 0,
    /** Monotonic enqueue order; flush order. */
    val seq: Long = 0,
    /** test48: family/server identity this write belongs to
     *  (mirrored in args["_connectionId"] for Room persistence).
     *  A flush under another connection never sends it. */
    val connectionId: String? = null,
)

interface QueueStore {
    fun all(): List<QueuedMutation>
    fun byId(clientMutationId: String): QueuedMutation?
    /** Insert; false if the id already exists (never overwrites). */
    fun insert(m: QueuedMutation): Boolean
    fun update(m: QueuedMutation)
    fun delete(clientMutationId: String)
    fun nextSeq(): Long
}

sealed interface TransportOutcome {
    data class Accepted(val result: Map<String, Any?>) : TransportOutcome
    /** Server answered ok=false with a business reason. Park + continue. */
    data class Refused(val messageFa: String) : TransportOutcome
    /** Server answered HTTP [status]. Classified by [classifyHttpStatus]. */
    data class HttpError(val status: Int, val messageFa: String) : TransportOutcome
    /** No answer arrived. Stop the flush, keep everything queued. */
    data class NetworkError(val messageFa: String) : TransportOutcome
    /** 2xx but unreadable shape. Park this item, continue with the rest. */
    data class Unreadable(val messageFa: String) : TransportOutcome
}

fun interface MutationTransport {
    suspend fun send(m: QueuedMutation): TransportOutcome
}

enum class FlushDisposition { PARK_AND_CONTINUE, STOP_FLUSH }

/** 401/403/408/429 and 5xx stop; other 4xx park. Mirrors 1.8.21. */
fun classifyHttpStatus(status: Int): FlushDisposition =
    if (status in 400..499 &&
        status !in setOf(401, 403, 404, 405, 408, 410, 429)) {
        FlushDisposition.PARK_AND_CONTINUE
    } else {
        FlushDisposition.STOP_FLUSH
    }

val PIN_ARG_KEYS = setOf("pin", "managerPin", "currentPin", "newPin")

/** test48: ANY reserved PIN key with a value, whatever its type
 *  (numeric 1234, JsonNumber, boolean, map), is a PIN in the
 *  queue. Nested maps/lists are checked too. */
fun argsContainPin(args: Map<String, Any?>): Boolean {
    fun hit(v: Any?): Boolean = when (v) {
        is Map<*, *> -> v.any { (k, value) ->
            (k.toString() in PIN_ARG_KEYS && value != null &&
                value != "") || hit(value)
        }
        is Iterable<*> -> v.any { hit(it) }
        else -> false
    }
    return hit(args)
}

/** Strip PIN keys recursively (legacy queued writes). */
fun stripPinArgs(args: Map<String, Any?>): Map<String, Any?> {
    fun clean(v: Any?): Any? = when (v) {
        is Map<*, *> -> v.entries
            .filter { it.key.toString() !in PIN_ARG_KEYS }
            .associate { it.key.toString() to clean(it.value) }
        is Iterable<*> -> v.map { clean(it) }
        else -> v
    }
    @Suppress("UNCHECKED_CAST")
    return clean(args) as Map<String, Any?>
}

/** Reserved local-only arg keys, never sent to the server. */
const val CONNECTION_ARG = "_connectionId"
const val DELETE_AFTER_SEND_ARG = "_deleteAfterSend"

/**
 * Stable fingerprint binding an idempotency key to its exact body
 * (clientMutationId and PIN keys excluded), canonical JSON + SHA-256.
 * Same key + different body is a mismatch, never "already done".
 * Local use only; the server keeps its own binding.
 */
fun mutationBodyFingerprint(action: String, args: Map<String, Any?>): String {
    val clean = args.filterKeys {
        it != "clientMutationId" && it !in PIN_ARG_KEYS &&
            it != CONNECTION_ARG && it != DELETE_AFTER_SEND_ARG
    }
    val text = action + "\n" + Json.stringify(clean, canonical = true)
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

fun newClientMutationId(): String = UUID.randomUUID().toString()

sealed interface EnqueueResult {
    data class Queued(val mutation: QueuedMutation) : EnqueueResult
    /** Same id, same body: already queued, nothing duplicated. */
    data class AlreadyQueued(val mutation: QueuedMutation) : EnqueueResult
    /** Same id, different body/action: refused, original kept. */
    data class IdMismatch(val existing: QueuedMutation) : EnqueueResult
    /** PIN-carrying writes are online-only and are never queued. */
    data object RejectedPin : EnqueueResult
}

class MutationQueue(
    private val store: QueueStore,
    private val idGen: () -> String = ::newClientMutationId,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    companion object {
        /** Real server write actions; anything else is a bug, never queued. */
        val ALLOWED_ACTIONS = setOf(
            "addEntry", "updateEntry", "deleteEntry", "addCustomFood",
            "deleteCustomFood", "addUnknownFood", "updateUnknownFood",
            "deleteUnknownFood", "toggleFavorite", "saveUsualMeal",
            "deleteUsualMeal", "markEducation", "updateSettings",
            "updateLearningState", "importBackup",
            // test41: PIN-free family message send/ack are idempotent
            // on the server (message id / read receipt), safe to queue
            // offline and flush when the connection returns.
            "sendFamilyMessage", "ackFamilyMessage",
        )
    }

    /** Fill numeric server id into held updateEntry/deleteEntry items after pull. */
    fun resolveUpdateIds(
        serverIdsByMutation: Map<String, Any?>,
        versionsByMutation: Map<String, String?> = emptyMap(),
    ): Int {
        var fixed = 0
        for (item in store.all()) {
            if (item.action !in setOf("updateEntry", "deleteEntry")) {
                continue
            }
            val key = item.args["entryClientMutationId"] as? String
                ?: continue
            val serverId = serverIdsByMutation[key]
            val version = versionsByMutation[key]
            val needId = item.args["id"] == null && serverId != null
            /* test49: server CAS is mandatory; fill the version
               the pull just proved, incl. legacy queued items. */
            val needVersion = item.args["expectedVersion"] == null &&
                !version.isNullOrBlank()
            if (!needId && !needVersion) continue
            store.update(item.copy(args = LinkedHashMap(item.args).apply {
                if (needId) put("id", serverId)
                if (needVersion) put("expectedVersion", version)
            }))
            fixed++
        }
        return fixed
    }

    fun pending(): List<QueuedMutation> =
        store.all().filter { it.state == MutationState.PENDING }
            .sortedBy { it.seq }

    fun failed(): List<QueuedMutation> =
        store.all().filter { it.state == MutationState.FAILED }
            .sortedBy { it.seq }

    /** test70 B54-08: counts for THIS connection only; writes
        bound to another family/server stay stored and visible
        in the inbox but never keep this sync "incomplete". */
    fun mineFor(m: QueuedMutation, connectionId: String?): Boolean {
        val bound = m.connectionId
            ?: m.args[CONNECTION_ARG] as? String
        return bound == null || bound == connectionId
    }

    /* test74 (B73-09): id/action views are connection-filtered
       like the counts; another family's queue never marks this
       diary's rows failed or keeps this sync incomplete. */
    fun pendingFor(connectionId: String?): List<QueuedMutation> =
        pending().filter { mineFor(it, connectionId) }

    fun failedFor(connectionId: String?): List<QueuedMutation> =
        failed().filter { mineFor(it, connectionId) }

    fun countsFor(connectionId: String?): Pair<Int, Int> {
        fun mine(m: QueuedMutation): Boolean = mineFor(m, connectionId)
        val all = store.all()
        return all.count {
            it.state == MutationState.PENDING && mine(it)
        } to all.count {
            it.state == MutationState.FAILED && mine(it)
        }
    }

    fun all(): List<QueuedMutation> = store.all().sortedBy { it.seq }

    /** test48: bind every unbound queued write to [connectionId]
     *  (used at pair/disconnect so yesterday's queue can never
     *  ride tomorrow's pairing to another family/server). */
    fun bindUnbound(connectionId: String?): Int {
        if (connectionId.isNullOrBlank()) return 0
        var n = 0
        for (item in store.all()) {
            if (item.connectionId == null &&
                item.args[CONNECTION_ARG] == null
            ) {
                store.update(item.copy(
                    connectionId = connectionId,
                    args = LinkedHashMap(item.args).apply {
                        put(CONNECTION_ARG, connectionId)
                    },
                ))
                n++
            }
        }
        return n
    }

    /** Move writes bound to [from] to [to] (identity upgrade of
        the SAME proven connection; never across families). */
    fun rebind(from: String?, to: String?): Int {
        if (from.isNullOrBlank() || to.isNullOrBlank() || from == to) {
            return 0
        }
        var n = 0
        for (item in store.all()) {
            if (item.connectionId == from ||
                item.args[CONNECTION_ARG] == from
            ) {
                store.update(item.copy(
                    connectionId = to,
                    args = LinkedHashMap(item.args).apply {
                        put(CONNECTION_ARG, to)
                    },
                ))
                n++
            }
        }
        return n
    }

    /** Explicit manager delete of one parked item + dependents. */
    fun deleteFailed(id: String): Boolean {
        val item = store.byId(id) ?: return false
        if (item.state != MutationState.FAILED) return false
        store.all().filter {
            it.args["entryClientMutationId"] == id
        }.forEach { store.delete(it.clientMutationId) }
        deleteOrTombstone(item)
        return true
    }

    /** test28/test48: delete a wrong entry still queued so it can
        never sync later and resurrect. If the send is IN FLIGHT,
        the delete is persisted as a tombstone on the item; when
        the outcome lands, an accepted addEntry gets a compensating
        deleteEntry queued, a refused one is simply dropped. */
    fun deleteQueuedOrFailed(id: String): Boolean {
        val dependents = store.all().filter {
            it.args["entryClientMutationId"] == id
        }
        dependents.forEach { store.delete(it.clientMutationId) }
        val item = store.byId(id)
        if (item != null) deleteOrTombstone(item)
        return item != null || dependents.isNotEmpty()
    }

    private val inFlight = mutableSetOf<String>()
    /* test49: ids whose send finished but whose outcome is still
       being handled; a delete in that window must tombstone too,
       or the accepted record survives with no compensation. The
       set is cleared between flush iterations / at flush end. */
    private val processing = mutableSetOf<String>()
    private val inFlightLock = Any()

    private fun deleteOrTombstone(item: QueuedMutation) {
        synchronized(inFlightLock) {
        if (item.clientMutationId in inFlight ||
            item.clientMutationId in processing) {
            store.update(item.copy(
                args = LinkedHashMap(item.args).apply {
                    put(DELETE_AFTER_SEND_ARG, true)
                },
            ))
        } else {
            store.delete(item.clientMutationId)
        }
        }
    }

    /**
     * Enqueue a write. If [args] already carries a clientMutationId it is
     * kept verbatim (migration / retry path); otherwise one is generated
     * and stamped into args + localEntry before any send attempt.
     */
    fun enqueue(
        action: String,
        args: Map<String, Any?>,
        localEntry: Map<String, Any?>? = null,
        connectionId: String? = null,
    ): EnqueueResult {
        if (argsContainPin(args) ||
            (localEntry != null && argsContainPin(localEntry))
        ) return EnqueueResult.RejectedPin
        require(action in ALLOWED_ACTIONS) { "unknown sync action: $action" }
        val existingId = args["clientMutationId"] as? String
        val id = if (!existingId.isNullOrBlank()) existingId else idGen()
        val boundConnection = connectionId
            ?: args[CONNECTION_ARG] as? String
        val stampedArgs = LinkedHashMap(args).apply {
            put("clientMutationId", id)
            if (boundConnection != null) {
                put(CONNECTION_ARG, boundConnection)
            }
        }
        val stampedEntry = localEntry?.let {
            LinkedHashMap(it).apply { put("clientMutationId", id) }
        }
        store.byId(id)?.let { existing ->
            return if (existing.action == action &&
                mutationBodyFingerprint(existing.action, existing.args) ==
                mutationBodyFingerprint(action, stampedArgs)
            ) EnqueueResult.AlreadyQueued(existing)
            else EnqueueResult.IdMismatch(existing)
        }
        val m = QueuedMutation(
            clientMutationId = id, action = action, args = stampedArgs,
            localEntry = stampedEntry, createdAtMs = clockMs(),
            seq = store.nextSeq(), connectionId = boundConnection,
        )
        return if (store.insert(m)) EnqueueResult.Queued(m)
        else {
            // Lost a race with a concurrent enqueue of the same id.
            val existing = store.byId(id)
            if (existing != null &&
                mutationBodyFingerprint(existing.action, existing.args) ==
                mutationBodyFingerprint(action, stampedArgs)
            ) EnqueueResult.AlreadyQueued(existing)
            else if (existing != null) EnqueueResult.IdMismatch(existing)
            else EnqueueResult.Queued(m)
        }
    }

    data class FlushReport(
        val sent: Int,
        val parked: Int,
        val stoppedEarly: Boolean,
        val stopReasonFa: String?,
        val remainingPending: Int,
        /** Entry mutation ids the server accepted / parked this flush,
         *  so local rows can move QUEUED -> SYNCED / FAILED. */
        val acceptedIds: List<String> = emptyList(),
        val parkedIds: List<String> = emptyList(),
    )

    /**
     * Send queued writes in enqueue order. FAILED items are skipped
     * unless [includeFailed] (manager retry from the inbox), optionally
     * restricted to [onlyFailedId]. A retried item keeps its original
     * clientMutationId: if the first attempt actually reached the server,
     * idempotency returns the original record instead of duplicating.
     * Re-keying is a separate explicit manager decision ([rekeyFailed]).
     */
    suspend fun flush(
        transport: MutationTransport,
        includeFailed: Boolean = false,
        onlyFailedId: String? = null,
        /* test47: actions held back (unresolved edit conflict). */
        excludeActions: Set<String> = emptySet(),
        /* test48: current family/server identity. Writes bound to
           another connection are never sent under this one. */
        connectionId: String? = null,
    ): FlushReport {
        /* Legacy cleanup: a PIN that somehow reached the store
           (old build, migration) is stripped before any send. */
        for (stored in store.all()) {
            if (argsContainPin(stored.args) ||
                (stored.localEntry != null &&
                    argsContainPin(stored.localEntry))
            ) {
                store.update(stored.copy(
                    args = stripPinArgs(stored.args),
                    localEntry = stored.localEntry?.let {
                        stripPinArgs(it)
                    },
                ))
            }
        }
        var sent = 0
        var parked = 0
        var stopReason: String? = null
        val acceptedIds = mutableListOf<String>()
        val parkedIds = mutableListOf<String>()
        // addEntry ids already parked (this flush or earlier): a
        // dependent update/delete for such an entry can never get a
        // server id, so it parks with the root cause instead of
        // staying PENDING forever and blocking every sync.
        val failedEntryIds = failed()
            .filter { it.action == "addEntry" }
            .map { it.clientMutationId }.toMutableSet()
        fun parkItem(item: QueuedMutation, reasonFa: String) {
            park(item, reasonFa); parked++; parkedIds += item.clientMutationId
            val depKey = item.args["entryClientMutationId"] as? String
            if (item.action in setOf("updateEntry", "deleteEntry") &&
                depKey != null
            ) {
                parkedIds += depKey
            }
            if (item.action == "addEntry") failedEntryIds += item.clientMutationId
        }

        // updateEntry queued behind its own addEntry has no numeric
        // server id yet; rewrite it from the accepted addEntry result.
        val acceptedEntryIds = HashMap<String, Any?>()
        val failedCustomKeys = failed()
            .filter { it.action == "addCustomFood" }
            .mapNotNull { it.args["clientKey"] as? String }
            .toMutableSet()

        val acceptedThisFlush = mutableSetOf<String>()
        for (snapshot in all()) {
            synchronized(inFlightLock) { processing.clear() }
            // Re-read: the item may have been deleted/re-keyed/retried
            // while a previous send was awaiting the network.
            val item = store.byId(snapshot.clientMutationId) ?: continue
            if (item.action in excludeActions) continue
            /* test48: bound to another family/server — hold it,
               visible in the queue, never send it here. */
            val boundTo = item.connectionId
                ?: item.args[CONNECTION_ARG] as? String
            if (boundTo != null && boundTo != connectionId) continue
            val depKey0 = item.args["entryClientMutationId"] as? String
            /* test48: a dependent parked behind its addEntry becomes
               sendable in the SAME flush once that add is accepted. */
            val dependentFreed = depKey0 != null &&
                depKey0 in acceptedThisFlush
            if (item.state == MutationState.FAILED && !dependentFreed &&
                (!includeFailed ||
                    (onlyFailedId != null && item.clientMutationId != onlyFailedId))
            ) continue
            /* test70: bulk retry (manual sync) must not resend a
               duplicate-window refusal that still needs the
               manager's written reason in the inbox. */
            if (item.state == MutationState.FAILED &&
                onlyFailedId == null &&
                item.failedReasonFa?.contains("بازه هشدار") == true &&
                (((item.args["payload"] as? Map<*, *>)
                    ?.get("duplicateReason") as? String)
                    ?.trim()?.length ?: 0) < 2
            ) continue

            val dependentKey = item.args["entryClientMutationId"] as? String
            if (item.action in setOf("updateEntry", "deleteEntry") &&
                dependentKey != null && dependentKey in failedEntryIds
            ) {
                parkItem(item,
                    "ثبت اصلی این تغییر را سرور قبول نکرده و در صندوق مانده؛ " +
                        "اول مدیر همان ثبت را بررسی کند، بعد این تغییر فرستاده می‌شود.")
                continue
            }
            val itemToSend = if (
                item.action in setOf("updateEntry", "deleteEntry") &&
                item.args["id"] == null
            ) {
                val key = item.args["entryClientMutationId"] as? String
                val serverId = key?.let { acceptedEntryIds[it] }
                if (serverId != null) {
                    item.copy(args = LinkedHashMap(item.args).apply {
                        put("id", serverId)
                    }).also { store.update(it) }
                } else {
                    // Never send updateEntry/deleteEntry with id=null: the
                    // add was accepted in an earlier flush and the numeric
                    // id arrives with the next pull. Hold it pending.
                    continue
                }
            } else item
            val blockedBy = dependentCustomFoodKey(itemToSend, failedCustomKeys)
            if (blockedBy != null) {
                parkItem(
                    item,
                    "غذای برچسبی این وعده روی سرور ذخیره نشده؛ اول آن غذا را " +
                        "در صندوق بررسی کن، بعد این وعده را دوباره بفرست.",
                )
                continue
            }

            synchronized(inFlightLock) { inFlight += item.clientMutationId }
            val outcome = try {
                transport.send(itemToSend)
            } finally {
                synchronized(inFlightLock) {
                    inFlight -= item.clientMutationId
                    processing += item.clientMutationId
                }
            }
            /* test48: deleted while in flight? The tombstone flag
               on the stored item decides the compensation. */
            val deleteAfterSend = store.byId(item.clientMutationId)
                ?.args?.get(DELETE_AFTER_SEND_ARG) == true
            if (deleteAfterSend) {
                when (outcome) {
                    is TransportOutcome.Accepted -> {
                        /* test49: compensation first — process death
                           between delete and enqueue must not lose
                           the compensating delete. A duplicate
                           delete after re-send is harmless. */
                        if (item.action == "addEntry") {
                            /* Compensating delete for the record the
                               server just accepted. */
                            enqueue(
                                "deleteEntry",
                                mapOf(
                                    "id" to outcome.result["id"],
                                    "entryClientMutationId" to
                                        item.clientMutationId,
                                ),
                                connectionId = boundTo ?: connectionId,
                            )
                        }
                        store.delete(item.clientMutationId)
                        sent++; acceptedIds += item.clientMutationId
                        continue
                    }
                    is TransportOutcome.Refused -> {
                        /* Server refused: nothing exists to delete. */
                        store.delete(item.clientMutationId)
                        continue
                    }
                    is TransportOutcome.HttpError -> {
                        if (classifyHttpStatus(outcome.status) ==
                            FlushDisposition.PARK_AND_CONTINUE
                        ) {
                            store.delete(item.clientMutationId)
                            continue
                        }
                        /* Unknown outcome: keep the tombstone; the
                           next flush resends the SAME id (server
                           idempotency), then deletes. */
                        touchAttempt(item)
                        stopReason = outcome.messageFa
                        break
                    }
                    is TransportOutcome.NetworkError -> {
                        touchAttempt(item)
                        stopReason = outcome.messageFa
                        break
                    }
                    is TransportOutcome.Unreadable -> {
                        if (item.attempts + 1 >= 3) {
                            /* Parked WITH the tombstone visible;
                               manager retry reconciles then deletes. */
                            parkItem(item.copy(
                                args = LinkedHashMap(item.args).apply {
                                    put(DELETE_AFTER_SEND_ARG, true)
                                },
                            ), outcome.messageFa)
                            continue
                        }
                        touchAttempt(item)
                        stopReason = outcome.messageFa
                        break
                    }
                }
            }
            when (outcome) {
                is TransportOutcome.Accepted -> {
                    if (itemToSend.action == "addEntry") {
                        outcome.result["id"]?.let {
                            acceptedEntryIds[itemToSend.clientMutationId] = it
                        }
                        failedEntryIds -= item.clientMutationId
                        acceptedThisFlush += item.clientMutationId
                    }
                    store.delete(item.clientMutationId)
                    sent++; acceptedIds += item.clientMutationId
                    dependentKey?.let { acceptedIds += it }
                }
                is TransportOutcome.Refused -> {
                    parkItem(item, outcome.messageFa)
                    if (item.action == "addCustomFood") {
                        (item.args["clientKey"] as? String)
                            ?.let { failedCustomKeys.add(it) }
                    }
                }
                is TransportOutcome.Unreadable -> {
                    // Unreadable 2xx = wrong endpoint / captive portal:
                    // stop first; but the same item unreadable 3 times
                    // parks with the reason so the queue behind it and
                    // the manager inbox are not blocked forever.
                    if (item.attempts + 1 >= 3) {
                        parkItem(item, outcome.messageFa +
                            " (چند بار پشت سر هم جواب خوانا نیامد؛ در صندوق بررسی بماند.)")
                    } else {
                        touchAttempt(item)
                        stopReason = outcome.messageFa
                        break
                    }
                }
                is TransportOutcome.HttpError -> {
                    if (classifyHttpStatus(outcome.status) ==
                        FlushDisposition.PARK_AND_CONTINUE
                    ) {
                        parkItem(item, outcome.messageFa)
                        if (item.action == "addCustomFood") {
                            (item.args["clientKey"] as? String)
                                ?.let { failedCustomKeys.add(it) }
                        }
                    } else {
                        touchAttempt(item)
                        stopReason = outcome.messageFa
                        break
                    }
                }
                is TransportOutcome.NetworkError -> {
                    touchAttempt(item)
                    stopReason = outcome.messageFa
                    break
                }
            }
        }
        synchronized(inFlightLock) { processing.clear() }
        return FlushReport(
            sent = sent, parked = parked,
            stoppedEarly = stopReason != null, stopReasonFa = stopReason,
            remainingPending = pendingFor(connectionId).size,
            acceptedIds = acceptedIds.distinct(),
            parkedIds = parkedIds.distinct(),
        )
    }

    private fun dependentCustomFoodKey(
        item: QueuedMutation,
        failedCustomKeys: Set<String>,
    ): String? {
        if (item.action != "addEntry" || failedCustomKeys.isEmpty()) return null
        val items = item.args.obj("payload")?.list("items") ?: return null
        for (raw in items) {
            val foodId = raw.asObject()?.str("foodId") ?: continue
            if (foodId.startsWith("custom:") &&
                foodId.removePrefix("custom:") in failedCustomKeys
            ) return foodId
        }
        return null
    }

    private fun park(item: QueuedMutation, reasonFa: String) {
        /* test49: write onto the CURRENT row; the snapshot may
           predate a delete tombstone added during the send. */
        val current = store.byId(item.clientMutationId) ?: item
        store.update(
            current.copy(
                state = MutationState.FAILED,
                failedReasonFa = reasonFa,
                failedAtMs = clockMs(),
                attempts = item.attempts + 1,
            ),
        )
    }

    private fun touchAttempt(item: QueuedMutation) {
        val current = store.byId(item.clientMutationId) ?: return
        store.update(current.copy(attempts = current.attempts + 1))
    }

    /**
     * Explicit manager decision: retry a failed item under a NEW
     * clientMutationId. Only safe when the manager knows the original
     * never reached the server (e.g. duplicate-guard refusal that was
     * then corrected); otherwise the same-id retry is the safe path.
     * Returns the re-keyed mutation, or null if not found / not failed.
     */
    fun rekeyFailed(clientMutationId: String): QueuedMutation? {
        val item = store.byId(clientMutationId) ?: return null
        if (item.state != MutationState.FAILED) return null
        val newId = idGen()
        val moved = item.copy(
            clientMutationId = newId,
            args = LinkedHashMap(item.args).apply {
                put("clientMutationId", newId)
            },
            localEntry = item.localEntry?.let {
                LinkedHashMap(it).apply { put("clientMutationId", newId) }
            },
            state = MutationState.PENDING,
            failedReasonFa = null, failedAtMs = null,
        )
        store.delete(clientMutationId)
        store.insert(moved)
        /* test48: dependents follow the re-key atomically — an
           edit queued behind the failed add must point at the new
           id, not the deleted one. */
        for (dep in store.all()) {
            if (dep.args["entryClientMutationId"] == clientMutationId) {
                store.update(dep.copy(
                    args = LinkedHashMap(dep.args).apply {
                        put("entryClientMutationId", newId)
                    },
                ))
            }
        }
        return moved
    }

    /**
     * test42: a parked meal the server refused only for the missing
     * duplicate-window reason gets the caregiver's written reason
     * attached to the SAME queued mutation (same idempotency id —
     * the refusal recorded nothing on the server), so retrying from
     * the unsaved inbox can succeed instead of refusing forever.
     * Only addEntry/updateEntry payloads carry duplicateReason.
     */
    fun addDuplicateReasonToFailed(
        clientMutationId: String, reason: String,
    ): Boolean {
        val clean = reason.trim()
        if (clean.length < 2) return false
        val item = store.byId(clientMutationId) ?: return false
        if (item.state != MutationState.FAILED) return false
        if (item.action !in setOf("addEntry", "updateEntry")) return false
        /* test48: changing the body under the same idempotency key
           is allowed ONLY after the server's explicit duplicate-
           reason refusal (nothing was recorded). After an unknown
           outcome (unreadable/network park) the same body must be
           reconciled first — a different body can be refused as a
           key/body mismatch or double-record. */
        val reason0 = item.failedReasonFa.orEmpty()
        if (!reason0.contains("دلیل") ||
            !(reason0.contains("هشدار") ||
                reason0.contains("تکراری") ||
                reason0.contains("فاصله"))
        ) return false
        val payload = (item.args["payload"] as? Map<*, *>) ?: return false
        val newPayload = LinkedHashMap<String, Any?>()
        for ((k, v) in payload) newPayload[k.toString()] = v
        newPayload["duplicateReason"] = clean
        val newArgs = LinkedHashMap(item.args).apply {
            put("payload", newPayload)
        }
        val newLocal = item.localEntry?.let { local ->
            val copy = LinkedHashMap(local)
            val lp = local["payload"] as? Map<*, *>
            if (lp != null) {
                val p2 = LinkedHashMap<String, Any?>()
                for ((k, v) in lp) p2[k.toString()] = v
                p2["duplicateReason"] = clean
                copy["payload"] = p2
            }
            copy
        }
        store.update(item.copy(args = newArgs, localEntry = newLocal))
        return true
    }

    /** Explicit manager delete from the inbox. Never called implicitly. */
    fun delete(clientMutationId: String) = store.delete(clientMutationId)
}

/** In-memory store: tests and previews. Room store lives in data/. */
class InMemoryQueueStore : QueueStore {
    private val items = LinkedHashMap<String, QueuedMutation>()
    private var seq = 0L
    @Synchronized override fun all() = items.values.toList()
    @Synchronized override fun byId(clientMutationId: String) = items[clientMutationId]
    @Synchronized override fun insert(m: QueuedMutation): Boolean {
        if (items.containsKey(m.clientMutationId)) return false
        items[m.clientMutationId] = m
        if (m.seq > seq) seq = m.seq
        return true
    }
    @Synchronized override fun update(m: QueuedMutation) {
        if (items.containsKey(m.clientMutationId)) items[m.clientMutationId] = m
    }
    @Synchronized override fun delete(clientMutationId: String) {
        items.remove(clientMutationId)
    }
    @Synchronized override fun nextSeq(): Long = ++seq
}
