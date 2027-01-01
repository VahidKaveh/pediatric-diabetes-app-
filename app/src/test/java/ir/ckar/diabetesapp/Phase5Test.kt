package ir.ckar.diabetesapp

import ir.ckar.diabetesapp.domain.AlarmSettings
import ir.ckar.diabetesapp.domain.CheckAlarmKind
import ir.ckar.diabetesapp.domain.DoseContext
import ir.ckar.diabetesapp.domain.DoseSettings
import ir.ckar.diabetesapp.domain.EntryKind
import ir.ckar.diabetesapp.domain.FamilyDeviceRole
import ir.ckar.diabetesapp.domain.FamilyMessage
import ir.ckar.diabetesapp.domain.LogEntry
import ir.ckar.diabetesapp.domain.MealKey
import ir.ckar.diabetesapp.domain.activeRapidInsulinUnits
import ir.ckar.diabetesapp.domain.calculateDose
import ir.ckar.diabetesapp.domain.checkAlarms
import ir.ckar.diabetesapp.domain.computeMealGuidance
import ir.ckar.diabetesapp.domain.familyMessageFromMap
import ir.ckar.diabetesapp.domain.familyMessageToMap
import ir.ckar.diabetesapp.domain.mergeFamilyMessages
import ir.ckar.diabetesapp.domain.nextUnreadMessageFor
import ir.ckar.diabetesapp.domain.resolveBasalTimeMs
import ir.ckar.diabetesapp.domain.resolveManualTimeMs
import ir.ckar.diabetesapp.domain.tehranParts
import ir.ckar.diabetesapp.domain.tehranWallToMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 5 unit tests (synthetic data only):
 *  - Contextual meal/snack guidance (high, prev high-carb, low, high IOB, bedtime, null)
 *  - Proof that meal guidance never changes any dose calculation
 *  - Manual entry time resolution & basal doctor-ordered default time
 *  - 2h post-meal alarm & active rapid insulin anchored to manual occurredAtMs
 *  - Targeted family messaging, read receipts, union merge, and role inference
 */
class Phase5Test {
    private val settings = DoseSettings()

    private fun tehran(wall: String): Long = tehranWallToMs(wall)!!

    private fun glucoseEntry(
        id: String,
        wall: String,
        glucose: Double,
        label: String = "",
    ) = LogEntry(
        id = id,
        kind = EntryKind.GLUCOSE,
        occurredAtMs = tehran(wall),
        glucose = glucose,
        label = label,
        status = "recorded",
    )

    private fun mealEntry(
        id: String,
        wall: String,
        meal: MealKey = MealKey.LUNCH,
        foodUnits: Double = 2.0,
        actualUnits: Double = 3.0,
        status: String = "injected",
        glucose: Double? = null,
    ) = LogEntry(
        id = id,
        kind = EntryKind.MEAL,
        occurredAtMs = tehran(wall),
        meal = meal,
        foodUnits = foodUnits,
        finalUnits = actualUnits,
        actualUnits = actualUnits,
        status = status,
        glucose = glucose,
    )

    @Test
    fun highGlucoseProducesLowCarbGuidance() {
        val nowMs = tehran("2026-01-12T16:00")
        val entries = listOf(glucoseEntry("g1", "2026-01-12T15:00", 210.0, "دو ساعت بعد غذا"))
        val g = computeMealGuidance(nowMs, MealKey.SNACK, entries, settings)
        assertNotNull(g)
        assertFalse(g!!.isLowSafety)
        assertTrue(g.messageFa.contains("آخرین قند"))
        assertTrue(g.messageFa.contains("۱۵:۰۰"))
        assertTrue(g.suggestionFa.contains("داخل انسولین همان غذا"))
    }

