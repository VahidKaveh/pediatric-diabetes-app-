/* Alarm engine: alarms are created automatically from real records —
 * the mother never sets them by hand.
 *
 * - Recording a meal/snack (injected, no-insulin or not-injected)
 *   creates its own two-hour follow-up check alarm, keyed by that
 *   entry, so editing the entry moves the alarm, deleting it cancels
 *   the alarm, and a duplicate save never creates a duplicate alarm.
 * - A low glucose / hypo session creates the 15-minute retest alarm.
 * - Basal, bedtime, night and pre-meal slots follow manager settings.
 * An alarm stays due — repeating every `repeatMinutes` — until the
 * matching entry is recorded, snoozed, or consciously dismissed.
 *
 * Shells: the Android APK mirrors this schedule into system local
 * notifications (fires with the app closed and after reboot; exact
 * timing needs the exact-alarm permission). In the browser this engine
 * can only alert while the app is open (banner + sound + vibration +
 * Notification API when permitted); it never claims otherwise.
 * All times are Tehran wall time, whatever the phone timezone is. */

export interface AlarmSlot { enabled: boolean; time: string }
export interface AlarmSettings {
  sound: boolean;
  vibrate: boolean;
  repeatMinutes: number;
  fasting: AlarmSlot;
  beforeLunch: AlarmSlot;
  beforeSnack: AlarmSlot;
  beforeDinner: AlarmSlot;
  bedtime: AlarmSlot;
  night: AlarmSlot;
  basal: { enabled: boolean };
  twoHourAfterMeal: { enabled: boolean };
  hypoRetest: { enabled: boolean };
}

export const DEFAULT_ALARMS: AlarmSettings = {
  sound: true, vibrate: true, repeatMinutes: 15,
  fasting: { enabled: true, time: "07:30" },
  beforeLunch: { enabled: true, time: "12:30" },
  beforeSnack: { enabled: true, time: "16:30" },
  beforeDinner: { enabled: true, time: "19:00" },
  bedtime: { enabled: true, time: "22:00" },
  night: { enabled: false, time: "03:00" },
  basal: { enabled: true },
  twoHourAfterMeal: { enabled: true },
  hypoRetest: { enabled: true },
};

export interface AlarmEntryLite {
  readings?: { glucose: number; at: string }[];
  id?: number | string;
  clientMutationId?: string | null;
  kind: string; status: string; occurredAt: string; label?: string;
  meal?: string; foodUnits?: number | null; glucose?: number | null;
  /** Delayed fat/protein effect of this meal (payload snapshot). */
  fatProteinHigh?: boolean;
  fatProteinLevel?: string;
  sickDay?: boolean;
  ketoneResult?: string | null;
  glucoseContextOnly?: boolean;
  lateCheckMinutes?: number | null;
}
export interface DueAlarm { id: string; titleFa: string; action: string }
export interface CheckAlarm extends DueAlarm {
  dueAt: Date;
  kind: "twoHour" | "hypoRetest" | "lateFatProtein" | "sickRecheck" | "ketoneRecheck" | "highRecheck";
}

const MEAL_FA: Record<string, string> = {
  breakfast: "صبحانه", lunch: "ناهار", dinner: "شام", snack: "میان‌وعده",
};

function tehranMinutes(d: Date): number {
  const parts = new Intl.DateTimeFormat("en-GB", {
    timeZone: "Asia/Tehran", hour: "2-digit", minute: "2-digit", hour12: false,
  }).formatToParts(d);
  const get = (t: string) => Number(parts.find((x) => x.type === t)?.value ?? 0);
  return get("hour") * 60 + get("minute");
}
function tehranDay(d: Date): string {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Tehran", year: "numeric", month: "2-digit", day: "2-digit",
  }).format(d);
}
const toMin = (t: string) => {
  const [h = 0, m = 0] = t.split(":").map(Number);
  return h * 60 + m;
};
const entryKey = (e: AlarmEntryLite) =>
  String(e.clientMutationId ?? e.id ?? e.occurredAt);

/** Follow-up check alarms derived from the log itself: one per recorded
    meal/snack (two hours later) and one per low reading / hypo session
    (retest). Already-checked, edited-away or deleted entries simply do
    not produce an alarm — that is the create/move/cancel mechanism. */
