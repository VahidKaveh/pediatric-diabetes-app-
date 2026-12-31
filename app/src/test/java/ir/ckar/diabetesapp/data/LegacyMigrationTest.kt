package ir.ckar.diabetesapp.data

import ir.ckar.diabetesapp.data.migration.LegacyKeys
import ir.ckar.diabetesapp.data.migration.normalizeLegacyDump
import ir.ckar.diabetesapp.data.migration.planLegacyMigration
import ir.ckar.diabetesapp.sync.MutationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyMigrationTest {
    private var ids = 0
    private fun plan(dump: Map<String, String>) =
        planLegacyMigration(dump, idGen = { "gen-${++ids}" }, clockMs = { 5L })

    @Test fun queueIdsPreservedPinStrippedAndParked() {
        val dump = mapOf(
            LegacyKeys.QUEUE to """
            [
              {"action":"addEntry","args":{"kind":"glucose","clientMutationId":"keep-me"}},
              {"action":"addEntry","args":{"kind":"meal"}},
              {"action":"updateSettings","args":{"pin":"123456","clientMutationId":"pin-one"}},
              {"action":"addEntry","args":{"clientMutationId":"failed-one"},
               "failed":"دلیل","failedAt":"2026-01-01T00:00:00Z"}
            ]""".trimIndent(),
        )
        val p = plan(dump)
        assertEquals(4, p.queue.size)
        assertEquals("keep-me", p.queue[0].clientMutationId)
        /* test48: id-less item gets a stable content id (rerun-safe). */
        assertTrue(p.queue[1].clientMutationId.startsWith("legacy-"))
        assertEquals(p.queue[1].clientMutationId,
            p.queue[1].args["clientMutationId"])
        assertEquals(p.queue[1].clientMutationId,
            plan(dump).queue[1].clientMutationId)
        assertEquals(MutationState.FAILED, p.queue[2].state)
        assertTrue("pin" !in p.queue[2].args)
        assertEquals(MutationState.FAILED, p.queue[3].state)
        assertEquals("دلیل", p.queue[3].failedReasonFa)
    }

    @Test fun corruptQueueQuarantinedNotDropped() {
        val p = plan(mapOf(LegacyKeys.QUEUE to "{broken"))
        assertTrue(p.queue.isEmpty())
        assertEquals("{broken", p.quarantined[LegacyKeys.QUEUE])
        assertTrue(p.notesFa.isNotEmpty())
    }

    @Test fun legacyPrefixedKeysMergeQueueAndNeutralWins() {
        val dump = mapOf(
            LegacyKeys.QUEUE to
                """[{"action":"addEntry","args":{"clientMutationId":"a"}}]""",
            "word-diabetes-queue" to
                """[{"action":"addEntry","args":{"clientMutationId":"a"}},
                    {"action":"addEntry","args":{"clientMutationId":"b"}}]""",
            LegacyKeys.API_ENDPOINT to "https://sync.invalid/actions",
            "word-api-endpoint" to "https://other.invalid/actions",
        )
        val normalized = normalizeLegacyDump(dump)
        val p = plan(dump)
        assertEquals(setOf("a", "b"), p.queue.map { it.clientMutationId }.toSet())
        assertEquals("https://sync.invalid/actions", normalized[LegacyKeys.API_ENDPOINT])
    }

    @Test fun loneLegacyTokenNotTrusted() {
        val p = plan(mapOf("word-api-token" to "sometoken123"))
        assertNull(p.legacyPlainToken)
        val p2 = plan(
            mapOf(
                "word-api-token" to "sometoken123",
                "word-api-endpoint" to "https://sync.invalid/actions",
            ),
        )
        assertEquals("sometoken123", p2.legacyPlainToken)
    }

    @Test fun localDbExtracted() {
        val dump = mapOf(
            LegacyKeys.LOCAL_DB to """
            {"settings":{"settingsUpdatedAt":"t1"},"pinHash":"pbkdf2${'$'}1${'$'}aa${'$'}bb",
             "entries":[{"id":1,"kind":"note","status":"done",
                         "occurredAt":"2026-01-01T00:00:00Z","payload":{},
                         "clientMutationId":"e1"}],
             "favorites":["f1"],"customFoods":[],"unknownFoods":[],
             "usualMeals":[],"educationRead":["c1"]}""".trimIndent(),
        )
        val p = plan(dump)
        assertEquals(1, p.localEntries.size)
        assertEquals("t1", p.localSettings?.get("settingsUpdatedAt"))
        assertTrue(p.pinHash!!.startsWith("pbkdf2"))
        assertEquals(listOf("f1"), p.favorites)
    }
}
