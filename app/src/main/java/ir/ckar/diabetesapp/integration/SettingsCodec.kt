package ir.ckar.diabetesapp.integration

import ir.ckar.diabetesapp.domain.AlarmSettings
import ir.ckar.diabetesapp.domain.AlarmSlot
import ir.ckar.diabetesapp.domain.DoctorDefaults
import ir.ckar.diabetesapp.domain.DoctorTitrationSettings
import ir.ckar.diabetesapp.domain.DoseSettings
import ir.ckar.diabetesapp.domain.TitrationApplied
import ir.ckar.diabetesapp.domain.TitrationKind
import ir.ckar.diabetesapp.domain.FatProteinSettings
import ir.ckar.diabetesapp.domain.LearningSettings
import ir.ckar.diabetesapp.domain.ManagerSettings
import ir.ckar.diabetesapp.domain.MealKey
import ir.ckar.diabetesapp.domain.RoutineSettings
import ir.ckar.diabetesapp.domain.SnackRuleSettings
import ir.ckar.diabetesapp.domain.StandardsSettings
import ir.ckar.diabetesapp.domain.SuppliesLite
import ir.ckar.diabetesapp.sync.bool
import ir.ckar.diabetesapp.sync.list
import ir.ckar.diabetesapp.sync.num
import ir.ckar.diabetesapp.sync.obj
import ir.ckar.diabetesapp.sync.str
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/* ManagerSettings <-> settings JSON map. The map is the shared server
 * shape; unknown keys are preserved by the caller merging into the
 * previous map. Missing values fall back to neutral placeholders;
 * a real clinician order lives only in stored/server settings. */

