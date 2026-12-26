/* Regression tests for the 1.8.20 independent-review fixes (A-D). */
import { describe, expect, test } from "bun:test";
import { calculateDose, labelFoodUnits, type DoseSettings, type MealKey } from "./dose-engine";
import { DEFAULT_SNACK_RULE } from "./snack-rule";
import { decideBedtimeCheck } from "./bedtime-check";
import { bedtimePlanFa, exercisePlanFa, hypoPlanFa } from "./standards";
import { searchFoods } from "./food-search";
import { computeLearning, DEFAULT_LEARNING } from "./learning";
import {
  DEFAULT_ALARMS, dueAlarms, nativeCheckRepeatTimes,
} from "./alarms";
import { classifySyncError, syncNetworkErrorMessage } from "./platform";
import foodBankRaw from "./food-bank.json";

const tehran = (time: string, day = "2026-12-26") =>
  new Date(`${day}T${time}:00+03:30`).toISOString();
const settings: DoseSettings = {
  coefficients: { breakfast: 1.2, lunch: 1.2, dinner: 1.2, snack: 1.2 },
  correctionCoefficient: null, threshold: 150, correctionDivisor: 100,
  roundingStep: 1, exactThresholdBehavior: "down",
  exactThresholdDoctorConfirmed: false, hypoThreshold: 70,
  ketoneThreshold: 250, ketoneDoctorConfirmed: false, askContactName: "",
  duplicateHours: 3, bedtimeTime: "22:00",
  snackRule: { ...DEFAULT_SNACK_RULE },
};
const ctx = {
  entryIso: tehran("13:00"), lastRapid: null, recentRapids: [],
};

describe("A1-A3 engine warnings reach the UI list", () => {
  test("A1 fresh glucose 300 carries a ketone warning", () => {
    const r = calculateDose(300, 2, "lunch", settings, ctx);
    expect(r.warningsFa.some((w) => w.includes("کتون"))).toBe(true);
  });
  test("A2 accumulated zero-dose carbs warn", () => {
    const r = calculateDose(140, 1, "snack", settings,
      { ...ctx, recentZeroDoseCarbG: 18 });
    expect(r.warningsFa.some((w) => w.includes("بدون انسولین جدا"))).toBe(true);
  });
  test("A3 pending insulin warns", () => {
    const r = calculateDose(140, 2, "lunch", settings,
      { ...ctx, pendingInsulin: true });
    expect(r.warningsFa.some((w) => w.includes("هنوز معلوم نیست"))).toBe(true);
  });
});

describe("A6-A10 engine/standards", () => {
  test("B1 prototype meal key asks, never doses", () => {
    const r = calculateDose(200, 2, "constructor" as MealKey, settings, ctx);
    expect(r.outcome).toBe("ask");
    expect(r.suggestedUnits).toBe(0);
  });
  test("A8 label invalid is null, explicit zero is zero", () => {
    expect(labelFoodUnits(Number.NaN, 100, 50)).toBeNull();
    expect(labelFoodUnits(30, 0, 50)).toBeNull();
    expect(labelFoodUnits(0, 100, 50)).toBe(0);
    expect(labelFoodUnits(30, 100, 50)).toBe(1);
  });
  test("A9 learning disabled has no similarHigh", () => {
    const s = computeLearning([], {
      beforeIso: tehran("13:00"), insulinDurationHours: 4,
      correctionDivisor: 100, coefficients: settings.coefficients,
      hypoThreshold: 70,
      settings: { ...DEFAULT_LEARNING, enabled: false },
    });
    expect(s.similarHigh).toBeNull();
  });
  test("A6 bedtime exact age 60:20 is stale; ketone threshold from settings", () => {
    const now = new Date(tehran("22:00"));
    const stale = decideBedtimeCheck({
      now, entries: [], twoHourMinutes: 120,
      lastReading: { value: 140, measuredAtIso: new Date(now.getTime() - (60 * 60 + 20) * 1000).toISOString() },
    });
    expect(stale.kind).toBe("test");
    const high = decideBedtimeCheck({
      now, entries: [], twoHourMinutes: 120, ketoneThreshold: 300,
      lastReading: { value: 280, measuredAtIso: tehran("21:50") },
    });
    expect(high.kind).toBe("fresh");
  });
  test("A7 standards use settings thresholds/minutes", () => {
    const s = { hypoThreshold: 80, hypoMinutes: 10, ketoneThreshold: 300 };
    expect(hypoPlanFa(s)).toContain("۱۰ دقیقه");
    expect(hypoPlanFa(s)).toContain("۸۰");
    expect(exercisePlanFa(320, s)).toContain("۳۰۰");
    expect(bedtimePlanFa(95, s)).toContain("پایین");
  });
  test("A10 exact threshold confirmed/up and separate correction coefficient", () => {
    const up = calculateDose(150, 1.875, "lunch", {
      ...settings, roundingStep: 0.5, exactThresholdBehavior: "up",
      exactThresholdDoctorConfirmed: true,
    }, ctx);
    expect(up.direction).toBe("up");
    expect(up.correction).toBe(0);
    expect(up.suggestedUnits).toBe(2.5);
    const sep = calculateDose(250, 0, "lunch", {
      ...settings, correctionCoefficient: 0.6,
    }, ctx);
    expect(sep.correction).toBeCloseTo(0.6, 6);
  });
  test("C13 tea/soda search puts unsweetened first", () => {
    const items = (foodBankRaw as unknown as {
      items: { id: string; name_fa: string; category_fa: string }[];
    }).items;
    expect(searchFoods(items, "چای")[0]?.id).toBe("unsweetened-tea");
    expect(searchFoods(items, "نوشابه")[0]?.id).toBe("diet-soda");
  });
});

