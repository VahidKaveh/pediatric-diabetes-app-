/* Regression tests for the 1.8.19 four-audit fixes (foods, dose,
   Mother UX, client/server parity). Each test names its audit finding. */
import { describe, expect, test } from "bun:test";
import { calculateDose, type DoseSettings } from "./dose-engine";
import { DEFAULT_SNACK_RULE, snackAdvice } from "./snack-rule";
import { assessGlucoseAge, lastMeasuredReading } from "./glucose-age";
import { snackFlowState, snackFlowMessageFa } from "./snack-flow";
import { decideBedtimeCheck } from "./bedtime-check";
import {
  effectiveFoodUnits, foodAmountInfo, selectedEffectiveFoodUnits,
} from "./food-list";
import { searchFoods } from "./food-search";
import { formatJalaliDayFa } from "./jalali";
import { validateSettingsFields } from "./settings-validation";
import { computeLearning } from "./learning";
import { rangeStats } from "./report-stats";
import foodBankRaw from "./food-bank.json";

interface BankItem {
  id: string; name_fa: string; category_fa: string;
  reference: { label_fa: string; grams: number | null; milliliters: number | null };
  carbs_g: { typical: number; min: number; max: number };
  food_units: { typical: number };
  family_rule: boolean;
  fat_protein: {
    fat_g: { typical: number }; protein_g: { typical: number };
    late_effect_level: string; tip_fa: string | null;
    tip_fat_reduction: number; tip_protein_reduction: number;
  };
}
const bank = (foodBankRaw as unknown as { items: BankItem[] }).items;
const byId = new Map(bank.map((f) => [f.id, f]));
const tehran = (time: string) =>
  new Date(`2026-12-26T${time}:00+03:30`).toISOString();

const settings: DoseSettings = {
  coefficients: { breakfast: 1.2, lunch: 1.2, dinner: 1.2, snack: 1.2 },
  correctionCoefficient: null, threshold: 150, correctionDivisor: 100,
  roundingStep: 1, exactThresholdBehavior: "down",
  exactThresholdDoctorConfirmed: false, hypoThreshold: 70,
  ketoneThreshold: 250, ketoneDoctorConfirmed: false, askContactName: "",
  duplicateHours: 3, bedtimeTime: "22:00",
  snackRule: { ...DEFAULT_SNACK_RULE },
};

describe("B1-B4 dose-reducing branches need doctor confirmation", () => {
  test("Oreo case: unconfirmed rule, 2 biscuits, glucose 116 -> 1u", () => {
    const r = calculateDose(116, 1, "snack", settings, {
      entryIso: tehran("21:04"), lastRapid: null, recentRapids: [],
      nextMealUnlogged: true,
    });
    expect(r.outcome).toBe("normal");
    expect(r.suggestedUnits).toBe(1);
  });
  test("snack before dinner is not zeroed while unconfirmed", () => {
    const r = calculateDose(116, 1, "snack", settings, {
      entryIso: tehran("18:30"), lastRapid: null, recentRapids: [],
      nextMealUnlogged: true,
    });
    expect(r.suggestedUnits).toBe(1);
  });
  test("IOB does not subtract while unconfirmed", () => {
    const r = calculateDose(132, 1.5, "snack", settings, {
      entryIso: tehran("15:00"),
      lastRapid: { units: 6, atIso: tehran("13:00") },
      recentRapids: [{ units: 6, atIso: tehran("13:00") }],
    });
    expect(r.suggestedUnits).toBe(1);
    expect(r.reasonFa).toContain("دستور پزشک");
  });
  test("activity does not zero while unconfirmed", () => {
    const r = calculateDose(116, 1, "snack", settings, {
      entryIso: tehran("16:00"), activity: true,
      lastRapid: null, recentRapids: [],
    });
    expect(r.suggestedUnits).toBe(1);
  });
  test("confirmed next-meal exemption needs unlogged meal and glucose<=150", () => {
    const rule = { ...DEFAULT_SNACK_RULE, doctorConfirmed: true };
    const base = {
      glucose: 180, hasUnknownCarbs: false, hypoThreshold: 70, foodUnits: 1, rawDose: 1.56,
      normalFinalUnits: 2, roundingStep: 1, direction: "up" as const,
      entryIso: tehran("18:30"), lastRapid: { units: 4, atIso: tehran("13:00") }, recentRapids: [{ units: 4, atIso: tehran("13:00") }],
      nextMealWithin2h: true, rule,
    };
    expect(snackAdvice({ ...base, nextMealUnlogged: true }).outcome)
      .toBe("normal");
    expect(snackAdvice({
      ...base, glucose: 116, rawDose: 1.2, normalFinalUnits: 1,
      direction: "down", nextMealUnlogged: false,
    }).suggestedUnits).toBe(1);
    expect(snackAdvice({
      ...base, glucose: 116, rawDose: 1.2, normalFinalUnits: 1,
      direction: "down", nextMealUnlogged: true,
    }).outcome).toBe("no_separate");
  });
  test("absurd stored caps are clamped in the engine", () => {
    const rule = {
      ...DEFAULT_SNACK_RULE, doctorConfirmed: true,
      maxFoodUnits: 99, glucoseMax: 600,
    };
    const a = snackAdvice({
      glucose: 116, hasUnknownCarbs: false, hypoThreshold: 70, foodUnits: 5, rawDose: 6,
      normalFinalUnits: 6, roundingStep: 1, direction: "down",
      entryIso: tehran("18:30"), lastRapid: { units: 4, atIso: tehran("13:00") }, recentRapids: [{ units: 4, atIso: tehran("13:00") }],
      nextMealWithin2h: true, nextMealUnlogged: true, rule,
    });
    expect(a.outcome).toBe("normal");
    expect(a.suggestedUnits).toBe(6);
  });
  test("pending insulin asks instead of dosing (B7)", () => {
    const r = calculateDose(116, 1, "snack", settings, {
      entryIso: tehran("16:00"), pendingInsulin: true,
      lastRapid: null, recentRapids: [],
    });
    expect(r.outcome).toBe("ask");
    expect(r.suggestedUnits).toBe(0);
  });
});