fun settingsFromMap(m: Map<String, Any?>?): ManagerSettings {
    if (m == null) return ManagerSettings()
    val doseM = m.obj("dose") ?: m
    // Top-level keys are the server's current truth (titration
    // updates land there); a stale nested dose copy must never
    // shadow them in display OR calculation.
    val coeffM = m.obj("coefficients") ?: doseM.obj("coefficients")
    val fixed = m.num("fixedCoefficient") ?: doseM.num("coefficient")
    // test34: fixedCoefficient wins ONLY when useFixedCoefficient is
    // on; otherwise each meal keeps its own coefficient.
    val useFixed = m.bool("useFixedCoefficient")
        ?: doseM.bool("useFixedCoefficient") ?: true
    val coefficients = MealKey.entries.associateWith { meal ->
        if (useFixed) {
            fixed ?: coeffM?.num(meal.wire) ?: DoctorDefaults.COEFFICIENT
        } else {
            coeffM?.num(meal.wire) ?: fixed ?: DoctorDefaults.COEFFICIENT
        }
    }
    /* test48: root is canonical; nested dose.* is legacy fallback
       only — a stale nested copy must never shadow the root. */
    val snackM = m.obj("snackRule") ?: doseM.obj("snackRule")
    val fpM = m.obj("fatProtein") ?: doseM.obj("fatProtein")
    val alarmsM = m.obj("alarms")
    fun slot(key: String, def: AlarmSlot): AlarmSlot {
        val s = alarmsM?.obj(key) ?: return def
        return AlarmSlot(
            enabled = s.bool("enabled") ?: def.enabled,
            time = s.str("time") ?: def.time,
        )
    }
    val defAlarms = AlarmSettings()
    val learnM = m.obj("learning")
    val routineM = m.obj("routineLearning")
    val stdM = m.obj("standards")
    val supM = m.obj("supplies")
    val titM = m.obj("doctorTitration")
    val titration = DoctorTitrationSettings(
        enabled = titM?.bool("enabled") ?: true,
        targetLow = titM?.num("targetLow") ?: DoctorDefaults.TARGET_LOW,
        targetHigh = titM?.num("targetHigh") ?: DoctorDefaults.TARGET_HIGH,
        /* test68: doctor sheet ladder is fixed; an older stored
           shorter list must not hide the down steps. */
        coefficientSteps = DoctorTitrationSettings().coefficientSteps,
        basalStepUnits = titM?.num("basalStepUnits") ?: 1.0,
        appliedKeys = titM?.list("appliedKeys")
            ?.mapNotNull { it as? String } ?: emptyList(),
        orderVersion = titM?.str("orderVersion") ?: "2026-12-27",
        lastApplied = titrationAppliedFromMap(titM?.obj("lastApplied")),
    )
    // One-time clinician-order migration: stored 1.2 with no titration
    // marker is the superseded order; use 1.5 locally immediately.
    // Server copy updates on the next manager-confirmed save (PIN).
    val allCoeffsOld = coefficients.values.all {
        kotlin.math.abs(it - 1.2) < 1e-9
    }
    val migratedCoeff = if (titM == null &&
        ((useFixed &&
            kotlin.math.abs((fixed ?: DoctorDefaults.COEFFICIENT) - 1.2) < 1e-9) ||
            allCoeffsOld)
    ) DoctorDefaults.COEFFICIENT else fixed
    val rawCorrectionCoeff = m.num("correctionCoefficient")
        ?: doseM.num("correctionCoefficient")
    val migratedCorrectionCoeff = if (titM == null &&
        rawCorrectionCoeff != null &&
        kotlin.math.abs(rawCorrectionCoeff - 1.2) < 1e-9
    ) DoctorDefaults.COEFFICIENT else rawCorrectionCoeff
    val migratedCoefficients = if (migratedCoeff != fixed ||
        (titM == null && allCoeffsOld && !useFixed)) {
        MealKey.entries.associateWith {
            migratedCoeff ?: DoctorDefaults.COEFFICIENT
        }
    } else coefficients
    return ManagerSettings(
        childName = m.str("childName") ?: "",
        childBirthdateJalali = m.str("childBirthdateJalali") ?: "",
        askContactName = m.str("askContactName") ?: "",
        childWeightKg = m.num("childWeightKg"),
        hypoTreatmentFa = m.str("hypoTreatmentFa") ?: m.str("hypoTreatment") ?: "",
        doctorQuestionsFa = m.str("doctorQuestionsFa") ?: m.str("doctorQuestions") ?: "",
        dose = DoseSettings(
            coefficients = migratedCoefficients,
            correctionCoefficient = migratedCorrectionCoeff,
            threshold = m.num("threshold")
                ?: doseM.num("threshold")
                ?: doseM.num("correctionThreshold")
                ?: DoctorDefaults.CORRECTION_THRESHOLD,
            correctionDivisor = m.num("correctionDivisor")
                ?: doseM.num("correctionDivisor")
                ?: DoctorDefaults.CORRECTION_DIVISOR,
            roundingStep = m.num("roundingStep")
                ?: doseM.num("roundingStep")
                ?: DoctorDefaults.ROUNDING_STEP,
            exactThresholdUp = when {
                m.str("exactThresholdBehavior") != null ->
                    m.str("exactThresholdBehavior") == "up"
                m.bool("exactThresholdUp") != null ->
                    m.bool("exactThresholdUp") == true
                else -> doseM.bool("exactThresholdUp") == true ||
                    doseM.str("exactThresholdBehavior") == "up"
            },
            exactThresholdDoctorConfirmed =
                (m.bool("exactThresholdDoctorConfirmed")
                    ?: doseM.bool("exactThresholdDoctorConfirmed")) == true,
            hypoThreshold = m.num("hypoThreshold")
                ?: doseM.num("hypoThreshold")
                ?: DoctorDefaults.HYPO_THRESHOLD,
            ketoneThreshold = m.num("ketoneThreshold")
                ?: doseM.num("ketoneThreshold")
                ?: DoctorDefaults.KETONE_THRESHOLD,
            ketoneDoctorConfirmed =
                (m.bool("ketoneDoctorConfirmed")
                    ?: doseM.bool("ketoneDoctorConfirmed")) == true,
            askContactName = m.str("askContactName")
                ?: doseM.str("askContactName") ?: "",
            duplicateHours = m.num("duplicateHours")
                ?: doseM.num("duplicateHours")
                ?: DoctorDefaults.DUPLICATE_HOURS,
            bedtimeTime = m.str("bedtimeTime")
                ?: doseM.str("bedtimeTime")
                ?: DoctorDefaults.BEDTIME_TIME,
            basalUnits = m.num("basalUnits")
                ?: doseM.num("basalUnits")
                ?: DoctorDefaults.BASAL_UNITS,
            basalTime = m.str("basalTime")
                ?: doseM.str("basalTime") ?: DoctorDefaults.BASAL_TIME,
            snackRule = SnackRuleSettings(
                enabled = snackM?.bool("enabled") ?: true,
                doctorConfirmed = snackM?.bool("doctorConfirmed") == true,
                maxFoodUnits = snackM?.num("maxFoodUnits") ?: 1.0,
                glucoseMin = snackM?.num("glucoseMin") ?: 90.0,
                glucoseMax = snackM?.num("glucoseMax") ?: 180.0,
                minMinutesSinceRapid =
                    snackM?.num("minMinutesSinceRapid") ?: 60.0,
                insulinDurationHours =
                    snackM?.num("insulinDurationHours") ?: 4.0,
                mode = if (snackM?.str("mode") == "cover") {
                    SnackRuleSettings.Mode.COVER
                } else SnackRuleSettings.Mode.SUBTRACT,
            ),
            fatProtein = FatProteinSettings(
                enabled = fpM?.bool("enabled") ?: true,
                lateCheckEnabled = fpM?.bool("lateCheckEnabled") ?: true,
                lateCheckMinutes = fpM?.num("lateCheckMinutes")?.toInt()
                    ?: 210,
                doseAdjustmentEnabled =
                    fpM?.bool("doseAdjustmentEnabled") == true,
                doctorConfirmed = fpM?.bool("doctorConfirmed") == true,
                extraInsulinUnits = fpM?.num("extraInsulinUnits") ?: 0.0,
            ),
        ),
        penStepBasal = m.num("penStepBasal") ?: 1.0,
        useFixedCoefficient = useFixed,
        fixedCoefficient = migratedCoeff ?: DoctorDefaults.COEFFICIENT,
        hypoMinutes = m.num("hypoMinutes")?.toInt()
            ?: DoctorDefaults.HYPO_MINUTES,
        twoHourMinutes = m.num("twoHourMinutes")?.toInt()
            ?: DoctorDefaults.TWO_HOUR_MINUTES,
        ketonePersistenceMinutes =
            m.num("ketonePersistenceMinutes")?.toInt()
                ?: DoctorDefaults.KETONE_PERSISTENCE_MINUTES,
        ketoneTestOnFirstHigh = m.bool("ketoneTestOnFirstHigh") == true,
        nightCheckEnabled = m.bool("nightCheckEnabled") ?: true,
        nightCheckTime = m.str("nightCheckTime")
            ?: DoctorDefaults.NIGHT_CHECK_TIME,
        remindNight = m.bool("remindNight") ?: true,
        alarms = AlarmSettings(
            sound = alarmsM?.bool("sound") ?: true,
            vibrate = alarmsM?.bool("vibrate") ?: true,
            bypassSilentDnd = alarmsM?.bool("bypassSilentDnd") ?: true,
            repeatMinutes = alarmsM?.num("repeatMinutes")?.toInt() ?: 15,
            fasting = slot("fasting", defAlarms.fasting).let {
                /* Old 07:30 default migrates to the 09:00-09:30
                   wake window (family setting). */
                if (it.time == "07:30" &&
                    m.bool("fastingWindowMigrated") != true) {
                    it.copy(time = DoctorDefaults.FASTING_WINDOW_START)
                } else it
            },
            beforeLunch = slot("beforeLunch", defAlarms.beforeLunch),
            beforeSnack = slot("beforeSnack", defAlarms.beforeSnack),
            beforeDinner = slot("beforeDinner", defAlarms.beforeDinner),
            bedtime = slot("bedtime", defAlarms.bedtime),
            night = slot("night", defAlarms.night),
            basalEnabled = alarmsM?.bool("basalEnabled")
                ?: alarmsM?.obj("basal")?.bool("enabled") ?: true,
            twoHourAfterMealEnabled =
                alarmsM?.bool("twoHourAfterMealEnabled")
                    ?: alarmsM?.obj("twoHourAfterMeal")?.bool("enabled")
                    ?: true,
            hypoRetestEnabled = alarmsM?.bool("hypoRetestEnabled")
                ?: alarmsM?.obj("hypoRetest")?.bool("enabled") ?: true,
            /* test65 per-type switches; absent = ON (upgrade-safe). */
            lateFatProteinEnabled =
                alarmsM?.bool("lateFatProteinEnabled") ?: true,
            sickRecheckEnabled =
                alarmsM?.bool("sickRecheckEnabled") ?: true,
            ketoneRecheckEnabled =
                alarmsM?.bool("ketoneRecheckEnabled") ?: true,
            highRecheckEnabled =
                alarmsM?.bool("highRecheckEnabled") ?: true,
            staleGlucoseEnabled =
                alarmsM?.bool("staleGlucoseEnabled") ?: true,
            confirmInsulinEnabled =
                alarmsM?.bool("confirmInsulinEnabled") ?: true,
            familyMessageNotifEnabled =
                alarmsM?.bool("familyMessageNotifEnabled") ?: true,
            appUpdateNotifEnabled =
                alarmsM?.bool("appUpdateNotifEnabled") ?: true,
            titrationNotifEnabled =
                alarmsM?.bool("titrationNotifEnabled") ?: true,
            adviceNotifEnabled =
                alarmsM?.bool("adviceNotifEnabled") ?: true,
        ),
        doctorTitration = titration,
        learning = LearningSettings(
            enabled = learnM?.bool("enabled") ?: true,
            applyToDose = learnM?.bool("applyToDose") == true,
            doctorConfirmed = learnM?.bool("doctorConfirmed") == true,
            resetAtMs = learnM?.num("resetAtMs")?.toLong()
                ?: learnM?.str("resetAt")?.let {
                    runCatching { java.time.Instant.parse(it).toEpochMilli() }
                        .getOrNull()
                },
        ),
        routineLearning = RoutineSettings(
            enabled = routineM?.bool("enabled") ?: true,
            /* test26/K01: an old stored unpinned set can never
               unlock basal/night. */
            pinnedEvents = ir.ckar.diabetesapp.domain
                .withAlwaysLockedRoutineEvents(
                    if (routineM != null &&
                        routineM.containsKey("pinnedEvents")
                    ) {
                        routineM.list("pinnedEvents")
                            ?.mapNotNull { it as? String }
                            ?.toSet()
                            ?: ir.ckar.diabetesapp.domain
                                .DEFAULT_PINNED_ROUTINE_EVENTS
                    } else {
                        ir.ckar.diabetesapp.domain
                            .DEFAULT_PINNED_ROUTINE_EVENTS
                    },
                ),
            lastAppliedMinutes = routineM?.obj("lastAppliedMinutes")
                ?.mapNotNull { (k, v) ->
                    val n = (v as? Number)?.toInt() ?: return@mapNotNull null
                    k to n.coerceIn(0, 1439)
                }
                ?.toMap()
                ?: emptyMap(),
            lastAppliedDayKey = routineM?.str("lastAppliedDayKey") ?: "",
        ),
        standards = StandardsSettings(
            hypoThreshold = stdM?.num("hypoThreshold")
                ?: DoctorDefaults.HYPO_THRESHOLD,
            hypoMinutes = stdM?.num("hypoMinutes")?.toInt()
                ?: DoctorDefaults.HYPO_MINUTES,
            ketoneThreshold = stdM?.num("ketoneThreshold")
                ?: DoctorDefaults.KETONE_THRESHOLD,
            childWeightKg = stdM?.num("childWeightKg")
                ?: m.num("childWeightKg"),
            glucagonDoseFa = stdM?.str("glucagonDoseFa") ?: "",
            glucagonExpiryDate = stdM?.str("glucagonExpiryDate")
                ?: m.str("glucagonExpiryDate") ?: "",
            sickDayPlanFa = stdM?.str("sickDayPlanFa") ?: "",
            exercisePlanFa = stdM?.str("exercisePlanFa") ?: "",
            bedtimePlanFa = stdM?.str("bedtimePlanFa") ?: "",
        ),
        supplies = SuppliesLite(
            rapidPens = supM?.num("rapidPens") ?: 0.0,
            basalPens = supM?.num("basalPens") ?: 0.0,
            strips = supM?.num("strips") ?: 0.0,
            needles = supM?.num("needles") ?: 0.0,
            lowStrips = supM?.num("lowStrips") ?: 20.0,
            lowNeedles = supM?.num("lowNeedles") ?: 20.0,
            countedAt = supM?.str("countedAt") ?: "",
        ),
        glucagonExpiryDate = m.str("glucagonExpiryDate") ?: "",
        suppliesPenOpenedDate = m.str("suppliesPenOpenedDate")
            ?: supM?.str("penOpenedDate") ?: "",
        suppliesPenExpiryDate = m.str("suppliesPenExpiryDate")
            ?: supM?.str("penExpiryDate") ?: "",
        suppliesStripExpiryDate = m.str("suppliesStripExpiryDate")
            ?: supM?.str("stripExpiryDate") ?: "",
    )
}

