/* Precise settings validation (identical mirror: server/src/settings-validation.ts).
 * Every error names the exact field, its current value, the correct
 * range and what to do, in plain Persian; a generic "one of the numbers
 * is wrong" message left the manager hunting through the whole form
 * (2026-12-25 phone report). Ranges mirror the server settings schema
 * and the offline validator. */

import { jalaliToGregorian, parseJalali } from "./jalali";

export interface SettingsFieldError {
  /** Stable field id; the settings screen renders `field-<id>` anchors. */
  field: string;
  labelFa: string;
  messageFa: string;
}

type Rec = Record<string, unknown>;
const rec = (v: unknown): Rec =>
  (v && typeof v === "object" && !Array.isArray(v) ? v as Rec : {});
const num = (v: unknown): number | null =>
  (typeof v === "number" && Number.isFinite(v) ? v : null);

const FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹";
export function faValue(n: number): string {
  const s = Number.isInteger(n) ? String(n) : String(Math.round(n * 1000) / 1000);
  return s.replace(/[0-9]/g, (d) => FA_DIGITS[Number(d)] ?? d).replace(".", "٫");
}

/** Decimal input as typed on a Persian phone: Latin/Persian/Arabic
 *  digits and ".", "٫" or "," as the decimal separator all parse.
 *  Returns null for empty/unreadable text so the field can keep the
 *  typed text (e.g. "۱٫" while the next digit is coming). */
export function parseDecimalInput(s: string): number | null {
  /* test48: shared grammar with Android — ٬ only in valid
     thousands grouping; «۱٬۵» is rejected on both sides. */
  const trimmed = s.trim();
  if (trimmed.includes("٬")) {
    if (!/^-?[0-9۰-۹٠-٩]{1,3}(٬[0-9۰-۹٠-٩]{3})+([٫.,][0-9۰-۹٠-٩]+)?$/
      .test(trimmed)) return null;
  }
  const norm = s.replace(/٬/g, "")
    .replace(/[۰-۹]/g, (d) => String(FA_DIGITS.indexOf(d)))
    .replace(/[٠-٩]/g, (d) => String("٠١٢٣٤٥٦٧٨٩".indexOf(d)))
    .replace(/[٫,]/g, ".")
    .trim();
  if (!norm || !/^-?\d*\.?\d*$/.test(norm) || norm === "."
    || norm === "-" || norm.startsWith(".") || norm.endsWith(".")
    || norm.startsWith("-.")) {
    return null;
  }
  const n = Number(norm);
  return Number.isFinite(n) ? n : null;
}

interface RangeOpts { integer?: boolean; exclusiveMin?: boolean }

