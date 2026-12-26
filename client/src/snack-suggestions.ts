/* «گرسنه است؟» filling-snack suggestions for the mother: a short
 * curated list from the existing food bank (zero-unit and low-unit),
 * ordered by the current glucose and time of day. One tap selects;
 * the normal snack flow then decides insulin — nothing here doses.
 *
 * - High glucose or near bedtime: zero-unit filling first.
 * - Lower glucose in the daytime: low-unit filling first (the flow
 *   calculates insulin for them), zero-unit after.
 * - Below the hypo threshold this list steps aside: treat the low
 *   first, a filling snack is not hypo treatment.
 * Processed meats, butter/oils, sauces and diet drinks are zero-unit
 * in the bank but are not filling snacks, so they are never curated. */

export interface SnackFoodLite {
  id: string;
  name_fa: string;
  food_units: { typical: number };
  reference: { label_fa: string };
  fat_protein?: { fat_g: { typical: number }; late_effect_level?: string };
}

export interface SnackSuggestion<T extends SnackFoodLite> {
  food: T;
  units: number;
  /** «بدون واحد» or «کم‌واحد» — the only label the mother needs. */
  tagFa: string;
}

/** Curated filling names, in family-friendly order (substring match). */
const CURATED_ZERO = [
  "تخم‌مرغ", "پنیر معمولی", "مرغ پخته", "تن ماهی", "گردو و بادام خام",
  "سبزی خوردن", "خیار، گوجه", "زیتون", "ماهی و میگو", "لبنه",
];
const CURATED_LOW = [
  "ماست یونانی", "ماست چکیده", "کره بادام‌زمینی", "آجیل مخلوط",
  "املت گوجه", "کشک مایع", "بادام درختی", "گردو",
];

export interface SnackSuggestionInput {
  /** Current (or last fresh) glucose; null when unknown. */
  glucose: number | null;
  hypoThreshold?: number;
  /** Tehran minutes of day. */
  nowMinutes: number;
  /** Bedtime «HH:MM» Tehran. */
  bedtimeTime: string;
  /** Plain basis shown in the headline, e.g. «بر اساس قند ۱۹۰ ساعت
      ۱۵:۱۰» — the list must never silently use an old reading. */
  basisFa?: string;
}

export interface SnackSuggestions<T extends SnackFoodLite> {
  /** One plain sentence explaining the order; empty when list hidden. */
  headlineFa: string;
  items: SnackSuggestion<T>[];
  /** True when hypo treatment must come before any snack list. */
  hypoFirst: boolean;
}

const toMin = (t: string) => {
  const m = /^(\d{1,2}):(\d{2})$/.exec(t.trim());
  if (!m) return 22 * 60;
  const h = Number(m[1]); const min = Number(m[2]);
  return h >= 0 && h < 24 && min < 60 ? h * 60 + min : 22 * 60;
};

export function fillingSnackSuggestions<T extends SnackFoodLite>(
  foods: readonly T[], input: SnackSuggestionInput, limit = 8,
): SnackSuggestions<T> {
  const hypo = input.hypoThreshold ?? 70;
  if (input.glucose !== null && input.glucose < hypo) {
    return {
      hypoFirst: true, items: [],
      headlineFa: "قند پایینه؛ اول افت را درمان کن، میان‌وعده بعد از بالا آمدن قند.",
    };
  }
  const pick = (names: string[], maxUnits: number) => {
    const out: SnackSuggestion<T>[] = [];
    for (const name of names) {
      const food = foods.find((f) => f.name_fa.includes(name)
        && f.food_units.typical <= maxUnits
        && !out.some((x) => x.food.id === f.id));
      if (food) {
        const late = (food.fat_protein?.fat_g.typical ?? 0) >= 12
          || food.fat_protein?.late_effect_level === "high";
        out.push({
          food, units: food.food_units.typical,
          tagFa: food.food_units.typical === 0
            ? late ? "بدون واحد، ولی دیراثر" : "بدون واحد"
            : late ? "کم‌واحد، دیراثر" : "کم‌واحد",
        });
      }
    }
    return out;
  };
  const zero = pick(CURATED_ZERO, 0.15);
  const low = pick(CURATED_LOW, 0.5).filter((x) => x.units > 0);

  const bedtime = toMin(input.bedtimeTime);
  /* Minutes until bedtime, wrapping past midnight (bedtime 00:30 is
     near at 23:00, not all day). */
  const untilBedtime = ((bedtime - input.nowMinutes) % 1440 + 1440) % 1440;
  const nearBedtime = untilBedtime <= 120 || input.nowMinutes < 5 * 60;
  const high = input.glucose !== null && input.glucose >= 180;

  const basis = input.basisFa ? ` (${input.basisFa})` : "";
  if (high || nearBedtime) {
    /* Near bedtime / high glucose: lean filling first, fatty
       late-effect foods last and labelled (audit A M-15). */
    const leanFirst = [...zero].sort((a, b) =>
      (a.food.fat_protein?.fat_g.typical ?? 0)
      - (b.food.fat_protein?.fat_g.typical ?? 0));
    return {
      hypoFirst: false,
      headlineFa: (high
        ? "قند بالاست؛ این‌ها سیرکننده‌اند و واحد غذا ندارند یا خیلی کم دارند:"
        : "نزدیک خواب است؛ این‌ها سیرکننده‌اند و واحد غذا ندارند یا خیلی کم دارند:")
        + basis,
      items: leanFirst.slice(0, limit),
    };
  }
  return {
    hypoFirst: false,
    headlineFa: (input.glucose === null
      ? "قند تازه نداریم؛ این‌ها سیرکننده‌اند، کم‌واحد و بدون‌واحد با برچسبشان:"
      : "گرسنه است؟ این‌ها سیرکننده‌اند؛ روی یکی بزن:") + basis,
    items: [...low.slice(0, Math.max(0, limit - 2)), ...zero].slice(0, limit),
  };
}
