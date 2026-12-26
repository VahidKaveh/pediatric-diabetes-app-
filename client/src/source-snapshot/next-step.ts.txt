/* Home «قدم بعدی» (next step) decision.
 *
 * One clear next stage only, derived from what is already logged —
 * never from the clock alone. The defect this fixes (2026-12-26
 * 19:19): dinner was logged at 19:00, yet home still said «برای شام
 * اول قند را بگیر… شروع غذا و انسولین» next to the 21:00 alarm,
 * because the old card guessed the meal from the clock whenever
 * nothing was due. Rules:
 * - A meal/snack registered today is done: its start card never
 *   shows again that day; the next stage is its two-hour check,
 *   bedtime, basal, night check or the next meal — whichever the
 *   alarm schedule puts first.
 * - A meal start card shows only inside that meal's window, only
 *   while it is not logged, and only when nothing else is due now.
 * - Due-now items (basal overdue, two-hour check, bedtime, night)
 *   are all shown; a future stage is never stacked under them.
 * - Hypo / pending-insulin confirmation are rendered by their own
 *   urgent cards; the caller hides this card then (one action).
 * All times are Tehran wall time. */

import { tehranParts } from "./tehran-time";

export type NextMealKey = "breakfast" | "lunch" | "dinner" | "snack";

export interface NextStepEntryLite {
  kind: string; status: string; occurredAt: string;
  meal?: string; label?: string;
  foodUnits?: number | null; glucose?: number | null;
}

export interface NextStepInput {
  now: Date;
  entries: NextStepEntryLite[];
  basalTime: string;
  bedtimeTime: string;
  twoHourMinutes: number;
  nightCheckEnabled: boolean;
  /** Doctor night-check time «HH:MM» Tehran; drives the due window. */
  nightCheckTime?: string;
  reminders: {
    basal: boolean; twoHour: boolean; bedtime: boolean;
    night: boolean; beforeMeal: boolean;
  };
  /** Earliest future alarm (daily slots + log-derived checks, merged),
      already excluding a basal that is done today. */
  nextAlarm: { id?: string; titleFa: string; at: Date } | null;
}

export type DueKind = "basal" | "night" | "twoHour" | "bedtime";

export interface NextStepDecision {
  /** Items due right now, in display order. */
  due: DueKind[];
  /** Meal whose start card may show (only when nothing is due). */
  mealStart: NextMealKey | null;
  /** The single future stage with its time (only when nothing is due
      and no meal start shows). Null = everything done / no schedule. */
  future: { titleFa: string; at: Date; tomorrow: boolean } | null;
}

/** Tehran minutes-of-day windows in which a meal start card may show.
    Outside the window the next stage is the upcoming alarm (fasting
    test, basal, pre-meal test…), not an early meal guess. */
const MEAL_WINDOWS: [NextMealKey, number, number][] = [
  ["breakfast", 6 * 60 + 30, 10 * 60 + 30],
  ["lunch", 12 * 60, 15 * 60],
  ["snack", 16 * 60, 18 * 60 + 30],
  ["dinner", 18 * 60 + 30, 23 * 60],
];

const toMin = (t: string) => {
  const [h = 0, m = 0] = t.split(":").map(Number);
  return h * 60 + m;
};

function dayKeyOf(d: Date): string {
  const p = tehranParts(d);
  return `${p.year}-${p.month}-${p.day}`;
}

