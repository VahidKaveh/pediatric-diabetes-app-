// Food-picker list helpers: progressive reveal (5 at a time) and the
// one primary household amount for a food. Pure and unit-tested so the
// picker never turns into a long scroll and amount controls can live
// directly on the selected frequent-food card.

export const FOOD_PAGE_SIZE = 5;

export function nextShowCount(current: number, total: number): number {
  return Math.min(total, Math.max(FOOD_PAGE_SIZE, current) + FOOD_PAGE_SIZE);
}

/**
 * Items to render: the first `showCount`, plus any selected food beyond
 * the page so a chosen item never disappears while paging.
 */
export function visibleFoodPage<T extends { id: string }>(
  foods: readonly T[],
  showCount: number,
  selectedIds: ReadonlySet<string>,
): T[] {
  const page = foods.slice(0, Math.max(FOOD_PAGE_SIZE, showCount));
  const inPage = new Set(page.map((f) => f.id));
  const extraSelected = foods.filter((f) => selectedIds.has(f.id) && !inPage.has(f.id));
  /* Selected items pin to the top so a chosen food is never buried
     below the page as item 6+ (audit C-14). */
  const selectedInPage = page.filter((f) => selectedIds.has(f.id));
  const rest = page.filter((f) => !selectedIds.has(f.id));
  return [...extraSelected, ...selectedInPage, ...rest];
}

export interface AmountFood {
  reference: { label_fa: string; grams?: number | null; milliliters?: number | null };
  amountPerRef?: number;
  amountUnitFa?: string;
  food_units?: { typical: number };
  carbs_g?: { typical: number };
}

export interface FoodAmountInfo {
  amountPerRef: number | null;
  amountUnitFa: string;
  stepFactor: number;
  stepLabelFa: string;
}

const FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹";
function parseFaNumber(text: string): number | null {
  const normalized = text.replace(/[۰-۹]/g, (d) => String(FA_DIGITS.indexOf(d))).replace("٫", ".");
  const value = Number(normalized);
  return Number.isFinite(value) && value > 0 ? value : null;
}

const FA_NUM = "۰۱۲۳۴۵۶۷۸۹";
function faAmount(n: number): string {
  const s = String(Math.round(n * 100) / 100);
  return s.replace(/[0-9]/g, (d) => FA_NUM[Number(d)] ?? d).replace(".", "٫");
}

/**
 * One primary household unit per food: spoon/glass/piece when the
 * reference says so, otherwise grams or milliliters. The step is at
 * most half the reference (half a glass/piece/spoon must be one tap,
 * audit A H-5) and at most 0.5 food unit for carb-heavy foods.
 */
export function foodAmountInfo(food: AmountFood): FoodAmountInfo {
  const label = food.reference.label_fa;
  const numMatch = label.match(/(?:^|\s)([0-9۰-۹]+(?:[٫.][0-9۰-۹]+)?)\s*(قاشق|لیوان|عدد)/);
  const wordMatch = label.match(/(?:^|\s)(یک|دو|نیم)\s*(قاشق|لیوان|عدد)/);
  const householdPerRef = numMatch ? parseFaNumber(numMatch[1] ?? "")
    : wordMatch ? ({ "یک": 1, "دو": 2, "نیم": 0.5 } as Record<string, number>)[wordMatch[1] ?? ""] ?? null
    : null;
  const householdUnit = numMatch?.[2] ?? wordMatch?.[2] ?? null;
  const amountPerRef = food.amountPerRef ?? householdPerRef
    ?? food.reference.grams ?? food.reference.milliliters ?? null;
  const amountUnitFa = food.amountUnitFa
    ?? (householdUnit ?? (food.reference.grams ? "گرم" : "میلی‌لیتر"));
  let stepFactor = householdPerRef ? Math.min(1 / householdPerRef, 0.5)
    : food.reference.grams && food.reference.grams <= 60
      ? 15 / food.reference.grams : 0.5;
  const typical = food.food_units?.typical ?? 0;
  if (typical > 0) stepFactor = Math.min(stepFactor, 0.5 / typical);
  stepFactor = Math.max(Math.min(stepFactor, 0.5), 0.01);
  const stepAmount = amountPerRef ? amountPerRef * stepFactor : null;
  const stepLabelFa = stepAmount !== null
    ? `${faAmount(stepAmount)} ${amountUnitFa}`
    : "نصف مقدار";
  return { amountPerRef, amountUnitFa, stepFactor, stepLabelFa };
}

/** Cumulative free allowance for «zero-unit» foods: one reference
    portion of vegetables/nuts stays zero (family rule), but real
    carbohydrate above this total enters the dose (audit A H-1). */
export const ZERO_FOOD_FREE_CARBS_G = 7;

/**
 * Effective food units for one bank/custom food at a factor.
 * - Normal foods scale linearly, except family-rounded references
 *   (milk/yogurt/doogh: 1 unit for 11-12 g carbs): the rounding
 *   applies to the first reference only, excess scales by real carbs.
 * - Zero-unit foods are 0 per item; their cumulative excess is added
 *   by selectedEffectiveFoodUnits below.
 */
export function effectiveFoodUnits(
  food: { food_units: { typical: number }; carbs_g: { typical: number } },
  factor: number,
): number {
  const typical = food.food_units.typical;
  if (!(factor > 0) || typical <= 0) return 0;
  const carbUnits = food.carbs_g.typical / 15;
  if (typical > carbUnits + 0.05 && factor > 1) {
    return typical + (factor - 1) * carbUnits;
  }
  return typical * factor;
}

/** Total effective units incl. the zero-food cumulative guard. */
export function selectedEffectiveFoodUnits(
  items: { food: { food_units: { typical: number }; carbs_g: { typical: number } };
    factor: number }[],
): { units: number; zeroCarbsG: number; zeroExcessUnits: number } {
  let units = 0;
  let zeroCarbsG = 0;
  for (const it of items) {
    if (it.food.food_units.typical <= 0) {
      zeroCarbsG += it.food.carbs_g.typical * it.factor;
    } else {
      units += effectiveFoodUnits(it.food, it.factor);
    }
  }
  const zeroExcessUnits = Math.max(
    0, zeroCarbsG - ZERO_FOOD_FREE_CARBS_G) / 15;
  return { units: units + zeroExcessUnits, zeroCarbsG, zeroExcessUnits };
}
