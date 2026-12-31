package ir.ckar.diabetesapp.data

import ir.ckar.diabetesapp.sync.Json
import ir.ckar.diabetesapp.sync.MutationState
import ir.ckar.diabetesapp.sync.QueueStore
import ir.ckar.diabetesapp.sync.QueuedMutation
import ir.ckar.diabetesapp.sync.asObject

/**
 * Room-backed [QueueStore]. Synchronous DAO calls: invoke only off the
 * main thread (repository uses Dispatchers.IO). Args/localEntry are
 * stored as JSON text so unknown fields round-trip exactly.
 */
class RoomQueueStore(private val dao: MutationDao) : QueueStore {

    override fun all(): List<QueuedMutation> = dao.all().map { it.toDomain() }
    override fun byId(clientMutationId: String): QueuedMutation? =
        dao.byId(clientMutationId)?.toDomain()

    override fun insert(m: QueuedMutation): Boolean =
        dao.insertIgnore(m.toEntity()) != -1L

    override fun update(m: QueuedMutation) = dao.update(m.toEntity())
    override fun delete(clientMutationId: String) = dao.delete(clientMutationId)
    override fun nextSeq(): Long = dao.maxSeq() + 1

    private fun MutationEntity.toDomain() = QueuedMutation(
        clientMutationId = clientMutationId,
        action = action,
        args = Json.parseOrNull(argsJson).asObject() ?: emptyMap(),
        localEntry = localEntryJson?.let { Json.parseOrNull(it).asObject() },
        state = if (state == "FAILED") MutationState.FAILED else MutationState.PENDING,
        failedReasonFa = failedReasonFa,
        failedAtMs = failedAtMs,
        attempts = attempts,
        createdAtMs = createdAtMs,
        seq = seq,
        connectionId = (Json.parseOrNull(argsJson).asObject()
            ?.get(ir.ckar.diabetesapp.sync.CONNECTION_ARG) as? String),
    )

    private fun QueuedMutation.toEntity() = MutationEntity(
        clientMutationId = clientMutationId,
        action = action,
        argsJson = Json.stringify(args),
        localEntryJson = localEntry?.let { Json.stringify(it) },
        state = state.name,
        failedReasonFa = failedReasonFa,
        failedAtMs = failedAtMs,
        attempts = attempts,
        createdAtMs = createdAtMs,
        seq = seq,
    )
}