describe("B5/B6 unknown and zero-carb", () => {
  test("unknown-carb alone is never zero", () => {
    const r = calculateDose(116, 0, "snack", settings, {
      entryIso: tehran("16:00"), hasUnknownCarbs: true,
      lastRapid: null, recentRapids: [],
    });
    expect(r.outcome).toBe("ask");
  });
  test("fresh zero-carb high glucose gets correction", () => {
    const r = calculateDose(260, 0, "snack", settings, {
      entryIso: tehran("16:00"), glucoseContextOnly: false,
      lastRapid: null, recentRapids: [],
    });
    expect(r.outcome).toBe("normal");
    expect(r.suggestedUnits).toBeGreaterThan(0);
    expect(r.ketoneAlert).toBe(true);
  });
  test("context-only high glucose still alerts ketone, asks fresh", () => {
    const r = calculateDose(260, 0, "snack", settings, {
      entryIso: tehran("16:00"), glucoseContextOnly: true,
      lastRapid: null, recentRapids: [],
    });
    expect(r.ketoneAlert).toBe(true);
    expect(r.reasonFa).toContain("قند تازه");
  });
  test("exact 150 rounds down while unconfirmed even if set up (B9)", () => {
    const r = calculateDose(150, 1, "lunch",
      { ...settings, exactThresholdBehavior: "up" },
      { entryIso: tehran("13:00") });
    expect(r.direction).toBe("down");
    expect(r.suggestedUnits).toBe(1);
    expect(r.correction).toBe(0);
  });
});

describe("B8 glucose age", () => {
  test("future reading is stale, never fresh", () => {
    const a = assessGlucoseAge({
      measuredAtIso: tehran("16:30"), nowIso: tehran("16:00"), foodUnits: 1,
    });
    expect(a.future).toBe(true);
    expect(a.needsFresh).toBe(true);
  });
  test("exact age decides: 30:29 is stale", () => {
    const a = assessGlucoseAge({
      measuredAtIso: "2026-12-26T12:00:00.000Z",
      nowIso: "2026-12-26T12:30:29.000Z", foodUnits: 1,
    });
    expect(a.stale).toBe(true);
  });
  test("last reading skips future, failed and unverified", () => {
    const entries = [
      { kind: "glucose", occurredAt: tehran("17:00"), payload: { glucose: 300 } },
      { kind: "glucose", occurredAt: tehran("15:50"), payload: { glucose: 200, _queueFailed: "x" } },
      { kind: "glucose", occurredAt: tehran("15:40"), payload: { glucose: 190, unverifiedImport: true } },
      { kind: "glucose", occurredAt: tehran("15:30"), payload: { glucose: 140 } },
    ];
    expect(lastMeasuredReading(entries, tehran("16:00"))?.value).toBe(140);
  });
});

