package ir.ckar.diabetesapp.sync

import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Family-server sync protocol client (docs/SYNC-PROTOCOL-fa.md).
 *
 *  POST {base}/pair     {code, deviceName}        -> {ok, token, message}
 *  POST {base}/actions  {action, args} + Bearer   -> bare action result
 *
 * Those are the ONLY two POST routes the family server implements.
 * There is no self-revoke route: disconnecting on the phone clears the
 * local token, but the device stays valid server-side until the server
 * manager revokes it there. The UI must say so, never fake revocation.
 *
 * No server address, token or pairing code is baked into the source or
 * the APK: the manager enters the endpoint in settings, the token comes
 * from pairing and lives in Keystore-backed storage (data/SecureStore).
 * There is deliberately NO default endpoint constant here.
 *
 * Transport is HttpURLConnection: no extra dependency, no WebView CORS
 * preflight problem (the 1.7.0 field defect that forced native HTTP in
 * the Capacitor shell cannot recur in a native client).
 */

object EndpointRules {
    /**
     * Null when acceptable. HTTPS only; the anonymized placeholder host
     * is rejected with its own message so it never reads as a network
     * failure (1.8.3 field defect). Empty = local-only mode, allowed.
     */
    fun errorFa(value: String): String? {
        val v = value.trim()
        if (v.isEmpty()) return null
        val uri = try { URI(v) } catch (e: Exception) {
            return "آدرس سرور درست نیست. باید با https:// شروع شود."
        }
        val host = uri.host?.lowercase()
            ?: return "آدرس سرور درست نیست. باید با https:// شروع شود."
        if (host == "sample.invalid") {
            return "آدرس سرور هنوز آدرس نمونه است. آدرس واقعی سرور خانواده را وارد کن."
        }
        if (uri.scheme?.lowercase() != "https") {
            return "آدرس سرور باید https باشد تا دفتر خانواده رمزگذاری‌شده بماند."
        }
        if (uri.userInfo != null) return "آدرس سرور درست نیست."
        return null
    }

    fun isUsable(value: String): Boolean =
        value.isNotBlank() && errorFa(value) == null

    /** {base}/pair derived from the configured actions endpoint. */
    fun pairUrl(endpoint: String): String? = siblingUrl(endpoint, "pair")

    /** The actions URL itself, normalized (query/fragment dropped). */
    fun actionsUrl(endpoint: String): String? {
        val uri = parse(endpoint) ?: return null
        /* test48: keep the ENCODED path. uri.path decodes %20 to a
           raw space and rebuild() then produced an invalid URL. */
        val path = uri.rawPath?.trimEnd('/').orEmpty()
        return rebuild(uri, when {
            path.isEmpty() -> "/actions"
            path.endsWith("/actions") -> path
            else -> "$path/actions"
        })
    }

    private fun siblingUrl(endpoint: String, leaf: String): String? {
        val uri = parse(endpoint) ?: return null
        val base = (uri.rawPath ?: "")
            .replace(Regex("/actions/?$"), "")
            .trimEnd('/')
        return rebuild(uri, "$base/$leaf")
    }

    private fun parse(endpoint: String): URI? {
        if (!isUsable(endpoint)) return null
        return try { URI(endpoint.trim()) } catch (e: Exception) { null }
    }

    private fun rebuild(uri: URI, path: String): String {
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val host = uri.host.orEmpty()
        val hostPart = if (host.contains(':') &&
            !host.startsWith("[")
        ) "[$host]" else host
        return "https://$hostPart$port$path"
    }

}

object SyncMessages {
    fun httpFa(status: Int, pairing: Boolean): String = when {
        pairing && status == 403 ->
            "سرور این گوشی را قبول نکرد؛ کد جفت‌سازی ممکن است درست باشد ولی " +
                "این گوشی قبلاً باطل شده باشد. از مدیر سرور کد تازه و بررسی دستگاه را بخواه."
        pairing && (status == 400 || status == 401) ->
            "کد جفت‌سازی درست نیست یا مهلتش تمام شده. از مدیر سرور کد تازه بگیر و دوباره وارد کن."
        status == 401 || status == 403 ->
            "سرور این گوشی را قبول نکرد. اتصال این گوشی ممکن است باطل شده باشد. دوباره جفت‌سازی کن."
        status == 404 ->
            "سرور جواب داد، ولی این نشانی روی سرور نیست. آدرس سرور را در تنظیمات بررسی کن."
        status == 429 ->
            "تلاش‌ها زیاد شده و سرور موقتاً جواب نمی‌دهد. چند دقیقه صبر کن و دوباره بزن."
        status >= 500 ->
            "خود سرور خطا داد (کد $status)؛ اینترنت گوشی سالم است. کمی بعد دوباره بزن یا به مدیر سرور بگو."
        else ->
            "سرور جواب غیرمنتظره داد (کد $status)؛ دوباره بزن و اگر ماند به مدیر سرور بگو."
    }

