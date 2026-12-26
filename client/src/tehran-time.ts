/* All clock logic is Asia/Tehran, never the phone/computer timezone:
   display, day grouping, meal suggestion and reminders alike. A manually
   typed Tehran wall time is validated component by component: an invalid
   date such as 2026-02-30 or an invalid hour such as 24:00 is refused,
   never silently rolled over to another day or replaced with "now". */

export const TEHRAN_TZ = "Asia/Tehran";

export interface TehranParts {
  year: number; month: number; day: number;
  hour: number; minute: number; second: number;
}

export function tehranParts(d: Date): TehranParts {
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: TEHRAN_TZ, hourCycle: "h23",
    year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", second: "2-digit",
  }).formatToParts(d);
  const get = (t: string) => Number(parts.find((x) => x.type === t)?.value ?? 0);
  return {
    year: get("year"), month: get("month"), day: get("day"),
    hour: get("hour") % 24, minute: get("minute"), second: get("second"),
  };
}

const pad2 = (n: number) => String(n).padStart(2, "0");

/** Wall-clock string (for datetime-local) of an instant, in Tehran time. */
export function isoToTehranWall(iso: string): string {
  const t = tehranParts(new Date(iso));
  return `${t.year}-${pad2(t.month)}-${pad2(t.day)}T${pad2(t.hour)}:${pad2(t.minute)}`;
}

export function tehranNowWall(): string {
  return isoToTehranWall(new Date().toISOString());
}

/** True only for a real calendar date (2026-02-30 and 2026-02-29 are not). */
export function isRealDate(year: number, month: number, day: number): boolean {
  if (!Number.isInteger(year) || !Number.isInteger(month) || !Number.isInteger(day)) return false;
  if (year < 2000 || year > 2100 || month < 1 || month > 12 || day < 1 || day > 31) return false;
  const d = new Date(Date.UTC(year, month - 1, day));
  return d.getUTCFullYear() === year
    && d.getUTCMonth() === month - 1
    && d.getUTCDate() === day;
}

/**
 * A manually entered Tehran wall time converted to the real instant.
 * Returns null for anything that is not a complete, real date and time;
 * callers must show an error instead of falling back to the current time.
 */
export function tehranWallToIso(wall: string): string | null {
  const m = wall.trim().match(/^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/);
  if (!m) return null;
  const year = Number(m[1]);
  const month = Number(m[2]);
  const day = Number(m[3]);
  const hour = Number(m[4]);
  const minute = Number(m[5]);
  const second = m[6] === undefined ? 0 : Number(m[6]);
  if (!isRealDate(year, month, day)) return null;
  if (hour > 23 || minute > 59 || second > 59) return null;
  const target = Date.UTC(year, month - 1, day, hour, minute, second);
  let guess = target;
  for (let i = 0; i < 4; i++) {
    const t = tehranParts(new Date(guess));
    const seen = Date.UTC(t.year, t.month - 1, t.day, t.hour, t.minute, t.second);
    if (seen === target) return new Date(guess).toISOString();
    guess += target - seen;
  }
  // Did not converge (a wall time that does not exist, e.g. a DST gap):
  // refuse it instead of recording a different moment than typed.
  const t = tehranParts(new Date(guess));
  const seen = Date.UTC(t.year, t.month - 1, t.day, t.hour, t.minute, t.second);
  return seen === target ? new Date(guess).toISOString() : null;
}

export function entryTimeError(
  manual: boolean, wall: string, nowMs: number = Date.now(),
): string | null {
  if (!manual) return null;
  if (!wall.trim()) return "تاریخ و ساعت دستی را کامل وارد کن.";
  const iso = tehranWallToIso(wall);
  if (!iso) {
    return "این تاریخ یا ساعت درست نیست؛ مثلاً روز یا ساعت وجود ندارد. تاریخ و ساعت تهران را دوباره چک کن.";
  }
  if (new Date(iso).getTime() > nowMs + 5 * 60000) {
    return "ساعتی که دستی وارد کردی در آینده است. تاریخ و ساعت تهران را دوباره چک کن.";
  }
  return null;
}

/**
 * The instant to record, or null when a manual time is invalid. There is
 * deliberately no silent fallback to "now" for a typed time: recording a
 * dose at the wrong moment is worse than asking again.
 */
export function resolveEntryIso(manual: boolean, wall: string): string | null {
  if (!manual) return new Date().toISOString();
  return tehranWallToIso(wall);
}

/** Tehran calendar day key for an instant, whatever the device timezone. */
export function tehranDayKeyOf(d: Date): string {
  if (!Number.isFinite(d.getTime())) return "";
  const t = tehranParts(d);
  return `${t.year}-${t.month}-${t.day}`;
}
