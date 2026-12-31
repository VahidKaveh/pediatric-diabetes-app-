package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Test52ReportFixesTest {
    private fun ms(iso: String) =
        java.time.Instant.parse(iso).toEpochMilli()

    @Test fun duplicateFingerstickAndCorrectedNightValueOnce() {
        val logs = listOf(
            LogEntry(id = "g318", kind = EntryKind.GLUCOSE,
                status = "done",
                occurredAtMs = ms("2026-01-04T23:30:00Z"),
                glucose = 318.0, label = "۳ بامداد"),
            LogEntry(id = "c317", kind = EntryKind.MEAL,
                status = "injected",
                occurredAtMs = ms("2026-01-04T23:39:00Z"),
                meal = MealKey.SNACK, glucose = 317.0,
                glucoseMeasuredAtMs = ms("2026-01-04T23:30:00Z"),
                glucoseAgeMinutes = 9.0, foodUnits = 0.0,
                actualUnits = 3.0,
                dosePurpose = "standalone_correction",
                note = "تب دارد؛ جمع خام 2.505؛ تأیید وهاب؛ سرور"),
            LogEntry(id = "g239", kind = EntryKind.GLUCOSE,
                status = "done",
                occurredAtMs = ms("2026-01-05T12:03:00Z"),
                glucose = 239.0, label = "دو ساعت بعد غذا"),
            LogEntry(id = "corr", kind = EntryKind.MEAL,
                status = "injected",
                occurredAtMs = ms("2026-01-05T12:03:00Z"),
                meal = MealKey.LUNCH, glucose = 239.0,
                glucoseAgeMinutes = 0.0, foodUnits = 0.0,
                actualUnits = 1.0,
                label = "اصلاحی دو ساعت بعد ناهار",
                correctionForEntryKey = "lunch1"),
            LogEntry(id = "snack", kind = EntryKind.MEAL,
                status = "injected",
                occurredAtMs = ms("2026-01-05T12:38:00Z"),
                meal = MealKey.SNACK, glucose = 239.0,
                glucoseMeasuredAtMs = ms("2026-01-05T12:03:00Z"),
                glucoseAgeMinutes = 35.0, foodUnits = 1.27,
                actualUnits = 2.0),
        )
        val rows = doctorTableRows(
            logs, ms("2026-01-04T20:30:00Z"),
            ms("2026-01-05T20:30:00Z"))
        val night = rows.first().night3Readings
        assertEquals(listOf(317.0), night)
        val day = rows.last()
        val all = day.glucoseMorningBefore + day.glucoseMorningAfter +
            day.glucoseNoonBefore + day.glucoseNoonAfter +
            day.glucoseNightBefore + day.glucoseNightAfter
        assertEquals(1, all.count { it == 239.0 })
        assertTrue(!rows.first().noteFa.contains("وهاب"))
        assertTrue(!rows.first().noteFa.contains("جمع خام"))
        assertTrue(!rows.first().noteFa.contains("سرور"))
    }

    @Test fun hypoSummaryCountsGlucoseLowEpisode() {
        val logs = listOf(
            LogEntry(id = "low", kind = EntryKind.GLUCOSE,
                status = "done",
                occurredAtMs = ms("2026-01-04T23:40:00Z"),
                glucose = 64.0, label = "۳ بامداد"),
            LogEntry(id = "recheck", kind = EntryKind.GLUCOSE,
                status = "done",
                occurredAtMs = ms("2026-01-04T23:56:00Z"),
                glucose = 89.0, label = "۳ بامداد"),
        )
        val stats = rangeStats(
            logs, ms("2026-01-04T20:30:00Z"),
            ms("2026-01-05T20:30:00Z"))
        assertEquals(1, stats.hypoEvents)
        assertEquals(1, stats.lowReadings)
    }

    @Test fun correctionRowNotInFoodReport() {
        val logs = listOf(
            LogEntry(id = "corr", kind = EntryKind.MEAL,
                status = "not_injected",
                occurredAtMs = ms("2026-01-05T11:59:00Z"),
                meal = MealKey.LUNCH, glucose = 200.0,
                foodUnits = 0.0, finalUnits = 1.0,
                label = "اصلاحی دو ساعت بعد ناهار",
                correctionForEntryKey = "lunch1"),
            LogEntry(id = "snack", kind = EntryKind.MEAL,
                status = "injected",
                occurredAtMs = ms("2026-01-05T15:02:00Z"),
                meal = MealKey.SNACK, glucose = 199.0,
                foodUnits = 3.0, actualUnits = 7.0,
                coefficient = 2.0),
        )
        val food = foodReportRows(
            logs, ms("2026-01-04T20:30:00Z"),
            ms("2026-01-05T20:30:00Z"))
        assertEquals(1, food.size)
        assertEquals(2.0, food.single().coefficient!!, 0.0)
    }

    @Test fun snackReusingTwoHourReadingCountsOnce() {
        val logs = listOf(
            LogEntry(id = "g190", kind = EntryKind.GLUCOSE,
                status = "done",
                occurredAtMs = ms("2026-01-05T11:25:00Z"),
                glucose = 190.0, label = "دو ساعت بعد ناهار"),
            LogEntry(id = "sn1", kind = EntryKind.MEAL,
                status = "no_insulin",
                occurredAtMs = ms("2026-01-05T11:32:00Z"),
                meal = MealKey.SNACK, glucose = 190.0,
                foodUnits = 0.4),
            LogEntry(id = "sn2", kind = EntryKind.MEAL,
                status = "no_insulin",
                occurredAtMs = ms("2026-01-05T12:13:00Z"),
                meal = MealKey.SNACK, glucose = 190.0,
                glucoseAgeMinutes = 48.0, foodUnits = 0.4),
        )
        val rows = doctorTableRows(
            logs, ms("2026-01-04T20:30:00Z"),
            ms("2026-01-05T20:30:00Z"))
        val day = rows.last()
        val all = day.glucoseMorningBefore + day.glucoseMorningAfter +
            day.glucoseNoonBefore + day.glucoseNoonAfter +
            day.glucoseNightBefore + day.glucoseNightAfter
        assertEquals(1, all.count { it == 190.0 })
    }
}
