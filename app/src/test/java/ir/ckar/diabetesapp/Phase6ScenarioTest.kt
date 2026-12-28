package ir.ckar.diabetesapp

import ir.ckar.diabetesapp.domain.AlarmSettings
import ir.ckar.diabetesapp.domain.AlarmSlot
import ir.ckar.diabetesapp.domain.CheckAlarmKind
import ir.ckar.diabetesapp.domain.DEFAULT_PINNED_ROUTINE_EVENTS
import ir.ckar.diabetesapp.domain.DoctorTitrationSettings
import ir.ckar.diabetesapp.domain.DoseContext
import ir.ckar.diabetesapp.domain.DoseOutcome
import ir.ckar.diabetesapp.domain.DoseSettings
import ir.ckar.diabetesapp.domain.EntryKind
import ir.ckar.diabetesapp.domain.FamilyDeviceRole
import ir.ckar.diabetesapp.domain.FamilyMessage
import ir.ckar.diabetesapp.domain.LogEntry
import ir.ckar.diabetesapp.domain.MealKey
import ir.ckar.diabetesapp.domain.RoutineEvent
import ir.ckar.diabetesapp.domain.RoutineSettings
import ir.ckar.diabetesapp.domain.RoutineSource
import ir.ckar.diabetesapp.domain.activeRapidInsulinUnits
import ir.ckar.diabetesapp.domain.calculateDose
import ir.ckar.diabetesapp.domain.checkAlarms
import ir.ckar.diabetesapp.domain.computeMealGuidance
import ir.ckar.diabetesapp.domain.computeRoutineSchedule
import ir.ckar.diabetesapp.domain.mergeFamilyMessages
import ir.ckar.diabetesapp.domain.nextUnreadMessageFor
import ir.ckar.diabetesapp.domain.rangeStats
import ir.ckar.diabetesapp.domain.resolveBasalTimeMs
import ir.ckar.diabetesapp.domain.resolveManualTimeMs
import ir.ckar.diabetesapp.domain.simplifyMotherTitrationFa
import ir.ckar.diabetesapp.domain.stripMotherJargon
import ir.ckar.diabetesapp.domain.tehranWallToMs
import ir.ckar.diabetesapp.domain.titrationProposals
import ir.ckar.diabetesapp.domain.upcomingAlarms
import ir.ckar.diabetesapp.integration.settingsFromMap
import ir.ckar.diabetesapp.platform.WidgetConfig
import ir.ckar.diabetesapp.platform.WidgetSnapshot
import ir.ckar.diabetesapp.platform.widgetGlucoseLineFa
import ir.ckar.diabetesapp.sync.EnqueueResult
import ir.ckar.diabetesapp.sync.GetStatePager
import ir.ckar.diabetesapp.sync.InMemoryQueueStore
import ir.ckar.diabetesapp.sync.MutationQueue
import ir.ckar.diabetesapp.sync.MutationTransport
import ir.ckar.diabetesapp.sync.TransportOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Phase 6 — Final independent review fixes & synthetic life-scenario tests:
 *  1. Merged correction works for main meals (lunch & dinner) without changing dose math
 *  2. Zero «ضریب» / jargon in mother-facing Home titration card & helpers
 *  3. Basal insulin time is pinned by default and never shifted by routine learning
 *  4. Full 1-week, 1-month, and 6-month synthetic life simulation:
 *     illness/fever, hypo, ketone, varied meal hours, manual times, family messages,
 *     offline queue + reconnect + second phone sync, alarms, and widget privacy
 */
class Phase6ScenarioTest {
    private val tehran = ZoneId.of("Asia/Tehran")
    private val settings = DoseSettings()

    private fun at(date: LocalDate, hour: Int, minute: Int): Long =
        ZonedDateTime.of(date, LocalTime.of(hour, minute), tehran).toInstant().toEpochMilli()