export function validateSettingsFields(raw: unknown): SettingsFieldError[] {
  const s = rec(raw);
  const errors: SettingsFieldError[] = [];
  if (typeof s.hypoTreatment !== "string" || s.hypoTreatment.trim().length < 2) {
    errors.push({
      field: "hypoTreatment", labelFa: "متن درمان افت",
      messageFa: "«متن درمان افت» خالی است؛ برنامه پزشک برای افت قند را بنویس تا هنگام افت، قدم اول خالی نباشد.",
    });
  }
  const range = (
    field: string, labelFa: string, value: unknown,
    min: number, max: number, opts: RangeOpts = {},
  ) => {
    const n = num(value);
    const rangeFa = opts.exclusiveMin
      ? `بیشتر از ${faValue(min)} و حداکثر ${faValue(max)}`
      : `بین ${faValue(min)} تا ${faValue(max)}`;
    if (n === null) {
      errors.push({
        field, labelFa,
        messageFa: `«${labelFa}» خالی یا خوانا نیست؛ یک عدد ${rangeFa} وارد کن.`,
      });
      return;
    }
    if (opts.integer && !Number.isInteger(n)) {
      errors.push({
        field, labelFa,
        messageFa: `«${labelFa}» الان ${faValue(n)} است و باید عدد صحیح ${rangeFa} باشد؛ اعشارش را بردار.`,
      });
      return;
    }
    const below = opts.exclusiveMin ? n <= min : n < min;
    if (below || n > max) {
      errors.push({
        field, labelFa,
        messageFa: `«${labelFa}» الان ${faValue(n)} است؛ باید ${rangeFa} باشد. عدد درستِ دستور پزشک را وارد کن.`,
      });
    }
  };
  const time = (field: string, labelFa: string, value: unknown) => {
    if (typeof value !== "string" || !/^([01]\d|2[0-3]):[0-5]\d$/.test(value)) {
      errors.push({
        field, labelFa,
        messageFa: `«${labelFa}» الان «${typeof value === "string" && value ? value : "خالی"}» است؛ ساعت را به شکل ۱۱:۰۰ وارد کن.`,
      });
    }
  };

  if (s.childName !== undefined
    && (typeof s.childName !== "string" || s.childName.trim().length > 40)) {
    errors.push({
      field: "childName", labelFa: "نام کودک",
      messageFa: "«نام کودک» باید حداکثر ۴۰ حرف باشد؛ نام کوتاه‌تری بنویس یا خالی بگذار تا برنامه «کودک» بگوید.",
    });
  }
  if (s.childBirthdateJalali !== undefined
    && s.childBirthdateJalali !== "") {
    const birth = typeof s.childBirthdateJalali === "string"
      ? parseJalali(s.childBirthdateJalali) : null;
    if (!birth) {
      errors.push({
        field: "childBirthdateJalali", labelFa: "تاریخ تولد",
        messageFa: "«تاریخ تولد» درست نیست؛ روز، ماه و سال شمسی را کامل وارد کن، مثلاً ۲۸ اردیبهشت ۱۳۹۳. اسفند در سال غیرکبیسه ۲۹ روز دارد.",
      });
    } else {
      /* Future birthdate rejected against the Tehran day. */
      const parts = new Intl.DateTimeFormat("en-CA", {
        timeZone: "Asia/Tehran", year: "numeric", month: "2-digit",
        day: "2-digit",
      }).formatToParts(new Date());
      const get = (x: string) =>
        parts.find((p) => p.type === x)?.value ?? "";
      const todayIso = `${get("year")}-${get("month")}-${get("day")}`;
      if (jalaliToGregorian(birth) > todayIso) {
        errors.push({
          field: "childBirthdateJalali", labelFa: "تاریخ تولد",
          messageFa: "«تاریخ تولد» در آینده است؛ سال تولد را دوباره چک کن.",
        });
      }
    }
  }
  if (s.askContactName !== undefined
    && (typeof s.askContactName !== "string" || s.askContactName.trim().length > 40)) {
    errors.push({
      field: "askContactName", labelFa: "اسم در پیام «از … بپرس»",
      messageFa: "«اسم در پیام از بپرس» باید حداکثر ۴۰ حرف باشد؛ اسم کوتاه‌تری بنویس یا خالی بگذار.",
    });
  }

  /* 0 = clinician order not entered yet (same as Android); it is
     never dosable, the basal flow blocks on it. */
  if (s.basalUnits !== 0) {
    range("basalUnits", "مقدار پایه (واحد)", s.basalUnits, 0.5, 100);
  }
  time("basalTime", "ساعت پایه", s.basalTime);

  const coeff = rec(s.coefficients);
  if (s.useFixedCoefficient === true) {
    range("fixedCoefficient", "ضریب ثابت همه وعده‌ها", s.fixedCoefficient, 0, 5,
      { exclusiveMin: true });
  } else {
    range("coefficient-breakfast", "ضریب صبحانه", coeff.breakfast, 0, 5,
      { exclusiveMin: true });
    range("coefficient-lunch", "ضریب ناهار", coeff.lunch, 0, 5,
      { exclusiveMin: true });
    range("coefficient-dinner", "ضریب شام", coeff.dinner, 0, 5,
      { exclusiveMin: true });
    range("coefficient-snack", "ضریب میان‌وعده", coeff.snack, 0, 5,
      { exclusiveMin: true });
  }
  if (s.correctionCoefficient !== null && s.correctionCoefficient !== undefined) {
    range("correctionCoefficient", "ضریب اصلاحی جدا", s.correctionCoefficient,
      0, 5, { exclusiveMin: true });
  }
  range("threshold", "مرز اصلاحی", s.threshold, 50, 400);
  range("correctionDivisor", "مخرج فرمول اصلاحی", s.correctionDivisor, 10, 1000);
  range("roundingStep", "کمترین گام قلم انسولین سریع", s.roundingStep, 0.1, 5);
  if (s.penStepBasal !== undefined) {
    range("penStepBasal", "کمترین گام قلم انسولین پایه", s.penStepBasal, 0.1, 5);
    const basal = num(s.basalUnits);
    const basalStep = num(s.penStepBasal);
    if (basal !== null && basalStep !== null && basalStep > 0
      && Math.abs(basal / basalStep - Math.round(basal / basalStep)) > 0.001) {
      errors.push({
        field: "basalUnits", labelFa: "مقدار پایه (واحد)",
        messageFa: `«مقدار پایه» الان ${faValue(basal)} واحد است و با گام قلم پایه (${faValue(basalStep)} واحد) قابل زدن نیست؛ عدد را مضرب گام قلم وارد کن، نه هر عددی.`,
      });
    }
  }

  const rule = rec(s.snackRule);
  range("snackMaxFoodUnits", "حداکثر واحد غذا",
    rule.maxFoodUnits, 0, 2);
  range("snackInsulinDurationHours", "مدت اثر انسولین (ساعت)",
    rule.insulinDurationHours, 1, 6);
  range("snackGlucoseMin", "کمترین قند میان‌وعده", rule.glucoseMin, 40, 150);
  range("snackGlucoseMax", "بیشترین قند میان‌وعده", rule.glucoseMax, 80, 250);
  const gMin = num(rule.glucoseMin);
  const gMax = num(rule.glucoseMax);
  if (gMin !== null && gMax !== null && gMax <= gMin) {
    errors.push({
      field: "snackGlucoseMax", labelFa: "بیشترین قند میان‌وعده",
      messageFa: `«بیشترین قند میان‌وعده» الان ${faValue(gMax)} است و باید از «کمترین قند میان‌وعده» (${faValue(gMin)}) بیشتر باشد.`,
    });
  }
  range("snackMinMinutes", "کمترین فاصله از تزریق (دقیقه)",
    rule.minMinutesSinceRapid, 0, 360, { integer: true });

  const fp = rec(s.fatProtein);
  if (Object.keys(fp).length > 0) {
    range("fatLateCheckMinutes", "دقیقه تا اندازه‌گیری دیررس",
      fp.lateCheckMinutes, 180, 300, { integer: true });
    range("fatExtraInsulinUnits", "انسولین اضافه اثر دیررس (واحد)",
      fp.extraInsulinUnits, 0, 5);
    if (fp.doseAdjustmentEnabled === true
      && fp.doctorConfirmed !== true) {
      errors.push({
        field: "fatDoseAdjustment", labelFa: "انسولین اضافه اثر دیررس",
        messageFa: "انسولین اضافه غذای چرب فقط با تأیید پزشک ذخیره می‌شود؛ تیک تأیید پزشک را بزن یا انسولین اضافه را خاموش کن.",
      });
    }
    if (fp.doseAdjustmentEnabled === true && fp.enabled !== true) {
      errors.push({
        field: "fatDoseAdjustment", labelFa: "انسولین اضافه اثر دیررس",
        messageFa: "اثر دیررس خاموش است ولی انسولین اضافه‌اش روشن مانده؛ اول اثر دیررس رو روشن کن یا انسولین اضافه رو خاموش کن.",
      });
    }
    const extra = num(fp.extraInsulinUnits);
    const step = num(s.roundingStep);
    if (extra !== null && step !== null && step > 0 && extra > 0
      && Math.abs(extra / step - Math.round(extra / step)) > 0.001) {
      errors.push({
        field: "fatExtraInsulinUnits", labelFa: "انسولین اضافه اثر دیررس (واحد)",
        messageFa: `«انسولین اضافه اثر دیررس» الان ${faValue(extra)} است و با گام قلم (${faValue(step)} واحد) قابل زدن نیست؛ مضربی از گام قلم وارد کن.`,
      });
    }
  }

  range("hypoThreshold", "حد افت قند", s.hypoThreshold, 40, 120);
  {
    const thr = num(s.threshold);
    const hypoThr = num(s.hypoThreshold);
    if (thr !== null && hypoThr !== null && thr >= 50
      && hypoThr <= 120 && thr <= hypoThr) {
      errors.push({
        field: "threshold", labelFa: "مرز اصلاحی",
        messageFa: `«مرز اصلاحی» الان ${faValue(thr)} است و باید از «حد افت قند» (${faValue(hypoThr)}) بیشتر باشد؛ وگرنه یک قند هم افت حساب می‌شود هم اصلاحی می‌گیرد.`,
      });
    }
  }
  range("hypoMinutes", "دقیقه تا تست دوباره افت", s.hypoMinutes, 5, 60,
    { integer: true });
  range("duplicateHours", "بازه هشدار دوز تکراری (ساعت)", s.duplicateHours,
    0.5, 12);
  range("twoHourMinutes", "دقیقه تا تست دو ساعت بعد غذا", s.twoHourMinutes,
    30, 360, { integer: true });
  range("ketoneThreshold", "آستانه هشدار کتون (قند)", s.ketoneThreshold,
    140, 600, { integer: true });
  if (s.ketonePersistenceMinutes !== undefined) {
    range("ketonePersistenceMinutes", "دقیقه ماندگاری قند بالا برای تست کتون",
      s.ketonePersistenceMinutes, 30, 360, { integer: true });
  }
  time("bedtimeTime", "ساعت قبل خواب", s.bedtimeTime);
  time("nightCheckTime", "ساعت چک شب", s.nightCheckTime);
  /* One doctor night-check toggle drives reminder + alarm + time;
     a half-on combo must never save (2026-12-26 night defect). */
  {
    const enabled = s.nightCheckEnabled === true;
    const reminders = rec(s.reminders);
    const alarmsRec = rec(s.alarms);
    const nightAlarm = rec(alarmsRec.night);
    const inconsistent = (reminders.night === true) !== enabled
      || (nightAlarm.enabled === true) !== enabled
      || (typeof nightAlarm.time === "string"
        && typeof s.nightCheckTime === "string"
        && nightAlarm.time !== s.nightCheckTime);
    if (inconsistent) {
      errors.push({
        field: "nightCheckEnabled", labelFa: "چک شب طبق برنامه پزشک",
        messageFa: "«چک شب» نیمه‌روشن است؛ برنامه پزشک، یادآوری و آلارم شب باید هر سه با هم روشن یا هر سه خاموش باشند و ساعت آلارم با ساعت چک شب یکی باشد. تیک «چک شب طبق برنامه پزشک» را خاموش و روشن کن تا هر سه یکی شوند، بعد ذخیره کن.",
      });
    }
  }

  const alarms = rec(s.alarms);
  if (Object.keys(alarms).length > 0) {
    range("alarmRepeatMinutes", "تکرار آلارم عقب‌افتاده (دقیقه)",
      alarms.repeatMinutes, 1, 120, { integer: true });
    const alarmLabels: [string, string][] = [
      ["fasting", "ساعت آلارم قند ناشتا"],
      ["beforeLunch", "ساعت آلارم قند قبل ناهار"],
      ["beforeSnack", "ساعت آلارم قند قبل میان‌وعده"],
      ["beforeDinner", "ساعت آلارم قند قبل شام"],
      ["bedtime", "ساعت آلارم قند قبل خواب"],
      ["night", "ساعت آلارم قند ۳ بامداد"],
    ];
    for (const [key, labelFa] of alarmLabels) {
      const slot = rec(alarms[key]);
      if (Object.keys(slot).length > 0) time(`alarm-${key}`, labelFa, slot.time);
    }
  }

  const supplies = rec(s.supplies);
  if (Object.keys(supplies).length > 0) {
    range("suppliesRapidPens", "قلم انسولین سریع (عدد)", supplies.rapidPens,
      0, 100, { integer: true });
    range("suppliesBasalPens", "قلم انسولین پایه (عدد)", supplies.basalPens,
      0, 100, { integer: true });
    range("suppliesStrips", "نوار قند (عدد)", supplies.strips, 0, 10000,
      { integer: true });
    range("suppliesNeedles", "سوزن قلم (عدد)", supplies.needles, 0, 10000,
      { integer: true });
    range("suppliesLowStrips", "هشدار کم‌شدن نوار (زیر این عدد)",
      supplies.lowStrips, 0, 1000, { integer: true });
    range("suppliesLowNeedles", "هشدار کم‌شدن سوزن (زیر این عدد)",
      supplies.lowNeedles, 0, 1000, { integer: true });
  }

  if (s.exactThresholdBehavior === "up"
    && s.exactThresholdDoctorConfirmed !== true) {
    errors.push({
      field: "exactThresholdBehavior", labelFa: "گرد کردن در قند دقیقاً روی مرز",
      messageFa: "گرد کردن رو به بالا در قند دقیقاً روی مرز فقط با تأیید پزشک ذخیره می‌شود؛ تا آن وقت رفتار دستور فعلی رو به پایین است.",
    });
  }
  const learning = rec(s.learning);
  if (learning.applyToDose === true && learning.enabled !== true) {
    errors.push({
      field: "learningApplyToDose", labelFa: "اعمال یادگیری روی دوز",
      messageFa: "یادگیری خاموش است ولی «اعمال روی دوز» روشن مانده؛ اول یادگیری را روشن کن یا اعمال روی دوز را خاموش کن.",
    });
  }
  if (learning.applyToDose === true && learning.doctorConfirmed !== true) {
    errors.push({
      field: "learningApplyToDose", labelFa: "اعمال یادگیری روی دوز",
      messageFa: "اعمال یادگیری روی دوز فقط با تأیید پزشک ذخیره می‌شود؛ تا آن وقت یادگیری فقط پیشنهاد نشان می‌دهد و دوز را عوض نمی‌کند.",
    });
  }

  return errors;
}
