/* Personal learning core (offline, on-device; identical server copy).
 *
 * What it learns, from the family's own log only:
 * - How much of the previous rapid dose is really still working at snack
 *   time ("IOB trust", bounded 0.65–1.15). The fixed quadratic model
 *   over-estimated it
 *   a snack in range about 2 h after lunch with no separate
 *   insulin, then a high reading before dinner. After that
 *   episode the trust drops so a similar snack is suggested ~1 u instead
 *   of a confident «نزن».
 * - Per-meal glucose bias (breakfast/lunch/dinner/snack), per-food
 *   association patterns, fat/protein, activity and illness context
 *   biases, observed correction sensitivity and carb response — all
 *   bounded EMAs over prediction residuals, shrunk toward neutral
 *   while the sample is small so one odd day cannot move a prediction
 *   at full weight.
 * - Suggestions carry a confidence level plus sample/pattern counts
 *   and a plain-Persian reason (how many observations, what pattern).
 *   They need repeated, recent, proportionate evidence and are
 *   withdrawn when recent episodes show the pattern has resolved, so
 *   the model neither nags on little data nor stays silent forever.
 * - Fasting / bedtime / night patterns for the doctor report.
 *
 * Safety shape: learning NEVER changes the doctor's settings (basal,
 * main coefficients, correction formula, hypo threshold). It only
 * adjusts the snack layer's active-insulin estimate inside manager-set
 * bounds, and produces written suggestions the manager/doctor may
 * accept or reject. One odd episode cannot flip the model: steps are
 * capped, outliers are down-weighted, illness/activity episodes do not
 * move the main biases, and incomplete episodes (no follow-up reading,
 * other food in between, unknown carbs, hypo in between) are marked
 * uncertain and teach nothing. The manager can switch learning off or
 * reset it in settings; the episode history stays visible either way.
 */

import { lateRisePredictionMgDl } from "./fat-protein";

export type LearningMeal = "breakfast" | "lunch" | "dinner" | "snack";

export interface LearningEntry {
  id?: number | string;
  kind: string;
  status: string;
  occurredAt: string;
  payload: Record<string, unknown>;
  deletedAt?: string | null;
}

export interface MealEpisode {
  mealEntryId: number | string;
  meal: LearningMeal;
  atIso: string;
  startGlucose: number;
  foodUnits: number;
  carbsG: number;
  insulinGiven: number;
  rawDose: number;
  lastRapidUnits: number | null;
  minutesSinceRapid: number | null;
  activity: boolean;
  illness: boolean;
  highFatProtein: boolean;
  fatG: number | null;
  proteinG: number | null;
  fatProteinLevel: string;
  tipDoneCount: number;
  tipCount: number;
  /** Separate 3-5 h late endpoint for high fat/protein meals. */
  lateEndGlucose: number | null;
  lateMinutes: number | null;
  lateResidual: number | null;
  lateCertain: boolean;
  lateOutcome: "high" | "ok" | "low" | "unknown";
  unknownCarbs: boolean;
  itemsFa: string;
  items: string[];
  endGlucose: number | null;
  endAtIso: string | null;
  endMinutes: number | null;
  /** Model prediction made before the outcome (stored snapshot when the
      meal was recorded, otherwise the doctor-model prediction). */
  predictedEndGlucose: number | null;
  /** actual − predicted; positive means glucose rose more than expected. */
  residual: number | null;
  certain: boolean;
  uncertainReasonFa: string | null;
  quality: number;
  outcome: "high" | "ok" | "low" | "unknown";
  trustedIob: boolean;
  trustBefore: number;
  trustAfter: number;
  coefficient: number;
  /** False when no coefficient was stored: fallback, not evidence. */
  coefficientRecorded: boolean;
}

export interface SimilarHighEpisode {
  startGlucose: number;
  endGlucose: number;
  carbsG: number;
  atIso: string;
}

export interface LearningSuggestion {
  id: string;
  textFa: string;
  evidenceFa: string;
  /** How strong the evidence is; manager accept/reject stays in the UI. */
  confidence?: "low" | "medium" | "high";
  /** Observations the suggestion was judged on (the denominator). */
  sampleCount?: number;
  /** Observations showing the pattern (the numerator). */
  patternCount?: number;
}

export interface FoodPattern {
  nameFa: string;
  episodes: number;
  highCount: number;
  lowCount: number;
  /** Mean actual-minus-predicted glucose when this food was in the
      meal. Association only — other foods in the meal share it. */
  meanResidual: number;
  confidence: "low" | "medium" | "high";
  lastAtIso: string;
}

export interface PatternStats {
  count: number;
  mean: number | null;
  highCount: number;
  lowCount: number;
}

export interface LearningState {
  enabled: boolean;
  /** Multiplier on estimated active insulin at snack time, 0.65–1.15. */
  iobTrust: number;
  episodes: MealEpisode[];
  certainEpisodes: number;
  certainSnackEpisodes: number;
  meanAbsError: number | null;
  confidence: "low" | "medium" | "high";
  mealBias: Record<LearningMeal, number>;
  carbResponse: Record<LearningMeal, number>;
  /** Learned late (3-5 h) fat/protein bias, mg/dL. Never folded into
      the main coefficient or the early prediction. */
  fatProteinBias: number;
  lateFatProteinBias: number;
  lateEpisodes: number;
  lateHighCount: number;
  tipStats: {
    withTip: { episodes: number; lateHigh: number; avgLateRise: number | null };
    withoutTip: { episodes: number; lateHigh: number; avgLateRise: number | null };
  };
  activityBias: number;
  illnessBias: number;
  correctionSensitivity: number;
  correctionEpisodes: number;
  fasting: PatternStats;
  bedtime: PatternStats;
  night: PatternStats;
  similarHigh: SimilarHighEpisode | null;
  suggestions: LearningSuggestion[];
  /** Per-food patterns with at least two certain episodes, strongest
      first. Empty until a food repeats — no guessing from one meal. */
  foodPatterns: FoodPattern[];
  /** Data sufficiency: insufficient (<3 certain episodes — observe only,
      no firm suggestion), building (3-7), enough (>=8). */
  dataState: "insufficient" | "building" | "enough";
  /** Night/bedtime -> next fasting rise (dawn/morning pattern). */
  morningRise: { pairs: number; rises: number; avgRise: number | null };
  /** Hypo events + readings below threshold, last 14 days. */
  hypoCount14d: number;
  /** Basal timing regularity, last 14 days (Tehran minutes of day). */
  basalTiming: { count: number; spreadMinutes: number | null };
}

export interface LearningSettingsLike {
  /** Observe and suggest. On by default; suggestions only. */
  enabled: boolean;
  /** Apply learning to the snack dose. Default OFF until the manager
      explicitly enables it after doctor confirmation. */
  applyToDose?: boolean;
  /** Doctor confirmed learning may move the dose (audit B12). */
  doctorConfirmed?: boolean;
  resetAt: string | null;
}

export const DEFAULT_LEARNING: LearningSettingsLike & {
  doctorConfirmed: boolean;
  aiEnabled: boolean;
  aiConsentAt: string | null;
  dismissedSuggestionIds: string[];
  aiPending: { requestedAt: string } | null;
  aiAnalysis: {
    atIso: string;
    summaryFa: string;
    suggestions: { id: string; textFa: string; status: "pending" | "accepted" | "rejected" }[];
  } | null;
} = {
  enabled: true,
  applyToDose: false,
  doctorConfirmed: false,
  resetAt: null,
  aiEnabled: false,
  aiConsentAt: null,
  dismissedSuggestionIds: [],
  aiPending: null,
  aiAnalysis: null,
};

