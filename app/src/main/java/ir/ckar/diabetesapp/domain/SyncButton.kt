package ir.ckar.diabetesapp.domain

/* test65: home sync button + sanitized sync-error details.
 * Pure logic so the enabled/disabled rule and the redaction are
 * unit-tested without Android. Sync itself never needs the
 * manager PIN; pairing/server-address changes still do. */

enum class SyncButtonKind { SYNCED, NEEDS_SYNC, SYNCING, NOT_PAIRED }

data class SyncButtonState(
    val kind: SyncButtonKind,
    val enabled: Boolean,
    val labelFa: String,
)

/**
 * Enabled exactly when there is something to sync: queued/failed
 * records, a recorded sync error, or no successful sync yet.
 * Disabled while syncing, when fully synced, and when this phone
 * is not paired (pairing stays in the manager area).
 */
fun syncButtonState(
    paired: Boolean,
    syncing: Boolean,
    queuePending: Int,
    queueFailed: Int,
    hasSyncError: Boolean,
    lastSyncAtMs: Long?,
): SyncButtonState = when {
    !paired -> SyncButtonState(
        SyncButtonKind.NOT_PAIRED, false, "همگام‌سازی")
    syncing -> SyncButtonState(
        SyncButtonKind.SYNCING, false, "در حال همگام‌سازی…")
    queuePending > 0 || queueFailed > 0 || hasSyncError ||
        lastSyncAtMs == null -> SyncButtonState(
        SyncButtonKind.NEEDS_SYNC, true, "همگام‌سازی")
    else -> SyncButtonState(
        SyncButtonKind.SYNCED, false, "همگام است")
}

/** Host[:port] only: scheme, path, query and userinfo never leak. */
fun endpointHostPort(endpoint: String?): String? {
    val raw = endpoint?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val afterScheme = raw.substringAfter("://", raw)
    val hostPort = afterScheme
        .substringBefore('/').substringBefore('?')
        .substringBefore('#').substringAfterLast('@')
        .trim()
    return hostPort.takeIf {
        it.isNotEmpty() &&
            it.all { c -> c.isLetterOrDigit() || c in ".-_:" }
    }
}

/** HTTP status embedded in a plain error text («کد 500»), if any. */
fun extractHttpStatus(errorFa: String?): Int? {
    if (errorFa.isNullOrBlank()) return null
    val m = Regex("""(?:کد|HTTP)\s*[: ]?\s*(\d{3})""")
        .find(errorFa) ?: return null
    return m.groupValues[1].toIntOrNull()
        ?.takeIf { it in 100..599 }
}

/**
 * Redact anything credential-shaped from a technical error text:
 * bearer tokens, pin/token/code assignments, full URLs (host
 * only) and long opaque strings. The result is safe to copy and
 * send to the manager/support.
 */
fun redactSyncErrorText(raw: String?): String {
    var s = raw?.trim().orEmpty()
    if (s.isEmpty()) return "—"
    // Full URLs -> host[:port] only.
    s = Regex("""https?://[^\s"']+""").replace(s) { m ->
        endpointHostPort(m.value) ?: "[server]"
    }
    // key=value / key: value credential assignments.
    s = Regex(
        """(?i)\b(pin|managerPin|token|accessToken|code|pairingCode|password|secret|authorization)\b\s*[:=]\s*[^\s,;]+""",
    ).replace(s) { m -> "${m.groupValues[1]}=[حذف شد]" }
    // Bearer credentials.
    s = Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-+/=]+""")
        .replace(s, "Bearer [حذف شد]")
    // Long opaque strings (tokens/hashes) — keep short words/codes.
    s = Regex("""[A-Za-z0-9_\-+/=]{24,}""")
        .replace(s, "[حذف شد]")
    return s
}

/** Copyable technical details for a sync error, already sanitized. */
fun sanitizedSyncErrorDetails(
    timeFa: String,
    endpoint: String?,
    errorFa: String?,
    queuePending: Int,
    queueFailed: Int,
    appVersionCode: Long,
): String {
    val lines = mutableListOf(
        "جزئیات خطای همگام‌سازی",
        "زمان: $timeFa",
        "سرور: ${endpointHostPort(endpoint) ?: "—"}",
        "خطا: ${redactSyncErrorText(errorFa)}",
    )
    extractHttpStatus(errorFa)?.let {
        lines += "کد HTTP: $it"
    }
    lines += "در صف ارسال: $queuePending"
    lines += "ذخیره‌نشده: $queueFailed"
    lines += "نسخه برنامه: $appVersionCode"
    return lines.joinToString("\n")
}