/** Merge typed settings into the previous map (unknown keys survive). */
fun settingsToMap(
    s: ManagerSettings, previous: Map<String, Any?>?,
): Map<String, Any?> {
    val out = LinkedHashMap(previous ?: emptyMap())
    val d = s.dose
    out["childName"] = s.childName
    out["childBirthdateJalali"] = s.childBirthdateJalali
    out["askContactName"] = s.askContactName
    out["childWeightKg"] = s.childWeightKg
    out["hypoTreatmentFa"] = s.hypoTreatmentFa
    out["doctorQuestionsFa"] = s.doctorQuestionsFa
    out["penStepBasal"] = s.penStepBasal
    out["useFixedCoefficient"] = s.useFixedCoefficient
    out["fastingWindowMigrated"] = true
    out["fixedCoefficient"] = s.fixedCoefficient
    out["hypoMinutes"] = s.hypoMinutes
    out["twoHourMinutes"] = s.twoHourMinutes
    out["ketonePersistenceMinutes"] = s.ketonePersistenceMinutes
    out["ketoneTestOnFirstHigh"] = s.ketoneTestOnFirstHigh
    out["nightCheckEnabled"] = s.nightCheckEnabled
    out["nightCheckTime"] = s.nightCheckTime
    out["remindNight"] = s.remindNight
    out["glucagonExpiryDate"] = s.glucagonExpiryDate
    out["suppliesPenOpenedDate"] = s.suppliesPenOpenedDate
    out["suppliesPenExpiryDate"] = s.suppliesPenExpiryDate
    out["suppliesStripExpiryDate"] = s.suppliesStripExpiryDate
    val prevDose = (previous?.obj("dose") ?: emptyMap())
    val dose = LinkedHashMap(prevDose)
    dose["coefficients"] = MealKey.entries.associate {
        it.wire to (d.coefficients[it] ?: s.fixedCoefficient)
    }
    /* test48: null = "no separate correction coefficient" must
       survive the round-trip; writing the fixed coefficient here
       silently changed correction dosing. */
    dose["correctionCoefficient"] = d.correctionCoefficient
    dose["threshold"] = d.threshold
    dose["correctionThreshold"] = d.threshold
    dose["correctionDivisor"] = d.correctionDivisor
    dose["roundingStep"] = d.roundingStep
    dose["exactThresholdUp"] = d.exactThresholdUp
    dose["exactThresholdDoctorConfirmed"] = d.exactThresholdDoctorConfirmed
    dose["hypoThreshold"] = d.hypoThreshold
    dose["ketoneThreshold"] = d.ketoneThreshold
    dose["ketoneDoctorConfirmed"] = d.ketoneDoctorConfirmed
    dose["askContactName"] = d.askContactName
    dose["duplicateHours"] = d.duplicateHours
    dose["bedtimeTime"] = d.bedtimeTime
    dose["basalUnits"] = d.basalUnits
    dose["basalTime"] = d.basalTime
    dose["snackRule"] = mapOf(
        "enabled" to d.snackRule.enabled,
        "doctorConfirmed" to d.snackRule.doctorConfirmed,
        "maxFoodUnits" to d.snackRule.maxFoodUnits,
        "glucoseMin" to d.snackRule.glucoseMin,
        "glucoseMax" to d.snackRule.glucoseMax,
        "minMinutesSinceRapid" to d.snackRule.minMinutesSinceRapid,
        "insulinDurationHours" to d.snackRule.insulinDurationHours,
        "mode" to if (d.snackRule.mode == SnackRuleSettings.Mode.COVER) {
            "cover"
        } else "subtract",
    )
    dose["fatProtein"] = mapOf(
        "enabled" to d.fatProtein.enabled,
        "lateCheckEnabled" to d.fatProtein.lateCheckEnabled,
        "lateCheckMinutes" to d.fatProtein.lateCheckMinutes,
        "doseAdjustmentEnabled" to d.fatProtein.doseAdjustmentEnabled,
        "doctorConfirmed" to d.fatProtein.doctorConfirmed,
        "extraInsulinUnits" to d.fatProtein.extraInsulinUnits,
    )
    out["dose"] = dose
    // Flat reference shape the server validates (validate_settings /
    // validate_meal read top-level keys); mirror every dose field.
    out["coefficients"] = dose["coefficients"]
    out["correctionCoefficient"] = d.correctionCoefficient
    out["threshold"] = d.threshold
    out["correctionDivisor"] = d.correctionDivisor
    out["roundingStep"] = d.roundingStep
    out["hypoThreshold"] = d.hypoThreshold
    out["ketoneThreshold"] = d.ketoneThreshold
    out["duplicateHours"] = d.duplicateHours
    out["bedtimeTime"] = d.bedtimeTime
    out["basalUnits"] = d.basalUnits
    out["basalTime"] = d.basalTime
    fun slotMap(slot: AlarmSlot) =
        mapOf("enabled" to slot.enabled, "time" to slot.time)
    out["alarms"] = LinkedHashMap(previous?.obj("alarms") ?: emptyMap()) + mapOf(
        "sound" to s.alarms.sound, "vibrate" to s.alarms.vibrate,
        "bypassSilentDnd" to s.alarms.bypassSilentDnd,
        "repeatMinutes" to s.alarms.repeatMinutes,
        "fasting" to slotMap(s.alarms.fasting),
        "beforeLunch" to slotMap(s.alarms.beforeLunch),
        "beforeSnack" to slotMap(s.alarms.beforeSnack),
        "beforeDinner" to slotMap(s.alarms.beforeDinner),
        "bedtime" to slotMap(s.alarms.bedtime),
        "night" to slotMap(s.alarms.night),
        "basalEnabled" to s.alarms.basalEnabled,
        "twoHourAfterMealEnabled" to s.alarms.twoHourAfterMealEnabled,
        "hypoRetestEnabled" to s.alarms.hypoRetestEnabled,
        "lateFatProteinEnabled" to s.alarms.lateFatProteinEnabled,
        "sickRecheckEnabled" to s.alarms.sickRecheckEnabled,
        "ketoneRecheckEnabled" to s.alarms.ketoneRecheckEnabled,
        "highRecheckEnabled" to s.alarms.highRecheckEnabled,
        "staleGlucoseEnabled" to s.alarms.staleGlucoseEnabled,
        "confirmInsulinEnabled" to s.alarms.confirmInsulinEnabled,
        "familyMessageNotifEnabled" to
            s.alarms.familyMessageNotifEnabled,
        "appUpdateNotifEnabled" to s.alarms.appUpdateNotifEnabled,
        "titrationNotifEnabled" to s.alarms.titrationNotifEnabled,
        "adviceNotifEnabled" to s.alarms.adviceNotifEnabled,
    )
    out["learning"] = LinkedHashMap(previous?.obj("learning") ?: emptyMap()).apply {
        // Preserve server-owned aiEnabled/aiConsentAt/aiPending/aiAnalysis/
        // dismissedSuggestionIds; only typed fields are overwritten.
        put("enabled", s.learning.enabled)
        put("applyToDose", s.learning.applyToDose)
        put("doctorConfirmed", s.learning.doctorConfirmed)
        put("resetAtMs", s.learning.resetAtMs)
    }
    out["routineLearning"] = LinkedHashMap(previous?.obj("routineLearning") ?: emptyMap()).apply {
        put("enabled", s.routineLearning.enabled)
        put(
            "pinnedEvents",
            ir.ckar.diabetesapp.domain.withAlwaysLockedRoutineEvents(
                s.routineLearning.pinnedEvents,
            ).sorted(),
        )
        put("lastAppliedMinutes", s.routineLearning.lastAppliedMinutes)
        put("lastAppliedDayKey", s.routineLearning.lastAppliedDayKey)
    }
    out["doctorTitration"] = mapOf(
        "enabled" to s.doctorTitration.enabled,
        "targetLow" to s.doctorTitration.targetLow,
        "targetHigh" to s.doctorTitration.targetHigh,
        "coefficientSteps" to s.doctorTitration.coefficientSteps,
        "basalStepUnits" to s.doctorTitration.basalStepUnits,
        "appliedKeys" to s.doctorTitration.appliedKeys,
        "orderVersion" to s.doctorTitration.orderVersion,
        /* test57: server-owned record of the last applied change;
           a manager save from a stale typed copy must not wipe it. */
        "lastApplied" to (s.doctorTitration.lastApplied
            ?.let(::titrationAppliedToMap)
            ?: previous?.obj("doctorTitration")?.get("lastApplied")),
        "rapidTiming" to "afterMeal",
        "correctionFormula" to "(glucose-150)/100*coefficient",
        "postMealCorrection" to
            "two hours after breakfast/lunch/dinner, glucose>150: rapid correction again",
    )
    out["standards"] = mapOf(
        "hypoThreshold" to s.standards.hypoThreshold,
        "hypoMinutes" to s.standards.hypoMinutes,
        "ketoneThreshold" to s.standards.ketoneThreshold,
        "childWeightKg" to s.standards.childWeightKg,
        "glucagonDoseFa" to s.standards.glucagonDoseFa,
        "glucagonExpiryDate" to s.standards.glucagonExpiryDate,
        "sickDayPlanFa" to s.standards.sickDayPlanFa,
        "exercisePlanFa" to s.standards.exercisePlanFa,
        "bedtimePlanFa" to s.standards.bedtimePlanFa,
    )
    out["supplies"] = LinkedHashMap(previous?.obj("supplies") ?: emptyMap()) + mapOf(
        "rapidPens" to s.supplies.rapidPens,
        "basalPens" to s.supplies.basalPens,
        "strips" to s.supplies.strips,
        "needles" to s.supplies.needles,
        "lowStrips" to s.supplies.lowStrips,
        "lowNeedles" to s.supplies.lowNeedles,
        "countedAt" to s.supplies.countedAt,
        "penOpenedDate" to s.suppliesPenOpenedDate,
        "penExpiryDate" to s.suppliesPenExpiryDate,
        "stripExpiryDate" to s.suppliesStripExpiryDate,
    )
    // Server-schema aliases (validate_settings reads these names).
    out["hypoTreatment"] = s.hypoTreatmentFa
    out["doctorQuestions"] = s.doctorQuestionsFa
    out["exactThresholdBehavior"] = if (d.exactThresholdUp) "up" else "down"
    out["exactThresholdDoctorConfirmed"] = d.exactThresholdDoctorConfirmed
    out["ketoneDoctorConfirmed"] = d.ketoneDoctorConfirmed
    out["snackRule"] = snackRuleSettingsMap(d.snackRule)
    out["fatProtein"] = fatProteinSettingsMap(d.fatProtein)
    // Complete server-schema blocks on EVERY save (fresh install
    // included): reminders.basal/beforeMeal/twoHour/bedtime/night and
    // emergency.doctorName/doctorPhone/parentPhone/hospital/notes.
    // Previous values for fields this screen does not edit survive.
    val prevReminders = previous?.obj("reminders") ?: emptyMap()
    out["reminders"] = LinkedHashMap(prevReminders).apply {
        put("basal", s.alarms.basalEnabled)
        put("beforeMeal", s.alarms.fasting.enabled ||
            s.alarms.beforeLunch.enabled || s.alarms.beforeDinner.enabled)
        put("twoHour", s.alarms.twoHourAfterMealEnabled)
        put("bedtime", s.alarms.bedtime.enabled)
        put("night", s.nightCheckEnabled)
        put("fasting", s.alarms.fasting.enabled)
        put("beforeLunch", s.alarms.beforeLunch.enabled)
        put("beforeDinner", s.alarms.beforeDinner.enabled)
    }
    val prevEmergency = previous?.obj("emergency") ?: emptyMap()
    out["emergency"] = LinkedHashMap(prevEmergency).apply {
        putIfAbsent("doctorName", "")
        putIfAbsent("doctorPhone", "")
        putIfAbsent("parentPhone", "")
        putIfAbsent("hospital", "")
        putIfAbsent("notes", "")
        put("hypoTreatmentFa", s.hypoTreatmentFa)
    }
    if (!out.containsKey("settingsUpdatedAt")) {
        out["settingsUpdatedAt"] = previous?.get("settingsUpdatedAt")
    }
    @Suppress("UNCHECKED_CAST")
    val alarmsOut = LinkedHashMap(out["alarms"] as Map<String, Any?>)
    alarmsOut["basal"] = mapOf("enabled" to s.alarms.basalEnabled)
    alarmsOut["twoHourAfterMeal"] =
        mapOf("enabled" to s.alarms.twoHourAfterMealEnabled)
    alarmsOut["hypoRetest"] = mapOf("enabled" to s.alarms.hypoRetestEnabled)
    out["alarms"] = alarmsOut
    @Suppress("UNCHECKED_CAST")
    val learnOut = LinkedHashMap(out["learning"] as Map<String, Any?>)
    learnOut.putIfAbsent("aiEnabled", false)
    learnOut.putIfAbsent("aiConsentAt", null)
    learnOut.putIfAbsent("dismissedSuggestionIds", emptyList<String>())
    learnOut.putIfAbsent("aiPending", null)
    learnOut.putIfAbsent("aiAnalysis", null)
    learnOut["resetAt"] = s.learning.resetAtMs?.let {
        java.time.Instant.ofEpochMilli(it).toString()
    }
    out["learning"] = learnOut
    return out
}