const DAY_MS = 86400000;
export const LEARNING_WINDOW_DAYS = 21;
const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));
const round3 = (v: number) => Math.round(v * 1000) / 1000;
const num = (v: unknown): number | null =>
  (typeof v === "number" && Number.isFinite(v) ? v : null);
const faNum = (v: number): string =>
  String(Math.round(v)).replace(/\d/g,
    (d) => "۰۱۲۳۴۵۶۷۸۹"[Number(d)] ?? d);
/** Confidence from evidence volume: repeated pattern + a real
    denominator. Two matching episodes is never "high". */
const evidenceConfidence = (
  pattern: number, sample: number,
): "low" | "medium" | "high" =>
  pattern >= 4 && sample >= 6 ? "high"
    : pattern >= 3 && sample >= 8 ? "high"
      : pattern >= 2 ? "medium" : "low";

function mealOf(e: LearningEntry): LearningMeal | null {
  const m = e.payload.meal;
  return m === "breakfast" || m === "lunch" || m === "dinner" || m === "snack"
    ? m : null;
}

interface Reading { glucose: number; atMs: number; label: string; entryId: number | string }

function readingsOf(entries: LearningEntry[]): Reading[] {
  const out: Reading[] = [];
  for (const e of entries) {
    const atMs = new Date(e.occurredAt).getTime();
    if (!Number.isFinite(atMs)) continue;
    if (e.kind === "glucose" || e.kind === "meal") {
      /* A reused earlier reading (context for a zero-unit snack,
         glucoseContextOnly) is NOT a new measurement at the meal
         time and must never teach as one. If its real measured-at
         time is stored, it counts at THAT time (dedupe merges it
         with the original test); without it, it is skipped. */
      if (e.payload._queueFailed) continue;
      const contextOnly = e.kind === "meal"
        && (e.payload.glucoseContextOnly === true
          || (num(e.payload.glucoseAgeMinutes) ?? 0) > 0);
      const g = num(e.payload.glucose);
      if (g !== null) {
        /* Context reading counts at its real measured time (D12),
           never at the meal time; without that time it is skipped. */
        const measuredMs = typeof e.payload.glucoseMeasuredAt === "string"
          ? new Date(e.payload.glucoseMeasuredAt).getTime() : NaN;
        if (contextOnly && !Number.isFinite(measuredMs)) continue;
        out.push({
          glucose: g,
          atMs: contextOnly ? measuredMs : atMs,
          entryId: e.id ?? e.occurredAt,
          label: contextOnly ? ""
            : typeof e.payload.label === "string" ? e.payload.label : "",
        });
      }
    } else if (e.kind === "hypo") {
      const rs = e.payload.readings;
      if (Array.isArray(rs)) {
        for (const r of rs as Record<string, unknown>[]) {
          const g = num(r?.glucose);
          const at = typeof r?.at === "string" ? new Date(r.at).getTime() : NaN;
          if (g !== null && Number.isFinite(at)) {
            out.push({ glucose: g, atMs: at, entryId: e.id ?? e.occurredAt, label: "افت قند" });
          }
        }
      }
    }
  }
  out.sort((a, b) => a.atMs - b.atMs);
  /* Same dedupe as reports: a standalone test and the meal's own
     pre-meal glucose in the same minute are one reading. */
  const kept: Reading[] = [];
  for (const r of out) {
    if (!kept.some((k) => k.glucose === r.glucose
      && r.atMs - k.atMs <= 60000)) kept.push(r);
  }
  return kept;
}

function patternStats(readings: Reading[], labels: string[], hypoThreshold: number): PatternStats {
  const sel = readings.filter((r) => labels.includes(r.label));
  if (sel.length === 0) return { count: 0, mean: null, highCount: 0, lowCount: 0 };
  return {
    count: sel.length,
    mean: Math.round(sel.reduce((a, r) => a + r.glucose, 0) / sel.length),
    highCount: sel.filter((r) => r.glucose > 180).length,
    lowCount: sel.filter((r) => r.glucose < hypoThreshold).length,
  };
}

export interface LearningOptions {
  settings: LearningSettingsLike;
  /** Only episodes completed before this instant teach the model. */
  beforeIso: string;
  insulinDurationHours: number;
  correctionDivisor: number;
  coefficients: Record<LearningMeal, number>;
  hypoThreshold: number;
  /** Current snack size, for finding a similar past high episode. */
  currentFoodUnits?: number;
}

/** Predicted glucose at the follow-up check, from the doctor model plus
    the learned biases. Stored with the meal so the prediction error can
    be measured honestly when the next reading arrives. */
export function predictEndGlucose(input: {
  startGlucose: number;
  foodUnits: number;
  insulinGiven: number;
  activeInsulinAtMeal: number;
  meal: LearningMeal;
  activity?: boolean;
  illness?: boolean;
  highFatProtein?: boolean;
}, state: Pick<LearningState, "iobTrust" | "mealBias" | "fatProteinBias" | "activityBias" | "illnessBias">,
opts: { correctionDivisor: number; coefficients: Record<LearningMeal, number> }): number {
  const coeff = opts.coefficients[input.meal] || 1.2;
  const perUnit = opts.correctionDivisor / coeff;
  const predicted = input.startGlucose
    + input.foodUnits * opts.correctionDivisor
    - input.insulinGiven * perUnit
    - input.activeInsulinAtMeal * state.iobTrust * 0.8 * perUnit
    + (state.mealBias[input.meal] ?? 0)
    // Fat/protein late bias is NOT in the early prediction: it belongs
    // to the separate 3-5 h late window (predictLateGlucose).
    + (input.activity ? state.activityBias : 0)
    + (input.illness ? state.illnessBias : 0);
  return Math.round(clamp(predicted, 40, 500));
}

/** Separate late-window prediction for a high fat/protein meal. */
export function predictLateGlucose(input: {
  startGlucose: number; high: boolean;
  knownFatG: number; knownProteinG: number;
}, state: Pick<LearningState, "lateFatProteinBias">): number {
  const rise = lateRisePredictionMgDl({
    high: input.high, knownFatG: input.knownFatG,
    knownProteinG: input.knownProteinG,
  }, state.lateFatProteinBias);
  return Math.round(clamp(input.startGlucose + rise, 40, 550));
}

