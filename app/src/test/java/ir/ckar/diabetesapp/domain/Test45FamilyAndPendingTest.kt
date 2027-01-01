package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/* test45: (1) family message to mother must not silently miss
   her phone; (2) pending correction merged into an injected
   snack logged on the server closes everywhere. */
class Test45FamilyAndPendingTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    @Test fun roleWordPhoneNameInfersRole() {
        // Synthetic role words only — real names never in tests.
        assertEquals(FamilyDeviceRole.MOTHER,
            FamilyDeviceRole.inferFromDeviceName("مادر"))
        assertEquals(FamilyDeviceRole.MOTHER,
            FamilyDeviceRole.inferFromDeviceName("mother"))
        assertEquals(FamilyDeviceRole.FATHER,
            FamilyDeviceRole.inferFromDeviceName("پدر"))
        assertEquals(FamilyDeviceRole.FATHER,
            FamilyDeviceRole.inferFromDeviceName("father"))
        assertNull(FamilyDeviceRole.inferFromDeviceName("گوشی"))
    }

    @Test fun messageToMotherShowsWhenRoleUnset() {
        val msg = FamilyMessage(
            id = "m1", targetRole = FamilyDeviceRole.MOTHER,
            bodyFa = "سلام مادر", createdAtMs = t("2026-12-30T23:29"),
            senderLabelFa = "پدر", senderDeviceId = "62",
        )
        /* test46 supersedes: unset role receives nothing
           targeted until the role is chosen/inferred. */
        assertNull(nextUnreadMessageFor(
            listOf(msg), FamilyDeviceRole.MOTHER, "102",
            roleExplicit = false))
        assertNotNull(nextUnreadMessageFor(
            listOf(msg), FamilyDeviceRole.MOTHER, "102",
            roleExplicit = true))
        /* Wrong explicit role: no card, no notification. */
        assertNull(nextUnreadMessageFor(
            listOf(msg), FamilyDeviceRole.FATHER, "62",
            roleExplicit = true))
    }

    private fun pendingCorrection() = LogEntry(
        id = "pend", clientMutationId = "pend", kind = EntryKind.MEAL,
        status = "pending", occurredAtMs = t("2026-12-30T22:53"),
        meal = MealKey.SNACK, glucose = 201.0, finalUnits = 1.0,
        dosePurpose = LogEntry.POST_MEAL_CORRECTION_PURPOSE,
        correctionForEntryKey = "dinner-117",
        pendingRemindAtMs = t("2026-12-30T23:08"),
    )

    private fun nightSnack(status: String = "injected",
        merged: Boolean = true, glucose: Double = 201.0) = LogEntry(
        id = "120", clientMutationId = "night-snack-120",
        kind = EntryKind.MEAL, status = status,
        occurredAtMs = t("2026-12-30T23:20"),
        meal = MealKey.SNACK, glucose = glucose,
        glucoseAgeMinutes = 27.0, foodUnits = 2.482,
        finalUnits = 6.0, actualUnits = 6.0,
        mergedCorrection = merged,
        items = listOf(EntryItem(name = "غلات")),
    )

    @Test fun tonightMergedSnackClosesPendingCorrection() {
        val entries = listOf(pendingCorrection(), nightSnack())
        assertNotNull(pendingCorrection().pendingClosedBy(entries))
        assertTrue(entries.openPendingMeals().isEmpty())
        /* No confirm alarm is wanted any more, so the stale
           sweep cancels the 23:08 notification. */
        val alarms = upcomingAlarms(
            t("2026-12-30T23:40"), AlarmSettings(), "11:00", 120,
            entries,
        )
        assertTrue(alarms.none { it.kind == "confirmInsulin" })
    }

    @Test fun pendingStaysOpenWithoutMergedInjection() {
        assertNull(pendingCorrection().pendingClosedBy(
            listOf(pendingCorrection())))
        assertNull(pendingCorrection().pendingClosedBy(
            listOf(pendingCorrection(), nightSnack(merged = false))))
        assertNull(pendingCorrection().pendingClosedBy(
            listOf(pendingCorrection(),
                nightSnack(status = "pending"))))
        assertNull(pendingCorrection().pendingClosedBy(
            listOf(pendingCorrection(), nightSnack(glucose = 180.0))))
        val alarms = upcomingAlarms(
            t("2026-12-30T23:40"), AlarmSettings(), "11:00", 120,
            listOf(pendingCorrection()),
        )
        assertTrue(alarms.any { it.kind == "confirmInsulin" })
    }

    @Test fun injectedCorrectionItselfClosesPending() {
        val done = pendingCorrection().copy(
            id = "done", clientMutationId = "done",
            status = "injected", actualUnits = 1.0,
            occurredAtMs = t("2026-12-30T23:00"),
        )
        assertNotNull(pendingCorrection().pendingClosedBy(
            listOf(pendingCorrection(), done)))
    }
}
