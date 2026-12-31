/* Shared scenario matrix for the dose engine: used by
 * dose-engine.test.ts (assertions) and generate-test-matrix.ts
 * (docs/TEST-MATRIX-fa.md). Neutral example settings fixture
 * (coefficient 1.0, correction above 150, hypo below 70, snack rule
 * defaults) — not a doctor order; the engine reads everything from
 * settings. ask/recheck expectedUnits is always 0 (no actionable
 * dose); the plain formula lives in formulaUnits. */
import { calculateDose, type DoseOutcome, type DoseSettings, type MealKey } from "./dose-engine";
import { DEFAULT_SNACK_RULE } from "./snack-rule";

export const TEST_SETTINGS: DoseSettings = {
  coefficients: { breakfast: 1, lunch: 1, dinner: 1, snack: 1 },
  correctionCoefficient: null,
  threshold: 150,
  correctionDivisor: 100,
  roundingStep: 1,
  exactThresholdBehavior: "down",
  exactThresholdDoctorConfirmed: false,
  hypoThreshold: 70,
  ketoneThreshold: 250,
  ketoneDoctorConfirmed: false,
  askContactName: "",
  duplicateHours: 3,
  bedtimeTime: "22:00",
  snackRule: { ...DEFAULT_SNACK_RULE, doctorConfirmed: true },
};

export interface Scenario {
  name: string;
  meal: MealKey;
  glucose: number;
  carbsG: number;
  /** Hours since previous rapid dose; null = no recorded history. */
  elapsedH: number | null;
  prevUnits: number;
  activity?: boolean;
  illness?: boolean;
  highFatProtein?: boolean;
  hasUnknownCarbs?: boolean;
  trend?: "falling" | "rising" | "steady" | null;
  /** Tehran wall time of the entry, for next-meal estimation. */
  tehranTime?: string;
  expectedOutcome: DoseOutcome;
  expectedUnits: number;
}

const S = (s: Partial<Scenario> & Pick<Scenario, "name" | "expectedOutcome" | "expectedUnits">): Scenario => ({
  meal: "snack", glucose: 132, carbsG: 22.5, elapsedH: 2, prevUnits: 6, ...s,
});

