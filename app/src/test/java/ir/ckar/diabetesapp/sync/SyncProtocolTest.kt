package ir.ckar.diabetesapp.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SyncProtocolTest {
    private val endpoint = "https://sync.invalid/actions"

    @Test fun endpointRules() {
        assertNull(EndpointRules.errorFa(""))
        assertNull(EndpointRules.errorFa(endpoint))
        assertNotNull(EndpointRules.errorFa("http://sync.invalid/actions"))
        assertNotNull(EndpointRules.errorFa("https://sample.invalid/actions"))
        assertNotNull(EndpointRules.errorFa("not a url"))
        assertEquals("https://sync.invalid/pair", EndpointRules.pairUrl(endpoint))
        assertEquals(
            "https://sync.invalid/base/pair",
            EndpointRules.pairUrl("https://sync.invalid/base/actions/"),
        )
        assertEquals(
            "https://sync.invalid/base/actions",
            EndpointRules.actionsUrl("https://sync.invalid/base"),
        )
        assertEquals(
            "https://sync.invalid/actions",
            EndpointRules.actionsUrl("https://sync.invalid"),
        )
    }

    @Test fun pairSuccessAndFailure() {
        val ok = SyncClient(RawHttp { _, _, _ ->
            RawResponse(200, """{"token":"token-123456","deviceId":"dev-1"}""")
        })
        val paired = ok.pair(endpoint, "ABCD-2345-EFGH", "phone") as PairOutcome.Paired
        assertEquals("dev-1", paired.deviceId)

        val bad = SyncClient(RawHttp { _, _, _ -> RawResponse(401, "{}") })
        assertTrue(bad.pair(endpoint, "ABCD-2345-EFGH", "phone") is PairOutcome.Failed)

        val noToken = SyncClient(RawHttp { _, _, _ -> RawResponse(200, "{}") })
        assertTrue(noToken.pair(endpoint, "ABCD-2345-EFGH", "phone") is PairOutcome.Failed)
    }

    @Test fun actionBareResultAndServerReason() {
        val client = SyncClient(RawHttp { _, headers, body ->
            assertEquals("Bearer tok", headers["Authorization"])
            assertTrue(body.contains("\"action\":\"addEntry\""))
            RawResponse(200, """{"ok":false,"message":"دلیل"}""")
        })
        val r = client.callAction(endpoint, "tok", "addEntry", mapOf("x" to JsonNumber("1")))
        assertTrue(r is ActionOutcome.Answered)

        val http = SyncClient(RawHttp { _, _, _ ->
            RawResponse(422, """{"message":"پیام سرور"}""")
        })
        val e = http.callAction(endpoint, "tok", "addEntry", emptyMap())
        assertEquals("پیام سرور", (e as ActionOutcome.HttpError).messageFa)

        // English transport reasons from the server never reach the UI.
        val english = SyncClient(RawHttp { _, _, _ ->
            RawResponse(401, """{"ok":false,"message":"unauthorized"}""")
        })
        val e2 = english.callAction(endpoint, "tok", "getState", emptyMap())
        val msg2 = (e2 as ActionOutcome.HttpError).messageFa
        assertTrue(msg2.any { it in '\u0600'..'\u06FF' })
        assertTrue(!msg2.contains("unauthorized"))
    }

    @Test fun alternateEndpointRetryOnlyWhenNeverArrived() {
        var calls = 0
        val flaky = RawHttp { url, _, _ ->
            calls++
            if (calls == 1) throw NeverArrivedException(IOException("connect"))
            assertTrue(url.startsWith("https://alt.invalid"))
            RawResponse(200, """{"token":"token-123456"}""")
        }
        val client = SyncClient(flaky) { "https://alt.invalid/actions" }
        assertTrue(client.pair(endpoint, "ABCD-2345-EFGH", "phone") is PairOutcome.Paired)
        assertEquals(2, calls)

        // Timeout: may have arrived, never re-sent (one-time code).
        var timeoutCalls = 0
        val slow = RawHttp { _, _, _ ->
            timeoutCalls++
            throw java.net.SocketTimeoutException("read")
        }
        val client2 = SyncClient(slow) { "https://alt.invalid/actions" }
        assertTrue(client2.pair(endpoint, "ABCD-2345-EFGH", "phone") is PairOutcome.Failed)
        assertEquals(1, timeoutCalls)
    }

    @Test fun actionRetriesAlternateOnAnyTransportFailure() {
        // test65 field defect: primary route died mid-TLS-handshake
        // (not NeverArrived) and the alternate was never tried.
        for (failure in listOf<IOException>(
            javax.net.ssl.SSLHandshakeException("remote closed"),
            java.net.SocketTimeoutException("read"),
            IOException("connection reset"),
        )) {
            var calls = 0
            val flaky = RawHttp { url, _, _ ->
                calls++
                if (calls == 1) throw failure
                assertTrue(url.startsWith("https://alt.invalid"))
                RawResponse(200, """{"ok":true}""")
            }
            val client = SyncClient(flaky) { "https://alt.invalid/actions" }
            val r = client.callAction(
                endpoint, "tok", "addEntry",
                mapOf("clientMutationId" to "id-1"),
            )
            assertTrue(r is ActionOutcome.Answered)
            assertEquals(2, calls)
        }
        // Both routes down: honest network error, exactly two tries.
        var calls = 0
        val down = SyncClient(RawHttp { _, _, _ ->
            calls++; throw IOException("reset")
        }) { "https://alt.invalid/actions" }
        assertTrue(
            down.callAction(endpoint, "tok", "getState", emptyMap())
                is ActionOutcome.NetworkError,
        )
        assertEquals(2, calls)
        // No alternate configured: single try.
        var single = 0
        val noAlt = SyncClient(RawHttp { _, _, _ ->
            single++; throw IOException("reset")
        })
        assertTrue(
            noAlt.callAction(endpoint, "tok", "getState", emptyMap())
                is ActionOutcome.NetworkError,
        )
        assertEquals(1, single)
    }

    @Test fun unreadableWriteAnswerParksNotAccepts() = kotlinx.coroutines.runBlocking {
        val client = SyncClient(RawHttp { _, _, _ -> RawResponse(200, """{"weird":1}""") })
        val transport = SyncQueueTransport(client, { endpoint }, { "tok" })
        val outcome = transport.send(
            QueuedMutation("id-1", "addEntry", mapOf("clientMutationId" to "id-1")),
        )
        assertTrue(outcome is TransportOutcome.Unreadable)
    }
}

