package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.platform.isImmediateAlarm
import ir.ckar.diabetesapp.platform.isSafetyAlarm
import ir.ckar.diabetesapp.platform.isStaleAlarmNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/* test55 (2026-12-31 witness): snack decision pending on the
   phone, 7 units injected ~16:10 and logged directly on the
   server as a separate injected row (entry 130). After sync the
   phone still asked «انسولین را زدی یا نزدی»: pendingClosedBy
   only closed pending CORRECTIONS (dosePurpose != null), and the
   confirm alarm fired before the pre-fire pull. A server /
   other-phone injected row must close card + notification on
   every phone; a genuinely unconfirmed dose must stay open. */
class Test55ServerInjectedClosesPendingTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    private fun pendingSnack() = LogEntry(
        id = "pend-snack", clientMutationId = "pend-snack",
        kind = EntryKind.MEAL, status = "pending",
        occurredAtMs = t("2026-12-31T15:55"),
        meal = MealKey.SNACK, glucose = 210.0,
        foodUnits = 3.5, finalUnits = 7.0,
        items = listOf(EntryItem(name = "میان‌وعده")),
    )

    private fun serverInjected(
        id: String = "130",
        meal: MealKey = MealKey.SNACK,
        units: Double = 7.0,
        at: String = "2026-12-31T16:10",
        glucose: Double? = 210.0,
        foodUnits: Double? = 3.5,
        dosePurpose: String? = null,
    ) = LogEntry(
        id = id, clientMutationId = "server-$id",
        kind = EntryKind.MEAL, status = "injected",
        occurredAtMs = t(at), meal = meal, glucose = glucose,
        foodUnits = foodUnits, actualUnits = units,
        dosePurpose = dosePurpose,
    )

    @Test fun todayServerSnackClosesPendingCardAndAlarm() {
        val entries = listOf(pendingSnack(), serverInjected())
        assertNotNull(pendingSnack().pendingClosedBy(entries))
        assertTrue(entries.openPendingMeals().isEmpty())
        /* No confirm alarm is wanted after the sync, so the
           stale-notification sweep cancels the posted
           «انسولین را زدی؟» on this phone. */
        val alarms = upcomingAlarms(
            t("2026-12-31T16:25"), AlarmSettings(), "11:00", 120,
            entries,
        )
        assertTrue(alarms.none { it.kind == "confirmInsulin" })
        /* And the today-summary warning dies with the card. */
        val summary = todaySummary(entries, t("2026-12-31T16:25"))
        assertFalse(
            summary.injectionWarningFa?.contains("تأیید نشده") == true)
    }

    @Test fun serverRowWithoutGlucoseOrFoodStillCloses() {
        /* A direct server log may carry no reading/food amount;
           same meal + same dose + close time is the same dose. */
        val entries = listOf(
            pendingSnack(),
            serverInjected(glucose = null, foodUnits = null),
        )
        assertNotNull(pendingSnack().pendingClosedBy(entries))
    }

    @Test fun unconfirmedSnackStaysOpenWithoutServerRow() {
        val entries = listOf(pendingSnack())
        assertNull(pendingSnack().pendingClosedBy(entries))
        assertTrue(entries.openPendingMeals().isNotEmpty())
        val alarms = upcomingAlarms(
            t("2026-12-31T16:25"), AlarmSettings(), "11:00", 120,
            entries,
        )
        assertTrue(alarms.any { it.kind == "confirmInsulin" })
    }

    /* test56, exact 2026-12-31 17:46 screenshot: phone
       decision pending 16:07 said 9 units (old food bank),
       family injected 7, server entry 130 stamped 16:01 with
       glucose 102 measured 16:08 and foodUnits 3.973. The
       test55 same-units/-5min gate left the card up. Strong
       identity (same meal/glucose/food) must close it. */
    @Test fun incident1746DifferentActualDoseClosesPending() {
        val pending = LogEntry(
            id = "pend-1607", clientMutationId = "pend-1607",
            kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = t("2026-12-31T16:07"),
            meal = MealKey.SNACK, glucose = 102.0,
            glucoseMeasuredAtMs = t("2026-12-31T16:08"),
            foodUnits = 4.34, finalUnits = 9.0,
        )
        val server = LogEntry(
            id = "130", clientMutationId = "snack-20261231-1601",
            kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = t("2026-12-31T16:01"),
            meal = MealKey.SNACK, glucose = 102.0,
            glucoseMeasuredAtMs = t("2026-12-31T16:08"),
            glucoseAgeMinutes = 7.0,
            foodUnits = 3.973, finalUnits = 7.0, actualUnits = 7.0,
        )
        val entries = listOf(pending, server)
        assertNotNull(pending.pendingClosedBy(entries))
        assertTrue(entries.openPendingMeals().isEmpty())
        val alarms = upcomingAlarms(
            t("2026-12-31T17:46"), AlarmSettings(), "11:00", 120,
            entries,
        )
        assertTrue(alarms.none { it.kind == "confirmInsulin" })
        /* Different dose WITHOUT strong identity stays open:
           no glucose/food on the server row to prove sameness. */
        assertNull(pending.pendingClosedBy(listOf(
            pending,
            server.copy(glucose = null, foodUnits = null),
        )))
        /* Same dose suggestion but a different reading/food
           is a different snack and stays open. */
        assertNull(pending.pendingClosedBy(listOf(
            pending, server.copy(glucose = 180.0))))
        assertNull(pending.pendingClosedBy(listOf(
            pending, server.copy(foodUnits = 1.0))))
    }

    @Test fun differentDoseMealOrReadingDoesNotHidePending() {
        val p = pendingSnack()
        /* test56: different units with identical meal, glucose
           and food IS the same snack (family injected another
           amount); without that identity it stays open. */
        assertNotNull(p.pendingClosedBy(
            listOf(p, serverInjected(units = 5.0))))
        assertNull(p.pendingClosedBy(listOf(
            p, serverInjected(
                units = 5.0, glucose = null, foodUnits = null))))
        assertNull(p.pendingClosedBy(
            listOf(p, serverInjected(meal = MealKey.DINNER))))
        assertNull(p.pendingClosedBy(
            listOf(p, serverInjected(glucose = 140.0))))
        assertNull(p.pendingClosedBy(
            listOf(p, serverInjected(foodUnits = 1.0))))
        /* A correction row is not the snack dose itself. */
        assertNull(p.pendingClosedBy(listOf(p, serverInjected(
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE))))
        /* Outside the duplicate window: a later snack is a
           different dose, the old pending stays answerable. */
        assertNull(p.pendingClosedBy(
            listOf(p, serverInjected(at = "2026-12-31T20:10"))))
        /* Injected well before the decision cannot be its dose. */
        assertNull(p.pendingClosedBy(
            listOf(p, serverInjected(at = "2026-12-31T14:10"))))
    }

    @Test fun explicitIdentityLinkClosesPlainPending() {
        val linked = serverInjected(units = 6.0)
            .copy(mergedCorrectionEntryId = "pend-snack")
        assertNotNull(pendingSnack().pendingClosedBy(
            listOf(pendingSnack(), linked)))
    }

    @Test fun confirmAlarmPreSyncsButHypoKetoneStayImmediate() {
        /* Safety-class for پیگیری, but confirm-only takes the
           bounded pre-fire pull so a server-logged dose cancels
           it before it rings; hypo/ketone never wait. */
        assertTrue(isSafetyAlarm("confirmInsulin", urgent = true))
        assertFalse(isImmediateAlarm(
            "confirmInsulin", urgent = true,
            actionKinds = listOf("confirmInsulin")))
        assertFalse(isImmediateAlarm(
            "confirmInsulin", urgent = true,
            actionKinds = listOf("confirmInsulin", "glucose")))
        assertTrue(isImmediateAlarm("hypoRetest", urgent = true))
        assertTrue(isImmediateAlarm(
            "confirmInsulin", urgent = true,
            actionKinds = listOf("confirmInsulin", "ketoneRecheck")))
        assertTrue(isImmediateAlarm(
            "check", actionKinds = listOf("hypoRetest")))
    }

    /* ---------- whole-system audit: every surface agrees ----------
       Card (decideNextStep), upcoming alarms and due alarms are
       three derivations of the same log; a completed check must
       vanish from ALL of them, and a live one must stay in all. */

    private fun meal(
        id: String, w: String, key: MealKey, glucose: Double,
        units: Double = 7.0, status: String = "injected",
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = status, occurredAtMs = t(w), meal = key,
        glucose = glucose, foodUnits = 3.0,
        actualUnits = units, finalUnits = units,
    )

    private fun basalDone(w: String) = LogEntry(
        id = "basal-$w", clientMutationId = "basal-$w",
        kind = EntryKind.BASAL, status = "done",
        occurredAtMs = t(w), basalUnits = 22.0,
    )

    private fun step(now: String, entries: List<LogEntry>) =
        decideNextStep(NextStepInput(
            nowMs = t(now), entries = entries, basalTime = "11:00",
            bedtimeTime = "23:30", twoHourMinutes = 120,
            nightCheckEnabled = true,
            nextAlarms = upcomingAlarms(
                t(now), AlarmSettings(), "11:00", 120, entries),
        ))

    private fun upcoming(now: String, entries: List<LogEntry>) =
        upcomingAlarms(t(now), AlarmSettings(), "11:00", 120, entries)

    private fun due(now: String, entries: List<LogEntry>) =
        dueAlarms(t(now), AlarmSettings(), "11:00", 120, entries)

    /* 2026-12-31 12:03: breakfast 10:03 7u, glucose 139 logged
       11:44 inside a snack — no surface may ask for the
       breakfast two-hour test at 12:03. */
    @Test fun incident1203AllSurfacesClear() {
        val entries = listOf(
            meal("124", "2026-12-31T10:03", MealKey.BREAKFAST, 125.0),
            basalDone("2026-12-31T11:00"),
            meal("126", "2026-12-31T11:44", MealKey.SNACK, 139.0),
        )
        val now = "2026-12-31T12:03"
        assertTrue(upcoming(now, entries).none {
            it.id.contains("twoHour:124") })
        assertTrue(due(now, entries).none {
            it.id.contains("twoHour:124") })
        assertFalse(step(now, entries).due.contains(DueKind.TWO_HOUR))
        assertFalse(step(now, entries).due.contains(DueKind.BASAL))
    }

    /* 2026-12-31 13:44: snack 11:44 check due 13:44, but lunch
       13:04 (pre-lunch 179 at 12:43) superseded it — no surface
       may fire the snack check; lunch's own check is future. */
    @Test fun incident1344AllSurfacesClear() {
        val entries = listOf(
            meal("124", "2026-12-31T10:03", MealKey.BREAKFAST, 125.0),
            basalDone("2026-12-31T11:00"),
            meal("126", "2026-12-31T11:44", MealKey.SNACK, 139.0),
            LogEntry(
                id = "127", clientMutationId = "127",
                kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = t("2026-12-31T12:43"),
                glucose = 179.0, label = "قبل ناهار",
            ),
            meal("128", "2026-12-31T13:04", MealKey.LUNCH, 179.0),
        )
        for (now in listOf("2026-12-31T13:44", "2026-12-31T13:58")) {
            assertTrue("$now upcoming", upcoming(now, entries).none {
                it.id.contains("twoHour:126") })
            assertTrue("$now due", due(now, entries).none {
                it.id.contains("twoHour:126") })
            assertFalse("$now card",
                step(now, entries).due.contains(DueKind.TWO_HOUR))
        }
        /* Lunch check still exists in the future (15:04). */
        assertTrue(upcoming("2026-12-31T13:58", entries).any {
            it.id.contains("twoHour:128") &&
                it.atMs == t("2026-12-31T15:04") })
    }

    /* 2026-12-30 23:08: pending correction (glucose 201, remind
       23:08) merged into the 23:20 night snack + 6u logged on
       the server — no confirm alarm/card after sync. */
    @Test fun incident2308AllSurfacesClear() {
        val pending = LogEntry(
            id = "pend", clientMutationId = "pend",
            kind = EntryKind.MEAL, status = "pending",
            occurredAtMs = t("2026-12-30T22:53"),
            meal = MealKey.SNACK, glucose = 201.0, finalUnits = 1.0,
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
            correctionForEntryKey = "dinner-117",
            pendingRemindAtMs = t("2026-12-30T23:08"),
        )
        val snack = LogEntry(
            id = "120", clientMutationId = "night-snack-120",
            kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = t("2026-12-30T23:20"),
            meal = MealKey.SNACK, glucose = 201.0,
            glucoseAgeMinutes = 27.0, foodUnits = 2.482,
            finalUnits = 6.0, actualUnits = 6.0,
            mergedCorrection = true,
        )
        val entries = listOf(pending, snack)
        val now = "2026-12-30T23:40"
        assertTrue(entries.openPendingMeals().isEmpty())
        assertTrue(upcoming(now, entries).none {
            it.kind == "confirmInsulin" })
        assertTrue(due(now, entries).none {
            it.kind == "confirmInsulin" })
    }

    /* 2026-12-31 16:10 is covered above; here the same log at
       the remind minute itself (16:10 + 15) on a second phone
       whose only copy of the dose is the synced server row. */
    @Test fun incident1610SecondPhoneClear() {
        val entries = listOf(pendingSnack(), serverInjected())
        val now = "2026-12-31T16:25"
        assertTrue(upcoming(now, entries).none {
            it.kind == "confirmInsulin" })
        assertTrue(due(now, entries).none {
            it.kind == "confirmInsulin" })
        assertTrue(entries.openPendingMeals().isEmpty())
    }

    /* Duplicate rows for one dose (phone confirm + server row)
       must not double-ring the two-hour check. */
    @Test fun duplicateInjectedRowsOneTwoHourAlarm() {
        val entries = listOf(
            meal("a", "2026-12-31T16:00", MealKey.SNACK, 210.0),
            meal("130", "2026-12-31T16:10", MealKey.SNACK, 210.0),
        )
        val twoHour = upcoming("2026-12-31T16:20", entries)
            .filter { it.id.contains("twoHour:") }
        assertEquals(1, twoHour.size)
    }

    /* Completed safety checks clear everywhere; live ones stay. */
    @Test fun hypoKetoneBasalNightCompletion() {
        val low = LogEntry(
            id = "low", clientMutationId = "low",
            kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = t("2026-12-31T03:00"), glucose = 64.0,
        )
        val retest = low.copy(
            id = "re", clientMutationId = "re",
            occurredAtMs = t("2026-12-31T03:16"), glucose = 89.0,
        )
        /* Low alone: hypo retest + night check both wanted. */
        assertTrue(upcoming("2026-12-31T03:10", listOf(low)).any {
            it.kind == "hypoRetest" })
        /* Retest logged (any phone): hypo alarm gone, and the
           03:00 reading satisfies the night slot. */
        val done = listOf(low, retest, basalDone("2026-12-31T11:00"))
        assertTrue(upcoming("2026-12-31T03:20", done).none {
            it.kind == "hypoRetest" })
        assertTrue(due("2026-12-31T03:20", done).none {
            it.id == "night" })
        /* Basal done today: no basal alarm/card at noon. */
        assertTrue(due("2026-12-31T12:00", done).none {
            it.id == "basal" })
        assertFalse(step("2026-12-31T12:00", done).due
            .contains(DueKind.BASAL))
        /* Ketone small -> recheck wanted; negative recheck
           logged on the server clears it. */
        val ket = LogEntry(
            id = "k1", clientMutationId = "k1",
            kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = t("2026-12-31T14:00"), glucose = 280.0,
            ketoneResult = "small",
        )
        assertTrue(upcoming("2026-12-31T15:00", listOf(ket)).any {
            it.kind == "ketoneRecheck" })
        val ketDone = ket.copy(
            id = "k2", clientMutationId = "k2",
            occurredAtMs = t("2026-12-31T16:05"), glucose = 190.0,
            ketoneResult = "negative",
        )
        assertTrue(
            upcoming("2026-12-31T16:10", listOf(ket, ketDone)).none {
                it.kind == "ketoneRecheck" })
    }

    /* Stale-notification sweep: legacy confirm-channel and
       orphan alarm notifications are swept; family/update and
       wanted occurrences are never swept. */
    @Test fun staleSweepCoversConfirmChannelOnly() {
        val wanted = setOf("confirm-x@123")
        assertTrue(isStaleAlarmNotification(
            999, null, "confirm", wanted, 1001))
        assertTrue(isStaleAlarmNotification(
            999, null, "confirm_quiet_dnd", wanted, 1001))
        assertTrue(isStaleAlarmNotification(
            1001, "confirm-old@1", "confirm", wanted, 1001))
        assertFalse(isStaleAlarmNotification(
            1001, "confirm-x@123", "confirm", wanted, 1001))
        assertFalse(isStaleAlarmNotification(
            1003, "family-m1", "family_messages_v2", wanted, 1001))
        assertFalse(isStaleAlarmNotification(
            1004, "app-update", "app_update", wanted, 1001))
        assertFalse(isStaleAlarmNotification(
            777, null, "sync", wanted, 1001))
    }

    /* Hypo session on this phone, recovery logged on another:
       session closes; an early reading never closes it. */
    @Test fun hypoSessionRecoveredBySyncedReading() {
        val start = t("2026-12-31T03:00")
        val early = LogEntry(
            id = "e", clientMutationId = "e",
            kind = EntryKind.GLUCOSE, status = "done",
            occurredAtMs = t("2026-12-31T03:05"), glucose = 89.0,
        )
        assertFalse(hypoSessionRecovered(
            listOf(early), start, null, 15, 70.0,
            t("2026-12-31T03:20")))
        val retest = early.copy(
            id = "r", clientMutationId = "r",
            occurredAtMs = t("2026-12-31T03:16"))
        assertTrue(hypoSessionRecovered(
            listOf(retest), start, null, 15, 70.0,
            t("2026-12-31T03:20")))
        val stillLow = retest.copy(glucose = 64.0)
        assertFalse(hypoSessionRecovered(
            listOf(stillLow), start, null, 15, 70.0,
            t("2026-12-31T03:20")))
    }

    /* A family message read on this device is no longer a
       recipient message: notify path cancels, card hides. */
    @Test fun familyReadMessageNotRecipient() {
        val msg = FamilyMessage(
            id = "m1", targetRole = FamilyDeviceRole.MOTHER,
            bodyFa = "x", createdAtMs = t("2026-12-31T16:00"),
            senderDeviceId = "father-phone",
        )
        assertTrue(isFamilyMessageRecipient(
            msg, FamilyDeviceRole.MOTHER, true, "mother-phone"))
        val read = msg.markRead(
            FamilyDeviceRole.MOTHER, t("2026-12-31T16:05"),
            "mother-phone")
        assertFalse(isFamilyMessageRecipient(
            read, FamilyDeviceRole.MOTHER, true, "mother-phone"))
        assertNull(nextUnreadMessageFor(
            listOf(read), FamilyDeviceRole.MOTHER, "mother-phone",
            true))
    }
}