export function decideNextStep(input: NextStepInput): NextStepDecision {
  const { now, entries } = input;
  const parts = tehranParts(now);
  const nowMin = parts.hour * 60 + parts.minute;
  const today = dayKeyOf(now);
  const at = (e: NextStepEntryLite) => new Date(e.occurredAt).getTime();
  const minutesOf = (e: NextStepEntryLite) => {
    const p = tehranParts(new Date(e.occurredAt));
    return p.hour * 60 + p.minute;
  };

  const basalToday = entries.some((e) => e.kind === "basal"
    && dayKeyOf(new Date(e.occurredAt)) === today
    && minutesOf(e) >= toMin(input.basalTime) - 240);
  const basalDue = input.reminders.basal && !basalToday
    && nowMin >= toMin(input.basalTime);

  /* Two-hour check: any recorded meal/snack that carried carbohydrate
     (injected, no-insulin or not-injected — a no-insulin dinner with
     half a glass of doogh still gets its check), unless a reading
     near/after the due time already covers it. */
  const readings = entries
    .filter((e) => (e.kind === "glucose" || e.kind === "meal")
      && typeof e.glucose === "number")
    .map((e) => ({ ms: at(e), key: e.occurredAt + e.kind }));
  const twoHourDue = input.reminders.twoHour && entries.some((e) => {
    if (e.kind !== "meal") return false;
    if (e.status !== "injected" && e.status !== "no_insulin"
      && e.status !== "not_injected") return false;
    if (e.status !== "injected"
      && !(typeof e.foodUnits === "number" && e.foodUnits > 0)) return false;
    const dueMs = at(e) + input.twoHourMinutes * 60000;
    if (now.getTime() < dueMs - 20 * 60000) return false;
    if (now.getTime() > dueMs + 240 * 60000) return false;
    return !readings.some((r) => r.key !== e.occurredAt + e.kind
      && r.ms >= dueMs - 30 * 60000);
  });

  const bedtimeMin = toMin(input.bedtimeTime);
  const bedtimeDone = entries.some((e) => e.kind === "glucose"
    && dayKeyOf(new Date(e.occurredAt)) === today
    && (e.label === "قبل خواب" || minutesOf(e) >= bedtimeMin - 30));
  const bedtimeDue = input.reminders.bedtime && nowMin >= bedtimeMin
    && !bedtimeDone;

  const nightMin = toMin(input.nightCheckTime ?? "03:00");
  const nightDone = entries.some((e) => e.kind === "glucose"
    && dayKeyOf(new Date(e.occurredAt)) === today
    && (e.label === "۳ بامداد" || e.label === "چک شب"
      || Math.abs(minutesOf(e) - nightMin) <= 90));
  const nightDue = input.nightCheckEnabled && input.reminders.night
    && nowMin >= nightMin && nowMin < nightMin + 180 && !nightDone;

  const due: DueKind[] = [];
  if (basalDue) due.push("basal");
  if (nightDue) due.push("night");
  if (twoHourDue) due.push("twoHour");
  if (bedtimeDue) due.push("bedtime");
  if (due.length > 0) return { due, mealStart: null, future: null };

  /* Nothing due now. A meal start card only for a meal that is in
     its window and not yet registered today (pending counts as
     registered — its confirmation card is the action). A snack
     already eaten does not block the separate snack button below
     the card; it only stops the reminder card repeating itself. */
  let mealStart: NextMealKey | null = null;
  if (input.reminders.beforeMeal) {
    for (const [meal, from, until] of MEAL_WINDOWS) {
      if (nowMin < from || nowMin >= until) continue;
      const logged = entries.some((e) => e.kind === "meal"
        && e.meal === meal
        && dayKeyOf(new Date(e.occurredAt)) === today);
      if (!logged) mealStart = meal;
      break;
    }
  }
  if (mealStart) return { due, mealStart, future: null };

  if (input.nextAlarm && input.nextAlarm.at.getTime() > now.getTime()) {
    return {
      due, mealStart: null,
      future: {
        titleFa: input.nextAlarm.titleFa,
        at: input.nextAlarm.at,
        tomorrow: dayKeyOf(input.nextAlarm.at) !== today,
      },
    };
  }
  return { due, mealStart: null, future: null };
}

/** Bottom-nav «غذا» default: the clock meal only while it is not yet
    registered today; after dinner is logged, food entry defaults to
    snack instead of re-offering dinner (duplicate-entry guard). */
export function smartMealDefault(
  now: Date, entries: NextStepEntryLite[], clockMeal: NextMealKey,
): NextMealKey {
  if (clockMeal === "snack") return "snack";
  const today = dayKeyOf(now);
  const logged = entries.some((e) => e.kind === "meal"
    && e.meal === clockMeal
    && dayKeyOf(new Date(e.occurredAt)) === today);
  return logged ? "snack" : clockMeal;
}

/** Glucose-entry label default: a reading 90-210 minutes after a
    recorded meal is its two-hour check, whatever the clock says
    (21:00 after a 19:00 dinner is not «قبل شام»). */
export function smartGlucoseLabel(
  now: Date, entries: NextStepEntryLite[], clockLabel: string,
): string {
  const meal = entries
    .filter((e) => e.kind === "meal" && e.status !== "pending")
    .sort((a, b) => new Date(b.occurredAt).getTime()
      - new Date(a.occurredAt).getTime())[0];
  if (!meal) return clockLabel;
  const mins = (now.getTime() - new Date(meal.occurredAt).getTime()) / 60000;
  if (mins >= 90 && mins <= 210) return "دو ساعت بعد غذا";
  return clockLabel;
}
