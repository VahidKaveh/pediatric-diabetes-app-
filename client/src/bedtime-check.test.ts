import { describe, expect, test } from "bun:test";
import { decideBedtimeCheck, type BedtimeEntryLite } from "./bedtime-check";

const at = (time: string) => new Date(`2026-12-26T${time}:00+03:30`);
const dinner: BedtimeEntryLite = {
  kind: "meal", status: "no_insulin", occurredAt: at("19:00").toISOString(),
  meal: "dinner", foodUnits: 0.25, glucose: 160,
};
const decide = (now: string, entries: BedtimeEntryLite[],
  last: { value: number; time: string } | null) => decideBedtimeCheck({
  now: at(now), entries, twoHourMinutes: 120,
  lastReading: last ? { value: last.value, measuredAtIso: at(last.time).toISOString() } : null,
});

describe("bedtime «به‌زودی می‌خوابد»", () => {
  test("two-hour reading 40 min ago is fresh: no new fingerstick", () => {
    const d = decide("21:40", [dinner], { value: 170, time: "21:00" });
    expect(d.kind).toBe("fresh");
    if (d.kind === "fresh") { expect(d.value).toBe(170); expect(d.ageMinutes).toBe(40); }
  });
  test("reading 61+ min old is stale: test", () => {
    const d = decide("22:05", [dinner], { value: 170, time: "21:00" });
    expect(d).toMatchObject({ kind: "test", reason: "stale", lastValue: 170 });
  });
  test("exactly 60 min is still fresh", () => {
    expect(decide("22:00", [dinner], { value: 170, time: "21:00" }).kind).toBe("fresh");
  });
  test("pre-dinner reading never covers bedtime (meal after it)", () => {
    const d = decide("19:50", [dinner], { value: 160, time: "19:00" });
    expect(d).toMatchObject({ kind: "test", reason: "meal_after" });
  });
  test("no reading at all: test", () => {
    expect(decide("21:30", [dinner], null))
      .toMatchObject({ kind: "test", reason: "none" });
  });
  test("two-hour check due in 20 min merges into one test now", () => {
    // Dinner 19:00, check due 21:00; last reading 17:06 (212).
    const d = decide("20:40", [dinner], { value: 190, time: "19:30" });
    expect(d).toMatchObject({ kind: "test", reason: "merged_two_hour" });
  });
  test("zero-carb snack after reading stales it (B13)", () => {
    const snack: BedtimeEntryLite = { kind: "meal", status: "no_insulin",
      occurredAt: at("21:20").toISOString(), meal: "snack", foodUnits: 0, glucose: null };
    expect(decide("21:40", [dinner, snack], { value: 170, time: "21:00" }))
      .toMatchObject({ kind: "test", reason: "meal_after" });
  });
  test("carb snack after reading stales it", () => {
    const snack: BedtimeEntryLite = { kind: "meal", status: "no_insulin",
      occurredAt: at("21:20").toISOString(), meal: "snack", foodUnits: 1, glucose: null };
    expect(decide("21:40", [dinner, snack], { value: 170, time: "21:00" }))
      .toMatchObject({ kind: "test", reason: "meal_after" });
  });
});
