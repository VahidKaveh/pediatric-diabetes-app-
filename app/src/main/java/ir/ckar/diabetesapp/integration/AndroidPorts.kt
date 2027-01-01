package ir.ckar.diabetesapp.integration

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import ir.ckar.diabetesapp.MainActivity
import ir.ckar.diabetesapp.data.AppDatabase
import ir.ckar.diabetesapp.data.AppPrefs
import ir.ckar.diabetesapp.data.CustomFoodEntity
import ir.ckar.diabetesapp.data.EducationReadEntity
import ir.ckar.diabetesapp.data.EntryEntity
import ir.ckar.diabetesapp.data.FavoriteEntity
import ir.ckar.diabetesapp.data.SecureStore
import ir.ckar.diabetesapp.data.SettingsEntity
import ir.ckar.diabetesapp.data.SettingsHistoryEntity
import ir.ckar.diabetesapp.data.SyncRepository
import ir.ckar.diabetesapp.data.UnknownFoodEntity
import ir.ckar.diabetesapp.data.UsualMealEntity
import ir.ckar.diabetesapp.data.migration.WebViewLegacyProbe
import ir.ckar.diabetesapp.domain.isoOf
import ir.ckar.diabetesapp.platform.AlarmScheduler
import ir.ckar.diabetesapp.platform.NextStepWidget
import ir.ckar.diabetesapp.platform.WidgetSnapshot
import ir.ckar.diabetesapp.platform.NotificationChannels
import ir.ckar.diabetesapp.platform.PlatformWorkers
import ir.ckar.diabetesapp.platform.ScheduledAlarm
import ir.ckar.diabetesapp.platform.reconcileAlarms
import ir.ckar.diabetesapp.sync.ActionOutcome
import ir.ckar.diabetesapp.sync.EnqueueResult
import ir.ckar.diabetesapp.sync.Json
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.PairOutcome
import ir.ckar.diabetesapp.sync.SyncClient
import ir.ckar.diabetesapp.sync.asList
import ir.ckar.diabetesapp.sync.asObject
import ir.ckar.diabetesapp.sync.num
import ir.ckar.diabetesapp.sync.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* Production ports over Room / DataStore / Keystore / SyncRepository /
 * AlarmManager / WorkManager / widget. No endpoint, token or family
 * name is baked in anywhere here. */

class RoomLogStore(private val db: AppDatabase) : LogStore {
    /* Serializes check-then-write so concurrent upserts of one
       clientMutationId cannot race into a unique-constraint crash. */
    private val writeLock = Any()
    override suspend fun allEntries(): List<StoredEntry> =
        withContext(Dispatchers.IO) { db.entries().all().map { it.toStored() } }

    override suspend fun upsert(entry: StoredEntry): StoredEntry =
        withContext(Dispatchers.IO) {
            synchronized(writeLock) {
                val dao = db.entries()
                val nowIso = isoOf(System.currentTimeMillis())
                var result: StoredEntry? = null
                db.runInTransaction {
                    val existing = entry.clientMutationId
                        ?.let { dao.byClientMutationId(it) }
                        ?: entry.localId.takeIf { it > 0 }
                            ?.let { id ->
                                dao.all().firstOrNull { it.localId == id }
                            }
                    result = if (existing != null) {
                        val updated = entry.toEntity(existing.localId)
                            .copy(
                                createdAt = existing.createdAt,
                                updatedAt = nowIso,
                                baseUpdatedAtIso = entry.baseUpdatedAtIso
                                    ?: existing.baseUpdatedAtIso,
                            )
                        dao.update(updated)
                        updated.toStored()
                    } else {
                        val id = dao.insert(entry.toEntity(0)
                            .copy(createdAt = nowIso, updatedAt = nowIso))
                        entry.copy(localId = id)
                    }
                }
                result!!
            }
        }

    override suspend fun deleteLocalEntry(clientMutationId: String): Boolean =
        withContext(Dispatchers.IO) {
            val row = db.entries().byClientMutationId(clientMutationId)
                ?: return@withContext false
            if (row.serverId != null) return@withContext false
            db.entries().deleteByLocalId(row.localId); true
        }

