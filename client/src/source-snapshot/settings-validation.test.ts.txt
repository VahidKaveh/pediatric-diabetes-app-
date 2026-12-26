import { describe, expect, test } from "bun:test";
import {
  parseDecimalInput, validateSettingsFields,
} from "./settings-validation";

const valid = () => ({
  basalUnits: 21, basalTime: "11:00",
  coefficients: { breakfast: 1.2, lunch: 1.2, dinner: 1.2, snack: 1.2 },
  useFixedCoefficient: true, fixedCoefficient: 1.2,
  correctionCoefficient: null, threshold: 150, correctionDivisor: 100,
  roundingStep: 1, penStepBasal: 1,
  hypoThreshold: 70, hypoTreatment: "برنامه پزشک", hypoMinutes: 15, duplicateHours: 3,
  twoHourMinutes: 120, ketoneThreshold: 250,
  bedtimeTime: "22:00", nightCheckTime: "03:00",
  snackRule: {
    maxFoodUnits: 1.5, insulinDurationHours: 4, glucoseMin: 90,
    glucoseMax: 180, minMinutesSinceRapid: 60,
  },
  fatProtein: { lateCheckMinutes: 210, extraInsulinUnits: 0 },
  alarms: {
    repeatMinutes: 15,
    fasting: { enabled: true, time: "07:30" },
    beforeLunch: { enabled: true, time: "12:30" },
    beforeSnack: { enabled: true, time: "16:30" },
    beforeDinner: { enabled: true, time: "19:00" },
    bedtime: { enabled: true, time: "22:00" },
    night: { enabled: false, time: "03:00" },
  },
  supplies: {
    rapidPens: 2, basalPens: 1, strips: 50, needles: 50,
    lowStrips: 20, lowNeedles: 20,
  },
});

describe("decimal input as typed on a Persian phone", () => {
  test("dot, Persian separator, comma and Persian/Arabic digits parse", () => {
    expect(parseDecimalInput("1.2")).toBe(1.2);
    expect(parseDecimalInput("۱٫۲")).toBe(1.2);
    expect(parseDecimalInput("1,2")).toBe(1.2);
    expect(parseDecimalInput("۱,۲")).toBe(1.2);
    expect(parseDecimalInput("١٫٢")).toBe(1.2);
    expect(parseDecimalInput("۱۲")).toBe(12);
    expect(parseDecimalInput(".5")).toBe(0.5);
    expect(parseDecimalInput(" 2.5 ")).toBe(2.5);
  });
  test("empty or unreadable text is null, never zero", () => {
    expect(parseDecimalInput("")).toBeNull();
    expect(parseDecimalInput("٫")).toBeNull();
    expect(parseDecimalInput("1.2.3")).toBeNull();
    expect(parseDecimalInput("abc")).toBeNull();
  });
});

