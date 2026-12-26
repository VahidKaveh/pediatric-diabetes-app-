/* Report statistics: pure functions over the family's real log.
 * Nothing here invents data: averages come only from recorded readings,
 * coverage is stated explicitly, and the HbA1c estimate appears only
 * with enough readings, labeled approximate. */

export interface ReportEntry {
  id: number | string;
  kind: string;
  status: string;
  occurredAt: string;
  payload: Record<string, unknown>;
}

const num = (v: unknown): number | null =>
  (typeof v === "number" && Number.isFinite(v) ? v : null);
const str = (v: unknown): string => (typeof v === "string" ? v : "");

/* ---------- Jalali calendar (standard arithmetic conversion) ---------- */
const JALALI_BREAKS = [-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181,
  1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178];
const div = (a: number, b: number) => Math.trunc(a / b);
const mod = (a: number, b: number) => a - div(a, b) * b;

function jalCal(jy: number): { leap: number; gy: number; march: number } {
  const bl = JALALI_BREAKS.length;
  const gy = jy + 621;
  let leapJ = -14;
  let jp = JALALI_BREAKS[0] ?? -61;
  let jump = 0;
  for (let i = 1; i < bl; i += 1) {
    const jm = JALALI_BREAKS[i] ?? 0;
    jump = jm - jp;
    if (jy < jm) break;
    leapJ += div(jump, 33) * 8 + div(mod(jump, 33), 4);
    jp = jm;
  }
  let n = jy - jp;
  leapJ += div(n, 33) * 8 + div(mod(n, 33) + 3, 4);
  if (mod(jump, 33) === 4 && jump - n === 4) leapJ += 1;
  const leapG = div(gy, 4) - div((div(gy, 100) + 1) * 3, 4) - 150;
  const march = 20 + leapJ - leapG;
  if (jump - n < 6) n = n - jump + div(jump + 4, 33) * 33;
  let leap = mod(mod(n + 1, 33) - 1, 4);
  if (leap === -1) leap = 4;
  return { leap, gy, march };
}
function g2d(gy: number, gm: number, gd: number): number {
  let d = div((gy + div(gm - 8, 6) + 100100) * 1461, 4)
    + div(153 * mod(gm + 9, 12) + 2, 5) + gd - 34840408;
  d = d - div(div(gy + 100100 + div(gm - 8, 6), 100) * 3, 4) + 752;
  return d;
}
function d2g(jdn: number): { gy: number; gm: number; gd: number } {
  let j = 4 * jdn + 139361631;
  j += div(div(4 * jdn + 183187720, 146097) * 3, 4) * 4 - 3908;
  const i = div(mod(j, 1461), 4) * 5 + 308;
  const gd = div(mod(i, 153), 5) + 1;
  const gm = mod(div(i, 153), 12) + 1;
  const gy = div(j, 1461) - 100100 + div(8 - gm, 6);
  return { gy, gm, gd };
}
function j2d(jy: number, jm: number, jd: number): number {
  const r = jalCal(jy);
  return g2d(r.gy, 3, r.march) + (jm - 1) * 31 - div(jm, 7) * (jm - 7) + jd - 1;
}
function d2j(jdn: number): { jy: number; jm: number; jd: number } {
  const gy = d2g(jdn).gy;
  let jy = gy - 621;
  const r = jalCal(jy);
  const jdn1f = g2d(gy, 3, r.march);
  let k = jdn - jdn1f;
  if (k >= 0) {
    if (k <= 185) return { jy, jm: 1 + div(k, 31), jd: mod(k, 31) + 1 };
    k -= 186;
  } else {
    jy -= 1;
    k += 179;
    if (r.leap === 1) k += 1;
  }
  return { jy, jm: 7 + div(k, 30), jd: mod(k, 30) + 1 };
}

/** Tehran calendar date of an instant, as Jalali {jy,jm,jd}. */
export function jalaliOf(iso: string): { jy: number; jm: number; jd: number } {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Tehran", year: "numeric", month: "2-digit", day: "2-digit",
  }).formatToParts(new Date(iso));
  const get = (t: string) => Number(parts.find((x) => x.type === t)?.value ?? 0);
  return d2j(g2d(get("year"), get("month"), get("day")));
}
export const JALALI_MONTHS = ["فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد",
  "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"];
