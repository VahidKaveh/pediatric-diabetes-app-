import { describe, expect, test } from "bun:test";
import { computeLearning, type LearningEntry } from "./learning";

/* Server copy must stay identical to the client learning core:
   same fields (dataState/morningRise/hypo/foodPatterns), same
   suggestion confidence + counts. */
const tehran = (day: string, time: string) =>
  new Date(`${day}T${time}:00+03:30`).toISOString();

describe("server learning parity", () => {
  test("morning rise, dataState and suggestion counts exist server-side", () => {
    const entries: LearningEntry[] = [];
    const pairs: [string, number, number][] = [
      ["2026-12-21", 151, 230], ["2026-12-22", 160, 225],
      ["2026-12-23", 158, 222],
    ];
    pairs.forEach(([day, night, fasting], i) => {
      entries.push({ id: i * 2, kind: "glucose", status: "done",
        occurredAt: tehran(day, "03:00"),
        payload: { glucose: night, label: "۳ بامداد" } });
      entries.push({ id: i * 2 + 1, kind: "glucose", status: "done",
        occurredAt: tehran(day, "10:40"),
        payload: { glucose: fasting, label: "ناشتا / قبل صبحانه" } });
    });
    const learned = computeLearning(entries, {
      settings: { enabled: true, resetAt: null },
      beforeIso: tehran("2026-12-24", "12:00"),
      insulinDurationHours: 4, correctionDivisor: 100,
      coefficients: { breakfast: 1, lunch: 1, dinner: 1, snack: 1 },
      hypoThreshold: 70,
    });
    expect(learned.dataState).toBe("insufficient");
    expect(learned.morningRise.pairs).toBe(3);
    expect(learned.hypoCount14d).toBe(0);
    expect(learned.basalTiming.count).toBe(0);
    expect(Array.isArray(learned.foodPatterns)).toBe(true);
    const s = learned.suggestions.find((x) => x.id === "morning-rise");
    expect(s?.sampleCount).toBe(3);
    expect(s?.patternCount).toBe(3);
    expect(s?.confidence).toBe("medium");
  });
});
