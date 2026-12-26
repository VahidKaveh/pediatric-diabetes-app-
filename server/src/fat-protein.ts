/* Fat/protein late-effect model (identical client/server copies).
 *
 * Carbohydrate remains the dose driver. Fat and protein are modelled
 * separately because a fatty/protein-heavy meal can make glucose rise
 * later and for longer (roughly 3–5 hours), after the usual two-hour
 * check. By default this layer only informs the family, predicts the
 * late window, schedules one extra check and feeds the report. It adds
 * insulin ONLY when the manager has explicitly enabled a doctor-
 * confirmed extra-units setting; learning never changes that setting
 * or the main meal coefficient.
 *
 * Unknown label values stay unknown (null), never zero. */

export type FatProteinLevel = "low" | "moderate" | "high" | "unknown";

export interface FatProteinSettings {
  /** Show fat/protein levels and the plain-language late-rise message. */
  enabled: boolean;
  /** One extra glucose check after a high fat/protein meal/snack. */
  lateCheckEnabled: boolean;
  /** Minutes after eating for the extra check (manager setting). */
  lateCheckMinutes: number;
  /** Explicit manager/doctor opt-in for automatic extra insulin. */
  doseAdjustmentEnabled: boolean;
  /** The manager states a doctor confirmed the extra-units plan. */
  doctorConfirmed: boolean;
  /** Extra rapid units for a high fat/protein meal when enabled above. */
  extraInsulinUnits: number;
}

export const DEFAULT_FAT_PROTEIN: FatProteinSettings = {
  enabled: true,
  lateCheckEnabled: true,
  lateCheckMinutes: 210,
  doseAdjustmentEnabled: false,
  doctorConfirmed: false,
  extraInsulinUnits: 0,
};

export interface FatProteinItemInput {
  name?: string;
  /** Grams in one reference amount; null = not printed / unknown. */
  fatPerReferenceG: number | null;
  proteinPerReferenceG: number | null;
  factor: number;
  /** Practical preparation tip for this exact food, if one exists. */
  tipFa?: string | null;
  /** Family tapped «انجام شد». Never judged when false. */
  tipDone?: boolean;
  /** Fraction of fat removed by the tip (drain oil, remove skin…). */
  tipFatReduction?: number;
  tipProteinReduction?: number;
}

export interface FatProteinSummary {
  /** Known totals eaten. Null when any selected item is unknown, so an
      unknown is never presented as a complete total or as zero. */
  fatG: number | null;
  proteinG: number | null;
  knownFatG: number;
  knownProteinG: number;
  unknownCount: number;
  level: FatProteinLevel;
  high: boolean;
  manualHigh: boolean;
  tipDoneCount: number;
  tipCount: number;
  /** 0..1 weighted fat reduction from completed tips. */
  tipReduction: number;
  lateCheckMinutes: number;
  extraInsulinUnits: number;
  messageFa: string;
  unknownMessageFa: string;
  detailFa: string;
  settings: FatProteinSettings;
}

const round1 = (v: number) => Math.round(v * 10) / 10;
const validGram = (v: number | null): v is number =>
  typeof v === "number" && Number.isFinite(v) && v >= 0 && v <= 1000;

/** Level for one reference amount or one whole meal, from total grams.
    A meal is high when fat is at least 12 g, protein at least 25 g, or
    the combination is clearly heavy (fat ≥8 g with protein ≥12 g). */
export function fatProteinLevel(
  fatG: number, proteinG: number,
): Exclude<FatProteinLevel, "unknown"> {
  /* High = a genuinely fatty load (pizza, fried food, lots of nuts,
     oily tuna). Lean protein alone (grilled chicken breast, fish)
     must NOT alarm like pizza: protein only counts toward high when
     meaningful fat comes with it. 300 g skinless chicken
     (fat ~7 g, protein ~76 g) is moderate, not high. */
  const fatShare = fatG + proteinG > 0 ? fatG / (fatG + proteinG) : 0;
  if (fatG >= 20 || (fatG >= 12 && fatShare >= 0.25)) return "high";
  if (fatG >= 5 || proteinG >= 15) return "moderate";
  return "low";
}

export function fatProteinLevelFa(level: FatProteinLevel): string {
  return {
    low: "کم", moderate: "متوسط", high: "زیاد", unknown: "نامشخص",
  }[level];
}

/** Extra insulin is zero unless every explicit gate is on. The caller
    also validates that the amount is dial-able on the pen. */
