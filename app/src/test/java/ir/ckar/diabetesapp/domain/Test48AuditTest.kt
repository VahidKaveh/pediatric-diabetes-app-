package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.data.migration.mergeQueueJson
import ir.ckar.diabetesapp.data.migration.normalizeLegacyDump
import ir.ckar.diabetesapp.data.migration.stripDoctorFlags
import ir.ckar.diabetesapp.integration.PinHash
import ir.ckar.diabetesapp.integration.settingsFromMap
import ir.ckar.diabetesapp.integration.settingsToMap
import ir.ckar.diabetesapp.sync.EnqueueResult
import ir.ckar.diabetesapp.sync.InMemoryQueueStore
import ir.ckar.diabetesapp.sync.JsonNumber
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.TransportOutcome
import ir.ckar.diabetesapp.ui.sanitizeNumberInput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/* test48: scenario tests for audit reports 4/6/7/8/9/10.
   Synthetic data only. */
class Test48AuditTest {
    private fun at(w: String) = tehranWallToMs(w)!!

    private fun meal(
        id: String, w: String, key: MealKey = MealKey.LUNCH,
        glucose: Double = 200.0, units: Double = 8.0,
        status: String = "injected",
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        meal = key, status = status, occurredAtMs = at(w),
        glucose = glucose, foodUnits = 4.0,
        actualUnits = units, finalUnits = units,
        items = listOf(EntryItem("غذا", "", "rice", 1.0)),
    )

    private fun glucose(
        id: String, w: String, value: Double, label: String = "",
        sick: Boolean = false, ketone: String? = null,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = at(w), glucose = value,
        label = label, sickDay = sick, ketoneResult = ketone,
    )

    /* --- report-6 alarms --- */

    @Test fun earlyBedtimeReadingKeepsTwoHourCheck() {
        val entries = listOf(
            meal("d", "2027-01-10T21:30", MealKey.DINNER),
            glucose("bed", "2027-01-10T22:30", 150.0, "قبل خواب"),
        )
        val alarms = upcomingAlarms(
            at("2027-01-10T22:31"), AlarmSettings(), "11:00", 120,
            entries,
        )
        assertTrue(alarms.any {
            it.id.startsWith("twoHour:") &&
                it.atMs == at("2027-01-10T23:30")
        })
    }

    @Test fun newFoodDoesNotDeleteEarlierCheck() {
        val entries = listOf(
            meal("l", "2027-01-10T12:00"),
            /* Snack saved with only the carried lunch reading:
               no fresh fingerstick, lunch check must stay. */
            meal("s", "2027-01-10T14:05", MealKey.SNACK).copy(
                glucoseContextOnly = true, glucoseAgeMinutes = 125.0,
            ),
        )
        val checks = checkAlarms(
            at("2027-01-10T14:06"), AlarmSettings(), 120, entries,
        )
        assertTrue(checks.any {
            it.kind == CheckAlarmKind.TWO_HOUR &&
                it.dueAtMs == at("2027-01-10T14:00")
        })
    }

    @Test fun basalNeverMergesWithCheck() {
        val merged = mergeNearbyAlarms(listOf(
            TimedAlarm("check", "چک", at("2027-01-10T10:40"),
                kind = "twoHour"),
            TimedAlarm("basal", "پایه", at("2027-01-10T11:00"),
                kind = "basal"),
        ))
        assertEquals(2, merged.size)
        assertTrue(merged.any { it.kind == "basal" })
    }

    @Test fun sickGlucoseAloneDoesNotCloseKetoneCheck() {
        val entries = listOf(
            glucose("s1", "2027-01-10T10:00", 320.0,
                sick = true, ketone = "small"),
            glucose("s2", "2027-01-10T12:05", 300.0),
        )
        val checks = checkAlarms(
            at("2027-01-10T12:06"), AlarmSettings(), 120, entries,
        )
        val sick = checks.filter {
            it.kind == CheckAlarmKind.SICK_RECHECK
        }
        assertTrue(sick.isNotEmpty())
        assertTrue(sick.any { it.titleFa.contains("کتون") })
    }

    @Test fun twoIndependentSameValueReadingsBothShow() {
        val entries = listOf(
            glucose("g1", "2027-01-10T09:00", 140.0),
            glucose("g2", "2027-01-10T09:15", 140.0),
        )
        assertEquals(2, todaySummary(entries, at("2027-01-10T12:00"))
            .glucoseLinesFa.size)
    }

    /* --- report-4 sync / family --- */