export function formatJalali(iso: string): string {
  const { jy, jm, jd } = jalaliOf(iso);
  const fa = (n: number) => String(n).replace(/[0-9]/g,
    (d) => "۰۱۲۳۴۵۶۷۸۹"[Number(d)] ?? d);
  return `${fa(jd)} ${JALALI_MONTHS[jm - 1] ?? ""} ${fa(jy)}`;
}
/** Start-of-day instant (Tehran) for a Jalali date, or null if invalid. */
export function jalaliDayStartIso(jy: number, jm: number, jd: number): string | null {
  if (jy < 1300 || jy > 1500 || jm < 1 || jm > 12 || jd < 1 || jd > 31) return null;
  const { gy, gm, gd } = d2g(j2d(jy, jm, jd));
  const back = d2j(g2d(gy, gm, gd));
  if (back.jy !== jy || back.jm !== jm || back.jd !== jd) return null;
  /* Tehran midnight via the Intl offset for that date (DST-safe;
     a fixed -03:30 is wrong for pre-1402 dates). */
  const guess = Date.UTC(gy, gm - 1, gd);
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: "Asia/Tehran", hourCycle: "h23",
    year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", second: "2-digit",
  }).formatToParts(new Date(guess));
  const get = (k: string) => Number(parts.find((x) => x.type === k)?.value ?? 0);
  const asUtc = Date.UTC(get("year"), get("month") - 1, get("day"),
    get("hour") % 24, get("minute"), get("second"));
  return new Date(guess - (asUtc - guess)).toISOString();
}
export function tehranTimeFa(iso: string): string {
  return new Intl.DateTimeFormat("fa-IR", {
    timeZone: "Asia/Tehran", hour: "2-digit", minute: "2-digit", hour12: false,
  }).format(new Date(iso));
}
export function tehranDayKey(iso: string): string {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Tehran", year: "numeric", month: "2-digit", day: "2-digit",
  }).format(new Date(iso));
}
function tehranHour(iso: string): number {
  const parts = new Intl.DateTimeFormat("en-GB", {
    timeZone: "Asia/Tehran", hour: "2-digit", hour12: false,
  }).formatToParts(new Date(iso));
  return Number(parts.find((x) => x.type === "hour")?.value ?? 0) % 24;
}

/* ---------- readings & range statistics ---------- */
export interface Reading {
  value: number; atMs: number; label: string; entryId: number | string;
  kind: string;
}

const KETONE_FA: Record<string, string> = {
  negative: "منفی", trace: "ناچیز", small: "کم (+)",
  moderate: "متوسط (++)", large: "زیاد (+++)",
};
export const ketoneResultFa = (r: string) => KETONE_FA[r] ?? r;

/** Every measured reading exactly once (standalone, pre-meal, hypo
    rechecks). A meal entry repeats the fingerstick taken for it, so a
    same-value reading within 20 minutes where at least one side is a
    meal entry is that one test counted once (the standalone glucose
    entry wins, the meal's slot label is inherited). Context-only
    glucose counts at its real measured-at time when known, and not
    at all when unknown. Implausible values (outside the 20-800 entry
    range), duplicate entry ids and unverified imports never enter
    the statistics. Matching is against the group's first reading, so
    a chain cannot creep past 20 minutes. */
