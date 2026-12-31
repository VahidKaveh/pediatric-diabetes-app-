package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.integration.StoredEntry
import ir.ckar.diabetesapp.integration.toLogEntry
import ir.ckar.diabetesapp.integration.normalizeGlucoseLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** test9: bedtime reading merges the duplicate post-meal wake-up.
 *  All fixtures synthetic; clock times mirror the reported defect
 *  (bedtime 23:40, stale two-hour alarm 00:28, next step 03:00). */
class Test9BedtimeMergeTest {
    private fun t(wall: String): Long = tehranWallToMs(wall)!!

    private fun meal(
        id: String, wall: String, key: MealKey = MealKey.DINNER,
        status: String = "injected", foodUnits: Double? = 5.0,
        glucose: Double? = 180.0,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = status, occurredAtMs = t(wall), meal = key,
        glucose = glucose, foodUnits = foodUnits,
        actualUnits = 6.0, finalUnits = 6.0,
    )

    private fun glucose(
        id: String, wall: String, value: Double, label: String = "",
        ketone: String? = null, sick: Boolean = false,
        symptoms: List<String> = emptyList(),
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(wall), glucose = value,
        label = label, ketoneResult = ketone, sickDay = sick,
        symptoms = symptoms,
    )

    private fun basal(wall: String) = LogEntry(
        id = "basal", clientMutationId = "basal", kind = EntryKind.BASAL,
        status = "done", occurredAtMs = t(wall), basalUnits = 10.0,
    )

    private fun upcoming(
        now: String, entries: List<LogEntry>,
        alarms: AlarmSettings = AlarmSettings(),
        nightCheckEnabled: Boolean = true,
    ) = upcomingAlarms(
        t(now), alarms, "11:00", 120, entries,
        nightCheckEnabled = nightCheckEnabled,
    )

    private fun step(
        now: String, entries: List<LogEntry>,
        alarms: List<TimedAlarm>, nightCheckEnabled: Boolean = true,
    ) = decideNextStep(
        NextStepInput(
            nowMs = t(now), entries = entries, basalTime = "11:00",
            bedtimeTime = "22:00", twoHourMinutes = 120,
            nightCheckEnabled = nightCheckEnabled, nextAlarms = alarms,
        ),
    )