    @Test fun queueBoundToOtherConnectionNeverSends() = runBlocking {
        val q = MutationQueue(InMemoryQueueStore(),
            idGen = { "id-1" }, clockMs = { 1000L })
        q.enqueue("addEntry", mapOf("kind" to "glucose"),
            connectionId = "conn-A")
        var sent = 0
        val report = q.flush(
            { sent++; TransportOutcome.Accepted(emptyMap()) },
            connectionId = "conn-B",
        )
        assertEquals(0, sent)
        assertEquals(0, report.sent)
        assertEquals(1, q.pending().size)
        val ok = q.flush(
            { sent++; TransportOutcome.Accepted(emptyMap()) },
            connectionId = "conn-A",
        )
        assertEquals(1, ok.sent)
    }

    @Test fun numericPinNeverEntersQueue() {
        val q = MutationQueue(InMemoryQueueStore(),
            idGen = { "id-1" }, clockMs = { 1000L })
        val r = q.enqueue("updateSettings",
            mapOf("pin" to JsonNumber("123456")))
        assertTrue(r is EnqueueResult.RejectedPin)
        assertTrue(q.all().isEmpty())
        val nested = q.enqueue("updateSettings",
            mapOf("a" to mapOf("managerPin" to 123456)))
        assertTrue(nested is EnqueueResult.RejectedPin)
    }

    @Test fun invalidMessageTargetNeverBroadcasts() {
        val base = mapOf<String, Any?>(
            "id" to "m1", "bodyFa" to "سلام",
            "createdAtMs" to JsonNumber("1700000000000"),
        )
        assertNull(familyMessageFromMap(base + ("targetRole" to "Mother")))
        assertNull(familyMessageFromMap(base))
        val ok = familyMessageFromMap(base + ("targetRole" to "mother"))
        assertEquals(FamilyDeviceRole.MOTHER, ok!!.targetRole)
        assertEquals(1700000000000L, ok.createdAtMs)
    }

    @Test fun deviceReceiptDoesNotCloseOtherPhone() {
        val msg = FamilyMessage(
            id = "m1", targetRole = FamilyDeviceRole.MOTHER,
            bodyFa = "سلام", createdAtMs = 1000L,
        ).markRead(FamilyDeviceRole.MOTHER, 2000L, "phone-1")
        assertTrue(msg.isReadBy(FamilyDeviceRole.MOTHER, "phone-1"))
        assertFalse(msg.isReadBy(FamilyDeviceRole.MOTHER, "phone-2"))
    }

    /* --- report-7 report --- */

    @Test fun correctionAttributedExactlyOnce() {
        val corr = meal("c", "2027-01-10T12:30", MealKey.LUNCH,
            units = 2.0).copy(
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
            foodUnits = 0.0, items = emptyList(),
        )
        val rows = doctorTableRows(
            listOf(
                meal("b", "2027-01-10T09:00", MealKey.BREAKFAST),
                meal("l", "2027-01-10T12:00"),
                corr,
            ),
            at("2027-01-10T00:00"), at("2027-01-11T00:00"),
        )
        val row = rows.single()
        assertEquals(2.0, row.insulinNoonAfter!!, 0.0)
        assertEquals(8.0, row.rapidMorning!!, 0.0)
    }

    @Test fun hypoReadingsWithRealTimesInTable() {
        val hypo = LogEntry(
            id = "h", clientMutationId = "h", kind = EntryKind.HYPO,
            status = "done", occurredAtMs = at("2027-01-10T03:00"),
            readings = listOf(
                HypoReading(64.0, at("2027-01-10T03:00")),
                HypoReading(89.0, at("2027-01-10T03:15")),
            ),
        )
        val row = doctorTableRows(
            listOf(hypo), at("2027-01-10T00:00"),
            at("2027-01-11T00:00"),
        ).single()
        assertEquals(listOf(64.0, 89.0), row.night3Readings)
    }

    @Test fun doctorTargetBandIs80To150() {
        val entries = listOf(
            glucose("g1", "2027-01-10T09:00", 75.0),
            glucose("g2", "2027-01-10T12:00", 165.0),
        )
        val stats = rangeStats(
            entries, at("2027-01-10T00:00"), at("2027-01-11T00:00"),
        )
        assertEquals(0, stats.doctorTargetPct)
        assertEquals(100, stats.inRangePct)
    }

    @Test fun persianDecimalThousandsGrammar() {
        assertNull(parseDecimalInput("۱٬۵"))
        assertEquals(1500.0, parseDecimalInput("۱٬۵۰۰")!!, 0.0)
        assertEquals(1.5, parseDecimalInput("۱٫۵")!!, 0.0)
    }

    /* --- report-8 data / security --- */