    override suspend fun settings(): Pair<Map<String, Any?>?, String?> =
        withContext(Dispatchers.IO) {
            val row = db.settings().get()
            Json.parseOrNull(row?.settingsJson).asObject() to
                row?.settingsUpdatedAt
        }

    override suspend fun saveSettings(
        settings: Map<String, Any?>, updatedAtIso: String?,
        reasonFa: String, doctorConfirmed: Boolean,
        before: Map<String, Any?>?,
    ) = withContext(Dispatchers.IO) {
        db.settings().put(SettingsEntity(
            settingsJson = Json.stringify(settings),
            settingsUpdatedAt = updatedAtIso,
        ))
        db.settings().insertHistory(SettingsHistoryEntity(
            changedAt = isoOf(System.currentTimeMillis()),
            actor = "manager", reason = reasonFa,
            doctorConfirmed = doctorConfirmed,
            beforeJson = Json.stringify(before ?: emptyMap<String, Any?>()),
            afterJson = Json.stringify(settings),
        ))
        Unit
    }

    override suspend fun customFoods(): List<Map<String, Any?>> =
        withContext(Dispatchers.IO) {
            db.foods().customFoods().map {
                mapOf<String, Any?>(
                    "clientKey" to it.clientKey, "name" to it.name,
                    "labelCarbsG" to it.labelCarbsG,
                    "labelFatG" to it.labelFatG,
                    "labelProteinG" to it.labelProteinG,
                    "labelAmount" to it.labelAmount,
                    "labelUnit" to it.labelUnit,
                    "zeroConfirmed" to it.zeroConfirmed,
                )
            }
        }

    override suspend fun saveCustomFood(food: Map<String, Any?>) =
        withContext(Dispatchers.IO) {
            db.foods().putCustomFood(CustomFoodEntity(
                clientKey = food.str("clientKey") ?: return@withContext,
                name = food.str("name") ?: "",
                labelCarbsG = food.num("labelCarbsG") ?: 0.0,
                labelFatG = food.num("labelFatG"),
                labelProteinG = food.num("labelProteinG"),
                labelAmount = food.num("labelAmount") ?: 1.0,
                labelUnit = food.str("labelUnit") ?: "gram",
                zeroConfirmed = food["zeroConfirmed"] == true,
            ))
        }

    override suspend fun unknownFoods(): List<Map<String, Any?>> =
        withContext(Dispatchers.IO) {
            db.foods().unknownFoods().map {
                mapOf<String, Any?>(
                    "clientKey" to it.clientKey, "name" to it.name,
                    "eaten" to it.eaten, "unitFa" to it.unitFa,
                )
            }
        }

    override suspend fun favorites(): List<String> =
        withContext(Dispatchers.IO) { db.foods().favorites() }

    override suspend fun usualMeals(): List<Map<String, Any?>> =
        withContext(Dispatchers.IO) {
            db.foods().usualMeals().map {
                mapOf<String, Any?>(
                    "name" to it.name,
                    "items" to Json.parseOrNull(it.itemsJson).asList(),
                )
            }
        }

    override suspend fun educationRead(): List<String> =
        withContext(Dispatchers.IO) { db.foods().educationRead() }

    override suspend fun markEducationRead(cardId: String) =
        withContext(Dispatchers.IO) {
            db.foods().markEducation(EducationReadEntity(cardId))
        }

