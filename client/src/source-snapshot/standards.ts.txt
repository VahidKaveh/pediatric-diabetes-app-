/* ISPAD/ADA pediatric type-1 standards helpers. Doctor-regimen text in
 * settings always overrides these general plans; nothing here changes a
 * prescribed dose by itself. */
export interface StandardsSettings {
  hypoThreshold?: number;
  hypoMinutes?: number;
  ketoneThreshold?: number;
  childWeightKg?: number | null;
  glucagonDoseFa?: string;
  glucagonExpiryDate?: string;
  sickDayPlanFa?: string;
  exercisePlanFa?: string;
  bedtimePlanFa?: string;
}
/** ISPAD hypoglycemia: ~0.3 g/kg fast glucose (cap 15 g), recheck 15 min.
 *  Without a manager-entered weight, ADA 15 g rule is shown. */
export function hypoTreatmentGrams(weightKg?: number | null): number {
  if (!weightKg || !(weightKg > 0)) return 15;
  return Math.min(15, Math.max(5, Math.round(weightKg * 0.3)));
}
const faN = (n: number) => String(n).replace(/[0-9]/g,
  (d) => "۰۱۲۳۴۵۶۷۸۹"[Number(d)] ?? d);
export function hypoPlanFa(s: StandardsSettings, doctorText?: string): string {
  if (doctorText?.trim()) return doctorText.trim();
  const g = hypoTreatmentGrams(s.childWeightKg);
  const mins = s.hypoMinutes ?? 15;
  const hypo = s.hypoThreshold ?? 70;
  return `${faN(g)} گرم قند سریع بده (حدود ${faN(g * 10)} میلی‌لیتر آبمیوه معمولی)، ${faN(mins)} دقیقه صبر کن و دوباره تست بگیر. اگر هنوز زیر ${faN(hypo)} بود، همین قدم را تکرار کن.`;
}
export function glucagonWarningFa(s: StandardsSettings, todayIso: string): string | null {
  if (!s.glucagonDoseFa?.trim()) return "دوز گلوکاگون در تنظیمات ثبت نشده؛ از دکتر بپرس و اینجا بنویس.";
  if (s.glucagonExpiryDate && s.glucagonExpiryDate < todayIso.slice(0, 10))
    return "تاریخ گلوکاگون گذشته است؛ همین امروز جایگزین بگیر و با دکتر چک کن.";
  return null;
}
export type KetoneResult = "negative" | "trace" | "small" | "moderate" | "large";
export const KETONE_LABELS: Record<KetoneResult, string> = {
  negative: "منفی", trace: "ناچیز", small: "کم (+)", moderate: "متوسط (++)", large: "زیاد (+++)",
};
export function ketoneAdviceFa(k: KetoneResult, sick: boolean, s: StandardsSettings): string {
  const plan = s.sickDayPlanFa?.trim();
  if (k === "large")
    return `کتون زیاد است. منتظر نمان؛ همین حالا اورژانس. انسولین پایه را قطع نکن.${plan ? ` برنامه پزشک: ${plan}` : ""}`;
  if (k === "moderate")
    return `کتون متوسط است. همین حالا با پزشک یا تیم درمان تماس بگیر و دستور بگیر؛ مایعات جرعه‌جرعه بده و انسولین پایه را قطع نکن.${plan ? ` برنامه پزشک: ${plan}` : ""}`;
  if (plan && sick) return plan;
  if (k === "small")
    return "کتون کم دیده شد. مایعات بده، انسولین را قطع نکن، ۲ ساعت دیگر دوباره تست کن. اگر بالا رفت با پزشک تماس بگیر.";
  if (k === "trace")
    return sick
      ? "کتون ناچیز است؛ در بیماری قند هر ۱ تا ۲ ساعت و کتون هر ۲ تا ۴ ساعت چک شود. انسولین پایه را قطع نکن."
      : "کتون ناچیز است؛ قند و حالش را زیر نظر بگیر.";
  return sick
    ? "کتون منفی است؛ در بیماری هر ۱ تا ۲ ساعت قند را چک کن و مایعات بده. انسولین پایه را قطع نکن."
    : "کتون منفی است؛ طبق برنامه معمول ادامه بده.";
}
/** Sick-day repeat check: ISPAD glucose+ketone every 1–2 h while ill. */
export const SICK_RECHECK_MINUTES = 90;
export function exercisePlanFa(glucose: number | null, s: StandardsSettings): string {
  if (s.exercisePlanFa?.trim()) return s.exercisePlanFa.trim();
  if (glucose === null) return "قبل ورزش قند را بگیر؛ خوراکی درمانی همراهش باشد. حین و بعد ورزش هم تست بگیر؛ افت می‌تواند شب بعد از ورزش بیاید.";
  const hypo = s.hypoThreshold ?? 70;
  if (glucose < hypo) return `قند زیر ${faN(hypo)} است: اول افت را درمان کن، ورزش را تا بالا آمدن قند عقب بینداز.`;
  if (glucose < hypo + 20) return "قند پایینِ نزدیک افت است: قبل ورزش خوراکی کربوهیدراتی طبق برنامه دکتر بده و دوباره تست بگیر.";
  const ket = s.ketoneThreshold ?? 250;
  if (glucose > ket) return `قند بالای ${faN(ket)} است: اول کتون را چک کن؛ با کتون متوسط/زیاد ورزش نکند و با دکتر تماس بگیر.`;
  return "قند برای شروع ورزش در بازه قابل قبول است؛ خوراکی درمانی همراهش باشد و حین/بعد ورزش و قبل خواب تست بگیر.";
}
export function bedtimePlanFa(glucose: number | null, s: StandardsSettings): string {
  if (s.bedtimePlanFa?.trim()) return s.bedtimePlanFa.trim();
  if (glucose === null) return "قبل خواب قند را بگیر.";
  const hypo = s.hypoThreshold ?? 70;
  if (glucose < hypo) return `قند زیر ${faN(hypo)} است: اول افت را درمان کن و دوباره تست بگیر؛ بدون بالا آمدن قند نخوابد.`;
  if (glucose < hypo + 20) return "قند قبل خواب پایین است: میان‌وعده قبل خواب فقط طبق برنامه دکتر؛ اگر برنامه‌ای نوشته نشده از دکتر بپرس و شب تست بگیر.";
  if (glucose <= 150) return "قند قبل خواب در بازه معمول است؛ طبق برنامه معمول بخوابد.";
  return "قند قبل خواب بالاست؛ اصلاحی فقط طبق دستور پزشک و کتون را در آستانه تنظیمات چک کن.";
}
/** Sum active insulin from ALL recent rapid doses (quadratic fade). */
export function activeInsulinSum(
  doses: { units: number; atIso: string }[], entryIso: string,
  durationHours: number, trust = 1,
): { active: number; minutesSinceLast: number | null } {
  const t = new Date(entryIso).getTime();
  let active = 0; let last: number | null = null;
  for (const d of doses) {
    const mins = (t - new Date(d.atIso).getTime()) / 60000;
    if (!Number.isFinite(mins) || mins < 0 || !(d.units > 0)) continue;
    if (last === null || mins < last) last = mins;
    const tau = mins / (durationHours * 60);
    if (tau < 1) active += d.units * (1 - tau) * (1 - tau);
  }
  return { active: active * Math.min(1.15, Math.max(0.65, trust)), minutesSinceLast: last };
}
