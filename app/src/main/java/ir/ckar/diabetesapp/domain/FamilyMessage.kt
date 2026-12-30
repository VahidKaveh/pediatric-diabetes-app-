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
                /* test45: the family phones are paired under the
                   parents' own names; without this the mother's
                   phone had no role and targeted messages could
                   silently miss her. */
                n.contains("مادر") || n.contains("ندا") ||
                    n.contains("mother") || n.contains("mom") -> MOTHER
                n.contains("پدر") || n.contains("وهاب") ||
                    n.contains("father") || n.contains("dad") -> FATHER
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
) {
    fun isForRole(role: FamilyDeviceRole): Boolean =
        targetRole == FamilyDeviceRole.ALL || targetRole == role

    fun isReadBy(role: FamilyDeviceRole): Boolean =
        role.wire in readBy

    fun markRead(role: FamilyDeviceRole, atMs: Long): FamilyMessage =
        copy(readBy = readBy + (role.wire to atMs))

    fun receiptFa(): String = when (targetRole) {
        FamilyDeviceRole.ALL -> {
            val seen = listOf(FamilyDeviceRole.MOTHER, FamilyDeviceRole.FATHER, FamilyDeviceRole.CHILD)
                .filter { it.wire in readBy }
            if (seen.isEmpty()) "در انتظار دیدن"
            else "دیده شده توسط: " + seen.joinToString("، ") { it.labelFa }
        }
        else -> {
            val at = readBy[targetRole.wire]
            if (at != null) "دیده شد (${tehranTimeFa(at)})" else "در انتظار دیدن"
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
)

fun familyMessageFromMap(m: Map<String, Any?>?): FamilyMessage? {
    if (m == null) return null
    val id = (m["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val body = (m["bodyFa"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val target = FamilyDeviceRole.fromWire(m["targetRole"] as? String) ?: FamilyDeviceRole.ALL
    val createdAt = (m["createdAtMs"] as? Number)?.toLong() ?: return null
    val readRaw = m["readBy"] as? Map<*, *>
    val readBy = buildMap<String, Long> {
        readRaw?.forEach { (k, v) ->
            val key = k as? String ?: return@forEach
            val ts = (v as? Number)?.toLong() ?: return@forEach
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
            byId[m.id] = prev.copy(
                readBy = mergedRead,
                createdAtMs = maxOf(prev.createdAtMs, m.createdAtMs),
            )
        }
    }
    return byId.values
        .sortedByDescending { it.createdAtMs }
        .take(MAX_FAMILY_MESSAGES)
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
    if (!roleExplicit) return false
    return when (msg.targetRole) {
        /* ALL reaches every phone incl. sender (test36 family
           test message must be visible on the sending phone). */
        FamilyDeviceRole.ALL -> !msg.isReadBy(deviceRole)
        else -> msg.targetRole == deviceRole &&
            !msg.isReadBy(msg.targetRole)
    }
}

/** First unread message targeted at [deviceRole], if any. */
fun nextUnreadMessageFor(
    messages: List<FamilyMessage>,
    deviceRole: FamilyDeviceRole,
    deviceId: String? = null,
    roleExplicit: Boolean = true,
): FamilyMessage? = messages
    .sortedByDescending { it.createdAtMs }
    .firstOrNull {
        isFamilyMessageRecipient(it, deviceRole, roleExplicit, deviceId)
    }