class SyncProtocolPairingAndPagingTest {
    private val endpoint = "https://sync.invalid/actions"

    @Test fun pairCodeNormalizedLikeServer() {
        var sentBody = ""
        val client = SyncClient(RawHttp { _, _, body ->
            sentBody = body
            // Exact family-server answer shape: no deviceId field.
            RawResponse(200, """{"ok":true,"token":"token-123456","message":"ok"}""")
        })
        val r = client.pair(endpoint, " abcd-2345 efgh ", "phone")
        assertTrue(r is PairOutcome.Paired)
        assertTrue(sentBody.contains("\"code\":\"ABCD2345EFGH\""))
        assertNull((r as PairOutcome.Paired).deviceId)
    }

    @Test fun shortPairCodeRejectedWithoutNetwork() {
        var calls = 0
        val client = SyncClient(RawHttp { _, _, _ ->
            calls++; RawResponse(200, "{}")
        })
        assertTrue(client.pair(endpoint, "123456", "phone") is PairOutcome.Failed)
        assertEquals(0, calls)
    }

    @Test fun pairUsesAlternateTypedForThisAttempt() {
        val urls = mutableListOf<String>()
        val client = SyncClient(
            RawHttp { url, _, _ ->
                urls += url
                if (urls.size == 1) throw NeverArrivedException(IOException("connect"))
                RawResponse(200, """{"ok":true,"token":"token-123456"}""")
            },
        ) { "https://stale.invalid/actions" }
        val r = client.pair(
            endpoint, "ABCD2345EFGH", "phone",
            alternateEndpointOverride = "https://alt.invalid/actions",
        )
        assertTrue(r is PairOutcome.Paired)
        assertEquals(
            listOf("https://sync.invalid/pair", "https://alt.invalid/pair"),
            urls,
        )
    }

    @Test fun blankAlternateOverrideNeverUsesStaleAlternate() {
        var calls = 0
        val client = SyncClient(
            RawHttp { _, _, _ ->
                calls++; throw NeverArrivedException(IOException("connect"))
            },
        ) { "https://stale.invalid/actions" }
        val r = client.pair(
            endpoint, "ABCD2345EFGH", "phone",
            alternateEndpointOverride = "",
        )
        assertTrue(r is PairOutcome.Failed)
        // The one-time code went only to the primary route, never to a
        // previous server's alternate.
        assertEquals(1, calls)
    }

    @Test fun getStatePageWithoutOkFieldIsAccepted() {
        // Live family-server shape: bare state, no ok field at all.
        assertTrue(GetStatePager.isStatePage(mapOf(
            "entries" to emptyList<Any?>(), "hasMoreEntries" to false,
            "settings" to emptyMap<String, Any?>(),
        )))
        assertTrue(GetStatePager.isStatePage(mapOf(
            "ok" to true, "entries" to emptyList<Any?>(),
        )))
        assertTrue(!GetStatePager.isStatePage(mapOf(
            "ok" to false, "entries" to emptyList<Any?>(),
        )))
        assertTrue(!GetStatePager.isStatePage(mapOf("ok" to true)))
    }

    @Test fun getStatePagerFollowsCursorUntilLastPage() {
        fun page(hasMore: Boolean, vararg ids: Int): Map<String, Any?> = mapOf(
            "hasMoreEntries" to hasMore,
            "entries" to ids.map {
                mapOf<String, Any?>(
                    "id" to JsonNumber(it.toString()),
                    "occurredAt" to "2026-01-0${it}T00:00:00Z",
                )
            },
        )
        val next = GetStatePager.nextPageArgs(page(true, 9, 8, 7))
        assertEquals("2026-01-07T00:00:00Z", next?.str("cursorOccurredAt"))
        assertEquals("7", (next?.get("cursorId") as JsonNumber).raw)
        assertNull(GetStatePager.nextPageArgs(page(false, 3, 2, 1)))
        assertNull(GetStatePager.nextPageArgs(page(true)))
        assertNull(
            GetStatePager.nextPageArgs(
                mapOf("hasMoreEntries" to true, "entries" to emptyList<Any?>()),
            ),
        )
    }
}
