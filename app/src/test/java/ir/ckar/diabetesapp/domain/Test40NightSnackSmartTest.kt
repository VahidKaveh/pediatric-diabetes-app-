package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** test40: night-snack intelligence + whole-system audit fixes.
 *  Synthetic data only. Tehran wall times.
 *  Reported defect: snack 22:57 (6u injected), glucose 245 at
 *  22:47; at 00:00 the next-step card said «two hours after
 *  snack, 00:57 tomorrow» while the child was asleep. Only the
 *  doctor's 03:00 night check may wake the family. */
class Test40NightSnackSmartTest {
    private fun t(wall: String): Long = tehranWallToMs(wall)!!

    private fun glucose(
        id: String, wall: String, value: Double,
        label: String = "", sick: Boolean = false,
        symptoms: List<String> = emptyList(),
        ketone: String? = null,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(wall), glucose = value,
        label = label, sickDay = sick, symptoms = symptoms,
        ketoneResult = ketone,
    )

    private fun meal(
        id: String, wall: String, key: MealKey = MealKey.SNACK,
        status: String = "injected", foodUnits: Double? = 3.0,
        glucose: Double? = 245.0, units: Double = 6.0,
        unknown: Boolean = false, sick: Boolean = false,
        symptoms: List<String> = emptyList(),
        ketone: String? = null,
        context: SnackContext = SnackContext(),
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = status, occurredAtMs = t(wall), meal = key,
        glucose = glucose, foodUnits = foodUnits,
        actualUnits = units, finalUnits = units,
        hasUnknownCarbs = unknown, sickDay = sick,
        symptoms = symptoms, ketoneResult = ketone,
        snackContext = context,
    )

    private fun basal(wall: String) = LogEntry(
        id = "basal", clientMutationId = "basal",
        kind = EntryKind.BASAL, status = "done",
        occurredAtMs = t(wall), basalUnits = 22.0,
    )

    private val alarms = AlarmSettings(
        bedtime = AlarmSlot(true, "23:30"),
        night = AlarmSlot(true, "03:00"),
    )

    private fun upcoming(
        now: String, entries: List<LogEntry>,
        settings: AlarmSettings = alarms,
        nightCheckEnabled: Boolean = true,
    ) = upcomingAlarms(
        t(now), settings, "11:00", 120, entries,
        nightCheckEnabled = nightCheckEnabled,
    )

    private fun step(
        now: String, entries: List<LogEntry>,
        nextAlarms: List<TimedAlarm>,
        nightCheckEnabled: Boolean = true,
    ) = decideNextStep(
        NextStepInput(
            nowMs = t(now), entries = entries, basalTime = "11:00",
            bedtimeTime = "23:30", twoHourMinutes = 120,
            nightCheckEnabled = nightCheckEnabled,
            nextAlarms = nextAlarms,
        ),
    )

    private fun hasTwoHour(alarms: List<TimedAlarm>): Boolean =
        alarms.any { a ->
            a.id.split("+").any { it.startsWith("twoHour:") }
        }

    /* Exact reported night. */
    private fun tonight() = listOf(
        basal("2027-01-10T11:00"),
        glucose("g1", "2027-01-10T22:47", 245.0, "دو ساعت بعد غذا"),
        meal("snack", "2027-01-10T22:57"),
    )

    @Test fun tonightCardIsNightCheckOnly() {
        val entries = tonight()
        val now = "2027-01-11T00:00"
        val up = upcoming(now, entries)
        assertTrue(
            "no 00:57 snack alarm: $up",
            !hasTwoHour(up),
        )
        assertEquals("night", up.first().id)
        assertEquals(t("2027-01-11T03:00"), up.first().atMs)
        val decision = step(now, entries, up)
        assertTrue("due=${decision.due}", decision.due.isEmpty())
        assertEquals(t("2027-01-11T03:00"), decision.futureAtMs)
        assertFalse(decision.futureTomorrow)
        val due = dueAlarms(t(now), alarms, "11:00", 120, entries)
        assertTrue(due.none { it.id.startsWith("twoHour:") })
    }

    @Test fun tonightAtDueTimeStillNoWakeUp() {
        val entries = tonight()
        val now = "2027-01-11T00:57"
        val decision = step(now, entries, upcoming(now, entries))
        assertFalse(DueKind.TWO_HOUR in decision.due)
        assertEquals(t("2027-01-11T03:00"), decision.futureAtMs)
        val due = dueAlarms(t(now), alarms, "11:00", 120, entries)
        assertTrue(due.none { it.id.startsWith("twoHour:") })
        /* And the 03:00 check itself still comes due. */
        val atNight = step(
            "2027-01-11T03:00", entries,
            upcoming("2027-01-11T03:00", entries),
        )
        assertEquals(DueKind.NIGHT, atNight.due.first())
    }

