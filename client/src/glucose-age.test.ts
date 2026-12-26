import { describe, expect, test } from "bun:test";
import { assessGlucoseAge, lastMeasuredReading } from "./glucose-age";

const tehran = (time: string) =>
  new Date(`2026-12-26T${time}:00+03:30`).toISOString();

describe("glucose freshness", () => {
  test("190 at 14:55 reused at 15:10 for zero-unit chicken+salad: no fresh test", () => {
    const a = assessGlucoseAge({
      measuredAtIso: tehran("14:55"), nowIso: tehran("15:10"), foodUnits: 0,
    });
    expect(a.ageMinutes).toBe(15);
    expect(a.needsFresh).toBe(false);
    expect(a.zeroUnitOk).toBe(true);
  });
  test("old reading + carb snack needs fresh test", () => {
    const a = assessGlucoseAge({
      measuredAtIso: tehran("14:55"), nowIso: tehran("15:40"), foodUnits: 1,
    });
    expect(a.ageMinutes).toBe(45);
    expect(a.stale).toBe(true);
    expect(a.needsFresh).toBe(true);
  });
  test("old reading + zero-unit food still ok, age shown honestly", () => {
    const a = assessGlucoseAge({
      measuredAtIso: tehran("14:55"), nowIso: tehran("16:30"), foodUnits: 0,
    });
    expect(a.stale).toBe(true);
    expect(a.needsFresh).toBe(false);
  });
  test("exactly 30 minutes is still fresh", () => {
    const a = assessGlucoseAge({
      measuredAtIso: tehran("14:55"), nowIso: tehran("15:25"), foodUnits: 2,
    });
    expect(a.stale).toBe(false);
    expect(a.needsFresh).toBe(false);
  });
});

import { calculateDose } from "./dose-engine";
import { DEFAULT_SNACK_RULE } from "./snack-rule";

describe("zero-unit snack with stale context glucose", () => {
  test("chicken+salad 45 min after 190: no correction dose from old reading", () => {
    const dose = calculateDose(190, 0, "snack", {
      coefficients: { breakfast: 1.2, lunch: 1.2, dinner: 1.2, snack: 1.2 },
      correctionCoefficient: null, threshold: 150, correctionDivisor: 100,
      roundingStep: 1, exactThresholdBehavior: "down",
      exactThresholdDoctorConfirmed: false, hypoThreshold: 70,
      ketoneThreshold: 250, ketoneDoctorConfirmed: false,
      askContactName: "", duplicateHours: 3, bedtimeTime: "22:00",
      snackRule: { ...DEFAULT_SNACK_RULE, doctorConfirmed: true },
    }, {
      entryIso: tehran("15:40"), glucoseContextOnly: true,
      lastRapid: { units: 6, atIso: tehran("12:59") },
    });
    expect(dose.suggestedUnits).toBe(0);
    expect(dose.correction).toBe(0);
    expect(dose.outcome).toBe("no_separate");
  });
});

describe("zero-unit snack with fresh context glucose", () => {
  test("chicken 10 min after 190: previous reading never enters calculation", () => {
    const dose = calculateDose(190, 0, "snack", {
      coefficients: { breakfast: 1.2, lunch: 1.2, dinner: 1.2, snack: 1.2 },
      correctionCoefficient: null, threshold: 150, correctionDivisor: 100,
      roundingStep: 1, exactThresholdBehavior: "down",
      exactThresholdDoctorConfirmed: false, hypoThreshold: 70,
      ketoneThreshold: 250, ketoneDoctorConfirmed: false,
      askContactName: "", duplicateHours: 3, bedtimeTime: "22:00",
      snackRule: { ...DEFAULT_SNACK_RULE, doctorConfirmed: true },
    }, {
      entryIso: tehran("15:05"), glucoseContextOnly: true,
      lastRapid: { units: 6, atIso: tehran("12:59") },
    });
    expect(dose.suggestedUnits).toBe(0);
    expect(dose.correction).toBe(0);
    expect(dose.formulaUnits).toBe(0);
    expect(dose.outcome).toBe("no_separate");
  });
});

describe("lastMeasuredReading: context glucose never becomes a reading", () => {
  const entries = [
    { kind: "meal", occurredAt: tehran("15:43"),
      payload: { meal: "snack", glucose: 190, glucoseContextOnly: true } },
    { kind: "glucose", occurredAt: tehran("14:55"),
      payload: { glucose: 190, label: "دو ساعت بعد" } },
  ];
  test("190 measured 14:55, chicken snack 15:43: last reading stays 14:55", () => {
    const r = lastMeasuredReading(entries);
    expect(r?.value).toBe(190);
    expect(r?.measuredAtIso).toBe(tehran("14:55"));
  });
  test("context entry with stored measured-at points back, not to snack time", () => {
    const r = lastMeasuredReading([
      { kind: "meal", occurredAt: tehran("15:43"),
        payload: { glucose: 190, glucoseContextOnly: true,
          glucoseMeasuredAt: tehran("14:55") } },
    ]);
    expect(r?.measuredAtIso).toBe(tehran("14:55"));
  });
  test("normal meal pre-glucose still counts at meal time", () => {
    const r = lastMeasuredReading([
      { kind: "meal", occurredAt: tehran("13:00"),
        payload: { glucose: 130 } },
    ]);
    expect(r?.measuredAtIso).toBe(tehran("13:00"));
  });
});