/* test57: doctorTitration.lastApplied wire shape
 * {key, kind, from, to, atMs, reasonFa}. Reading tolerates the
 * kind spellings a server might use (BASAL_UP / basal_up /
 * basalUp) and from/to aliases; a garbled record reads as null
 * rather than inventing a change. */
fun titrationKindFromWire(raw: String?): TitrationKind? =
    when (raw?.trim()?.lowercase()?.replace("-", "_")) {
        "basal_up", "basalup" -> TitrationKind.BASAL_UP
        "basal_down", "basaldown" -> TitrationKind.BASAL_DOWN
        "coefficient_up", "coefficientup", "coeff_up" ->
            TitrationKind.COEFFICIENT_UP
        "coefficient_down", "coefficientdown", "coeff_down" ->
            TitrationKind.COEFFICIENT_DOWN
        else -> null
    }

fun titrationAppliedFromMap(m: Map<String, Any?>?): TitrationApplied? {
    if (m == null) return null
    val key = m.str("key")?.takeIf { it.isNotBlank() } ?: return null
    val kind = titrationKindFromWire(m.str("kind")) ?: return null
    val from = m.num("from") ?: m.num("fromValue") ?: return null
    val to = m.num("to") ?: m.num("toValue") ?: return null
    if (!from.isFinite() || !to.isFinite()) return null
    val atMs = m.num("atMs")?.toLong()
        ?: m.str("at")?.let {
            runCatching { java.time.Instant.parse(it).toEpochMilli() }
                .getOrNull()
        } ?: 0L
    return TitrationApplied(
        key = key, kind = kind, fromValue = from, toValue = to,
        atMs = atMs, reasonFa = m.str("reasonFa") ?: "",
    )
}