describe("snack flow zero-carb real carbs (A H-1/H-6)", () => {
  test("zero-unit foods with 17g real carbs need fresh glucose", () => {
    const s = snackFlowState({
      foodUnits: 0.67, carbsG: 17, hasUnknownCarbs: false,
      lastGlucose: { value: 140, measuredAtIso: tehran("14:00") },
      nowIso: tehran("16:00"),
    });
    expect(s.kind).toBe("carb_needs_fresh");
  });
  test("stale message names value and clock time (C06)", () => {
    const s = snackFlowState({
      foodUnits: 1, carbsG: 15, hasUnknownCarbs: false,
      lastGlucose: { value: 190, measuredAtIso: tehran("14:55") },
      nowIso: tehran("15:46"),
    });
    expect(snackFlowMessageFa(s)).toContain("۱۹۰");
    expect(snackFlowMessageFa(s)).toContain("۱۴:۵۵");
  });
  test("zero-carb with stale high asks fresh for correction", () => {
    const s = snackFlowState({
      foodUnits: 0, carbsG: 2, hasUnknownCarbs: false,
      lastGlucose: { value: 260, measuredAtIso: tehran("14:00") },
      nowIso: tehran("16:00"),
    });
    expect(s.kind).toBe("zero_carb");
    expect(snackFlowMessageFa(s)).toContain("قند تازه بگیر");
  });
});

describe("bedtime check (B13)", () => {
  const dinner = {
    kind: "meal", status: "no_insulin", occurredAt: tehran("19:00"),
    meal: "dinner", foodUnits: 3, glucose: 160,
  };
  test("fresh hypo reading never says no retest", () => {
    const d = decideBedtimeCheck({
      now: new Date(tehran("21:40")), entries: [dinner],
      lastReading: { value: 62, measuredAtIso: tehran("21:20") },
      twoHourMinutes: 120, hypoThreshold: 70,
    });
    expect(d).toMatchObject({ kind: "test", reason: "low" });
  });
  test("fresh very high reading tests again", () => {
    const d = decideBedtimeCheck({
      now: new Date(tehran("21:40")), entries: [dinner],
      lastReading: { value: 280, measuredAtIso: tehran("21:20") },
      twoHourMinutes: 120, hypoThreshold: 70,
    });
    expect(d).toMatchObject({ kind: "test", reason: "high" });
  });
});

describe("food bank corrections (A)", () => {
  test("high corrections applied", () => {
    expect(byId.get("sugarfree-candy")!.food_units.typical).toBe(0.4);
    expect(byId.get("pizza-slice")!.carbs_g.typical).toBe(24);
    expect(byId.get("french-fries")!.carbs_g.typical).toBe(32);
    expect(byId.get("yogurt-100")).toBeDefined();
    expect(bank.length).toBe(249);
  });
  test("macro sums are physically possible", () => {
    for (const f of bank) {
      const sum = f.carbs_g.typical + f.fat_protein.fat_g.typical
        + f.fat_protein.protein_g.typical;
      const grams = f.reference.grams;
      if (grams) expect(sum).toBeLessThanOrEqual(grams * 1.05 + 1);
    }
  });
  test("tips only when they reduce something", () => {
    for (const f of bank) {
      if (f.fat_protein.tip_fa) {
        expect(f.fat_protein.tip_fat_reduction
          + f.fat_protein.tip_protein_reduction).toBeGreaterThan(0);
      }
    }
  });
  test("zero-food cumulative guard: salad+eggplant+ketchup counts excess", () => {
    const items = ["shirazi-salad", "eggplant", "ketchup"]
      .map((id) => byId.get(id)).filter(Boolean)
      .map((food) => ({ food: food!, factor: 1 }));
    const r = selectedEffectiveFoodUnits(items);
    if (r.zeroCarbsG > 7) expect(r.units).toBeGreaterThan(0);
    expect(r.zeroCarbsG).toBeGreaterThan(7);
  });
  test("family rounding does not scale linearly: 2 milk < 2 units", () => {
    const milk = byId.get("milk")!;
    expect(effectiveFoodUnits(milk, 2)).toBeLessThan(2);
    expect(effectiveFoodUnits(milk, 2)).toBeGreaterThan(1.5);
  });
  test("half portions exist: step at most half reference", () => {
    for (const f of bank) {
      const info = foodAmountInfo(f);
      expect(info.stepFactor).toBeLessThanOrEqual(0.5 + 1e-9);
      if (f.food_units.typical > 0) {
        expect(info.stepFactor * f.food_units.typical)
          .toBeLessThanOrEqual(0.51);
      }
    }
  });
});

