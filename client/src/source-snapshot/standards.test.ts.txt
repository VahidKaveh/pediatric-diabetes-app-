import { describe, expect, test } from "bun:test";
import { activeInsulinSum, bedtimePlanFa, exercisePlanFa, glucagonWarningFa, hypoTreatmentGrams, ketoneAdviceFa } from "./standards";
describe("standards", () => {
  test("hypo grams by weight, cap 15, default 15", () => {
    expect(hypoTreatmentGrams(40)).toBe(12);
    expect(hypoTreatmentGrams(80)).toBe(15);
    expect(hypoTreatmentGrams(null)).toBe(15);
  });
  test("glucagon missing/expired warns", () => {
    expect(glucagonWarningFa({}, "2026-12-26")).toContain("ثبت نشده");
    expect(glucagonWarningFa({ glucagonDoseFa: "x", glucagonExpiryDate: "2026-01-01" }, "2026-12-26")).toContain("گذشته");
    expect(glucagonWarningFa({ glucagonDoseFa: "x", glucagonExpiryDate: "2027-01-01" }, "2026-12-26")).toBeNull();
  });
  test("ketone moderate = contact doctor now, large = emergency, doctor plan overrides sick", () => {
    expect(ketoneAdviceFa("moderate", false, {})).toContain("همین حالا با پزشک");
    expect(ketoneAdviceFa("large", false, {})).toContain("اورژانس");
    expect(ketoneAdviceFa("trace", false, {})).toContain("ناچیز");
    expect(ketoneAdviceFa("small", true, { sickDayPlanFa: "برنامه دکتر" })).toBe("برنامه دکتر");
  });
  test("exercise/bedtime bands + override", () => {
    expect(exercisePlanFa(65, {})).toContain("درمان");
    expect(exercisePlanFa(300, {})).toContain("کتون");
    expect(bedtimePlanFa(80, {})).toContain("پایین");
    expect(bedtimePlanFa(120, { bedtimePlanFa: "دکتر" })).toBe("دکتر");
  });
  test("active insulin sums all doses", () => {
    const r = activeInsulinSum([
      { units: 6, atIso: "2026-12-26T09:00:00Z" },
      { units: 2, atIso: "2026-12-26T10:00:00Z" },
    ], "2026-12-26T11:00:00Z", 4);
    expect(r.active).toBeCloseTo(6 * 0.25 + 2 * 0.5625, 5);
    expect(r.minutesSinceLast).toBe(60);
  });
});