export function checkAlarms(input: {
  now: Date;
  alarms: AlarmSettings;
  twoHourMinutes: number;
  hypoMinutes?: number;
  hypoThreshold?: number;
  /** Manager fat/protein settings: extra late check after high meals. */
  fatProtein?: { enabled: boolean; lateCheckEnabled: boolean; lateCheckMinutes: number };
  entries: AlarmEntryLite[];
  hypoStartedAt?: string | null;
  ketoneThreshold?: number;
  ketonePersistenceMinutes?: number;
}): CheckAlarm[] {
  const { now, alarms, entries } = input;
  const out: CheckAlarm[] = [];
  /* A glucose recorded near the due time clears the check — including
     the pre-meal glucose of the next meal/snack: ISPAD spacing means
     one fingerstick serves both purposes, never two sticks minutes
     apart. The meal's own pre-meal glucose cannot clear its own
     check (same entry key, and it is hours before due). */
  const readings = [
    ...entries
      .filter((e) => (e.kind === "glucose" || e.kind === "meal")
        && typeof e.glucose === "number" && e.glucoseContextOnly !== true)
      .map((e) => ({ at: new Date(e.occurredAt).getTime(), key: entryKey(e) })),
    /* Hypo-event readings clear checks too (final recheck included). */
    ...entries.flatMap((e) => (e.readings ?? []).map((r) => ({
      at: new Date(r.at).getTime(), key: entryKey(e),
    }))),
  ];
  const checkedAfter = (mealKey: string, fromMs: number) =>
    readings.some((r) => r.key !== mealKey && r.at >= fromMs);

  if (alarms.twoHourAfterMeal.enabled) {
    for (const e of entries) {
      if (e.kind !== "meal") continue;
      if (e.status !== "injected" && e.status !== "no_insulin"
        && e.status !== "not_injected") continue;
      if (e.status !== "injected" && !(typeof e.foodUnits === "number" && e.foodUnits > 0)) continue;
      const mealMs = new Date(e.occurredAt).getTime();
      if (!Number.isFinite(mealMs)) continue;
      const dueMs = mealMs + input.twoHourMinutes * 60000;
      if (dueMs < now.getTime() - 240 * 60000) continue;
      if (checkedAfter(entryKey(e), dueMs - 30 * 60000)) continue;
      const mealFa = MEAL_FA[e.meal ?? ""] ?? "غذا";
      out.push({
        id: `twoHour:${entryKey(e)}`,
        kind: "twoHour",
        titleFa: `وقت تست قند دو ساعت بعد ${mealFa} است.`,
        action: "glucose:دو ساعت بعد غذا",
        dueAt: new Date(dueMs),
      });
    }
  }

  // Extra late check after a high fat/protein meal: glucose may rise
  // 3-5 h later, long after the two-hour check. One alarm per entry,
  // derived from the log (edit moves it, delete cancels it, duplicate
  // saves cannot duplicate it). A two-hour reading does NOT clear it;
  // only a reading near/after the late due time does.
  const fp = input.fatProtein;
  if (fp?.enabled && fp.lateCheckEnabled) {
    for (const e of entries) {
      if (e.kind !== "meal") continue;
      if (e.status !== "injected" && e.status !== "no_insulin"
        && e.status !== "not_injected") continue;
      if (e.fatProteinHigh !== true && e.fatProteinLevel !== "high") continue;
      const mealMs = new Date(e.occurredAt).getTime();
      if (!Number.isFinite(mealMs)) continue;
      const minutes = Math.min(300, Math.max(180,
        Math.round(e.lateCheckMinutes ?? fp.lateCheckMinutes ?? 210)));
      const dueMs = mealMs + minutes * 60000;
      if (dueMs < now.getTime() - 240 * 60000) continue;
      if (checkedAfter(entryKey(e), dueMs - 30 * 60000)) continue;
      const mealFa = MEAL_FA[e.meal ?? ""] ?? "غذا";
      out.push({
        id: `lateFatProtein:${entryKey(e)}`,
        kind: "lateFatProtein",
        titleFa: `وقت تست دیررس بعد ${mealFa} چرب/پرپروتئین است؛ قند ممکن است دیرتر بالا رفته باشد.`,
        action: "glucose:دیررس بعد غذای چرب",
        dueAt: new Date(dueMs),
      });
    }
  }

  if (alarms.hypoRetest.enabled) {
    const hypoMinutes = input.hypoMinutes ?? 15;
    const hypoThreshold = input.hypoThreshold ?? 70;
    if (input.hypoStartedAt) {
      const startMs = new Date(input.hypoStartedAt).getTime();
      if (Number.isFinite(startMs)) {
        out.push({
          id: "hypoRetest:session", kind: "hypoRetest",
          titleFa: "وقت تست دوباره افت قند است.",
          action: "hypo", dueAt: new Date(startMs + hypoMinutes * 60000),
        });
      }
    }
    const lowReadings = [
      ...entries
        .filter((x) => x.kind === "glucose" && typeof x.glucose === "number"
          && x.glucose < hypoThreshold)
        .map((x) => ({ ms: new Date(x.occurredAt).getTime(), key: entryKey(x) })),
      ...entries.flatMap((x) => (x.readings ?? [])
        .filter((r) => r.glucose < hypoThreshold)
        .map((r) => ({ ms: new Date(r.at).getTime(), key: entryKey(x) }))),
    ].filter((r) => Number.isFinite(r.ms));
    for (const low of lowReadings) {
      /* Closely spaced lows are one episode: only the latest retests. */
      if (lowReadings.some((t) => t.ms > low.ms && t.ms - low.ms <= 30 * 60000)) continue;
      if (low.ms < now.getTime() - 180 * 60000) continue;
      const dueMs = low.ms + hypoMinutes * 60000;
      if (checkedAfter(low.key, Math.max(dueMs - 5 * 60000, low.ms + 1))) continue;
      if (input.hypoStartedAt
        && Math.abs(new Date(input.hypoStartedAt).getTime() - low.ms) < 30 * 60000) continue;
      out.push({
        id: `hypoRetest:${low.key}`, kind: "hypoRetest",
        titleFa: "وقت تست دوباره افت قند است.",
        action: "hypo", dueAt: new Date(dueMs),
      });
    }
  }
  // Sick day (ISPAD): glucose+ketone every 1-2 h while ill; latest
  // sick entry drives one recheck alarm ~90 min later.
  const sickEntries = entries.filter((e) => e.sickDay === true);
  if (sickEntries.length) {
    const latest = sickEntries.reduce((a, b) =>
      new Date(a.occurredAt) > new Date(b.occurredAt) ? a : b);
    const dueMs = new Date(latest.occurredAt).getTime() + 90 * 60000;
    if (dueMs >= now.getTime() - 240 * 60000
      && !checkedAfter(entryKey(latest), dueMs - 15 * 60000)) {
      out.push({ id: `sickRecheck:${entryKey(latest)}`, kind: "sickRecheck",
        titleFa: "روز بیماری: وقت چک دوباره قند و کتون است.",
        action: "glucose:دیگر", dueAt: new Date(dueMs) });
    }
  }
  /* Ketone recheck: a positive urine result (small/moderate) is
     rechecked in ~2 h (90 min while sick, ISPAD 1-2 h). A later
     ketone result clears it. Large = emergency now, no waiting. */
  const ketoneEntries = entries
    .filter((e) => typeof e.ketoneResult === "string" && e.ketoneResult)
    .sort((a, b) => new Date(a.occurredAt).getTime() - new Date(b.occurredAt).getTime());
  const lastKetone = ketoneEntries[ketoneEntries.length - 1];
  if (lastKetone && (lastKetone.ketoneResult === "small"
    || lastKetone.ketoneResult === "moderate")) {
    const dueMs = new Date(lastKetone.occurredAt).getTime()
      + (lastKetone.sickDay ? 90 : 120) * 60000;
    if (dueMs >= now.getTime() - 240 * 60000) {
      out.push({ id: `ketoneRecheck:${entryKey(lastKetone)}`, kind: "ketoneRecheck",
        titleFa: "وقت تست دوباره کتون است؛ نتیجه‌اش را در اپ بزن.",
        action: "glucose:دیگر", dueAt: new Date(dueMs) });
    }
  }
  /* Single high reading, well child: recheck GLUCOSE at +persistence
     (default 2 h). This is never a ketone alarm; if no recheck is
     logged it simply stays due as a glucose reminder. A later
     reading or a ketone result closes it. */
  const ketoneThreshold = input.ketoneThreshold ?? 250;
  const persistence = input.ketonePersistenceMinutes ?? 120;
  const sortedReadings = entries
    .filter((e) => (e.kind === "glucose" || e.kind === "meal")
      && typeof e.glucose === "number" && e.glucoseContextOnly !== true)
    .sort((a, b) => new Date(a.occurredAt).getTime() - new Date(b.occurredAt).getTime());
  const lastReading = sortedReadings[sortedReadings.length - 1];
  const ketoneAfterHigh = lastReading !== undefined && ketoneEntries.some(
    (e) => new Date(e.occurredAt).getTime()
      >= new Date(lastReading.occurredAt).getTime());
  if (lastReading && typeof lastReading.glucose === "number"
    && lastReading.glucose >= ketoneThreshold
    && !lastReading.ketoneResult && !ketoneAfterHigh
    && lastReading.sickDay !== true) {
    const dueMs = new Date(lastReading.occurredAt).getTime() + persistence * 60000;
    if (dueMs >= now.getTime() - 12 * 3600000) {
      out.push({ id: `highRecheck:${entryKey(lastReading)}`, kind: "highRecheck",
        titleFa: "وقت چک دوباره قند است.",
        action: "glucose:دیگر", dueAt: new Date(dueMs) });
    }
  }
  const seen = new Set<string>();
  const deduped = out
    .filter((a) => (seen.has(a.id) ? false : (seen.add(a.id), true)))
    .sort((a, b) => a.dueAt.getTime() - b.dueAt.getTime());
  // Merge nearby non-hypo checks (e.g. two-hour + late fat/protein of
  // two close meals) into one alarm with both reasons.
  const merged = mergeNearbyAlarms(deduped.map((a) => ({
    ...a, at: a.dueAt,
    urgent: a.kind === "hypoRetest" || a.kind === "ketoneRecheck",
  })));
  return merged.map(({ at, urgent: _urgent, ...rest }) => ({
    ...rest, dueAt: at,
  }));
}

