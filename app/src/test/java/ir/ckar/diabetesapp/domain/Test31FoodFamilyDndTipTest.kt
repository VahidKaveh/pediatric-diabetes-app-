package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Test31FoodFamilyDndTipTest {

    @Test fun bypassSilentDndDefaultsOn() {
        assertTrue(AlarmSettings().bypassSilentDnd)
    }

    @Test fun readTipNeverReturnsSameDay() {
        val ctx = DailyTipContext(sickToday = true)
        val first = contextualTipIndexExcluding(0, ctx, emptySet())!!
        val second = contextualTipIndexExcluding(1, ctx, setOf(first))!!
        assertNotEquals(first, second)
        // Illness tip is the contextual priority.
        assertEquals(2, first)
    }

    @Test fun hypoContextWinsAndRotates() {
        val ctx = DailyTipContext(hadHypoRecently = true)
        val a = contextualTipIndexExcluding(0, ctx, emptySet())!!
        val b = contextualTipIndexExcluding(1, ctx, setOf(a))!!
        assertTrue(a in setOf(0, 1, 12))
        assertNotEquals(a, b)
    }

    @Test fun fallingGlucosePrioritizesHypoTip() {
        val idx = contextualTipIndexExcluding(
            0, DailyTipContext(glucoseFalling = true), emptySet())!!
        assertTrue(idx in setOf(0, 1, 12))
    }

    @Test fun allReadTodayShowsNothing() {
        assertNull(contextualTipIndexExcluding(
            0, DailyTipContext(), DAILY_TIPS_FA.indices.toSet()))
    }

    @Test fun advanceRecordsReadTipForDay() {
        val p = emptyEducationProgress(FamilyDeviceRole.MOTHER, "dev1")
        val next = advanceProfileDailyTip(
            p, 1000L, 500L, readTipIndex = 2, dayKey = "2026-01-13")
        assertEquals(setOf(2), next.tipReadIndices)
        assertEquals("2026-01-13", next.tipReadDayKey)
        val merged = mergeSingleEducationProgress(p, next)
        assertEquals(setOf(2), merged.tipReadIndices)
    }
}

class Test31EditPolicyReportTest {
    @org.junit.Test fun editPolicyWindows() {
        val now = 10_000_000_000L
        org.junit.Assert.assertEquals(EntryEditAccess.EASY,
            entryEditAccess(now - 3600_000L, now, true))
        org.junit.Assert.assertEquals(EntryEditAccess.MANAGER,
            entryEditAccess(now - 3 * 3600_000L, now, true))
        org.junit.Assert.assertEquals(
            EntryEditAccess.MANAGER_WITH_REASON,
            entryEditAccess(now - 26 * 3600_000L, now, false))
    }

    @org.junit.Test fun doctorTableAndFoodReport() {
        val base = java.time.Instant.parse("2026-01-12T06:00:00Z")
            .toEpochMilli() // 09:30 Tehran
        val logs = listOf(
            LogEntry(id = "b", kind = EntryKind.BASAL, status = "done",
                occurredAtMs = base + 3600_000L, basalUnits = 22.0),
            LogEntry(id = "m", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = base, meal = MealKey.BREAKFAST,
                glucose = 200.0, foodUnits = 2.0, actualUnits = 5.0,
                items = listOf(EntryItem(name = "نان"))),
            LogEntry(id = "g", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = base + 2 * 3600_000L, glucose = 160.0),
        )
        val rows = doctorReportRows(logs, base - 86400000L, base + 86400000L)
        org.junit.Assert.assertEquals(1, rows.size)
        org.junit.Assert.assertTrue(rows[0].insulinMorningFa.contains("ل"))
        org.junit.Assert.assertTrue(rows[0].glucoseMorningFa.contains("۲۰۰"))
        org.junit.Assert.assertTrue(
            foodReportLines(logs, base - 86400000L, base + 86400000L)
                .any { it.contains("نان") })
    }
}


class Test33DoctorTableTest {
    @org.junit.Test fun structuredCellsStaySeparate() {
        val base = java.time.Instant.parse("2026-01-12T06:00:00Z")
            .toEpochMilli() // 09:30 Tehran, breakfast
        val logs = listOf(
            LogEntry(id = "n3", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = base - 6 * 3600_000L - 1800_000L,
                glucose = 317.0), // 03:00 Tehran
            LogEntry(id = "b", kind = EntryKind.BASAL, status = "done",
                occurredAtMs = base + 3600_000L, basalUnits = 22.0),
            LogEntry(id = "m", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = base, meal = MealKey.BREAKFAST,
                glucose = 297.0, foodUnits = 3.5, actualUnits = 6.0,
                coefficient = 1.5,
                items = listOf(EntryItem(name = "نان جو"))),
            LogEntry(id = "g", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = base + 2 * 3600_000L, glucose = 210.0),
            LogEntry(id = "l", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = base + 3 * 3600_000L, meal = MealKey.LUNCH,
                glucose = 205.0, foodUnits = 2.0, actualUnits = 5.0),
            LogEntry(id = "c", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = base + 5 * 3600_000L, meal = MealKey.LUNCH,
                glucose = 260.0, actualUnits = 2.0,
                dosePurpose = "post_meal_correction"),
        )
        val rows = doctorTableRows(
            logs, base - 86400000L, base + 86400000L)
        org.junit.Assert.assertEquals(1, rows.size)
        val r = rows[0]
        // Every value in its own cell, in the doctor's columns.
        org.junit.Assert.assertEquals(22.0, r.basalMorning!!, 0.0)
        org.junit.Assert.assertEquals(6.0, r.rapidMorning!!, 0.0)
        org.junit.Assert.assertEquals(5.0, r.insulinNoonBefore!!, 0.0)
        org.junit.Assert.assertEquals(2.0, r.insulinNoonAfter!!, 0.0)
        org.junit.Assert.assertNull(r.insulinNightBefore)
        org.junit.Assert.assertTrue(listOf(297.0) == r.glucoseMorningBefore)
        org.junit.Assert.assertTrue(listOf(210.0) == r.glucoseMorningAfter)
        org.junit.Assert.assertTrue(listOf(205.0) == r.glucoseNoonBefore)
        org.junit.Assert.assertEquals(317.0, r.night3!!, 0.0)
        // Food report is separate and excludes the correction dose.
        val food = foodReportRows(logs, base - 86400000L, base + 86400000L)
        org.junit.Assert.assertEquals(2, food.size)
        org.junit.Assert.assertEquals(3.5, food[0].foodUnits!!, 0.0)
        org.junit.Assert.assertEquals(52.5, food[0].carbsG!!, 0.0)
        org.junit.Assert.assertEquals(1.5, food[0].coefficient!!, 0.0)
    }
}
