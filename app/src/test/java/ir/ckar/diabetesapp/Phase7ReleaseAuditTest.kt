package ir.ckar.diabetesapp

import ir.ckar.diabetesapp.domain.AlarmSettings
import ir.ckar.diabetesapp.domain.CheckAlarmKind
import ir.ckar.diabetesapp.domain.DEFAULT_PINNED_ROUTINE_EVENTS
import ir.ckar.diabetesapp.domain.EDUCATION_LESSONS_FA
import ir.ckar.diabetesapp.domain.EntryKind
import ir.ckar.diabetesapp.domain.FamilyDeviceRole
import ir.ckar.diabetesapp.domain.FamilyMessage
import ir.ckar.diabetesapp.domain.KETONE_NO_STRIP_DETAIL_FA
import ir.ckar.diabetesapp.domain.LogEntry
import ir.ckar.diabetesapp.domain.MealKey
import ir.ckar.diabetesapp.domain.RoutineEvent
import ir.ckar.diabetesapp.domain.RoutineSettings
import ir.ckar.diabetesapp.domain.checkAlarms
import ir.ckar.diabetesapp.domain.mergeFamilyMessages
import ir.ckar.diabetesapp.domain.nextUnreadMessageFor
import ir.ckar.diabetesapp.domain.resolveBasalTimeMs
import ir.ckar.diabetesapp.domain.resolveManualTimeMs
import ir.ckar.diabetesapp.domain.tehranParts
import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.platform.WidgetConfig
import ir.ckar.diabetesapp.platform.WidgetSnapshot
import ir.ckar.diabetesapp.platform.widgetGlucoseLineFa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 7 — Release candidate audit verification (synthetic data only):
 *  - Zero technical jargon across all mother-facing education lessons & ketone guidance
 *  - High glucose + ketone recheck alarm + sick-day urgent pacing
 *  - Three-device family messaging & read receipt union convergence
 *  - Manual time midnight wraparound & doctor-ordered basal default lock
 *  - Widget privacy defaults for both large and small layouts
 */
class Phase7ReleaseAuditTest {

    @Test
    fun allMotherEducationAndKetoneCopyAreJargonFree() {
        val forbidden = listOf("ضریب", "تیتراسیون", "اصلاحی مستقل", "همگام‌سازی", "CKAR")
        for (lesson in EDUCATION_LESSONS_FA) {
            for (word in forbidden) {
                assertFalse("Lesson ${lesson.id} title contains $word", lesson.titleFa.contains(word))
                assertFalse("Lesson ${lesson.id} body contains $word", lesson.bodyFa.contains(word))
                assertFalse("Lesson ${lesson.id} keyAction contains $word", lesson.keyActionFa.contains(word))
            }
        }
        for (word in forbidden) {
            assertFalse("Ketone guidance contains $word", KETONE_NO_STRIP_DETAIL_FA.contains(word))
        }
    }

    @Test
    fun sickDayKetoneHighProducesRecheckAlarmWithoutDroppingSafety() {
        val t0 = tehranWallToMs("2027-03-05T14:00")!!
        val entries = listOf(
            LogEntry(
                id = "sick-ketone-1",
                kind = EntryKind.GLUCOSE,
                occurredAtMs = t0,
                glucose = 285.0,
                sickDay = true,
                symptoms = listOf("fever"),
                ketoneResult = "moderate",
                status = "recorded",
            ),
        )
        val alarms = checkAlarms(
            nowMs = t0 + 10 * 60_000L,
            alarms = AlarmSettings(),
            twoHourMinutes = 120,
            entries = entries,
            ketoneThreshold = 250.0,
        )
        assertTrue(
            "Moderate ketone / sick high must keep a recheck alarm: $alarms",
            alarms.any {
                it.kind == CheckAlarmKind.KETONE_RECHECK ||
                    it.kind == CheckAlarmKind.SICK_RECHECK ||
                    it.kind == CheckAlarmKind.HIGH_RECHECK
            },
        )
    }

