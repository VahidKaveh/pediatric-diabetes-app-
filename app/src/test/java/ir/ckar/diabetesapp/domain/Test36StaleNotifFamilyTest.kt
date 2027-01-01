package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** test36 synthetic: meal-carried reading clears late-fat check;
 *  own ALL family message is not incoming on sender phone. */
class Test36StaleNotifFamilyTest {
    private fun ms(iso: String) = java.time.Instant.parse(iso).toEpochMilli()

    @Test fun mealCarriedReadingClearsLateFatCheck() {
        val breakfast = LogEntry(
            id = "b", kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = ms("2026-01-05T06:06:00Z"), // 09:36 Tehran
            meal = MealKey.BREAKFAST, glucose = 120.0, foodUnits = 3.0,
            actualUnits = 5.0,
            fatProtein = FatProteinSnapshot(high = true, lateCheckMinutes = 210),
        )
        val lunch = LogEntry(
            id = "l", kind = EntryKind.MEAL, status = "injected",
            occurredAtMs = ms("2026-01-05T09:46:00Z"), // 13:16 Tehran
            meal = MealKey.LUNCH, glucose = 239.0,
            glucoseMeasuredAtMs = ms("2026-01-05T09:25:00Z"), // 12:55
            glucoseAgeMinutes = 21.0,
            foodUnits = 5.7, actualUnits = 9.0,
        )
        val now = ms("2026-01-05T10:28:00Z") // 13:58 Tehran
        val checks = checkAlarms(
            now, AlarmSettings(), 120, listOf(breakfast, lunch),
            fatProtein = FatProteinSettings(enabled = true, lateCheckEnabled = true),
        )
        assertFalse(checks.any { it.kind == CheckAlarmKind.LATE_FAT_PROTEIN })
    }

    @Test fun ownAllFamilyMessageNotIncoming() {
        val msg = FamilyMessage(
            id = "m1", targetRole = FamilyDeviceRole.ALL,
            bodyFa = "test", createdAtMs = 1000,
            senderDeviceId = "dev1",
        )
        assertEquals(
            null,
            nextUnreadMessageFor(
                listOf(msg), FamilyDeviceRole.FATHER, "dev1", true),
        )
    }
}

class Test36DoctorReportTest {
    private fun ms(iso: String) = java.time.Instant.parse(iso).toEpochMilli()
    @org.junit.Test fun mealCarriedInTableBedtimeOutsideWindowToNotes() {
        fun meal(id: String, at: String, key: MealKey, g: Double, measured: String, age: Double) =
            LogEntry(id = id, kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = ms(at), meal = key, glucose = g,
                glucoseMeasuredAtMs = ms(measured), glucoseAgeMinutes = age,
                foodUnits = 1.0, actualUnits = 3.0)
        val logs = listOf(
            meal("b", "2026-01-05T07:02:00Z", MealKey.BREAKFAST, 297.0, "2026-01-05T06:58:00Z", 4.0),
            LogEntry(id = "g1", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = ms("2026-01-05T09:05:00Z"), glucose = 316.0, label = "دو ساعت بعد غذا"),
            meal("l", "2026-01-05T09:15:00Z", MealKey.LUNCH, 316.0, "2026-01-05T09:05:00Z", 10.0),
            LogEntry(id = "g2", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = ms("2026-01-05T11:11:00Z"), glucose = 289.0, label = "دو ساعت بعد غذا"),
            meal("d", "2026-01-05T18:04:00Z", MealKey.DINNER, 244.0, "2026-01-05T17:40:00Z", 24.0),
            LogEntry(id = "g3", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = ms("2026-01-05T19:21:00Z"), glucose = 175.0, label = "قبل خواب"),
        )
        val r = doctorTableRows(logs, ms("2026-01-05T00:00:00Z"), ms("2026-01-06T00:00:00Z")).single()
        org.junit.Assert.assertTrue("row=$r",
            listOf(297.0) == r.glucoseMorningBefore)
        org.junit.Assert.assertTrue(listOf(316.0) == r.glucoseNoonBefore)
        org.junit.Assert.assertTrue(listOf(289.0) == r.glucoseNoonAfter)
        org.junit.Assert.assertTrue(listOf(244.0) == r.glucoseNightBefore)
        // S54-06: bedtime 77 min after dinner is outside the
        // 90..150 two-hour window; it lands in notes, not the
        // night-after cell.
        org.junit.Assert.assertTrue(r.glucoseNightAfter.isEmpty())
        org.junit.Assert.assertTrue(r.noteFa.contains("۱۷۵"))
    }
}
