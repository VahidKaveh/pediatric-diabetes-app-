import { describe, expect, test } from "bun:test";
import { snackFlowMessageFa, snackFlowState } from "./snack-flow";

const tehran = (time: string) =>
  new Date(`2026-12-26T${time}:00+03:30`).toISOString();

/* The real-phone case (2026-12-26 15:48): milk chosen, last glucose
   190 at 14:55, 51 minutes old. One state, one message, empty field. */
describe("snack flow state", () => {
  test("carb food + glucose 51 minutes old needs a fresh test", () => {
    const s = snackFlowState({
      foodUnits: 1, hasUnknownCarbs: false,
      lastGlucose: { value: 190, measuredAtIso: tehran("14:55") },
      nowIso: tehran("15:46"),
    });
    expect(s.kind).toBe("carb_needs_fresh");
    expect(s.ageMinutes).toBe(51);
    expect(snackFlowMessageFa(s)).toBe(
      "این خوراکی کربوهیدرات دارد و قند قبلی ۱۹۰ ساعت ۱۴:۵۵ (۵۱ دقیقه پیش) است؛ قند تازه بگیر.");
  });

  test("carb food + no glucose at all needs a fresh test", () => {
    const s = snackFlowState({
      foodUnits: 1, hasUnknownCarbs: false, lastGlucose: null,
      nowIso: tehran("15:46"),
    });
    expect(s.kind).toBe("carb_needs_fresh");
    expect(s.ageMinutes).toBeNull();
    expect(snackFlowMessageFa(s)).toBe(
      "این خوراکی کربوهیدرات دارد و قند تازه نداریم؛ قند تازه بگیر.");
  });

  test("carb food + glucose 31 minutes old is stale, 30 is fresh", () => {
    const at = (now: string) => snackFlowState({
      foodUnits: 1, hasUnknownCarbs: false,
      lastGlucose: { value: 190, measuredAtIso: tehran("14:55") },
      nowIso: tehran(now),
    });
    expect(at("15:26").kind).toBe("carb_needs_fresh");
    expect(at("15:25").kind).toBe("carb_fresh");
  });

  test("carb food + fresh glucose proceeds showing value and time", () => {
    const s = snackFlowState({
      foodUnits: 1, hasUnknownCarbs: false,
      lastGlucose: { value: 190, measuredAtIso: tehran("14:55") },
      nowIso: tehran("15:05"),
    });
    expect(s.kind).toBe("carb_fresh");
    expect(snackFlowMessageFa(s)).toBe(
      "قند ۱۹۰ ساعت ۱۴:۵۵ (۱۰ دقیقه پیش) برای حساب استفاده می‌شود.");
  });

  test("zero-carb food never asks for a fresh test, old or fresh", () => {
    for (const now of ["15:05", "15:46", "19:00"]) {
      const s = snackFlowState({
        foodUnits: 0, hasUnknownCarbs: false,
        lastGlucose: { value: 190, measuredAtIso: tehran("14:55") },
        nowIso: tehran(now),
      });
      expect(s.kind).toBe("zero_carb");
      if (now === "15:05") {
        // Fresh reading DOES enter the correction (A5); only stale is info-only.
        expect(snackFlowMessageFa(s)).toContain("اصلاحی دستور پزشک حساب می‌شود");
      } else {
        expect(snackFlowMessageFa(s)).toContain("قند تازه بگیر تا اصلاحی حساب شود");
      }
    }
  });

  test("zero-carb food with no previous glucose stays zero-carb", () => {
    const s = snackFlowState({
      foodUnits: 0, hasUnknownCarbs: false, lastGlucose: null,
      nowIso: tehran("15:46"),
    });
    expect(s.kind).toBe("zero_carb");
    expect(s.lastGlucose).toBeNull();
  });

  test("unknown carbs are never zero: stale glucose needs fresh", () => {
    const s = snackFlowState({
      foodUnits: 0, hasUnknownCarbs: true,
      lastGlucose: { value: 190, measuredAtIso: tehran("14:55") },
      nowIso: tehran("15:46"),
    });
    expect(s.kind).toBe("carb_needs_fresh");
    expect(snackFlowMessageFa(s)).toBe(
      "کربوهیدرات این خوراکی نامشخص است و قند قبلی ۱۹۰ ساعت ۱۴:۵۵ (۵۱ دقیقه پیش) است؛ قند تازه بگیر.");
  });

  test("unknown carbs with fresh glucose proceeds on the carb path", () => {
    const s = snackFlowState({
      foodUnits: 0, hasUnknownCarbs: true,
      lastGlucose: { value: 132, measuredAtIso: tehran("15:40") },
      nowIso: tehran("15:46"),
    });
    expect(s.kind).toBe("carb_fresh");
  });
});
