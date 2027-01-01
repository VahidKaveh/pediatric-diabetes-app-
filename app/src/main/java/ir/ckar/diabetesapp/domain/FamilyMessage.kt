package ir.ckar.diabetesapp.domain

/* Targeted family messages (Phase 5 — pure domain model & codec).
 *
 * Allows Manager to send a short message to a specific device role
 * (Mother / Father / Child / All), receive it with a notification on
 * the target device, dismiss it via «دیدم», and show the sender
 * whether it has been seen. */

enum class FamilyDeviceRole(val wire: String, val labelFa: String) {
    MOTHER("mother", "مادر"),
    FATHER("father", "پدر"),
    CHILD("child", "کودک"),
    ALL("all", "همه");

    companion object {
        fun fromWire(wire: String?): FamilyDeviceRole? =
            entries.firstOrNull { it.wire == wire }

        /** Infer device role from paired device name when no explicit role is set. */
        fun inferFromDeviceName(name: String?): FamilyDeviceRole? {
            val n = name?.trim()?.lowercase() ?: return null
            return when {
                /* Role words only (مادر/پدر/mother/father) — real
                   family names never live in source. A phone
                   paired under a personal name gets its role from
                   the explicit stored choice instead. */
                n.contains("مادر") || n.contains("mother") -> MOTHER
                n.contains("پدر") || n.contains("father") -> FATHER
                n.contains("کودک") || n.contains("child") || n.contains("kid") -> CHILD
                else -> null
            }
        }
    }
}

data class FamilyMessage(
    val id: String,
    val targetRole: FamilyDeviceRole,
    val bodyFa: String,
    val createdAtMs: Long,
    val readBy: Map<String, Long> = emptyMap(),
    val senderLabelFa: String = "مدیر",
    val senderDeviceId: String? = null,
    val senderRole: FamilyDeviceRole? = null,
    val replyToId: String? = null,
    val serverAtMs: Long? = null,
    val ackedByDevices: List<String> = emptyList(),
) {
    /** Authoritative display instant: server stamp when known.
       Epoch values are timezone-free; every UI rendering converts
       this instant explicitly to Asia/Tehran. */
    val displayAtMs: Long get() = serverAtMs ?: createdAtMs

    fun isOwn(deviceId: String?): Boolean =
        !deviceId.isNullOrBlank() && senderDeviceId == deviceId

    fun isForRole(role: FamilyDeviceRole): Boolean =
        targetRole == FamilyDeviceRole.ALL || targetRole == role

    /** test48: receipts are device-scoped. Two phones with the
     *  same role: one's «دیدم» must not close the message on the
     *  other. Legacy role-only receipts (no device-scoped key for
     *  that role anywhere) still count, so old messages do not
     *  resurrect as unread. */
    fun isReadBy(role: FamilyDeviceRole, deviceId: String? = null): Boolean {
        if (deviceId.isNullOrBlank()) return role.wire in readBy
        if (ackedByDevices.isNotEmpty()) return deviceId in ackedByDevices
        val own = "${role.wire}@$deviceId"
        if (own in readBy) return true
        val anyDeviceReceipt = readBy.keys.any {
            it.startsWith("${role.wire}@")
        }
        return !anyDeviceReceipt && role.wire in readBy
    }

    fun markRead(
        role: FamilyDeviceRole, atMs: Long, deviceId: String? = null,
    ): FamilyMessage = copy(
        readBy = readBy + (role.wire to atMs) +
            if (deviceId.isNullOrBlank()) emptyMap()
            else mapOf("${role.wire}@$deviceId" to atMs),
        ackedByDevices = if (deviceId.isNullOrBlank()) ackedByDevices
            else (ackedByDevices + deviceId).distinct(),
    )

    fun receiptFa(nowMs: Long = System.currentTimeMillis()): String {
        fun stamp(at: Long): String =
            if (tehranDayKey(at) == tehranDayKey(nowMs)) {
                "ساعت ${tehranTimeFa(at)} تهران"
            } else {
                "${formatJalaliFa(at, false)} ساعت ${tehranTimeFa(at)} تهران"
            }
        return when (targetRole) {
        FamilyDeviceRole.ALL -> {
            val seen = listOf(FamilyDeviceRole.MOTHER, FamilyDeviceRole.FATHER, FamilyDeviceRole.CHILD)
                .filter { it.wire in readBy }
            if (seen.isEmpty()) "در انتظار دیدن"
            else "دیده شد: " + seen.joinToString("، ") {
                "${it.labelFa} ${stamp(readBy.getValue(it.wire))}"
            }
        }
        else -> {
            val at = readBy[targetRole.wire]
            if (at != null) "دیده شد ${stamp(at)}" else "در انتظار دیدن"
        }
        }
    }
}

const val MAX_FAMILY_MESSAGES = 20
const val MAX_FAMILY_MESSAGE_LENGTH = 140

