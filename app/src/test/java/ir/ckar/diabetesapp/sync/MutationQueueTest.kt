package ir.ckar.diabetesapp.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MutationQueueTest {
    private var ids = 0
    private fun queue(store: QueueStore = InMemoryQueueStore()) =
        MutationQueue(store, idGen = { "id-${++ids}" }, clockMs = { 1000L })

    private fun entryArgs(units: Int) = mapOf<String, Any?>(
        "kind" to "glucose",
        "payload" to mapOf("glucose" to JsonNumber("120"), "units" to JsonNumber(units.toString())),
    )

    @Test fun enqueueStampsStableIdAndDedupes() {
        val q = queue()
        val first = q.enqueue("addEntry", entryArgs(1)) as EnqueueResult.Queued
        assertEquals("id-1", first.mutation.clientMutationId)
        assertEquals("id-1", first.mutation.args["clientMutationId"])
        // Same id + same body: no duplicate.
        val again = q.enqueue("addEntry", first.mutation.args)
        assertTrue(again is EnqueueResult.AlreadyQueued)
        assertEquals(1, q.all().size)
        // Same id + different body: mismatch, original kept.
        val clash = q.enqueue(
            "addEntry",
            entryArgs(2) + ("clientMutationId" to "id-1"),
        )
        assertTrue(clash is EnqueueResult.IdMismatch)
        assertEquals(1, q.all().size)
    }

    @Test fun pinWritesAreNeverQueued() {
        val q = queue()
        val r = q.enqueue(
            "updateSettings",
            mapOf("settings" to emptyMap<String, Any?>(), "pin" to "123456"),
        )
        assertTrue(r is EnqueueResult.RejectedPin)
        assertTrue(q.all().isEmpty())
    }

    @Test fun flushAcceptParkStopSemantics() = runBlocking {
        val q = queue()
        q.enqueue("addEntry", entryArgs(1)) // accepted
        q.enqueue("addEntry", entryArgs(2)) // refused -> parked, continue
        q.enqueue("addEntry", entryArgs(3)) // network -> stop
        q.enqueue("addEntry", entryArgs(4)) // never attempted
        val outcomes = ArrayDeque(
            listOf(
                TransportOutcome.Accepted(mapOf("ok" to true)),
                TransportOutcome.Refused("دلیل سرور"),
                TransportOutcome.NetworkError("قطع"),
            ),
        )
        val report = q.flush(MutationTransport { outcomes.removeFirst() })
        assertEquals(1, report.sent)
        assertEquals(1, report.parked)
        assertTrue(report.stoppedEarly)
        assertEquals(2, report.remainingPending)
        assertEquals(1, q.failed().size)
        assertEquals("دلیل سرور", q.failed()[0].failedReasonFa)
    }

    @Test fun httpClassificationMatchesProtocol() {
        assertEquals(FlushDisposition.PARK_AND_CONTINUE, classifyHttpStatus(400))
        assertEquals(FlushDisposition.PARK_AND_CONTINUE, classifyHttpStatus(422))
        for (s in listOf(401, 403, 408, 429, 500, 503)) {
            assertEquals(s.toString(), FlushDisposition.STOP_FLUSH, classifyHttpStatus(s))
        }
    }

    @Test fun failedRetryKeepsSameIdRekeyIsExplicit() = runBlocking {
        val q = queue()
        val m = (q.enqueue("addEntry", entryArgs(1)) as EnqueueResult.Queued).mutation
        q.flush(MutationTransport { TransportOutcome.Refused("نه") })
        assertEquals(1, q.failed().size)
        // Normal flush skips failed inbox.
        var calls = 0
        q.flush(MutationTransport { calls++; TransportOutcome.Accepted(mapOf("ok" to true)) })
        assertEquals(0, calls)
        // Manager retry: same clientMutationId goes out again.
        var sentId: String? = null
        q.flush(
            MutationTransport {
                sentId = it.clientMutationId
                TransportOutcome.Accepted(mapOf("ok" to true))
            },
            includeFailed = true,
        )
        assertEquals(m.clientMutationId, sentId)
        assertTrue(q.all().isEmpty())
    }

    @Test fun enqueueDuringFlushIsNotLost() = runBlocking {
        val q = queue()
        q.enqueue("addEntry", entryArgs(1))
        val report = q.flush(
            MutationTransport {
                q.enqueue("addEntry", entryArgs(9)) // concurrent write
                TransportOutcome.Accepted(mapOf("ok" to true))
            },
        )
        assertEquals(1, report.sent)
        assertEquals(1, q.pending().size)
    }

    @Test fun dependentMealParkedWhenCustomFoodFailed() = runBlocking {
        val q = queue()
        q.enqueue(
            "addCustomFood",
            mapOf("clientKey" to "food-12345678", "name" to "x"),
        )
        q.enqueue(
            "addEntry",
            mapOf(
                "kind" to "meal",
                "payload" to mapOf(
                    "items" to listOf(mapOf("foodId" to "custom:food-12345678")),
                ),
            ),
        )
        var calls = 0
        val report = q.flush(
            MutationTransport {
                calls++
                TransportOutcome.Refused("غذای برچسبی رد شد")
            },
        )
        assertEquals(1, calls) // meal never sent
        assertEquals(2, report.parked)
        assertEquals(2, q.failed().size)
    }

    @Test fun updateEntryIdRewrittenFromAcceptedAddEntry() = runBlocking {
        val q = queue()
        val add = q.enqueue("addEntry", entryArgs(1))
        val addId = (add as EnqueueResult.Queued).mutation.clientMutationId
        q.enqueue("updateEntry", mapOf(
            "id" to null, "entryClientMutationId" to addId,
            "status" to "injected", "payload" to mapOf("actualUnits" to 1.0),
        ))
        val sent = mutableListOf<QueuedMutation>()
        val report = q.flush(MutationTransport {
            sent += it
            TransportOutcome.Accepted(mapOf("ok" to true, "id" to 4242.0))
        })
        assertEquals(2, report.sent)
        assertEquals(4242.0, sent[1].args["id"])
    }

    @Test fun fingerprintIgnoresIdAndPinButBindsBody() {
        val a = mutationBodyFingerprint("addEntry", entryArgs(1) + ("clientMutationId" to "x"))
        val b = mutationBodyFingerprint("addEntry", entryArgs(1) + ("clientMutationId" to "y"))
        val c = mutationBodyFingerprint("addEntry", entryArgs(2))
        assertEquals(a, b)
        assertTrue(a != c)
    }

    @Test fun updateEntryNullIdHeldNeverSent() = runBlocking {
        val q = queue()
        q.enqueue("updateEntry", mapOf(
            "id" to null, "entryClientMutationId" to "earlier-add",
            "status" to "injected", "payload" to mapOf("actualUnits" to 1.0),
        ))
        var calls = 0
        val report = q.flush(MutationTransport {
            calls++
            TransportOutcome.Accepted(mapOf("ok" to true))
        })
        assertEquals(0, calls)
        assertEquals(0, report.sent)
        assertEquals(1, report.remainingPending)
    }

    @Test fun deleteEntryIdRewrittenFromAcceptedAddEntry() = runBlocking {
        val q = queue()
        val add = q.enqueue("addEntry", entryArgs(1)) as EnqueueResult.Queued
        val addId = add.mutation.clientMutationId
        q.enqueue(
            "deleteEntry",
            mapOf("id" to null, "entryClientMutationId" to addId),
        )
        val sent = mutableListOf<QueuedMutation>()
        val report = q.flush(MutationTransport {
            sent += it
            TransportOutcome.Accepted(mapOf("ok" to true, "id" to 777.0))
        })
        assertEquals(2, report.sent)
        assertEquals("deleteEntry", sent[1].action)
        assertEquals(777.0, sent[1].args["id"])
    }

    @Test fun deleteEntryNullIdHeldNeverSentAndResolvedAfterPull() = runBlocking {
        val q = queue()
        q.enqueue(
            "deleteEntry",
            mapOf("id" to null, "entryClientMutationId" to "earlier-add"),
        )
        var calls = 0
        val first = q.flush(MutationTransport {
            calls++
            TransportOutcome.Accepted(mapOf("ok" to true))
        })
        assertEquals(0, calls)
        assertEquals(1, first.remainingPending)
        assertEquals(1, q.resolveUpdateIds(mapOf("earlier-add" to 888.0)))
        val second = q.flush(MutationTransport {
            calls++
            assertEquals(888.0, it.args["id"])
            TransportOutcome.Accepted(mapOf("ok" to true))
        })
        assertEquals(1, calls)
        assertEquals(1, second.sent)
    }

    @Test fun refusedDependentUpdateMarksParentEntryInParkedIds() = runBlocking {
        val q = queue()
        val add = q.enqueue("addEntry", entryArgs(1)) as EnqueueResult.Queued
        val addId = add.mutation.clientMutationId
        val upd = q.enqueue(
            "updateEntry",
            mapOf(
                "id" to null,
                "entryClientMutationId" to addId,
                "status" to "injected",
            ),
        ) as EnqueueResult.Queued
        val report = q.flush(MutationTransport {
            if (it.action == "addEntry") {
                TransportOutcome.Accepted(mapOf("ok" to true, "id" to 555.0))
            } else {
                TransportOutcome.Refused("تعارض نسخه")
            }
        })
        assertEquals(1, report.sent)
        assertEquals(1, report.parked)
        assertTrue(upd.mutation.clientMutationId in report.parkedIds)
        assertTrue(addId in report.parkedIds)
    }
}
