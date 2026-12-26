import { describe, expect, test } from "bun:test";
import { DEFAULT_ALARMS, dueAlarms } from "./alarms";
import { calculateDose, type DoseSettings } from "./dose-engine";
import { DEFAULT_SNACK_RULE } from "./snack-rule";
import { tehranWallToIso } from "./tehran-time";

/* Every state of a day, Tehran clock. Neutral example settings
   (coefficient 1.0, correction above 150, hypo <70) — not a doctor
   order. */
const SETTINGS: DoseSettings = {
  coefficients: { breakfast: 1, lunch: 1, dinner: 1, snack: 1 },
  correctionCoefficient: null, threshold: 150, correctionDivisor: 100,
  roundingStep: 1, exactThresholdBehavior: "down",
  exactThresholdDoctorConfirmed: false, hypoThreshold: 70,
  ketoneThreshold: 250, ketoneDoctorConfirmed: false,
  askContactName: "", duplicateHours: 3, bedtimeTime: "22:00",
  snackRule: { ...DEFAULT_SNACK_RULE, doctorConfirmed: true },
};

const at = (wall: string) => new Date(tehranWallToIso(`2026-12-25T${wall}`) as string);
const alarmsAt = (wall: string, entries: Parameters<typeof dueAlarms>[0]["entries"] = [],
  night = false) => dueAlarms({
  now: at(wall),
  alarms: { ...DEFAULT_ALARMS, night: { enabled: night, time: "03:00" } },
  basalTime: "11:00", twoHourMinutes: 120, entries, snoozedUntil: {},
  hypoMinutes: 15,
}).map((a) => a.id.split(":")[0]);

describe("day states (Tehran clock)", () => {
  test("fasting 07:30 alarm due, cleared by a fasting reading", () => {
    expect(alarmsAt("07:35")).toContain("fasting");
    expect(alarmsAt("07:35", [{
      kind: "glucose", status: "done",
      occurredAt: at("07:32").toISOString(), label: "ناشتا / قبل صبحانه",
    }])).not.toContain("fasting");
  });

  test("breakfast dose: glucose 132, 45g carbs -> 3 units (round down)", () => {
    const r = calculateDose(132, 3, "breakfast", SETTINGS,
      { entryIso: at("07:45").toISOString(), lastRapid: null });
    expect(r.outcome).toBe("normal");
    expect(r.suggestedUnits).toBe(3);
  });

  test("2h after breakfast alarm due at 09:45 for a 07:45 dose", () => {
    const entries = [{
      kind: "meal", status: "injected", occurredAt: at("07:45").toISOString(),
    }];
    expect(alarmsAt("09:44", entries)).not.toContain("twoHour");
    expect(alarmsAt("09:46", entries)).toContain("twoHour");
  });

  test("basal 11:00 alarm due when not recorded, cleared when recorded", () => {
    expect(alarmsAt("11:05")).toContain("basal");
    expect(alarmsAt("11:05", [{
      kind: "basal", status: "done", occurredAt: at("11:01").toISOString(),
    }])).not.toContain("basal");
    expect(alarmsAt("10:55")).not.toContain("basal");
  });

  test("before lunch 12:30 alarm; lunch 75g at 132 -> 5 units", () => {
    expect(alarmsAt("12:35")).toContain("beforeLunch");
    const r = calculateDose(132, 5, "lunch", SETTINGS, {
      entryIso: at("13:00").toISOString(),
      lastRapid: { units: 3, atIso: at("07:45").toISOString() },
    });
    expect(r.suggestedUnits).toBe(5);
  });

  test("2h after lunch alarm; snack acceptance scenario -> no separate", () => {
    const entries = [{
      kind: "meal", status: "injected", occurredAt: at("13:00").toISOString(),
    }];
    expect(alarmsAt("15:01", entries)).toContain("twoHour");
    // Fixed model alone: glucose 132, 2h after 6u lunch, ~22.5g snack
    // says «نزن». Learning only suggests otherwise by default
    // (learning.test.ts).
    const r = calculateDose(132, 1.5, "snack", SETTINGS, {
      entryIso: at("15:00").toISOString(),
      lastRapid: { units: 6, atIso: at("13:00").toISOString() },
    });
    expect(r.outcome).toBe("no_separate");
    expect(r.suggestedUnits).toBe(0);
  });

  test("before snack 16:30 and before dinner 19:00 alarms", () => {
    expect(alarmsAt("16:35")).toContain("beforeSnack");
    expect(alarmsAt("19:05")).toContain("beforeDinner");
  });

  test("dinner 45g at 250 -> 4 units with ketone alert; 2h alarm after", () => {
    const r = calculateDose(250, 3, "dinner", SETTINGS, {
      entryIso: at("19:30").toISOString(),
      lastRapid: { units: 6, atIso: at("13:00").toISOString() },
    });
    expect(r.suggestedUnits).toBe(4);
    expect(r.ketoneAlert).toBe(true);
    const entries = [{
      kind: "meal", status: "injected", occurredAt: at("19:30").toISOString(),
    }];
    expect(alarmsAt("21:31", entries)).toContain("twoHour");
  });

  test("bedtime 22:00 alarm; 3am alarm only when doctor enabled it", () => {
    expect(alarmsAt("22:05")).toContain("bedtime");
    expect(alarmsAt("03:05", [], false)).not.toContain("night");
    expect(alarmsAt("03:05", [], true)).toContain("night");
    expect(alarmsAt("06:05", [], true)).not.toContain("night");
  });

  test("hypo retest alarm 15 minutes after treatment start", () => {
    const due = dueAlarms({
      now: at("15:16"), alarms: DEFAULT_ALARMS, basalTime: "11:00",
      twoHourMinutes: 120, entries: [], snoozedUntil: {},
      hypoStartedAt: at("15:00").toISOString(), hypoMinutes: 15,
    }).map((a) => a.id.split(":")[0]);
    expect(due).toContain("hypoRetest");
  });
});
