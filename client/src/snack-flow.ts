/* Snack flow state: ONE clear state after the food is chosen.
 *
 * Food-first snack entry used to stack contradictory texts on the
 * glucose step: the last reading with its age, an explanation, a
 * «همین قند را استفاده کن» button, the same number prefilled into the
 * fresh-glucose field, a hint saying old glucose is wrong for the
 * calculation, and a line saying the old glucose is what will be used.
 * The mother could not tell whether a fresh test was needed or not.
 *
 * This pure function decides the single state the UI renders:
 * - zero_carb: the food needs no food insulin. A STALE previous
 *   reading is information only and never enters the calculation;
 *   a FRESH reading above the correction threshold still gets the
 *   doctor-order correction (and ketone guidance).
 * - carb_needs_fresh: carb (or unknown-carb) food and the last reading
 *   is older than 30 minutes, or there is none. One message, an EMPTY
 *   glucose field, no use-the-old-one button (manager override stays
 *   hidden/small and needs PIN + written reason).
 * - carb_fresh: carb food and a reading at most 30 minutes old; the
 *   flow proceeds showing exactly which glucose and time are used.
 *
 * Unknown carbohydrate is never zero: it follows the carb path.
 */
import { assessGlucoseAge, GLUCOSE_FRESH_MINUTES } from "./glucose-age";

export interface LastGlucoseReading {
  value: number;
  measuredAtIso: string;
}

export type SnackFlowState =
  | { kind: "zero_carb"; lastGlucose: LastGlucoseReading | null;
      ageMinutes: number | null }
  | { kind: "carb_needs_fresh"; lastGlucose: LastGlucoseReading | null;
      ageMinutes: number | null; hasUnknownCarbs: boolean }
  | { kind: "carb_fresh"; lastGlucose: LastGlucoseReading;
      ageMinutes: number; hasUnknownCarbs: boolean };

export function snackFlowState(input: {
  foodUnits: number;
  hasUnknownCarbs: boolean;
  lastGlucose: LastGlucoseReading | null;
  nowIso: string;
  /** Real carbohydrate grams of the selection, incl. «zero-unit»
      foods: a pile of zero-unit foods with real carbs is not a
      zero-carb snack (audit A H-1/H-6). */
  carbsG?: number;
}): SnackFlowState {
  const age = input.lastGlucose
    ? assessGlucoseAge({
        measuredAtIso: input.lastGlucose.measuredAtIso,
        nowIso: input.nowIso, foodUnits: input.foodUnits,
      })
    : null;
  const realCarbs = input.carbsG ?? input.foodUnits * 15;
  if (!input.hasUnknownCarbs
    && ((input.foodUnits <= 0 && realCarbs <= 7)
      || (input.foodUnits <= 0.15 && realCarbs <= 3))) {
    return {
      kind: "zero_carb", lastGlucose: input.lastGlucose,
      ageMinutes: age?.ageMinutes ?? null,
    };
  }
  if (!input.lastGlucose || !age || age.stale) {
    return {
      kind: "carb_needs_fresh", lastGlucose: input.lastGlucose,
      ageMinutes: age?.ageMinutes ?? null,
      hasUnknownCarbs: input.hasUnknownCarbs,
    };
  }
  return {
    kind: "carb_fresh", lastGlucose: input.lastGlucose,
    ageMinutes: age.ageMinutes,
    hasUnknownCarbs: input.hasUnknownCarbs,
  };
}

const FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹";
function faDigits(n: number): string {
  return String(Math.round(n)).replace(/[0-9]/g,
    (d) => FA_DIGITS[Number(d)] ?? d);
}
function faTime(iso: string): string {
  return new Date(iso).toLocaleTimeString("fa-IR", {
    hour: "2-digit", minute: "2-digit", timeZone: "Asia/Tehran",
  }).replace(/[0-9]/g, (d) => FA_DIGITS[Number(d)] ?? d);
}

/** The one message for the state, in plain Persian for the mother. */
export function snackFlowMessageFa(state: SnackFlowState): string {
  if (state.kind === "zero_carb") {
    if (state.lastGlucose && state.lastGlucose.value >= 180
      && (state.ageMinutes === null || state.ageMinutes > GLUCOSE_FRESH_MINUTES)) {
      return `این خوراکی انسولین غذا نمی‌خواهد، ولی قند قبلی ${faDigits(state.lastGlucose.value)} ساعت ${faTime(state.lastGlucose.measuredAtIso)} بالا بوده است؛ قند تازه بگیر تا اصلاحی حساب شود.`;
    }
    return state.lastGlucose
      ? ((state.ageMinutes ?? 999) <= GLUCOSE_FRESH_MINUTES
        ? "این خوراکی انسولین غذا نمی‌خواهد؛ قند تازه اگر بالای مرز باشد اصلاحی دستور پزشک حساب می‌شود."
        : "این خوراکی انسولین نمی‌خواهد؛ قند قبلی کهنه فقط برای اطلاع ثبت می‌شود و در محاسبه اعمال نمی‌شود.")
      : "این خوراکی انسولین غذا نمی‌خواهد؛ قند الان را بنویس تا اگر بالا بود اصلاحی حساب شود.";
  }
  if (state.kind === "carb_needs_fresh") {
    const food = state.hasUnknownCarbs
      ? "کربوهیدرات این خوراکی نامشخص است"
      : "این خوراکی کربوهیدرات دارد";
    if (!state.lastGlucose || state.ageMinutes === null) {
      return `${food} و قند تازه نداریم؛ قند تازه بگیر.`;
    }
    const approx = state.ageMinutes >= 90
      ? `حدود ${faDigits(Math.round(state.ageMinutes / 60))} ساعت پیش`
      : `${faDigits(state.ageMinutes)} دقیقه پیش`;
    return `${food} و قند قبلی ${faDigits(state.lastGlucose.value)} ساعت ${faTime(state.lastGlucose.measuredAtIso)} (${approx}) است؛ قند تازه بگیر.`;
  }
  return `قند ${faDigits(state.lastGlucose.value)} ساعت ${faTime(state.lastGlucose.measuredAtIso)} (${faDigits(state.ageMinutes)} دقیقه پیش) برای حساب استفاده می‌شود.`;
}