fun familyMessageToMap(msg: FamilyMessage): Map<String, Any?> = mapOf(
    "id" to msg.id,
    "targetRole" to msg.targetRole.wire,
    "bodyFa" to msg.bodyFa,
    "createdAtMs" to msg.createdAtMs,
    "readBy" to msg.readBy,
    "senderLabelFa" to msg.senderLabelFa,
    "senderDeviceId" to msg.senderDeviceId,
    "senderRole" to msg.senderRole?.wire,
    "replyToId" to msg.replyToId,
    "serverAtMs" to msg.serverAtMs,
    "ackedByDevices" to msg.ackedByDevices,
)

/** Exact Long from Number or JsonNumber (the wire codec's number
 *  type); fractional/overflow values are rejected, never rounded. */
internal fun exactLongOrNull(v: Any?): Long? = when (v) {
    is ir.ckar.diabetesapp.sync.JsonNumber ->
        v.toLongOrNull() ?: v.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it == it.toLong().toDouble() }
            ?.toLong()
    is Number -> {
        val d = v.toDouble()
        if (d.isFinite() && d == d.toLong().toDouble()) d.toLong()
        else null
    }
    else -> null
}

fun familyMessageFromMap(m: Map<String, Any?>?): FamilyMessage? {
    if (m == null) return null
    val id = (m["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val body = (m["bodyFa"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    /* test48: only an explicit "all" is broadcast. An invalid or
       missing target ("Mother", field dropped) quarantines the
       message instead of leaking a private message to everyone. */
    val target = FamilyDeviceRole.fromWire(m["targetRole"] as? String)
        ?: return null
    val createdAt = exactLongOrNull(m["createdAtMs"]) ?: return null
    val readRaw = m["readBy"] as? Map<*, *>
    val readBy = buildMap<String, Long> {
        readRaw?.forEach { (k, v) ->
            val key = k as? String ?: return@forEach
            val ts = exactLongOrNull(v) ?: return@forEach
            put(key, ts)
        }
    }
    val sender = (m["senderLabelFa"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: "مدیر"
    return FamilyMessage(
        id = id,
        targetRole = target,
        bodyFa = body.take(MAX_FAMILY_MESSAGE_LENGTH),
        createdAtMs = createdAt,
        readBy = readBy,
        senderLabelFa = sender,
        senderDeviceId = m["senderDeviceId"] as? String,
        senderRole = FamilyDeviceRole.fromWire(m["senderRole"] as? String)
            ?.takeIf { it != FamilyDeviceRole.ALL },
        replyToId = (m["replyToId"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
        serverAtMs = exactLongOrNull(m["serverAtMs"])?.takeIf { it > 0 },
        ackedByDevices = (m["ackedByDevices"] as? List<*>)
            ?.mapNotNull { (it as? String)?.takeIf { id -> id.isNotBlank() } }
            ?.distinct().orEmpty(),
    )
}

/** Merge two message lists by id, preserving the union of readBy receipts. */
fun mergeFamilyMessages(
    local: List<FamilyMessage>,
    remote: List<FamilyMessage>,
): List<FamilyMessage> {
    val byId = linkedMapOf<String, FamilyMessage>()
    for (m in local + remote) {
        val prev = byId[m.id]
        if (prev == null) {
            byId[m.id] = m
        } else {
            val mergedRead = LinkedHashMap(prev.readBy)
            for ((role, ts) in m.readBy) {
                val cur = mergedRead[role]
                mergedRead[role] = if (cur == null) ts else minOf(cur, ts)
            }
            val serverAt = listOfNotNull(prev.serverAtMs, m.serverAtMs)
                .maxOrNull()
            byId[m.id] = prev.copy(
                readBy = mergedRead,
                createdAtMs = serverAt ?: minOf(prev.createdAtMs, m.createdAtMs),
                senderRole = prev.senderRole ?: m.senderRole,
                replyToId = prev.replyToId ?: m.replyToId,
                serverAtMs = serverAt,
                senderDeviceId = listOf(m.senderDeviceId, prev.senderDeviceId)
                    .firstOrNull { !it.isNullOrBlank() && it != "local-device" }
                    ?: prev.senderDeviceId ?: m.senderDeviceId,
                ackedByDevices = (prev.ackedByDevices + m.ackedByDevices)
                    .distinct(),
                senderLabelFa = if (prev.senderRole != null) prev.senderLabelFa
                    else m.senderLabelFa,
            )
        }
    }
    /* test48: the 20 cap applies to READ history only. An unread
       message (mother offline since 08:00, 20 newer messages) is
       never evicted by newer traffic. */
    val sorted = byId.values.sortedByDescending { it.displayAtMs }
    fun unread(m: FamilyMessage): Boolean = when (m.targetRole) {
        FamilyDeviceRole.ALL -> listOf(
            FamilyDeviceRole.MOTHER, FamilyDeviceRole.FATHER,
            FamilyDeviceRole.CHILD,
        ).any { it.wire !in m.readBy }
        /* test49: one same-role phone reading it does not prove
           the second same-role phone saw it; a targeted message
           with a single device receipt stays protected from the
           history cap (bounded below). Legacy role-only receipts
           still count as read. */
        else -> m.targetRole.wire !in m.readBy ||
            m.readBy.keys.count {
                it.startsWith("${m.targetRole.wire}@")
            } == 1
    }
    val keptUnread = sorted.filter { unread(it) }
        .take(MAX_FAMILY_MESSAGES * 5)
    val keptRead = sorted.filter { !unread(it) }
        .take(MAX_FAMILY_MESSAGES)
    return (keptUnread + keptRead)
        .sortedByDescending { it.displayAtMs }
}

/**
 * test46: strict delivery. A message targeted at Mother is a
 * received message ONLY on Mother's phone; Father's phone must
 * never card/notify it (test45's generic heads-up on the wrong
 * role made Father receive his own Mother message). ALL reaches
 * every phone. An unset role receives nothing targeted until the
 * role is chosen/inferred, so nothing leaks to the wrong phone.
 */
fun isFamilyMessageRecipient(
    msg: FamilyMessage,
    deviceRole: FamilyDeviceRole,
    roleExplicit: Boolean = true,
    deviceId: String? = null,
): Boolean {
    /* test61: the sending phone never cards/notifies its own
       message, even for ALL or when its stored role was wrong. */
    if (msg.isOwn(deviceId)) return false
    /* test49: ALL reaches a phone with no chosen role too;
       targeted messages still wait for an explicit role. */
    if (!roleExplicit) {
        return msg.targetRole == FamilyDeviceRole.ALL &&
            (deviceId.isNullOrBlank() || msg.readBy.keys.none {
                it.endsWith("@$deviceId")
            })
    }
    return when (msg.targetRole) {
        /* ALL reaches every other phone; sender sees it only in
           the sent/receipt list, never as an incoming card. */
        FamilyDeviceRole.ALL -> !msg.isReadBy(deviceRole, deviceId)
        else -> msg.targetRole == deviceRole &&
            !msg.isReadBy(msg.targetRole, deviceId)
    }
}

/** Oldest unread message targeted at [deviceRole], if any.
 * A second message queues behind the first instead of replacing it. */
fun nextUnreadMessageFor(
    messages: List<FamilyMessage>,
    deviceRole: FamilyDeviceRole,
    deviceId: String? = null,
    roleExplicit: Boolean = true,
): FamilyMessage? = messages
    .sortedBy { it.displayAtMs }
    .firstOrNull {
        isFamilyMessageRecipient(it, deviceRole, roleExplicit, deviceId)
    }

/** Server-reported active (paired, role-bound, not revoked) phones. */
data class FamilyPresence(
    val counts: Map<FamilyDeviceRole, Int> = emptyMap(),
    val known: Boolean = false,
) {
    fun count(role: FamilyDeviceRole): Int = counts[role] ?: 0
    fun isActive(role: FamilyDeviceRole): Boolean = count(role) > 0

    /** A target is selectable only when another active phone can
     * receive it. Unknown presence (offline/old server) stays
     * permissive locally; the server still validates on send. */
    fun canSendTo(
        target: FamilyDeviceRole,
        ownRole: FamilyDeviceRole,
        roleExplicit: Boolean,
    ): Boolean {
        if (!known) return true
        if (target == FamilyDeviceRole.ALL) {
            val total = listOf(
                FamilyDeviceRole.MOTHER, FamilyDeviceRole.FATHER,
                FamilyDeviceRole.CHILD,
            ).sumOf { count(it) }
            return total - (if (roleExplicit) 1 else 0) > 0
        }
        val others = count(target) -
            if (roleExplicit && target == ownRole) 1 else 0
        return others > 0
    }
}

/* ---------- test63: chat paging, newest batch on top ----------
 * Input is chronological (oldest first, as the controller sorts
 * by displayAtMs). The screen shows the last [visibleCount]
 * messages grouped in batches of [pageSize]: the newest batch
 * first (top of the screen), then older batches below it.
 * Inside each batch the order stays chronological (oldest to
 * newest) so a conversation reads naturally. «نمایش بیشتر»
 * grows visibleCount by one page; the batches already shown
 * never reshuffle. */
const val FAMILY_MESSAGE_PAGE_SIZE = 5

fun <T> familyMessageVisibleBatches(
    messagesChronological: List<T>,
    visibleCount: Int,
    pageSize: Int = FAMILY_MESSAGE_PAGE_SIZE,
): List<List<T>> {
    if (messagesChronological.isEmpty() || visibleCount <= 0 ||
        pageSize <= 0) return emptyList()
    val visible = messagesChronological.takeLast(visibleCount)
    val batches = mutableListOf<List<T>>()
    var end = visible.size
    while (end > 0) {
        val start = maxOf(0, end - pageSize)
        batches += visible.subList(start, end).toList()
        end = start
    }
    return batches
}
