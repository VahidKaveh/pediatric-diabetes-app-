package ir.example.diabetesapp.data

import ir.example.diabetesapp.data.migration.buildBackupJson
import ir.example.diabetesapp.data.migration.entryFingerprint
import ir.example.diabetesapp.data.migration.planRestore
import ir.example.diabetesapp.sync.Json
import ir.example.diabetesapp.sync.asObject
import ir.example.diabetesapp.sync.obj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRestoreTest {
    private fun backup(entries: String, settings: String = "null") = """
        {"app":"diabetes-app","version":3,"exportedAt":"2026-01-01T00:00:00Z",
         "settings":$settings,"entries":$entries,
         "customFoods":[],"unknownFoods":[],"favorites":[],
         "usualMeals":[],"educationRead":[]}
    """.trimIndent()

    private fun restore(
        json: String,
        existingIds: Set<String> = emptySet(),
        validate: (Map<String, Any?>) -> String? = { null },
    ) = planRestore(
        json, existingIds, emptySet(), emptySet(), emptySet(),
        emptySet(), emptySet(), emptySet(), validate,
    )

    @Test fun wrongAppRejected() {
        val p = restore("""{"app":"other","entries":[]}""")
        assertNotNull(p.errorFa)
        assertTrue(p.entriesToImport.isEmpty())
    }

    @Test fun dedupeByMutationIdAndFingerprint() {
        val json = backup(
            """
            [{"kind":"note","status":"done","occurredAt":"2026-01-01T00:00:00Z",
              "payload":{"text":"a"},"clientMutationId":"dup"},
             {"kind":"note","status":"done","occurredAt":"2026-01-01T01:00:00Z",
              "payload":{"text":"b"},"clientMutationId":"new"},
             {"kind":"note","status":"done","occurredAt":"2026-01-01T02:00:00Z",
              "payload":{"text":"c"},"clientMutationId":null},
             {"kind":"note","status":"done","occurredAt":"2026-01-01T02:00:00Z",
              "payload":{"text":"c"},"clientMutationId":null}]
            """.trimIndent(),
        )
        val p = restore(json, existingIds = setOf("dup"))
        assertEquals(2, p.entriesToImport.size)
        assertEquals(2, p.skippedDuplicate)
    }

    @Test fun invalidStatusSkippedUnverifiedFlagged() {
        val json = backup(
            """
            [{"kind":"meal","status":"bogus","occurredAt":"2026-01-01T00:00:00Z",
              "payload":{},"clientMutationId":"x1"},
             {"kind":"meal","status":"injected","occurredAt":"2026-01-01T01:00:00Z",
              "payload":{"glucose":120,"finalUnits":2,"items":[]},
              "clientMutationId":"x2"}]
            """.trimIndent(),
        )
        val p = restore(json) { "دستور نمی‌خواند" }
        assertEquals(1, p.skippedInvalid)
        assertEquals(1, p.entriesToImport.size)
        assertEquals(1, p.unverifiedCount)
        assertEquals(
            true,
            p.entriesToImport[0].obj("payload")?.get("unverifiedImport"),
        )
    }

    @Test fun doctorFlagsStrippedFromSettingsCandidate() {
        val json = backup(
            "[]",
            settings = """{"exactThresholdDoctorConfirmed":true,
                "ketoneDoctorConfirmed":true,
                "learning":{"doctorConfirmed":true,"applyToDose":true},
                "fatProtein":{"doctorConfirmed":true,"doseAdjustmentEnabled":true},
                "snackRule":{"doctorConfirmed":true}}""",
        )
        val s = restore(json).settingsCandidate!!
        assertEquals(false, s["exactThresholdDoctorConfirmed"])
        assertEquals("down", s["exactThresholdBehavior"])
        assertEquals(false, s.obj("learning")?.get("applyToDose"))
        assertEquals(false, s.obj("fatProtein")?.get("doseAdjustmentEnabled"))
    }

    @Test fun exportShapeRoundTripsAndCarriesNoSecrets() {
        val json = buildBackupJson(
            exportedAtIso = "2026-01-01T00:00:00Z",
            settings = mapOf("settingsUpdatedAt" to "t1"),
            entries = listOf(
                mapOf(
                    "kind" to "note", "status" to "done",
                    "occurredAt" to "2026-01-01T00:00:00Z",
                    "payload" to mapOf("text" to "a"),
                    "clientMutationId" to "e1", "deletedAt" to null,
                ),
                mapOf(
                    "kind" to "note", "status" to "done",
                    "occurredAt" to "2026-01-01T00:00:00Z",
                    "payload" to emptyMap<String, Any?>(),
                    "clientMutationId" to "gone", "deletedAt" to "2026-01-02T00:00:00Z",
                ),
            ),
            customFoods = emptyList(), unknownFoods = emptyList(),
            favorites = emptyList(), usualMeals = emptyList(),
            educationRead = emptyList(),
        )
        val root = Json.parse(json).asObject()!!
        assertEquals("diabetes-app", root["app"])
        assertNull(root["token"])
        assertNull(root["endpoint"])
        val p = restore(json)
        assertEquals(1, p.entriesToImport.size)
        // Re-importing the same file into a log that has it: no dup.
        val p2 = restore(json, existingIds = setOf("e1"))
        assertEquals(0, p2.entriesToImport.size)
        assertEquals(1, p2.skippedDuplicate)
        assertTrue(entryFingerprint(p.entriesToImport[0]).contains("note"))
    }
}