export function fatProteinExtraUnits(
  high: boolean, settings: FatProteinSettings,
): number {
  if (!settings.enabled || !high || !settings.doseAdjustmentEnabled
    || !settings.doctorConfirmed) return 0;
  const units = settings.extraInsulinUnits;
  return Number.isFinite(units) && units > 0 && units <= 5 ? units : 0;
}

export function summarizeFatProtein(
  items: FatProteinItemInput[],
  settingsIn?: Partial<FatProteinSettings> | null,
  manualHigh = false,
): FatProteinSummary {
  const settings: FatProteinSettings = {
    ...DEFAULT_FAT_PROTEIN, ...(settingsIn ?? {}),
  };
  const configuredLateMinutes = Math.min(300,
    Math.max(180, Math.round(settings.lateCheckMinutes || 210)));
  settings.lateCheckMinutes = configuredLateMinutes;
  let knownFatG = 0;
  let knownProteinG = 0;
  let unknownCount = 0;
  let tipDoneCount = 0;
  let tipCount = 0;
  let fatBeforeTips = 0;
  let fatRemovedByTips = 0;
  for (const item of items) {
    const factor = Number.isFinite(item.factor) && item.factor > 0
      ? item.factor : 0;
    if (item.tipFa) tipCount += 1;
    if (item.tipDone) tipDoneCount += 1;
    const fatReduction = item.tipDone
      ? Math.min(0.85, Math.max(0, item.tipFatReduction ?? 0)) : 0;
    const proteinReduction = item.tipDone
      ? Math.min(0.5, Math.max(0, item.tipProteinReduction ?? 0)) : 0;
    if (!validGram(item.fatPerReferenceG)
      || !validGram(item.proteinPerReferenceG)) {
      unknownCount += 1;
      if (validGram(item.fatPerReferenceG)) {
        const before = item.fatPerReferenceG * factor;
        fatBeforeTips += before;
        fatRemovedByTips += before * fatReduction;
        knownFatG += before * (1 - fatReduction);
      }
      if (validGram(item.proteinPerReferenceG)) {
        knownProteinG += item.proteinPerReferenceG * factor
          * (1 - proteinReduction);
      }
      continue;
    }
    const beforeFat = item.fatPerReferenceG * factor;
    fatBeforeTips += beforeFat;
    fatRemovedByTips += beforeFat * fatReduction;
    knownFatG += beforeFat * (1 - fatReduction);
    knownProteinG += item.proteinPerReferenceG * factor
      * (1 - proteinReduction);
  }
  knownFatG = round1(knownFatG);
  knownProteinG = round1(knownProteinG);
  const knownLevel = fatProteinLevel(knownFatG, knownProteinG);
  const high = settings.enabled && (manualHigh || knownLevel === "high");
  const level: FatProteinLevel = !settings.enabled
    ? (unknownCount > 0 ? "unknown" : knownLevel)
    : high ? "high"
      : unknownCount > 0 ? "unknown" : knownLevel;
  const tipReduction = fatBeforeTips > 0
    ? Math.round((fatRemovedByTips / fatBeforeTips) * 1000) / 1000 : 0;
  // A completed preparation tip that lowers the load also brings the
  // extra check earlier (never before 3 h); if the meal is no longer
  // high, the caller does not schedule the late alarm at all.
  const effectiveLateMinutes = Math.max(180,
    configuredLateMinutes - Math.round(tipReduction * 60));
  const extraInsulinUnits = fatProteinExtraUnits(high, settings);
  const messageFa = settings.enabled && high
    ? "ممکن است قند دیرتر بالا برود؛ حدود ۳ ساعت بعد یک تست بگیر."
    : "";
  const unknownMessageFa = settings.enabled && unknownCount > 0
    ? "چربی یا پروتئین یکی از خوراکی‌ها روی برچسب معلوم نیست؛ اثر دیررس نامشخص است و صفر حساب نشده است."
    : "";
  const detailFa = unknownCount > 0
    ? `چربی و پروتئینِ معلوم دست‌کم حدود ${knownFatG} و ${knownProteinG} گرم است؛ ${unknownCount} خوراکی نامشخص دارد.`
    : `چربی حدود ${knownFatG} گرم و پروتئین حدود ${knownProteinG} گرم؛ سطح اثر دیررس: ${fatProteinLevelFa(level)}.`;
  return {
    fatG: unknownCount > 0 ? null : knownFatG,
    proteinG: unknownCount > 0 ? null : knownProteinG,
    knownFatG, knownProteinG, unknownCount, level, high,
    manualHigh: manualHigh === true,
    tipDoneCount, tipCount, tipReduction,
    lateCheckMinutes: effectiveLateMinutes,
    extraInsulinUnits, messageFa, unknownMessageFa, detailFa, settings,
  };
}