describe("search ranking (A M-9/M-10)", () => {
  const first = (q: string) => searchFoods(bank, q)[0]?.id;
  test("glued spellings find the food", () => {
    expect(first("عدسپلو")).toBe("adas-polo");
    expect(first("قورمهسبزی")).toBe("ghormeh-sabzi");
    expect(first("بیسکویتکرمدار")).toBe("cream-biscuit");
  });
  test("plain words find the plain food first", () => {
    expect(first("پنیر")).toBe("plain-cheese");
    expect(first("ماست")).toBe("yogurt-small");
    expect(first("چیپس")).toBe("chips");
    expect(first("مرغ")).toBe("chicken");
    expect(first("شیر")).toBe("milk");
    expect(first("آبمیوه")).toBe("orange-juice");
    expect(first("اوریو")).toBe("cream-biscuit");
  });
});

describe("jalali date order (C20)", () => {
  test("weekday, day month year — never reversed", () => {
    const text = formatJalaliDayFa(tehran("12:00"));
    expect(text).toContain("۵ دی ۱۴۰۵");
    expect(text).not.toContain("۱۴۰۵ دی ۵");
  });
});

describe("settings validation gates", () => {
  test("learning apply needs enabled + doctor confirmation", () => {
    const errs = validateSettingsFields({
      learning: { enabled: true, applyToDose: true, doctorConfirmed: false },
    });
    expect(errs.some((e) => e.field.includes("learning"))).toBe(true);
  });
  test("snack caps enforced", () => {
    const errs = validateSettingsFields({
      snackRule: { maxFoodUnits: 99, glucoseMax: 600 },
    });
    expect(errs.length).toBeGreaterThan(0);
  });
});

describe("learning/report leaks (D4-D9)", () => {
  const opts = {
    settings: { enabled: true, resetAt: null },
    beforeIso: tehran("20:00"), insulinDurationHours: 4,
    correctionDivisor: 100,
    coefficients: { breakfast: 1.2, lunch: 1.2, dinner: 1.2, snack: 1.2 },
    hypoThreshold: 70,
  };
  test("fresh zero-carb snack teaches nothing", () => {
    const learned = computeLearning([
      { id: 1, kind: "meal", status: "no_insulin", occurredAt: tehran("15:00"),
        payload: { meal: "snack", glucose: 190, foodUnits: 0, coefficient: 1.2,
          raw: 0, finalUnits: 0, correction: 0.48, items: [{ name: "مرغ" }] } },
      { id: 2, kind: "glucose", status: "done", occurredAt: tehran("17:00"),
        payload: { glucose: 150, label: "دو ساعت بعد" } },
    ], opts);
    expect(learned.episodes.filter((e) => e.meal === "snack").length).toBe(0);
  });
  test("queue-failed entries do not teach", () => {
    const learned = computeLearning([
      { id: 1, kind: "meal", status: "injected", occurredAt: tehran("13:00"),
        payload: { meal: "lunch", glucose: 130, foodUnits: 3, coefficient: 1.2,
          raw: 3.6, finalUnits: 4, actualUnits: 4, correction: 0,
          _queueFailed: "x", items: [{ name: "برنج" }] } },
      { id: 2, kind: "glucose", status: "done", occurredAt: tehran("15:00"),
        payload: { glucose: 140, label: "دو ساعت بعد" } },
    ], opts);
    expect(learned.certainEpisodes).toBe(0);
  });
  test("report totals exclude unverified and duplicates", () => {
    const entries = [
      { id: 1, kind: "glucose", status: "done", occurredAt: tehran("10:00"),
        payload: { glucose: 120 } },
      { id: 1, kind: "glucose", status: "done", occurredAt: tehran("10:00"),
        payload: { glucose: 120 } },
      { id: 2, kind: "glucose", status: "done", occurredAt: tehran("11:00"),
        payload: { glucose: 300, unverifiedImport: true } },
    ];
    const stats = rangeStats(entries as never,
      new Date(tehran("00:00")).getTime(),
      new Date(tehran("23:59")).getTime(),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(stats.readings.length).toBe(1);
    expect(stats.unverifiedCount).toBe(1);
  });
});