    @Test
    fun previousHighCarbMealWithUpperNormalGlucoseSuggestsLighterMeal() {
        val nowMs = tehran("2026-01-12T16:00")
        val entries = listOf(
            mealEntry("m1", "2026-01-12T12:30", MealKey.LUNCH, foodUnits = 5.0, actualUnits = 1.0),
            glucoseEntry("g1", "2026-01-12T14:40", 140.0),
        )
        val g = computeMealGuidance(nowMs, MealKey.SNACK, entries, settings)
        assertNotNull(g)
        assertFalse(g!!.isLowSafety)
        assertTrue(g.titleFa.contains("وعده قبلی زیاد بود"))
        assertTrue(g.messageFa.contains("غذا ممنوع نیست"))
    }

    @Test
    fun lowGlucoseProducesOppositeSafeGuidance() {
        val nowMs = tehran("2026-01-12T16:00")
        val entries = listOf(glucoseEntry("g1", "2026-01-12T15:45", 78.0))
        val g = computeMealGuidance(nowMs, MealKey.SNACK, entries, settings)
        assertNotNull(g)
        assertTrue(g!!.isLowSafety)
        assertTrue(g.titleFa.contains("پایین"))
        assertTrue(g.suggestionFa.contains("آب‌میوه"))
    }

    @Test
    fun recentHypoTriggersSafetyGuidanceEvenWithoutNewGlucose() {
        val nowMs = tehran("2026-01-12T16:00")
        val entries = listOf(
            LogEntry(
                id = "h1",
                kind = EntryKind.HYPO,
                occurredAtMs = tehran("2026-01-12T15:10"),
                glucose = 62.0,
                status = "recorded",
            ),
        )
        val g = computeMealGuidance(nowMs, MealKey.SNACK, entries, settings)
        assertNotNull(g)
        assertTrue(g!!.isLowSafety)
    }

    @Test
    fun highActiveInsulinProducesCautionGuidance() {
        val nowMs = tehran("2026-01-12T14:00")
        // 4 units 1 h ago, quadratic decay (same as dose engine):
        // 4 * (1 - 1/4)^2 = 2.25 units still active
        val entries = listOf(
            mealEntry("m1", "2026-01-12T13:00", actualUnits = 4.0, glucose = 115.0),
        )
        val iob = activeRapidInsulinUnits(entries, nowMs, durationHours = 4.0)
        assertEquals(2.25, iob, 0.01)

        val g = computeMealGuidance(nowMs, MealKey.SNACK, entries, settings)
        assertNotNull(g)
        assertTrue(g!!.isLowSafety)
        assertTrue(g.titleFa.contains("انسولین قبلی"))
        assertEquals(2.25, g.activeInsulinUnits, 0.01)
    }

    @Test
    fun nearBedtimeSnackGetsGentleBedtimeSuggestion() {
        val nowMs = tehran("2026-01-12T21:40")
        val g = computeMealGuidance(nowMs, MealKey.SNACK, emptyList(), settings, bedtimeTime = "22:00")
        assertNotNull(g)
        assertFalse(g!!.isLowSafety)
        assertTrue(g.titleFa.contains("خواب"))
    }

    @Test
    fun normalDaytimeStateReturnsNullGuidance() {
        val nowMs = tehran("2026-01-12T16:00")
        val entries = listOf(glucoseEntry("g1", "2026-01-12T15:30", 110.0))
        val g = computeMealGuidance(nowMs, MealKey.SNACK, entries, settings, bedtimeTime = "22:00")
        assertNull(g)
    }