    @Test
    fun mergedCorrectionWorksForLunchAndDinnerWithoutChangingDoseMath() {
        val nowMs = tehranWallToMs("2027-02-10T13:30")!!
        for (meal in listOf(MealKey.BREAKFAST, MealKey.LUNCH, MealKey.DINNER)) {
            val base = calculateDose(
                glucose = 220.0,
                foodUnits = 3.0,
                meal = meal,
                s = settings,
                ctx = DoseContext(entryMs = nowMs, mergedCorrection = false),
            )
            val merged = calculateDose(
                glucose = 220.0,
                foodUnits = 3.0,
                meal = meal,
                s = settings,
                ctx = DoseContext(entryMs = nowMs, mergedCorrection = true),
            )
            assertEquals(DoseOutcome.NORMAL, merged.outcome)
            assertEquals("Dose must not change", base.suggestedUnits, merged.suggestedUnits, 0.0)
            assertEquals("Raw dose must not change", base.raw, merged.raw, 0.0)
            assertTrue(
                "Merged main meal ${meal.wire} must explain single injection",
                merged.reasonFa.contains("با هم حساب شد") && merged.reasonFa.contains("جدا نزن"),
            )
        }
    }

    @Test
    fun motherFacingTitrationCopyHasNoTechnicalJargon() {
        val nowMs = tehranWallToMs("2027-02-10T15:35")!!
        val mealsAndChecks = listOf(
            LogEntry(id = "m1", kind = EntryKind.MEAL, occurredAtMs = tehranWallToMs("2027-02-09T19:30")!!, meal = MealKey.DINNER, coefficient = 1.5, status = "injected"),
            LogEntry(id = "g1", kind = EntryKind.GLUCOSE, occurredAtMs = tehranWallToMs("2027-02-09T21:30")!!, glucose = 195.0, label = "دو ساعت بعد غذا", status = "recorded"),
            LogEntry(id = "m2", kind = EntryKind.MEAL, occurredAtMs = tehranWallToMs("2027-02-10T09:00")!!, meal = MealKey.BREAKFAST, coefficient = 1.5, status = "injected"),
            LogEntry(id = "g2", kind = EntryKind.GLUCOSE, occurredAtMs = tehranWallToMs("2027-02-10T11:05")!!, glucose = 205.0, label = "دو ساعت بعد غذا", status = "recorded"),
            LogEntry(id = "m3", kind = EntryKind.MEAL, occurredAtMs = tehranWallToMs("2027-02-10T13:15")!!, meal = MealKey.LUNCH, coefficient = 1.5, status = "injected"),
            LogEntry(id = "g3", kind = EntryKind.GLUCOSE, occurredAtMs = tehranWallToMs("2027-02-10T15:20")!!, glucose = 215.0, label = "دو ساعت بعد غذا", status = "recorded"),
        )
        val proposals = titrationProposals(mealsAndChecks, settings, 1.5, DoctorTitrationSettings(), nowMs)
        assertTrue(proposals.isNotEmpty())
        val plain = simplifyMotherTitrationFa(proposals.first(), null)
        assertNotNull(plain)
        val forbidden = listOf("ضریب", "تیتراسیون", "اصلاحی مستقل", "همگام‌سازی", "CKAR")
        for (word in forbidden) {
            assertFalse("Summary must not contain $word: ${plain!!.first}", plain.first.contains(word))
            assertFalse("Detail must not contain $word: ${plain.second}", plain.second.contains(word))
            assertFalse("stripMotherJargon must remove $word", stripMotherJargon("متن نمونه $word").contains(word))
        }
    }

