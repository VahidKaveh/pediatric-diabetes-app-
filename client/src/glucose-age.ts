/* Glucose freshness for meal/snack calculation.
   A recent reading may be reused WITH its time shown; it is never
   silently treated as "now". Zero-unit food (grilled chicken + salad)
   needs no fresh test. Carb food / correction with a reading older
   than 30 minutes asks for a fresh test; a manager may override with
   a written reason, stored on the entry. */
export const GLUCOSE_FRESH_MINUTES = 30;

export interface GlucoseAge {
  /** Whole minutes for display (never negative). */
  ageMinutes: number;
  /** Exact age in minutes; freshness compares this, not the rounded
      display value, so client and server agree at 30:29 (B8). */
  exactAgeMinutes: number;
  stale: boolean;
  needsFresh: boolean;
  zeroUnitOk: boolean;
  /** Measured-at is in the future beyond a small clock skew. */
  future: boolean;
  invalid: boolean;
}

export function assessGlucoseAge(input: {
  measuredAtIso: string;
  nowIso: string;
  foodUnits: number;
}): GlucoseAge {
  const measuredMs = new Date(input.measuredAtIso).getTime();
  const nowMs = new Date(input.nowIso).getTime();
  const invalid = !Number.isFinite(measuredMs) || !Number.isFinite(nowMs);
  const exactAgeMinutes = invalid ? Infinity : (nowMs - measuredMs) / 60000;
  /* A reading stamped ahead of now (other phone clock, manual entry)
     is not «0 minutes ago, fresh»: beyond 5 minutes of skew it is
     future-dated and must be rechecked (B8/C-03). */
  const future = !invalid && exactAgeMinutes < -5;
  const stale = invalid || future || exactAgeMinutes > GLUCOSE_FRESH_MINUTES;
  const zeroUnitOk = input.foodUnits <= 0 && !invalid && !future;
  return {
    ageMinutes: invalid ? 0 : Math.max(0, Math.round(exactAgeMinutes)),
    exactAgeMinutes, stale, zeroUnitOk, future, invalid,
    needsFresh: stale && !zeroUnitOk,
  };
}

export interface ReadingEntryLike {
  kind: string;
  occurredAt: string;
  payload: Record<string, unknown>;
}

/** The last REAL measured reading. A meal/snack entry that reused an
    earlier reading as context (glucoseContextOnly, or an aged
    glucoseAgeMinutes) is never a reading at the meal time: it only
    points back to the original measurement time, and without that
    time it is ignored entirely. */
export function lastMeasuredReading(
  entries: ReadingEntryLike[],
  nowIso?: string,
): { value: number; measuredAtIso: string } | null {
  const nowMs = nowIso ? new Date(nowIso).getTime() : Date.now();
  let best: { value: number; measuredAtIso: string; ms: number } | null = null;
  for (const e of entries) {
    if (e.kind !== "glucose" && e.kind !== "meal") continue;
    if (e.payload._queueFailed || e.payload.unverifiedImport === true) continue;
    const value = typeof e.payload.glucose === "number"
      && Number.isFinite(e.payload.glucose) ? e.payload.glucose : null;
    if (value === null) continue;
    const measuredAt = typeof e.payload.glucoseMeasuredAt === "string"
      ? e.payload.glucoseMeasuredAt : null;
    const contextOnly = e.kind === "meal"
      && (e.payload.glucoseContextOnly === true
        || (typeof e.payload.glucoseAgeMinutes === "number"
          && e.payload.glucoseAgeMinutes > 0));
    if (contextOnly && !measuredAt) continue;
    const iso = contextOnly ? measuredAt! : (measuredAt ?? e.occurredAt);
    const ms = new Date(iso).getTime();
    if (!Number.isFinite(ms)) continue;
    if (Number.isFinite(nowMs) && ms > nowMs + 5 * 60000) continue;
    if (!best || ms > best.ms) best = { value, measuredAtIso: iso, ms };
  }
  return best ? { value: best.value, measuredAtIso: best.measuredAtIso } : null;
}
