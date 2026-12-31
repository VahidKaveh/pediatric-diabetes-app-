package ir.ckar.diabetesapp.domain

import ir.ckar.diabetesapp.integration.normalizeGlucoseLabel
import ir.ckar.diabetesapp.sync.InMemoryQueueStore
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.TransportOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/* test49: alarms / next-step / sync / family recheck scenarios. */
class Test49AlarmsSyncTest {
    private fun at(w: String) = tehranWallToMs(w)!!

    private fun meal(
        id: String, w: String, key: MealKey = MealKey.LUNCH,
        glucose: Double = 200.0, units: Double = 5.0,
        status: String = "injected",
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        meal = key, status = status, occurredAtMs = at(w),
        glucose = glucose, foodUnits = 2.0,
        actualUnits = units, finalUnits = units, coefficient = 2.0,
    )

    private fun glucose(
        id: String, w: String, value: Double, label: String = "",
        ketone: String? = null,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = at(w), glucose = value,
        label = label, ketoneResult = ketone,
    )

    @Test fun pendingCorrectionAlarmNeverOrdersInjection() {
        val pending = meal(
            "corr", "2027-01-10T14:00", status = "pending", units = 1.0,
        ).copy(
            dosePurpose = LogEntry.STANDALONE_CORRECTION_PURPOSE,
            foodUnits = 0.0,
        )
        val alarms = upcomingAlarms(
            at("2027-01-10T14:20"), AlarmSettings(), "11:00", 120,
            listOf(pending),
        )
        val confirm = alarms.first { it.kind == "confirmInsulin" }
        assertFalse(confirm.titleFa.contains("بزن و ثبتش کن"))
        assertTrue(confirm.titleFa.contains("تأیید نشده"))
    }

    @Test fun notInjectedNightSnackKeepsItsCheck() {
        // Snack 22:00 not injected, bedtime test 23:15, due 00:00:
        // generic bedtime merge must not swallow it.
        val entries = listOf(
            meal("snack", "2027-01-10T22:00", MealKey.SNACK,
                glucose = 180.0, status = "not_injected", units = 0.0)
                .copy(actualUnits = null, finalUnits = 2.0),
            glucose("bed", "2027-01-10T23:15", 170.0, "قبل خواب"),
        )
        val checks = checkAlarms(
            at("2027-01-10T23:20"), AlarmSettings(), 120, entries,
        )
        assertTrue(checks.any {
            it.kind == CheckAlarmKind.TWO_HOUR &&
                it.dueAtMs == at("2027-01-11T00:00")
        })
    }

    @Test fun preSnackReadingDoesNotSatisfyNightCheck() {
        // Test 01:35, snack 01:40: night check 03:00 stays, and
        // the snack check is not folded into a dead wake-up.
        val entries = listOf(
            glucose("night-early", "2027-01-11T01:35", 150.0),
            meal("snack", "2027-01-11T01:40", MealKey.SNACK,
                glucose = 150.0, units = 2.0),
        )
        val alarms = upcomingAlarms(
            at("2027-01-11T01:45"), AlarmSettings(), "11:00", 120,
            entries,
        )
        assertTrue(alarms.any {
            it.id == "night" && it.atMs == at("2027-01-11T03:00")
        })
    }

    @Test fun negativeKetoneDoesNotCompleteGlucoseRecheck() {
        val entries = listOf(
            glucose("high", "2027-01-11T03:00", 317.0, "۳ بامداد"),
            glucose("ket", "2027-01-11T03:05", 317.0, "",
                ketone = "negative"),
        )
        val checks = checkAlarms(
            at("2027-01-11T03:10"), AlarmSettings(), 120, entries,
        )
        assertTrue(checks.any {
            it.kind == CheckAlarmKind.HIGH_RECHECK
        })
    }

    @Test fun earlyBasalDoneCountsEverywhere() {
        val basal = LogEntry(
            id = "basal", clientMutationId = "basal",
            kind = EntryKind.BASAL, status = "done",
            occurredAtMs = at("2027-01-10T06:30"), basalUnits = 22.0,
        )
        val due = dueAlarms(
            at("2027-01-10T11:05"), AlarmSettings(), "11:00", 120,
            listOf(basal),
        )
        assertFalse(due.any { it.kind == "basal" })
        val step = decideNextStep(NextStepInput(
            nowMs = at("2027-01-10T11:05"), entries = listOf(basal),
            basalTime = "11:00", bedtimeTime = "23:30",
            twoHourMinutes = 120, nightCheckEnabled = true,
        ))
        assertFalse(step.due.contains(DueKind.BASAL))
    }

