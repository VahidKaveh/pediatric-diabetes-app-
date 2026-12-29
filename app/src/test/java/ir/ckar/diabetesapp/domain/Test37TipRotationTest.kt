package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Test37TipRotationTest {

    @Test fun normalDayRotatesImportantTipsInOrder() {
        val read = mutableSetOf<Int>()
        val seen = mutableSetOf<Int>()
        var last: Int? = null
        val shown = mutableListOf<Int>()
        repeat(DAILY_TIPS_FA.size) {
            val idx = nextRotatingTipIndex(
                DailyTipContext(), read, seen, last)
            shown += idx
            read += idx; seen += idx; last = idx
        }
        assertEquals(DAILY_TIPS_FA.indices.toList(), shown)
        // Fresh cycle after all read: never repeats the last tip.
        val next = nextRotatingTipIndex(
            DailyTipContext(), read, seen, last)
        assertNotEquals(last, next)
        assertEquals(0, next)
    }

    @Test fun hypoSituationComesFirstThenRotates() {
        val ctx = DailyTipContext(
            hadHypoRecently = true, hadFoodToday = true)
        val first = nextRotatingTipIndex(ctx, emptySet(), emptySet(), null)
        assertTrue(first in setOf(0, 1))
        val second = nextRotatingTipIndex(
            ctx, setOf(first), setOf(first), first)
        assertNotEquals(first, second)
        assertTrue(second in setOf(0, 1, 12))
    }

    @Test fun reopeningRotatesPastShownTip() {
        var p = emptyEducationProgress(FamilyDeviceRole.FATHER, "dev1")
        val first = nextRotatingTipIndex(
            DailyTipContext(hadHypoRecently = true),
            p.tipReadIndices, p.tipCycleSeenIndices, p.tipLastShownIndex)
        // Shown, then app closed without «خواندم».
        p = markProfileTipShown(p, first, 1000L)
        val onReopen = nextRotatingTipIndex(
            DailyTipContext(hadHypoRecently = true),
            p.tipReadIndices, p.tipCycleSeenIndices, p.tipLastShownIndex)
        assertNotEquals(first, onReopen)
    }

    @Test fun readTipSkippedUntilCycleEnds() {
        var p = emptyEducationProgress(FamilyDeviceRole.MOTHER, "dev2")
        val ctx = DailyTipContext(sickToday = true)
        val first = nextRotatingTipIndex(
            ctx, p.tipReadIndices, p.tipCycleSeenIndices, null)
        p = markProfileTipShown(p, first, 1000L)
        p = advanceProfileDailyTip(
            p, 2000L, 2000L, readTipIndex = first,
            dayKey = "2026-01-13")
        val next = nextRotatingTipIndex(
            ctx, p.tipReadIndices, p.tipCycleSeenIndices,
            p.tipLastShownIndex)
        assertNotEquals(first, next)
        assertTrue(first in p.tipReadIndices)
        assertTrue(first in p.tipCycleSeenIndices)
        assertEquals(first, p.tipLastShownIndex)
    }

    @Test fun rotationStateSurvivesWireRoundTrip() {
        var p = emptyEducationProgress(FamilyDeviceRole.FATHER, "dev3")
        p = markProfileTipShown(p, 4, 1000L)
        p = advanceProfileDailyTip(
            p, 2000L, 2000L, readTipIndex = 4, dayKey = "2026-01-13")
        val back = personalEducationFromMap(
            p.profileKey, personalEducationToMap(p))!!
        assertEquals(setOf(4), back.tipReadIndices)
        assertEquals(setOf(4), back.tipCycleSeenIndices)
        assertEquals(4, back.tipLastShownIndex)
    }
}

class Test37DoctorReportTest {
    private fun ms(iso: String) = java.time.Instant.parse(iso).toEpochMilli()

    @org.junit.Test fun nightHypoRecheckSnackDoseAndCompactNotes() {
        val logs = listOf(
            LogEntry(id = "n", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = ms("2026-01-04T23:40:00Z"), // 03:10 Tehran
                glucose = 64.0, label = "۳ بامداد",
                note = "افت قند؛ نصف لیوان آب پرتقال و یک اوریو کوچک داده شد"),
            LogEntry(id = "h", kind = EntryKind.HYPO, status = "recorded",
                occurredAtMs = ms("2026-01-04T23:56:00Z"), // 03:26 Tehran
                glucose = 89.0, label = "بعد از درمان افت"),
            LogEntry(id = "b", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = ms("2026-01-05T06:06:00Z"),
                meal = MealKey.BREAKFAST, glucose = 127.0,
                foodUnits = 3.8, actualUnits = 7.0,
                note = "محاسبه: 3.8 × 1.7 = 6.5؛ گرد شد 7 واحد؛ entry 90؛ در سرور ثبت شد"),
            LogEntry(id = "s", kind = EntryKind.MEAL, status = "injected",
                occurredAtMs = ms("2026-01-05T08:17:00Z"), // 11:47 Tehran
                meal = MealKey.SNACK, glucose = 240.0,
                glucoseMeasuredAtMs = ms("2026-01-05T07:52:00Z"),
                foodUnits = 2.4, actualUnits = 6.0),
            LogEntry(id = "g", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = ms("2026-01-05T07:52:00Z"), // 11:22 Tehran
                glucose = 240.0, label = "دو ساعت بعد غذا"),
        )
        val r = doctorTableRows(
            logs, ms("2026-01-04T20:30:00Z"),
            ms("2026-01-05T20:30:00Z")).single()
        // 03:00 column carries the low and the recheck.
        assertEquals(listOf(64.0, 89.0), r.night3Readings)
        // Snack dose reaches the doctor compactly.
        assertTrue(r.noteFa.contains("میان‌وعده"))
        assertTrue(r.noteFa.contains("۶ واحد"))
        // Hypo treatment kept, raw calculation/internal text gone.
        assertTrue(r.noteFa.contains("آب پرتقال"))
        assertTrue(!r.noteFa.contains("محاسبه"))
        assertTrue(!r.noteFa.contains("entry"))
        assertTrue(!r.noteFa.contains("سرور"))
        assertTrue(r.noteFa.length <= 300)
        assertEquals(listOf("۰۳:۱۰", "۰۳:۲۶"), r.night3Values.map { it.timeFa })
        assertEquals(1, r.rapidMorningValues.size)
        assertEquals(7.0, r.rapidMorningValues[0].value, 0.0)
        // Same fingerstick is not duplicated.
        val all = r.glucoseMorningBefore + r.glucoseMorningAfter +
            r.glucoseNoonBefore + r.glucoseNoonAfter +
            r.glucoseNightBefore + r.glucoseNightAfter
        assertEquals(1, all.count { it == 240.0 })
    }
}