export function computeLearning(
  entriesIn: LearningEntry[], opts: LearningOptions,
): LearningState {
  const beforeMs = new Date(opts.beforeIso).getTime();
  const resetMs = opts.settings.resetAt
    ? new Date(opts.settings.resetAt).getTime() : NaN;
  const windowStart = beforeMs - LEARNING_WINDOW_DAYS * DAY_MS;
  const seenEpisodeKeys = new Set<string>();
  const entries = entriesIn
    .filter((e) => {
      // Unverified imports and server-refused queue entries never teach.
      if (e.payload?.unverifiedImport === true) return false;
      if (e.payload?._queueFailed) return false;
      // test48: validity first — a deleted copy must not reserve
      // the dedupe key and drop the live version with it.
      if (e.deletedAt) return false;
      const mut = (e as { clientMutationId?: unknown }).clientMutationId;
      const dedupeKey = typeof mut === "string" && mut
        ? `mut:${mut}`
        : e.kind === "meal"
          ? `meal:${e.occurredAt}:${String(e.payload?.meal)}:${e.status}:${String(e.payload?.glucose)}:${String(e.payload?.foodUnits)}`
          : null;
      if (dedupeKey) {
        if (seenEpisodeKeys.has(dedupeKey)) return false;
        seenEpisodeKeys.add(dedupeKey);
      }
      const t = new Date(e.occurredAt).getTime();
      return Number.isFinite(t) && t < beforeMs && t >= windowStart - DAY_MS;
    })
    .sort((a, b) => new Date(a.occurredAt).getTime() - new Date(b.occurredAt).getTime());
  const readings = readingsOf(entries);
  const durationMinutes = opts.insulinDurationHours * 60;

  let trust = 1;
  const trustDayUse = new Map<string, number>();
  const mealBias: Record<LearningMeal, number> = { breakfast: 0, lunch: 0, dinner: 0, snack: 0 };
  const carbResponse: Record<LearningMeal, number> = { breakfast: 1, lunch: 1, dinner: 1, snack: 1 };
  let fatProteinBias = 0;
  let activityBias = 0;
  let illnessBias = 0;
  let correctionSensitivity = 1;
  let correctionEpisodes = 0;
  // Episodes that actually moved each bias, for small-sample shrinkage:
  // effective = raw * n/(n+2) (bias) or 1+(raw-1)*n/(n+3) (ratios).
  const biasCount: Record<LearningMeal, number> = {
    breakfast: 0, lunch: 0, dinner: 0, snack: 0,
  };
  let lateBiasCount = 0;
  const shrunkBias = (): Record<LearningMeal, number> => ({
    breakfast: round3(mealBias.breakfast * biasCount.breakfast / (biasCount.breakfast + 2)),
    lunch: round3(mealBias.lunch * biasCount.lunch / (biasCount.lunch + 2)),
    dinner: round3(mealBias.dinner * biasCount.dinner / (biasCount.dinner + 2)),
    snack: round3(mealBias.snack * biasCount.snack / (biasCount.snack + 2)),
  });
  const episodes: MealEpisode[] = [];

  const injectedBefore = (atMs: number, excludeId: number | string) => {
    // test48: active insulin is the SUM over every still-active
    // rapid (quadratic), identical to Android. Two 4u doses at
    // 12:00 and 13:00 are 3.25u active at 14:00, not 2.25u.
    let best: { units: number; atMs: number; activeSum: number } | null = null;
    let activeSum = 0;
    for (const e of entries) {
      if (e.kind !== "meal" || e.status !== "injected") continue;
      if ((e.id ?? e.occurredAt) === excludeId) continue;
      const t = new Date(e.occurredAt).getTime();
      if (t >= atMs) continue;
      const units = num(e.payload.actualUnits) ?? num(e.payload.finalUnits);
      if (units === null || units <= 0) continue;
      if (!best || t > best.atMs) best = { units, atMs: t, activeSum: 0 };
      const tau = (atMs - t) / 60000 / durationMinutes;
      if (tau < 1) activeSum += units * (1 - tau) * (1 - tau);
    }
    return best ? { ...best, activeSum } : null;
  };

  const claimedEndpoints = new Set<string>();
  for (const e of entries) {
    if (e.kind !== "meal") continue;
    if (e.status !== "injected" && e.status !== "no_insulin" && e.status !== "not_injected") continue;
    const meal = mealOf(e);
    const startGlucose = num(e.payload.glucose);
    const foodUnits = num(e.payload.foodUnits);
    /* Zero-carb food teaches nothing about carb response, however the
       glucose was entered (fresh or reused) — audit D4. Unknown-carb
       stays an uncertain episode below, never a certain teacher. */
    if (foodUnits === 0 && e.payload.hasUnknownCarbs !== true) continue;
    const atMs = new Date(e.occurredAt).getTime();
    if (!meal || startGlucose === null || foodUnits === null) continue;
    /* A context-only start glucose is an old reading, not the
       glucose at this meal: the episode must not teach. */
    if (e.payload.glucoseContextOnly === true
      || (num(e.payload.glucoseAgeMinutes) ?? 0) > 30) continue;
    if (atMs < windowStart) continue;
    if (Number.isFinite(resetMs) && atMs <= resetMs) continue;

    const ctx = (e.payload.snackContext && typeof e.payload.snackContext === "object")
      ? e.payload.snackContext as Record<string, unknown> : {};
    const activity = ctx.activity === true;
    const illness = ctx.illness === true || ctx.fever === true;
    const fpSnap = (e.payload.fatProtein && typeof e.payload.fatProtein === "object")
      ? e.payload.fatProtein as Record<string, unknown> : null;
    const highFatProtein = ctx.highFatProtein === true || fpSnap?.high === true;
    const fatG = fpSnap ? num(fpSnap.knownFatG) : null;
    const proteinG = fpSnap ? num(fpSnap.knownProteinG) : null;
    const fatProteinLevel = fpSnap && typeof fpSnap.level === "string"
      ? fpSnap.level : (highFatProtein ? "high" : "unknown");
    const tipDoneCount = fpSnap ? (num(fpSnap.tipDoneCount) ?? 0) : 0;
    const tipCount = fpSnap ? (num(fpSnap.tipCount) ?? 0) : 0;
    const unknownCarbs = e.payload.hasUnknownCarbs === true;
    const insulinGiven = e.status === "injected"
      ? (num(e.payload.actualUnits) ?? num(e.payload.finalUnits) ?? 0) : 0;
    const coeff = num(e.payload.coefficient) ?? opts.coefficients[meal];
    const rawDose = num(e.payload.raw) ?? foodUnits * coeff;
    const prev = injectedBefore(atMs, e.id ?? e.occurredAt);
    const minutesSinceRapid = prev ? (atMs - prev.atMs) / 60000 : null;
    const activeAtMeal = prev ? prev.activeSum : 0;
    const itemNames = Array.isArray(e.payload.items)
      ? (e.payload.items as Record<string, unknown>[])
        .map((it) => (typeof it?.name === "string" ? it.name.trim() : ""))
        .filter(Boolean)
      : [];
    const items = itemNames.join("، ");

    // Follow-up reading: snack 60–240 min later, main meal 90–210 min.
    // The next meal's pre-meal glucose counts (that is how the high follow-up was
    // measured). Anything eaten in between makes the episode uncertain.
    const [loMin, hiMin] = meal === "snack" ? [60, 240] : [90, 210];
    const endpoint = readings.find((r) =>
      r.entryId !== (e.id ?? e.occurredAt)
      && !claimedEndpoints.has(`${r.entryId}:${r.atMs}`)
      && r.atMs >= atMs + loMin * 60000
      && r.atMs <= atMs + hiMin * 60000
      && r.atMs < beforeMs) ?? null;
    if (endpoint) claimedEndpoints.add(`${endpoint.entryId}:${endpoint.atMs}`);
    let uncertainReasonFa: string | null = null;
    if (!endpoint) uncertainReasonFa = "اندازه‌گیری بعدی در بازه لازم ثبت نشده است.";
    else {
      const otherFood = entries.some((o) => {
        if (o.kind !== "meal" || (o.id ?? o.occurredAt) === (e.id ?? e.occurredAt)) return false;
        const t = new Date(o.occurredAt).getTime();
        if (t <= atMs + 10 * 60000 || t >= endpoint.atMs) return false;
        return (num(o.payload.foodUnits) ?? 0) > 0
          || o.payload.hasUnknownCarbs === true;
      });
      const hypoBetween = entries.some((o) => o.kind === "hypo"
        && new Date(o.occurredAt).getTime() > atMs
        && new Date(o.occurredAt).getTime() < endpoint.atMs)
        || readings.some((r) => r.entryId !== (e.id ?? e.occurredAt)
          && r.glucose < opts.hypoThreshold
          && r.atMs > atMs && r.atMs < endpoint.atMs);
      const rapidBetween = entries.some((o) => {
        if (o.kind !== "meal" || (o.id ?? o.occurredAt) === (e.id ?? e.occurredAt)) return false;
        if (o.status !== "injected") return false;
        const t = new Date(o.occurredAt).getTime();
        return t > atMs + 10 * 60000 && t < endpoint.atMs
          && ((num(o.payload.actualUnits) ?? num(o.payload.finalUnits) ?? 0) > 0);
      });
      if (otherFood) uncertainReasonFa = "بین این وعده و اندازه‌گیری بعدی خوراکی دیگری ثبت شده است.";
      else if (rapidBetween) uncertainReasonFa = "بین این وعده و اندازه‌گیری بعدی انسولین دیگری تزریق شده است.";
      else if (hypoBetween) uncertainReasonFa = "بین این وعده و اندازه‌گیری بعدی افت قند ثبت شده است.";
      else if (unknownCarbs) uncertainReasonFa = "کربوهیدرات یکی از خوراکی‌ها نامشخص بوده است.";
    }

    // Late endpoint (3-5 h) for high fat/protein meals, separate from
    // the early follow-up. Other food / hypo / unknown carbs before it
    // make the late episode uncertain and it teaches nothing.
    let lateEndGlucose: number | null = null;
    let lateMinutes: number | null = null;
    let lateCertain = false;
    if (highFatProtein) {
      const late = readings.find((r) =>
        r.entryId !== (e.id ?? e.occurredAt)
        && r.atMs >= atMs + 180 * 60000
        && r.atMs <= atMs + 300 * 60000
        && r.atMs < beforeMs) ?? null;
      if (late) {
        lateEndGlucose = late.glucose;
        lateMinutes = Math.round((late.atMs - atMs) / 60000);
        const otherFoodLate = entries.some((o) => {
          if (o.kind !== "meal" || (o.id ?? o.occurredAt) === (e.id ?? e.occurredAt)) return false;
          const t = new Date(o.occurredAt).getTime();
          return t > atMs + 10 * 60000 && t < late.atMs
            && ((num(o.payload.foodUnits) ?? 0) > 0
              || o.payload.hasUnknownCarbs === true);
        });
        const hypoLate = entries.some((o) => o.kind === "hypo"
          && new Date(o.occurredAt).getTime() > atMs
          && new Date(o.occurredAt).getTime() < late.atMs)
          || readings.some((r) => r.entryId !== (e.id ?? e.occurredAt)
            && r.glucose < opts.hypoThreshold
            && r.atMs > atMs && r.atMs < late.atMs);
        const rapidLate = entries.some((o) => {
          if (o.kind !== "meal" || (o.id ?? o.occurredAt) === (e.id ?? e.occurredAt)) return false;
          if (o.status !== "injected") return false;
          const t = new Date(o.occurredAt).getTime();
          return t > atMs + 10 * 60000 && t < late.atMs
            && ((num(o.payload.actualUnits) ?? num(o.payload.finalUnits) ?? 0) > 0);
        });
        lateCertain = !otherFoodLate && !hypoLate && !rapidLate && !unknownCarbs;
      }
    }
    const storedLatePrediction = (e.payload.prediction
      && typeof e.payload.prediction === "object")
      ? num((e.payload.prediction as Record<string, unknown>).predictedLateGlucose)
      : null;
    const predictedLate = storedLatePrediction ?? predictLateGlucose({
      startGlucose, high: highFatProtein,
      knownFatG: fatG ?? 0, knownProteinG: proteinG ?? 0,
    }, {
      lateFatProteinBias: round3(
        fatProteinBias * lateBiasCount / (lateBiasCount + 2)),
    });
    const lateResidual = lateEndGlucose !== null
      ? lateEndGlucose - predictedLate : null;
    const lateOutcome: MealEpisode["lateOutcome"] = lateEndGlucose === null
      ? "unknown"
      : lateEndGlucose > 180 && lateEndGlucose - startGlucose >= 30 ? "high"
        : lateEndGlucose < 90 ? "low" : "ok";

    const trustBefore = trust;
    const stateBefore = {
      iobTrust: trust, mealBias: shrunkBias(),
      fatProteinBias, activityBias, illnessBias,
    };
    const storedPrediction = (e.payload.prediction
      && typeof e.payload.prediction === "object")
      ? num((e.payload.prediction as Record<string, unknown>).predictedEndGlucose)
      : null;
    const predictedEndGlucose = storedPrediction ?? predictEndGlucose({
      startGlucose, foodUnits, insulinGiven,
      activeInsulinAtMeal: activeAtMeal, meal,
      activity, illness, highFatProtein,
    }, stateBefore, opts);
    const endGlucose = endpoint?.glucose ?? null;
    const residual = endGlucose !== null ? endGlucose - predictedEndGlucose : null;
    // "low" means the follow-up itself is low. A big drop that lands
    // in range (300 -> 240) is correction working, not a low, and must
    // never feed a "lower the coefficient" suggestion.
    const outcome: MealEpisode["outcome"] = endGlucose === null ? "unknown"
      : endGlucose > 180
        && (endGlucose - startGlucose > 40 || (residual ?? 0) >= 50) ? "high"
        : endGlucose < 90 ? "low" : "ok";
    const trustedIob = meal === "snack" && insulinGiven < rawDose - 0.01
      && activeAtMeal > 0;
    const certain = uncertainReasonFa === null && endGlucose !== null;
    // Quality weight: context-confounded or outlier episodes teach less.
    let quality = certain ? 1 : 0;
    if (certain && (activity || illness)) quality = 0.3;
    if (certain && residual !== null && Math.abs(residual) > 80) quality *= 0.35;

    // A high-fat episode whose only follow-up is already in the late
    // window must not move the main coefficient/carb/IOB model: the
    // late model below owns that residual.
    const earlyIsLate = highFatProtein && endpoint !== null
      && (endpoint.atMs - atMs) >= 180 * 60000;
    if (opts.settings.enabled && lateCertain && lateResidual !== null) {
      const q = (activity || illness) ? 0.3 : 1;
      fatProteinBias = round3(clamp(
        fatProteinBias + 0.12 * q * clamp(lateResidual, -50, 50), -30, 70));
      lateBiasCount += 1;
    }
    if (opts.settings.enabled && certain && !earlyIsLate
      && endGlucose !== null && residual !== null) {
      const boundedResidual = clamp(residual, -40, 40); // Huber cap
      if (!illness && !activity) {
        mealBias[meal] = round3(clamp(
          mealBias[meal] + 0.2 * quality * boundedResidual, -60, 60));
        const carbObs = clamp(
          1 + residual / (foodUnits * opts.correctionDivisor + 50), 0.6, 1.6);
        carbResponse[meal] = round3(clamp(
          carbResponse[meal] + 0.2 * quality * (carbObs - carbResponse[meal]),
          0.6, 1.6));
        biasCount[meal] += 1;
      }
      if (activity) {
        activityBias = round3(clamp(
          activityBias + 0.15 * boundedResidual, -40, 40));
      }
      if (illness) {
        illnessBias = round3(clamp(
          illnessBias + 0.15 * boundedResidual, -40, 40));
      }
      const correctionUnits = num(e.payload.correction) ?? 0;
      if (correctionUnits > 0.3 && !illness) {
        const perUnit = opts.correctionDivisor / (coeff || 1.2);
        const obs = clamp(
          1 - residual / (correctionUnits * perUnit + 50), 0.5, 1.5);
        correctionSensitivity = round3(clamp(
          correctionSensitivity + 0.2 * quality * (obs - correctionSensitivity),
          0.6, 1.4));
        correctionEpisodes += 1;
      }
      if (trustedIob && !illness && !activity) {
        // Spec caps: at most 0.04 per observation, 0.10 per Tehran day,
        // hard bounds 0.65-1.15. The episodic anti-zero memory, not a
        // parameter jump, is what blocks a confident repeat «نزن».
        const dayKey = new Intl.DateTimeFormat("en-CA", {
          timeZone: "Asia/Tehran", year: "numeric", month: "2-digit", day: "2-digit",
        }).format(new Date(atMs));
        const usedToday = trustDayUse.get(dayKey) ?? 0;
        const cap = Math.min(0.04, Math.max(0, 0.10 - usedToday));
        let delta = 0;
        if (outcome === "high") delta = -cap * quality;
        else if (outcome === "low") delta = cap * quality;
        else delta = Math.min(cap, (1 - trust) * 0.15) * quality;
        trustDayUse.set(dayKey, usedToday + Math.abs(delta));
        trust = round3(clamp(trust + delta, 0.65, 1.15));
      }
    }

    episodes.push({
      mealEntryId: e.id ?? e.occurredAt,
      meal, atIso: e.occurredAt, startGlucose, foodUnits,
      carbsG: Math.round(foodUnits * 15 * 10) / 10,
      insulinGiven, rawDose: Math.round(rawDose * 100) / 100,
      lastRapidUnits: prev?.units ?? null,
      minutesSinceRapid: minutesSinceRapid !== null
        ? Math.round(minutesSinceRapid) : null,
      activity, illness, highFatProtein, fatG, proteinG, fatProteinLevel,
      tipDoneCount, tipCount, lateEndGlucose, lateMinutes, lateResidual,
      lateCertain, lateOutcome, unknownCarbs, itemsFa: items, items: itemNames,
      endGlucose,
      endAtIso: endpoint ? new Date(endpoint.atMs).toISOString() : null,
      endMinutes: endpoint ? Math.round((endpoint.atMs - atMs) / 60000) : null,
      predictedEndGlucose, residual,
      certain, uncertainReasonFa, quality, outcome, trustedIob,
      trustBefore, trustAfter: trust,
      coefficient: coeff,
      coefficientRecorded: num(e.payload.coefficient) !== null,
    });
  }

  const certainEpisodes = episodes.filter((ep) => ep.certain);
  const lastCertain = certainEpisodes[certainEpisodes.length - 1];
  if (lastCertain) {
    const ageDays = Math.max(0,
      (beforeMs - new Date(lastCertain.atIso).getTime()) / 86400000);
    trust = round3(1 + (trust - 1) * Math.pow(0.5, ageDays / 90));
  }
  const certainSnack = certainEpisodes.filter((ep) => ep.meal === "snack");
  const errors = certainEpisodes
    .map((ep) => (ep.residual !== null ? Math.abs(ep.residual) : null))
    .filter((v): v is number => v !== null)
    .slice(-20);
  const meanAbsError = errors.length
    ? Math.round(errors.reduce((a, b) => a + b, 0) / errors.length) : null;
  const lastCertainAgeDays = lastCertain
    ? (beforeMs - new Date(lastCertain.atIso).getTime()) / DAY_MS : Infinity;
  const confidence: LearningState["confidence"] =
    lastCertainAgeDays > 14 ? "low"
      : certainEpisodes.length >= 8 && meanAbsError !== null
        && meanAbsError < 45 && lastCertainAgeDays <= 7 ? "high"
        : certainEpisodes.length >= 3 ? "medium" : "low";

  let similarHigh: SimilarHighEpisode | null = null;
  if (opts.currentFoodUnits && opts.currentFoodUnits > 0) {
    const currentCarbs = opts.currentFoodUnits * 15;
    // Only the LATEST similar snack counts, and only within 14 days:
    // if a similar snack since then ended fine, the pattern has
    // resolved and the anti-zero memory must not block forever.
    const latestSimilar = [...certainSnack].reverse().find((ep) =>
      ep.quality >= 0.9
      && ep.insulinGiven < ep.rawDose - 0.01
      && ep.carbsG >= currentCarbs * 0.55 && ep.carbsG <= currentCarbs * 1.8
      && ep.endGlucose !== null
      && beforeMs - new Date(ep.atIso).getTime() <= 14 * DAY_MS);
    const match = latestSimilar?.outcome === "high" ? latestSimilar : undefined;
    if (match && match.endGlucose !== null) {
      similarHigh = {
        startGlucose: match.startGlucose, endGlucose: match.endGlucose,
        carbsG: match.carbsG, atIso: match.atIso,
      };
    }
  }

  // test48: reset boundary identical to Android — readings at or
  // before the reset never enter recent stats.
  const recentReadings = readings.filter((r) =>
    r.atMs >= beforeMs - 14 * DAY_MS && r.atMs < beforeMs
    && (!Number.isFinite(resetMs) || r.atMs > resetMs));
  const fasting = patternStats(recentReadings, ["ناشتا / قبل صبحانه", "ناشتا"], opts.hypoThreshold);
  const bedtime = patternStats(recentReadings, ["قبل خواب"], opts.hypoThreshold);
  const night = patternStats(recentReadings, ["۳ بامداد"], opts.hypoThreshold);

  const suggestions: LearningSuggestion[] = [];
  const mealFa: Record<LearningMeal, string> = {
    breakfast: "صبحانه", lunch: "ناهار", dinner: "شام", snack: "میان‌وعده",
  };
  /* Suggestion evidence rules, shared by every pattern below:
     - judged on the most recent episodes only (last 8), so old data
       cannot keep a suggestion alive after the pattern resolves;
     - withdrawn when enough recent episodes after the last pattern
       episode ended fine (resolved), even inside the 21-day window;
     - needs a proportion AND a mean residual in the same direction,
       so scattered highs among mostly-fine meals stay silent;
     - every suggestion states sample + pattern counts in Persian. */
  const meanResidual = (eps: MealEpisode[]): number => eps.length
    ? Math.round(eps.reduce((a, ep) => a + (ep.residual ?? 0), 0) / eps.length)
    : 0;
  const sinceLast = (
    eps: MealEpisode[], outcome: MealEpisode["outcome"],
  ): number => {
    let n = 0;
    for (let i = eps.length - 1; i >= 0; i -= 1) {
      if (eps[i]?.outcome === outcome) break;
      n += 1;
    }
    return n;
  };
  const nightReadings = recentReadings.filter(
    (r) => r.label === "۳ بامداد" || r.label === "قبل خواب");
  const fastingReadings = recentReadings.filter(
    (r) => r.label === "ناشتا / قبل صبحانه" || r.label === "ناشتا");

  for (const meal of ["breakfast", "lunch", "dinner"] as LearningMeal[]) {
    // Only the CURRENT coefficient era, recorded and injected:
    // stop at the first episode not recorded with the current
    // coefficient (older equal-value eras never pool).
    const currentCoeff = opts.coefficients[meal] ?? 0;
    const era: MealEpisode[] = [];
    if (currentCoeff > 0) {
      for (let i = episodes.length - 1; i >= 0; i -= 1) {
        const ep = episodes[i]!;
        if (ep.meal !== meal) continue;
        if (!ep.coefficientRecorded
          || Math.abs(ep.coefficient - currentCoeff) >= 0.001) break;
        era.push(ep);
      }
      era.reverse();
    }
    const eps = era
      .filter((ep) => ep.certain && !ep.illness && !ep.activity
        && ep.insulinGiven > 0)
      .slice(-8);
    const highs = eps.filter((ep) => ep.outcome === "high");
    const lows = eps.filter((ep) => ep.outcome === "low");
    const literalHighs = eps.filter((ep) => (ep.endGlucose ?? 0) > 180);
    const literalLows = eps.filter(
      (ep) => (ep.endGlucose ?? Number.MAX_VALUE) < 90);
    if (highs.length >= 3 && highs.length >= eps.length * 0.4
      && meanResidual(eps) >= 15 && sinceLast(eps, "high") < 3) {
      suggestions.push({
        id: `coef-up-${meal}`,
        textFa: `قند بعد از ${mealFa[meal]} با ضریب فعلی چند بار بالای ۱۸۰ مانده؛ با دکتر صحبت کنید و خودتان تغییرش ندهید.`,
        evidenceFa: `در ${faNum(eps.length)} ${mealFa[meal]} بررسی‌شده با ضریب فعلی، ${faNum(literalHighs.length)} بار قند بعد از غذا بالای ۱۸۰ بوده و قند به‌طور میانگین ${faNum(meanResidual(eps))} واحد بیشتر از پیش‌بینی بود.`,
        confidence: evidenceConfidence(highs.length, eps.length),
        sampleCount: eps.length, patternCount: literalHighs.length,
      });
    }
    if (lows.length >= 2 && lows.length >= eps.length * 0.3
      && meanResidual(eps) <= -15 && sinceLast(eps, "low") < 3) {
      suggestions.push({
        id: `coef-down-${meal}`,
        textFa: `قند بعد از ${mealFa[meal]} با ضریب فعلی چند بار زیر ۹۰ آمده؛ با دکتر صحبت کنید و خودتان تغییرش ندهید.`,
        evidenceFa: `در ${faNum(eps.length)} ${mealFa[meal]} بررسی‌شده با ضریب فعلی، ${faNum(literalLows.length)} بار قند بعد از غذا زیر ۹۰ بوده و قند به‌طور میانگین ${faNum(-meanResidual(eps))} واحد کمتر از پیش‌بینی بود.`,
        confidence: evidenceConfidence(lows.length, eps.length),
        sampleCount: eps.length, patternCount: literalLows.length,
      });
    }
  }
  // Snack pattern for the manager: repeated certain snack highs.
  // One high snack only feeds the episodic similar-snack safety
  // memory; the written suggestion needs a repeat, and withdraws
  // after two similar-period snacks end fine.
  const snackEps = certainSnack
    .filter((ep) => !ep.illness && !ep.activity).slice(-8);
  const snackHighs = snackEps.filter((ep) => ep.outcome === "high");
  if (snackHighs.length >= 2 && snackHighs.length >= snackEps.length * 0.4
    && meanResidual(snackEps) >= 15 && sinceLast(snackEps, "high") < 2) {
    suggestions.push({
      id: "snack-pattern-high",
      textFa: "میان‌وعده چند بار قند را بالا برده است؛ قاعده میان‌وعده و اندازه‌گیری دو ساعت بعد از آن را با دکتر نهایی کنید. دوز را خودتان عوض نکنید.",
      evidenceFa: `در ${faNum(snackEps.length)} میان‌وعده بررسی‌شده، ${faNum(snackEps.filter((ep) => (ep.endGlucose ?? 0) > 180).length)} بار قند بعد از غذا بالای ۱۸۰ بوده و قند به‌طور میانگین ${faNum(meanResidual(snackEps))} واحد بیشتر از پیش‌بینی بود.`,
      confidence: evidenceConfidence(snackHighs.length, snackEps.length),
      sampleCount: snackEps.length,
      patternCount: snackEps.filter(
        (ep) => (ep.endGlucose ?? 0) > 180).length,
    });
  }
  // Per-food association patterns (least burden: names already in the
  // log; nothing extra to enter). Association, not proven cause.
  const foodMap = new Map<string, MealEpisode[]>();
  for (const ep of certainEpisodes) {
    if (ep.illness || ep.activity) continue;
    for (const name of new Set(ep.items)) {
      const list = foodMap.get(name) ?? [];
      list.push(ep);
      foodMap.set(name, list);
    }
  }
  const foodPatterns: FoodPattern[] = [...foodMap.entries()]
    .filter(([, eps]) => eps.length >= 2)
    .map(([nameFa, eps]) => ({
      nameFa,
      episodes: eps.length,
      highCount: eps.filter((ep) => ep.outcome === "high").length,
      lowCount: eps.filter((ep) => ep.outcome === "low").length,
      meanResidual: meanResidual(eps),
      confidence: evidenceConfidence(
        eps.filter((ep) => ep.outcome === "high").length, eps.length),
      lastAtIso: eps[eps.length - 1]?.atIso ?? "",
    }))
    .sort((a, b) => b.meanResidual - a.meanResidual);
  let foodSuggestions = 0;
  for (const [nameFa, epsAll] of foodMap.entries()) {
    if (foodSuggestions >= 2) break; // never nag with a long food list
    const eps = epsAll.slice(-8);
    const highs = eps.filter((ep) => ep.outcome === "high");
    if (eps.length >= 3 && highs.length >= 2
      && highs.length >= eps.length * 0.5
      && meanResidual(eps) >= 30 && sinceLast(eps, "high") < 2) {
      foodSuggestions += 1;
      suggestions.push({
        id: `food-pattern-${nameFa}`,
        textFa: `وقتی «${nameFa}» در وعده بوده، قند چند بار بیشتر از پیش‌بینی بالا رفته است؛ مقدار و واحدش را با دکتر بررسی کنید. این فقط همراهی در دفتر است، علت قطعی نیست.`,
        evidenceFa: `از ${faNum(eps.length)} وعده اخیر با «${nameFa}»، ${faNum(highs.length)} وعده بالای ۱۸۰ تمام شد و میانگین اختلاف با پیش‌بینی ${faNum(meanResidual(eps))} واحد بود.`,
        confidence: evidenceConfidence(highs.length, eps.length),
        sampleCount: eps.length, patternCount: highs.length,
      });
    }
  }
  const recentFasting = fastingReadings.slice(-7);
  const recentFastingHigh = recentFasting.filter((r) => r.glucose > 180);
  const fastingResolved = recentFasting.length >= 3
    && recentFasting.slice(-3).every((r) => r.glucose <= 180);
  if (recentFasting.length >= 3 && recentFastingHigh.length >= 3
    && !fastingResolved) {
    suggestions.push({
      id: "basal-fasting-high",
      textFa: "قند ناشتا چند روز بالاست؛ درباره انسولین پایه با دکتر صحبت کنید.",
      evidenceFa: `از ${faNum(recentFasting.length)} تست ناشتای اخیر، ${faNum(recentFastingHigh.length)} تست بالای ۱۸۰ بوده است.`,
      confidence: evidenceConfidence(
        recentFastingHigh.length, recentFasting.length),
      sampleCount: recentFasting.length,
      patternCount: recentFastingHigh.length,
    });
  }
  if (fasting.lowCount >= 2 || night.lowCount >= 1) {
    suggestions.push({
      id: "basal-night-low",
      textFa: "قند ناشتا یا شب پایین ثبت شده است؛ درباره انسولین پایه و تست شب با دکتر صحبت کنید.",
      evidenceFa: `در ۱۴ روز اخیر ناشتای پایین ${faNum(fasting.lowCount)} بار از ${faNum(fasting.count)} تست و تست شب پایین ${faNum(night.lowCount)} بار از ${faNum(night.count)} تست ثبت شده است.`,
      confidence: "medium",
      sampleCount: fasting.count + night.count,
      patternCount: fasting.lowCount + night.lowCount,
    });
  }
  const shrunkCorrection = round3(
    1 + (correctionSensitivity - 1)
      * correctionEpisodes / (correctionEpisodes + 3));
  if (correctionEpisodes >= 4
    && (shrunkCorrection < 0.8 || shrunkCorrection > 1.25)) {
    suggestions.push({
      id: "correction-sensitivity",
      textFa: shrunkCorrection < 0.8
        ? "اثر مشاهده‌شده بخش اصلاحی کمتر از فرمول فعلی است؛ با دکتر بررسی کنید."
        : "اثر مشاهده‌شده بخش اصلاحی بیشتر از فرمول فعلی است؛ با دکتر بررسی کنید.",
      evidenceFa: `بر اساس ${faNum(correctionEpisodes)} وعده با بخش اصلاحی؛ ضریب مشاهده‌شده حدود ${faNum(shrunkCorrection * 100)}٪ فرمول فعلی است.`,
      confidence: evidenceConfidence(correctionEpisodes, correctionEpisodes),
      sampleCount: correctionEpisodes, patternCount: correctionEpisodes,
    });
  }
  if (trust < 0.7 && certainSnack.length >= 1) {
    suggestions.push({
      id: "snack-iob-trust",
      textFa: "اثر باقی‌مانده انسولین قبلی در میان‌وعده کمتر از مدل ثابت بوده است؛ قاعده میان‌وعده را با دکتر نهایی کنید.",
      evidenceFa: `بر اساس ${faNum(certainSnack.length)} میان‌وعده با اندازه‌گیری بعدی، اعتماد مدل به انسولین فعال الان ${faNum(trust * 100)}٪ است.`,
      confidence: evidenceConfidence(certainSnack.length, certainSnack.length),
      sampleCount: certainSnack.length, patternCount: certainSnack.length,
    });
  }

  const lateCertainEps = episodes.filter((ep) => ep.lateCertain);
  const lateHighCount = lateCertainEps.filter((ep) => ep.lateOutcome === "high").length;
  const tipGroup = (withTip: boolean) => {
    const eps = lateCertainEps.filter(
      (ep) => (ep.tipDoneCount > 0) === withTip);
    return {
      episodes: eps.length,
      lateHigh: eps.filter((ep) => ep.lateOutcome === "high").length,
      avgLateRise: eps.length
        ? Math.round(eps.reduce(
          (a, ep) => a + ((ep.lateEndGlucose ?? ep.startGlucose) - ep.startGlucose), 0)
          / eps.length)
        : null,
    };
  };
  const tipStats = { withTip: tipGroup(true), withoutTip: tipGroup(false) };
  const lateWindow = lateCertainEps.slice(-8);
  const lateWindowHigh = lateWindow.filter((ep) => ep.lateOutcome === "high");
  let sinceLateHigh = 0;
  for (let i = lateWindow.length - 1; i >= 0; i -= 1) {
    if (lateWindow[i]?.lateOutcome === "high") break;
    sinceLateHigh += 1;
  }
  if (lateWindowHigh.length >= 2
    && lateWindowHigh.length >= lateWindow.length * 0.4
    && sinceLateHigh < 3) {
    suggestions.push({
      id: "fat-protein-late-rise",
      textFa: "بعد غذای پرچرب/پرپروتئین قند چند بار دیرتر بالا رفته است؛ اندازه‌گیری دیررس را نگه دارید و درباره برنامه غذای پرچرب با دکتر صحبت کنید. دوز را خودتان عوض نکنید.",
      evidenceFa: `از ${faNum(lateWindow.length)} وعده پرچرب اخیر با اندازه‌گیری دیررس، ${faNum(lateWindowHigh.length)} وعده در ۳ تا ۵ ساعت بعد بالا بوده است. این بالا رفتن دیررس جدا از ضریب اصلی وعده حساب می‌شود.`,
      confidence: evidenceConfidence(lateWindowHigh.length, lateWindow.length),
      sampleCount: lateWindow.length, patternCount: lateWindowHigh.length,
    });
  }
  // Tip effect needs a real comparison: at least 3 vs 3 and a clear
  // difference, otherwise it is noise presented as advice.
  if (tipStats.withTip.episodes >= 3 && tipStats.withoutTip.episodes >= 3
    && tipStats.withTip.avgLateRise !== null
    && tipStats.withoutTip.avgLateRise !== null
    && Math.abs(tipStats.withTip.avgLateRise
      - tipStats.withoutTip.avgLateRise) >= 30) {
    suggestions.push({
      id: "fat-protein-tip-effect",
      textFa: tipStats.withTip.avgLateRise < tipStats.withoutTip.avgLateRise
        ? "وقتی پیشنهادهای ساده مثل خالی‌کردن روغن انجام شده، بالا رفتن دیررس کمتر بوده است؛ همان کار ساده را ادامه دهید."
        : "انجام پیشنهادهای ساده هنوز بالا رفتن دیررس را کمتر نکرده است؛ اندازه‌گیری دیررس را نگه دارید و با دکتر صحبت کنید.",
      evidenceFa: `میانگین بالا رفتن دیررس در ${faNum(tipStats.withTip.episodes)} وعده با پیشنهاد ${faNum(tipStats.withTip.avgLateRise)} و در ${faNum(tipStats.withoutTip.episodes)} وعده بدون پیشنهاد ${faNum(tipStats.withoutTip.avgLateRise)} بوده است.`,
      confidence: "medium",
      sampleCount: tipStats.withTip.episodes + tipStats.withoutTip.episodes,
      patternCount: Math.min(
        tipStats.withTip.episodes, tipStats.withoutTip.episodes),
    });
  }

  // Morning rise: pair each night/bedtime reading with the next fasting
  // reading within 14 h. Repeated rises >=50 that END high suggest
  // discussing basal timing/dose (dawn phenomenon) with the doctor —
  // a rise ending in range is not a basal problem. Suggestion only.
  const mrPairList: { rise: number; fastingGlucose: number; atMs: number }[] = [];
  const usedFasting = new Set<number>();
  for (const n of [...nightReadings].sort((a, b) => b.atMs - a.atMs)) {
    // One fasting reading pairs with at most one night reading (the
    // latest night reading before it, e.g. 03:00 over bedtime).
    const f = fastingReadings.find(
      (x) => !usedFasting.has(x.atMs)
        && x.atMs > n.atMs && x.atMs <= n.atMs + 14 * 3600000);
    if (!f) continue;
    usedFasting.add(f.atMs);
    mrPairList.push({
      rise: f.glucose - n.glucose, fastingGlucose: f.glucose, atMs: f.atMs,
    });
  }
  mrPairList.sort((a, b) => a.atMs - b.atMs);
  const mrPairs = mrPairList.length;
  const mrRises = mrPairList.filter((x) => x.rise >= 50).length;
  const mrHighRises = mrPairList
    .filter((x) => x.rise >= 50 && x.fastingGlucose > 180).length;
  const morningRise = {
    pairs: mrPairs, rises: mrRises,
    avgRise: mrPairs
      ? Math.round(mrPairList.reduce((a, x) => a + x.rise, 0) / mrPairs)
      : null,
  };
  const morningResolved = mrPairs >= 3
    && mrPairList.slice(-3).every((x) => x.rise < 50);
  if (mrPairs >= 3 && mrRises >= 2 && mrHighRises >= 2 && !morningResolved) {
    suggestions.push({
      id: "morning-rise",
      textFa: "قند از شب تا ناشتا چند بار زیاد بالا رفته است (پدیده صبحگاهی)؛ درباره ساعت و مقدار انسولین پایه با دکتر صحبت کنید؛ خودتان تغییرش ندهید.",
      evidenceFa: `از ${faNum(mrPairs)} شب با تست شب و ناشتا، ${faNum(mrRises)} شب بالا رفتن ۵۰ یا بیشتر بوده، ${faNum(mrHighRises)} شب ناشتا بالای ۱۸۰ تمام شده و میانگین تغییر ${faNum(morningRise.avgRise ?? 0)} است.`,
      confidence: evidenceConfidence(mrHighRises, mrPairs),
      sampleCount: mrPairs, patternCount: mrHighRises,
    });
  }
  // Hypo pattern, last 14 days, counting distinct episodes: a hypo
  // entry and the low reading that triggered it are one event.
  const hypoTimes = entries
    .filter((e) => e.kind === "hypo"
      && new Date(e.occurredAt).getTime() >= beforeMs - 14 * DAY_MS)
    .map((e) => new Date(e.occurredAt).getTime())
    .sort((a, b) => a - b);
  const hypoEpisodes = hypoTimes.filter(
    (t, i) => i === 0 || t - (hypoTimes[i - 1] ?? 0) > 3600000);
  const hypoCount14d = hypoEpisodes.length
    + recentReadings.filter((r) => r.glucose < opts.hypoThreshold
      && r.label !== "افت قند"
      && !hypoEpisodes.some((t) => Math.abs(r.atMs - t) <= 3600000)).length;
  if (hypoCount14d >= 2) {
    suggestions.push({
      id: "hypo-pattern",
      textFa: "افت قند در دو هفته اخیر تکرار شده است؛ برنامه درمان افت و گلوکاگون را با دکتر قطعی کنید و علت‌ها را در گزارش ببینید.",
      evidenceFa: `${faNum(hypoCount14d)} مورد افت قند یا عدد زیر ${faNum(opts.hypoThreshold)} در ۱۴ روز اخیر ثبت شده است.`,
      confidence: evidenceConfidence(hypoCount14d, hypoCount14d),
      sampleCount: hypoCount14d, patternCount: hypoCount14d,
    });
  }
  // Basal timing regularity (Tehran clock), last 14 days.
  const basalMinutes = entries
    .filter((e) => e.kind === "basal" && e.status === "done"
      && new Date(e.occurredAt).getTime() >= beforeMs - 14 * DAY_MS)
    .map((e) => {
      const parts = new Intl.DateTimeFormat("en-GB", {
        timeZone: "Asia/Tehran", hour: "2-digit", minute: "2-digit",
        hour12: false,
      }).formatToParts(new Date(e.occurredAt));
      const h = Number(parts.find((x) => x.type === "hour")?.value ?? 0);
      const m = Number(parts.find((x) => x.type === "minute")?.value ?? 0);
      return (h % 24) * 60 + m;
    });
  const circularDev = (a: number, b: number) => {
    const d = Math.abs(a - b) % 1440;
    return Math.min(d, 1440 - d);
  };
  const sortedBasal = [...basalMinutes].sort((a, b) => a - b);
  const medianBasal = sortedBasal.length
    ? (sortedBasal[Math.floor(sortedBasal.length / 2)] ?? 0) : 0;
  const basalTiming = {
    count: basalMinutes.length,
    // Largest circular deviation from the usual (median) clock time;
    // 23:50 vs 00:10 is 20 minutes apart, not 1420.
    spreadMinutes: basalMinutes.length >= 2
      ? Math.max(...basalMinutes.map((m) => circularDev(m, medianBasal)))
      : null,
  };
  if (basalTiming.count >= 4 && basalTiming.spreadMinutes !== null
    && basalTiming.spreadMinutes > 60) {
    suggestions.push({
      id: "basal-timing-spread",
      textFa: "ساعت انسولین پایه در روزهای اخیر خیلی جابه‌جا شده است؛ ساعت ثابت را با دکتر نهایی کنید تا ناشتا قابل قضاوت باشد.",
      evidenceFa: `از ${faNum(basalTiming.count)} تزریق پایه در ۱۴ روز، یک تزریق ${faNum(basalTiming.spreadMinutes)} دقیقه با ساعت معمول فاصله داشته است.`,
      confidence: "medium",
      sampleCount: basalTiming.count, patternCount: 1,
    });
  }
  const dataState: LearningState["dataState"] =
    certainEpisodes.length >= 8 ? "enough"
      : certainEpisodes.length >= 3 ? "building" : "insufficient";
  const shrunkCarb = (meal: LearningMeal): number => round3(
    1 + (carbResponse[meal] - 1) * biasCount[meal] / (biasCount[meal] + 3));
  const shrunkLateBias = round3(
    fatProteinBias * lateBiasCount / (lateBiasCount + 2));

  return {
    enabled: opts.settings.enabled,
    iobTrust: opts.settings.enabled ? trust : 1,
    episodes,
    certainEpisodes: certainEpisodes.length,
    certainSnackEpisodes: certainSnack.length,
    meanAbsError, confidence,
    mealBias: opts.settings.enabled ? shrunkBias()
      : { breakfast: 0, lunch: 0, dinner: 0, snack: 0 },
    carbResponse: {
      breakfast: shrunkCarb("breakfast"), lunch: shrunkCarb("lunch"),
      dinner: shrunkCarb("dinner"), snack: shrunkCarb("snack"),
    },
    fatProteinBias: shrunkLateBias, lateFatProteinBias: shrunkLateBias,
    lateEpisodes: lateCertainEps.length, lateHighCount, tipStats,
    activityBias, illnessBias,
    correctionSensitivity: shrunkCorrection, correctionEpisodes,
    fasting, bedtime, night,
    similarHigh: opts.settings.enabled ? similarHigh : null,
    suggestions: opts.settings.enabled ? suggestions : [], foodPatterns,
    dataState, morningRise, hypoCount14d, basalTiming,
  };
}

/** Bounded bias term (insulin units) for the snack suggestion, learned
    from past snack residuals. Only after at least two certain snack
    episodes, so one odd day cannot move the dose by itself; the IOB
    trust term handles the first strong signal. */
export function snackBiasUnits(
  state: Pick<LearningState, "certainSnackEpisodes" | "mealBias">,
  correctionDivisor: number, snackCoefficient: number,
): number {
  if (state.certainSnackEpisodes < 2) return 0;
  const perUnit = correctionDivisor / (snackCoefficient || 1.2);
  return Math.min(1, Math.max(-0.5, state.mealBias.snack / perUnit));
}