    /** The request never got an answer. Sanitized: no URL/token/code. */
    fun networkFa(error: Throwable): String = when (error) {
        is SocketTimeoutException ->
            "سرور در وقت مقرر جواب نداد. اینترنت گوشی یا خود سرور کند یا قطع است. دوباره بزن."
        is SSLException ->
            "اتصال امن به سرور برقرار نشد (گواهی سرور). ساعت گوشی را بررسی کن. اگر مشکل ماند، به مدیر سرور بگو."
        is UnknownHostException ->
            "نام سرور پیدا نشد. اینترنت گوشی را بررسی کن و آدرس سرور را در تنظیمات چک کن."
        else -> "به سرور وصل نشد. اینترنت گوشی و آدرس سرور را بررسی کن."
    }

    const val UNREADABLE_FA =
        "سرور جواب داد، ولی جوابش خوانا نبود. نشانی سرور (…/actions) را در تنظیمات بررسی کن."
}

sealed interface PairOutcome {
    data class Paired(val token: String, val deviceId: String?) : PairOutcome
    data class Failed(val messageFa: String) : PairOutcome
}

sealed interface ActionOutcome {
    /** Bare action result object as returned by the server. */
    data class Answered(val result: Map<String, Any?>) : ActionOutcome
    data class HttpError(val status: Int, val messageFa: String) : ActionOutcome
    data class NetworkError(val messageFa: String) : ActionOutcome
    data class Unreadable(val messageFa: String) : ActionOutcome
}

/** Raw HTTP seam so protocol logic is unit-testable without a network. */
fun interface RawHttp {
    /** Throws IOException on transport failure. */
    fun post(url: String, headers: Map<String, String>, bodyJson: String): RawResponse
}

data class RawResponse(val status: Int, val body: String)

/** Marks a failure that proves the request never reached the server. */
class NeverArrivedException(cause: Throwable) : IOException(cause.message, cause)

class HttpUrlConnectionRawHttp(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 15_000,
) : RawHttp {
    override fun post(
        url: String,
        headers: Map<String, String>,
        bodyJson: String,
    ): RawResponse {
        /* test48: a malformed URL is a transport error the caller
           can show, never an uncaught IllegalArgumentException. */
        val conn = try {
            URI(url).toURL().openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw IOException("bad endpoint url", e)
        }
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.doOutput = true
            conn.instanceFollowRedirects = false
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            // Bounded read: a hostile/broken endpoint must not OOM
            // the phone with an endless body (8 MB cap).
            val body = stream?.let { s ->
                val buf = ByteArray(8192); val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = s.read(buf); if (n < 0) break
                    total += n
                    if (total > 8_000_000) throw java.io.IOException("response too large")
                    out.write(buf, 0, n)
                }
                out.toByteArray().toString(Charsets.UTF_8)
            }.orEmpty()
            return RawResponse(status, body)
        } catch (e: ConnectException) {
            throw NeverArrivedException(e)
        } catch (e: UnknownHostException) {
            throw NeverArrivedException(e)
        } finally {
            conn.disconnect()
        }
    }
}

