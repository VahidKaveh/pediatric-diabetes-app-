import { describe, expect, test } from "bun:test";
import {
  DEFAULT_SNACK_RULE, nextMealWithin2h, snackAdvice, type SnackAdviceInput,
} from "./snack-rule";

/* Acceptance + boundary scenarios. Context unless stated: example coefficient 1.0 (neutral fixture),
   last rapid 6 units, rounding down below the 150 threshold and up above.
   1 food unit = 15 g carbohydrate. */
function input(over: Partial<SnackAdviceInput>): SnackAdviceInput {
  const foodUnits = over.foodUnits ?? 1.5;
  const glucose = over.glucose ?? 132;
  const correction = glucose > 150 ? ((glucose - 150) / 100) * 1.0 : 0;
  const rawDose = over.rawDose ?? foodUnits * 1.0 + correction;
  const direction = over.direction ?? (glucose > 150 ? "up" : "down");
  const normalFinalUnits = over.normalFinalUnits ?? Math.max(0, direction === "up"
    ? Math.ceil(rawDose - 1e-9) : Math.floor(rawDose + 1e-9));
  return {
    glucose, foodUnits, rawDose, normalFinalUnits,
    roundingStep: 1, direction, hasUnknownCarbs: false, hypoThreshold: 70,
    lastRapid: { units: 6, atIso: "2026-12-25T10:00:00.000Z" },
    entryIso: "2026-12-25T12:00:00.000Z",
    rule: { ...DEFAULT_SNACK_RULE, doctorConfirmed: true },
    nextMealUnlogged: true,
    ...over,
  };
}
const at = (hoursAfter: number) =>
  new Date(new Date("2026-12-25T10:00:00.000Z").getTime() + hoursAfter * 3600000)
    .toISOString();