    @Test fun snackBeforeBedtimeDueInSleepMerges() {
        // Snack 22:45, due 00:45: 03:00 is 135 min after the due,
        // inside the bounded lateness, so it folds.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            glucose("g", "2027-01-10T22:40", 160.0, "قبل میان‌وعده"),
            meal("snack", "2027-01-10T22:45", glucose = 160.0),
        )
        val up = upcoming("2027-01-10T23:00", entries)
        assertTrue(!hasTwoHour(up))
        // Snack 21:45, due 23:45: too far from 03:00 to fold; the
        // check stays (it merges with the bedtime alarm itself).
        val early = listOf(
            basal("2027-01-10T11:00"),
            glucose("g", "2027-01-10T21:40", 160.0, "قبل میان‌وعده"),
            meal("snack", "2027-01-10T21:45", glucose = 160.0),
        )
        val upEarly = upcoming("2027-01-10T22:00", early)
        assertTrue(hasTwoHour(upEarly))
    }

    @Test fun snackAfterNightCheckKeepsItsCheck() {
        // Snack 04:30, due 06:30: tonight's 03:00 is already past
        // and folding into fasting would delay the check hours.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            glucose("night", "2027-01-11T03:00", 140.0, "۳ بامداد"),
            glucose("g", "2027-01-11T04:25", 150.0),
            meal("snack", "2027-01-11T04:30", glucose = 150.0),
        )
        val up = upcoming("2027-01-11T05:00", entries)
        assertTrue(
            "after-night snack check stays: $up",
            up.any { a -> a.id.split("+").contains("twoHour:snack") },
        )
        // Snack 02:55: the 03:00 reading is only 5 min after the
        // snack and cannot cover its two-hour check.
        val justBefore = listOf(
            basal("2027-01-10T11:00"),
            glucose("g", "2027-01-11T02:50", 150.0),
            meal("snack", "2027-01-11T02:55", glucose = 150.0),
        )
        val up2 = upcoming("2027-01-11T03:30", justBefore)
        assertTrue(up2.any { a -> a.id.split("+").contains("twoHour:snack") })
    }

    @Test fun snackDueBeforeBedtimeStays() {
        // Snack 20:30, due 22:30 — still waking hours.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            glucose("g", "2027-01-10T20:25", 160.0, "قبل میان‌وعده"),
            meal("snack", "2027-01-10T20:30", glucose = 160.0),
        )
        val up = upcoming("2027-01-10T21:00", entries)
        assertTrue(
            up.any {
                it.id == "twoHour:snack" &&
                    it.atMs == t("2027-01-10T22:30")
            },
        )
    }

    @Test fun snackAfterNightCheckFoldsToFasting() {
        // Snack 01:30 (before the night check), due 03:30: the
        // 03:00 reading covers it; no second wake-up at 03:30.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            glucose("g", "2027-01-11T01:25", 150.0),
            meal("snack", "2027-01-11T01:30", glucose = 150.0),
        )
        val up = upcoming("2027-01-11T02:00", entries)
        assertTrue(!hasTwoHour(up))
        assertEquals(t("2027-01-11T03:00"), up.first().atMs)
    }

    @Test fun noNightCheckKeepsSnackCheck() {
        val entries = tonight()
        val noNight = alarms.copy(night = AlarmSlot(false, "03:00"))
        val up = upcoming(
            "2027-01-11T00:00", entries, noNight,
            nightCheckEnabled = false,
        )
        assertTrue(
            "without 03:00 the snack check stays: $up",
            up.any { a -> a.id.split("+").contains("twoHour:snack") },
        )
    }

    @Test fun mainMealNightCheckNeverFolds() {
        // Dinner 22:57 due 00:57: the doctor's official two-hour
        // correction check stays exactly where it was.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            glucose("g", "2027-01-10T22:47", 245.0, "قبل شام"),
            meal(
                "dinner", "2027-01-10T22:57", MealKey.DINNER,
                foodUnits = 5.0,
            ),
        )
        val up = upcoming("2027-01-11T00:00", entries)
        assertTrue(
            up.any {
                it.id == "twoHour:dinner" &&
                    it.atMs == t("2027-01-11T00:57")
            },
        )
    }

    @Test fun dangerSignalsKeepSnackCheck() {
        fun kept(entries: List<LogEntry>, why: String) {
            val up = upcoming("2027-01-11T00:00", entries)
            assertTrue(
                "$why keeps the check: $up",
                hasTwoHour(up),
            )
        }
        // Illness / symptoms.
        kept(
            listOf(
                basal("2027-01-10T11:00"),
                glucose(
                    "g", "2027-01-10T22:47", 245.0, "دیگر",
                    sick = true, symptoms = listOf("fever"),
                ),
                meal("snack", "2027-01-10T22:57"),
            ), "illness",
        )
        // Positive ketone.
        kept(
            listOf(
                basal("2027-01-10T11:00"),
                glucose(
                    "g", "2027-01-10T22:47", 245.0, "دیگر",
                    ketone = "small",
                ),
                meal("snack", "2027-01-10T22:57"),
            ), "ketone",
        )
        // Ketone-threshold high latest reading.
        kept(
            listOf(
                basal("2027-01-10T11:00"),
                glucose("g", "2027-01-10T22:47", 260.0, "دیگر"),
                meal("snack", "2027-01-10T22:57", glucose = 260.0),
            ), "high",
        )
        // Low-ish latest reading.
        kept(
            listOf(
                basal("2027-01-10T11:00"),
                glucose("g", "2027-01-10T22:47", 82.0, "دیگر"),
                meal("snack", "2027-01-10T22:57", glucose = 82.0),
            ), "low-ish",
        )
        // Recent hypo, recovered since.
        kept(
            listOf(
                basal("2027-01-10T11:00"),
                glucose("low", "2027-01-10T21:30", 64.0, "دیگر"),
                glucose("g", "2027-01-10T22:47", 160.0, "دیگر"),
                meal("snack", "2027-01-10T22:57", glucose = 160.0),
            ), "recent hypo",
        )
        // Unknown carbs.
        kept(
            listOf(
                basal("2027-01-10T11:00"),
                glucose("g", "2027-01-10T22:47", 180.0, "دیگر"),
                meal(
                    "snack", "2027-01-10T22:57", glucose = 180.0,
                    unknown = true,
                ),
            ), "unknown carbs",
        )
        // Dose needed but not injected.
        kept(
            listOf(
                basal("2027-01-10T11:00"),
                glucose("g", "2027-01-10T22:47", 180.0, "دیگر"),
                meal(
                    "snack", "2027-01-10T22:57", glucose = 180.0,
                    status = "not_injected",
                ),
            ), "not injected",
        )
        // No real reading near the snack: never fold blind.
        kept(
            listOf(
                basal("2027-01-10T11:00"),
                meal("snack", "2027-01-10T22:57", glucose = null),
            ), "no reading",
        )
    }

    @Test fun hypoAndKetoneAlarmsSurviveSnackFold() {
        // Low reading after the snack: hypo retest still fires.
        val low = tonight() + glucose(
            "low", "2027-01-11T00:10", 62.0, "دیگر",
        )
        val upLow = upcoming("2027-01-11T00:11", low)
        assertTrue(upLow.any { it.id.startsWith("hypoRetest:") })
        // Positive ketone after the snack: ketone recheck stays.
        val ket = tonight() + glucose(
            "k", "2027-01-11T00:10", 280.0, "دیگر", ketone = "small",
        )
        val upKet = upcoming("2027-01-11T00:11", ket)
        assertTrue(upKet.any { it.id.startsWith("ketoneRecheck:") })
    }

    @Test fun highRecheckInSleepFoldsIntoNight() {
        // High reading 23:40 labelled two-hour, recheck 01:40,
        // night check 03:00: one wake-up.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            glucose("g", "2027-01-10T23:40", 300.0, "دو ساعت بعد غذا"),
        )
        val up = upcoming("2027-01-10T23:45", entries)
        assertTrue(
            "high recheck folded: $up",
            up.none { it.id.startsWith("highRecheck:") },
        )
        assertEquals(t("2027-01-11T03:00"), up.first().atMs)
        // Same reading at 22:47: recheck 00:47 is far from 03:00,
        // the safety recheck stays.
        val early = listOf(
            basal("2027-01-10T11:00"),
            glucose("g", "2027-01-10T22:47", 300.0, "دو ساعت بعد غذا"),
        )
        val upEarly = upcoming("2027-01-10T23:00", early)
        assertTrue(upEarly.any { it.id.startsWith("highRecheck:") })
    }

    @Test fun basalCardDoesNotHideTwoHourCard() {
        // Basal unlogged since 11:00, dinner two-hour due 22:00:
        // the correction check card comes first.
        val entries = listOf(
            glucose("g", "2027-01-10T19:55", 180.0, "قبل شام"),
            meal(
                "dinner", "2027-01-10T20:00", MealKey.DINNER,
                glucose = 180.0,
            ),
        )
        val decision = step(
            "2027-01-10T22:05", entries,
            upcoming("2027-01-10T22:05", entries),
        )
        assertEquals(DueKind.TWO_HOUR, decision.due.first())
        assertTrue(DueKind.BASAL in decision.due)
    }

    @Test fun overdueSafetyCheckIsNextStep() {
        // 03:00 night reading 317, correction given; at 05:10 the
        // high recheck is overdue and must be the card, not the
        // 09:30 fasting card.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            glucose("night", "2027-01-11T03:00", 317.0, "۳ بامداد"),
        )
        val now = "2027-01-11T05:10"
        val decision = step(now, entries, upcoming(now, entries))
        assertEquals(DueKind.CHECK, decision.due.first())
        assertTrue(
            decision.dueTitleFa?.contains("چک دوباره قند") == true,
        )
    }

    @Test fun reminderSwitchesGovernCards() {
        // Bedtime reminder off: the snack still folds into 03:00
        // (sleep window comes from the configured bedtime), and
        // the doctor-ordered bedtime card itself is not hidden by
        // a reminder toggle when no fresh reading covers it.
        val noBedtimeAlarm = alarms.copy(
            bedtime = AlarmSlot(false, "23:30"),
        )
        val up = upcoming(
            "2027-01-11T00:00", tonight(), noBedtimeAlarm,
        )
        assertTrue(!hasTwoHour(up))
        assertEquals(t("2027-01-11T03:00"), up.first().atMs)
        // Dinner reminder off: no dinner start card at 19:45.
        val noDinner = decideNextStep(
            NextStepInput(
                nowMs = t("2027-01-10T19:45"),
                entries = listOf(basal("2027-01-10T11:00")),
                basalTime = "11:00", bedtimeTime = "23:30",
                twoHourMinutes = 120, nightCheckEnabled = true,
                remindDinner = false,
            ),
        )
        assertFalse(noDinner.mealStart == MealKey.DINNER)
    }

    @Test fun staleCallerListCannotResurrectSnackCheck() {
        val entries = tonight()
        val stale = TimedAlarm(
            id = "twoHour:snack",
            titleFa = "وقت تست قند دو ساعت بعد میان‌وعده است.",
            atMs = t("2027-01-11T00:57"), kind = "twoHour",
        )
        val night = TimedAlarm(
            id = "night",
            titleFa = "وقت تست قند شب است (طبق برنامه پزشک).",
            atMs = t("2027-01-11T03:00"), kind = "night",
        )
        val decision = decideNextStep(
            NextStepInput(
                nowMs = t("2027-01-11T00:00"), entries = entries,
                basalTime = "11:00", bedtimeTime = "23:30",
                twoHourMinutes = 120, nightCheckEnabled = true,
                nextAlarm = stale,
            ),
        )
        assertFalse(decision.futureAtMs == t("2027-01-11T00:57"))
        val withNight = decideNextStep(
            NextStepInput(
                nowMs = t("2027-01-11T00:00"), entries = entries,
                basalTime = "11:00", bedtimeTime = "23:30",
                twoHourMinutes = 120, nightCheckEnabled = true,
                nextAlarm = night,
            ),
        )
        assertEquals(t("2027-01-11T03:00"), withNight.futureAtMs)
    }

    @Test fun syncedReadingFromOtherPhoneClearsCheck() {
        // Dinner two-hour due 22:00; a reading logged on another
        // phone at 22:05 (synced in) clears card and alarm.
        val entries = listOf(
            basal("2027-01-10T11:00"),
            meal(
                "dinner", "2027-01-10T20:00", MealKey.DINNER,
                glucose = 180.0,
            ),
            glucose("other", "2027-01-10T22:05", 190.0, "دو ساعت بعد غذا"),
        )
        val now = "2027-01-10T22:10"
        val decision = step(now, entries, upcoming(now, entries))
        assertFalse(DueKind.TWO_HOUR in decision.due)
        val due = dueAlarms(t(now), alarms, "11:00", 120, entries)
        assertTrue(due.none { it.id.startsWith("twoHour:") })
    }
}