/** Next occurrence of each daily slot (Tehran), for the home «next
    alarm» line and native scheduling. Tehran is UTC+03:30 year-round. */
export function upcomingDailyAlarms(
  alarms: AlarmSettings, basalTime: string, now: Date,
  nightCheckEnabled = true,
): { id: string; titleFa: string; at: Date; repeatDaily: boolean }[] {
  const today = tehranDay(now);
  const [y = 2026, m = 1, d = 1] = today.split("-").map(Number);
  const nextAt = (time: string): Date => {
    const mins = toMin(time);
    const at = new Date(Date.UTC(y, m - 1, d, 0, mins - 210));
    return at.getTime() > now.getTime() ? at : new Date(at.getTime() + 86400000);
  };
  const slots: [string, AlarmSlot, string][] = [
    ["fasting", alarms.fasting, "وقت تست قند ناشتاست."],
    ["beforeLunch", alarms.beforeLunch, "وقت تست قند قبل ناهار است."],
    ["beforeSnack", alarms.beforeSnack, "وقت تست قند قبل میان‌وعده است."],
    ["beforeDinner", alarms.beforeDinner, "وقت تست قند قبل شام است."],
    ["bedtime", alarms.bedtime, "قبل خواب قند را بگیر."],
    ["night", alarms.night, "وقت تست قند شب است (طبق برنامه پزشک)."],
  ];
  const out = slots
    .filter(([id, slot]) => slot.enabled && (id !== "night" || nightCheckEnabled))
    .map(([id, slot, titleFa]) => ({ id, titleFa, at: nextAt(slot.time), repeatDaily: true }));
  if (alarms.basal.enabled) {
    out.push({
      id: "basal", titleFa: "وقت انسولین پایه است.",
      at: nextAt(basalTime), repeatDaily: true,
    });
  }
  return out.sort((a, b) => a.at.getTime() - b.at.getTime());
}