describe("settings field validation names the exact field", () => {
  test("the doctor order as entered today is valid", () => {
    expect(validateSettingsFields(valid())).toEqual([]);
  });

  test("fixed mode: per-meal zeros are ignored, fixed zero is named", () => {
    const s = valid();
    s.coefficients = { breakfast: 0, lunch: 0, dinner: 0, snack: 0 };
    expect(validateSettingsFields(s)).toEqual([]);
    s.fixedCoefficient = 0;
    const errors = validateSettingsFields(s);
    expect(errors.map((e) => e.field)).toEqual(["fixedCoefficient"]);
    expect(errors[0]?.messageFa).toContain("ضریب ثابت همه وعده‌ها");
    expect(errors[0]?.messageFa).toContain("الان ۰");
    expect(errors[0]?.messageFa).toContain("حداکثر ۵");
  });

  test("per-meal mode: each bad coefficient is named separately", () => {
    const s = valid();
    s.useFixedCoefficient = false;
    s.coefficients = { breakfast: 1.2, lunch: 0, dinner: 6, snack: 1.2 };
    const errors = validateSettingsFields(s);
    expect(errors.map((e) => e.field)).toEqual(
      ["coefficient-lunch", "coefficient-dinner"]);
    expect(errors[0]?.messageFa).toContain("ضریب ناهار");
    expect(errors[1]?.messageFa).toContain("ضریب شام");
    expect(errors[1]?.messageFa).toContain("الان ۶");
  });

  /* Every numeric settings field: break it, expect exactly its own
     precise error (field id + Persian label + current value + range). */
  const cases: [string, (s: ReturnType<typeof valid>) => void, string][] = [
    ["basalUnits", (s) => { s.basalUnits = 0; }, "مقدار پایه"],
    ["basalUnits", (s) => { s.basalUnits = 101; }, "مقدار پایه"],
    ["basalTime", (s) => { s.basalTime = "25:00"; }, "ساعت پایه"],
    ["correctionCoefficient", (s) => {
      (s as Record<string, unknown>).correctionCoefficient = 9;
    }, "ضریب اصلاحی جدا"],
    ["threshold", (s) => { s.threshold = 20; }, "مرز اصلاحی"],
    ["correctionDivisor", (s) => { s.correctionDivisor = 0; }, "مخرج فرمول"],
    ["roundingStep", (s) => { s.roundingStep = 0; }, "گام قلم انسولین سریع"],
    ["penStepBasal", (s) => { s.penStepBasal = 9; }, "گام قلم انسولین پایه"],
    ["snackMaxFoodUnits", (s) => { s.snackRule.maxFoodUnits = 6; }, "حداکثر واحد غذا"],
    ["snackInsulinDurationHours", (s) => {
      s.snackRule.insulinDurationHours = 0.5;
    }, "مدت اثر انسولین"],
    ["snackGlucoseMin", (s) => { s.snackRule.glucoseMin = 10; }, "کمترین قند میان‌وعده"],
    ["snackGlucoseMax", (s) => { s.snackRule.glucoseMax = 500; }, "بیشترین قند میان‌وعده"],
    ["snackMinMinutes", (s) => {
      s.snackRule.minMinutesSinceRapid = 30.5;
    }, "کمترین فاصله از تزریق"],
    ["fatLateCheckMinutes", (s) => {
      s.fatProtein.lateCheckMinutes = 120;
    }, "اندازه‌گیری دیررس"],
    ["fatExtraInsulinUnits", (s) => {
      s.fatProtein.extraInsulinUnits = 6;
    }, "انسولین اضافه اثر دیررس"],
    ["hypoThreshold", (s) => { s.hypoThreshold = 130; }, "حد افت قند"],
    ["hypoMinutes", (s) => { s.hypoMinutes = 2; }, "تست دوباره افت"],
    ["duplicateHours", (s) => { s.duplicateHours = 20; }, "دوز تکراری"],
    ["twoHourMinutes", (s) => { s.twoHourMinutes = 10; }, "دو ساعت بعد غذا"],
    ["ketoneThreshold", (s) => { s.ketoneThreshold = 100; }, "هشدار کتون"],
    ["bedtimeTime", (s) => { s.bedtimeTime = ""; }, "ساعت قبل خواب"],
    ["nightCheckTime", (s) => { s.nightCheckTime = "3:00"; }, "ساعت چک شب"],
    ["alarmRepeatMinutes", (s) => { s.alarms.repeatMinutes = 0; }, "تکرار آلارم"],
    ["alarm-fasting", (s) => { s.alarms.fasting.time = "99:99"; }, "آلارم قند ناشتا"],
    ["suppliesRapidPens", (s) => { s.supplies.rapidPens = -1; }, "قلم انسولین سریع"],
    ["suppliesBasalPens", (s) => { s.supplies.basalPens = 101; }, "قلم انسولین پایه"],
    ["suppliesStrips", (s) => { s.supplies.strips = 10001; }, "نوار قند"],
    ["suppliesNeedles", (s) => { s.supplies.needles = 1.5; }, "سوزن قلم"],
    ["suppliesLowStrips", (s) => { s.supplies.lowStrips = 1001; }, "کم‌شدن نوار"],
    ["suppliesLowNeedles", (s) => { s.supplies.lowNeedles = -5; }, "کم‌شدن سوزن"],
  ];
  for (const [field, mutate, labelPart] of cases) {
    test(`field ${field} (${labelPart}) reports itself precisely`, () => {
      const s = valid();
      mutate(s);
      const errors = validateSettingsFields(s);
      const mine = errors.filter((e) => e.field === field);
      expect(mine.length).toBe(1);
      expect(mine[0]?.messageFa).toContain(labelPart);
      expect(mine[0]?.messageFa.length).toBeGreaterThan(20);
    });
  }

  test("snack glucose max must exceed min, said plainly", () => {
    const s = valid();
    s.snackRule.glucoseMin = 180;
    s.snackRule.glucoseMax = 180;
    const errors = validateSettingsFields(s);
    expect(errors.some((e) => e.field === "snackGlucoseMax"
      && e.messageFa.includes("بیشتر باشد"))).toBe(true);
  });

  test("several errors are all listed at once", () => {
    const s = valid();
    s.basalUnits = 0;
    s.fixedCoefficient = 0;
    s.threshold = 20;
    s.hypoThreshold = 130;
    expect(validateSettingsFields(s).map((e) => e.field)).toEqual(
      ["basalUnits", "fixedCoefficient", "threshold", "hypoThreshold"]);
  });

  test("child name is optional, editable text with a precise limit", () => {
    const empty = valid() as unknown as Record<string, unknown>;
    empty.childName = "";
    expect(validateSettingsFields(empty)).toEqual([]);
    empty.childName = "نام نمونه";
    expect(validateSettingsFields(empty)).toEqual([]);
    empty.childName = "ا".repeat(41);
    const errors = validateSettingsFields(empty);
    expect(errors.map((e) => e.field)).toEqual(["childName"]);
    expect(errors[0]?.messageFa).toContain("نام کودک");
    expect(errors[0]?.messageFa).toContain("۴۰ حرف");
  });

  test("missing numbers read as empty, never as zero", () => {
    const s = valid() as unknown as Record<string, unknown>;
    delete s.basalUnits;
    const errors = validateSettingsFields(s);
    expect(errors[0]?.field).toBe("basalUnits");
    expect(errors[0]?.messageFa).toContain("خالی یا خوانا نیست");
  });
});

describe("1.8.17 night consistency validation", () => {
  test("half-on night combo is a save error; consistent passes", () => {
    const half = {
      ...valid(), nightCheckEnabled: true,
      reminders: { basal: true, beforeMeal: true, twoHour: true, bedtime: true, night: false },
    };
    expect(validateSettingsFields(half).map((e) => e.field))
      .toContain("nightCheckEnabled");
    const splitTime = {
      ...valid(), nightCheckEnabled: true, nightCheckTime: "01:30",
      reminders: { basal: true, beforeMeal: true, twoHour: true, bedtime: true, night: true },
      alarms: { ...valid().alarms, night: { enabled: true, time: "03:00" } },
    };
    expect(validateSettingsFields(splitTime).map((e) => e.field))
      .toContain("nightCheckEnabled");
    const ok = {
      ...valid(), nightCheckEnabled: true, nightCheckTime: "01:30",
      reminders: { basal: true, beforeMeal: true, twoHour: true, bedtime: true, night: true },
      alarms: { ...valid().alarms, night: { enabled: true, time: "01:30" } },
      ketonePersistenceMinutes: 120,
    };
    expect(validateSettingsFields(ok)).toEqual([]);
  });
});