    @Test fun nestedDoctorFlagsStrippedFromBackup() {
        val stripped = stripDoctorFlags(mapOf(
            "exactThresholdDoctorConfirmed" to true,
            "dose" to mapOf(
                "exactThresholdDoctorConfirmed" to true,
                "ketoneDoctorConfirmed" to true,
                "snackRule" to mapOf("doctorConfirmed" to true),
                "fatProtein" to mapOf(
                    "doctorConfirmed" to true,
                    "doseAdjustmentEnabled" to true,
                ),
            ),
        ))
        val dose = stripped["dose"] as Map<*, *>
        assertEquals(false, dose["exactThresholdDoctorConfirmed"])
        assertEquals(false, dose["ketoneDoctorConfirmed"])
        assertEquals(false,
            (dose["snackRule"] as Map<*, *>)["doctorConfirmed"])
        assertEquals(false,
            (dose["fatProtein"] as Map<*, *>)["doseAdjustmentEnabled"])
    }

    @Test fun correctionCoefficientNullSurvivesRoundTrip() {
        val s = settingsFromMap(mapOf(
            "useFixedCoefficient" to false,
            "fixedCoefficient" to 1.5,
            "coefficients" to mapOf(
                "breakfast" to 2.0, "lunch" to 2.0,
                "dinner" to 2.0, "snack" to 2.0,
            ),
            "correctionCoefficient" to null,
        ))
        assertNull(s.dose.correctionCoefficient)
        val out = settingsToMap(s, null)
        assertTrue(out.containsKey("correctionCoefficient"))
        assertNull(out["correctionCoefficient"])
        assertNull(settingsFromMap(out).dose.correctionCoefficient)
    }

    @Test fun rootSettingsWinOverStaleNestedDose() {
        val s = settingsFromMap(mapOf(
            "basalTime" to "11:00",
            "threshold" to 150.0,
            "dose" to mapOf(
                "basalTime" to "10:00", "threshold" to 90.0,
            ),
        ))
        assertEquals("11:00", s.dose.basalTime)
        assertEquals(150.0, s.dose.threshold, 0.0)
    }

    @Test fun legacyTokenOnlyWithSameOriginEndpoint() {
        val mismatched = normalizeLegacyDump(mapOf(
            "diabetes-app-api-endpoint" to "https://a.example",
            "word-api-endpoint" to "https://b.example",
            "word-api-token" to "secret-token",
        ))
        assertFalse(mismatched.containsKey("diabetes-app-api-token"))
        val paired = normalizeLegacyDump(mapOf(
            "word-api-endpoint" to "https://b.example",
            "word-api-token" to "secret-token",
        ))
        assertEquals("https://b.example",
            paired["diabetes-app-api-endpoint"])
        assertEquals("secret-token", paired["diabetes-app-api-token"])
    }

    @Test fun corruptQueueDoesNotStrandHealthyQueue() {
        val healthy = """[{"action":"addEntry","args":{"clientMutationId":"x"}}]"""
        assertEquals(healthy.replace(" ", ""),
            mergeQueueJson("{broken", healthy)!!.replace(" ", ""))
        assertTrue(mergeQueueJson(healthy, "{broken")!!
            .contains("addEntry"))
    }

    @Test fun corruptPinHashFailsClosed() {
        assertFalse(PinHash.verify("1234", "pbkdf2:999999999:AA==:AA=="))
        assertFalse(PinHash.verify("1234", "pbkdf2:60000:!!:!!"))
        assertFalse(PinHash.verify("1234", "garbage"))
        val h = PinHash.hash("1234")
        assertTrue(PinHash.verify("1234", h))
        assertFalse(PinHash.verify("9999", h))
    }

    /* --- report-9/10 ui / manager --- */

    @Test fun integerFieldNeverTurns70Point0Into700() {
        assertEquals("70", sanitizeNumberInput("70.0", false))
        assertNull(sanitizeNumberInput("70.5", false))
        assertNull(sanitizeNumberInput("70mg", false))
        assertEquals("70", sanitizeNumberInput("۷۰", false))
        assertEquals("1.5", sanitizeNumberInput("۱٫۵", true))
    }

    @Test fun educationProfileKeyLossless() {
        assertNotEquals(
            educationProfileKey(FamilyDeviceRole.MOTHER, "phone.01"),
            educationProfileKey(FamilyDeviceRole.MOTHER, "phone01"),
        )
    }

    @Test fun motherBasalDownSameDayFastingWording() {
        val proposal = TitrationProposal(
            kind = TitrationKind.BASAL_DOWN,
            key = "basal-down:low:2027-01-10",
            fromValue = 22.0, toValue = 21.0, reasonFa = "x",
        )
        val copy = simplifyMotherTitrationFa(proposal, null)
        /* C54-08: fasting cause, exact values, in effect today. */
        assertEquals(
            "قند ناشتای امروز پایین بوده؛ پایه امروز ۲۱ واحد " +
                "است به‌جای ۲۲ واحد.",
            copy!!.first,
        )
        assertFalse(copy.second.contains("خودکار عوض نمی"))
    }
}