class SyncClient(
    private val http: RawHttp = HttpUrlConnectionRawHttp(),
    /**
     * Optional manager-configured alternate endpoint (same server, other
     * route) from settings. Nothing is baked in: no address or port of
     * any real server exists in this source.
     */
    private val alternateEndpoint: () -> String? = { null },
) {
    /**
     * Pair with a one-time code. The code is used once and never stored.
     * Caller persists token+endpoint atomically (token first) only on
     * [PairOutcome.Paired].
     */
    fun pair(
        endpoint: String,
        code: String,
        deviceName: String,
        /**
         * Alternate endpoint typed for THIS pairing attempt. Null =
         * fall back to the configured alternate; blank = explicitly no
         * alternate, so a stale alternate from a previous server can
         * never receive this one-time code.
         */
        alternateEndpointOverride: String? = null,
    ): PairOutcome {
        EndpointRules.errorFa(endpoint)?.let { return PairOutcome.Failed(it) }
        if (endpoint.isBlank()) return PairOutcome.Failed("اول آدرس سرور را بنویس.")
        // Server codes are alphanumeric groups (XXXX-XXXX-XXXX) and the
        // server normalizes case/dashes itself; mirror that here so a
        // code typed with spaces or lowercase still pairs, and reject a
        // clearly incomplete code locally instead of burning a round
        // trip (server minimum after normalization is 8 characters).
        val normalizedCode = code.filter { it.isLetterOrDigit() }.uppercase()
        if (normalizedCode.length < 8) {
            return PairOutcome.Failed("کد جفت‌سازی را کامل بنویس.")
        }
        val url = EndpointRules.pairUrl(endpoint)
            ?: return PairOutcome.Failed("آدرس سرور درست نیست.")
        val alternate = alternateEndpointOverride ?: alternateEndpoint().orEmpty()
        EndpointRules.errorFa(alternate)?.let { return PairOutcome.Failed(it) }
        val body = Json.stringify(
            mapOf("code" to normalizedCode, "deviceName" to deviceName),
        )
        val res = try {
            postWithAlternate(url, EndpointRules.pairUrl(alternate), jsonHeaders(null), body)
        } catch (e: IOException) {
            return PairOutcome.Failed(
                SyncMessages.networkFa(unwrap(e)) +
                    " ثبت و محاسبه روی گوشی ادامه دارد.",
            )
        }
        if (res.status !in 200..299) {
            return PairOutcome.Failed(
                SyncMessages.httpFa(res.status, pairing = true) +
                    " ثبت و محاسبه روی گوشی ادامه دارد.",
            )
        }
        val data = Json.parseOrNull(res.body).asObject()
        val token = data?.str("token")
        if (token.isNullOrBlank() || token.length < 8) {
            return PairOutcome.Failed("سرور توکن نداد. جفت‌سازی انجام نشد.")
        }
        return PairOutcome.Paired(token, data.str("deviceId"))
    }

    /** POST {action, args} with the device token. Bare result returned. */
    fun callAction(
        endpoint: String,
        token: String,
        action: String,
        args: Map<String, Any?>,
    ): ActionOutcome {
        val url = EndpointRules.actionsUrl(endpoint)
            ?: return ActionOutcome.Unreadable(SyncMessages.UNREADABLE_FA)
        val body = Json.stringify(mapOf("action" to action, "args" to args))
        val res = try {
            /* test65: actions are reads or idempotent mutations
               (clientMutationId), so ANY transport failure — including
               a wedged primary route that dies mid-TLS-handshake
               (2027-01-01 field defect: 8445 accept loop stuck,
               alternate never tried) — retries once on the alternate. */
            postWithAlternate(
                url,
                EndpointRules.actionsUrl(alternateEndpoint().orEmpty()),
                jsonHeaders(token), body,
                retryAnyTransport = true,
            )
        } catch (e: IOException) {
            return ActionOutcome.NetworkError(SyncMessages.networkFa(unwrap(e)))
        }
        if (res.status !in 200..299) {
            // Prefer the server's own plain reason when it sent one in
            // Persian. The family server's transport-level reasons are
            // English ("unauthorized", "unknown action", ...); those
            // must never reach the family UI raw — the Persian mapping
            // below covers every status.
            val serverMsg = Json.parseOrNull(res.body).asObject()
                ?.let { it.str("message") ?: it.str("error") }
                ?.takeIf { msg -> msg.any { it in '\u0600'..'\u06FF' } }
            return ActionOutcome.HttpError(
                res.status,
                serverMsg ?: SyncMessages.httpFa(res.status, pairing = false),
            )
        }
        val result = Json.parseOrNull(res.body).asObject()
            ?: return ActionOutcome.Unreadable(SyncMessages.UNREADABLE_FA)
        return ActionOutcome.Answered(result)
    }

    /**
     * One retry on the manager-configured alternate endpoint.
     * Pairing ([retryAnyTransport] false): only when the failure proves
     * the request never arrived (connect/DNS) — timeouts and mid-stream
     * failures propagate, the one-time code may already be consumed.
     * Actions ([retryAnyTransport] true): any transport failure retries
     * once; reads are safe and writes carry clientMutationId, so the
     * server deduplicates a request that did arrive.
     */
    private fun postWithAlternate(
        url: String,
        alternateUrl: String?,
        headers: Map<String, String>,
        body: String,
        retryAnyTransport: Boolean = false,
    ): RawResponse {
        try {
            return http.post(url, headers, body)
        } catch (e: IOException) {
            if (!retryAnyTransport && e !is NeverArrivedException) throw e
            if (alternateUrl.isNullOrBlank() || alternateUrl == url) throw e
            return http.post(alternateUrl, headers, body)
        }
    }

    private fun jsonHeaders(token: String?): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["Content-Type"] = "application/json"
        if (!token.isNullOrBlank()) h["Authorization"] = "Bearer $token"
        return h
    }

    private fun unwrap(e: IOException): Throwable = e.cause ?: e
}


