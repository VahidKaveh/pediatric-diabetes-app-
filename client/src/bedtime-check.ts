/* «به‌زودی می‌خوابد» (going to sleep soon) bedtime decision.
 *
 * Standard basis: ISPAD/ADA pediatric type-1 monitoring includes a
 * bedtime glucose check; checks closer than ~25-30 minutes are one
 * fingerstick, not two (same merging rule as alarms.ts). A reading
 * is therefore still fresh for bedtime when ALL hold:
 * - it is at most 60 minutes old (documented family window: the
 *   two-hour-after-dinner reading normally serves as the bedtime
 *   reading when bedtime follows within the hour);
 * - no carbohydrate meal/snack was eaten after it (a pre-dinner
 *   reading never covers bedtime, however recent);
 * - it is not older than a pending two-hour check it predates by
 *   more than 30 minutes — if that check falls due within 30
 *   minutes, one test now serves both purposes (merged).
 * Hypo symptoms always override: test again regardless of freshness
 * (the UI keeps that button beside every result). No duplicate entry
 * is created for a fresh reading; it is shown with its real time. */

export const BEDTIME_FRESH_MINUTES = 60;

export interface BedtimeEntryLite {
  kind: string; status: string; occurredAt: string;
  meal?: string; foodUnits?: number | null; glucose?: number | null;
}

export type BedtimeDecision =
  | { kind: "fresh"; value: number; measuredAtIso: string; ageMinutes: number }
  | { kind: "test"; reason: "none" | "stale" | "meal_after" | "merged_two_hour" | "low" | "high";
      lastValue: number | null; lastMeasuredAtIso: string | null;
      ageMinutes: number | null };

export function decideBedtimeCheck(input: {
  now: Date;
  entries: BedtimeEntryLite[];
  lastReading: { value: number; measuredAtIso: string } | null;
  twoHourMinutes: number;
  hypoThreshold?: number;
  ketoneThreshold?: number;
}): BedtimeDecision {
  const { now, entries, lastReading } = input;
  if (!lastReading) {
    return { kind: "test", reason: "none", lastValue: null,
      lastMeasuredAtIso: null, ageMinutes: null };
  }
  const readMs = new Date(lastReading.measuredAtIso).getTime();
  const exactAgeMinutes = (now.getTime() - readMs) / 60000;
  const ageMinutes = Math.round(exactAgeMinutes);
  const base = { lastValue: lastReading.value,
    lastMeasuredAtIso: lastReading.measuredAtIso, ageMinutes };

  /* Any food eaten after the reading invalidates it for bedtime,
     including zero-unit/high-fat food; the meal whose own pre-meal
     reading this is (same instant) does not (audit B13). */
  const carbMealAfter = entries.some((e) => {
    if (e.kind !== "meal") return false;
    const t = new Date(e.occurredAt).getTime();
    return t > readMs
      || (t >= readMs && typeof e.foodUnits === "number" && e.foodUnits > 0);
  });
  if (carbMealAfter) return { kind: "test", reason: "meal_after", ...base };

  /* Pending two-hour check this reading predates: if it falls due
     within 30 minutes, testing now merges both checks into one. */
  const mergedDue = entries.some((e) => {
    if (e.kind !== "meal") return false;
    if (e.status !== "injected" && e.status !== "no_insulin"
      && e.status !== "not_injected") return false;
    if (e.status !== "injected"
      && !(typeof e.foodUnits === "number" && e.foodUnits > 0)) return false;
    const dueMs = new Date(e.occurredAt).getTime()
      + input.twoHourMinutes * 60000;
    return readMs < dueMs - 30 * 60000
      && dueMs - now.getTime() <= 30 * 60000
      && dueMs - now.getTime() > -240 * 60000;
  });
  if (mergedDue) return { kind: "test", reason: "merged_two_hour", ...base };

  if (exactAgeMinutes > BEDTIME_FRESH_MINUTES || exactAgeMinutes < -5
    || !Number.isFinite(exactAgeMinutes)) {
    return { kind: "test", reason: "stale", ...base };
  }
  /* A fresh low/high reading is never «no retest needed»: it routes
     to the hypo/plan flow and must not snooze the bedtime alarm. */
  if (lastReading.value < Math.max(input.hypoThreshold ?? 70, 90)) {
    return { kind: "test", reason: "low", ...base };
  }
  if (lastReading.value >= (input.ketoneThreshold ?? 250)) {
    return { kind: "test", reason: "high", ...base };
  }
  return { kind: "fresh", value: lastReading.value,
    measuredAtIso: lastReading.measuredAtIso, ageMinutes };
}