    @Test fun deletedLinkedMealDoesNotExemptDuplicateWarning() {
        val deletedMeal = meal("lunch", "2027-01-10T12:00")
            .copy(deletedAtMs = at("2027-01-10T12:30"))
        val rapid = meal("rapid", "2027-01-10T11:55", MealKey.SNACK)
        val pending = meal(
            "corr", "2027-01-10T13:35", status = "pending", units = 1.0,
        ).copy(
            dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
            correctionForEntryKey = "lunch", foodUnits = 0.0,
        )
        assertTrue(pendingDuplicateWarning(
            pending, listOf(deletedMeal, rapid, pending), 2.0))
        // Linked meal itself is exempt.
        val liveMeal = meal("lunch", "2027-01-10T12:00")
        assertFalse(pendingDuplicateWarning(
            pending, listOf(liveMeal, pending), 2.0))
    }

    @Test fun postmealContextIsNotTwoHourLabel() {
        assertEquals("بعد غذا", normalizeGlucoseLabel(null, "postmeal"))
        assertEquals(
            "دو ساعت بعد غذا",
            normalizeGlucoseLabel(null, "twoHoursAfterMeal"))
    }

    @Test fun mergedVsStandaloneCorrectionConflict() {
        val merged = meal("snack", "2027-01-10T14:10", MealKey.SNACK)
            .copy(mergedCorrection = true,
                mergedCorrectionEntryId = "corr")
        val standalone = meal("corr", "2027-01-10T14:05", units = 1.0)
            .copy(
                dosePurpose = LogEntry.STANDALONE_CORRECTION_PURPOSE,
                foodUnits = 0.0)
        val conflicts = detectSyncConflicts(
            listOf(merged, standalone), at("2027-01-10T15:00"))
        assertTrue(conflicts.any {
            it.kind == SyncConflictKind.DUPLICATE_CORRECTION
        })
    }

    @Test fun familyAllReachesNoRolePhoneAndRetention() {
        val all = FamilyMessage(
            id = "m-all", targetRole = FamilyDeviceRole.ALL,
            bodyFa = "سلام", createdAtMs = at("2027-01-10T10:00"),
        )
        assertTrue(isFamilyMessageRecipient(
            all, FamilyDeviceRole.MOTHER, roleExplicit = false,
            deviceId = "dev-1"))
        val targeted = all.copy(targetRole = FamilyDeviceRole.MOTHER)
        assertFalse(isFamilyMessageRecipient(
            targeted, FamilyDeviceRole.MOTHER, roleExplicit = false,
            deviceId = "dev-1"))
        // One mother phone read it; 20 newer read messages must not
        // evict it before the second mother phone connects.
        val readByOne = targeted.copy(
            readBy = mapOf(
                "mother" to 1L, "mother@dev-1" to 1L))
        val newer = (1..20).map { i ->
            FamilyMessage(
                id = "m-$i", targetRole = FamilyDeviceRole.FATHER,
                bodyFa = "x",
                createdAtMs = at("2027-01-10T10:00") + i * 60000,
                readBy = mapOf("father" to 1L),
            )
        }
        val merged = mergeFamilyMessages(listOf(readByOne), newer)
        assertTrue(merged.any { it.id == "m-all" })
    }

    @Test fun deleteDuringSendUnknownOutcomeKeepsTombstone() {
        val store = InMemoryQueueStore()
        val queue = MutationQueue(store, idGen = { "id-1" })
        queue.enqueue(
            "addEntry",
            mapOf("clientMutationId" to "entry-1", "kind" to "meal"),
            null,
        )
        runBlocking {
            val report = queue.flush({ item ->
                // User deletes while the send is in flight; the
                // response is then lost (unknown outcome).
                queue.deleteQueuedOrFailed(item.clientMutationId)
                TransportOutcome.NetworkError("قطع شد")
            })
            assertTrue(report.stoppedEarly)
        }
        val kept = store.all().single()
        assertEquals(
            true,
            kept.args[ir.ckar.diabetesapp.sync.DELETE_AFTER_SEND_ARG])
        // Next flush: server accepts the same id, compensating
        // delete is queued and the original is gone.
        val sentActions = mutableListOf<String>()
        runBlocking {
            repeat(2) {
                queue.flush({ item ->
                    sentActions += item.action
                    TransportOutcome.Accepted(mapOf("id" to 42))
                })
            }
        }
        assertTrue(sentActions.contains("deleteEntry"))
        assertTrue(store.all().none {
            it.clientMutationId == "entry-1"
        })
    }
}
