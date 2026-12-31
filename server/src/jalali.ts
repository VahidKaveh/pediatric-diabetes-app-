/* Jalali (Persian) calendar: validation, conversion and age.
 * Birthdate is stored as "YYYY-MM-DD" Jalali in settings (manager
 * entered, never hard-coded); age is always derived, never typed. */

export interface JalaliDate { year: number; month: number; day: number }

export const JALALI_MONTHS_FA = [
  "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
  "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
];

const div = (a: number, b: number) => Math.trunc(a / b);
const mod = (a: number, b: number) => a - div(a, b) * b;

/* Leap-year breaks table (jalaali algorithm, arithmetic calendar). */
const BREAKS = [-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210,
  1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178];

function jalCal(jy: number): { leap: number; gy: number; march: number } {
  const bl = BREAKS.length;
  const gy = jy + 621;
  let leapJ = -14;
  let jp = BREAKS[0]!;
  let jump = 0;
  for (let i = 1; i < bl; i++) {
    const jm = BREAKS[i]!;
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

export function isJalaliLeap(year: number): boolean {
  return jalCal(year).leap === 0;
}

export function jalaliMonthDays(year: number, month: number): number {
  if (month <= 6) return 31;
  if (month <= 11) return 30;
  return isJalaliLeap(year) ? 30 : 29;
}

export function isValidJalali(d: JalaliDate): boolean {
  return Number.isInteger(d.year) && Number.isInteger(d.month)
    && Number.isInteger(d.day)
    && d.year >= 1300 && d.year <= 1450
    && d.month >= 1 && d.month <= 12
    && d.day >= 1 && d.day <= jalaliMonthDays(d.year, d.month);
}

export function parseJalali(s: string | null | undefined): JalaliDate | null {
  if (!s) return null;
  /* test48: same grammar as Android — Persian/Arabic digits and
     "/" separators parse identically on both sides. */
  const latin = s
    .replace(/[۰-۹]/g, (d) => String("۰۱۲۳۴۵۶۷۸۹".indexOf(d)))
    .replace(/[٠-٩]/g, (d) => String("٠١٢٣٤٥٦٧٨٩".indexOf(d)));
  const m = latin.trim().match(/^(\d{4})[-/](\d{1,2})[-/](\d{1,2})$/);
  if (!m) return null;
  const d = { year: Number(m[1]), month: Number(m[2]), day: Number(m[3]) };
  return isValidJalali(d) ? d : null;
}

export function formatJalali(d: JalaliDate): string {
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.year}-${pad(d.month)}-${pad(d.day)}`;
}

/** Jalali -> Gregorian ISO date (YYYY-MM-DD). */
export function jalaliToGregorian(d: JalaliDate): string {
  const { gy, march } = jalCal(d.year);
  const dayOfYear = (d.month - 1) * 31 - div(d.month, 7) * (d.month - 7)
    + d.day - 1;
  const base = Date.UTC(gy, 2, march) + dayOfYear * 86400000;
  return new Date(base).toISOString().slice(0, 10);
}

/** Exact age at `now`: whole years + remaining months. */
export function ageFromJalali(
  birth: JalaliDate, now: Date,
): { years: number; months: number; totalMonths: number } | null {
  /* test48: age boundary is the Tehran Jalali day, not UTC — a
     birthday must flip at Tehran midnight like the phone. */
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Tehran", year: "numeric", month: "2-digit",
    day: "2-digit",
  }).formatToParts(now);
  const get = (x: string) => parts.find((p) => p.type === x)?.value ?? "";
  const today = gregorianToJalali(
    `${get("year")}-${get("month")}-${get("day")}`);
  if (!today) return null;
  let years = today.year - birth.year;
  let months = today.month - birth.month;
  if (today.day < birth.day) months -= 1;
  if (months < 0) { years -= 1; months += 12; }
  if (years < 0) return null;
  return { years, months, totalMonths: years * 12 + months };
}

export function ageFa(
  birthdateJalali: string | null | undefined, now: Date,
): string | null {
  const birth = parseJalali(birthdateJalali);
  if (!birth) return null;
  const age = ageFromJalali(birth, now);
  if (!age) return null;
  const fa = (n: number) => String(n).replace(/[0-9]/g,
    (c) => "۰۱۲۳۴۵۶۷۸۹"[Number(c)] ?? c);
  if (age.years === 0) return `${fa(age.months)} ماهه`;
  return age.months === 0
    ? `${fa(age.years)} ساله`
    : `${fa(age.years)} سال و ${fa(age.months)} ماهه`;
}

/** ISPAD age band for target guidance text (doctor order overrides). */
export function ageBandFa(
  birthdateJalali: string | null | undefined, now: Date,
): string | null {
  const birth = parseJalali(birthdateJalali);
  if (!birth) return null;
  const age = ageFromJalali(birth, now);
  if (!age) return null;
  if (age.years < 6) return "زیر ۶ سال";
  if (age.years < 13) return "۶ تا ۱۲ سال";
  if (age.years < 18) return "نوجوان";
  return "بزرگسال";
}

/** Gregorian ISO date (YYYY-MM-DD) -> Jalali. Storage stays ISO;
 *  every visible date in the app is Jalali. */
export function gregorianToJalali(isoDate: string): JalaliDate | null {
  const m = isoDate.trim().match(/^(\d{4})-(\d{2})-(\d{2})/);
  if (!m) return null;
  const gy = Number(m[1]), gm = Number(m[2]), gd = Number(m[3]);
  const g2d = (y: number, mo: number, d: number): number => {
    let j = div((y + div(mo - 8, 6) + 100100) * 1461, 4)
      + div(153 * mod(mo + 9, 12) + 2, 5) + d - 34840408;
    j = j - div(div(y + 100100 + div(mo - 8, 6), 100) * 3, 4) + 752;
    return j;
  };
  const jdn = g2d(gy, gm, gd);
  let jy = gy - 621;
  const r = jalCal(jy);
  const jdn1f = g2d(r.gy, 3, r.march);
  let k = jdn - jdn1f;
  if (k >= 0) {
    if (k <= 185) return { year: jy, month: 1 + div(k, 31), day: mod(k, 31) + 1 };
    k -= 186;
  } else {
    jy -= 1;
    k += 179;
    if (r.leap === 1) k += 1;
  }
  return { year: jy, month: 7 + div(k, 30), day: mod(k, 30) + 1 };
}

const FA_WEEKDAYS = ["یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه"];
const faDigitsJ = (n: number) => String(n).replace(/[0-9]/g,
  (c) => "۰۱۲۳۴۵۶۷۸۹"[Number(c)] ?? c);

/** «شنبه، ۵ دی ۱۴۰۵» for an instant, formatted manually from the
    Jalali conversion — toLocaleDateString fa-IR renders reversed
    («۱۴۰۵ دی ۵, شنبه») in some WebViews (audit C-20). Tehran day. */
export function formatJalaliDayFa(iso: string, withYear = true): string {
  const ms = new Date(iso).getTime();
  if (!Number.isFinite(ms)) return "";
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Tehran", year: "numeric", month: "2-digit", day: "2-digit",
  }).formatToParts(new Date(ms));
  const get = (x: string) => parts.find((p) => p.type === x)?.value ?? "";
  const j = gregorianToJalali(`${get("year")}-${get("month")}-${get("day")}`);
  if (!j) return "";
  const weekday = FA_WEEKDAYS[new Date(
    `${get("year")}-${get("month")}-${get("day")}T12:00:00Z`).getUTCDay()] ?? "";
  const base = `${weekday}، ${faDigitsJ(j.day)} ${JALALI_MONTHS_FA[j.month - 1]}`;
  return withYear ? `${base} ${faDigitsJ(j.year)}` : base;
}