    override suspend fun importBackupRows(
        entries: List<StoredEntry>,
        customFoods: List<Map<String, Any?>>,
        unknownFoods: List<Map<String, Any?>>,
        favorites: List<String>,
        usualMeals: List<Map<String, Any?>>,
        educationRead: List<String>,
    ) = withContext(Dispatchers.IO) {
        val nowIso = isoOf(System.currentTimeMillis())
        entries.forEach { e ->
            val exists = e.clientMutationId
                ?.let { db.entries().byClientMutationId(it) }
            if (exists == null) {
                db.entries().insert(e.toEntity(0)
                    .copy(createdAt = nowIso, updatedAt = nowIso))
            }
        }
        customFoods.forEach { m ->
            val key = m.str("clientKey") ?: return@forEach
            db.foods().putCustomFood(CustomFoodEntity(
                clientKey = key, name = m.str("name") ?: "",
                labelCarbsG = m.num("labelCarbsG") ?: 0.0,
                labelFatG = m.num("labelFatG"),
                labelProteinG = m.num("labelProteinG"),
                labelAmount = m.num("labelAmount") ?: 1.0,
                labelUnit = m.str("labelUnit") ?: "",
                zeroConfirmed = m["zeroConfirmed"] == true,
            ))
        }
        unknownFoods.forEach { m ->
            val key = m.str("clientKey") ?: m.str("name") ?: return@forEach
            db.foods().putUnknownFood(UnknownFoodEntity(
                clientKey = key, name = m.str("name") ?: "",
                eaten = m.num("eaten") ?: 0.0,
                unitFa = m.str("unitFa") ?: "",
            ))
        }
        favorites.forEach { db.foods().addFavorite(FavoriteEntity(it)) }
        usualMeals.forEach { m ->
            db.foods().insertUsualMeal(UsualMealEntity(
                name = m.str("name") ?: "",
                itemsJson = Json.stringify(m["items"] ?: emptyList<Any?>()),
            ))
        }
        educationRead.forEach {
            db.foods().markEducation(EducationReadEntity(it))
        }
        Unit
    }

    private fun EntryEntity.toStored() = StoredEntry(
        localId = localId, serverId = serverId,
        clientMutationId = clientMutationId, kind = kind, status = status,
        occurredAtIso = occurredAt, occurredAtMs = occurredAtMs,
        payload = Json.parseOrNull(payloadJson).asObject() ?: emptyMap(),
        history = Json.parseOrNull(historyJson).asList()
            ?.mapNotNull { it.asObject() } ?: emptyList(),
        deletedAtIso = deletedAt, corrupt = corrupt,
        syncState = syncState,
        baseUpdatedAtIso = baseUpdatedAtIso,
    )

    private fun StoredEntry.toEntity(id: Long) = EntryEntity(
        localId = id, serverId = serverId,
        clientMutationId = clientMutationId, kind = kind, status = status,
        occurredAt = occurredAtIso, occurredAtMs = occurredAtMs,
        payloadJson = Json.stringify(payload),
        historyJson = Json.stringify(history),
        deletedAt = deletedAtIso, corrupt = corrupt,
        syncState = syncState,
        createdAt = occurredAtIso, updatedAt = occurredAtIso,
        baseUpdatedAtIso = baseUpdatedAtIso,
    )
}

class DataStorePrefs(private val prefs: AppPrefs) : PrefsStore {
    override suspend fun syncConfig(): SyncConfigState {
        val c = prefs.syncConfigNow()
        return SyncConfigState(
            endpoint = c.endpoint, alternateEndpoint = c.alternateEndpoint,
            deviceName = c.deviceName, deviceId = c.deviceId,
            wasPaired = c.wasPaired, lastSyncAtMs = c.lastSyncAtMs,
            lastSyncErrorFa = c.lastSyncErrorFa,
            migrationDone = c.migrationDone,
        )
    }
    override suspend fun blob(key: String): String? = prefs.blob(key)
    override suspend fun putBlob(key: String, value: String?) =
        prefs.putBlob(key, value)
    override fun blobSync(key: String): String? = prefs.blobSync(key)
    override fun putBlobSync(key: String, value: String?): Boolean =
        prefs.putBlobSync(key, value)
    override suspend fun setMigrationDone() = prefs.setMigrationDone()
}

class KeystoreSecrets(private val secure: SecureStore) : SecretStore {
    override fun readToken(): SecretRead = secure.readToken().toPort()
    override fun readPinHash(): SecretRead = secure.readPinHash().toPort()
    override fun writePinHash(hash: String?): Boolean =
        secure.writePinHash(hash)
    private fun SecureStore.ReadResult.toPort(): SecretRead = when (this) {
        is SecureStore.ReadResult.Present -> SecretRead.Present(value)
        SecureStore.ReadResult.Absent -> SecretRead.Absent
        SecureStore.ReadResult.Unreadable -> SecretRead.Unreadable
    }
}