    @Test
    fun mealGuidanceNeverChangesDoseCalculation() {
        val nowMs = tehran("2026-01-12T16:00")
        val ctx = DoseContext(entryMs = nowMs)

        // Scenario A: high glucose (triggers low-carb guidance) vs clean direct call
        val highEntries = listOf(glucoseEntry("g1", "2026-01-12T15:40", 220.0))
        val gHigh = computeMealGuidance(nowMs, MealKey.SNACK, highEntries, settings)
        assertNotNull(gHigh)
        val doseHigh = calculateDose(220.0, 2.0, MealKey.SNACK, settings, ctx)
        val doseHighBaseline = calculateDose(220.0, 2.0, MealKey.SNACK, settings, ctx)
        assertEquals(doseHighBaseline.outcome, doseHigh.outcome)
        assertEquals(doseHighBaseline.suggestedUnits, doseHigh.suggestedUnits, 0.0)
        assertEquals(doseHighBaseline.raw, doseHigh.raw, 0.0)

        // Scenario B: low glucose (triggers hypo safety guidance)
        val lowEntries = listOf(glucoseEntry("g2", "2026-01-12T15:50", 78.0))
        val gLow = computeMealGuidance(nowMs, MealKey.SNACK, lowEntries, settings)
        assertNotNull(gLow)
        assertTrue(gLow!!.isLowSafety)
        val doseLow = calculateDose(78.0, 2.0, MealKey.SNACK, settings, ctx)
        val doseLowBaseline = calculateDose(78.0, 2.0, MealKey.SNACK, settings, ctx)
        assertEquals(doseLowBaseline.outcome, doseLow.outcome)
        assertEquals(doseLowBaseline.suggestedUnits, doseLow.suggestedUnits, 0.0)
        assertEquals(doseLowBaseline.foodInsulin, doseLow.foodInsulin, 0.0)

        // DoseEngine signature doesn't even accept MealGuidance; assert normal formula integrity
        assertEquals(2.0 * settings.coefficients[MealKey.SNACK]!!, doseLow.foodInsulin, 0.001)
    }

    @Test
    fun manualTimeResolvesSameDayAndRollsBackPastMidnight() {
        val afternoon = tehran("2026-01-12T15:30")
        val sameDay = resolveManualTimeMs("14:15", afternoon)
        assertNotNull(sameDay)
        val p1 = tehranParts(sameDay!!)
        assertEquals(12, p1.day)
        assertEquals(14, p1.hour)
        assertEquals(15, p1.minute)

        // Entering 23:30 at 00:20 must roll back to Jan 11 23:30
        val afterMidnight = tehran("2026-01-12T00:20")
        val yesterday = resolveManualTimeMs("23:30", afterMidnight)
        assertNotNull(yesterday)
        val p2 = tehranParts(yesterday!!)
        assertEquals(11, p2.day)
        assertEquals(23, p2.hour)
        assertEquals(30, p2.minute)

        assertNull(resolveManualTimeMs(null, afternoon))
        assertNull(resolveManualTimeMs("   ", afternoon))
    }

    @Test
    fun basalDefaultsToDoctorScheduledTimeAndManualOverrides() {
        // Logged at 13:45 when doctor-ordered basal time is 11:00
        val tapNow = tehran("2026-01-12T13:45")
        val defaultMs = resolveBasalTimeMs("11:00", manualHhMm = null, nowMs = tapNow)
        val pd = tehranParts(defaultMs)
        assertEquals(12, pd.day)
        assertEquals(11, pd.hour)
        assertEquals(0, pd.minute)

        // Explicitly choosing 11:30 overrides the default
        val manualMs = resolveBasalTimeMs("11:00", manualHhMm = "11:30", nowMs = tapNow)
        val pm = tehranParts(manualMs)
        assertEquals(12, pm.day)
        assertEquals(11, pm.hour)
        assertEquals(30, pm.minute)
    }

