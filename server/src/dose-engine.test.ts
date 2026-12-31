import { describe, expect, test } from "bun:test";
import { calculateDose, labelFoodUnits, tehranDayKey } from "./dose-engine";
import { SCENARIOS, TEST_SETTINGS, runScenario } from "./dose-scenarios";

describe("dose engine scenario matrix", () => {
  for (const s of SCENARIOS) {
    test(s.name, () => {
      const r = runScenario(s);
      expect(r.outcome).toBe(s.expectedOutcome);
      expect(r.suggestedUnits).toBe(s.expectedUnits);
    });
  }

  test("invariant sweep: glucose x carbs x elapsed x prev dose", () => {
    let count = 0;
    for (const glucose of [55, 69, 70, 90, 129, 150, 151, 180, 250, 350]) {
      for (const carbsG of [0, 5, 10, 15, 16, 22.5, 30, 45, 75]) {
        for (const elapsedH of [0.5, 1, 2, 3, 4, 5]) {
          for (const prevUnits of [0, 2, 6]) {
            const entry = new Date("2026-12-25T12:30:00.000Z");
            const r = calculateDose(glucose, carbsG / 15, "snack", TEST_SETTINGS, {
              entryIso: entry.toISOString(),
              lastRapid: prevUnits > 0
                ? { units: prevUnits, atIso: new Date(entry.getTime() - elapsedH * 3600000).toISOString() }
                : null,
            });
            count += 1;
            expect(r.suggestedUnits).toBeGreaterThanOrEqual(0);
            expect(r.suggestedUnits).toBeLessThanOrEqual(50);
            if (glucose < 70) expect(r.outcome).toBe("hypo");
            if (prevUnits === 0 && carbsG > 15 && glucose >= 90 && glucose <= 180) {
              expect(r.outcome).toBe("ask"); // unknown history: never auto-zero
            }
            if (glucose > 180 && glucose >= 70) expect(carbsG === 0 || (elapsedH < 1 && prevUnits > 0) ? ["normal","no_separate","ask"] : ["normal","no_separate"]).toContain(r.outcome); // continuity; too-recent dose still asks
          }
        }
      }
    }
    expect(count).toBe(10 * 9 * 6 * 3);
  });

  test("label foods: known, explicit zero, scaled amount", () => {
    expect(labelFoodUnits(30, 100, 50)).toBeCloseTo(1, 9); // 15g eaten = 1 unit
    expect(labelFoodUnits(0, 100, 100)).toBe(0); // explicit printed zero only
    expect(labelFoodUnits(12, 240, 120)).toBeCloseTo(0.4, 9); // half glass milk
  });

  test("Tehran day key near midnight, any device timezone", () => {
    // 20:45 UTC = 00:15 Tehran next day
    expect(tehranDayKey("2026-12-25T20:45:00.000Z")).toBe("2026-12-26");
    // 20:15 UTC = 23:45 Tehran same day
    expect(tehranDayKey("2026-12-25T20:15:00.000Z")).toBe("2026-12-25");
  });

  test("duplicate warning inside the window, not when no dose suggested", () => {
    const entry = new Date("2026-12-25T12:30:00.000Z");
    const lunch = calculateDose(129, 5, "lunch", TEST_SETTINGS, {
      entryIso: entry.toISOString(),
      lastRapid: { units: 6, atIso: new Date(entry.getTime() - 3600000).toISOString() },
    });
    expect(lunch.duplicateWarning).toBe(true);
    const snack = calculateDose(129, 1.5, "snack", TEST_SETTINGS, {
      entryIso: entry.toISOString(),
      lastRapid: { units: 6, atIso: new Date(entry.getTime() - 2 * 3600000).toISOString() },
    });
    expect(snack.outcome).toBe("no_separate");
    expect(snack.duplicateWarning).toBe(false);
  });
});

describe("ketone alert threshold (manager setting)", () => {
  const entry = "2026-12-25T12:30:00.000Z";
  const lastRapid = { units: 6, atIso: "2026-12-25T10:30:00.000Z" };
  test("249 no alert, 250 and 350 alert, in snack and main meal", () => {
    for (const meal of ["snack", "lunch"] as const) {
      expect(calculateDose(249, 1.5, meal, TEST_SETTINGS,
        { entryIso: entry, lastRapid }).ketoneAlert).toBe(false);
      const at250 = calculateDose(250, 1.5, meal, TEST_SETTINGS,
        { entryIso: entry, lastRapid });
      expect(at250.ketoneAlert).toBe(true);
      expect(at250.warningsFa.some((w) => w.includes("کتون"))).toBe(true);
      expect(calculateDose(350, 1.5, meal, TEST_SETTINGS,
        { entryIso: entry, lastRapid }).ketoneAlert).toBe(true);
    }
  });
  test("threshold follows manager settings, not a hard-coded 250", () => {
    const s = { ...TEST_SETTINGS, ketoneThreshold: 300 };
    expect(calculateDose(250, 1.5, "snack", s,
      { entryIso: entry, lastRapid }).ketoneAlert).toBe(false);
    expect(calculateDose(300, 1.5, "snack", s,
      { entryIso: entry, lastRapid }).ketoneAlert).toBe(true);
  });
  test("ask outcome names the configured contact", () => {
    const s = { ...TEST_SETTINGS, askContactName: "مادر" };
    const r = calculateDose(129, 2, "snack", s,
      { entryIso: entry, lastRapid: null });
    expect(r.outcome).toBe("ask");
    expect(r.reasonFa).toContain("مادر");
    expect(r.reasonFa).not.toContain("مدیر");
  });
});
