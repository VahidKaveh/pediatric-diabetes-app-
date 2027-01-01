/* Snack decision: one clear line for the mother — «نزن، لازم نیست»,
 * «این‌قدر بزن» or «اول قند را دوباره بگیر / از … بپرس» — with a
 * one-sentence reason. Numbers live in the details fold.
 *
 * Why: the plain formula (food units x coefficient) told the family to
 * inject for a small snack at glucose in range about 2 hours after a lunch
 * dose, when the household decision was no separate insulin. The formula
 * ignored the previous injection, elapsed time and current glucose.
 *
 * Evidence base (named in manager settings/README, not in the mother's path):
 * ADA Standards of Care 2026 (children: carbohydrate is the main meal-dose
 * driver; fat/protein and activity change needs), ISPAD/ISPAE education
 * (food + correction dose considering upcoming activity and active
 * insulin; ~3 hours between boluses), rapid insulin acting 3–5 hours
 * with peak 1–2 hours and bolus calculators subtracting insulin on
 * board (IOB) to avoid stacking (duration is individual in children;
 * ~4 hours is a common setting), NHS children's snack guidance (keep
 * snacks ~10–15 g carbohydrate; above 15 g needs rapid-insulin cover;
 * check glucose before snack and before the next meal when it is ~2
 * hours away). These are general thresholds, not this child's
 * prescription: every number is manager-adjustable and labeled
 * «نیازمند تأیید پزشک» in manager settings until the doctor confirms.
 *
 * Model: IOB fades quadratically over `insulinDurationHours`.
 * IOB = lastUnits x max(0, 1 - elapsed / duration)^2, so two hours
 * after a dose with a 4-hour duration about a quarter remains.
 * Default mode "subtract": coverage = raw snack dose - IOB, rounded like
 * the normal formula; zero remainder means no separate insulin.
 * Mode "cover": zero only when IOB covers the whole raw dose.
 * A snack up to `maxFoodUnits` (default 1 unit = 15 g) with glucose in
 * range can also be recorded without separate insulin when the next
 * meal is within ~2 hours. Unknown history, illness, unknown carbs or
 * a too-recent dose never silently become zero: outcome "ask".
 * Low glucose is "recheck", high glucose keeps the full normal
 * calculation (correction included), hypo goes to hypo mode first.
 */

export interface SnackRuleSettings {
  enabled: boolean;
  doctorConfirmed: boolean;
  /** Food units (1 = 15 g carbs) that may need no separate insulin. */
  maxFoodUnits: number;
  glucoseMin: number;
  glucoseMax: number;
  minMinutesSinceRapid: number;
  insulinDurationHours: number;
  mode: "cover" | "subtract";
}

export const DEFAULT_SNACK_RULE: SnackRuleSettings = {
  enabled: true,
  doctorConfirmed: false,
  maxFoodUnits: 1,
  glucoseMin: 90,
  glucoseMax: 180,
  minMinutesSinceRapid: 60,
  insulinDurationHours: 4,
  mode: "subtract",
};

export interface SnackAdviceInput {
  glucose: number;
  foodUnits: number;
  rawDose: number;
  normalFinalUnits: number;
  roundingStep: number;
  direction: "up" | "down";
  hasUnknownCarbs: boolean;
  hypoThreshold: number;
  lastRapid: { units: number; atIso: string } | null;
  /** All recent rapid doses; active insulin sums every one (no stacking blind spot). */
  recentRapids?: { units: number; atIso: string }[];
  entryIso: string;
  rule: SnackRuleSettings;
  /** Next main meal within about 2 hours (Tehran clock estimate). */
  nextMealWithin2h?: boolean;
  /** Who the «ask» outcome names; manager setting, never hard-coded. */
  askContactName?: string;
  /** Optional simple toggles from the mother. */
  activity?: boolean;
  illness?: boolean;
  /** Recent glucose direction, when a previous reading exists. */
  trend?: "falling" | "rising" | "steady" | null;
  /** Personal learning (learning.ts): how much of the estimated active
      insulin this child's log says is really still working (0.65–1.15),
      a similar past snack that ended high, and a bounded bias term in
      insulin units learned from past snack residuals. Absent = fixed
      model, exactly as before learning existed. */
  learning?: {
    iobTrust: number;
    biasUnits: number;
    similarHigh: { startGlucose: number; endGlucose: number; carbsG: number } | null;
    /** false/absent: learning only suggests (learningSuggestion) and
        never changes suggestedUnits. Manager must explicitly enable
        applying it to the dose in settings (doctor confirmation). */
    applyToDose?: boolean;
    /** Learning may only move the dose when a doctor confirmed that
        plan; a manager tick alone keeps it suggestion-only. */
    doctorConfirmed?: boolean;
  } | null;
  /** The clock-next main meal is still unlogged today. The next-meal
      exemption is clock-only without this and must not fire. */
  nextMealUnlogged?: boolean;
  /** A rapid dose was recorded but not yet confirmed injected: its
      insulin is unknown, never silently zero. */
  pendingInsulin?: boolean;
}