describe("D1/D5/D8/D17 alarms and sync errors", () => {
  test("D1 repeats continue past due+76 and stop at horizon", () => {
    const due = new Date(tehran("10:00"));
    const times = nativeCheckRepeatTimes({
      dueAt: due, now: new Date(due.getTime() + 76 * 60000),
      repeatMinutes: 15, kind: "twoHour",
    });
    expect(times.length).toBeGreaterThan(0);
    expect(times[times.length - 1]!.getTime())
      .toBeLessThanOrEqual(due.getTime() + 240 * 60000);
    const hypo = nativeCheckRepeatTimes({
      dueAt: due, now: new Date(due.getTime() + 181 * 60000),
      repeatMinutes: 15, kind: "hypoRetest",
    });
    expect(hypo.length).toBe(0);
  });
  test("D5 bedtime slot 23:30 still due at 00:10, cleared by 00:05 reading", () => {
    const alarms = {
      ...DEFAULT_ALARMS,
      fasting: { enabled: false, time: "07:30" },
      beforeLunch: { enabled: false, time: "12:30" },
      beforeSnack: { enabled: false, time: "16:30" },
      beforeDinner: { enabled: false, time: "19:00" },
      bedtime: { enabled: true, time: "23:30" },
      basal: { enabled: false },
    };
    const base = {
      now: new Date(tehran("00:10", "2026-12-27")), alarms,
      basalTime: "08:00", twoHourMinutes: 120, snoozedUntil: {},
    };
    expect(dueAlarms({ ...base, entries: [] })
      .some((a) => a.id === "bedtime")).toBe(true);
    expect(dueAlarms({
      ...base,
      entries: [{
        kind: "glucose", status: "done", glucose: 140,
        occurredAt: tehran("00:05", "2026-12-27"),
      }],
    }).some((a) => a.id === "bedtime")).toBe(false);
  });
  test("D8 non-JSON 200 is a server error naming the endpoint", () => {
    const c = classifySyncError(new SyntaxError("Unexpected token < in JSON"));
    expect(c.kind).toBe("server");
    expect(c.messageFa).toContain("/actions");
  });
  test("D17 long token-like detail is masked, plain words stay", () => {
    const msg = syncNetworkErrorMessage(
      new Error("ConnectException failed token abc123def456ghi789jkl"));
    expect(msg).toContain("ConnectException");
    expect(msg).not.toContain("abc123def456");
  });
});

describe("B.AI round-1 valid findings", () => {
  test("duplicate warning from recentRapids when lastRapid invalid", () => {
    const r = calculateDose(200, 2, "lunch", settings, {
      ...ctx, lastRapid: null,
      recentRapids: [{ units: 4, atIso: tehran("12:40") }],
    });
    expect(r.duplicateWarning).toBe(true);
  });
  test("context-only snack does not clear before-lunch slot", () => {
    const alarms = {
      ...DEFAULT_ALARMS,
      fasting: { enabled: false, time: "07:30" },
      beforeSnack: { enabled: false, time: "16:30" },
      beforeDinner: { enabled: false, time: "19:00" },
      bedtime: { enabled: false, time: "22:00" },
      basal: { enabled: false },
    };
    const due = dueAlarms({
      now: new Date(tehran("12:40")), alarms, basalTime: "08:00",
      twoHourMinutes: 120, snoozedUntil: {},
      entries: [{
        kind: "meal", status: "no_insulin", glucose: 140,
        glucoseContextOnly: true, occurredAt: tehran("12:35"),
      }],
    });
    expect(due.some((a) => a.id === "beforeLunch")).toBe(true);
  });
  test("basal 23:30 still due at 00:10", () => {
    const alarms = {
      ...DEFAULT_ALARMS,
      fasting: { enabled: false, time: "07:30" },
      beforeLunch: { enabled: false, time: "12:30" },
      beforeSnack: { enabled: false, time: "16:30" },
      beforeDinner: { enabled: false, time: "19:00" },
      bedtime: { enabled: false, time: "22:00" },
    };
    const due = dueAlarms({
      now: new Date(tehran("00:10", "2026-12-27")), alarms,
      basalTime: "23:30", twoHourMinutes: 120, snoozedUntil: {},
      entries: [],
    });
    expect(due.some((a) => a.id === "basal")).toBe(true);
  });
});
