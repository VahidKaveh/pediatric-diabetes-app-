package ir.example.diabetesapp.sync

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
        assertNotNull(EndpointRules.errorFa("https://example.com/actions"))
        assertNotNull(EndpointRules.errorFa("not a url"))
        assertEquals("https://sync.invalid/pair", EndpointRules.pairUrl(endpoint))
        assertEquals("https://sync.invalid/revoke", EndpointRules.revokeUrl(endpoint))
        assertEquals(
            "https://sync.invalid/base/pair",
            EndpointRules.pairUrl("https://sync.invalid/base/actions/"),
        )
    }

    @Test fun pairSuccessAndFailure() {
        val ok = SyncClient(RawHttp { _, _, _ ->
            RawResponse(200, """{"token":"token-123456","deviceId":"dev-1"}""")
        })
        val paired = ok.pair(endpoint, "123456", "phone") as PairOutcome.Paired
        assertEquals("dev-1", paired.deviceId)

        val bad = SyncClient(RawHttp { _, _, _ -> RawResponse(401, "{}") })
        assertTrue(bad.pair(endpoint, "123456", "phone") is PairOutcome.Failed)

        val noToken = SyncClient(RawHttp { _, _, _ -> RawResponse(200, "{}") })
        assertTrue(noToken.pair(endpoint, "123456", "phone") is PairOutcome.Failed)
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
        assertTrue(client.pair(endpoint, "123456", "phone") is PairOutcome.Paired)
        assertEquals(2, calls)

        // Timeout: may have arrived, never re-sent (one-time code).
        var timeoutCalls = 0
        val slow = RawHttp { _, _, _ ->
            timeoutCalls++
            throw java.net.SocketTimeoutException("read")
        }
        val client2 = SyncClient(slow) { "https://alt.invalid/actions" }
        assertTrue(client2.pair(endpoint, "123456", "phone") is PairOutcome.Failed)
        assertEquals(1, timeoutCalls)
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