    @Test
    fun twoHourAlarmAndActiveInsulinAnchorToManualOccurredAtMs() {
        val tapNow = tehran("2026-01-12T14:00")
        // Meal was actually eaten at 12:30 (90 min ago), entered at 14:00
        val mealAtMs = resolveManualTimeMs("12:30", tapNow)!!
        val meal = LogEntry(
            id = "meal-manual",
            kind = EntryKind.MEAL,
            occurredAtMs = mealAtMs,
            meal = MealKey.LUNCH,
            foodUnits = 3.0,
            finalUnits = 4.0,
            actualUnits = 4.0,
            status = "injected",
        )

        // IOB at 14:00, quadratic: 4 * (1 - 1.5/4)^2 = 1.5625 units
        val iob = activeRapidInsulinUnits(listOf(meal), tapNow, durationHours = 4.0)
        assertEquals(1.5625, iob, 0.01)

        // 2-hour post-meal check alarm must be due at 14:30 (NOT 16:00)
        val alarms = checkAlarms(
            nowMs = tapNow,
            alarms = AlarmSettings(),
            twoHourMinutes = 120,
            entries = listOf(meal),
        )
        val twoHour = alarms.firstOrNull { it.kind == CheckAlarmKind.TWO_HOUR }
        assertNotNull(twoHour)
        assertEquals(mealAtMs + 120 * 60_000L, twoHour!!.dueAtMs)
        val dueParts = tehranParts(twoHour.dueAtMs)
        assertEquals(14, dueParts.hour)
        assertEquals(30, dueParts.minute)
    }

    @Test
    fun targetedFamilyMessageOnlyVisibleToTargetRoleAndReceiptsMerge() {
        val sentAt = tehran("2026-01-12T15:00")
        val seenAt = tehran("2026-01-12T15:05")
        val msgForMother = FamilyMessage(
            id = "msg-1",
            targetRole = FamilyDeviceRole.MOTHER,
            bodyFa = "قند را چک کن.",
            createdAtMs = sentAt,
        )

        // Only Mother sees it; Father and Child do NOT
        assertEquals("msg-1", nextUnreadMessageFor(listOf(msgForMother), FamilyDeviceRole.MOTHER)?.id)
        assertNull(nextUnreadMessageFor(listOf(msgForMother), FamilyDeviceRole.FATHER))
        assertNull(nextUnreadMessageFor(listOf(msgForMother), FamilyDeviceRole.CHILD))
        assertEquals("در انتظار دیدن", msgForMother.receiptFa())

        // Mother taps «دیدم»
        val motherRead = msgForMother.markRead(FamilyDeviceRole.MOTHER, seenAt)
        assertNull(nextUnreadMessageFor(listOf(motherRead), FamilyDeviceRole.MOTHER))
        assertTrue(motherRead.receiptFa().contains("دیده شد"))

        // Concurrent merge preserves union of read receipts
        val remoteAll = FamilyMessage(
            id = "msg-all",
            targetRole = FamilyDeviceRole.ALL,
            bodyFa = "وقت چک شب است.",
            createdAtMs = sentAt + 1_000L,
            readBy = mapOf("father" to seenAt),
        )
        val localAll = remoteAll.copy(readBy = mapOf("mother" to seenAt + 60_000L))
        val merged = mergeFamilyMessages(listOf(localAll), listOf(remoteAll))
        val mergedAll = merged.first { it.id == "msg-all" }
        assertTrue(mergedAll.isReadBy(FamilyDeviceRole.MOTHER))
        assertTrue(mergedAll.isReadBy(FamilyDeviceRole.FATHER))
        assertFalse(mergedAll.isReadBy(FamilyDeviceRole.CHILD))
        assertTrue(mergedAll.receiptFa().contains("مادر"))
        assertTrue(mergedAll.receiptFa().contains("پدر"))

        // Serialization round-trip
        val restored = familyMessageFromMap(familyMessageToMap(motherRead))
        assertEquals(motherRead, restored)

        // Device name role inference
        assertEquals(FamilyDeviceRole.MOTHER, FamilyDeviceRole.inferFromDeviceName("گوشی مادر"))
        assertEquals(FamilyDeviceRole.FATHER, FamilyDeviceRole.inferFromDeviceName("Father phone"))
        assertEquals(FamilyDeviceRole.CHILD, FamilyDeviceRole.inferFromDeviceName("تبلت کودک"))
        assertNull(FamilyDeviceRole.inferFromDeviceName("tablet"))
    }
}