    /* Reported defect, exact shape: dinner, two-hour reading,
       correction recorded as a dinner dose at 22:28, bedtime 319 at
       23:40. Next step must be 03:00, not 00:28. */
    @Test fun bedtime319MergesStale0028NextIs0300() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T20:17"),
            glucose("post", "2027-01-10T22:26", 279.0, "دو ساعت بعد غذا"),
            meal(
                "corr", "2027-01-10T22:28", foodUnits = 0.0,
                glucose = 279.0,
            ),
            glucose("bed", "2027-01-10T23:40", 319.0, "قبل خواب"),
        )
        val alarms = upcoming("2027-01-10T23:41", entries)
        assertTrue(
            "no 00:28 two-hour alarm: $alarms",
            alarms.none { it.id.startsWith("twoHour:") },
        )
        assertTrue(
            "high recheck merged into night check: $alarms",
            alarms.none { it.id.startsWith("highRecheck:") },
        )
        assertEquals("night", alarms.first().id)
        assertEquals(t("2027-01-11T03:00"), alarms.first().atMs)
        val decision = step("2027-01-10T23:41", entries, alarms)
        assertTrue(decision.due.isEmpty())
        assertEquals(t("2027-01-11T03:00"), decision.futureAtMs)
        assertTrue(decision.futureTomorrow)
    }

    /* Same, but the bedtime row arrived from the server with a
       machine context and no Persian label. */
    @Test fun serverContextBedtimeAlsoMerges() {
        val bed = StoredEntry(
            clientMutationId = "bed", kind = "glucose", status = "done",
            occurredAtIso = isoOf(t("2027-01-10T23:40")),
            occurredAtMs = t("2027-01-10T23:40"),
            payload = mapOf("glucose" to 319.0, "context" to "bedtime"),
        ).toLogEntry()
        assertEquals("قبل خواب", bed.label)
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T22:28"),
            bed,
        )
        val alarms = upcoming("2027-01-10T23:41", entries)
        assertEquals("night", alarms.first().id)
        assertEquals(t("2027-01-11T03:00"), alarms.first().atMs)
    }

    /* Stale bedtime prompt card clears when the reading arrives,
       with Persian label and with server context=bedtime alike. */
    @Test fun staleBedtimePromptClearsForBothLabels() {
        val prompt = "قند را اندازه بگیر و بعد بخواب"
        val fa = listOf(glucose("bed", "2027-01-10T23:40", 319.0, "قبل خواب"))
        assertTrue(staleBedtimePromptSatisfied(
            fa, t("2027-01-10T23:41"), 22 * 60, prompt))
        val server = listOf(StoredEntry(
            clientMutationId = "bed", kind = "glucose", status = "done",
            occurredAtIso = isoOf(t("2027-01-10T23:40")),
            occurredAtMs = t("2027-01-10T23:40"),
            payload = mapOf("glucose" to 319.0, "context" to "bedtime"),
        ).toLogEntry())
        assertTrue(staleBedtimePromptSatisfied(
            server, t("2027-01-10T23:41"), 22 * 60,
            "قبل خواب قند را بگیر و ثبت کن."))
        val alarms = upcoming("2027-01-10T23:41", server)
        assertTrue(alarms.none {
            it.id == "bedtime" && it.atMs < t("2027-01-11T03:00")
        })
        assertEquals(t("2027-01-11T03:00"), alarms.first().atMs)
        /* Safety advice is not cleared by this rule. */
        assertTrue(!staleBedtimePromptSatisfied(
            fa, t("2027-01-10T23:41"), 22 * 60,
            "قند قبل خواب پایین است؛ تست بگیر و بدون بالا آمدن قند نخوابد."))
    }

    @Test fun serverContextVariantsNormalize() {
        for (ctx in listOf("bedtime", "beforeSleep", "before_sleep",
            "before-sleep", "BedTime")) {
            assertEquals("قبل خواب", normalizeGlucoseLabel(null, ctx))
        }
        assertEquals("قبل خواب", normalizeGlucoseLabel("قبل از خواب", null))
        assertEquals("۳ بامداد", normalizeGlucoseLabel(null, "night_check"))
        assertEquals("دو ساعت بعد غذا",
            normalizeGlucoseLabel(null, "two_hours_after_dinner"))
        assertEquals("", normalizeGlucoseLabel(null, "unknownThing"))
    }

    @Test fun newerReadingSupersedesOldAdvice() {
        val entries = listOf(glucose("g", "2027-01-10T23:40", 319.0, "قبل خواب"))
        assertTrue(glucoseAdviceSuperseded(entries, t("2027-01-10T23:00")))
        assertTrue(!glucoseAdviceSuperseded(entries, t("2027-01-10T23:41")))
    }

    /* Late dinner, ordinary bedtime value. */
    @Test fun lateDinnerBedtimeMerges() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T22:28"),
            glucose("bed", "2027-01-10T23:40", 145.0, "قبل خواب"),
        )
        val alarms = upcoming("2027-01-10T23:41", entries)
        assertTrue(alarms.none { it.id.startsWith("twoHour:") })
        assertEquals(t("2027-01-11T03:00"), alarms.first().atMs)
    }

    /* Early bedtime (before the 22:00 slot): neither the bedtime
       slot nor the two-hour check wakes the family again. */
    @Test fun earlyBedtimeMergesSlotAndTwoHour() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T20:00"),
            glucose("bed", "2027-01-10T21:15", 140.0, "قبل خواب"),
        )
        val alarms = upcoming("2027-01-10T21:16", entries)
        assertTrue(
            "bedtime slot moved to tomorrow: $alarms",
            alarms.none {
                it.id == "bedtime" && it.atMs < t("2027-01-11T03:00")
            },
        )
        assertTrue(alarms.none { it.id.startsWith("twoHour:") })
        assertEquals(t("2027-01-11T03:00"), alarms.first().atMs)
        val decision = step("2027-01-10T21:16", entries, alarms)
        assertEquals(t("2027-01-11T03:00"), decision.futureAtMs)
        /* At the slot time the bedtime card must not reappear. */
        val atSlot = step(
            "2027-01-10T22:05", entries,
            upcoming("2027-01-10T22:05", entries),
        )
        assertTrue(DueKind.BEDTIME !in atSlot.due)
        assertTrue(DueKind.TWO_HOUR !in atSlot.due)
    }

    /* test48 (audit): a bedtime reading only 50 min after dinner
       must NOT delete the official two-hour check (due 23:20);
       merge needs >=70 min after the meal and due <=50 min after
       the bedtime reading. */
    @Test fun twoHourBeforeMidnightMerges() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T21:20"),
            glucose("bed", "2027-01-10T22:10", 150.0, "قبل خواب"),
        )
        val alarms = upcoming("2027-01-10T22:11", entries)
        assertTrue(alarms.any { it.id.startsWith("twoHour:") })
    }

    /* After the stale due time has passed, the due card must not
       resurrect the merged check either. */
    @Test fun mergedCheckNotDueAfterMidnight() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T22:28"),
            glucose("bed", "2027-01-10T23:40", 319.0, "قبل خواب"),
        )
        val now = "2027-01-11T00:35"
        val decision = step(now, entries, upcoming(now, entries))
        assertTrue("due=${decision.due}", decision.due.isEmpty())
        assertEquals(t("2027-01-11T03:00"), decision.futureAtMs)
        val due = dueAlarms(
            t(now), AlarmSettings(), "11:00", 120, entries,
        )
        assertTrue(
            "no two-hour due alarm: $due",
            due.none { it.id.startsWith("twoHour:") },
        )
    }

    /* Low bedtime: hypo retest is preserved and comes first. */
    @Test fun lowBedtimeKeepsHypoRetest() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T22:28"),
            glucose("bed", "2027-01-10T23:40", 62.0, "قبل خواب"),
        )
        val alarms = upcoming("2027-01-10T23:41", entries)
        assertTrue(alarms.none { it.id.startsWith("twoHour:") })
        assertTrue(
            "hypo retest kept: $alarms",
            alarms.any { it.id.startsWith("hypoRetest:") },
        )
        assertEquals(t("2027-01-10T23:55"), alarms.first().atMs)
    }

    /* High bedtime with a positive ketone: ketone recheck kept. */
    @Test fun highBedtimePositiveKetoneKeepsKetoneRecheck() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T22:28"),
            glucose(
                "bed", "2027-01-10T23:40", 319.0, "قبل خواب",
                ketone = "small",
            ),
        )
        val alarms = upcoming("2027-01-10T23:41", entries)
        assertTrue(alarms.none { it.id.startsWith("twoHour:") })
        assertTrue(
            "ketone recheck kept: $alarms",
            alarms.any { it.id.startsWith("ketoneRecheck:") },
        )
        assertEquals(t("2027-01-11T01:40"), alarms.first().atMs)
    }

    /* Illness/symptoms block merging entirely. */
    @Test fun sickBedtimeBlocksMerge() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T22:28"),
            glucose(
                "bed", "2027-01-10T23:40", 319.0, "قبل خواب",
                sick = true, symptoms = listOf("nausea_vomiting"),
            ),
        )
        val checks = checkAlarms(
            t("2027-01-10T23:41"), AlarmSettings(), 120, entries,
        )
        assertTrue(checks.any { it.kind == CheckAlarmKind.TWO_HOUR })
        /* The sick-day recheck (glucose+ketone) is the kept check;
           the plain high recheck is not generated for a sick entry. */
        assertTrue(checks.any { it.kind == CheckAlarmKind.SICK_RECHECK })
    }

    /* No night check in settings: normal bedtime -> morning fasting
       is next; high bedtime -> its recheck is NOT deleted. */
    @Test fun noNightCheckInSettings() {
        val alarmsSettings = AlarmSettings(
            night = AlarmSlot(false, "03:00"),
        )
        val normal = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T22:28"),
            glucose("bed", "2027-01-10T23:40", 140.0, "قبل خواب"),
        )
        val normalAlarms = upcoming(
            "2027-01-10T23:41", normal, alarmsSettings,
            nightCheckEnabled = false,
        )
        /* test48: night check off -> the two-hour check is NOT
           merged away into fasting; it stays due. */
        assertTrue(normalAlarms.any { it.id.startsWith("twoHour:") })
        assertTrue(normalAlarms.none { it.id == "night" })

        val high = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T22:28"),
            glucose("bed", "2027-01-10T23:40", 319.0, "قبل خواب"),
        )
        val highAlarms = upcoming(
            "2027-01-10T23:41", high, alarmsSettings,
            nightCheckEnabled = false,
        )
        assertTrue(
            "high recheck kept without night check: $highAlarms",
            highAlarms.any { it.id.startsWith("highRecheck:") },
        )
        /* test48: two-hour check (00:28) also stays, ahead of the
           high recheck (01:40). */
        assertEquals(t("2027-01-11T00:28"), highAlarms.first().atMs)
    }

    /* test40: a calm snack eaten AFTER the bedtime reading folds
       into the doctor's 03:00 night check — no separate 01:00
       wake-up. (Danger signals keep it; see Test40.) */
    @Test fun snackAfterBedtimeFoldsIntoNightCheck() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T20:00"),
            glucose("bed", "2027-01-10T22:30", 140.0, "قبل خواب"),
            meal(
                "snack", "2027-01-10T23:00", MealKey.SNACK,
                foodUnits = 1.0, glucose = 140.0,
            ),
        )
        val alarms = upcoming("2027-01-10T23:05", entries)
        assertTrue(
            "snack two-hour folded: $alarms",
            alarms.none { it.id == "twoHour:snack" },
        )
        assertEquals(t("2027-01-11T03:00"), alarms.first().atMs)
    }

    /* A pending correction confirmation is never merged away. */
    @Test fun pendingCorrectionConfirmKept() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T20:17"),
            glucose("bed", "2027-01-10T23:40", 319.0, "قبل خواب"),
            meal(
                "corr", "2027-01-10T23:41", status = "pending",
                foodUnits = 0.0, glucose = 319.0,
            ),
        )
        val alarms = upcoming("2027-01-10T23:42", entries)
        assertTrue(
            "confirm kept: $alarms",
            alarms.any { it.id.startsWith("confirm-") && it.urgent },
        )
        assertEquals(t("2027-01-10T23:56"), alarms.first().atMs)
    }

    /* Without a bedtime reading nothing changes. */
    @Test fun noBedtimeReadingKeepsTwoHour() {
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal("dinner", "2027-01-10T22:28"),
        )
        val alarms = upcoming("2027-01-10T23:00", entries)
        assertTrue(
            alarms.any {
                it.id == "twoHour:dinner" &&
                    it.atMs == t("2027-01-11T00:28")
            },
        )
    }
}