export type SnackOutcome = "no_separate" | "normal" | "recheck" | "ask";

export interface SnackAdvice {
  outcome: SnackOutcome;
  /** Actionable units. Always 0 for ask/recheck: no inject button may
      be built from this in those outcomes. */
  suggestedUnits: number;
  /** Plain-formula units, for the details fold / manager override only. */
  formulaUnits: number;
  /** When learning is suggestion-only and would change the decision,
      what it would suggest, with its reason. Never applied silently. */
  learningSuggestion: { units: number; outcome: SnackOutcome; reasonFa: string } | null;
  reasonFa: string;
  activeInsulin: number | null;
  minutesSinceRapid: number | null;
  lastRapidUnits: number | null;
  lastRapidAt: string | null;
  /** Learned trust applied to active insulin (1 = fixed model). */
  iobTrust: number;
}

/** Nearest-step rounding, same rule as the app/server doctor
 * rounding (roundDoctor): fraction below half a step rounds
 * DOWN, above half rounds UP; exactly half is the family rule
 * (glucose above 180 up, otherwise down). The old ceil/floor
 * roundLike disagreed with the live rounding. */
function roundDoctor(raw: number, step: number, glucose: number): number {
  if (!Number.isFinite(raw) || raw <= 0) return 0;
  if (!Number.isFinite(step) || step <= 0) return raw;
  const scaled = raw / step;
  const whole = Math.floor(scaled + 1e-9);
  const fraction = scaled - whole;
  const up = fraction > 0.5 + 1e-9 ? true
    : fraction < 0.5 - 1e-9 ? false
    : glucose > 180;
  return Math.max(0, (up ? whole + 1 : whole) * step);
}

/** Next-meal estimate on the Tehran clock: breakfast ~07:30, lunch
 *  ~13:00, dinner ~19:30. Bedtime is NOT a meal: no insulin is given
 *  at bedtime to cover a snack, so an evening snack after dinner must
 *  never be exempted by the bedtime check being near (2026-12-26:
 *  glucose 116 at 21:04, 2 Oreos = 1 food unit, no active insulin,
 *  app wrongly said no insulin because bedtime 22:00 was listed as a
 *  meal). The bedtimeTime parameter is kept for call-site compatibility
 *  and deliberately ignored. */
export function nextMealWithin2h(entryIso: string, _bedtimeTime = "22:00"): boolean {
  try {
    const parts = new Intl.DateTimeFormat("en-GB", {
      timeZone: "Asia/Tehran", hour: "2-digit", minute: "2-digit", hour12: false,
    }).formatToParts(new Date(entryIso));
    const get = (t: string) => Number(parts.find((x) => x.type === t)?.value ?? 0);
    const nowMin = get("hour") * 60 + get("minute");
    const meals = [7 * 60 + 30, 13 * 60, 19 * 60 + 30];
    return meals.some((m) => m - nowMin > 0 && m - nowMin <= 120);
  } catch { return false; }
}