/** Separate late-window prediction term (mg/dL), never folded into the
    carb coefficient. `learnedBias` comes from 3–5 h outcomes only. */
export function lateRisePredictionMgDl(
  summary: Pick<FatProteinSummary, "knownFatG" | "knownProteinG">
    & { level?: FatProteinLevel; high?: boolean },
  learnedBias = 0,
): number {
  if (summary.high !== true && summary.level !== "high") return 0;
  const score = summary.knownFatG + summary.knownProteinG * 0.6;
  const base = Math.min(70, Math.max(15, (score - 12) * 1.6));
  return Math.round(Math.min(110, Math.max(0, base + learnedBias)));
}


export interface BedtimeFatProteinAdvice {
  messageFa: string;
  suggestionsFa: string[];
  minutesToBedtime: number;
  lateCheckMinutes: number;
}

function tehranMinutesOfDay(iso: string): number | null {
  const d = new Date(iso);
  if (!Number.isFinite(d.getTime())) return null;
  const parts = new Intl.DateTimeFormat("en-GB", {
    timeZone: "Asia/Tehran", hour: "2-digit", minute: "2-digit",
    hour12: false,
  }).formatToParts(d);
  const get = (t: string) => Number(parts.find((x) => x.type === t)?.value ?? 0);
  return (get("hour") % 24) * 60 + get("minute");
}

/** Near-bedtime guidance for a high fat/protein food WITH carbohydrate.
    The late rise can land after sleep starts, so the advice is a
    smaller or lower-fat filling alternative, eating earlier when that
    is still possible, and a before-bed plus late check. It never
    leaves the child hungry and never simply says «do not eat»; with a
    low glucose it does not suggest eating less at all. */
export function bedtimeFatProteinAdvice(input: {
  entryIso: string;
  bedtimeTime: string;
  glucose: number | null;
  foodUnits: number;
  summary: Pick<FatProteinSummary, "high" | "level" | "lateCheckMinutes">;
}): BedtimeFatProteinAdvice | null {
  if (!input.summary.high || input.foodUnits < 1) return null;
  const nowMin = tehranMinutesOfDay(input.entryIso);
  const [bh = 22, bm = 0] = input.bedtimeTime.split(":").map(Number);
  if (nowMin === null || !Number.isFinite(bh) || !Number.isFinite(bm)) return null;
  const bedMin = bh * 60 + bm;
  let minutesToBedtime = bedMin - nowMin;
  if (minutesToBedtime < -720) minutesToBedtime += 1440;
  // Sensitive window: up to 3 h before bedtime, or already past it by
  // up to 2 h (a night snack whose rise lands in the small hours).
  if (minutesToBedtime > 180 || minutesToBedtime < -120) return null;
  const lowGlucose = input.glucose !== null && input.glucose < 90;
  const highGlucose = input.glucose !== null && input.glucose >= 180;
  const suggestionsFa = lowGlucose
    ? [
      "گرسنه نماند؛ همین خوراکی یا یک جایگزین سیرکننده کم‌چرب بخورد.",
      "قبل خواب قند را بگیر و آلارم دیررس را نگه دار.",
    ]
    : [
      highGlucose
        ? "اگر می‌شود مقدار کمتر، یا جایگزین کم‌چرب و سیرکننده مثل ماست کم‌چرب، تخم‌مرغ، پنیر کم‌چرب یا سبزی با پروتئین کم‌چرب."
        : "اگر می‌شود مقدار کمتر، یا جایگزین کم‌چرب و سیرکننده؛ گرسنه نماند.",
      minutesToBedtime > 45
        ? "اگر می‌شود همین حالا بخورد، نه نزدیک‌تر به خواب."
        : "قبل خواب قند را بگیر.",
      "آلارم اندازه‌گیری دیررس را نگه دار؛ بالا رفتن ممکن است به ساعت خواب یا نیمه‌شب برسد.",
    ];
  return {
    messageFa: "این خوراکی پرچرب/پرپروتئین نزدیک خواب است؛ قند ممکن است دیرتر، حتی بعد از خواب، بالا برود.",
    suggestionsFa,
    minutesToBedtime,
    lateCheckMinutes: input.summary.lateCheckMinutes,
  };
}
