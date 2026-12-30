package ir.ckar.diabetesapp.sync

/**
 * Settings compare-and-swap + first-connection conflict rules.
 *
 * Carried from 1.8.21: every settings save carries
 * expectedSettingsUpdatedAt (the version the editor based the change
 * on). A save based on a stale version is refused with a plain reason,
 * never silently overwritten; undefined expected is refused too. The
 * same CAS guards learning-state updates. Settings history is kept.
 *
 * First connection: local entries merge into the server by
 * clientMutationId (idempotent, local log is not deleted). If this
 * phone's doctor settings differ from the server's, NEITHER side is
 * auto-applied: the manager sees both summaries and chooses; choosing
 * "this phone" saves through PIN + CAS and lands in settings history.
 * Settings saves are PIN writes: online-only, never queued.
 */

data class SettingsSnapshot(
    val settings: Map<String, Any?>,
    /** settingsUpdatedAt inside [settings], null = never configured. */
    val updatedAt: String?,
) {
    companion object {
        fun of(settings: Map<String, Any?>): SettingsSnapshot =
            SettingsSnapshot(settings, settings["settingsUpdatedAt"] as? String)
    }
}

sealed interface CasCheck {
    data object Ok : CasCheck
    /** Caller did not state which version it based the edit on. */
    data object MissingExpected : CasCheck
    data class Conflict(val expected: String?, val current: String?) : CasCheck
}

fun checkSettingsCas(expected: String?, expectedProvided: Boolean, current: String?): CasCheck {
    if (!expectedProvided) return CasCheck.MissingExpected
    return if (expected == current) CasCheck.Ok
    else CasCheck.Conflict(expected, current)
}

const val CAS_MISSING_FA =
    "نسخه تنظیمات مشخص نیست و این ذخیره انجام نشد. صفحه را تازه کن و دوباره ذخیره کن."
const val CAS_CONFLICT_FA =
    "تنظیمات عوض شده و این ذخیره انجام نشد تا عددهای تازه بازنویسی نشوند. " +
        "صفحه را تازه کن و دوباره ذخیره کن."

fun casMessageFa(check: CasCheck): String? = when (check) {
    CasCheck.Ok -> null
    CasCheck.MissingExpected -> CAS_MISSING_FA
    is CasCheck.Conflict -> CAS_CONFLICT_FA
}

/**
 * Build updateSettings args for an online-only PIN save. The PIN is
 * placed in args for this single call only; [MutationQueue.enqueue]
 * refuses such args, so it can never reach persistent storage.
 */
fun updateSettingsArgs(
    settings: Map<String, Any?>,
    pin: String,
    reason: String,
    doctorConfirmed: Boolean,
    expectedSettingsUpdatedAt: String?,
): Map<String, Any?> = mapOf(
    "settings" to settings,
    "pin" to pin,
    "reason" to reason,
    "doctorConfirmed" to doctorConfirmed,
    "expectedSettingsUpdatedAt" to expectedSettingsUpdatedAt,
)

/**
 * test41: PIN-free alarm-times save. Only the alarm/sleep fields are
 * extracted from the full settings map — the doctor order and every
 * other setting never leave the phone on this path, and the server
 * whitelist-extracts the same fields again, so a forged extra field
 * cannot change anything else. CAS stamp travels with the save.
 */
fun alarmTimesArgs(
    settings: Map<String, Any?>,
    expectedSettingsUpdatedAt: String?,
): Map<String, Any?> = mapOf(
    "alarms" to settings["alarms"],
    "nightCheckEnabled" to settings["nightCheckEnabled"],
    "nightCheckTime" to settings["nightCheckTime"],
    "remindNight" to settings["remindNight"],
    "bedtimeTime" to settings["bedtimeTime"],
    "routineLearning" to settings["routineLearning"],
    "expectedSettingsUpdatedAt" to expectedSettingsUpdatedAt,
)

enum class FirstConnectionSettings {
    /** Both sides equal (or both unconfigured): nothing to decide. */
    SAME,
    /** Only this phone has settings: offer upload via PIN + CAS. */
    LOCAL_ONLY,
    /** Only the server has settings: adopt server state. */
    SERVER_ONLY,
    /** Both configured and different: manager must choose; no auto-merge. */
    CONFLICT,
}

/**
 * Compare doctor-relevant settings ignoring the version stamp itself
 * and volatile learning internals the server owns. Canonical JSON
 * equality: any real difference is a conflict, never a guess.
 */
fun firstConnectionSettings(
    local: SettingsSnapshot,
    server: SettingsSnapshot,
): FirstConnectionSettings {
    val localSet = local.updatedAt != null
    val serverSet = server.updatedAt != null
    if (!localSet && !serverSet) return FirstConnectionSettings.SAME
    if (localSet && !serverSet) return FirstConnectionSettings.LOCAL_ONLY
    if (!localSet && serverSet) return FirstConnectionSettings.SERVER_ONLY
    return if (comparableSettings(local.settings) ==
        comparableSettings(server.settings)
    ) FirstConnectionSettings.SAME
    else FirstConnectionSettings.CONFLICT
}

private fun comparableSettings(settings: Map<String, Any?>): String {
    val copy = LinkedHashMap(settings)
    copy.remove("settingsUpdatedAt")
    // Learning state syncs inside settings but is not the doctor order;
    // a learning-only difference must not block first connection.
    copy.remove("learning")
    return Json.stringify(copy, canonical = true)
}

/**
 * Entries to enqueue for the first-connection merge: local entries the
 * server does not already have (by clientMutationId). Entries without
 * an id get one at enqueue time and are always sent once; the server
 * duplicate guards are the backstop. Deleted local entries are not
 * resurrected.
 */
fun entriesToMerge(
    localEntries: List<Map<String, Any?>>,
    serverClientMutationIds: Set<String>,
): List<Map<String, Any?>> = localEntries.filter { e ->
    e["deletedAt"] == null &&
        (e["clientMutationId"] as? String)?.let { it !in serverClientMutationIds }
        ?: true
}

/**
 * The settings version stamp after a successful updateSettings. The
 * family server's updateSettings answer is a bare {ok, id, message}
 * with NO settingsUpdatedAt, so the caller must read the new stamp
 * back from getState; keeping the pre-save stamp makes the NEXT save
 * fail CAS against the version this phone itself just wrote. Prefer a
 * stamp in the save answer when a server does send one.
 */
fun settingsStampAfterSave(
    saveResult: Map<String, Any?>,
    fetchedState: Map<String, Any?>?,
): String? =
    saveResult.str("settingsUpdatedAt")?.takeIf { it.isNotBlank() }
        ?: fetchedState?.obj("settings")?.str("settingsUpdatedAt")
            ?.takeIf { it.isNotBlank() }
        ?: fetchedState?.str("settingsUpdatedAt")?.takeIf { it.isNotBlank() }