class RepositorySyncPort(
    private val repo: SyncRepository,
) : SyncPort {
    override suspend fun pair(
        endpoint: String, alternate: String, code: String, deviceName: String,
    ): PairOutcome = repo.pair(endpoint, alternate, code, deviceName)

    override suspend fun disconnect() = repo.disconnect()

    override suspend fun enqueue(
        action: String, args: Map<String, Any?>,
        localEntry: Map<String, Any?>?,
    ): String? = withContext(Dispatchers.IO) {
        when (val r = repo.enqueueBound(action, args, localEntry)) {
            is EnqueueResult.Queued -> r.mutation.clientMutationId
            is EnqueueResult.AlreadyQueued -> r.mutation.clientMutationId
            is EnqueueResult.IdMismatch -> null
            EnqueueResult.RejectedPin -> null
        }
    }

    override suspend fun flush(
        includeFailed: Boolean,
        excludeActions: Set<String>,
    ): MutationQueue.FlushReport? =
        repo.flushQueue(includeFailed, excludeActions = excludeActions)

    override suspend fun queueCounts(): Pair<Int, Int> =
        repo.queueCounts()

    override suspend fun callRead(
        action: String, args: Map<String, Any?>,
    ): ActionOutcome? = repo.callReadAction(action, args)

    override suspend fun callPinWrite(
        action: String, args: Map<String, Any?>,
    ): ActionOutcome? = repo.callReadAction(action, args)

    override suspend fun saveSyncStatus(atMs: Long?, errorFa: String?) =
        repo.saveSyncStatus(atMs, errorFa)

    override suspend fun resolveUpdateIds(
        serverIdsByMutation: Map<String, Any?>,
        versionsByMutation: Map<String, String?>,
    ): Int = withContext(Dispatchers.IO) {
        repo.queue.resolveUpdateIds(
            serverIdsByMutation, versionsByMutation)
    }
    override suspend fun queuePendingIds(): Set<String> =
        withContext(Dispatchers.IO) {
            val items = repo.pendingForCurrent()
            buildSet {
                items.forEach { m ->
                    add(m.clientMutationId)
                    (m.args["entryClientMutationId"] as? String)?.let(::add)
                }
            }
        }
    override suspend fun queuePendingActions(): List<String> =
        withContext(Dispatchers.IO) {
            repo.pendingForCurrent().map { it.action }
        }
    override suspend fun queueFailedIds(): Set<String> =
        withContext(Dispatchers.IO) {
            val items = repo.failedForCurrent()
            buildSet {
                items.forEach { m ->
                    add(m.clientMutationId)
                    (m.args["entryClientMutationId"] as? String)?.let(::add)
                }
            }
        }
    override suspend fun failedItems(): List<FailedQueueItem> =
        withContext(Dispatchers.IO) {
            repo.failedForCurrent().map { m ->
                val payload = m.args["payload"] as? Map<*, *>
                FailedQueueItem(
                    clientMutationId = m.clientMutationId,
                    action = m.action,
                    failedReasonFa = m.failedReasonFa,
                    failedAtMs = m.failedAtMs,
                    localEntry = m.localEntry,
                    needsDuplicateReason =
                        m.action in setOf("addEntry", "updateEntry") &&
                        (m.failedReasonFa?.contains("بازه هشدار") == true) &&
                        ((payload?.get("duplicateReason") as? String)
                            ?.trim()?.length ?: 0) < 2,
                )
            }
        }
    override suspend fun retryFailed(id: String?): MutationQueue.FlushReport? =
        repo.flushQueue(includeFailed = true, onlyFailedId = id)
    override suspend fun addFailedDuplicateReason(
        id: String, reason: String,
    ): Boolean = withContext(Dispatchers.IO) {
        repo.queue.addDuplicateReasonToFailed(id, reason)
    }
    override suspend fun deleteFailed(id: String): Boolean =
        withContext(Dispatchers.IO) { repo.queue.deleteFailed(id) }
    override suspend fun deleteQueuedOrFailed(id: String): Boolean =
        withContext(Dispatchers.IO) {
            repo.queue.deleteQueuedOrFailed(id)
        }
}

