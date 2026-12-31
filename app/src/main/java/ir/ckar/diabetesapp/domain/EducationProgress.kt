package ir.ckar.diabetesapp.domain

/*
 * Per-person education and Daily Tip progress (Phase 8).
 *
 * Core rule: medical logs are shared across the family; education
 * read status and Daily Tip rotation belong strictly to one person
 * (role + deviceId). Reading a lesson on Father's phone never marks
 * it read on Mother's or Child's phone, and legacy unattributed
 * shared read rows are never auto-ticked for anyone.
 */

data class PersonalEducationProgress(
    val profileKey: String,
    val roleWire: String,
    val deviceId: String? = null,
    val readLessonIds: Set<String> = emptySet(),
    val lessonReadAtMs: Map<String, Long> = emptyMap(),
    val tipIndex: Int = 0,
    val tipNextAtMs: Long = 0L,
    val tipUpdatedAtMs: Long = 0L,
    val tipReadDayKey: String = "",
    val tipReadIndices: Set<Int> = emptySet(),
    val tipCycleSeenIndices: Set<Int> = emptySet(),
    val tipLastShownIndex: Int? = null,
    val updatedAtMs: Long = 0L,
)

/** Stable key isolating progress per role and per device. */
fun educationProfileKey(role: FamilyDeviceRole, deviceId: String?): String {
    val cleanRole = if (role == FamilyDeviceRole.ALL) FamilyDeviceRole.MOTHER.wire else role.wire
    /* test48: lossless encoding — "phone.01" and "phone01" must
       not collide; long ids hash instead of truncating. */
    val rawDev = deviceId?.trim()?.takeIf { it.isNotEmpty() }
    val cleanDev = when {
        rawDev == null -> "local"
        rawDev.length <= 24 -> "d" + rawDev.toByteArray(Charsets.UTF_8)
            .joinToString("") { "%02x".format(it) }
        else -> "h" + java.security.MessageDigest
            .getInstance("SHA-256")
            .digest(rawDev.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(40)
    }
    return "$cleanRole:$cleanDev"
}

fun emptyEducationProgress(
    role: FamilyDeviceRole,
    deviceId: String?,
): PersonalEducationProgress {
    val cleanRole = if (role == FamilyDeviceRole.ALL) FamilyDeviceRole.MOTHER else role
    val cleanDev = deviceId?.trim()?.takeIf { it.isNotEmpty() }
    return PersonalEducationProgress(
        profileKey = educationProfileKey(cleanRole, cleanDev),
        roleWire = cleanRole.wire,
        deviceId = cleanDev,
    )
}

/**
 * Mark a lesson read ONLY inside [current]'s profile.
 * Never alters another profile.
 */
fun markProfileLessonRead(
    current: PersonalEducationProgress,
    lessonId: String,
    atMs: Long,
): PersonalEducationProgress {
    val id = lessonId.trim()
    if (id.isEmpty() || id in current.readLessonIds) return current
    val prevAt = current.lessonReadAtMs[id]
    val nextReadAt = if (prevAt == null) atMs else minOf(prevAt, atMs)
    return current.copy(
        readLessonIds = current.readLessonIds + id,
        lessonReadAtMs = current.lessonReadAtMs + (id to nextReadAt),
        updatedAtMs = maxOf(current.updatedAtMs, atMs),
    )
}

/**
 * Advance Daily Tip rotation ONLY inside [current]'s profile.
 */
fun advanceProfileDailyTip(
    current: PersonalEducationProgress,
    nextTipAtMs: Long,
    nowMs: Long,
    readTipIndex: Int? = null,
    dayKey: String = "",
): PersonalEducationProgress = current.copy(
    tipIndex = current.tipIndex + 1,
    tipNextAtMs = nextTipAtMs,
    tipUpdatedAtMs = maxOf(current.tipUpdatedAtMs, nowMs),
    tipReadDayKey = dayKey.ifBlank { current.tipReadDayKey },
    tipReadIndices = when {
        readTipIndex == null -> current.tipReadIndices
        dayKey.isNotBlank() && dayKey != current.tipReadDayKey ->
            setOf(readTipIndex)
        else -> current.tipReadIndices + readTipIndex
    },
    tipCycleSeenIndices = if (readTipIndex == null) {
        current.tipCycleSeenIndices
    } else {
        val seen = current.tipCycleSeenIndices + readTipIndex
        if (seen.size >= DAILY_TIPS_FA.size) setOf(readTipIndex) else seen
    },
    tipLastShownIndex = readTipIndex ?: current.tipLastShownIndex,
    updatedAtMs = maxOf(current.updatedAtMs, nowMs),
)

/**
 * Record that [tipIndex] is the tip currently shown to this person.
 * Persisted synchronously by the controller so closing and
 * reopening the app rotates to the next tip instead of repeating
 * this one. When the whole cycle has been shown, a fresh cycle
 * starts with the current tip as its first seen entry.
 */
fun markProfileTipShown(
    current: PersonalEducationProgress,
    tipIndex: Int,
    nowMs: Long,
): PersonalEducationProgress {
    if (current.tipLastShownIndex == tipIndex &&
        tipIndex in current.tipCycleSeenIndices
    ) return current
    val seen = current.tipCycleSeenIndices + tipIndex
    return current.copy(
        tipCycleSeenIndices =
            if (seen.size >= DAILY_TIPS_FA.size) setOf(tipIndex) else seen,
        tipLastShownIndex = tipIndex,
        tipUpdatedAtMs = maxOf(current.tipUpdatedAtMs, nowMs),
        updatedAtMs = maxOf(current.updatedAtMs, nowMs),
    )
}

/**
 * Order-independent merge of two snapshots for the SAME profileKey.
 * Read lesson sets union (keeping earliest read timestamp); Daily Tip
 * state picks whichever record was updated most recently (on tie,
 * higher tipIndex / tipNextAtMs wins so tips never jump backward).
 */
fun mergeSingleEducationProgress(
    local: PersonalEducationProgress,
    remote: PersonalEducationProgress,
): PersonalEducationProgress {
    require(local.profileKey == remote.profileKey) {
        "Cannot merge education progress from different profiles: ${local.profileKey} vs ${remote.profileKey}"
    }
    val mergedReadIds = local.readLessonIds + remote.readLessonIds
    val mergedReadAt = LinkedHashMap<String, Long>()
    for (id in mergedReadIds) {
        val a = local.lessonReadAtMs[id]
        val b = remote.lessonReadAtMs[id]
        val chosen = when {
            a != null && b != null -> minOf(a, b)
            a != null -> a
            b != null -> b
            else -> null
        }
        if (chosen != null) mergedReadAt[id] = chosen
    }
    val useRemoteTip = when {
        remote.tipUpdatedAtMs > local.tipUpdatedAtMs -> true
        remote.tipUpdatedAtMs < local.tipUpdatedAtMs -> false
        remote.tipIndex > local.tipIndex -> true
        remote.tipIndex < local.tipIndex -> false
        else -> remote.tipNextAtMs > local.tipNextAtMs
    }
    return PersonalEducationProgress(
        profileKey = local.profileKey,
        roleWire = local.roleWire.ifBlank { remote.roleWire },
        deviceId = local.deviceId ?: remote.deviceId,
        readLessonIds = mergedReadIds,
        lessonReadAtMs = mergedReadAt,
        tipReadDayKey = maxOf(local.tipReadDayKey, remote.tipReadDayKey),
        tipReadIndices = when {
            local.tipReadDayKey == remote.tipReadDayKey ->
                local.tipReadIndices + remote.tipReadIndices
            local.tipReadDayKey > remote.tipReadDayKey ->
                local.tipReadIndices
            else -> remote.tipReadIndices
        },
        // Newer profile wins the cycle set: a blind union would
        // resurrect tips from a cycle that already restarted.
        tipCycleSeenIndices = if (useRemoteTip) {
            remote.tipCycleSeenIndices
        } else {
            local.tipCycleSeenIndices
        },
        tipLastShownIndex = if (useRemoteTip) {
            remote.tipLastShownIndex ?: local.tipLastShownIndex
        } else {
            local.tipLastShownIndex ?: remote.tipLastShownIndex
        },
        tipIndex = if (useRemoteTip) remote.tipIndex else local.tipIndex,
        tipNextAtMs = if (useRemoteTip) remote.tipNextAtMs else local.tipNextAtMs,
        tipUpdatedAtMs = maxOf(local.tipUpdatedAtMs, remote.tipUpdatedAtMs),
        updatedAtMs = maxOf(local.updatedAtMs, remote.updatedAtMs),
    )
}

/**
 * Merge full profile maps strictly per profileKey.
 * Profiles present on only one side are preserved untouched; no lesson
 * or tip ever leaks across different profile keys.
 */
fun mergeEducationProgressMaps(
    local: Map<String, PersonalEducationProgress>,
    remote: Map<String, PersonalEducationProgress>,
): Map<String, PersonalEducationProgress> {
    val out = LinkedHashMap<String, PersonalEducationProgress>()
    val allKeys = local.keys + remote.keys
    for (key in allKeys) {
        val l = local[key]
        val r = remote[key]
        out[key] = when {
            l != null && r != null -> mergeSingleEducationProgress(l, r)
            l != null -> l
            else -> r!!
        }
    }
    return out
}

/**
 * Safe legacy migration helper: pre-existing shared read ids have no
 * reliable owner, so they are quarantined here and NOT attributed to
 * Mother, Father, or Child automatically.
 */
data class LegacyEducationMigrationResult(
    val unattributedLessonIds: Set<String>,
    val noteFa: String?,
)

fun migrateLegacySharedEducation(legacyCardIds: Collection<String>): LegacyEducationMigrationResult {
    val knownIds = EDUCATION_LESSONS_FA.map { it.id }.toSet()
    val clean = legacyCardIds.map { it.trim() }.filter { it in knownIds }.toSet()
    val note = if (clean.isEmpty()) null
    else "چند درس در نسخه قبل ثبت شده بود، ولی معلوم نبود کی خوانده. برای همین برای کسی خودکار تیک نخورد."
    return LegacyEducationMigrationResult(
        unattributedLessonIds = clean,
        noteFa = note,
    )
}

fun personalEducationToMap(p: PersonalEducationProgress): Map<String, Any?> = mapOf(
    "profileKey" to p.profileKey,
    "role" to p.roleWire,
    "deviceId" to p.deviceId,
    "readLessonIds" to p.readLessonIds.sorted(),
    "lessonReadAtMs" to p.lessonReadAtMs,
    "tipIndex" to p.tipIndex,
    "tipNextAtMs" to p.tipNextAtMs,
    "tipUpdatedAtMs" to p.tipUpdatedAtMs,
    "tipReadDayKey" to p.tipReadDayKey,
    "tipReadIndices" to p.tipReadIndices.sorted(),
    "tipCycleSeenIndices" to p.tipCycleSeenIndices.sorted(),
    "tipLastShownIndex" to p.tipLastShownIndex,
    "updatedAtMs" to p.updatedAtMs,
)

fun personalEducationFromMap(
    fallbackKey: String?,
    m: Map<String, Any?>?,
): PersonalEducationProgress? {
    if (m == null) return null
    val roleWire = (m["role"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackKey?.substringBefore(':')?.takeIf { it.isNotEmpty() }
        ?: FamilyDeviceRole.MOTHER.wire
    val role = FamilyDeviceRole.fromWire(roleWire) ?: FamilyDeviceRole.MOTHER
    val deviceId = (m["deviceId"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
    val profileKey = (m["profileKey"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackKey?.trim()?.takeIf { it.isNotEmpty() }
        ?: educationProfileKey(role, deviceId)
    val readIds = (m["readLessonIds"] as? List<*>)
        ?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
        ?.toSet()
        .orEmpty()
    val readAtRaw = m["lessonReadAtMs"] as? Map<*, *>
    val readAt = buildMap<String, Long> {
        readAtRaw?.forEach { (k, v) ->
            val key = k as? String ?: return@forEach
            val ts = (v as? Number)?.toLong() ?: return@forEach
            put(key, ts)
        }
    }
    return PersonalEducationProgress(
        profileKey = profileKey,
        roleWire = role.wire,
        deviceId = deviceId,
        readLessonIds = readIds + readAt.keys,
        lessonReadAtMs = readAt,
        tipIndex = (m["tipIndex"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
        tipNextAtMs = (m["tipNextAtMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
        tipUpdatedAtMs = (m["tipUpdatedAtMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
        tipReadDayKey = (m["tipReadDayKey"] as? String)?.trim().orEmpty(),
        tipReadIndices = (m["tipReadIndices"] as? List<*>)
            ?.mapNotNull { (it as? Number)?.toInt() }?.toSet().orEmpty(),
        tipCycleSeenIndices = (m["tipCycleSeenIndices"] as? List<*>)
            ?.mapNotNull { (it as? Number)?.toInt() }?.toSet().orEmpty(),
        tipLastShownIndex = (m["tipLastShownIndex"] as? Number)?.toInt(),
        updatedAtMs = (m["updatedAtMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
    )
}

fun educationProgressMapToWire(
    profiles: Map<String, PersonalEducationProgress>,
): Map<String, Any?> = profiles.mapValues { (_, p) -> personalEducationToMap(p) }

fun educationProgressMapFromWire(
    raw: Map<*, *>?,
): Map<String, PersonalEducationProgress> {
    if (raw == null) return emptyMap()
    val out = LinkedHashMap<String, PersonalEducationProgress>()
    raw.forEach { (k, v) ->
        val key = (k as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
        @Suppress("UNCHECKED_CAST")
        val valueMap = v as? Map<String, Any?> ?: return@forEach
        val parsed = personalEducationFromMap(key, valueMap) ?: return@forEach
        out[parsed.profileKey] = parsed
    }
    return out
}