export function extractReadings(entries: ReportEntry[]): Reading[] {
  const raw: Reading[] = [];
  const seenIds = new Set<string>();
  for (const e of entries) {
    const idKey = `${e.kind}:${String(e.id)}`;
    if (seenIds.has(idKey)) continue;
    seenIds.add(idKey);
    if (e.payload.unverifiedImport === true || e.payload._queueFailed) continue;
    const atMs = new Date(e.occurredAt).getTime();
    if (!Number.isFinite(atMs)) continue;
    if (e.kind === "glucose" || e.kind === "meal") {
      const g = num(e.payload.glucose);
      if (g === null || g < 20 || g > 800) continue;
      const contextOnly = e.kind === "meal"
        && (e.payload.glucoseContextOnly === true
          || (num(e.payload.glucoseAgeMinutes) ?? 0) > 0);
      let readingMs = atMs;
      if (contextOnly) {
        const measured = typeof e.payload.glucoseMeasuredAt === "string"
          ? new Date(e.payload.glucoseMeasuredAt).getTime() : NaN;
        if (!Number.isFinite(measured)) continue;
        readingMs = measured;
      }
      raw.push({
        value: g, atMs: readingMs,
        entryId: e.id, kind: e.kind,
        label: str(e.payload.label)
          || (e.kind === "meal" ? `قبل ${mealFa(str(e.payload.meal))}` : ""),
      });
    } else if (e.kind === "hypo") {
      const rs = e.payload.readings;
      if (Array.isArray(rs)) {
        for (const r of rs as Record<string, unknown>[]) {
          const g = num(r?.glucose);
          const at = typeof r?.at === "string" ? new Date(r.at).getTime() : NaN;
          if (g !== null && g >= 20 && g <= 800 && Number.isFinite(at)) {
            raw.push({ value: g, atMs: at, entryId: e.id, kind: "hypo", label: "افت قند" });
          }
        }
      }
    }
  }
  raw.sort((a, b) => a.atMs - b.atMs);
  const out: (Reading & { anchorMs: number })[] = [];
  for (const r of raw) {
    let best = -1; let bestDist = Infinity;
    out.forEach((k, i) => {
      if (k.value !== r.value) return;
      if (k.kind !== "meal" && r.kind !== "meal") return;
      const dist = Math.abs(k.anchorMs - r.atMs);
      if (dist <= 20 * 60000 && dist < bestDist) { best = i; bestDist = dist; }
    });
    if (best === -1) {
      out.push({ ...r, anchorMs: r.atMs });
    } else {
      const kept = out[best]!;
      const winner = kept.kind === "meal" && r.kind !== "meal" ? r : kept;
      const loser = winner === r ? kept : r;
      out[best] = {
        ...winner,
        anchorMs: kept.anchorMs,
        label: winner.label && winner.label !== "دیگر" ? winner.label : loser.label,
      };
    }
  }
  return out
    .map(({ anchorMs: _a, ...r }) => r)
    .sort((a, b) => a.atMs - b.atMs);
}

export function mealFa(meal: string): string {
  return { breakfast: "صبحانه", lunch: "ناهار", dinner: "شام", snack: "میان‌وعده" }[meal]
    ?? "غذا";
}

/** Largest-remainder percents that always sum to 100. */
export function percentsSum100(counts: number[]): (number | null)[] {
  const total = counts.reduce((a, b) => a + b, 0);
  if (total === 0) return counts.map(() => null);
  const exact = counts.map((c) => (c / total) * 100);
  const base = exact.map((x) => Math.floor(x));
  let rest = 100 - base.reduce((a, b) => a + b, 0);
  const order = exact
    .map((x, i) => ({ i, frac: x - Math.floor(x) }))
    .sort((a, b) => b.frac - a.frac);
  for (const { i } of order) {
    if (rest <= 0) break;
    base[i] = (base[i] ?? 0) + 1; rest -= 1;
  }
  return base;
}

export interface RangeStats {
  fromMs: number; toMs: number; days: number;
  readings: Reading[];
  avg: number | null; median: number | null;
  min: number | null; max: number | null;
  inRangePct: number | null; belowPct: number | null; abovePct: number | null;
  hypoEvents: number; lowReadings: number; ketoneHighs: number;
  inRangeCount: number; below54Count: number; above250Count: number;
  below54Pct: number | null; above250Pct: number | null;
  /** Fixed ISPAD bands, count + % of fingersticks (not sensor TIR). */
  bands: { label: string; count: number; pct: number | null }[];
  ketoneResults: { atIso: string; result: string; resultFa: string }[];
  sickDays: number; sickDayDates: string[];
  pendingMeals: number; notInjectedMeals: number;
  unknownCarbsMeals: number; unverifiedCount: number;
  labelAvg: Record<string, { avg: number | null; count: number }>;
  totalCarbsG: number; rapidUnits: number; basalUnits: number;
  mealsCount: number; snacksCount: number;
  daily: {
    dayKey: string; label: string; avg: number | null; count: number;
    rapid: number; basal: number; carbsG: number;
  }[];
  hourPattern: { hour: number; avg: number | null; count: number }[];
  weekdayPattern: { day: string; avg: number | null; count: number }[];
  coverage: { daysWithReadings: number; daysTotal: number; pct: number; perDay: number };
  hba1cEstimate: number | null;
  fatProtein: {
    highMeals: number;
    unknownMeals: number;
    lateChecked: number;
    lateHigh: number;
    avgLateRise: number | null;
    tipDoneMeals: number;
    episodes: {
      atIso: string; meal: string; itemsFa: string;
      fatG: number | null; proteinG: number | null; level: string;
      tipDone: boolean;
      startGlucose: number | null;
      lateGlucose: number | null; lateMinutes: number | null;
      lateRise: number | null; lateHigh: boolean;
    }[];
  };
}

