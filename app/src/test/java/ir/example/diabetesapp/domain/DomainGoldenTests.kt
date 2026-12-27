package ir.example.diabetesapp.domain

import kotlin.math.abs
import kotlin.system.exitProcess

/* Golden tests for the pure-Kotlin domain. Plain runner (no JUnit /
 * Android dependency) so the same file runs under Gradle test, under
 * kotlinc+java via tools/run-domain-tests.sh, and inside the
 * anonymized external review package. Exit code != 0 on any failure.
 * All data here is synthetic; no real log, name, or server value. */

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) {
        passed += 1
        println("PASS  $name")
    } else {
        failed += 1
        println("FAIL  $name  $detail")
    }
}

private fun eq(name: String, actual: Double, expected: Double) =
    check(name, abs(actual - expected) < 1e-9, "actual=$actual expected=$expected")

private fun <T> eq(name: String, actual: T, expected: T) =
    check(name, actual == expected, "actual=$actual expected=$expected")

/* Tehran wall time helper for fixtures. */
private fun t(wall: String): Long = tehranWallToMs(wall)!!
private const val MIN = 60000L
private const val HOUR = 3600000L

private fun meal(
    id: String, atMs: Long, status: String = "injected",
    meal: MealKey = MealKey.LUNCH, glucose: Double? = 120.0,
    foodUnits: Double? = 2.0, actualUnits: Double? = 2.0,
    finalUnits: Double? = 2.0, label: String = "",
    contextOnly: Boolean = false, measuredAtMs: Long? = null,
    unknownCarbs: Boolean = false,
    items: List<EntryItem> = emptyList(),
    mutationId: String? = null,
) = LogEntry(
    id = id, clientMutationId = mutationId, kind = EntryKind.MEAL,
    status = status, occurredAtMs = atMs, meal = meal, label = label,
    glucose = glucose, foodUnits = foodUnits,
    actualUnits = actualUnits, finalUnits = finalUnits,
    glucoseContextOnly = contextOnly,
    glucoseMeasuredAtMs = measuredAtMs,
    hasUnknownCarbs = unknownCarbs, items = items,
)

private fun glucoseEntry(
    id: String, atMs: Long, value: Double, label: String = "",
) = LogEntry(
    id = id, kind = EntryKind.GLUCOSE, status = "recorded",
    occurredAtMs = atMs, glucose = value, label = label,
)