    @Test
    fun threeDeviceFamilyMessageReceiptsConvergeRegardlessOfOrder() {
        val sent = tehranWallToMs("2027-03-05T18:00")!!
        val base = FamilyMessage("rc-msg-1", FamilyDeviceRole.ALL, "چک قبل خواب یادت نرود.", sent)
        val motherState = base.markRead(FamilyDeviceRole.MOTHER, sent + 60_000L)
        val fatherState = base.markRead(FamilyDeviceRole.FATHER, sent + 120_000L)
        val childState = base.markRead(FamilyDeviceRole.CHILD, sent + 180_000L)

        val orderA = mergeFamilyMessages(
            mergeFamilyMessages(listOf(motherState), listOf(fatherState)),
            listOf(childState),
        ).first()
        val orderB = mergeFamilyMessages(
            mergeFamilyMessages(listOf(childState), listOf(motherState)),
            listOf(fatherState),
        ).first()

        assertEquals(orderA.readBy, orderB.readBy)
        assertNull(nextUnreadMessageFor(listOf(orderA), FamilyDeviceRole.MOTHER))
        assertNull(nextUnreadMessageFor(listOf(orderA), FamilyDeviceRole.FATHER))
        assertNull(nextUnreadMessageFor(listOf(orderA), FamilyDeviceRole.CHILD))
        assertTrue(orderA.receiptFa().contains("مادر"))
        assertTrue(orderA.receiptFa().contains("پدر"))
        assertTrue(orderA.receiptFa().contains("کودک"))
    }

    @Test
    fun manualTimeMidnightBoundaryAndBasalLockAreConsistent() {
        val justAfterMidnight = tehranWallToMs("2027-03-06T00:15")!!
        val resolvedPrevDay = resolveManualTimeMs("23:50", justAfterMidnight)
        assertNotNull(resolvedPrevDay)
        val parts = tehranParts(resolvedPrevDay!!)
        assertEquals(5, parts.day)
        assertEquals(23, parts.hour)
        assertEquals(50, parts.minute)

        val midday = tehranWallToMs("2027-03-06T12:40")!!
        val basalDefault = resolveBasalTimeMs("11:00", null, midday)
        val bParts = tehranParts(basalDefault)
        assertEquals(11, bParts.hour)
        assertEquals(0, bParts.minute)

        assertTrue(RoutineEvent.BASAL.wire in DEFAULT_PINNED_ROUTINE_EVENTS)
        assertTrue(RoutineEvent.BASAL.wire in RoutineSettings().pinnedEvents)
    }

    @Test
    fun widgetSnapshotPrivacyDefaultsOff() {
        val snap = WidgetSnapshot(
            dateFa = "جمعه ۱۵ اسفند ۱۴۰۵",
            nextStepTitleFa = "وقت ناهار است",
            nextStepDetailFa = "اول غذا را انتخاب کن.",
            lastGlucoseFa = "۱۳۴ — ساعت ۱۲:۰۰",
            nextBasalFa = "امروز ۱۱:۰۰",
            syncFa = "ذخیره شد",
        )
        val defaultLine = widgetGlucoseLineFa(snap, WidgetConfig())
        assertFalse(defaultLine.contains("۱۳۴"))
        assertTrue(defaultLine.contains("پنهان"))
        val optInLine = widgetGlucoseLineFa(snap, WidgetConfig(showLastGlucose = true))
        assertTrue(optInLine.contains("۱۳۴"))
    }

    @Test
    fun mealGuidanceCheckNeverBreaksOnEmptyHistory() {
        val t0 = tehranWallToMs("2027-03-06T13:00")!!
        val g = ir.ckar.diabetesapp.domain.computeMealGuidance(
            t0, MealKey.LUNCH, emptyList(), ir.ckar.diabetesapp.domain.DoseSettings(),
        )
        assertNull(g)
    }
}
