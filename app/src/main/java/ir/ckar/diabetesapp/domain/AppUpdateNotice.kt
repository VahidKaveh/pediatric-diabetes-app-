package ir.ckar.diabetesapp.domain

/* test51: app-update notification decision (pure).
 *
 * The server publishes appUpdate {versionCode, versionName,
 * apkUrl, sha256}; the home card already shows it. This decides
 * the one-shot system notification, like a normal app:
 *  - NOTIFY once per new version code, only above the high-water
 *    mark of versions already notified (a server rollback to a
 *    lower code never re-alerts, and restoring it does not
 *    repeat); never when the installed code is unknown (0);
 *  - CLEAR when the installed version has caught up (after the
 *    update) or the server no longer offers a newer version —
 *    regardless of the recorded marker, so an orphan notice
 *    whose marker write was lost is still removed;
 *  - NONE otherwise.
 * Tapping the notification opens the app on Home, where the
 * update card with the install button is. */
enum class UpdateNoticeAction { NOTIFY, CLEAR, CLEAR_STALE, NONE }

fun updateNoticeAction(
    serverVersionCode: Long,
    installedVersionCode: Long,
    lastNotifiedVersionCode: Long,
): UpdateNoticeAction = when {
    installedVersionCode <= 0 -> UpdateNoticeAction.NONE
    serverVersionCode > installedVersionCode &&
        serverVersionCode > lastNotifiedVersionCode ->
        UpdateNoticeAction.NOTIFY
    serverVersionCode <= installedVersionCode ->
        UpdateNoticeAction.CLEAR
    /* Server rolled back below the notified version but still
       offers a newer-than-installed one: the tray notice names
       a version no longer offered — remove it, keep the
       high-water mark so restoring it stays silent. */
    serverVersionCode < lastNotifiedVersionCode ->
        UpdateNoticeAction.CLEAR_STALE
    else -> UpdateNoticeAction.NONE
}