/** Nearby glucose-check alarms merge into ONE alarm at the earliest
    time, with every reason in the title — e.g. a two-hour check 15
    minutes before the bedtime slot is one alarm, not two. Hypo retest
    is urgent and never merges or moves. Window: 25 minutes from the
    group's first alarm (no chaining into a long train). */
export const ALARM_MERGE_WINDOW_MINUTES = 25;

export interface TimedAlarm { id: string; titleFa: string; at: Date; urgent?: boolean }

export function mergeNearbyAlarms<T extends TimedAlarm>(alarms: T[]): T[] {
  const sorted = [...alarms].sort((a, b) => a.at.getTime() - b.at.getTime());
  const out: T[] = [];
  for (const alarm of sorted) {
    const last = out[out.length - 1];
    if (last && !last.urgent && !alarm.urgent
      && alarm.at.getTime() - last.at.getTime()
        <= ALARM_MERGE_WINDOW_MINUTES * 60000) {
      const titles = last.titleFa.split(" + ");
      if (!titles.includes(alarm.titleFa)) titles.push(alarm.titleFa);
      out[out.length - 1] = {
        ...last,
        id: last.id.split("+").includes(alarm.id) ? last.id : `${last.id}+${alarm.id}`,
        titleFa: titles.join(" + "),
      };
    } else {
      out.push(alarm);
    }
  }
  return out;
}