describe("snack decision", () => {
  test("example: glucose 132, 2h after 6u lunch, ~1.5 food units -> no separate", () => {
    const a = snackAdvice(input({}));
    expect(a.outcome).toBe("no_separate");
    expect(a.suggestedUnits).toBe(0);
    expect(a.activeInsulin).toBeCloseTo(1.5, 5); // quadratic IOB: 6*(1-0.5)^2
  });

  test("carbs boundary at glucose 132, 2h after 6u (quadratic IOB 1.5)", () => {
    for (const grams of [10, 15, 16, 30]) {
      const a = snackAdvice(input({ foodUnits: grams / 15 }));
      expect(a.outcome).toBe("no_separate");
      expect(a.suggestedUnits).toBe(0);
    }
  });

  test("carbs boundary 5h after dose (IOB 0): normal coverage", () => {
    const cases: [number, number][] = [[10, 0], [15, 1], [16, 1], [30, 2]];
    for (const [grams, expected] of cases) {
      const a = snackAdvice(input({ foodUnits: grams / 15, entryIso: at(5) }));
      expect(a.outcome).toBe("normal");
      expect(a.suggestedUnits).toBe(expected);
    }
  });

  test("glucose boundary, 15g snack, 2h after 6u", () => {
    expect(snackAdvice(input({ foodUnits: 1, glucose: 70 })).outcome).toBe("recheck");
    expect(snackAdvice(input({ foodUnits: 1, glucose: 132 })).outcome).toBe("no_separate");
    expect(snackAdvice(input({ foodUnits: 1, glucose: 180 })).outcome).toBe("no_separate");
    // 180/181 continuity (1.8.12): no jump to full formula at 181;
    // active insulin still subtracted, difference at most one step.
    const at181 = snackAdvice(input({ foodUnits: 1, glucose: 181 }));
    expect(at181.suggestedUnits).toBeLessThanOrEqual(1);
    const high = snackAdvice(input({ foodUnits: 1, glucose: 250 }));
    expect(high.outcome).toBe("normal");
    expect(high.suggestedUnits).toBe(2);
  });

  test("elapsed boundary, 30g snack, glucose 132, last dose 6u", () => {
    expect(snackAdvice(input({ foodUnits: 2, entryIso: at(1) })).outcome).toBe("no_separate");
    expect(snackAdvice(input({ foodUnits: 2, entryIso: at(2) })).outcome).toBe("no_separate");
    expect(snackAdvice(input({ foodUnits: 2, entryIso: at(3) })).suggestedUnits).toBe(1);
    const late = snackAdvice(input({ foodUnits: 2, entryIso: at(5) }));
    expect(late.outcome).toBe("normal");
    expect(late.suggestedUnits).toBe(2);
  });

  test("partial cover: 30g, 3.5h after 6u (quadratic IOB ~0.09) -> near-full dose", () => {
    const a = snackAdvice(input({ foodUnits: 2, entryIso: at(3.5) }));
    expect(a.outcome).toBe("normal");
    expect(a.suggestedUnits).toBe(1);
  });

  test("unknown history -> ask with NO actionable dose", () => {
    const a = snackAdvice(input({ lastRapid: null }));
    expect(a.outcome).toBe("ask");
    expect(a.suggestedUnits).toBe(0);
    expect(a.formulaUnits).toBe(1);
  });

  test("ask/recheck never carry an injectable suggestedUnits", () => {
    for (const a of [
      snackAdvice(input({ illness: true })),
      snackAdvice(input({ hasUnknownCarbs: true })),
      snackAdvice(input({ entryIso: at(0.5) })),
      snackAdvice(input({ glucose: 85 })),
      snackAdvice(input({ glucose: 65 })),
      snackAdvice(input({ glucose: 110, trend: "falling" })),
    ]) {
      expect(["ask", "recheck"]).toContain(a.outcome);
      expect(a.suggestedUnits).toBe(0);
      expect(a.formulaUnits).toBeGreaterThan(0);
    }
  });

  test("learning suggestion-only does not change the dose", () => {
    const learning = {
      iobTrust: 0.65, biasUnits: 0.5,
      similarHigh: { startGlucose: 132, endGlucose: 228, carbsG: 28 },
    };
    const plain = snackAdvice(input({ learning }));
    expect(plain.outcome).toBe("no_separate");
    expect(plain.suggestedUnits).toBe(0);
    expect(plain.learningSuggestion?.units).toBe(1);
    const applied = snackAdvice(input({
      learning: { ...learning, applyToDose: true, doctorConfirmed: true },
    }));
    expect(applied.suggestedUnits).toBe(1);
    expect(applied.learningSuggestion).toBeNull();
  });

  test("unknown history but small snack before next meal -> no separate", () => {
    const a = snackAdvice(input({ lastRapid: null, foodUnits: 1, nextMealWithin2h: true }));
    expect(a.outcome).toBe("no_separate");
  });

  test("too soon, illness, unknown carbs -> ask", () => {
    expect(snackAdvice(input({ entryIso: at(0.5) })).outcome).toBe("ask");
    expect(snackAdvice(input({ illness: true })).outcome).toBe("ask");
    expect(snackAdvice(input({ hasUnknownCarbs: true })).outcome).toBe("ask");
  });

  test("falling trend near low -> recheck", () => {
    expect(snackAdvice(input({ glucose: 110, trend: "falling" })).outcome).toBe("recheck");
    expect(snackAdvice(input({ glucose: 65 })).outcome).toBe("recheck");
  });

  test("cover mode: zero only when IOB covers the raw dose", () => {
    const rule = { ...DEFAULT_SNACK_RULE, doctorConfirmed: true, mode: "cover" as const };
    expect(snackAdvice(input({ rule, foodUnits: 2 })).suggestedUnits).toBe(2); // IOB 1.5 < raw 2
    const small = snackAdvice(input({
      rule, lastRapid: { units: 2, atIso: "2026-12-25T10:00:00.000Z" },
      entryIso: at(3),
    }));
    expect(small.outcome).toBe("normal");
    expect(small.suggestedUnits).toBe(1);
  });

  test("rule disabled -> normal", () => {
    const a = snackAdvice(input({ rule: { ...DEFAULT_SNACK_RULE, enabled: false } }));
    expect(a.outcome).toBe("normal");
  });

  test("nextMealWithin2h uses Tehran clock", () => {
    expect(nextMealWithin2h("2026-12-25T14:30:00.000Z")).toBe(true);
    expect(nextMealWithin2h("2026-12-25T12:30:00.000Z")).toBe(false);
  });

  /* Regression 2026-12-26 21:04 Tehran: glucose 116, 2 Oreos = 1 food
     unit, dinner had no insulin, last rapid 6u at lunch 12:59 (IOB 0).
     Bedtime 22:00 was listed as a "meal", so the next-meal exemption
     wrongly said no insulin. Bedtime gives no covering insulin: the
     plain formula applies (1 x 1.2 = 1.2, round down = 1 unit). */
  test("bedtime is not a meal: evening snack after dinner needs formula", () => {
    const entryIso = "2026-12-26T17:34:00.000Z"; // 21:04 Tehran
    expect(nextMealWithin2h(entryIso, "22:00")).toBe(false);
    const a = snackAdvice(input({
      glucose: 116, foodUnits: 1, rawDose: 1.2, normalFinalUnits: 1,
      lastRapid: { units: 6, atIso: "2026-12-26T09:29:00.000Z" },
      recentRapids: [
        { units: 6, atIso: "2026-12-26T09:29:00.000Z" },
        { units: 4, atIso: "2026-12-26T07:24:00.000Z" },
      ],
      entryIso, nextMealWithin2h: nextMealWithin2h(entryIso, "22:00"),
      trend: "steady",
    }));
    expect(a.outcome).toBe("normal");
    expect(a.suggestedUnits).toBe(1);
    expect(a.activeInsulin).toBe(0);
  });

  test("real next meal still exempts small snack (before dinner)", () => {
    // 18:00 Tehran, dinner ~19:30 within 2h, IOB expired.
    const entryIso = "2026-12-26T14:30:00.000Z";
    expect(nextMealWithin2h(entryIso, "22:00")).toBe(true);
  });
});
