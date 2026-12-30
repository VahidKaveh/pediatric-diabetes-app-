package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Test43TodayGlucoseTest {
    private fun t(w: String) = tehranWallToMs(w)!!

    private fun glucose(id: String, w: String, v: Double, label: String = "") =
        LogEntry(id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
            status = "done", occurredAtMs = t(w), glucose = v, label = label)

    private fun meal(
        id: String, w: String, v: Double, label: String,
        measured: String? = null, ageMin: Double? = null,
        status: String = "injected",
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = status, occurredAtMs = t(w), meal = MealKey.SNACK,
        glucose = v, label = label,
        glucoseMeasuredAtMs = measured?.let { t(it) },
        glucoseAgeMinutes = ageMin,
        foodUnits = 2.0, actualUnits = 5.0, finalUnits = 5.0,
    )

    /* Exact 2026-12-30 server shape: pre-meal readings stored
       inside meal rows with a glucose age were hidden. */
    @Test fun todayShowsMealCarriedReadingsAtMeasuredTime() {
        val entries = listOf(
            glucose("105", "2026-12-30T03:00", 175.0, "۳ بامداد"),
            meal("106", "2026-12-30T10:10", 194.0, "صبحانه",
                measured = "2026-12-30T10:07", ageMin = 3.0),
            meal("108", "2026-12-30T12:19", 239.0, "میان‌وعده",
                measured = "2026-12-30T12:06", ageMin = 13.0),
            meal("109", "2026-12-30T13:23", 180.0, "ناهار",
                measured = "2026-12-30T13:10", ageMin = 13.0),
            glucose("110", "2026-12-30T15:29", 200.0, "دو ساعت بعد غذا"),
            meal("111", "2026-12-30T15:29", 200.0,
                "اصلاحی دو ساعت بعد ناهار",
                measured = "2026-12-30T15:29", ageMin = 0.0,
                status = "not_injected"),
            meal("112", "2026-12-30T15:39", 200.0, "میان‌وعده",
                measured = "2026-12-30T15:29", ageMin = 10.0),
            meal("115", "2026-12-30T18:49", 199.0, "میان‌وعده",
                measured = "2026-12-30T18:32", ageMin = 0.0),
            glucose("116", "2026-12-30T20:35", 225.0),
            meal("117", "2026-12-30T20:47", 225.0, "شام",
                measured = "2026-12-30T20:35", ageMin = 9.0),
        )
        val lines = todaySummary(entries, t("2026-12-30T21:52"))
            .glucoseLinesFa
        assertEquals(7, lines.size)
        assertTrue(lines[0].contains("۱۷۵"))
        assertTrue(lines[1].contains("۱۰:۰۷") && lines[1].contains("۱۹۴"))
        assertTrue(lines[2].contains("۱۲:۰۶") && lines[2].contains("۲۳۹"))
        assertTrue(lines[3].contains("۱۳:۱۰") && lines[3].contains("۱۸۰"))
        assertTrue(lines[4].contains("۱۵:۲۹") && lines[4].contains("۲۰۰"))
        assertTrue(lines[5].contains("۱۸:۳۲") && lines[5].contains("۱۹۹"))
        assertTrue(lines[6].contains("۲۰:۳۵") && lines[6].contains("۲۲۵"))
    }

    @Test fun reusedYesterdayReadingStaysOutOfToday() {
        val entries = listOf(
            meal("m", "2026-12-30T00:20", 210.0, "میان‌وعده",
                measured = "2026-12-29T23:50", ageMin = 30.0),
            glucose("g", "2026-12-30T09:00", 150.0),
        )
        val lines = todaySummary(entries, t("2026-12-30T12:00"))
            .glucoseLinesFa
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("۱۵۰"))
    }

    @Test fun contextReadingWithoutMeasuredTimeMakesNoLine() {
        val entries = listOf(
            meal("m", "2026-12-30T12:00", 210.0, "ناهار")
                .copy(glucoseContextOnly = true),
        )
        assertTrue(todaySummary(entries, t("2026-12-30T13:00"))
            .glucoseLinesFa.isEmpty())
    }

    @Test fun ageOnlyDerivesMeasuredTime() {
        val entries = listOf(
            meal("m", "2026-12-30T12:13", 210.0, "ناهار",
                ageMin = 13.0),
        )
        val lines = todaySummary(entries, t("2026-12-30T13:00"))
            .glucoseLinesFa
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("۱۲:۰۰"))
    }

    @Test fun sameValueFarApartBothShowAndPendingMealShows() {
        val entries = listOf(
            glucose("g1", "2026-12-30T09:00", 200.0),
            meal("m", "2026-12-30T12:10", 200.0, "ناهار",
                measured = "2026-12-30T12:00", ageMin = 10.0,
                status = "pending"),
        )
        assertEquals(2, todaySummary(entries, t("2026-12-30T13:00"))
            .glucoseLinesFa.size)
    }

    @Test fun crossMidnightTodayReadingStillShows() {
        /* Yesterday 23:55 standalone must not suppress today's
           00:05 meal-carried reading of the same value. */
        val entries = listOf(
            glucose("g", "2026-12-29T23:55", 100.0, "قبل خواب"),
            meal("m", "2026-12-30T00:15", 100.0, "میان‌وعده",
                measured = "2026-12-30T00:05", ageMin = 10.0),
        )
        val lines = todaySummary(entries, t("2026-12-30T09:00"))
            .glucoseLinesFa
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("۰۰:۰۵"))
    }

    @Test fun mealBetweenTwoStandaloneReadingsMergesOnlyOnce() {
        val entries = listOf(
            glucose("g1", "2026-12-30T09:00", 100.0),
            meal("m", "2026-12-30T09:12", 100.0, "صبحانه",
                measured = "2026-12-30T09:10", ageMin = 2.0),
            glucose("g2", "2026-12-30T09:19", 100.0),
        )
        assertEquals(2, todaySummary(entries, t("2026-12-30T12:00"))
            .glucoseLinesFa.size)
    }

    @Test fun lateSavedMealDedupesInMeasuredOrder() {
        /* Meal saved 09:40 carries the 09:00 reading; standalone
           09:15 same value is the same fingerstick, one line. */
        val entries = listOf(
            glucose("g", "2026-12-30T09:15", 100.0),
            meal("m", "2026-12-30T09:40", 100.0, "صبحانه",
                measured = "2026-12-30T09:00", ageMin = 40.0),
            meal("m2", "2026-12-30T09:45", 100.0, "میان‌وعده",
                measured = "2026-12-30T09:30", ageMin = 15.0),
        )
        val lines = todaySummary(entries, t("2026-12-30T12:00"))
            .glucoseLinesFa
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("۰۹:۱۵"))
    }

    @Test fun invalidGlucoseMakesNoLine() {
        val entries = listOf(
            glucose("g0", "2026-12-30T09:00", 0.0),
            glucose("g1", "2026-12-30T10:00", 150.0),
        )
        assertEquals(1, todaySummary(entries, t("2026-12-30T12:00"))
            .glucoseLinesFa.size)
    }
}