/** All upcoming alarms (daily slots + log-derived checks), merged. */
export function upcomingAlarms(input: {
  now: Date;
  alarms: AlarmSettings;
  basalTime: string;
  twoHourMinutes: number;
  hypoMinutes?: number;
  hypoThreshold?: number;
  fatProtein?: { enabled: boolean; lateCheckEnabled: boolean; lateCheckMinutes: number };
  entries: AlarmEntryLite[];
  hypoStartedAt?: string | null;
  nightCheckEnabled?: boolean;
  ketoneThreshold?: number;
  ketonePersistenceMinutes?: number;
}): TimedAlarm[] {
  const daily = upcomingDailyAlarms(
    input.alarms, input.basalTime, input.now, input.nightCheckEnabled ?? true,
  ).map((a) => ({ id: a.id, titleFa: a.titleFa, at: a.at }));
  const checks = checkAlarms(input)
    .filter((a) => a.dueAt.getTime() > input.now.getTime())
    .map((a) => ({
      id: a.id, titleFa: a.titleFa, at: a.dueAt,
      urgent: a.kind === "hypoRetest" || a.kind === "ketoneRecheck",
    }));
  return mergeNearbyAlarms([...daily, ...checks]);
}

export function dueAlarms(input: {
  now: Date;
  alarms: AlarmSettings;
  basalTime: string;
  twoHourMinutes: number;
  fatProtein?: { enabled: boolean; lateCheckEnabled: boolean; lateCheckMinutes: number };
  entries: AlarmEntryLite[];
  snoozedUntil: Record<string, number>;
  hypoStartedAt?: string | null;
  hypoMinutes?: number;
  hypoThreshold?: number;
  /** Doctor's night-check plan: the 03:00 slot never fires without it,
      even if the alarm slot itself was left enabled. */
  nightCheckEnabled?: boolean;
  ketoneThreshold?: number;
  ketonePersistenceMinutes?: number;
}): DueAlarm[] {
  const { now, alarms, entries } = input;
  const nowMin = tehranMinutes(now);
  const today = tehranDay(now);
  const due: (DueAlarm & { at: Date; urgent?: boolean })[] = [];
  const push = (id: string, titleFa: string, action: string,
    at: Date = now, urgent = false) => {
    if ((input.snoozedUntil[id] ?? 0) > now.getTime()) return;
    due.push({ id, titleFa, action, at, urgent });
  };
  const slotAt = (minutes: number) => {
    const [y = 2026, m = 1, d = 1] = today.split("-").map(Number);
    return new Date(Date.UTC(y, m - 1, d, 0, minutes - 210));
  };
  /* D5: elapsed-based so a 23:30 slot still works at 00:10 and a
     reading just after midnight clears yesterday's slot. */
  const glucoseAfter = (minutes: number, grace = 30) => {
    const elapsed = (nowMin - minutes + 1440) % 1440;
    const fromMs = now.getTime() - (elapsed + grace) * 60000;
    return entries.some((e) =>
      ((e.kind === "glucose" || (e.kind === "meal" && typeof e.glucose === "number"))
        && e.glucoseContextOnly !== true
        && new Date(e.occurredAt).getTime() >= fromMs)
      || (e.readings ?? []).some((r) => new Date(r.at).getTime() >= fromMs));
  };

  const slots: [string, AlarmSlot, string, string][] = [
    ["fasting", alarms.fasting, "وقت تست قند ناشتاست.", "glucose:ناشتا / قبل صبحانه"],
    ["beforeLunch", alarms.beforeLunch, "وقت تست قند قبل ناهار است.", "glucose:قبل ناهار"],
    ["beforeSnack", alarms.beforeSnack, "وقت تست قند قبل میان‌وعده است.", "glucose:قبل میان‌وعده"],
    ["beforeDinner", alarms.beforeDinner, "وقت تست قند قبل شام است.", "glucose:قبل شام"],
    ["bedtime", alarms.bedtime, "قبل خواب قند را بگیر.", "glucose:قبل خواب"],
    ["night", alarms.night, "وقت تست قند شب است (طبق برنامه پزشک).", "glucose:۳ بامداد"],
  ];
  for (const [id, slot, title, action] of slots) {
    if (!slot.enabled) continue;
    if (id === "night" && input.nightCheckEnabled === false) continue;
    const t = toMin(slot.time);
    const elapsed = (nowMin - t + 1440) % 1440;
    const inWindow = elapsed < (id === "night" ? 180 : 240);
    if (inWindow && !glucoseAfter(t, id === "night" ? 60 : 30)) {
      push(id, title, action, slotAt(t));
    }
  }

  const basalElapsed = (nowMin - toMin(input.basalTime) + 1440) % 1440;
  if (alarms.basal.enabled && basalElapsed < 720
    && !entries.some((e) => e.kind === "basal"
      && new Date(e.occurredAt).getTime()
        >= now.getTime() - (basalElapsed + 240) * 60000)) {
    push("basal", "انسولین پایه هنوز ثبت نشده است.", "home",
      new Date(now.getTime() - basalElapsed * 60000));
  }

  // Staleness guard: alarms derived from entries cannot fire when
  // nothing was logged. During waking hours, a long silence since the
  // last reading is itself an alarm.
  const lastReadingMs = entries
    .filter((e) => (e.kind === "glucose" || e.kind === "meal")
      && typeof e.glucose === "number" && e.glucoseContextOnly !== true)
    .reduce((max, e) => Math.max(max, new Date(e.occurredAt).getTime()), 0);
  const staleMs = Math.max(5 * 3600000,
    input.twoHourMinutes * 60000 + 30 * 60000);
  if (lastReadingMs > 0 && nowMin >= 7 * 60 && nowMin <= 22 * 60 + 30
    && now.getTime() - lastReadingMs > staleMs) {
    push("staleGlucose",
      "از آخرین تست قند بیشتر از ۵ ساعت گذشته است؛ همین حالا قند را بگیر.",
      "glucose:دیگر", new Date(lastReadingMs + staleMs));
  }

  for (const alarm of checkAlarms(input)) {
    if (alarm.dueAt.getTime() <= now.getTime()) {
      push(alarm.id, alarm.titleFa, alarm.action, alarm.dueAt,
        alarm.kind === "hypoRetest");
    }
  }
  // Merge only glucose banners whose due times are within the merge
  // window (ISPAD spacing: pre-meal, 2-3 h post-meal, bedtime checks
  // closer than ~25 min are one fingerstick, not two). Overdue slots
  // hours apart stay separate; basal and hypo never merge.
  const glucoseDue = due.filter((a) => a.action.startsWith("glucose:"));
  const rest = due.filter((a) => !a.action.startsWith("glucose:"));
  const merged = mergeNearbyAlarms(glucoseDue)
    .filter((a) => (input.snoozedUntil[a.id] ?? 0) <= now.getTime());
  return [...rest, ...merged]
    .sort((a, b) => a.at.getTime() - b.at.getTime())
    .map(({ at: _at, urgent: _urgent, ...alarm }) => alarm);
}

/** D1: native repeat times for a check alarm. Repeats run from the
 *  due time through the whole due horizon (hypo 180 min, other checks
 *  240 min) — reopening the app late still schedules future repeats
 *  instead of five repeats all in the past. */
export function nativeCheckRepeatTimes(input: {
  dueAt: Date; now: Date; repeatMinutes: number; kind: string;
}): Date[] {
  const horizonMin = input.kind === "hypoRetest" ? 180 : 240;
  const step = Math.max(1, input.repeatMinutes) * 60000;
  const out: Date[] = [];
  for (let at = input.dueAt.getTime();
    at <= input.dueAt.getTime() + horizonMin * 60000; at += step) {
    if (at > input.now.getTime()) out.push(new Date(at));
  }
  return out;
}
export function nativeCheckRepeatCount(repeatMinutes: number): number {
  return Math.floor(240 / Math.max(1, repeatMinutes)) + 1;
}