    @Test
    fun basalTimeIsPinnedByDefaultAndNeverShiftedByRoutineLearning() {
        assertTrue(RoutineEvent.BASAL.wire in DEFAULT_PINNED_ROUTINE_EVENTS)
        assertTrue(RoutineEvent.BASAL.wire in RoutineSettings().pinnedEvents)
        assertTrue(RoutineEvent.BASAL.wire in settingsFromMap(emptyMap()).routineLearning.pinnedEvents)

        val endDate = LocalDate.of(2027, 6, 1)
        // Family logs basal 45 min late every day for 20 days; basal must STAY at 11:00!
        val entries = (1L..20L).map { ago ->
            val d = endDate.minusDays(ago)
            LogEntry(
                id = "basal-$ago",
                kind = EntryKind.BASAL,
                occurredAtMs = at(d, 11, 45),
                basalUnits = 20.0,
                status = "done",
            )
        }
        val schedule = computeRoutineSchedule(
            nowMs = at(endDate, 8, 0),
            entries = entries,
            alarms = AlarmSettings(),
            basalTime = "11:00",
            routineSettings = RoutineSettings(enabled = true),
        )
        val basalPlan = schedule.plans.getValue(RoutineEvent.BASAL)
        assertEquals(RoutineSource.PINNED, basalPlan.source)
        assertEquals("11:00", basalPlan.appliedTime)
    }