fun main() {
    val evening = t("2026-12-26T21:04")
    // Synthetic clinician order for golden math only; public defaults
    // are neutral placeholders and carry no child's regimen.
    val defaults = DoseSettings(
        coefficients = MealKey.entries.associateWith { 1.2 },
        basalUnits = 21.0,
    )
    val confirmedRule = defaults.copy(
        snackRule = SnackRuleSettings(doctorConfirmed = true),
    )

    /* ---- doctor-order defaults ---- */
    eq("public default coefficient neutral 1.0",
        DoseSettings().coefficients[MealKey.SNACK]!!, 1.0)
    eq("public default basal unset 0", DoseSettings().basalUnits, 0.0)
    eq("synthetic coefficient 1.2", defaults.coefficients[MealKey.SNACK]!!, 1.2)
    eq("synthetic basal 21", defaults.basalUnits, 21.0)
    eq("default basal time 11:00", defaults.basalTime, "11:00")
    eq("default threshold 150", defaults.threshold, 150.0)

    /* ---- GOLDEN: 2 Oreos, glucose 116, evening = 1 unit ---- */
    val oreo = FoodBank.byId("cream-biscuit")!!
    eq("oreo reference is 1 food unit", oreo.foodUnitsTypical, 1.0)
    eq("oreo reference carbs 15g", oreo.carbsTypicalG, 15.0)
    val oreoDose = calculateDose(
        glucose = 116.0, foodUnits = oreo.foodUnitsTypical,
        meal = MealKey.SNACK, s = defaults,
        ctx = DoseContext(entryMs = evening),
    )
    eq("GOLDEN oreo outcome normal", oreoDose.outcome, DoseOutcome.NORMAL)
    eq("GOLDEN oreo suggested 1 unit", oreoDose.suggestedUnits, 1.0)
    eq("oreo raw 1.2", oreoDose.raw, 1.2)
    eq("oreo correction 0 at 116", oreoDose.correction, 0.0)
    /* Same with doctor-confirmed snack rule and expired insulin:
       bedtime proximity must never exempt the snack. */
    val oreoConfirmed = calculateDose(
        glucose = 116.0, foodUnits = 1.0, meal = MealKey.SNACK,
        s = confirmedRule,
        ctx = DoseContext(
            entryMs = evening,
            lastRapid = RapidDose(3.0, evening - 5 * HOUR),
            recentRapids = listOf(RapidDose(3.0, evening - 5 * HOUR)),
        ),
    )
    eq("oreo confirmed-rule expired IOB = 1",
        oreoConfirmed.suggestedUnits, 1.0)
    check("nextMealWithin2h false at 21:04 (bedtime is not a meal)",
        !nextMealWithin2h(evening))
    check("nextMealWithin2h true at 11:30 (lunch 13:00)",
        nextMealWithin2h(t("2026-12-26T11:30")))

    /* ---- boundary 150 ---- */
    val at150 = calculateDose(
        150.0, 2.0, MealKey.LUNCH, defaults,
        DoseContext(entryMs = t("2026-12-26T13:00")),
    )
    eq("150: correction 0", at150.correction, 0.0)
    check("150: exact threshold flagged", at150.exactThreshold)
    check("150: rounds DOWN", !at150.directionUp)
    eq("150: 2 units food x1.2=2.4 -> 2", at150.suggestedUnits, 2.0)
    val at151 = calculateDose(
        151.0, 1.0, MealKey.LUNCH, defaults,
        DoseContext(entryMs = t("2026-12-26T13:00")),
    )
    check("151: rounds UP", at151.directionUp)
    check("151: correction > 0", at151.correction > 0)
    eq("151: 1.212 -> 2", at151.suggestedUnits, 2.0)
    val at149 = calculateDose(
        149.0, 2.0, MealKey.LUNCH, defaults,
        DoseContext(entryMs = t("2026-12-26T13:00")),
    )
    eq("149: correction 0", at149.correction, 0.0)
    eq("149: 2.4 -> 2", at149.suggestedUnits, 2.0)
    val corr250 = calculateDose(
        250.0, 0.0, MealKey.LUNCH, defaults,
        DoseContext(entryMs = t("2026-12-26T13:00")),
    )
    eq("250 correction (100/100)*1.2=1.2", corr250.correction, 1.2)
    eq("250 correction rounds up to 2", corr250.suggestedUnits, 2.0)

    /* ---- stale glucose > 30 min ---- */
    val now = t("2026-12-26T16:00")
    val age31 = assessGlucoseAge(now - 31 * MIN, now, foodUnits = 1.0)
    check("31 min carb: stale", age31.stale)
    check("31 min carb: needs fresh", age31.needsFresh)
    val age30 = assessGlucoseAge(now - 30 * MIN, now, foodUnits = 1.0)
    check("exactly 30 min: fresh", !age30.stale)
    val age3029 = assessGlucoseAge(
        now - 30 * MIN - 29000, now, foodUnits = 1.0,
    )
    check("30:29 exact age: stale", age3029.stale)
    val flowStale = snackFlowState(
        foodUnits = 1.0, hasUnknownCarbs = false,
        lastGlucose = LastGlucoseReading(116.0, now - 45 * MIN),
        nowMs = now,
    )
    check("snack flow stale carb needs fresh",
        flowStale is SnackFlowState.CarbNeedsFresh)
    val flowFresh = snackFlowState(
        foodUnits = 1.0, hasUnknownCarbs = false,
        lastGlucose = LastGlucoseReading(116.0, now - 10 * MIN),
        nowMs = now,
    )
    check("snack flow fresh carb proceeds",
        flowFresh is SnackFlowState.CarbFresh)
    val futureAge = assessGlucoseAge(now + 20 * MIN, now, 1.0)
    check("future-stamped reading is not fresh",
        futureAge.future && futureAge.needsFresh)

    /* ---- zero-unit food with context glucose ---- */
    val zeroContext = calculateDose(
        glucose = 300.0, foodUnits = 0.0, meal = MealKey.SNACK,
        s = defaults,
        ctx = DoseContext(entryMs = evening, glucoseContextOnly = true),
    )
    eq("zero food + old 300: no separate",
        zeroContext.outcome, DoseOutcome.NO_SEPARATE)
    eq("zero food + old 300: suggested 0",
        zeroContext.suggestedUnits, 0.0)
    eq("zero food + old 300: correction 0 (context only)",
        zeroContext.correction, 0.0)
    check("zero food + old 300: ketone alert still shown",
        zeroContext.ketoneAlert)
    val zeroCalm = calculateDose(
        glucose = 116.0, foodUnits = 0.0, meal = MealKey.SNACK,
        s = defaults,
        ctx = DoseContext(entryMs = evening, glucoseContextOnly = true),
    )
    eq("zero food + old 116: no separate, 0",
        zeroCalm.suggestedUnits, 0.0)
    val contextWithFood = calculateDose(
        glucose = 116.0, foodUnits = 1.0, meal = MealKey.SNACK,
        s = defaults,
        ctx = DoseContext(entryMs = evening, glucoseContextOnly = true),
    )
    eq("context glucose + carb food: ASK, dose 0",
        contextWithFood.outcome, DoseOutcome.ASK)
    eq("context glucose + carb food: suggested 0",
        contextWithFood.suggestedUnits, 0.0)
    val flowZero = snackFlowState(
        foodUnits = 0.0, hasUnknownCarbs = false,
        lastGlucose = LastGlucoseReading(300.0, now - 90 * MIN),
        nowMs = now, carbsG = 2.0,
    )
    check("zero-carb flow needs no fresh test",
        flowZero is SnackFlowState.ZeroCarb)
    check("zero-carb flow message asks fresh for old high",
        snackFlowMessageFa(flowZero).contains("قند تازه بگیر"))

    /* ---- unknown carbs never zero ---- */
    val unknownSnack = calculateDose(
        glucose = 116.0, foodUnits = 0.0, meal = MealKey.SNACK,
        s = defaults,
        ctx = DoseContext(entryMs = evening, hasUnknownCarbs = true),
    )
    eq("unknown carbs only: ASK (never zero)",
        unknownSnack.outcome, DoseOutcome.ASK)
    eq("unknown carbs only: suggested 0",
        unknownSnack.suggestedUnits, 0.0)
    val unknownMeal = calculateDose(
        glucose = 116.0, foodUnits = 1.0, meal = MealKey.LUNCH,
        s = defaults,
        ctx = DoseContext(
            entryMs = t("2026-12-26T13:00"), hasUnknownCarbs = true,
        ),
    )
    check("unknown carbs meal: warning present",
        unknownMeal.warningsFa.any { it.contains("نامشخص") })
    val flowUnknown = snackFlowState(
        foodUnits = 0.0, hasUnknownCarbs = true,
        lastGlucose = LastGlucoseReading(116.0, now - 90 * MIN),
        nowMs = now, carbsG = 0.0,
    )
    check("unknown carbs follows carb path (needs fresh)",
        flowUnknown is SnackFlowState.CarbNeedsFresh)

    /* ---- active insulin / pending ---- */
    val activeSnack = calculateDose(
        glucose = 116.0, foodUnits = 1.0, meal = MealKey.SNACK,
        s = confirmedRule,
        ctx = DoseContext(
            entryMs = t("2026-12-26T15:00"),
            lastRapid = RapidDose(3.0, t("2026-12-26T13:00")),
            recentRapids = listOf(RapidDose(3.0, t("2026-12-26T13:00"))),
        ),
    )
    eq("IOB 3u@2h/4h = 0.75", activeSnack.activeInsulin!!, 0.75)
    eq("active insulin covers snack: no separate",
        activeSnack.outcome, DoseOutcome.NO_SEPARATE)
    val pendingSnack = calculateDose(
        glucose = 116.0, foodUnits = 1.0, meal = MealKey.SNACK,
        s = confirmedRule,
        ctx = DoseContext(
            entryMs = t("2026-12-26T15:00"), pendingInsulin = true,
            lastRapid = RapidDose(3.0, t("2026-12-26T13:00")),
        ),
    )
    eq("pending insulin: ASK", pendingSnack.outcome, DoseOutcome.ASK)
    eq("pending insulin: suggested 0", pendingSnack.suggestedUnits, 0.0)
    check("pending insulin: warning",
        pendingSnack.warningsFa.any { it.contains("معلوم نیست") })
    val mealActive = calculateDose(
        glucose = 116.0, foodUnits = 2.0, meal = MealKey.DINNER,
        s = defaults,
        ctx = DoseContext(
            entryMs = t("2026-12-26T19:00"),
            recentRapids = listOf(RapidDose(2.0, t("2026-12-26T18:00"))),
        ),
    )
    check("meal with active insulin: warning, dose not reduced",
        mealActive.warningsFa.any { it.contains("اثر مانده") } &&
            mealActive.suggestedUnits == 2.0)
    check("meal 1h after rapid: duplicate warning",
        mealActive.duplicateWarning)
    val hypoDose = calculateDose(
        glucose = 62.0, foodUnits = 1.0, meal = MealKey.SNACK,
        s = defaults, ctx = DoseContext(entryMs = evening),
    )
    eq("hypo glucose: HYPO outcome, 0",
        hypoDose.outcome, DoseOutcome.HYPO)
    val corrupt = calculateDose(
        glucose = 116.0, foodUnits = 1.0, meal = MealKey.SNACK,
        s = defaults.copy(
            coefficients = MealKey.entries.associateWith { 0.0 },
        ),
        ctx = DoseContext(entryMs = evening),
    )
    eq("corrupt coefficient: ASK, never NaN dose",
        corrupt.outcome, DoseOutcome.ASK)

    /* ---- learning suggestion-only ---- */
    val learnCtx = DoseContext(
        entryMs = t("2026-12-26T15:00"),
        lastRapid = RapidDose(4.0, t("2026-12-26T13:00")),
        recentRapids = listOf(RapidDose(4.0, t("2026-12-26T13:00"))),
        learning = LearningDoseInput(
            iobTrust = 0.65, biasUnits = 0.0,
            similarHigh = SimilarHigh(116.0, 240.0, 15.0),
            applyToDose = false, doctorConfirmed = false,
        ),
    )
    val learnDose = calculateDose(
        116.0, 1.0, MealKey.SNACK, confirmedRule, learnCtx,
    )
    eq("learning suggestion-only: dose unchanged (no separate)",
        learnDose.outcome, DoseOutcome.NO_SEPARATE)
    eq("learning suggestion-only: suggested stays 0",
        learnDose.suggestedUnits, 0.0)
    check("learning suggestion surfaced separately",
        learnDose.learningSuggestion != null &&
            learnDose.learningSuggestion!!.units == 1.0)
    val learnApplied = calculateDose(
        116.0, 1.0, MealKey.SNACK, confirmedRule,
        learnCtx.copy(
            learning = learnCtx.learning!!.copy(
                applyToDose = true, doctorConfirmed = true,
            ),
        ),
    )
    eq("learning applied only with doctor confirm: 1 unit",
        learnApplied.suggestedUnits, 1.0)
    val learnHalfGate = calculateDose(
        116.0, 1.0, MealKey.SNACK, confirmedRule,
        learnCtx.copy(
            learning = learnCtx.learning!!.copy(
                applyToDose = true, doctorConfirmed = false,
            ),
        ),
    )
    eq("learning manager-tick alone stays suggestion-only",
        learnHalfGate.suggestedUnits, 0.0)

    /* ---- R1 companion confirmation (logic level) ---- */
    val pendingEntry = meal(
        "p1", evening - 2 * HOUR, status = "pending",
        meal = MealKey.SNACK, actualUnits = null,
    )
    check("R1 companion (use) can confirm pending",
        canConfirmPending(ActorRole.USE, pendingEntry))
    check("R1 companion (manager) can confirm pending",
        canConfirmPending(ActorRole.MANAGER, pendingEntry))
    check("R1 view cannot confirm pending",
        !canConfirmPending(ActorRole.VIEW, pendingEntry))
    val flip = guardEntryEdit(
        EntryEditRequest(
            actor = ActorRole.USE, currentKind = EntryKind.MEAL,
            currentStatus = "injected", nextStatus = "not_injected",
        ),
    )
    check("R1 injected -> not_injected denied for companion",
        !flip.allowed)
    val moveTime = guardEntryEdit(
        EntryEditRequest(
            actor = ActorRole.USE, currentKind = EntryKind.MEAL,
            currentStatus = "injected", nextStatus = "injected",
            timeChanged = true,
        ),
    )
    check("R1 injected time change denied for companion",
        !moveTime.allowed)
    val actualNoReason = guardEntryEdit(
        EntryEditRequest(
            actor = ActorRole.USE, currentKind = EntryKind.MEAL,
            currentStatus = "injected", actualUnitsChanged = true,
        ),
    )
    check("R4 actualUnits without reason denied",
        !actualNoReason.allowed)
    val actualWithReason = guardEntryEdit(
        EntryEditRequest(
            actor = ActorRole.USE, currentKind = EntryKind.MEAL,
            currentStatus = "injected", actualUnitsChanged = true,
            reasonFa = "قلم روی ۲ بود",
        ),
    )
    check("R4 actualUnits with reason allowed", actualWithReason.allowed)
    val finalChange = guardEntryEdit(
        EntryEditRequest(
            actor = ActorRole.USE, currentKind = EntryKind.MEAL,
            currentStatus = "injected", finalUnitsChanged = true,
            reasonFa = "دلیل",
        ),
    )
    check("R4 formula finalUnits denied for companion",
        !finalChange.allowed)
    check("R1 owner unrestricted", guardEntryEdit(
        EntryEditRequest(
            actor = ActorRole.OWNER, currentKind = EntryKind.MEAL,
            currentStatus = "injected", nextStatus = "not_injected",
            timeChanged = true, finalUnitsChanged = true,
        ),
    ).allowed)

    /* ---- R2 hypo retest alarm clears (logic level) ---- */
    val hypoAt = t("2026-12-26T15:00")
    val hypoOpen = LogEntry(
        id = "h1", kind = EntryKind.HYPO, status = "recorded",
        occurredAtMs = hypoAt,
        readings = listOf(HypoReading(62.0, hypoAt)),
    )
    val alarmsOpen = checkAlarms(
        nowMs = hypoAt + 16 * MIN, alarms = AlarmSettings(),
        twoHourMinutes = 120, entries = listOf(hypoOpen),
    )
    check("R2 unresolved low: retest alarm present",
        alarmsOpen.any { it.kind == CheckAlarmKind.HYPO_RETEST })
    val hypoClosed = hypoOpen.copy(
        readings = listOf(
            HypoReading(62.0, hypoAt),
            HypoReading(110.0, hypoAt + 15 * MIN),
        ),
    )
    val alarmsClosed = checkAlarms(
        nowMs = hypoAt + 16 * MIN, alarms = AlarmSettings(),
        twoHourMinutes = 120, entries = listOf(hypoClosed),
    )
    check("R2 retest inside same hypo event clears alarm",
        alarmsClosed.none { it.kind == CheckAlarmKind.HYPO_RETEST })
    val hypoStillLow = hypoOpen.copy(
        readings = listOf(
            HypoReading(62.0, hypoAt),
            HypoReading(63.0, hypoAt + 15 * MIN),
        ),
    )
    val alarmsStillLow = checkAlarms(
        nowMs = hypoAt + 31 * MIN, alarms = AlarmSettings(),
        twoHourMinutes = 120, entries = listOf(hypoStillLow),
        hypoStartedAtMs = hypoAt,
    )
    check("R2 still-low retest drives its own next alarm",
        alarmsStillLow.any { it.kind == CheckAlarmKind.HYPO_RETEST })

    /* ---- alarms: two-hour, merge, basal ---- */
    val dinner = meal(
        "d1", t("2026-12-26T19:00"), meal = MealKey.DINNER,
        glucose = 130.0, foodUnits = 3.0, actualUnits = 4.0,
    )
    val twoHour = checkAlarms(
        nowMs = t("2026-12-26T20:00"), alarms = AlarmSettings(),
        twoHourMinutes = 120, entries = listOf(dinner),
    )
    check("two-hour check derived from dinner",
        twoHour.any {
            it.kind == CheckAlarmKind.TWO_HOUR &&
                it.dueAtMs == t("2026-12-26T21:00")
        })
    val twoHourCleared = checkAlarms(
        nowMs = t("2026-12-26T21:05"), alarms = AlarmSettings(),
        twoHourMinutes = 120,
        entries = listOf(
            dinner,
            glucoseEntry("g1", t("2026-12-26T21:00"), 150.0),
        ),
    )
    check("two-hour check cleared by reading",
        twoHourCleared.none { it.kind == CheckAlarmKind.TWO_HOUR })
    val merged = mergeNearbyAlarms(
        listOf(
            TimedAlarm("a", "الف", now),
            TimedAlarm("b", "ب", now + 15 * MIN),
            TimedAlarm("c", "ج", now + 90 * MIN),
            TimedAlarm("h", "افت", now + 200 * MIN, urgent = true),
        ),
    )
    eq("nearby alarms merge, urgent never merges", merged.size, 3)
    val basalDueList = dueAlarms(
        nowMs = t("2026-12-26T12:00"), alarms = AlarmSettings(),
        basalTime = "11:00", twoHourMinutes = 120,
        entries = listOf(
            glucoseEntry("g0", t("2026-12-26T07:30"), 140.0, "ناشتا"),
        ),
    )
    check("basal due after 11:00 when not done",
        basalDueList.any { it.id == "basal" })
    val basalDoneList = dueAlarms(
        nowMs = t("2026-12-26T12:00"), alarms = AlarmSettings(),
        basalTime = "11:00", twoHourMinutes = 120,
        entries = listOf(
            glucoseEntry("g0", t("2026-12-26T07:30"), 140.0, "ناشتا"),
            LogEntry(
                id = "b1", kind = EntryKind.BASAL, status = "done",
                occurredAtMs = t("2026-12-26T11:05"), basalUnits = 21.0,
            ),
        ),
    )
    check("done basal clears basal alarm",
        basalDoneList.none { it.id == "basal" })

    /* ---- next step ---- */
    val stepDinnerDone = decideNextStep(
        NextStepInput(
            nowMs = t("2026-12-26T19:45"),
            entries = listOf(
                dinner,
                LogEntry(
                    id = "b0", kind = EntryKind.BASAL, status = "done",
                    occurredAtMs = t("2026-12-26T11:05"),
                    basalUnits = 21.0,
                ),
            ),
            basalTime = "11:00", bedtimeTime = "22:00",
            twoHourMinutes = 120, nightCheckEnabled = false,
            nextAlarm = TimedAlarm(
                "twoHour:d1", "وقت تست قند دو ساعت بعد شام است.",
                t("2026-12-26T21:00"),
            ),
        ),
    )
    check("logged dinner: no dinner start card again",
        stepDinnerDone.mealStart == null)
    eq("logged dinner: future is two-hour check",
        stepDinnerDone.futureAtMs, t("2026-12-26T21:00"))
    val stepDinnerOpen = decideNextStep(
        NextStepInput(
            nowMs = t("2026-12-26T19:45"), entries = emptyList(),
            basalTime = "11:00", bedtimeTime = "22:00",
            twoHourMinutes = 120, nightCheckEnabled = false,
            remindBasal = false,
        ),
    )
    eq("unlogged dinner in window: start card",
        stepDinnerOpen.mealStart, MealKey.DINNER)
    eq("smart meal default after dinner = snack",
        smartMealDefault(
            t("2026-12-26T20:00"), listOf(dinner), MealKey.DINNER,
        ),
        MealKey.SNACK)

    /* ---- ketone ---- */
    val singleHigh = decideKetone(
        KetoneDecisionInput(
            glucose = 377.0, nowMs = now, correctionGiven = true,
        ),
    )
    eq("single 377 well child: watch, no ketone alarm",
        singleHigh.level, KetoneLevel.WATCH)
    eq("single high recheck 120", singleHigh.recheckGlucoseMinutes, 120)
    val persistent = decideKetone(
        KetoneDecisionInput(
            glucose = 270.0, nowMs = now,
            priorReadings = listOf(
                KetoneReadingLite(260.0, now - 2 * HOUR),
            ),
        ),
    )
    eq("persistent high 2h: test now",
        persistent.level, KetoneLevel.TEST_NOW)
    val sickKetone = decideKetone(
        KetoneDecisionInput(glucose = 140.0, nowMs = now, sick = true),
    )
    eq("sick at any glucose: test now",
        sickKetone.level, KetoneLevel.TEST_NOW)
    val dangerKetone = decideKetone(
        KetoneDecisionInput(
            glucose = 140.0, nowMs = now,
            symptoms = listOf(KetoneSymptom.NAUSEA_VOMITING),
        ),
    )
    eq("danger symptom: urgent", dangerKetone.level, KetoneLevel.URGENT)
    val fellKetone = decideKetone(
        KetoneDecisionInput(
            glucose = 180.0, nowMs = now,
            priorReadings = listOf(
                KetoneReadingLite(280.0, now - 2 * HOUR),
            ),
        ),
    )
    eq("recheck fell below threshold: closed",
        fellKetone.level, KetoneLevel.CLOSED)

    /* ---- fat/protein ---- */
    eq("fat 25g: high", fatProteinLevel(25.0, 10.0),
        FatProteinLevel.HIGH)
    eq("lean chicken fat7 protein76: moderate, not high",
        fatProteinLevel(7.0, 76.0), FatProteinLevel.MODERATE)
    val fpUnknown = summarizeFatProtein(
        listOf(
            FatProteinItemInput(
                fatPerReferenceG = null, proteinPerReferenceG = 5.0,
                factor = 1.0,
            ),
        ),
    )
    check("unknown fat: total null, never zero",
        fpUnknown.fatG == null && fpUnknown.unknownCount == 1)
    eq("fat extra gated off by default",
        fatProteinExtraUnits(true, FatProteinSettings()), 0.0)
    eq("fat extra only with doctor-confirmed opt-in",
        fatProteinExtraUnits(
            true,
            FatProteinSettings(
                doseAdjustmentEnabled = true, doctorConfirmed = true,
                extraInsulinUnits = 1.0,
            ),
        ),
        1.0)

    /* ---- food bank parity ---- */
    eq("food bank count 249", FoodBank.ITEMS.size, 249)
    eq("food bank declared count", FoodBank.ITEM_COUNT, 249)
    eq("food bank ids unique",
        FoodBank.ITEMS.map { it.id }.toSet().size, 249)
    eq("food bank categories 10", FoodBank.CATEGORIES_FA.size, 10)
    eq("zero-unit foods 56",
        FoodBank.ITEMS.count { it.foodUnitsTypical == 0.0 }, 56)
    eq("sangak 1 unit", FoodBank.byId("sangak")!!.foodUnitsTypical, 1.0)
    check("every food has multipliers",
        FoodBank.ITEMS.all { it.multipliers.isNotEmpty() })
    check("search اوریو finds cream biscuit first",
        searchFoods(FoodBank.ITEMS, "اوریو").firstOrNull()?.id ==
            "cream-biscuit")
    check("search شیر finds milk first",
        searchFoods(FoodBank.ITEMS, "شیر").firstOrNull()?.id == "milk")
    check("search with Arabic ي/ك normalizes",
        searchFoods(FoodBank.ITEMS, "بيسكويت").isNotEmpty())
    val zeroExcess = selectedEffectiveFoodUnits(
        listOf(
            SelectedFood(FoodBank.byId("mixed-nuts")!!, 3.0),
        ),
    )
    check("cumulative zero/low carbs counted",
        zeroExcess.carbsG > 7)
    val amount = foodAmountInfo(oreo)
    check("oreo household amount is pieces",
        amount.amountUnitFa == "عدد" && amount.amountPerRef == 2.0)
    val suggestions = fillingSnackSuggestions(
        FoodBank.ITEMS, glucose = 60.0, nowMinutes = 16 * 60,
    )
    check("filling suggestions step aside in hypo",
        suggestions.hypoFirst && suggestions.items.isEmpty())

    /* ---- report: no double counting ---- */
    val reportEntries = listOf(
        glucoseEntry("r1", t("2026-12-26T07:30"), 140.0,
            "ناشتا / قبل صبحانه"),
        meal("r2", t("2026-12-26T07:35"), meal = MealKey.BREAKFAST,
            glucose = 140.0, foodUnits = 2.0, actualUnits = 2.0),
        glucoseEntry("r3", t("2026-12-26T09:35"), 200.0,
            "دو ساعت بعد غذا"),
        meal("r4", t("2026-12-26T13:00"), status = "pending",
            glucose = 160.0, foodUnits = 3.0, actualUnits = null),
        LogEntry(
            id = "r5", kind = EntryKind.BASAL, status = "done",
            occurredAtMs = t("2026-12-26T11:00"), basalUnits = 21.0,
        ),
    )
    val readings = extractReadings(reportEntries)
    eq("meal+standalone same test counted once", readings.size, 3)
    val stats = rangeStats(
        reportEntries,
        fromMs = t("2026-12-26T00:00"), toMs = t("2026-12-27T00:00"),
    )
    eq("report avg of 140,200,160", stats.avg, 167)
    eq("report bands sum to 100",
        stats.bands.sumOf { it.pct ?: 0 }, 100)
    eq("pending meal excluded from rapid total",
        stats.rapidUnits, 2.0)
    eq("pending counted separately", stats.pendingMeals, 1)
    eq("basal total 21", stats.basalUnits, 21.0)
    check("no HbA1c estimate on tiny data", stats.hba1cEstimate == null)
    val csv = entriesCsv(
        reportEntries + meal(
            "r6", t("2026-12-26T18:00"), status = "no_insulin",
            meal = MealKey.SNACK, glucose = null, foodUnits = 0.0,
            actualUnits = null, finalUnits = 0.0,
        ).copy(note = "=SUM(A1:A2)"),
    )
    check("CSV has BOM + header", csv.startsWith("\uFEFFتاریخ شمسی"))
    check("CSV flags pending", csv.contains("تأییدنشده (pending)"))
    check("CSV formula injection neutralized",
        csv.contains("'=SUM(A1:A2)"))

    /* ---- learning from synthetic log ---- */
    val learnEntries = mutableListOf<LogEntry>()
    for (day in 20..24) {
        val lunchAt = t("2026-12-${day}T13:00")
        learnEntries += meal(
            "L$day", lunchAt, glucose = 120.0, foodUnits = 3.0,
            actualUnits = 4.0, finalUnits = 4.0,
            items = listOf(EntryItem(name = "غذای نمونه")),
        )
        learnEntries += glucoseEntry(
            "G$day", lunchAt + 2 * HOUR, 260.0, "دو ساعت بعد غذا",
        )
    }
    val learned = computeLearning(
        learnEntries,
        LearningOptions(beforeMs = t("2026-12-26T12:00")),
    )
    check("learning sees certain episodes",
        learned.certainEpisodes >= 4)
    check("learning suggestion is written, dose untouched",
        learned.suggestions.isNotEmpty() &&
            learned.suggestions.all { it.textFa.isNotEmpty() })
    val learnedOff = computeLearning(
        learnEntries,
        LearningOptions(
            settings = LearningSettings(enabled = false),
            beforeMs = t("2026-12-26T12:00"),
        ),
    )
    check("learning off: trust 1, no suggestions",
        learnedOff.iobTrust == 1.0 && learnedOff.suggestions.isEmpty())

    /* ---- time / jalali ---- */
    eq("Tehran day key", tehranDayKey(evening), "2026-12-26")
    eq("Jalali of 2026-12-27 Tehran",
        jalaliOf(t("2026-12-27T12:00")), JalaliDate(1405, 10, 6))
    eq("Jalali roundtrip",
        jalaliToGregorianIso(JalaliDate(1405, 10, 6)), "2026-12-27")
    check("invalid wall time refused",
        tehranWallToMs("2026-02-30T10:00") == null)
    eq("fa digits", faNum(116), "۱۱۶")
    eq("parse decimal Persian", parseDecimalInput("۱٫۲"), 1.2)

    /* ---- settings validation ---- */
    val okSettings = ManagerSettings(
        hypoTreatmentFa = "۱۵ گرم قند سریع و تست دوباره",
    )
    eq("default manager settings valid",
        validateSettings(okSettings, "2026-12-27").size, 0)
    val badExact = okSettings.copy(
        dose = okSettings.dose.copy(exactThresholdUp = true),
    )
    check("exact-threshold up without doctor confirm rejected",
        validateSettings(badExact, "2026-12-27")
            .any { it.field == "exactThresholdBehavior" })
    val badLearning = okSettings.copy(
        learning = LearningSettings(
            applyToDose = true, doctorConfirmed = false,
        ),
    )
    check("learning apply without doctor confirm rejected",
        validateSettings(badLearning, "2026-12-27")
            .any { it.field == "learningApplyToDose" })
    val badBasal = okSettings.copy(
        dose = okSettings.dose.copy(basalUnits = 21.5),
    )
    check("basal not dialable on pen step rejected",
        validateSettings(badBasal, "2026-12-27")
            .any { it.field == "basalUnits" })

    /* ---- last measured reading / context ---- */
    val lastReal = lastMeasuredReading(
        listOf(
            glucoseEntry("m1", now - 90 * MIN, 300.0),
            meal(
                "m2", now - 5 * MIN, status = "no_insulin",
                meal = MealKey.SNACK, glucose = 300.0,
                foodUnits = 0.0, actualUnits = null, finalUnits = 0.0,
                contextOnly = true, measuredAtMs = now - 90 * MIN,
            ),
        ),
        now,
    )
    eq("context meal does not freshen old reading",
        lastReal?.measuredAtMs, now - 90 * MIN)

    println("----")
    println("passed=$passed failed=$failed")
    if (failed > 0) exitProcess(1)
}