export function snackAdvice(input: SnackAdviceInput): SnackAdvice {
  const learningMayApply = input.learning?.applyToDose === true
    && input.learning?.doctorConfirmed === true;
  if (input.learning && !learningMayApply) {
    const applied = snackAdvice({
      ...input,
      learning: { ...input.learning, applyToDose: true, doctorConfirmed: true },
    });
    const plain = snackAdvice({ ...input, learning: null });
    const differs = applied.suggestedUnits !== plain.suggestedUnits
      || applied.outcome !== plain.outcome
      || (input.learning.similarHigh !== null
        && plain.outcome === "no_separate");
    if (differs) {
      plain.learningSuggestion = {
        units: applied.outcome === "ask" || applied.outcome === "recheck"
          ? applied.formulaUnits : applied.suggestedUnits,
        outcome: applied.outcome, reasonFa: applied.reasonFa,
      };
    }
    return plain;
  }
  const { rule } = input;
  const askName = (input.askContactName ?? "").trim() || "والد دیگر";
  const iobTrust = input.learning
    ? Math.min(1.15, Math.max(0.65, input.learning.iobTrust)) : 1;
  const biasUnits = input.learning
    ? Math.min(1, Math.max(-0.5, input.learning.biasUnits)) : 0;
  const similarHigh = input.learning?.similarHigh ?? null;
  const similarFa = similarHigh
    ? `دفعه قبل همین میان‌وعده قند را از ${similarHigh.startGlucose} به ${similarHigh.endGlucose} رساند؛ `
    : "";
  const base = {
    formulaUnits: input.normalFinalUnits,
    learningSuggestion: null as SnackAdvice["learningSuggestion"],
    activeInsulin: null as number | null,
    minutesSinceRapid: null as number | null,
    lastRapidUnits: input.lastRapid?.units ?? null,
    lastRapidAt: input.lastRapid?.atIso ?? null,
    iobTrust,
  };
  /* A most-recent entry with missing/0 units must not hide older valid
     doses (client/server divergence, audit B14): pick the newest
     valid rapid from recentRapids when lastRapid itself is invalid. */
  const validRapids = (input.recentRapids ?? [])
    .filter((d) => d.units > 0 && Number.isFinite(new Date(d.atIso).getTime()))
    .sort((a, b) => b.atIso.localeCompare(a.atIso));
  const effectiveLastRapid = input.lastRapid && input.lastRapid.units > 0
    ? input.lastRapid : validRapids[0] ?? null;
  base.lastRapidUnits = effectiveLastRapid?.units ?? null;
  base.lastRapidAt = effectiveLastRapid?.atIso ?? null;
  /* Doctor-plausible caps even if stored settings are absurd (B2). */
  const maxFoodUnits = Math.min(Math.max(rule.maxFoodUnits, 0), 2);
  const glucoseMax = Math.min(rule.glucoseMax, 250);
  /* Dose-reducing branches (IOB subtraction, next-meal exemption,
     activity) override the doctor formula, so they need explicit
     doctor confirmation; enabled-by-default is not enough (B1). */
  const doseReducingAllowed = rule.enabled && rule.doctorConfirmed;

  /* A similar snack that already ended high must never be met with a
     confident «نزن» again: suggest about half the plain formula (at
     least one rounding step, never above the plain formula). */
  const guardNoSeparate = (reasonFa: string, extra: Partial<SnackAdvice> = {}): SnackAdvice => {
    if (similarHigh && input.foodUnits >= 0.75 && input.normalFinalUnits > 0) {
      const suggested = Math.min(input.normalFinalUnits, Math.max(
        input.roundingStep,
        Math.ceil((input.normalFinalUnits / 2) / input.roundingStep - 1e-9)
          * input.roundingStep,
      ));
      return make("normal", suggested,
        `${similarFa}این بار انسولین جدا لازم است.`, extra);
    }
    return make("no_separate", 0, reasonFa, extra);
  };
  const make = (outcome: SnackOutcome, suggestedUnits: number, reasonFa: string,
    extra: Partial<SnackAdvice> = {}): SnackAdvice => ({
    ...base, outcome, suggestedUnits, reasonFa, ...extra,
  });
  const normal = (reasonFa: string, extra: Partial<SnackAdvice> = {}) =>
    make("normal", input.normalFinalUnits, reasonFa, extra);

  if (input.pendingInsulin) {
    return make("ask", 0,
      `یک انسولین ثبت شده ولی هنوز معلوم نیست زده شده یا نه؛ اول همان را روشن کن یا از ${askName} بپرس، بعد میان‌وعده را حساب کن.`);
  }
  if (input.glucose < input.hypoThreshold) {
    return make("recheck", 0,
      "قند زیر حد افت است؛ اول حالت افت قند، بعد میان‌وعده.");
  }
  /* Unknown carbohydrate is never zero — not even when it is the only
     food (known portion 0). Illness likewise asks before any zero
     return (audit B5). */
  if (input.hasUnknownCarbs) {
    return make("ask", 0,
      `کربوهیدرات یکی از خوراکی‌ها نامشخص است؛ از ${askName} بپرس. حساب معمولی فقط برای غذاهای مشخص است.`);
  }
  if (input.illness) {
    return make("ask", 0,
      `کودک بیمار است؛ برای انسولین میان‌وعده از ${askName} یا تیم درمان بپرس.`);
  }
  if (input.foodUnits <= 0) {
    if (input.normalFinalUnits > 0)
      return normal("خوراکی واحد غذا ندارد، ولی قند تازه بالاست؛ بخش اصلاحی دستور پزشک حساب شد.");
    const lowNote = input.glucose < rule.glucoseMin
      || (input.trend === "falling" && input.glucose < rule.glucoseMin + 30)
      ? " قند پایین است یا دارد پایین می‌آید؛ قند را دوباره بگیر و نشانه افت را زیر نظر داشته باش."
      : "";
    return make("no_separate", 0,
      "این خوراکی واحد غذا ندارد و قند اصلاحی نمی‌خواهد؛ انسولین جدا لازم نیست." + lowNote);
  }
  if (input.glucose < rule.glucoseMin
    || (input.trend === "falling" && input.glucose < rule.glucoseMin + 30)) {
    return make("recheck", 0,
      "قند پایین است یا دارد پایین می‌آید؛ اول قند را دوباره بگیر، بعد تصمیم بگیر.");
  }
  if (!doseReducingAllowed) {
    const uncovered = input.normalFinalUnits === 0 && input.rawDose > 0
      ? ` حساب خام کمتر از یک واحد شد و با قلم واحدی صفر می‌شود؛ حدود ${Math.round(input.foodUnits * 15)} گرم کربوهیدرات این میان‌وعده پوشش انسولین جدا نمی‌گیرد. اگر این خوراکی تکرار می‌شود از تیم درمان بپرس.`
      : "";
    return normal((rule.enabled
      ? "حساب دستور پزشک است؛ کم‌کردن میان‌وعده به‌خاطر انسولین قبلی، وعده بعدی یا بازی هنوز تأیید پزشک ندارد و از حساب کم نشد."
      : "حساب دستور پزشک است؛ قاعده کم‌کردن میان‌وعده خاموش است.") + uncovered);
  }
  const glucoseHigh = input.glucose > glucoseMax;
  if (!effectiveLastRapid || !(effectiveLastRapid.units > 0)) {
    if (glucoseHigh) return normal("قند بالاست؛ حساب معمولی با بخش اصلاحی لازم است.");
    // A small snack right before the next meal can still be recorded
    // without separate insulin; anything else needs the missing history.
    if (!glucoseHigh && input.glucose <= Math.min(glucoseMax, 150) /* conservative cap: exemption never above correction threshold */
      && input.foodUnits <= maxFoodUnits && input.nextMealWithin2h
      && input.nextMealUnlogged === true) {
      return guardNoSeparate(
        "میان‌وعده کوچک است، قند در بازه است و وعده بعدی نزدیک و هنوز ثبت نشده است؛ انسولین جدا لازم نیست. قند قبل وعده بعد را بگیر.");
    }
    return make("ask", 0,
      `آخرین انسولین در دفتر نیست؛ اول همان سؤال پایین را جواب بده یا از ${askName} بپرس.`);
  }
  const minutes = (new Date(input.entryIso).getTime()
    - new Date(effectiveLastRapid.atIso).getTime()) / 60000;
  if (!Number.isFinite(minutes) || minutes < 0) {
    return make("ask", 0,
      `ساعت این ثبت با تزریق قبلی نمی‌خواند؛ از ${askName} بپرس.`);
  }
  const durationMinutes = rule.insulinDurationHours * 60;
  // Learned trust scales the fixed quadratic estimate: if this child's log
  // shows the previous dose fades faster, less of it is counted here.
  const doses = validRapids.length ? validRapids : [effectiveLastRapid];
  const active = doses.reduce((sum, d) => {
    const m = (new Date(input.entryIso).getTime() - new Date(d.atIso).getTime()) / 60000;
    const tau = m / durationMinutes;
    return sum + (m >= 0 && tau < 1 ? d.units * (1 - tau) * (1 - tau) : 0);
  }, 0) * iobTrust;
  const withActive = { activeInsulin: active, minutesSinceRapid: minutes };
  if (minutes < rule.minMinutesSinceRapid) {
    return make("ask", 0,
      `از تزریق قبلی تازه گذشته است؛ برای انسولین جدا از ${askName} بپرس.`, withActive);
  }
  if (minutes >= durationMinutes || active <= 0) {
    if (!glucoseHigh && input.glucose <= Math.min(glucoseMax, 150) /* conservative cap: exemption never above correction threshold */
      && input.foodUnits <= maxFoodUnits && input.nextMealWithin2h
      && input.nextMealUnlogged === true) {
      return guardNoSeparate(
        "میان‌وعده کوچک است، قند در بازه است و وعده بعدی نزدیک و هنوز ثبت نشده است؛ انسولین جدا لازم نیست. قند قبل وعده بعد را بگیر.",
        withActive);
    }
    return normal("اثر انسولین قبلی تمام شده است؛ حساب معمولی لازم است.", withActive);
  }

  // Continuity at glucoseMax without weakening high-glucose correction:
  // IOB subtraction tapers from full at glucoseMax to none at +70.
  const iobFactor = glucoseHigh
    ? Math.max(0, 1 - (input.glucose - glucoseMax) / 70) : 1;
  const activeForDose = active * iobFactor;
  let suggested: number;
  if (rule.mode === "subtract") {
    // Learning may reduce the fixed-model trust, never push the snack
    // suggestion above the doctor's plain formula.
    suggested = Math.min(input.normalFinalUnits, roundDoctor(
      input.rawDose - activeForDose + biasUnits, input.roundingStep, input.glucose));
  } else {
    suggested = activeForDose >= input.rawDose + biasUnits ? 0 : input.normalFinalUnits;
  }
  if (suggested <= 0) {
    return guardNoSeparate(
      `قند در بازه است و از انسولین قبلی هنوز حدود ${activeForDose.toFixed(1).replace(/[0-9]/g, (d) => "۰۱۲۳۴۵۶۷۸۹"[Number(d)] ?? d).replace(".", "٫")} واحد اثر مانده؛ انسولین جدا لازم نیست.`,
      withActive);
  }
  if (input.activity && suggested <= 1 && input.foodUnits <= Math.max(maxFoodUnits, 2)
    && input.rawDose <= 2 && input.glucose <= Math.min(glucoseMax, 150)
    && !similarHigh) {
    return make("no_separate", 0,
      "بازی و فعالیت قند را پایین می‌آورد و حساب میان‌وعده کوچک است؛ انسولین جدا لازم نیست. قند قبل وعده بعد را بگیر.",
      withActive);
  }
  if (similarHigh) {
    return make("normal", suggested,
      `${similarFa}این بار انسولین جدا لازم است.`, withActive);
  }
  if (rule.mode === "subtract" && suggested < input.normalFinalUnits) {
    return make("normal", suggested,
      iobFactor === 0 ? "قند بالاست؛ اصلاحی طبق دستور پزشک حساب شد و از انسولین فعال کم نشد."
        : iobTrust < 0.9
        ? "از نتیجه‌های قبلی معلوم شده اثر انسولین قبلی کمتر از مدل ثابت است؛ با همان تجربه حساب شد."
        : "از انسولین قبلی هنوز اثر مانده و از حساب میان‌وعده کم شد؛ بقیه‌اش این عدد است.",
      withActive);
  }
  return normal(glucoseHigh ? "قند بالاست؛ اصلاحی با کم‌کردن انسولین فعال حساب شد تا روی هم نیفتد." : "انسولین فعال باقی‌مانده برای این میان‌وعده کافی نیست؛ حساب معمولی لازم است.",
    withActive);
}
