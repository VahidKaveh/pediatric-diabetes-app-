package ir.example.diabetesapp.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCasTest {
    @Test fun casRequiresExpectedAndExactMatch() {
        assertEquals(CasCheck.Ok, checkSettingsCas("t1", true, "t1"))
        assertEquals(CasCheck.Ok, checkSettingsCas(null, true, null))
        assertTrue(checkSettingsCas("t1", true, "t2") is CasCheck.Conflict)
        assertEquals(CasCheck.MissingExpected, checkSettingsCas(null, false, "t1"))
        assertNull(casMessageFa(CasCheck.Ok))
    }

    @Test fun settingsArgsCarryPinSoQueueRefusesThem() {
        val args = updateSettingsArgs(
            settings = mapOf("x" to JsonNumber("1")),
            pin = "123456", reason = "دلیل", doctorConfirmed = true,
            expectedSettingsUpdatedAt = "t1",
        )
        assertTrue(argsContainPin(args))
        val q = MutationQueue(InMemoryQueueStore())
        assertTrue(q.enqueue("updateSettings", args) is EnqueueResult.RejectedPin)
    }

    @Test fun firstConnectionDecisions() {
        fun snap(updatedAt: String?, coeff: String) = SettingsSnapshot.of(
            mapOf(
                "settingsUpdatedAt" to updatedAt,
                "fixedCoefficient" to JsonNumber(coeff),
                "learning" to mapOf("dismissed" to listOf("a")),
            ),
        )
        assertEquals(
            FirstConnectionSettings.SAME,
            firstConnectionSettings(snap(null, "0"), snap(null, "0")),
        )
        assertEquals(
            FirstConnectionSettings.LOCAL_ONLY,
            firstConnectionSettings(snap("t1", "1"), snap(null, "0")),
        )
        assertEquals(
            FirstConnectionSettings.SERVER_ONLY,
            firstConnectionSettings(snap(null, "0"), snap("t1", "1")),
        )
        assertEquals(
            FirstConnectionSettings.SAME,
            firstConnectionSettings(snap("t1", "1"), snap("t2", "1")),
        )
        assertEquals(
            FirstConnectionSettings.CONFLICT,
            firstConnectionSettings(snap("t1", "1"), snap("t2", "2")),
        )
    }

    @Test fun stampAfterSaveReadsBackFromGetState() {
        // Family-server updateSettings answer: bare ok, no stamp.
        val save = mapOf<String, Any?>("ok" to true, "id" to null)
        val state = mapOf<String, Any?>(
            "settings" to mapOf("settingsUpdatedAt" to "t2"),
        )
        assertEquals("t2", settingsStampAfterSave(save, state))
        // A server that does stamp the answer wins over the read-back.
        assertEquals(
            "t3",
            settingsStampAfterSave(
                mapOf("settingsUpdatedAt" to "t3"), state,
            ),
        )
        assertNull(settingsStampAfterSave(save, null))
    }

    @Test fun mergeSkipsServerKnownAndDeleted() {
        val local = listOf(
            mapOf<String, Any?>("clientMutationId" to "a"),
            mapOf<String, Any?>("clientMutationId" to "b"),
            mapOf<String, Any?>("clientMutationId" to "c", "deletedAt" to "t"),
            mapOf<String, Any?>("kind" to "note"),
        )
        val merged = entriesToMerge(local, setOf("a"))
        assertEquals(2, merged.size)
    }
}