const WEEKDAYS_FA = ["شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه"];
const EATEN = new Set(["injected", "no_insulin"]);

export function rangeStats(
  entries: ReportEntry[], fromMs: number, toMs: number,
  opts: { hypoThreshold: number; ketoneThreshold: number },
): RangeStats {
  /* Totals exclude unverified imports and server-refused queue
     entries, and duplicate ids count once — matching the report
     text and CSV flag (audit D6/D8). unverifiedCount still reports
     how many were excluded. */
  const seenRangeIds = new Set<string>();
  const inRangeAll = entries.filter((e) => {
    const t = new Date(e.occurredAt).getTime();
    if (!(t >= fromMs && t < toMs)) return false;
    const key = `${e.kind}:${String(e.id)}`;
    if (seenRangeIds.has(key)) return false;
    seenRangeIds.add(key);
    return true;
  });
  const inRange = inRangeAll.filter(
    (e) => e.payload.unverifiedImport !== true && !e.payload._queueFailed);
  /* Readings belong to the range by their own measured time, so a
     hypo recheck after midnight counts in its own day and a meal
     copy across midnight cannot move the test. Dedupe runs over all
     entries first, then the range filter applies. */
  const readings = extractReadings(entries)
    .filter((r) => r.atMs >= fromMs && r.atMs < toMs);
  const values = readings.map((r) => r.value);
  const avg = values.length
    ? Math.round(values.reduce((a, b) => a + b, 0) / values.length) : null;
  const sortedVals = [...values].sort((a, b) => a - b);
  const median = sortedVals.length
    ? (sortedVals.length % 2
      ? sortedVals[(sortedVals.length - 1) / 2]!
      : Math.round(((sortedVals[sortedVals.length / 2 - 1]!
        + sortedVals[sortedVals.length / 2]!) / 2)))
    : null;
  const days = Math.max(1, Math.round((toMs - fromMs) / 86400000));

  const bandDefs: [string, (v: number) => boolean][] = [
    ["زیر ۵۴", (v) => v < 54],
    ["۵۴ تا ۶۹", (v) => v >= 54 && v <= 69],
    ["۷۰ تا ۱۸۰", (v) => v >= 70 && v <= 180],
    ["۱۸۱ تا ۲۵۰", (v) => v >= 181 && v <= 250],
    ["بالای ۲۵۰", (v) => v > 250],
  ];
  const bandCounts = bandDefs.map(([, f]) => values.filter(f).length);
  const bandPcts = percentsSum100(bandCounts);
  const bands = bandDefs.map(([label], i) => ({
    label, count: bandCounts[i] ?? 0, pct: bandPcts[i] ?? null,
  }));
  const [belowPct, inRangePct, abovePct] = percentsSum100([
    (bandCounts[0] ?? 0) + (bandCounts[1] ?? 0),
    bandCounts[2] ?? 0,
    (bandCounts[3] ?? 0) + (bandCounts[4] ?? 0),
  ]);

  const labelGroups: Record<string, string[]> = {
    "ناشتا": ["ناشتا / قبل صبحانه", "ناشتا", "قبل صبحانه"],
    "قبل غذا": ["قبل ناهار", "قبل شام"],
    "قبل میان‌وعده": ["قبل میان‌وعده"],
    "دو ساعت بعد غذا": ["دو ساعت بعد غذا"],
    "دیررس بعد غذای چرب": ["دیررس بعد غذای چرب"],
    "قبل خواب": ["قبل خواب"],
    "۳ بامداد": ["۳ بامداد", "چک شب"],
  };
  const knownLabels = new Set(Object.values(labelGroups).flat());
  const labelAvg: RangeStats["labelAvg"] = {};
  for (const [name, labels] of Object.entries(labelGroups)) {
    const sel = readings.filter((r) => labels.includes(r.label));
    labelAvg[name] = {
      count: sel.length,
      avg: sel.length
        ? Math.round(sel.reduce((a, r) => a + r.value, 0) / sel.length) : null,
    };
  }
  const other = readings.filter((r) => !knownLabels.has(r.label));
  labelAvg["سایر / بدون برچسب"] = {
    count: other.length,
    avg: other.length
      ? Math.round(other.reduce((a, r) => a + r.value, 0) / other.length) : null,
  };

  let totalCarbsG = 0;
  let rapidUnits = 0;
  let basalUnits = 0;
  let mealsCount = 0;
  let snacksCount = 0;
  let pendingMeals = 0;
  let notInjectedMeals = 0;
  let unknownCarbsMeals = 0;
  const ketoneResults: RangeStats["ketoneResults"] = [];
  const sickDaySet = new Set<string>();
  const dailyMap = new Map<string, RangeStats["daily"][number] & { sum: number }>();
  const dayOf = (iso: string) => {
    const key = tehranDayKey(iso);
    let d = dailyMap.get(key);
    if (!d) {
      d = {
        dayKey: key, label: formatJalali(iso), avg: null, count: 0,
        rapid: 0, basal: 0, carbsG: 0, sum: 0,
      };
      dailyMap.set(key, d);
    }
    return d;
  };
  /* Every calendar day of the range appears, empty days included. */
  for (let i = 0; i < days; i += 1) {
    dayOf(new Date(fromMs + i * 86400000 + 3600000).toISOString());
  }
  for (const r of readings) {
    const d = dayOf(new Date(r.atMs).toISOString());
    d.sum += r.value; d.count += 1;
  }
  for (const e of inRange) {
    const d = dayOf(e.occurredAt);
    const ketone = str(e.payload.ketoneResult);
    if (ketone) {
      ketoneResults.push({
        atIso: typeof e.payload.ketoneCheckedAt === "string"
          ? e.payload.ketoneCheckedAt : e.occurredAt,
        result: ketone, resultFa: ketoneResultFa(ketone),
      });
    }
    const symptoms = Array.isArray(e.payload.symptoms)
      ? e.payload.symptoms : [];
    if (e.payload.sickDay === true || symptoms.length > 0
      || ((e.payload.snackContext as Record<string, unknown> | undefined)
        ?.illness === true)) {
      sickDaySet.add(tehranDayKey(e.occurredAt));
    }
    if (e.kind === "meal") {
      if (e.status === "pending") { pendingMeals += 1; continue; }
      if (e.status === "not_injected") { notInjectedMeals += 1; continue; }
      if (!EATEN.has(e.status)) continue;
      if (e.payload.hasUnknownCarbs === true) unknownCarbsMeals += 1;
      const fu = num(e.payload.foodUnits) ?? 0;
      totalCarbsG += fu * 15;
      d.carbsG += fu * 15;
      if (str(e.payload.meal) === "snack") snacksCount += 1;
      else mealsCount += 1;
      if (e.status === "injected") {
        const u = num(e.payload.actualUnits) ?? num(e.payload.finalUnits) ?? 0;
        rapidUnits += u; d.rapid += u;
      }
    } else if (e.kind === "basal") {
      const u = num(e.payload.units) ?? 0;
      basalUnits += u; d.basal += u;
    }
  }
  const daily = [...dailyMap.values()]
    .sort((a, b) => a.dayKey.localeCompare(b.dayKey))
    .map(({ sum, ...d }) => ({
      ...d,
      avg: d.count ? Math.round(sum / d.count) : null,
      carbsG: Math.round(d.carbsG),
      rapid: Math.round(d.rapid * 10) / 10,
      basal: Math.round(d.basal * 10) / 10,
    }));

  const hourPattern = Array.from({ length: 24 }, (_, hour) => {
    const sel = readings.filter((r) => tehranHour(new Date(r.atMs).toISOString()) === hour);
    return {
      hour, count: sel.length,
      avg: sel.length ? Math.round(sel.reduce((a, r) => a + r.value, 0) / sel.length) : null,
    };
  });
  const weekdayPattern = WEEKDAYS_FA.map((day, i) => {
    const sel = readings.filter((r) => {
      const key = tehranDayKey(new Date(r.atMs).toISOString());
      const [y = 2026, m = 1, d = 1] = key.split("-").map(Number);
      const utcDay = new Date(Date.UTC(y, m - 1, d)).getUTCDay();
      return (utcDay + 1) % 7 === i;
    });
    return {
      day, count: sel.length,
      avg: sel.length ? Math.round(sel.reduce((a, r) => a + r.value, 0) / sel.length) : null,
    };
  });

  const allReadings = extractReadings(entries);
  const fpEpisodes: RangeStats["fatProtein"]["episodes"] = [];
  let fpHigh = 0; let fpUnknown = 0; let fpTipDone = 0;
  const usedLate = new Set<string>();
  const highMeals: ReportEntry[] = [];
  for (const e of inRange) {
    if (e.kind !== "meal" || !EATEN.has(e.status)) continue;
    const fp = (e.payload.fatProtein && typeof e.payload.fatProtein === "object")
      ? e.payload.fatProtein as Record<string, unknown> : null;
    const ctx = (e.payload.snackContext && typeof e.payload.snackContext === "object")
      ? e.payload.snackContext as Record<string, unknown> : {};
    const high = fp?.high === true || ctx.highFatProtein === true;
    const unknown = fp ? (num(fp.unknownCount) ?? 0) > 0 : false;
    if (unknown) fpUnknown += 1;
    if (!high) continue;
    fpHigh += 1;
    if ((num(fp?.tipDoneCount) ?? 0) > 0) fpTipDone += 1;
    highMeals.push(e);
  }
  /* A late reading is single-use, and meals with a known start
     glucose claim it first so the rise denominator stays honest. */
  const lateByMeal = new Map<string, Reading | null>();
  const claimLate = (e: ReportEntry) => {
    const atMs = new Date(e.occurredAt).getTime();
    const candidates = allReadings.filter((r) => r.entryId !== e.id
      && !usedLate.has(`${String(r.entryId)}:${r.atMs}`)
      && r.atMs >= atMs + 180 * 60000 && r.atMs <= atMs + 300 * 60000);
    const late = candidates.find((r) => r.label === "دیررس بعد غذای چرب")
      ?? candidates[0] ?? null;
    if (late) usedLate.add(`${String(late.entryId)}:${late.atMs}`);
    lateByMeal.set(String(e.id), late);
  };
  highMeals.filter((e) => num(e.payload.glucose) !== null).forEach(claimLate);
  highMeals.filter((e) => num(e.payload.glucose) === null).forEach(claimLate);
  for (const e of highMeals) {
    const fp = (e.payload.fatProtein && typeof e.payload.fatProtein === "object")
      ? e.payload.fatProtein as Record<string, unknown> : null;
    const tipDone = (num(fp?.tipDoneCount) ?? 0) > 0;
    const atMs = new Date(e.occurredAt).getTime();
    const late = lateByMeal.get(String(e.id)) ?? null;
    const start = num(e.payload.glucose);
    const itemsFa = Array.isArray(e.payload.items)
      ? (e.payload.items as Record<string, unknown>[])
        .map((it) => str(it?.description) || str(it?.name)).filter(Boolean).join("؛ ")
      : "";
    fpEpisodes.push({
      atIso: e.occurredAt, meal: mealFa(str(e.payload.meal)), itemsFa,
      fatG: fp ? num(fp.knownFatG) : null,
      proteinG: fp ? num(fp.knownProteinG) : null,
      level: fp && typeof fp.level === "string" ? fp.level : "high",
      tipDone, startGlucose: start,
      lateGlucose: late?.value ?? null,
      lateMinutes: late ? Math.round((late.atMs - atMs) / 60000) : null,
      lateRise: late && start !== null ? late.value - start : null,
      lateHigh: !!late && start !== null && late.value > 180 && late.value - start >= 30,
    });
  }
  const fpChecked = fpEpisodes.filter((ep) => ep.lateGlucose !== null);
  const fpRises = fpEpisodes.filter((ep) => ep.lateRise !== null);
  const fatProteinStats: RangeStats["fatProtein"] = {
    highMeals: fpHigh, unknownMeals: fpUnknown,
    lateChecked: fpChecked.length,
    lateHigh: fpChecked.filter((ep) => ep.lateHigh).length,
    avgLateRise: fpRises.length
      ? Math.round(fpRises.reduce((a, ep) => a + (ep.lateRise ?? 0), 0) / fpRises.length)
      : null,
    tipDoneMeals: fpTipDone,
    episodes: fpEpisodes,
  };

  const daysWithReadings = daily.filter((d) => d.count > 0).length;
  const spanDays = readings.length >= 2
    ? (readings[readings.length - 1]!.atMs - readings[0]!.atMs) / 86400000 : 0;
  const coveragePct = Math.min(100, Math.round((daysWithReadings / days) * 100));
  return {
    fromMs, toMs, days, readings,
    avg, median,
    min: values.length ? Math.min(...values) : null,
    max: values.length ? Math.max(...values) : null,
    inRangePct: inRangePct ?? null,
    belowPct: belowPct ?? null,
    abovePct: abovePct ?? null,
    hypoEvents: inRange.filter((e) => e.kind === "hypo").length,
    lowReadings: values.filter((v) => v < opts.hypoThreshold).length,
    ketoneHighs: values.filter((v) => v >= opts.ketoneThreshold).length,
    inRangeCount: bandCounts[2] ?? 0,
    below54Count: bandCounts[0] ?? 0,
    above250Count: bandCounts[4] ?? 0,
    below54Pct: bandPcts[0] ?? null,
    above250Pct: bandPcts[4] ?? null,
    bands,
    ketoneResults: ketoneResults.sort((a, b) => a.atIso.localeCompare(b.atIso)),
    sickDays: sickDaySet.size,
    sickDayDates: [...sickDaySet].sort(),
    pendingMeals, notInjectedMeals, unknownCarbsMeals,
    unverifiedCount: inRangeAll.filter(
      (e) => e.payload.unverifiedImport === true).length,
    labelAvg,
    totalCarbsG: Math.round(totalCarbsG),
    rapidUnits: Math.round(rapidUnits * 10) / 10,
    basalUnits: Math.round(basalUnits * 10) / 10,
    mealsCount, snacksCount, daily, hourPattern, weekdayPattern,
    coverage: {
      daysWithReadings, daysTotal: days,
      pct: coveragePct,
      perDay: Math.round((values.length / days) * 10) / 10,
    },
    /* eAG estimate only with enough, spread-out, recent-enough data:
       30 fingersticks from two months ago inside a 90-day range must
       not produce an HbA1c (coverage gate). */
    hba1cEstimate: avg !== null && values.length >= 30 && spanDays >= 14
      && coveragePct >= 50
      ? Math.round(((avg + 46.7) / 28.7) * 10) / 10 : null,
    fatProtein: fatProteinStats,
  };
}