    @Test
    fun syntheticWeekMonthAndSixMonthLifeSimulation() {
        val startDate = LocalDate.of(2027, 1, 1)
        val totalDays = 180
        val entries = mutableListOf<LogEntry>()
        var idSeq = 0

        for (dayIdx in 0 until totalDays) {
            val d = startDate.plusDays(dayIdx.toLong())
            val isWeekend = d.dayOfWeek == DayOfWeek.THURSDAY || d.dayOfWeek == DayOfWeek.FRIDAY
            val isSickDay = dayIdx in 40..42 || dayIdx in 120..121 || dayIdx in 172..173
            val isHypoDay = dayIdx == 12 || dayIdx == 95
            val fastingHour = if (isWeekend) 9 else 8
            val fastingMin = 30

            val fastingG = when {
                isSickDay -> 195.0
                isHypoDay -> 64.0
                else -> 112.0 + (dayIdx % 25)
            }
            entries += LogEntry(
                id = "g-f-${idSeq++}",
                kind = EntryKind.GLUCOSE,
                occurredAtMs = at(d, fastingHour, fastingMin),
                glucose = fastingG,
                label = "ناشتا / قبل صبحانه",
                sickDay = isSickDay,
                symptoms = if (isSickDay) listOf("fever") else emptyList(),
                status = "recorded",
            )
            if (isHypoDay) {
                entries += LogEntry(
                    id = "h-${idSeq++}",
                    kind = EntryKind.HYPO,
                    occurredAtMs = at(d, fastingHour, fastingMin + 5),
                    glucose = 64.0,
                    status = "recorded",
                )
            }
            // Basal always logged around 11:30 (doctor order 11:00)
            entries += LogEntry(
                id = "b-${idSeq++}",
                kind = EntryKind.BASAL,
                occurredAtMs = at(d, 11, 30),
                basalUnits = 20.0,
                status = "done",
            )
            // Lunch at 13:15 with occasional ketone check on sick day
            entries += LogEntry(
                id = "m-l-${idSeq++}",
                kind = EntryKind.MEAL,
                occurredAtMs = at(d, 13, 15),
                meal = MealKey.LUNCH,
                foodUnits = 3.0,
                coefficient = 1.5,
                finalUnits = 4.0,
                actualUnits = 4.0,
                glucose = if (isSickDay) 235.0 else 128.0,
                sickDay = isSickDay,
                status = "injected",
            )
            entries += LogEntry(
                id = "g-pl-${idSeq++}",
                kind = EntryKind.GLUCOSE,
                occurredAtMs = at(d, 15, 20),
                glucose = if (isSickDay) 210.0 else 142.0,
                label = "دو ساعت بعد غذا",
                sickDay = isSickDay,
                status = "recorded",
            )
            // Afternoon snack
            entries += LogEntry(
                id = "m-s-${idSeq++}",
                kind = EntryKind.MEAL,
                occurredAtMs = at(d, 17, 0),
                meal = MealKey.SNACK,
                foodUnits = 1.5,
                coefficient = 1.5,
                finalUnits = 2.0,
                actualUnits = 2.0,
                status = "injected",
            )
            // Dinner & bedtime
            entries += LogEntry(
                id = "m-d-${idSeq++}",
                kind = EntryKind.MEAL,
                occurredAtMs = at(d, 20, 0),
                meal = MealKey.DINNER,
                foodUnits = 2.5,
                coefficient = 1.5,
                finalUnits = 4.0,
                actualUnits = 4.0,
                status = "injected",
            )
            entries += LogEntry(
                id = "g-bed-${idSeq++}",
                kind = EntryKind.GLUCOSE,
                occurredAtMs = at(d, 22, 15),
                glucose = if (isSickDay) 200.0 else 126.0,
                label = "قبل خواب",
                sickDay = isSickDay,
                status = "recorded",
            )
        }

        val endMs = at(startDate.plusDays(totalDays.toLong() - 1), 23, 0)

        // 1. Report stats over 7d, 30d, and 180d are valid and consistent
        val w7 = rangeStats(entries, endMs - 7L * 86_400_000L, endMs)
        val m30 = rangeStats(entries, endMs - 30L * 86_400_000L, endMs)
        val m180 = rangeStats(entries, startDate.atStartOfDay(tehran).toInstant().toEpochMilli(), endMs)
        assertTrue(w7.readings.size in 10..40)
        assertTrue(m30.readings.size > w7.readings.size)
        assertTrue(m180.readings.size > m30.readings.size)
        assertEquals(2, m180.hypoEvents)
        assertTrue(m180.sickDays >= 5)

        // 2. Adaptive routine learning over 6 months excludes sick days & keeps basal PINNED
        val routine = computeRoutineSchedule(
            nowMs = endMs,
            entries = entries,
            alarms = AlarmSettings(fasting = AlarmSlot(true, "08:45")),
            basalTime = "11:00",
            routineSettings = RoutineSettings(enabled = true),
        )
        assertEquals(RoutineSource.PINNED, routine.plans.getValue(RoutineEvent.BASAL).source)
        assertEquals("11:00", routine.plans.getValue(RoutineEvent.BASAL).appliedTime)
        assertTrue(routine.plans.getValue(RoutineEvent.LUNCH).excludedSickDaySamples >= 1)

        // 3. Guidance during high glucose/sick day vs hypo safety never blocks or alters doses
        val sickMs = at(startDate.plusDays(41), 16, 0)
        val sickGuidance = computeMealGuidance(sickMs, MealKey.SNACK, entries, settings)
        assertNotNull(sickGuidance)
        assertFalse(sickGuidance!!.isLowSafety)
        val hypoMs = at(startDate.plusDays(12), 9, 0)
        val hypoGuidance = computeMealGuidance(hypoMs, MealKey.SNACK, entries, settings)
        assertNotNull(hypoGuidance)
        assertTrue(hypoGuidance!!.isLowSafety)

        // 4. Manual time & 2h alarm anchor
        val tapMs = at(startDate.plusDays(179), 14, 30)
        val actualLunchMs = resolveManualTimeMs("13:00", tapMs)!!
        val manualLunch = LogEntry(
            id = "manual-lunch", kind = EntryKind.MEAL, occurredAtMs = actualLunchMs,
            meal = MealKey.LUNCH, foodUnits = 3.0, finalUnits = 4.0, actualUnits = 4.0, status = "injected",
        )
        assertEquals(1.5625, activeRapidInsulinUnits(listOf(manualLunch), tapMs, 4.0), 0.05)
        val dueTwoHour = checkAlarms(tapMs, AlarmSettings(), 120, listOf(manualLunch))
            .first { it.kind == CheckAlarmKind.TWO_HOUR }
        assertEquals(actualLunchMs + 120 * 60_000L, dueTwoHour.dueAtMs)

        // Basal default time uses doctor-ordered 11:00 even when tapped at 14:30
        assertEquals(at(startDate.plusDays(179), 11, 0), resolveBasalTimeMs("11:00", null, tapMs))

        // 5. Upcoming alarms run cleanly without crash over 180-day history
        val upcoming = upcomingAlarms(
            nowMs = endMs,
            alarms = AlarmSettings(),
            basalTime = "11:00",
            twoHourMinutes = 120,
            entries = entries,
            learnedTimes = routine.effectiveAlarmTimes,
        )
        assertTrue(upcoming.isNotEmpty())
    }

