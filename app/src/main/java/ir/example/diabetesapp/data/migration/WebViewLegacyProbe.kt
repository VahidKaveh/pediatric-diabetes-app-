package ir.example.diabetesapp.data.migration

import android.content.Context
import java.io.File

/**
 * What a native build can and cannot read from a 1.8.21 install after
 * an in-place upgrade (same applicationId + signing key):
 *
 * READABLE EXACTLY
 *  - SecureToken SharedPreferences + Keystore key (SecureStore):
 *    same app uid, same data directory, keys survive upgrade.
 *  - Any plain SharedPreferences / files the old app wrote natively.
 *
 * PRESENT ON DISK BUT NO PUBLIC API
 *  - WebView localStorage: Chromium LevelDB under
 *    <dataDir>/app_webview/Default/Local Storage/leveldb (origin
 *    https://localhost). Android exposes no API to read another
 *    origin's localStorage without a WebView. Parsing LevelDB directly
 *    is brittle (log + sstable compaction, tombstones for deleted
 *    keys, UTF-16/Latin-1 value encodings, Chromium-internal key
 *    prefixes) and can resurrect stale/deleted values — unacceptable
 *    as the sole path for a medical log and an offline queue.
 *  - sessionStorage (meal draft): session-scoped, may already be gone.
 *
 * Therefore the supported migration paths are, in order:
 *  1. Backup file exported from 1.8.21 BEFORE upgrading, restored in
 *     the native app (entries/foods/settings; queue items already
 *     synced are on the server; unsynced queue must be flushed first
 *     or it is not in the backup — see report checklist).
 *  2. Server resync: token survives (above); manager re-enters the
 *     endpoint (it lived in localStorage) and the log pulls from the
 *     family server. Unsynced queue items do NOT survive this path.
 *  3. Optional one-time WebView migration screen (decision required:
 *     it conflicts with the "no WebView" acceptance rule; if approved,
 *     it loads a blank page at the legacy origin via request
 *     interception, reads localStorage once, then destroys the WebView
 *     and its data, and is removed in the following release).
 *
 * This probe only DETECTS legacy WebView data so first-run UI can warn
 * the manager before anything is overwritten. It never parses it.
 * Nothing in the native app may clear app_webview until migration is
 * resolved: deleting it destroys the only copy of the queue/local log.
 */
object WebViewLegacyProbe {

    data class ProbeResult(
        val webViewDataPresent: Boolean,
        val localStorageBytes: Long,
        val secureTokenPresent: Boolean,
    )

    fun probe(context: Context, secureTokenPresent: Boolean): ProbeResult {
        val levelDb = File(
            context.dataDir,
            "app_webview/Default/Local Storage/leveldb",
        )
        val bytes = if (levelDb.isDirectory) {
            levelDb.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } else 0L
        return ProbeResult(
            webViewDataPresent = bytes > 0,
            localStorageBytes = bytes,
            secureTokenPresent = secureTokenPresent,
        )
    }
}