/* ---------- raw exports ---------- */
export function entriesCsv(entries: ReportEntry[]): string {
  const esc = (v: string | number) => {
    const s = String(v);
    return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  const kindFa: Record<string, string> = {
    glucose: "قند", meal: "غذا و انسولین", basal: "انسولین پایه",
    hypo: "افت قند", note: "یادداشت",
  };
  const rows = [...entries]
    .sort((a, b) => a.occurredAt.localeCompare(b.occurredAt))
    .map((e) => {
      const items = Array.isArray(e.payload.items)
        ? (e.payload.items as Record<string, unknown>[])
          .map((it) => str(it?.description) || str(it?.name)).filter(Boolean).join("؛ ")
        : "";
      const fu = num(e.payload.foodUnits);
      const fp = (e.payload.fatProtein && typeof e.payload.fatProtein === "object")
        ? e.payload.fatProtein as Record<string, unknown> : null;
      const hypoReadings = e.kind === "hypo" && Array.isArray(e.payload.readings)
        ? (e.payload.readings as Record<string, unknown>[])
            .map((r) => num(r?.glucose)).filter((g) => g !== null)
        : [];
      const hypoStart = hypoReadings[0] ?? null;
      const contextOnly = e.kind === "meal"
        && (e.payload.glucoseContextOnly === true
          || (num(e.payload.glucoseAgeMinutes) ?? 0) > 0);
      const eaten = e.kind !== "meal" || EATEN.has(e.status);
      const flags: string[] = [];
      if (e.kind === "meal" && e.status === "pending") flags.push("تأییدنشده (pending)؛ در مجموع‌ها نیست");
      if (e.kind === "meal" && e.status === "not_injected") flags.push("تزریق‌نشده؛ در مجموع‌ها نیست");
      if (contextOnly) flags.push("قند قبلی (context-only)؛ تست تازه نیست");
      if (e.payload.hasUnknownCarbs === true) flags.push("کربوهیدرات نامعلوم دارد؛ مجموع کامل نیست");
      if (e.payload.unverifiedImport === true) flags.push("وارداتی تأییدنشده؛ در آمار نیست");
      const symptoms = Array.isArray(e.payload.symptoms)
        ? (e.payload.symptoms as unknown[]).map(String) : [];
      const note = [str(e.payload.note),
        hypoReadings.length > 1
          ? `تست‌های افت: ${hypoReadings.join(" ← ")}` : "",
        contextOnly && typeof e.payload.glucoseMeasuredAt === "string"
          ? `قند ${num(e.payload.glucose) ?? ""} ساعت ${tehranTimeFa(e.payload.glucoseMeasuredAt)} اندازه‌گیری شده بود` : "",
        !eaten && fu !== null ? `کربوهیدرات ثبت‌شده ${Math.round(fu * 15)} گرم (تأییدنشده)` : "",
      ].filter(Boolean).join("؛ ");
      const injectedUnits = e.kind === "basal" ? (num(e.payload.units) ?? "")
        : e.status === "injected"
          ? (num(e.payload.actualUnits) ?? num(e.payload.finalUnits) ?? "") : "";
      const suggestedUnits = e.kind === "meal" && e.status !== "injected"
        ? (num(e.payload.finalUnits) ?? "") : "";
      return [
        formatJalali(e.occurredAt),
        tehranDayKey(e.occurredAt),
        tehranTimeFa(e.occurredAt),
        kindFa[e.kind] ?? e.kind,
        str(e.payload.label) || (e.kind === "meal" ? mealFa(str(e.payload.meal)) : ""),
        contextOnly ? "" : (num(e.payload.glucose) ?? hypoStart ?? num(e.payload.finalGlucose) ?? ""),
        e.kind === "hypo" ? (num(e.payload.finalGlucose)
          ?? hypoReadings[hypoReadings.length - 1] ?? "") : "",
        eaten && fu !== null ? Math.round(fu * 15 * 10) / 10 : "",
        eaten ? (fu ?? "") : "",
        injectedUnits,
        suggestedUnits,
        e.status,
        items,
        fp ? (num(fp.knownFatG) ?? "") : "",
        fp ? (num(fp.knownProteinG) ?? "") : "",
        fp && typeof fp.level === "string" ? fp.level : "",
        fp && (num(fp.tipDoneCount) ?? 0) > 0 ? "انجام شد" : "",
        str(e.payload.ketoneResult)
          ? ketoneResultFa(str(e.payload.ketoneResult)) : "",
        e.payload.sickDay === true || symptoms.length > 0
          ? ["بیمار", ...symptoms].join("؛ ") : "",
        flags.join("؛ "),
        note,
      ].map(esc).join(",");
    });
  return "﻿" + [
    "تاریخ شمسی,تاریخ میلادی,ساعت تهران,نوع,برچسب/وعده,قند,قند پایان افت,کربوهیدرات گرم,واحد غذا,انسولین تزریق‌شده واحد,انسولین پیشنهادشده واحد,وضعیت,غذاها,چربی گرم,پروتئین گرم,سطح اثر دیررس,پیشنهاد عملی,نتیجه کتون,بیماری/علامت‌ها,پرچم‌ها,یادداشت",
    ...rows,
  ].join("\n");
}