class AndroidPlatform(
    private val context: Context,
    private val secure: SecureStore,
) : PlatformPort {
    override fun scheduleAlarms(alarms: List<PlatformAlarm>) {
        /* Reconcile, never blindly replace: an occurrence that
           already fired keeps its پیگیری trigger/attempt, an
           overdue occurrence fires immediately, and an occurrence
           the domain no longer wants (value entered, basal done,
           insulin confirmed, entry edited/deleted) is cancelled
           together with its notification. See AlarmFollowUp.kt. */
        val wanted = alarms.map { a ->
            ScheduledAlarm(
                id = a.id, kind = a.kind, triggerAtMillis = a.atMs,
                titleFa = a.titleFa, bodyFa = a.bodyFa,
                destination = a.destination, dueAtMs = a.atMs,
                baseIds = a.baseIds, actionKinds = a.actionKinds,
                urgent = a.urgent, repeatMinutes = a.repeatMinutes,
                sound = a.sound, vibrate = a.vibrate,
                bypassSilentDnd = a.bypassSilentDnd,
            )
        }
        val plan = reconcileAlarms(
            wanted, AlarmScheduler.scheduled(context),
            System.currentTimeMillis(),
        )
        plan.cancelIds.forEach { AlarmScheduler.cancel(context, it) }
        plan.schedule.forEach { AlarmScheduler.schedule(context, it) }
        /* test26: completed/orphan notifications auto-clear after
           every entry and sync (this runs on every refreshAll). */
        AlarmScheduler.dismissStaleNotifications(
            context, wanted.map { it.id }.toSet(),
        )
    }

    override fun cancelAlarm(id: String) = AlarmScheduler.cancel(context, id)

    override fun appVersionCode(): Long = runCatching {
        val info = context.packageManager.getPackageInfo(
            context.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION") info.versionCode.toLong()
        }
    }.getOrDefault(0)

    override suspend fun downloadAndInstallUpdate(
        url: String, sha256: String, expectedVersionCode: Long,
        onProgress: (Long, Long) -> Unit,
    ): String? = kotlinx.coroutines.withContext(
        kotlinx.coroutines.Dispatchers.IO,
    ) {
        try {
            val uri = java.net.URI(url)
            if (uri.scheme != "https") {
                return@withContext "نشانی به‌روزرسانی امن نیست."
            }
            val dir = java.io.File(context.cacheDir, "updates")
                .apply { mkdirs() }
            val file = java.io.File(dir, "update.apk")
            var currentUri = uri
            var conn: java.net.HttpURLConnection? = null
            try {
                var hops = 0
                while (true) {
                    conn?.disconnect()
                    val c = (currentUri.toURL().openConnection()
                        as java.net.HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 15000; readTimeout = 60000
                    }
                    conn = c
                    val code = c.responseCode
                    if (code in setOf(301, 302, 303, 307, 308)) {
                        if (hops >= 3) {
                            return@withContext "تعداد تغییر مسیرهای به‌روزرسانی زیاد است."
                        }
                        val loc = c.getHeaderField("Location")
                            ?: return@withContext "نشانی جدید به‌روزرسانی خالی است."
                        val nextUri = runCatching { currentUri.resolve(loc) }.getOrNull()
                            ?: return@withContext "نشانی جدید به‌روزرسانی معتبر نیست."
                        if (!nextUri.scheme.equals("https", ignoreCase = true)) {
                            return@withContext "نشانی به‌روزرسانی امن نیست."
                        }
                        currentUri = nextUri
                        hops++
                        continue
                    }
                    if (code !in 200..299) {
                        return@withContext "فایل به‌روزرسانی از سرور نیامد."
                    }
                    break
                }
                val digest = java.security.MessageDigest
                    .getInstance("SHA-256")
                var total = 0L
                val expectedBytes = conn!!.contentLengthLong
                onProgress(0L, expectedBytes)
                var lastPercent = -1
                conn!!.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > 60L * 1024 * 1024) {
                                file.delete()
                                return@withContext "فایل به‌روزرسانی بیش از حد بزرگ است."
                            }
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                            val pct = if (expectedBytes > 0)
                                ((total * 100) / expectedBytes)
                                    .toInt().coerceIn(0, 100) else -1
                            if (pct != lastPercent) {
                                lastPercent = pct
                                onProgress(total, expectedBytes)
                            }
                        }
                    }
                }
                val actualSha = digest.digest().joinToString("") {
                    "%02x".format(it)
                }
                if (!actualSha.equals(sha256.trim(), ignoreCase = true)) {
                    file.delete()
                    return@withContext "فایل به‌روزرسانی سالم نیست؛ نصب نشد."
                }
            } finally {
                conn?.disconnect()
            }
            val pm = context.packageManager
            val flags = if (android.os.Build.VERSION.SDK_INT >= 28) {
                android.content.pm.PackageManager
                    .GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                android.content.pm.PackageManager.GET_SIGNATURES
            }
            val archive = pm.getPackageArchiveInfo(file.path, flags)
                ?: run {
                    file.delete()
                    return@withContext "فایل به‌روزرسانی خوانده نشد."
                }
            val archiveCode =
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    archive.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    archive.versionCode.toLong()
                }
            if (archive.packageName != context.packageName ||
                archiveCode != expectedVersionCode ||
                archiveCode <= appVersionCode()) {
                file.delete()
                return@withContext "این فایل نسخه تازه همین برنامه نیست؛ نصب نشد."
            }
            fun certs(info: android.content.pm.PackageInfo):
                Set<String> {
                val signatures =
                    if (android.os.Build.VERSION.SDK_INT >= 28) {
                        info.signingInfo?.apkContentsSigners
                            ?.toList() ?: emptyList()
                    } else {
                        @Suppress("DEPRECATION")
                        info.signatures?.toList() ?: emptyList()
                    }
                return signatures.map {
                    java.security.MessageDigest.getInstance("SHA-256")
                        .digest(it.toByteArray())
                        .joinToString("") { b -> "%02x".format(b) }
                }.toSet()
            }
            val current = pm.getPackageInfo(context.packageName, flags)
            if (certs(archive).isEmpty() ||
                certs(archive) != certs(current)) {
                file.delete()
                return@withContext "امضای فایل با برنامه فعلی یکی نیست؛ نصب نشد."
            }
            if (!pm.canRequestPackageInstalls()) {
                val settingsIntent = android.content.Intent(
                    android.provider.Settings
                        .ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse(
                        "package:" + context.packageName),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settingsIntent)
                return@withContext "اول اجازه نصب از این برنامه را بده، بعد دوباره دکمه به‌روزرسانی را بزن."
            }
            val apkUri = androidx.core.content.FileProvider
                .getUriForFile(
                    context,
                    context.packageName + ".fileprovider", file,
                )
            val install = android.content.Intent(
                android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(
                    apkUri,
                    "application/vnd.android.package-archive")
                addFlags(
                    android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                        android.content.Intent
                            .FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(install)
            null
        } catch (e: Throwable) {
            "به‌روزرسانی انجام نشد؛ اینترنت را بررسی کن و دوباره بزن."
        }
    }

    override fun updateWidget(snapshot: WidgetSnapshot) =
        NextStepWidget.update(context, snapshot)

    override fun enqueueSyncWork() = PlatformWorkers.enqueueSync(context)

    override fun notifySync(titleFa: String, bodyFa: String) {
        NotificationChannels.ensure(context)
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_DESTINATION, "ANALYSIS")
        }
        val pending = PendingIntent.getActivity(
            context, titleFa.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(
            context, NotificationChannels.SYNC,
        )
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(titleFa).setContentText(bodyFa)
            .setAutoCancel(true).setContentIntent(pending).build()
        context.getSystemService(NotificationManager::class.java)
            ?.notify(titleFa.hashCode(), notification)
    }

    /* test57: deterministic doctor-rule change notice. Tap opens
       the explanation page (TITRATION) with the evidence; the
       full reason rides in BigText so nothing is truncated. */
    override fun notifyTitrationChange(
        changeKey: String, titleFa: String, bodyFa: String,
    ) {
        NotificationChannels.ensure(context)
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_DESTINATION, "TITRATION")
        }
        val id = ("titration:" + changeKey).hashCode()
        val pending = PendingIntent.getActivity(
            context, id, open,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(
            context, NotificationChannels.TITRATION,
        )
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(titleFa).setContentText(bodyFa)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(bodyFa),
            )
            .setAutoCancel(true).setContentIntent(pending).build()
        context.getSystemService(NotificationManager::class.java)
            ?.notify(id, notification)
    }

    override fun notifyAdvice(
        titleFa: String, bodyFa: String, destination: String,
        sound: Boolean, vibrate: Boolean, bypassSilentDnd: Boolean,
    ) = ir.ckar.diabetesapp.platform.AlarmNotifications.postAdvice(
        context, titleFa, bodyFa, destination,
        sound, vibrate, bypassSilentDnd)

    override fun cancelTitrationChange() {
        val manager = context.getSystemService(
            android.app.NotificationManager::class.java) ?: return
        runCatching {
            manager.activeNotifications
                .filter { it.notification.channelId ==
                    NotificationChannels.TITRATION }
                .forEach { manager.cancel(it.id) }
        }
    }

    override fun cancelAdvice() =
        ir.ckar.diabetesapp.platform.AlarmScheduler
            .dismissAdviceNotifications(context)

    override fun notifyFamilyMessage(
        messageId: String, titleFa: String, bodyFa: String,
    ) = ir.ckar.diabetesapp.platform.AlarmNotifications
        .postFamilyMessage(context, messageId, titleFa, bodyFa)

    override fun notifyAppUpdate(
        versionName: String?, versionCode: Long,
    ) = ir.ckar.diabetesapp.platform.AlarmNotifications
        .postAppUpdate(context, versionName, versionCode)

    override fun appUpdateNoticeEligible(): Boolean {
        NotificationChannels.ensure(context)
        val manager = context.getSystemService(
            NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(
            NotificationChannels.APP_UPDATE)
        return channel == null ||
            channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    override fun appUpdateNoticeActiveVersion(): Long {
        val manager = context.getSystemService(
            NotificationManager::class.java) ?: return 0
        val active = manager.activeNotifications.firstOrNull {
            it.tag == "app-update" && it.id == 1004
        } ?: return 0
        return active.notification.extras.getLong(
            ir.ckar.diabetesapp.platform.AlarmNotifications
                .EXTRA_UPDATE_VERSION, 0)
    }

    override fun cancelAppUpdateNotice() =
        ir.ckar.diabetesapp.platform.AlarmNotifications
            .cancelAppUpdate(context)

    override fun cancelFamilyMessage(messageId: String) =
        ir.ckar.diabetesapp.platform.AlarmNotifications
            .cancelFamilyMessage(context, messageId)

    override fun legacyWebViewPresent(): Boolean =
        WebViewLegacyProbe.probe(
            context,
            secure.readToken() is SecureStore.ReadResult.Present,
        ).webViewDataPresent

    override fun legacyTokenPresent(): Boolean =
        secure.readToken() is SecureStore.ReadResult.Present

}

/** Build the production controller. Alternate endpoint is read live
 *  from DataStore cache filled by the controller's config load. */
object AppFactory {
    @Volatile private var controller: AppController? = null
    @Volatile var alternateEndpointCache: String = ""

    fun controller(
        context: Context, scope: kotlinx.coroutines.CoroutineScope,
    ): AppController = controller ?: synchronized(this) {
        controller ?: run {
            val app = context.applicationContext
            val db = AppDatabase.get(app)
            val prefs = AppPrefs(app)
            val secure = SecureStore(app)
            val client = SyncClient(
                alternateEndpoint = { alternateEndpointCache },
            )
            val repo = SyncRepository(db, prefs, secure, client)
            AppController(
                // Own application scope: a cancelled ViewModel scope
                // must not kill worker/composition work (U31).
                scope = kotlinx.coroutines.CoroutineScope(
                    kotlinx.coroutines.SupervisorJob() +
                        kotlinx.coroutines.Dispatchers.Main.immediate
                ),
                store = RoomLogStore(db),
                prefs = DataStorePrefs(prefs),
                secrets = KeystoreSecrets(secure),
                sync = RepositorySyncPort(repo),
                platform = AndroidPlatform(app, secure),
            ).also { controller = it }
        }
    }
}