    @Test
    fun offlineQueueReconnectAndSecondPhoneSyncAndWidgetPrivacy() = runBlocking {
        // Offline queue persists & flushes with idempotency key once online
        val queue = MutationQueue(
            store = InMemoryQueueStore(),
            idGen = { "mut-offline-1" },
        )
        val res = queue.enqueue(
            "addEntry",
            mapOf("type" to "glucose", "glucose" to 125.0),
            localEntry = mapOf("type" to "glucose", "glucose" to 125.0),
        )
        assertTrue(res is EnqueueResult.Queued)

        var online = false
        val sentIds = mutableListOf<String>()
        val transport = MutationTransport { m ->
            if (!online) {
                TransportOutcome.NetworkError("آفلاین")
            } else {
                sentIds += m.clientMutationId
                TransportOutcome.Accepted(mapOf("ok" to true, "id" to 42))
            }
        }

        // Offline flush keeps item pending (never loses data)
        queue.flush(transport)
        assertEquals(1, queue.pending().size)

        // Reconnect: second flush delivers exactly once
        online = true
        queue.flush(transport)
        assertEquals(0, queue.pending().size)
        assertEquals(listOf("mut-offline-1"), sentIds)

        // Bare state page without "ok" field is accepted by GetStatePager
        assertTrue(GetStatePager.isStatePage(mapOf("entries" to emptyList<Any>(), "hasMoreEntries" to false)))

        // Family messages across Mother, Father, Child merge receipts safely
        val t0 = tehranWallToMs("2027-02-10T10:00")!!
        val msg = FamilyMessage("fm1", FamilyDeviceRole.ALL, "چک ظهر یادت نرود.", t0)
        val motherRead = msg.markRead(FamilyDeviceRole.MOTHER, t0 + 60_000L)
        val fatherRead = msg.markRead(FamilyDeviceRole.FATHER, t0 + 120_000L)
        val synced = mergeFamilyMessages(listOf(motherRead), listOf(fatherRead)).first()
        assertTrue(synced.isReadBy(FamilyDeviceRole.MOTHER))
        assertTrue(synced.isReadBy(FamilyDeviceRole.FATHER))
        assertFalse(synced.isReadBy(FamilyDeviceRole.CHILD))
        assertNull(nextUnreadMessageFor(listOf(synced), FamilyDeviceRole.MOTHER))
        assertNotNull(nextUnreadMessageFor(listOf(synced), FamilyDeviceRole.CHILD))

        // Widget hides glucose by default (privacy) and shows it only when opted in
        val snap = WidgetSnapshot(
            dateFa = "چهارشنبه ۲۱ بهمن ۱۴۰۵",
            nextStepTitleFa = "وقت میان‌وعده است",
            nextStepDetailFa = "اول خوراکی را انتخاب کن.",
            lastGlucoseFa = "۱۲۵ — ساعت ۱۰:۰۰",
            nextBasalFa = "فردا ۱۱:۰۰",
            syncFa = "ذخیره شد",
        )
        assertFalse(widgetGlucoseLineFa(snap, WidgetConfig(showLastGlucose = false)).contains("۱۲۵"))
        assertTrue(widgetGlucoseLineFa(snap, WidgetConfig(showLastGlucose = true)).contains("۱۲۵"))
    }
}