/**
 * getState pagination. The server returns entries newest-first, at most
 * `limit` per page (default 1000), plus hasMoreEntries; the next page
 * is addressed by the cursor (cursorOccurredAt + cursorId) of the
 * oldest entry of the current page. A single unpaged call silently
 * drops every entry older than the first page on a fresh phone, so
 * pull must loop until [nextPageArgs] returns null.
 */
object GetStatePager {
    /**
     * The family server's getState answer is the bare state object and
     * carries NO ok field (entries/settings/hasMoreEntries, ok absent). Requiring ok=true rejected every
     * successful pull after pairing. Accept a page when it is not an
     * explicit ok=false and it carries the entries list.
     */
    fun isStatePage(page: Map<String, Any?>): Boolean =
        page["ok"] != false && page.list("entries") != null &&
            page["access"] != "denied" &&
            page["settingsCorrupt"] != true

    const val PAGE_SIZE = 1000
    /** Hard stop so a misbehaving server cannot loop the pull forever. */
    const val MAX_PAGES = 50

    fun firstPageArgs(): Map<String, Any?> =
        mapOf("limit" to JsonNumber(PAGE_SIZE.toString()))

    /**
     * Args for the next page, or null when this page is the last one
     * (or carries no usable cursor, in which case looping would
     * re-fetch the same page forever).
     */
    /** test48: end-of-pages vs broken cursor are different facts.
     *  A page claiming hasMoreEntries with no usable cursor is an
     *  INCOMPLETE pull, never a successful end. */
    fun cursorBroken(page: Map<String, Any?>): Boolean {
        if (page["hasMoreEntries"] != true) return false
        val entries = page.list("entries") ?: return true
        val last = entries.lastOrNull().asObject() ?: return true
        if (last.str("occurredAt").isNullOrBlank()) return true
        return last["id"] == null
    }

    fun nextPageArgs(page: Map<String, Any?>): Map<String, Any?>? {
        if (page["hasMoreEntries"] != true) return null
        val entries = page.list("entries") ?: return null
        val last = entries.lastOrNull().asObject() ?: return null
        val occurredAt = last.str("occurredAt")?.takeIf { it.isNotBlank() }
            ?: return null
        val id = last["id"] ?: return null
        val out = mutableMapOf<String, Any?>(
            "limit" to JsonNumber(PAGE_SIZE.toString()),
            "cursorOccurredAt" to occurredAt,
            "cursorId" to id,
        )
        /* test49: pin the snapshot bound across pages. */
        page["snapshotMaxId"]?.let { out["snapshotMaxId"] = it }
        return out
    }
}

/**
 * Adapt [SyncClient] to the queue: business ok=false parks with the
 * server's reason; a write answer without a boolean ok is unreadable
 * (protocol mismatch), never "no internet" and never blindly accepted.
 */
class SyncQueueTransport(
    private val client: SyncClient,
    private val endpoint: () -> String,
    private val token: () -> String,
) : MutationTransport {
    override suspend fun send(m: QueuedMutation): TransportOutcome =
        when (val r = client.callAction(
            endpoint(), token(), m.action,
            /* Reserved local keys (connection binding, delete
               tombstone, any legacy PIN) never leave the phone. */
            m.args.filterKeys {
                it !in PIN_ARG_KEYS && !it.startsWith("_")
            },
        )) {
            is ActionOutcome.Answered -> when (r.result["ok"]) {
                true -> TransportOutcome.Accepted(r.result)
                false -> TransportOutcome.Refused(
                    r.result.str("message")?.takeIf { it.isNotBlank() }
                        ?: "سرور این ثبت را قبول نکرد.",
                )
                else -> TransportOutcome.Unreadable(SyncMessages.UNREADABLE_FA)
            }
            is ActionOutcome.HttpError ->
                TransportOutcome.HttpError(r.status, r.messageFa)
            is ActionOutcome.NetworkError ->
                TransportOutcome.NetworkError(r.messageFa)
            is ActionOutcome.Unreadable ->
                TransportOutcome.Unreadable(r.messageFa)
        }
}