fun titrationAppliedToMap(a: TitrationApplied): Map<String, Any?> =
    mapOf(
        "key" to a.key,
        "kind" to a.kind.name,
        "from" to a.fromValue,
        "to" to a.toValue,
        "atMs" to a.atMs,
        "reasonFa" to a.reasonFa,
    )

/* Manager PIN: PBKDF2 hash only, stored via SecretStore (Keystore).
 * The PIN itself is never persisted and never queued. */
object PinHash {
    private const val ITERATIONS = 60_000
    fun hash(pin: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val dk = derive(pin, salt, ITERATIONS)
        val enc = Base64.getEncoder()
        return "pbkdf2:$ITERATIONS:${enc.encodeToString(salt)}:" +
            enc.encodeToString(dk)
    }
    fun verify(pin: String, stored: String): Boolean {
        val parts = stored.split(":")
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        /* test48: a corrupt migrated hash must fail closed, never
           throw or burn CPU on absurd iteration counts. */
        val iter = parts[1].toIntOrNull() ?: return false
        if (iter !in 10_000..600_000) return false
        val dec = Base64.getDecoder()
        val salt = runCatching { dec.decode(parts[2]) }.getOrNull()
            ?: return false
        val expected = runCatching { dec.decode(parts[3]) }.getOrNull()
            ?: return false
        if (salt.size !in 8..64 || expected.size !in 16..64) return false
        val derived = runCatching { derive(pin, salt, iter) }
            .getOrNull() ?: return false
        return MessageDigest.isEqual(derived, expected)
    }
    private fun derive(pin: String, salt: ByteArray, iter: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, iter, 256))
            .encoded
}

fun snackRuleSettingsMap(s: ir.ckar.diabetesapp.domain.SnackRuleSettings):
    Map<String, Any?> = mapOf(
    "enabled" to s.enabled, "doctorConfirmed" to s.doctorConfirmed,
    "maxFoodUnits" to s.maxFoodUnits, "glucoseMin" to s.glucoseMin,
    "glucoseMax" to s.glucoseMax,
    "minMinutesSinceRapid" to s.minMinutesSinceRapid,
    "insulinDurationHours" to s.insulinDurationHours,
    "mode" to s.mode.name.lowercase(),
)

fun fatProteinSettingsMap(s: ir.ckar.diabetesapp.domain.FatProteinSettings):
    Map<String, Any?> = mapOf(
    "enabled" to s.enabled, "lateCheckEnabled" to s.lateCheckEnabled,
    "lateCheckMinutes" to s.lateCheckMinutes,
    "doseAdjustmentEnabled" to s.doseAdjustmentEnabled,
    "doctorConfirmed" to s.doctorConfirmed,
    "extraInsulinUnits" to s.extraInsulinUnits,
)