export const SCENARIOS: Scenario[] = [
  // Example acceptance: 22.5 g snack 2h after a 6-unit lunch
  S({ name: "مثال: قند ۱۳۲، ۲ ساعت بعد از ۶ واحد ناهار، میان‌وعده ۲۲٫۵ گرم", expectedOutcome: "no_separate", expectedUnits: 0 }),
  // Glucose sweep, snack 22.5 g, 2h after 6u (quadratic IOB 1.5)
  S({ name: "قند ۵۵ افت", glucose: 55, expectedOutcome: "hypo", expectedUnits: 0 }),
  S({ name: "قند ۶۹ افت", glucose: 69, expectedOutcome: "hypo", expectedUnits: 0 }),
  S({ name: "قند ۷۰ پایین", glucose: 70, expectedOutcome: "recheck", expectedUnits: 0 }),
  S({ name: "قند ۹۰ مرز پایین بازه", glucose: 90, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "قند ۱۵۰ دقیقاً مرز", glucose: 150, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "قند ۱۵۱ بالای مرز", glucose: 151, expectedOutcome: "normal", expectedUnits: 1 }),
  S({ name: "قند ۱۸۰ مرز بالای بازه", glucose: 180, expectedOutcome: "normal", expectedUnits: 1 }),
  S({ name: "قند ۲۵۰ بالا + کتون", glucose: 250, expectedOutcome: "normal", expectedUnits: 3 }),
  S({ name: "قند ۳۵۰ خیلی بالا", glucose: 350, expectedOutcome: "normal", expectedUnits: 4 }),
  // Carbs sweep, glucose 132, 2h after 6u
  S({ name: "کربوهیدرات ۰ گرم (غذای صفر)", carbsG: 0, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "کربوهیدرات ۵ گرم", carbsG: 5, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "کربوهیدرات ۱۰ گرم", carbsG: 10, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "کربوهیدرات ۱۵ گرم", carbsG: 15, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "کربوهیدرات ۱۶ گرم", carbsG: 16, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "کربوهیدرات ۳۰ گرم", carbsG: 30, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "کربوهیدرات ۴۵ گرم", carbsG: 45, expectedOutcome: "normal", expectedUnits: 1 }),
  S({ name: "کربوهیدرات ۷۵ گرم", carbsG: 75, expectedOutcome: "normal", expectedUnits: 3 }),
  // Elapsed sweep, 30 g, glucose 132, prev 6u
  S({ name: "فاصله ۰٫۵ ساعت از تزریق قبلی", carbsG: 30, elapsedH: 0.5, expectedOutcome: "ask", expectedUnits: 0 }),
  S({ name: "فاصله ۱ ساعت", carbsG: 30, elapsedH: 1, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "فاصله ۳ ساعت", carbsG: 30, elapsedH: 3, expectedOutcome: "normal", expectedUnits: 1 }),
  S({ name: "فاصله ۴ ساعت (اثر تمام)", carbsG: 30, elapsedH: 4, expectedOutcome: "normal", expectedUnits: 2 }),
  S({ name: "فاصله ۵ ساعت", carbsG: 30, elapsedH: 5, expectedOutcome: "normal", expectedUnits: 2 }),
  // Previous dose sweep, 22.5 g, glucose 132, 2h
  S({ name: "دوز قبلی ۰ واحد", prevUnits: 0, expectedOutcome: "ask", expectedUnits: 0 }),
  S({ name: "دوز قبلی ۲ واحد، ۳ ساعت پیش (فعال ۰٫۵)", prevUnits: 2, elapsedH: 3, expectedOutcome: "normal", expectedUnits: 1 }),
  S({ name: "سابقه نامشخص", elapsedH: null, prevUnits: 0, expectedOutcome: "ask", expectedUnits: 0 }),
  S({ name: "سابقه نامشخص، میان‌وعده ۱۵ گرم، وعده بعدی نزدیک", elapsedH: null, prevUnits: 0, carbsG: 15, tehranTime: "18:00", expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "سابقه نامشخص، میان‌وعده ۱۵ گرم، وعده بعدی دور", elapsedH: null, prevUnits: 0, carbsG: 15, tehranTime: "16:00", expectedOutcome: "ask", expectedUnits: 0 }),
  // Context flags
  S({ name: "بیماری روشن", illness: true, expectedOutcome: "ask", expectedUnits: 0 }),
  S({ name: "خوراکی نامشخص/برچسب بدون کربوهیدرات", hasUnknownCarbs: true, expectedOutcome: "ask", expectedUnits: 0 }),
  S({ name: "روند کاهشی قند ۱۱۰", glucose: 110, trend: "falling", expectedOutcome: "recheck", expectedUnits: 0 }),
  S({ name: "فعالیت روشن، حساب کوچک", carbsG: 30, elapsedH: 3.5, activity: true, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "فعالیت خاموش، همان سناریو", carbsG: 30, elapsedH: 3.5, expectedOutcome: "normal", expectedUnits: 1 }),
  S({ name: "چربی/پروتئین بالا (فقط هشدار بازبینی)", highFatProtein: true, expectedOutcome: "no_separate", expectedUnits: 0 }),
  // Main meals: formula, correction, rounding around 150
  S({ name: "ناهار ۷۵ گرم، قند ۱۳۲ (گرد پایین)", meal: "lunch", carbsG: 75, elapsedH: 5, expectedOutcome: "normal", expectedUnits: 5 }),
  S({ name: "ناهار ۷۵ گرم، قند ۱۵۰ دقیقاً مرز", meal: "lunch", carbsG: 75, glucose: 150, elapsedH: 5, expectedOutcome: "normal", expectedUnits: 5 }),
  S({ name: "ناهار ۷۵ گرم، قند ۱۵۱ (گرد به نزدیک‌ترین + اصلاحی)", meal: "lunch", carbsG: 75, glucose: 151, elapsedH: 5, expectedOutcome: "normal", expectedUnits: 5 }),
  S({ name: "شام ۴۵ گرم، قند ۲۵۰ (اصلاحی + کتون)", meal: "dinner", carbsG: 45, glucose: 250, elapsedH: 5, expectedOutcome: "normal", expectedUnits: 4 }),
  S({ name: "صبحانه صفر گرم، قند ۱۳۲", meal: "breakfast", carbsG: 0, elapsedH: 12, expectedOutcome: "no_separate", expectedUnits: 0 }),
  S({ name: "صبحانه صفر گرم، قند ۲۵۰ (اصلاحی مستقل = پرسش)", meal: "breakfast", carbsG: 0, glucose: 250, elapsedH: 12, expectedOutcome: "ask", expectedUnits: 0 }),
  S({ name: "ناهار قند ۵۵ افت", meal: "lunch", carbsG: 75, glucose: 55, elapsedH: 5, expectedOutcome: "hypo", expectedUnits: 0 }),
];

export function runScenario(s: Scenario) {
  // Entry at a fixed Tehran afternoon unless the scenario pins a time;
  // Tehran is UTC+03:30, so 16:00 Tehran = 12:30 UTC.
  const [hh = 16, mm = 0] = (s.tehranTime ?? "16:00").split(":").map(Number);
  const entry = new Date(Date.UTC(2026, 11, 25, hh, mm) - 3.5 * 3600000);
  const lastRapid = s.elapsedH === null || s.prevUnits <= 0
    ? null
    : {
        units: s.prevUnits,
        atIso: new Date(entry.getTime() - s.elapsedH * 3600000).toISOString(),
      };
  return calculateDose(s.glucose, s.carbsG / 15, s.meal, TEST_SETTINGS, {
    hasUnknownCarbs: s.hasUnknownCarbs, activity: s.activity,
    illness: s.illness, highFatProtein: s.highFatProtein,
    trend: s.trend ?? null, lastRapid, entryIso: entry.toISOString(),
    nextMealUnlogged: true,
  });
}
