import { useEffect, useMemo, useRef, useState } from "react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { SafeAreaTopScrim } from "@hatch/space-sdk/client";
import { actionFields } from "@hatch/space-sdk/fields" with { type: "macro" };
import type { Actions } from "../../server/src/actions";
import { api, type ApiResponse } from "./api";
import { localApi } from "./local-db";
import {
  canPromptInstall, classifySyncError, DEFAULT_SYNC_ENDPOINT, disconnectSync, exitNativeApp,
  bootRecoveryMode, getApiEndpointOverride, getApiToken, loadApiToken,
  hasNativeAlarms, hasSecureTokenStorage, installPwaSupport, isLocalMode,
  isNativeShell, isStandalone, loadSyncStatus, nativeExactAlarmState,
  onInstallAvailability, onNativeBack, openNativeExactAlarmSettings,
  nativeNotificationState, notifyNativeNow, scheduleNativeTestAlarm,
  pairWithSyncServer, promptInstall, requestNativeAlarmPermission,
  revokeSyncDevice,
  saveApiConfig, saveSyncStatus,
  nativeCheckAlarmIds, syncNativeAlarms, type NativeAlarmItem,
} from "./platform";
import { downloadTextFile } from "./source-package";
import { DEFAULT_SNACK_RULE } from "./snack-rule";
import { calculateDose } from "./dose-engine";
import { bedtimePlanFa, exercisePlanFa, glucagonWarningFa, hypoPlanFa, KETONE_LABELS, ketoneAdviceFa, type KetoneResult } from "./standards";
import { assessGlucoseAge, lastMeasuredReading } from "./glucose-age";
import { snackFlowMessageFa, snackFlowState } from "./snack-flow";
import { decideNextStep, smartGlucoseLabel, smartMealDefault } from "./next-step";
import { decideBedtimeCheck, type BedtimeDecision } from "./bedtime-check";
import {
  ageBandFa, ageFa, formatJalaliDayFa, gregorianToJalali, JALALI_MONTHS_FA,
  parseJalali,
} from "./jalali";
import { DateTimePickerFa, FaSelect, JalaliDatePickerFa, TimePickerFa } from "./fa-pickers";
import { verifyPinWithTimeout } from "./pin-unlock";
import {
  ALARM_MERGE_WINDOW_MINUTES, checkAlarms, DEFAULT_ALARMS, dueAlarms,
  nativeCheckRepeatCount, nativeCheckRepeatTimes,
  upcomingAlarms, upcomingDailyAlarms,
  type AlarmSettings,
} from "./alarms";
import {
  computeLearning, DEFAULT_LEARNING, predictEndGlucose, predictLateGlucose,
  snackBiasUnits, type LearningState,
} from "./learning";
import {
  DEFAULT_FAT_PROTEIN, bedtimeFatProteinAdvice,
  summarizeFatProtein, type FatProteinSettings, type FatProteinSummary,
} from "./fat-protein";
import { ReportsView } from "./reports";
import { NumericInput } from "./numeric-input";
import {
  TEHRAN_TZ, entryTimeError, isoToTehranWall, resolveEntryIso,
  tehranDayKeyOf, tehranNowWall, tehranParts, tehranWallToIso,
} from "./tehran-time";
import { foodSearchRank, frequentFoods, normalizeFa } from "./food-search";
import {
  FOOD_PAGE_SIZE, effectiveFoodUnits, foodAmountInfo, nextShowCount,
  selectedEffectiveFoodUnits, visibleFoodPage,
} from "./food-list";
import {
  firstPageSignature, hasMorePages, mergeServerEntries, nextPageOffset,
  shouldResetOlderPages,
} from "./entry-pagination";
import {
  loadLocalUnknowns, mergeUnknownFoods, saveLocalUnknowns,
  unknownMigrationCandidates, type LocalUnknownFood, type UnknownFood,
} from "./unknown-foods";
import { BACKUP_APP_ID, STORAGE_KEYS, isBackupAppId } from "./storage-keys";
import { normalizeSettingsLocal, readLocalLogForMerge } from "./local-db";
import {
  parseDecimalInput, validateSettingsFields, type SettingsFieldError,
} from "./settings-validation";
import {
  decideKetone, ketoneAgeNoteFa, KETONE_SYMPTOM_LABELS,
  type KetoneDecision, type KetoneSymptom,
} from "./ketone-guidance";
import {
  nightStatusFa, syncNightSettings, withNightCheck, withNightCheckTime,
} from "./night-settings";
import { fillingSnackSuggestions } from "./snack-suggestions";
import { ageFromJalali } from "./jalali";

import foodBankRaw from "./food-bank.json";

const FIELDS = actionFields<typeof Actions>();

/* ---------- types ---------- */
type State = ApiResponse<typeof api, "getState">;
type Settings = State["settings"];
type Entry = State["entries"][number];
type MealKey = "breakfast" | "lunch" | "dinner" | "snack";
type View = "home" | "glucose" | "meal" | "log" | "learn" | "settings" | "report" | "reports" | "night" | "hypo" | "emergency";

interface FoodItem {
  id: string; name_fa: string; category_fa: string;
  reference: { label_fa: string; grams: number | null; milliliters: number | null };
  carbs_g: { typical: number; min: number; max: number; approximate: boolean };
  food_units: { typical: number; range_from_carbs: [number, number] };
  confidence_fa: string; uncertainty_note_fa: string; family_rule: boolean;
  fat_protein?: {
    fat_g: { typical: number; min: number; max: number; approximate: boolean; level: string };
    protein_g: { typical: number; min: number; max: number; approximate: boolean; level: string };
    late_effect_level: "low" | "moderate" | "high" | "unknown";
    tip_fa: string | null;
    tip_fat_reduction: number; tip_protein_reduction: number;
    note_fa: string;
  };
  labelFatG?: number | null; labelProteinG?: number | null;
  /* Family-added label foods only: how to type an eaten amount, and the
     label numbers behind the calculation, shown in the log. */
  amountUnitFa?: string; amountPerRef?: number; labelInfoFa?: string;
  customKey?: string;
  labelCarbsG?: number; labelAmount?: number; labelUnit?: LabelUnit;
  zeroCarbsConfirmed?: boolean;
}
type LabelUnit = "gram" | "ml" | "piece" | "glass" | "package" | "spoon";
interface CustomFood {
  clientKey: string; name: string;
  labelCarbsG: number;
  labelFatG?: number | null; labelProteinG?: number | null;
  labelAmount: number; labelUnit: LabelUnit;
  zeroConfirmed?: boolean;
}
const LABEL_UNITS: { key: LabelUnit; fa: string }[] = [
  { key: "gram", fa: "گرم" }, { key: "ml", fa: "میلی‌لیتر" },
  { key: "piece", fa: "عدد" }, { key: "glass", fa: "لیوان" },
  { key: "package", fa: "بسته" }, { key: "spoon", fa: "قاشق" },
];
function labelUnitFa(u: LabelUnit): string {
  return LABEL_UNITS.find((x) => x.key === u)?.fa ?? u;
}
/* One food unit = 15 g carbohydrate, the hospital-table rule used everywhere. */
const CARBS_PER_FOOD_UNIT = 15;
function customToFoodItem(c: CustomFood): FoodItem {
  const unitFa = labelUnitFa(c.labelUnit);
  const units = c.labelCarbsG / CARBS_PER_FOOD_UNIT;
  return {
    id: `custom:${c.clientKey}`,
    name_fa: c.name,
    category_fa: "خوراکی‌های من",
    reference: {
      label_fa: `${faNum(c.labelAmount, 2)} ${unitFa}`,
      grams: c.labelUnit === "gram" ? c.labelAmount : null,
      milliliters: c.labelUnit === "ml" ? c.labelAmount : null,
    },
    carbs_g: { typical: c.labelCarbsG, min: c.labelCarbsG, max: c.labelCarbsG, approximate: false },
    food_units: { typical: units, range_from_carbs: [units, units] },
    confidence_fa: "از روی برچسب خود خوراکی",
    uncertainty_note_fa: `از روی برچسب: ${faNum(c.labelCarbsG, 1)} گرم کربوهیدرات کل در ${faNum(c.labelAmount, 2)} ${unitFa}.`,
    family_rule: false,
    amountUnitFa: unitFa,
    amountPerRef: c.labelAmount,
    labelCarbsG: c.labelCarbsG, labelFatG: c.labelFatG ?? null,
    labelProteinG: c.labelProteinG ?? null,
    labelAmount: c.labelAmount, labelUnit: c.labelUnit,
    zeroCarbsConfirmed: c.zeroConfirmed === true,
    labelInfoFa: `برچسب: ${faNum(c.labelCarbsG, 1)} گرم کربوهیدرات کل در ${faNum(c.labelAmount, 2)} ${unitFa}`,
    customKey: c.clientKey,
  };
}
interface FoodBank {
  title_fa: string; checked_date: string; item_count: number;
  family_rules_fa: string[]; notes_fa: string[]; categories_fa: string[];
  sources: { id: string; title_fa: string; url: string }[];
  items: FoodItem[];
}
const FOOD_BANK = foodBankRaw as unknown as FoodBank;
const FOODS = FOOD_BANK.items;
const foodById = new Map(FOODS.map((f) => [f.id, f]));

interface SelectedFood {
  foodId: string; factor: number;
  /* A food whose label has no total carbohydrate: recorded as unknown and
     never counted as zero. Its amount is kept only for the log. */
  unknownName?: string; unknownEaten?: number; unknownUnitFa?: string;
  /* Unknown-carb food: fat/protein grams for the eaten amount when the
     label prints them; null/absent = unknown, never zero. */
  fatG?: number | null; proteinG?: number | null;
  /* Family tapped «انجام شد» on this food's practical tip. */
  tipDone?: boolean;
}

/** Delayed fat/protein summary for the current selection, rebuilt the
 *  same way the server/local validator rebuilds it. */
function selectedFatProteinSummary(
  selected: SelectedFood[],
  byId: Map<string, FoodItem>,
  settings: FatProteinSettings,
  manualHigh: boolean,
): FatProteinSummary {
  return summarizeFatProtein(selected.map((sel) => {
    const food = byId.get(sel.foodId);
    if (sel.unknownName) {
      return {
        name: sel.unknownName, factor: 1,
        fatPerReferenceG: sel.fatG ?? null,
        proteinPerReferenceG: sel.proteinG ?? null,
      };
    }
    if (food?.customKey) {
      return {
        name: food.name_fa, factor: sel.factor,
        fatPerReferenceG: food.labelFatG ?? null,
        proteinPerReferenceG: food.labelProteinG ?? null,
      };
    }
    return {
      name: food?.name_fa, factor: sel.factor,
      fatPerReferenceG: food?.fat_protein?.fat_g.typical ?? null,
      proteinPerReferenceG: food?.fat_protein?.protein_g.typical ?? null,
      tipFa: food?.fat_protein?.tip_fa ?? null,
      tipDone: sel.tipDone === true,
      tipFatReduction: food?.fat_protein?.tip_fat_reduction ?? 0,
      tipProteinReduction: food?.fat_protein?.tip_protein_reduction ?? 0,
    };
  }), settings, manualHigh);
}

const MEAL_LABELS: Record<MealKey, string> = {
  breakfast: "صبحانه", lunch: "ناهار", dinner: "شام", snack: "میان‌وعده",
};
const GLUCOSE_LABELS = [
  "ناشتا / قبل صبحانه", "قبل ناهار", "قبل میان‌وعده", "قبل شام",
  "دو ساعت بعد غذا", "دیررس بعد غذای چرب", "قبل خواب", "۳ بامداد", "دیگر",
];

/* ---------- number helpers ---------- */
const FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹";
export function faNum(n: number, decimals = 0): string {
  const fixed = n.toFixed(decimals);
  const s = decimals > 0 ? fixed.replace(/\.?0+$/, "") : fixed;
  const clean = s === "-0" || s === "" ? "0" : s;
  return clean.replace(/[0-9]/g, (d) => FA_DIGITS[Number(d)] ?? d).replace(".", "٫");
}
function faText(s: string): string {
  return s.replace(/[0-9]/g, (d) => FA_DIGITS[Number(d)] ?? d);
}
/** The child's display name is manager-entered settings data, never a
 *  hard-coded personal name. Empty settings read simply as «کودک». */
function childNameFa(settings?: { childName?: string } | null): string {
  return settings?.childName?.trim() || "کودک";
}

/** C9/D12: the real coefficient order — fixed value, or all four
 *  meal values — plus correction divisor. Never one meal's number
 *  presented as the whole order. */
function coefficientSummaryFa(s: Settings): string {
  const coeff = s.useFixedCoefficient
    ? `ضریب غذا برای همه وعده‌ها ${faNum(s.fixedCoefficient, 2)}`
    : `ضریب صبحانه ${faNum(s.coefficients.breakfast, 2)}، ناهار ${faNum(s.coefficients.lunch, 2)}، شام ${faNum(s.coefficients.dinner, 2)}، میان‌وعده ${faNum(s.coefficients.snack, 2)}`;
  const corr = s.correctionCoefficient !== null
    && s.correctionCoefficient !== undefined
    ? `؛ ضریب اصلاحی جدا ${faNum(s.correctionCoefficient, 2)}` : "";
  return `${coeff}${corr}؛ اصلاحی بالای ${faNum(s.threshold)} با مخرج ${faNum(s.correctionDivisor)}`;
}
function withChildName(
  text: string, settings?: { childName?: string } | null,
): string {
  return text.replaceAll("{{child}}", childNameFa(settings));
}
/* Decimal parsing (dot, Persian separator, comma, Persian/Arabic
   digits) lives in settings-validation.ts and is unit-tested there. */
const parseNumInput = parseDecimalInput;
/* All clock logic is Asia/Tehran, never the phone/computer timezone
   (tehran-time.ts): display, day grouping, meal suggestion, reminders
   and manual entry alike. Invalid manual dates are refused there. */
function fmtTime(iso: string): string {
  return faText(new Date(iso).toLocaleTimeString("fa-IR", {
    hour: "2-digit", minute: "2-digit", timeZone: TEHRAN_TZ,
  }));
}
function fmtDay(iso: string): string {
  return formatJalaliDayFa(iso);
}
function dayKey(d: Date): string { return tehranDayKeyOf(d); }
function mealFromClock(d = new Date()): MealKey {
  const t = tehranParts(d);
  const mins = t.hour * 60 + t.minute;
  if (mins >= 5 * 60 && mins < 10 * 60 + 30) return "breakfast";
  if (mins >= 10 * 60 + 30 && mins < 15 * 60) return "lunch";
  // Afternoon is snack time; dinner starts in the evening. Guessing dinner
  // at 16:00 used to record afternoon snacks under the wrong meal.
  if (mins >= 15 * 60 && mins < 18 * 60 + 30) return "snack";
  // Late dinner (until 01:00) is still dinner, not a snack: the snack
  // coefficient/rule must not be guessed for a main meal at 23:30.
  if (mins >= 18 * 60 + 30 || mins < 5 * 60) return "dinner";
  return "snack";
}
function glucoseLabelFromClock(s: Settings, d = new Date()): string {
  const t = tehranParts(d);
  const mins = t.hour * 60 + t.minute;
  void s;
  if (t.hour >= 2 && t.hour < 5) return "۳ بامداد";
  if (mins >= 5 * 60 && mins < 10 * 60 + 30) return "ناشتا / قبل صبحانه";
  if (mins >= 10 * 60 + 30 && mins < 15 * 60) return "قبل ناهار";
  if (mins >= 15 * 60 && mins < 18 * 60 + 30) return "قبل میان‌وعده";
  if (mins >= 18 * 60 + 30 && mins < 21 * 60 + 30) return "قبل شام";
  if (t.hour < 2) return "دیگر";
  return "قبل خواب";
}
function timeToMinutes(t: string): number {
  const [h = 0, m = 0] = t.split(":").map(Number);
  return h * 60 + m;
}


/* Food search ranking lives in food-search.ts (unit-tested against the
   real bank: «شیر» first, Arabic ي/ك, ZWNJ, اوریو). */

/* Dose calculation lives in dose-engine.ts (identical server copy is
   authoritative); the UI only renders its one-line decision. */

/* ---------- education cards (plain Persian, no dose instructions) ---------- */
const EDUCATION: { id: string; title: string; body: string }[] = [
  { id: "not-your-fault", title: "تقصیر شما نیست", body: "دیابت نوع ۱ به‌خاطر شیرینی خوردن یا کوتاهی پدر و مادر نیست. بدن {{child}} انسولین نمی‌سازد و ما با انسولین کمکش می‌کنیم. شما دارید کار درستی می‌کنید که هر روز کنارش هستید." },
  { id: "hypo-basics", title: "افت قند یعنی چه؟", body: "اگر قند زیر ۷۰ شد، یعنی قند پایین است. نشانه‌اش می‌تواند لرزش، عرق، گرسنگی، تپش قلب یا بی‌حوصلگی باشد. قدم‌ها در دکمه «افت قند» همین اپ هست؛ همان‌ها را یکی‌یکی انجام بده." },
  { id: "night", title: "شب‌ها", body: "ترس از افت شبانه برای همه پدر و مادرها هست. برنامه چک شب را فقط دکتر مشخص می‌کند؛ اپ خودش برنامه نمی‌سازد. خوراکی درمانی را کنار تخت {{child}} بگذار تا نیمه‌شب دنبالش نگردی." },
  { id: "food-units", title: "واحد غذا یعنی چه؟", body: "هر واحد غذا حدود ۱۵ گرم کربوهیدرات است. مثلاً ۵ قاشق برنج پخته یعنی ۱ واحد غذا و ۳۰ گرم نان هم ۱ واحد غذاست. اپ خودش واحدها را جمع می‌زند؛ تو فقط مقدار غذا را انتخاب کن." },
  { id: "label-carbs", title: "خوراکی تازه از روی برچسب", body: "اگر خوراکی در لیست اپ نیست، در قدم انتخاب غذا دکمه «از روی برچسب بسته اضافه کن» را بزن. نبودن کربوهیدرات روی برچسب یعنی نامشخص، نه صفر: برچسب چراغ‌راهنمای ایرانی معمولاً فقط انرژی، قند، چربی، نمک و اسید چرب ترانس را نشان می‌دهد و کربوهیدرات کل ممکن است نوشته نشده باشد. مثلاً روی شیر کم‌چرب قند ۰ نوشته، ولی شیر لاکتوز دارد؛ روی بیسکویت کرم‌دار هم ممکن است فقط قند و چربی باشد. پشت بسته را نگاه کن؛ اگر جدول کامل و کربوهیدرات کل هست، همان عدد و مقدارش را وارد کن، مثلاً ۱۲ گرم در یک لیوان یا ۲۶ گرم در بسته ۴۰ گرمی. اگر کربوهیدرات کل نیست، خوراکی مشابه را از بانک انتخاب کن، یا با علامت نامشخص ثبتش کن و عکس برچسب را برای پرسیدن از تیم درمان نگه دار. صفر فقط وقتی است که صریحاً «کربوهیدرات کل: ۰» نوشته باشد." },
  { id: "bread-weight", title: "نان را با وزن حساب کن", body: "نان حجیم با برش دستی هر بار یک اندازه دارد؛ کف دست برایش دقیق نیست. ترازوی آشپزخانه را دم دست بگذار: هر ۳۰ گرم نان، ۱ واحد غذاست." },
  { id: "free-foods", title: "غذاهایی که واحد ندارند", body: "گوشت، مرغ، ماهی، تخم‌مرغ، پنیر معمولی، سبزی و گوجه در مقدار معمول واحد غذا حساب نمی‌شوند. {{child}} لازم نیست از غذای خانواده جدا شود؛ فقط بخش واحدداری غذا شمرده می‌شود. این غذاها در اپ هم هست و می‌توانی انتخابشان کنی تا در دفتر ثبت شوند؛ در مقدار معمول واحدشان صفر است؛ اگر از این غذاها خیلی زیاد خورده شود (جمع کربوهیدرات اضافه‌شان از حدود ۷ گرم بیشتر شود) همان اضافه در حساب می‌آید." },
  { id: "school", title: "مدرسه", body: "معلم و مراقب مدرسه باید بدانند {{child}} دیابت دارد، نشانه افت قند چیست و خوراکی درمانی کجاست. یک برگه ساده برای مدرسه آماده کن و شماره تماس خودت را رویش بنویس." },
  { id: "honeymoon", title: "ماه عسل", body: "در هفته‌های اول ممکن است بدن {{child}} هنوز کمی انسولین بسازد و نیازش کمتر شود. این موقتی است و نشانه خوب شدن کامل نیست. اگر عددها عوض شدند، به تیم درمان خبر بده؛ خودت ضریب را عوض نکن." },
  { id: "illness", title: "وقتی {{child}} بیمار است", body: "در بیماری، انسولین پایه را خودت حذف نکن. قند و کتون را طبق برنامه دکتر بیشتر چک کن. تهوع، دل‌درد، نفس تند، خواب‌آلودگی شدید یا بوی کتون یعنی مراجعه فوری." },
  { id: "ketone", title: "کتون چیست؟", body: "وقتی قند بالا می‌ماند یا {{child}} بیمار است، بدن ماده‌ای به نام کتون می‌سازد که خطرناک است. اگر قند به آستانه‌ای رسید که دکتر گفته (در تنظیمات مدیر نوشته شده) یا {{child}} بیمار است، طبق برنامه دکتر کتون ادرار را بررسی کن." },
  { id: "exercise", title: "بازی و ورزش", body: "بازی و ورزش برای {{child}} خوب است. فعالیت می‌تواند قند را پایین بیاورد، حتی چند ساعت بعد. خوراکی درمانی همیشه همراهش باشد و برنامه ورزش را با دکتر هماهنگ کن." },
  { id: "party", title: "مهمانی و خوراکی", body: "{{child}} می‌تواند در مهمانی مثل بقیه باشد. قبلش قند را بگیر، مقدار خوراکی را حدودی انتخاب کن و در اپ ثبت کن. لازم نیست از همه‌چیز محروم شود." },
  { id: "sharing", title: "تقسیم کار پدر و مادر", body: "این کار یک‌نفره نیست. هر دو نفر دفتر را ببینید تا معلوم باشد آخرین انسولین را چه کسی و کی زده است. نوبت شب را تقسیم کنید تا هر دو نفر خواب داشته باشند." },
  { id: "eyes", title: "تاری دید روزهای اول", body: "در روزهای اول، با پایین آمدن قند، دید {{child}} ممکن است موقتاً تار شود و عینکش مناسب نباشد. تا قند ثابت نشده شماره عینک را عوض نکنید و موضوع را به دکتر بگویید." },
  { id: "injection-sites", title: "جای تزریق", body: "جای تزریق را هر بار عوض کن تا پوست سفت و گره‌دار نشود؛ گره باعث می‌شود انسولین درست جذب نشود. اگر جایی سفت شد، مدتی آنجا نزن و به دکتر بگو." },
  { id: "school-snack", title: "میان‌وعده مدرسه و جشن", body: "برای مدرسه و جشن، میان‌وعده را از قبل معلوم کنید: قند قبل میان‌وعده، خوراکی مشخص با واحد معلوم، و خوراکی درمانی همیشه همراه {{child}}. در اپ، میان‌وعده را همان‌جا ثبت کنید تا تصمیم «بزنیم یا نزنیم» با سابقه تزریق قبلی روشن شود. معلم و میزبان باید نشانه افت قند و جای خوراکی درمانی را بدانند." },
  { id: "fat-protein-late", title: "غذای چرب قند را دیر بالا می‌برد", body: "پیتزا، کباب چرب، کیک خامه‌ای، آجیل زیاد و تن ماهی روغنی ممنوع نیستند؛ فقط قندشان ممکن است دیرتر و طولانی‌تر بالا برود، حتی ۳ تا ۵ ساعت بعد. برای همین اپ بعد از این غذاها یک اندازه‌گیری دیررس هم آلارم می‌گذارد. کارهای ساده کمک می‌کند: روغن تن ماهی را خالی کن، پوست مرغ را جدا کن، چربی دیده‌شده گوشت را بردار، سس را کمتر کن و لبنیات کم‌چرب انتخاب کن. اگر نشد هم اشکالی ندارد؛ فقط اندازه‌گیری دیررس را انجام بده." },
  { id: "fat-protein-bedtime", title: "میان‌وعده پرچرب نزدیک خواب", body: "اگر نزدیک خواب خوراکی پرچرب و کربوهیدرات‌دار بخورد، بالا رفتن قند ممکن است به ساعت خواب یا نیمه‌شب برسد. {{child}} گرسنه نماند: مقدار کمتر، یا جایگزین کم‌چرب و سیرکننده مثل ماست کم‌چرب، تخم‌مرغ یا پنیر کم‌چرب با سبزی. قبل خواب قند را بگیر و آلارم دیررس اپ را نگه دار." },
  { id: "fat-protein-exercise-school", title: "قبل ورزش و مدرسه", body: "غذای خیلی چرب دیر هضم می‌شود؛ قبل ورزش سنگین، خوراکی سبک‌تر معمولاً راحت‌تر است و خوراکی درمانی همیشه همراهش باشد. در مدرسه هم اگر میان‌وعده پرچرب خورد، بالا رفتن دیررس ممکن است سر کلاس برسد؛ برنامه اندازه‌گیری را با معلم و دکتر هماهنگ کنید. اپ برای این‌ها هشدار جدا نمی‌سازد تا خسته‌کننده نشود." },
  { id: "targets", title: "عددهای هدف", body: "هدف کلی بیشتر بچه‌های دیابت نوع ۱ (ISPAD): قند بیشتر وقت‌ها بین ۷۰ تا ۱۸۰، قبل غذا حدود ۷۰ تا ۱۳۰ و قبل خواب حدود ۹۰ تا ۱۵۰. هدف دقیق {{child}} را دکتر مشخص می‌کند؛ عدد بیرون از بازه یعنی یادداشت و الگو، نه سرزنش." },
  { id: "glucagon", title: "گلوکاگون", body: "اگر {{child}} بیهوش شد، تشنج کرد یا نتوانست ببلعد: هیچ چیز از دهان نده، به پهلو بخوابانش، اگر دکتر گلوکاگون نوشته همان‌طور که آموزش داده‌ای بزن و فوری اورژانس بگیر. تاریخ انقضای گلوکاگون را هر چند ماه چک کن و جایش را به همه مراقب‌ها بگو." },
  { id: "sick-day", title: "روز بیماری", body: "در بیماری انسولین پایه را هرگز خودت قطع نکن. طبق ISPAD قند و کتون را هر ۱ تا ۲ ساعت چک کن، مایعات کافی بده و اگر استفراغ ادامه داشت، شکم درد یا تنفس تند بود یا کتون متوسط/زیاد شد، همان لحظه با دکتر یا اورژانس تماس بگیر. انسولین اضافه روز بیماری فقط طبق برنامه‌ای است که دکتر نوشته." },
  { id: "exercise-checks", title: "تست دور ورزش", body: "قبل، حین و بعد از بازی و ورزش سنگین قند را چک کن؛ خوراکی درمانی همیشه همراهش باشد. افت قند می‌تواند ساعت‌ها بعد و حتی شب بعد از ورزش بیاید، پس آن شب تست قبل خواب مهم‌تر است و برنامه چک شب را از دکتر بپرس." },
  { id: "needle-storage", title: "سوزن و نگهداری قلم", body: "سوزن قلم یک‌بارمصرف است؛ استفاده دوباره درد و سفتی پوست می‌آورد. قلم در حال استفاده در دمای اتاق، قلم اضافه در یخچال (نه فریزر) می‌ماند و تاریخ شروع و انقضا را روی قلم بنویس." },
  { id: "doctor-visit", title: "ویزیت دکتر", body: "دفتر قند، برگه ترخیص، آزمایش‌ها و هر دو قلم انسولین را ببر. سؤال‌هایت را قبلش در بخش تنظیمات اپ بنویس تا در مطب یادت نرود. گزارش اپ را هم از بخش دفتر باز کن." },
];

/* ---------- offline queue (every write carries an idempotency key) ---------- */
interface QueuedWrite {
  action: string; args: Record<string, unknown>; localEntry?: Entry;
  /* Set when the server refused this write: it stays in the inbox for
     review/retry instead of disappearing from the log. */
  failed?: string; failedAt?: string;
}
const QUEUE_KEY = STORAGE_KEYS.queue;
const CACHE_KEY = STORAGE_KEYS.cache;

/* Per-phone font scales (manager settings, live preview). Applied by
   scaling the theme text-size variables on the relevant section, never
   with CSS zoom: zoom on an ancestor breaks position:sticky and scroll
   behaviour in some mobile WebViews, while larger text variables simply
   reflow. Ranges are clamped so buttons stay usable. */
interface FontScales { overall: number; main: number; dose: number; food: number; log: number }
const DEFAULT_FONT_SCALES: FontScales = { overall: 1, main: 1, dose: 1, food: 1, log: 1 };
const FONT_SCALES_KEY = STORAGE_KEYS.fontScales;
function loadFontScales(): FontScales {
  try {
    const raw = JSON.parse(localStorage.getItem(FONT_SCALES_KEY) ?? "null") as Partial<FontScales> | null;
    const clamp = (v: unknown) => typeof v === "number" && v >= 0.85 && v <= 1.3 ? v : 1;
    return {
      overall: clamp(raw?.overall), main: clamp(raw?.main), dose: clamp(raw?.dose),
      food: clamp(raw?.food), log: clamp(raw?.log),
    };
  } catch { return { ...DEFAULT_FONT_SCALES }; }
}

const TEXT_SCALE_BASE: [string, number, number][] = [
  ["xs", 12, 17], ["sm", 14, 20], ["base", 16, 25], ["lg", 17, 26],
  ["xl", 19, 28], ["2xl", 22, 31], ["3xl", 26, 35], ["4xl", 32, 40],
  ["5xl", 44, 50],
];
/** Section text-size variables scaled by `scale` (no zoom, sticky-safe). */
function fontScaleStyle(scale: number): React.CSSProperties {
  const vars: Record<string, string> = {};
  for (const [name, size, leading] of TEXT_SCALE_BASE) {
    vars[`--text-${name}`] = `${(size * scale).toFixed(1)}px`;
    vars[`--text-${name}--line-height`] = `${(leading * scale).toFixed(1)}px`;
  }
  return vars as React.CSSProperties;
}

let mutationCounter = 0;
function newMutationId(): string {
  mutationCounter += 1;
  try { return crypto.randomUUID(); } catch {
    return `m-${Date.now()}-${mutationCounter}-${Math.random().toString(36).slice(2, 12)}`;
  }
}
/** Args that carry a secret must never sit in the offline queue. */
export function argsContainPin(args: Record<string, unknown>): boolean {
  return Object.keys(args).some((k) => /pin/i.test(k)
    && typeof args[k] === "string" && (args[k] as string).length > 0);
}
function loadQueue(): QueuedWrite[] {
  try {
    const parsed = JSON.parse(localStorage.getItem(QUEUE_KEY) ?? "[]") as unknown;
    if (!Array.isArray(parsed)) return [];
    const raw = parsed.filter((q): q is QueuedWrite => !!q
      && typeof q === "object"
      && typeof (q as QueuedWrite).action === "string"
      && !!(q as QueuedWrite).args
      && typeof (q as QueuedWrite).args === "object");
    // Older queued writes may lack a key; give each one a stable key so a
    // resend can never create a duplicate record on the server. Any PIN
    // an older build queued is stripped and the write is marked failed
    // for manager review instead of being resent with a stored secret.
    const mapped = raw.map((q) => {
      const withKey = typeof q.args.clientMutationId === "string"
        ? q
        : { ...q, args: { ...q.args, clientMutationId: newMutationId() } };
      if (!argsContainPin(withKey.args)) return withKey;
      const args = { ...withKey.args };
      for (const k of Object.keys(args)) if (/pin/i.test(k)) delete args[k];
      return {
        ...withKey, args,
        failed: "این ثبت رمز مدیر می‌خواست و رمز در صف نگه داشته نمی‌شود؛ دوباره با رمز مدیر ثبتش کن.",
      };
    });
    try { localStorage.setItem(QUEUE_KEY, JSON.stringify(mapped)); }
    catch { /* storage full/blocked: queue still works in memory */ }
    return mapped;
  } catch {
    /* Corrupt queue bytes are the only copy of unsynced entries:
       quarantine them for manager review instead of discarding. */
    try {
      const rawBytes = localStorage.getItem(QUEUE_KEY);
      if (rawBytes && rawBytes !== "[]") {
        localStorage.setItem(`${QUEUE_KEY}-corrupt`, rawBytes);
      }
    } catch { /* storage unavailable */ }
    return [];
  }
}
function saveQueue(q: QueuedWrite[]): boolean {
  try { localStorage.setItem(QUEUE_KEY, JSON.stringify(q)); return true; }
  catch { return false; }
}

async function runAction(
  action: string, args: Record<string, unknown>,
): Promise<{ ok: boolean; message?: string; code?: string }> {
  const fn = (api as unknown as Record<string, (a: unknown) => Promise<{ ok: boolean; message?: string; code?: string }>>)[action];
  if (!fn) throw new Error("unknown action");
  return fn(args);
}

/* ---------- hypo session: survives closing and reopening the app ---------- */
interface HypoSession {
  startedAt: string;
  readings: { glucose: number; at: string }[];
  phase: "treat" | "timer" | "recheck";
  timerEnd: number | null;
}
const HYPO_KEY = STORAGE_KEYS.hypoSession;
function loadHypoSession(): HypoSession | null {
  try {
    const raw = JSON.parse(localStorage.getItem(HYPO_KEY) ?? "null") as HypoSession | null;
    if (!raw || !Array.isArray(raw.readings)) return null;
    /* Expired session (>3h) must not block home forever or stamp
       today's reading onto yesterday's event. */
    if (Date.now() - new Date(raw.startedAt).getTime() > 3 * 3600000) {
      localStorage.removeItem(HYPO_KEY);
      return null;
    }
    return raw;
  } catch { return null; }
}
function saveHypoSession(session: HypoSession | null) {
  if (session) localStorage.setItem(HYPO_KEY, JSON.stringify(session));
  else localStorage.removeItem(HYPO_KEY);
}

/* ---------- shared numeric validation (mirrors the server) ---------- */
function glucoseError(g: number | null): string | null {
  if (g === null) return "«عدد قند» خالی است؛ عدد دستگاه قند را همان‌طور که هست بنویس.";
  if (!Number.isInteger(g) || g < 20 || g > 800) {
    return `«عدد قند» الان ${faNum(g, 1)} است؛ باید عدد کامل بین ۲۰ تا ۸۰۰ باشد. یک صفر اضافه ننوشتی؟ عدد دستگاه را دوباره نگاه کن و درستش کن.`;
  }
  return null;
}
function actualUnitsError(actual: number | null, finalUnits: number, step: number, reason: string): string | null {
  if (actual === null) return "«عدد واقعی تزریق» خالی است؛ همان عددی را بنویس که روی قلم تنظیم و تزریق شد.";
  if (actual < 0 || actual > 50) {
    return `«عدد واقعی تزریق» الان ${faNum(actual, 1)} واحد است؛ باید بین ۰ تا ۵۰ واحد باشد و ذخیره نمی‌شود. یک صفر اضافه ننوشتی؟`;
  }
  if (actual === 0) return "تزریق صفر واحد معنا ندارد؛ اگر تزریق نشده، «تزریق نشد» را بزن.";
  const ratio = actual / step;
  if (Math.abs(ratio - Math.round(ratio)) > 1e-6) {
    return step === 1
      ? "قلم انسولین عدد کامل می‌زند؛ عدد واقعی باید کامل باشد."
      : "عدد واقعی با گام قلم انسولین نمی‌خواند.";
  }
  if (Math.abs(actual - finalUnits) > 0.001 && reason.trim().length < 2) {
    return "عدد واقعی با حساب فرق دارد؛ دلیلش را هم بنویس.";
  }
  return null;
}

/* ---------- small UI pieces ---------- */
function BigButton(props: {
  children: React.ReactNode; onClick: () => void; variant?: "primary" | "soft" | "danger" | "warn";
  disabled?: boolean; ariaLabel?: string;
}) {
  const styles: Record<string, string> = {
    primary: "bg-[var(--accent)] text-[var(--on-accent)]",
    soft: "bg-[var(--surface2)] text-[var(--text)] border border-[var(--border)]",
    danger: "bg-[var(--danger)] text-[var(--on-danger)]",
    warn: "bg-[var(--warn-soft)] text-[var(--warn)] border border-[var(--warn)]",
  };
  return (
    <button type="button" aria-label={props.ariaLabel} disabled={props.disabled} onClick={props.onClick}
      className={`w-full rounded-[var(--radius)] px-4 py-3.5 text-lg font-bold disabled:opacity-40 ${styles[props.variant ?? "primary"]}`}>
      {props.children}
    </button>
  );
}
function Card(props: { children: React.ReactNode; tone?: "plain" | "warn" | "danger" | "accent" ; compact?: boolean }) {
  const tones: Record<string, string> = {
    plain: "bg-[var(--surface)] border-[var(--border)]",
    warn: "bg-[var(--warn-soft)] border-[var(--warn)]",
    danger: "bg-[var(--danger-soft)] border-[var(--danger)]",
    accent: "bg-[var(--accent-soft)] border-[var(--accent)]",
  };
  return <section className={`rounded-[var(--radius)] border ${props.compact ? "p-3" : "p-3.5"} ${tones[props.tone ?? "plain"]}`}>{props.children}</section>;
}
/** Smart ketone guidance: one high reading in a well child is a calm
    watch + 2-hour glucose recheck, never a ketone alarm. The card
    shows exactly one clear action (ketone-guidance.ts). */
function KetoneGuidanceCard(props: { decision: KetoneDecision }) {
  const d = props.decision;
  if (d.level === "none" || !d.messageFa) return null;
  const tone = d.level === "urgent" || d.level === "test_now" ? "danger"
    : d.level === "watch" ? "warn" : "accent";
  return (
    <div role={d.level === "watch" || d.level === "closed" ? "status" : "alert"}>
      <Card tone={tone}>
        <p className="text-xl font-bold leading-relaxed">{d.messageFa}</p>
      </Card>
    </div>
  );
}

function ketoneDecisionFor(
  s: Settings, entries: Entry[], glucose: number | null,
  opts: { sick?: boolean; symptoms?: KetoneSymptom[]; correctionGiven?: boolean } = {},
): KetoneDecision {
  const priorReadings = entries
    .filter((e) => (e.kind === "glucose" || e.kind === "meal")
      && payloadNum(e, "glucose") !== null
      && (e.payload as Record<string, unknown>).glucoseContextOnly !== true)
    .map((e) => ({
      glucose: payloadNum(e, "glucose") ?? 0,
      atMs: new Date(e.occurredAt).getTime(),
      ketoneResult: typeof (e.payload as Record<string, unknown>).ketoneResult === "string"
        ? (e.payload as Record<string, unknown>).ketoneResult as string : null,
    }));
  const birth = parseJalali(s.childBirthdateJalali);
  const age = birth ? ageFromJalali(birth, new Date()) : null;
  return decideKetone({
    glucose, nowMs: Date.now(),
    threshold: s.ketoneThreshold,
    persistenceMinutes: s.ketonePersistenceMinutes ?? 120,
    testOnFirstHigh: s.ketoneTestOnFirstHigh === true,
    priorReadings,
    correctionGiven: opts.correctionGiven,
    sick: opts.sick, symptoms: opts.symptoms,
    doctorPlanFa: s.sickDayPlanFa,
    ageYears: age ? age.years + age.months / 12 : null,
  });
}

function NumberField(props: {
  label: string; value: string; onChange: (v: string) => void; hint?: string; autoFocus?: boolean;
  integer?: boolean; fieldId?: string; error?: string; compact?: boolean;
  password?: boolean;
  onFocus?: () => void; onBlur?: () => void; onRestorePrevious?: () => void;
}) {
  /* Compact = settings grids: the old text-3xl digits in half-width
     columns (21, 11:00, 150/100) looked oversized and clipped on the
     family phone. Settings numbers are manager data, not the dose
     answer, so they sit at text-xl with a one-line-friendly label. */
  return (
    <label className="block min-w-0">
      <span className={`mb-1.5 block font-bold leading-snug ${props.compact ? "text-[15px]" : "text-base"}`}>{props.label}</span>
      <NumericInput id={props.fieldId ? `field-${props.fieldId}` : undefined}
        aria-label={props.label} aria-invalid={props.error ? true : undefined}
        type={props.password ? "password" : undefined}
        integer={props.integer} autoFocus={props.autoFocus}
        value={props.value} onChange={props.onChange}
        onFocus={props.onFocus} onBlur={props.onBlur}
        onRestorePrevious={props.onRestorePrevious}
        className={`w-full min-w-0 rounded-[var(--radius)] border-2 bg-[var(--surface)] text-center font-bold leading-normal text-[var(--text)] ${props.compact ? "px-2 py-2 text-xl" : "px-3 py-2.5 text-2xl"} ${props.error
          ? "border-[var(--danger)] bg-[var(--danger-soft)]"
          : "border-[var(--border)]"}`} />
      {props.error
        ? <span role="alert" className="mt-2 block font-bold text-[var(--danger)]">{props.error}</span>
        : props.hint && <span className="mt-2 block text-sm text-[var(--dim)]">{props.hint}</span>}
    </label>
  );
}

/** Settings number field. NumericInput clears the display on focus so
 *  the manager types the fresh number without deleting the old one
 *  (a default 0 included); leaving it empty restores the previous
 *  number, and a typed decimal (1.2 / ۱٫۲ / 1,2) updates the draft as
 *  soon as it parses. The draft itself is never cleared by focus, so
 *  an abandoned edit cannot lose the doctor order value. */
function SettingsNumberField(props: {
  label: string; value: number; onChange: (n: number) => void;
  hint?: string; integer?: boolean; fieldId: string; error?: string;
  onRestorePrevious?: () => void;
}) {
  return (
    <NumberField compact label={props.label} value={String(props.value)}
      hint={props.hint} integer={props.integer} fieldId={props.fieldId}
      error={props.error} onRestorePrevious={props.onRestorePrevious}
      onChange={(v) => {
        const n = parseNumInput(v);
        if (n !== null) props.onChange(n);
      }} />
  );
}
function Chip(props: { label: string; active: boolean; onClick: () => void }) {
  return (
    <button type="button" aria-label={props.label} aria-pressed={props.active} onClick={props.onClick}
      className={`shrink-0 whitespace-nowrap rounded-full px-4 py-2 text-base font-bold ${props.active
        ? "bg-[var(--accent)] text-[var(--on-accent)]"
        : "bg-[var(--surface2)] text-[var(--text)] border border-[var(--border)]"}`}>
      {props.label}
    </button>
  );
}

/** Automatic Tehran time by default; ticking the box lets the family type
    the Tehran date/time themselves (e.g. logging something from earlier),
    whatever timezone the phone or computer is set to. The Jalali date is
    shown in words and quick shortcuts cover the common back-dating cases. */
function jalaliDayText(iso: string): string {
  return formatJalaliDayFa(iso);
}
function EntryTimeField(props: {
  manual: boolean; setManual: (v: boolean) => void;
  wall: string; setWall: (v: string) => void;
  onWallChange?: (iso: string) => void;
}) {
  const [nowIso, setNowIso] = useState(new Date().toISOString());
  useEffect(() => {
    const id = setInterval(() => setNowIso(new Date().toISOString()), 20000);
    return () => clearInterval(id);
  }, []);
  const chosenIso = props.manual ? tehranWallToIso(props.wall) : null;
  function setWallAndNotify(wall: string) {
    props.setWall(wall);
    const iso = tehranWallToIso(wall);
    if (iso && props.onWallChange) props.onWallChange(iso);
  }
  const shortcuts: { label: string; minutesAgo: number }[] = [
    { label: "الان", minutesAgo: 0 },
    { label: "۱۵ دقیقه پیش", minutesAgo: 15 },
    { label: "۱ ساعت پیش", minutesAgo: 60 },
    { label: "۳ ساعت پیش", minutesAgo: 180 },
    { label: "دیروز همین ساعت", minutesAgo: 1440 },
  ];
  return (
    <div className="rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] p-3">
      <p className="font-bold">
        ساعت تهران الان: {fmtTime(nowIso)}
        <span className="text-sm font-normal text-[var(--dim)]"> — {jalaliDayText(nowIso)}</span>
      </p>
      <label className="mt-1 flex items-center gap-3 text-lg font-bold">
        <input type="checkbox" aria-label="ساعت را دستی وارد می‌کنم" checked={props.manual}
          onChange={(e) => {
            props.setManual(e.target.checked);
            if (e.target.checked && !props.wall) setWallAndNotify(tehranNowWall());
          }}
          className="h-7 w-7" />
        ساعت را دستی وارد می‌کنم
      </label>
      {props.manual ? (
        <>
          <div className="mt-2 flex flex-wrap gap-2">
            {shortcuts.map((sc) => (
              <button key={sc.label} type="button" aria-label={`ساعت دستی: ${sc.label}`}
                onClick={() => setWallAndNotify(
                  isoToTehranWall(new Date(Date.now() - sc.minutesAgo * 60000).toISOString()))}
                className="rounded-full bg-[var(--surface2)] px-3 py-1 text-sm font-bold border border-[var(--border)]">
                {sc.label}
              </button>
            ))}
          </div>
          <DateTimePickerFa label="تاریخ و ساعت به وقت تهران" wall={props.wall}
            onChange={setWallAndNotify} />
          {props.wall && !chosenIso ? (
            <p role="alert" className="mt-1 font-bold text-[var(--danger)]">
              این تاریخ یا ساعت درست نیست؛ چنین روزی یا ساعتی وجود ندارد و چیزی با ساعت الان ثبت نمی‌شود. دوباره چک کن.
            </p>
          ) : (
            <p className="mt-1 text-sm text-[var(--dim)]">
              {chosenIso
                ? `یعنی: ${jalaliDayText(chosenIso)}، ساعت ${fmtTime(chosenIso)} تهران.`
                : "این تاریخ و ساعت به وقت تهران حساب می‌شود، نه ساعت گوشی یا کامپیوتر."}
            </p>
          )}
        </>
      ) : (
        <p className="mt-1 text-sm text-[var(--dim)]">
          ساعت ثبت خودکار به وقت تهران است؛ ساعت گوشی یا کامپیوتر اثری ندارد.
        </p>
      )}
    </div>
  );
}

/* Simple stroke icons for the bottom navigation and header: a tired
   parent finds «قند» and «غذا» by shape before reading the label. */
function NavIcon(props: { name: string }) {
  const paths: Record<string, string[]> = {
    home: ["M3 11.5 12 4l9 7.5", "M5.5 10v9.5h13V10"],
    droplet: ["M12 3.5c2.8 4.2 5.5 7.6 5.5 10.5a5.5 5.5 0 1 1-11 0C6.5 11.1 9.2 7.7 12 3.5z"],
    utensils: ["M7 3v6.5", "M4.8 3v3.8a2.2 2.2 0 0 0 4.4 0V3", "M7 9.5V21",
      "M17.5 3c-1.6 2-2.3 4.6-2.3 7 0 1.9.9 3 2.3 3v8"],
    book: ["M5.5 3.5h13v17h-13z", "M5.5 3.5v17", "M9 8h6", "M9 12h6"],
    chart: ["M4.5 20.5h15", "M7.5 20.5v-6", "M12 20.5V6", "M16.5 20.5v-9"],
    cap: ["M12 5 22 9.8 12 14.6 2 9.8z", "M6 12.2v4.6c0 1.6 12 1.6 12 0v-4.6"],
    moon: ["M20 14.2A8.2 8.2 0 1 1 9.8 4a6.6 6.6 0 0 0 10.2 10.2z"],
    sun: ["M12 17a5 5 0 1 0 0-10 5 5 0 0 0 0 10z",
      "M12 2.5v2.5M12 19v2.5M2.5 12H5M19 12h2.5M4.9 4.9l1.8 1.8M17.3 17.3l1.8 1.8M19.1 4.9l-1.8 1.8M6.7 17.3l-1.8 1.8"],
    type: ["M5 20 12 4l7 16", "M8.2 14h7.6"],
    sliders: ["M4 7.5h9M17.5 7.5H20M4 16.5h3.5M12 16.5h8",
      "M15.2 5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z",
      "M9.7 14a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z"],
  };
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" className="h-6 w-6 shrink-0"
      fill="none" stroke="currentColor" strokeWidth="1.9"
      strokeLinecap="round" strokeLinejoin="round">
      {(paths[props.name] ?? []).map((d) => <path key={d} d={d} />)}
    </svg>
  );
}

/* ---------- main app ---------- */
export function App() {
  const queryClient = useQueryClient();
  // An unfinished hypo event reopens where it left off, timer included.
  const [view, setView] = useState<View>(() => {
    const session = loadHypoSession();
    if (session && Date.now() - new Date(session.startedAt).getTime() < 3 * 3600000) return "hypo";
    return "home";
  });
  const [night, setNight] = useState(false);
  /* Every section opens at its top: entering hypo/settings from a
     scrolled home used to land mid-page with the header cut off. */
  useEffect(() => { window.scrollTo({ top: 0 }); }, [view]);
  const [notice, setNotice] = useState("");
  useEffect(() => {
    /* Only short success notices auto-dismiss; anything that sounds
       like a failure or needs action stays until she closes it. */
    if (!notice || /نشد|خطا|بررسی کن|ناموفق|نمی‌شود|لازم است|دوباره ثبت|رمز مدیر می‌خواهد/.test(notice)) return;
    const id = setTimeout(() => setNotice(""), 10000);
    return () => clearTimeout(id);
  }, [notice]);
  const [queue, setQueue] = useState<QueuedWrite[]>(loadQueue);
  const [confirmDeleteQueueId, setConfirmDeleteQueueId] = useState<string | null>(null);
  const [nativeAlarmOk, setNativeAlarmOk] = useState<boolean | null>(null);
  const [permTick, setPermTick] = useState(0);
  useEffect(() => {
    const onPerm = () => { setNativeAlarmOk(null); setPermTick((v) => v + 1); };
    window.addEventListener("diabetes-perm-granted", onPerm);
    return () => window.removeEventListener("diabetes-perm-granted", onPerm);
  }, []);
  const inFlightWritesRef = useRef(new Map<string, Promise<WriteResult>>());
  const [syncStatus, setSyncStatus] = useState(loadSyncStatus);
  const updateSyncStatus = (patch: Partial<typeof syncStatus>) => {
    setSyncStatus((prev) => {
      const next = { ...prev, ...patch };
      saveSyncStatus(next);
      return next;
    });
  };
  const [hypoGlucose, setHypoGlucose] = useState<number | null>(null);
  const [now, setNow] = useState(new Date());
  const [mealPreset, setMealPreset] = useState<{ meal: MealKey; nonce: number }>(
    { meal: mealFromClock(), nonce: 0 });
  const [glucosePreset, setGlucosePreset] = useState<{ label: string; nonce: number }>(
    { label: "", nonce: 0 });
  const [extraEntries, setExtraEntries] = useState<Entry[]>([]);
  const [extraOffset, setExtraOffset] = useState<number | null>(null);
  const firstPageSigRef = useRef<string | null>(null);
  const [fontScales, setFontScales] = useState<FontScales>(loadFontScales);
  const [appearanceOpen, setAppearanceOpen] = useState(false);
  /* Font-size card on home only at first run. Existing installs (cache,
     endpoint or saved font scales already on the phone) never see it;
     afterwards it lives behind the top-bar «ظاهر» button. */
  const [showFirstRunAppearance, setShowFirstRunAppearance] = useState(() => {
    try {
      if (localStorage.getItem(STORAGE_KEYS.appearanceSeen)) return false;
      const existing = localStorage.getItem(CACHE_KEY)
        || localStorage.getItem(STORAGE_KEYS.apiEndpoint)
        || localStorage.getItem(FONT_SCALES_KEY);
      if (existing) {
        localStorage.setItem(STORAGE_KEYS.appearanceSeen, "1");
        return false;
      }
      return true;
    } catch { return false; }
  });
  function dismissFirstRunAppearance() {
    setShowFirstRunAppearance(false);
    try { localStorage.setItem(STORAGE_KEYS.appearanceSeen, "1"); } catch { /* ignore */ }
  }
  const [snoozedUntil, setSnoozedUntil] = useState<Record<string, number>>(() => {
    try { return JSON.parse(localStorage.getItem(STORAGE_KEYS.alarmSnooze) ?? "{}") as Record<string, number>; }
    catch { return {}; }
  });
  const lastAlarmAlertRef = useRef<Record<string, number>>({});
  function saveFontScales(next: FontScales) {
    setFontScales(next);
    try { localStorage.setItem(FONT_SCALES_KEY, JSON.stringify(next)); } catch { /* private mode */ }
  }
  function snoozeAlarm(id: string, minutes: number) {
    const next = { ...snoozedUntil, [id]: Date.now() + minutes * 60000 };
    setSnoozedUntil(next);
    try { localStorage.setItem(STORAGE_KEYS.alarmSnooze, JSON.stringify(next)); } catch { /* ignore */ }
  }
  const [loadingMore, setLoadingMore] = useState(false);
  const [prevView, setPrevView] = useState<View>("home");

  const stateQuery = useQuery({
    queryKey: ["state"],
    // Two phones: pick up the other parent's entries without a manual
    // reload — every 30 s and whenever the app regains focus.
    refetchInterval: 30000,
    refetchOnWindowFocus: true,
    queryFn: async () => {
      let data;
      try {
        data = await api.getState({ limit: 1000, offset: 0 });
      } catch (e) {
        /* 1.8.0 field defect: boot dead-ended on a false "no internet"
           page while the phone was online (endpoint saved, pairing not
           completed / first fetch failed, no cache). Inside the APK the
           app must always open: unpaired config recovers to full local
           mode; a paired phone with no cache opens the local log and
           keeps retrying sync in the background. */
        const endpoint = getApiEndpointOverride();
        const hasCache = !!localStorage.getItem(CACHE_KEY);
        const mode = bootRecoveryMode({
          native: isNativeShell(), endpoint,
          hasToken: !!(await loadApiToken()), hasCache,
          wasPaired: !!loadSyncStatus().lastSyncAt,
        });
        if (mode === "unpaired-local") {
          disconnectSync();
          updateSyncStatus({
            lastErrorFa: "جفت‌سازی این گوشی کامل نشده بود؛ برنامه در حالت محلی همین گوشی باز شد. برای همگام‌سازی، از تنظیمات مدیر کد جفت‌سازی را وارد کن.",
          });
          return await localApi.getState({ limit: 1000, offset: 0 }) as unknown as typeof data;
        }
        if (mode === "re-pair") {
          updateSyncStatus({
            lastErrorFa: "اتصال این گوشی به سرور خوانا نیست؛ نشانی سرور نگه داشته شد. از تنظیمات مدیر دوباره جفت‌سازی کن؛ تا آن وقت دفتر روی همین گوشی باز است.",
          });
          return await localApi.getState({ limit: 1000, offset: 0 }) as unknown as typeof data;
        }
        if (mode === "paired-local-fallback") {
          updateSyncStatus({
            lastErrorFa: "به سرور همگام‌سازی وصل نشد؛ دفتر روی همین گوشی باز شد و ثبت، محاسبه و آلارم ادامه دارد. اتصال خودش دوباره تلاش می‌شود.",
          });
          return await localApi.getState({ limit: 1000, offset: 0 }) as unknown as typeof data;
        }
        if (endpoint) {
          updateSyncStatus({
            lastErrorFa: "به سرور همگام‌سازی وصل نشد؛ ثبت، محاسبه و آلارم روی همین گوشی ادامه دارد.",
          });
        }
        throw e;
      }
      if (getApiEndpointOverride() && data.access === "family") {
        updateSyncStatus({ lastSyncAt: new Date().toISOString(), lastErrorFa: null });
      }
      // Only verified family data is cached on this phone; a denied answer
      // clears any older cache so it cannot be mistaken for the real log.
      try {
        if (data.access === "family" && !isLocalMode()) {
          localStorage.setItem(CACHE_KEY, JSON.stringify(data));
        } else if (data.access !== "family" || isLocalMode()) {
          localStorage.removeItem(CACHE_KEY);
        }
      } catch { /* cache is best-effort; quota must not break boot */ }
      return data;
    },
  });
  const cached = useMemo<State | null>(() => {
    try {
      const raw = JSON.parse(localStorage.getItem(CACHE_KEY) ?? "null") as State | null;
      if (!raw || typeof raw !== "object" || !Array.isArray(raw.entries)) return null;
      // A cache written by an older version may miss newer settings
      // fields; normalize so the first render can never crash blank.
      return {
        ...raw,
        settings: normalizeSettingsLocal(raw.settings) as unknown as Settings,
        favorites: Array.isArray(raw.favorites) ? raw.favorites : [],
        customFoods: Array.isArray(raw.customFoods) ? raw.customFoods : [],
        usualMeals: Array.isArray(raw.usualMeals) ? raw.usualMeals : [],
        unknownFoods: Array.isArray(raw.unknownFoods) ? raw.unknownFoods : [],
        educationRead: Array.isArray(raw.educationRead) ? raw.educationRead : [],
        settingsHistory: Array.isArray(raw.settingsHistory) ? raw.settingsHistory : [],
      };
    } catch { return null; }
  }, []);
  const state = stateQuery.data ?? cached;

  useEffect(() => {
    const t = setInterval(() => setNow(new Date()), 30000);
    return () => clearInterval(t);
  }, []);

  /* APK/PWA shell: manifest + install prompt + service worker (where the
     shell allows it), and the Android back button/gesture. Back from any
     screen returns home instead of leaving the app mid-entry; back on
     home leaves (native shell) or does nothing extra (browser). */
  const viewRef = useRef(view);
  viewRef.current = view;
  useEffect(() => {
    /* Shell setup must never crash boot: a plugin error here once
       trapped the family on the "برنامه باز نشد" screen. Each piece
       is isolated; the log/calculator open regardless. */
    try { installPwaSupport(); } catch { /* shell enhancement only */ }
    const goHomeOrExit = () => {
      if (viewRef.current !== "home") setView("home");
      else exitNativeApp();
    };
    const onPopState = () => {
      if (viewRef.current !== "home") setView("home");
    };
    window.addEventListener("popstate", onPopState);
    let removeNativeBack: () => void = () => undefined;
    try { removeNativeBack = onNativeBack(goHomeOrExit); }
    catch { /* hardware back keeps default behavior */ }
    return () => {
      window.removeEventListener("popstate", onPopState);
      removeNativeBack();
    };
  }, []);
  useEffect(() => {
    if (view === "home") return;
    const current = window.history.state as { diabetesView?: string } | null;
    if (current?.diabetesView !== view) {
      window.history.pushState({ diabetesView: view }, "");
    }
  }, [view]);

  const invalidate = () => queryClient.invalidateQueries({ queryKey: ["state"] });

  function write(
    action: string, args: Record<string, unknown>, localEntry?: Entry,
    onError?: (message: string, code?: string) => void,
  ): Promise<WriteResult> {
    /* Double-tap on the same submit must not create two records.
       C3: occurredAt is minted fresh on every tap, so it (and the
       glucose measured-at stamp) must not be part of the key. */
    const keyArgs: Record<string, unknown> = { ...args };
    delete keyArgs.occurredAt;
    if (keyArgs.payload && typeof keyArgs.payload === "object") {
      const p = { ...(keyArgs.payload as Record<string, unknown>) };
      delete p.glucoseMeasuredAt;
      delete p.ketoneCheckedAt;
      keyArgs.payload = p;
    }
    const key = action + "|" + JSON.stringify(keyArgs);
    const existing = inFlightWritesRef.current.get(key);
    if (existing) return existing;
    const promise = writeInner(action, args, localEntry, onError)
      .finally(() => { inFlightWritesRef.current.delete(key); });
    inFlightWritesRef.current.set(key, promise);
    return promise;
  }

  async function writeInner(
    action: string, args: Record<string, unknown>, localEntry?: Entry,
    onError?: (message: string, code?: string) => void,
  ): Promise<WriteResult> {
    if (state && state.access !== "family") {
      const msg = "دسترسی خانواده تأیید نشده؛ چیزی ذخیره نشد. با حساب خانواده وارد شو.";
      onError?.(msg); setNotice(msg);
      return "failed";
    }
    if (state && !state.canWrite) {
      const msg = "دسترسی شما فقط خواندنی است؛ چیزی ذخیره نشد.";
      onError?.(msg); setNotice(msg);
      return "failed";
    }
    // One idempotency key per user action, generated before the first try:
    // if the answer is lost and the queue resends, the server returns the
    // original record instead of creating a duplicate.
    const clientMutationId = newMutationId();
    const fullArgs = { ...args, clientMutationId };
    const stamped = localEntry ? { ...localEntry, clientMutationId } : undefined;
    try {
      const res = await runAction(action, fullArgs);
      if (!res || typeof res.ok !== "boolean") {
        // Protocol mismatch (server answered an unreadable shape):
        // never call this «no internet» and never queue blindly.
        const msg = "سرور جواب داد ولی جوابش خوانا نبود؛ ثبت انجام نشد. دوباره بزن و اگر ماند به مدیر سرور بگو.";
        onError?.(msg); setNotice(msg);
        return "failed";
      }
      if (!res.ok) {
        const msg = res.message ?? "ذخیره نشد.";
        onError?.(msg, res.code); setNotice(`ذخیره نشد: ${msg}`);
        return "failed";
      }
      if (res.message) setNotice(res.message);
      if (getApiEndpointOverride()) {
        updateSyncStatus({ lastSyncAt: new Date().toISOString(), lastErrorFa: null });
      }
      await invalidate();
      return "saved";
    } catch (error) {
      if (isLocalMode()) {
        // Local APK mode has no network in this path: a throw here is a
        // phone storage failure, never "no internet".
        const msg = "ذخیره روی این گوشی انجام نشد؛ حافظه گوشی را بررسی کن و دوباره تلاش کن. چیزی ثبت نشده است.";
        onError?.(msg); setNotice(msg);
        return "failed";
      }
      if (argsContainPin(fullArgs)) {
        // Manager-PIN writes are never queued: the PIN must not persist
        // in localStorage. The entry stays unconfirmed for a retry.
        const msg = "این ثبت رمز مدیر می‌خواهد و بدون اینترنت انجام نمی‌شود؛ رمز در صف نگه داشته نمی‌شود. وقتی اینترنت آمد دوباره ثبت کن.";
        onError?.(msg); setNotice(msg);
        return "failed";
      }
      /* Precise reason: if the server answered, say so — «اینترنت
         نیست» while the server is answering sent the family chasing
         the wrong fault (1.8.6). Auth/rate/server errors stay queued
         for retry; a hard 4xx rejection goes straight to the failed
         inbox so it cannot block the queue forever. */
      const cls = classifySyncError(error);
      const hardReject = cls.kind === "server"
        && cls.status !== undefined
        && ![401, 403, 408, 429].includes(cls.status) && cls.status < 500;
      const item: QueuedWrite = {
        action, args: fullArgs, localEntry: stamped,
        ...(hardReject
          ? { failed: cls.messageFa, failedAt: new Date().toISOString() }
          : {}),
      };
      const q = [...loadQueue(), item];
      if (!saveQueue(q)) {
        const msg = "حافظه گوشی پر است و این ثبت در صف هم ذخیره نشد؛ فضا آزاد کن و دوباره ثبت کن. چیزی ذخیره نشده است.";
        onError?.(msg); setNotice(msg);
        return "failed";
      }
      setQueue(q);
      updateSyncStatus({ lastErrorFa: cls.messageFa });
      setNotice(hardReject
        ? `ذخیره نشد: ${cls.messageFa} در صندوق «ثبت‌های ذخیره‌نشده» می‌ماند.`
        : `${cls.messageFa} ثبت در صف ارسال ماند و خودش دوباره فرستاده می‌شود.`);
      return "queued";
    }
  }

  const syncingRef = useRef(false);
  async function syncQueue(includeFailed = false, onlyFailedId?: string) {
    if (syncingRef.current) return;
    const access = stateQuery.data;
    if (access && (access.access !== "family" || !access.canWrite)) return;
    syncingRef.current = true;
    try {
    let q = loadQueue();
    const initialIds = new Set(q.map(
      (x) => String(x.args.clientMutationId ?? "")));
    let rejectedCount = 0;
    let sentCount = 0;
    let networkBreak = false;
    let networkMessageFa = "";
    const failedCustomKeys = new Set(q
      .filter((x) => x.action === "addCustomFood" && x.failed)
      .map((x) => String(x.args.clientKey ?? "")));
    for (const item of [...q]) {
      if (item.failed && (!includeFailed
        || (onlyFailedId !== undefined
          && String(item.args.clientMutationId ?? "") !== onlyFailedId))) continue;
      /* D16: a meal depending on a custom food whose save hard-failed
         is parked with that root cause, not sent to be refused. */
      if (item.action === "addEntry" && failedCustomKeys.size > 0) {
        const payload = item.args.payload as Record<string, unknown> | undefined;
        const items = Array.isArray(payload?.items) ? payload.items : [];
        const blocked = items.some((it) => {
          const id = String((it as Record<string, unknown>)?.foodId ?? "");
          return id.startsWith("custom:")
            && failedCustomKeys.has(id.slice("custom:".length));
        });
        if (blocked) {
          rejectedCount += 1;
          q = q.map((x) => (x === item
            ? { ...x, failed: "غذای برچسبی این وعده روی سرور ذخیره نشده؛ اول آن غذا را در صندوق بررسی کن، بعد این وعده را دوباره بفرست.", failedAt: new Date().toISOString() }
            : x));
          continue;
        }
      }
      try {
        const res = await runAction(item.action, item.args);
        if (!res || typeof res.ok !== "boolean") {
          /* Server answered an unreadable shape: park this one item
             with the precise reason and keep flushing the rest —
             one bad item must never strand the whole queue. */
          rejectedCount += 1;
          q = q.map((x) => (x === item
            ? { ...x, failed: "سرور جواب داد ولی جوابش خوانا نبود؛ این ثبت ذخیره نشد.", failedAt: new Date().toISOString() }
            : x));
        } else if (res.ok) {
          sentCount += 1;
          q = q.filter((x) => x !== item);
        } else {
          // Refused by the server: keep it in the inbox with the reason so
          // the family can review, fix or retry — never silently dropped.
          rejectedCount += 1;
          // A rejected addUnknownFood keeps its local cache entry; the
          // next getState reconciles it with the server row instead of
          // the food vanishing from this phone until refetch.
          if (item.action === "addCustomFood") {
            failedCustomKeys.add(String(item.args.clientKey ?? ""));
          }
          q = q.map((x) => (x === item
            ? { ...x, failed: res.message ?? "سرور این ثبت را قبول نکرد.", failedAt: new Date().toISOString() }
            : x));
        }
      } catch (error) {
        const cls = classifySyncError(error);
        if (cls.kind === "server"
          && cls.status !== undefined
          && ![401, 403, 408, 429].includes(cls.status)
          && cls.status < 500) {
          /* Server answered and refused this item: park it in the
             failed inbox with the precise reason, continue with
             the rest of the queue. */
          rejectedCount += 1;
          q = q.map((x) => (x === item
            ? { ...x, failed: cls.messageFa, failedAt: new Date().toISOString() }
            : x));
          continue;
        }
        /* Network down, auth, rate-limit or server 5xx: retrying the
           next item now would fail the same way. Stop, keep the
           queue, and report the precise reason — not «اینترنت نیست»
           when the server in fact answered. */
        networkBreak = true;
        networkMessageFa = cls.messageFa;
        break;
      }
    }
    /* A write queued while this sync was awaiting the network must
       not be overwritten by this sync's older snapshot. */
    const appended = loadQueue().filter((x) =>
      !initialIds.has(String(x.args.clientMutationId ?? "")));
    q = [...q, ...appended];
    saveQueue(q); setQueue(q);
    if (sentCount > 0) {
      updateSyncStatus({
        lastSyncAt: new Date().toISOString(),
        ...(networkBreak
          ? { lastErrorFa: `بخشی از ثبت‌ها فرستاده شد؛ بقیه در صف ماندند. ${networkMessageFa}` }
          : { lastErrorFa: null }),
      });
    } else if (networkBreak) {
      updateSyncStatus({
        lastErrorFa: `${networkMessageFa} ثبت‌ها در صف ارسال ماندند و خودشان دوباره فرستاده می‌شوند.`,
      });
    }
    if (rejectedCount > 0) {
      setNotice("یک ثبت قبول نشد و ذخیره نشده است؛ در صندوق «ثبت‌های ذخیره‌نشده» بالای صفحه می‌ماند تا بررسی‌اش کنی.");
    } else if (q.filter((x) => !x.failed).length === 0 && q.length === 0) {
      setNotice("همه ثبت‌های آفلاین فرستاده شد.");
      updateSyncStatus({ lastSyncAt: new Date().toISOString(), lastErrorFa: null });
    }
    await invalidate();
    } finally { syncingRef.current = false; }
  }
  useEffect(() => {
    // L6: retry on reconnect, on focus/visibility, and every minute
    // while anything is queued — a transient failure while "online"
    // must not strand a write until the next manual tap.
    const trySync = () => {
      if (navigator.onLine && loadQueue().some((q) => !q.failed)) {
        void syncQueue();
      }
    };
    const onVisible = () => { if (!document.hidden) trySync(); };
    window.addEventListener("online", trySync);
    window.addEventListener("focus", trySync);
    document.addEventListener("visibilitychange", onVisible);
    const timer = setInterval(trySync, 60000);
    trySync();
    return () => {
      window.removeEventListener("online", trySync);
      window.removeEventListener("focus", trySync);
      document.removeEventListener("visibilitychange", onVisible);
      clearInterval(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  /* Older pages are dropped as soon as the fresh first page changes
     (add/edit/delete on either phone): merging stale pages would show
     edited or deleted records in their old form. The family can load
     the older history again with one tap. */
  useEffect(() => {
    if (!stateQuery.data || stateQuery.data.access !== "family") return;
    const sig = firstPageSignature(stateQuery.data.entries, stateQuery.data.totalEntries);
    if (shouldResetOlderPages(firstPageSigRef.current, sig, extraEntries.length)) {
      setExtraEntries([]);
      setExtraOffset(null);
    }
    firstPageSigRef.current = sig;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stateQuery.data]);

  const serverEntries = useMemo(
    () => mergeServerEntries(state?.entries ?? [], extraEntries),
    [state, extraEntries],
  );
  const entries = useMemo(() => {
    const serverKeys = new Set(serverEntries.map((e) => e.clientMutationId).filter(Boolean));
    // A queued entry the server already has is shown once, from the server.
    // A refused one stays visible, flagged as not saved.
    const pendingEntries = queue
      .filter((q) => q.localEntry
        && (!q.localEntry.clientMutationId || !serverKeys.has(q.localEntry.clientMutationId)))
      .map((q) => ({
        ...(q.localEntry as Entry),
        payload: { ...(q.localEntry as Entry).payload, _queueFailed: q.failed ?? null },
      }));
    const merged = [...pendingEntries, ...serverEntries];
    return merged.sort((a, b) => {
      const byTime = b.occurredAt.localeCompare(a.occurredAt);
      if (byTime !== 0) return byTime;
      /* Queued ids are negative timestamps: newer is more negative. */
      return (a.id < 0 && b.id < 0) ? a.id - b.id : b.id - a.id;
    });
  }, [serverEntries, queue]);
  const loadedCount = serverEntries.length;
  const nextOffset = extraOffset ?? (state?.entries.length ?? 0);
  const hasMoreEntries = !!state && state.access === "family"
    && hasMorePages(loadedCount, nextOffset, state.totalEntries);
  async function loadMoreEntries() {
    if (!state || loadingMore) return;
    setLoadingMore(true);
    try {
      // Cursor from server rows only: a queued entry has a negative id
      // and the server cursor schema rejects it, blocking older history.
      const oldest = serverEntries[serverEntries.length - 1];
      const page = await api.getState(oldest
        ? { limit: 1000, cursorOccurredAt: oldest.occurredAt, cursorId: oldest.id }
        : { limit: 1000, offset: nextOffset });
      const firstIds = new Set(state.entries.map((e) => e.id));
      setExtraEntries((prev) => mergeServerEntries(state.entries, [...prev, ...page.entries])
        .filter((e) => !firstIds.has(e.id)));
      setExtraOffset(nextPageOffset(nextOffset, page.entries.length));
    } catch {
      setNotice("سابقه بیشتر بارگذاری نشد؛ اینترنت را بررسی کن.");
    } finally { setLoadingMore(false); }
  }
  const liveEntries = entries.filter((e) => !e.deletedAt);

  /* One-time safe migration: unknown-carb foods remembered only on this
     phone move to the shared server list (and the backup). A local item
     is removed only after the server saved it or the offline queue holds
     it, so nothing is lost if the network is down. */
  const unknownMigrationRef = useRef("");
  useEffect(() => {
    if (!state || state.access !== "family" || !state.canWrite) return;
    const local = loadLocalUnknowns();
    if (local.length === 0) return;
    const candidates = unknownMigrationCandidates(state.unknownFoods ?? [], local);
    if (candidates.length === 0) {
      // Everything local is already shared; the phone copy can go.
      saveLocalUnknowns([]);
      return;
    }
    const key = candidates.map((c) => c.name).join("|");
    if (unknownMigrationRef.current === key) return;
    unknownMigrationRef.current = key;
    void (async () => {
      const remaining: LocalUnknownFood[] = [];
      for (const c of candidates) {
        const result = await write("addUnknownFood", {
          clientKey: newMutationId(), name: c.name,
          eaten: c.eaten, unitFa: c.unitFa,
        });
        if (result === "failed") remaining.push(c);
      }
      const migratedNames = new Set(
        candidates.filter((c) => !remaining.includes(c)).map((c) => c.name));
      saveLocalUnknowns(loadLocalUnknowns()
        .filter((u) => !migratedNames.has(u.name)));
      if (remaining.length === 0) {
        setNotice("خوراکی‌های نامشخص این گوشی به فهرست مشترک خانواده منتقل شد.");
      } else {
        unknownMigrationRef.current = "";
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [state]);

  const failedQueue = queue.filter((q) => q.failed);
  const pendingQueue = queue.filter((q) => !q.failed);

  const sEarly = state?.settings;
  const alarmSettings: AlarmSettings = sEarly?.alarms ?? DEFAULT_ALARMS;
  const hypoSessionNow = loadHypoSession();
  /* No alarms before the doctor's order exists: on first run the neutral
     placeholder schedule fired bedtime/basal alarms over the setup card. */
  const dueAlarmList = state?.access === "family" && sEarly
    && !!sEarly.settingsUpdatedAt
    ? dueAlarms({
        now, alarms: alarmSettings, basalTime: sEarly?.basalTime ?? "08:00",
        twoHourMinutes: sEarly?.twoHourMinutes ?? 120,
        entries: liveEntries.map((e) => ({
          id: e.id, clientMutationId: e.clientMutationId,
          kind: e.kind as "glucose" | "meal" | "basal" | "hypo" | "note", status: e.status, occurredAt: e.occurredAt,
          label: payloadStr(e, "label"),
          meal: payloadStr(e, "meal"),
          foodUnits: payloadNum(e, "foodUnits"),
          glucose: payloadNum(e, "glucose"),
          readings: Array.isArray((e.payload as Record<string, unknown>).readings)
            ? (e.payload as { readings: { glucose: number; at: string }[] }).readings
            : undefined,
          fatProteinHigh: payloadFatProtein(e)?.high === true, sickDay: (e.payload as Record<string, unknown>).sickDay === true
            || ((e.payload as Record<string, unknown>).snackContext as Record<string, unknown> | undefined)
              ?.illness === true,
          ketoneResult: typeof (e.payload as Record<string, unknown>).ketoneResult === "string"
            ? (e.payload as Record<string, unknown>).ketoneResult as string : null,
          glucoseContextOnly: (e.payload as Record<string, unknown>).glucoseContextOnly === true,
          fatProteinLevel: payloadFatProtein(e)?.level,
          lateCheckMinutes: payloadFatProtein(e)?.lateCheckMinutes ?? null,
        })),
        fatProtein: { ...DEFAULT_FAT_PROTEIN, ...(sEarly?.fatProtein ?? {}) },
        snoozedUntil,
        hypoStartedAt: hypoSessionNow?.startedAt ?? null,
        hypoMinutes: sEarly?.hypoMinutes ?? 15,
        hypoThreshold: sEarly?.hypoThreshold ?? 70,
        nightCheckEnabled: sEarly?.nightCheckEnabled ?? false,
        ketoneThreshold: sEarly?.ketoneThreshold ?? 250,
        ketonePersistenceMinutes: sEarly?.ketonePersistenceMinutes ?? 120,
      })
    : [];
  const dueAlarmKey = dueAlarmList.map((a) => a.id).join(",");
  useEffect(() => {
    if (!dueAlarmKey) return;
    /* D10: native alarm already rings; banner only, no second sound. */
    if (hasNativeAlarms() && nativeAlarmOk !== false) return;
    const repeatMs = Math.max(1, alarmSettings.repeatMinutes) * 60000;
    for (const alarm of dueAlarmList) {
      const last = lastAlarmAlertRef.current[alarm.id] ?? 0;
      if (Date.now() - last < repeatMs) continue;
      lastAlarmAlertRef.current[alarm.id] = Date.now();
      if (alarmSettings.vibrate) { try { navigator.vibrate?.([300, 150, 300]); } catch { /* ignore */ } }
      if (alarmSettings.sound) {
        try {
          const Ctx = window.AudioContext
            ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
          if (Ctx) {
            const ctx = new Ctx();
            [0, 0.35, 0.7].forEach((offset) => {
              const osc = ctx.createOscillator();
              const gain = ctx.createGain();
              osc.frequency.value = 880;
              gain.gain.value = 0.15;
              osc.connect(gain).connect(ctx.destination);
              osc.start(ctx.currentTime + offset);
              osc.stop(ctx.currentTime + offset + 0.25);
            });
          }
        } catch { /* sound is best-effort in the browser */ }
      }
      try {
        if ("Notification" in window && Notification.permission === "granted") {
          new Notification(`اپ دیابت ${childNameFa(sEarly)}`, { body: alarm.titleFa });
        }
      } catch { /* notification is best-effort in the browser */ }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [dueAlarmKey, now, nativeAlarmOk]);

  /* Android APK: mirror the same schedule into system local
     notifications so alarms fire with the app closed and after reboot
     (exact timing needs the exact-alarm permission; settings has the
     button). Daily slots repeat; 2-hour and hypo-retest are one-shot. */
  /* Automatic alarms from the log itself: every recorded meal/snack
     carries its own two-hour check alarm; a low reading carries the
     retest alarm. Editing or deleting the entry moves/cancels its
     alarm because the whole schedule is re-derived and re-synced. */
  const alarmEntriesLite = liveEntries.map((e) => ({
    id: e.id, clientMutationId: e.clientMutationId,
    kind: e.kind, status: e.status, occurredAt: e.occurredAt,
    label: payloadStr(e, "label"), meal: payloadStr(e, "meal"),
    foodUnits: payloadNum(e, "foodUnits"), glucose: payloadNum(e, "glucose"),
    readings: Array.isArray((e.payload as Record<string, unknown>).readings)
      ? (e.payload as { readings: { glucose: number; at: string }[] }).readings
      : undefined,
    fatProteinHigh: payloadFatProtein(e)?.high === true, sickDay: (e.payload as Record<string, unknown>).sickDay === true
      || ((e.payload as Record<string, unknown>).snackContext as Record<string, unknown> | undefined)
        ?.illness === true,
    ketoneResult: typeof (e.payload as Record<string, unknown>).ketoneResult === "string"
      ? (e.payload as Record<string, unknown>).ketoneResult as string : null,
    glucoseContextOnly: (e.payload as Record<string, unknown>).glucoseContextOnly === true,
    fatProteinLevel: payloadFatProtein(e)?.level,
    lateCheckMinutes: payloadFatProtein(e)?.lateCheckMinutes ?? null,
  }));
  const upcomingChecks = state?.access === "family" && sEarly
    ? checkAlarms({
        now, alarms: alarmSettings, twoHourMinutes: sEarly?.twoHourMinutes ?? 120,
        hypoMinutes: sEarly?.hypoMinutes ?? 15, hypoThreshold: sEarly?.hypoThreshold ?? 70,
        fatProtein: { ...DEFAULT_FAT_PROTEIN, ...(sEarly?.fatProtein ?? {}) },
        entries: alarmEntriesLite,
        hypoStartedAt: hypoSessionNow?.startedAt ?? null,
        ketoneThreshold: sEarly?.ketoneThreshold ?? 250,
        ketonePersistenceMinutes: sEarly?.ketonePersistenceMinutes ?? 120,
      })
    : [];
  const nextAlarm = (() => {
    if (!sEarly) return null;
    const basalDoneToday = liveEntries.some((e) => e.kind === "basal"
      && dayKey(new Date(e.occurredAt)) === dayKey(now));
    const candidates = upcomingAlarms({
      now, alarms: alarmSettings, basalTime: sEarly.basalTime ?? "08:00",
      twoHourMinutes: sEarly.twoHourMinutes ?? 120,
      hypoMinutes: sEarly.hypoMinutes ?? 15,
      hypoThreshold: sEarly.hypoThreshold ?? 70,
      fatProtein: { ...DEFAULT_FAT_PROTEIN, ...(sEarly.fatProtein ?? {}) },
      entries: alarmEntriesLite,
      hypoStartedAt: hypoSessionNow?.startedAt ?? null,
      nightCheckEnabled: sEarly.nightCheckEnabled ?? false,
      ketoneThreshold: sEarly.ketoneThreshold ?? 250,
      ketonePersistenceMinutes: sEarly.ketonePersistenceMinutes ?? 120,
    }).filter((a) => !(basalDoneToday && a.id.split("+").includes("basal")
      && dayKey(a.at) === dayKey(now)))
      .filter((a) => {
        /* A daily slot already recorded today (glucose entry OR meal
           with glucose) is not the next step again. */
        if (dayKey(a.at) !== dayKey(now)) return true;
        const slotMeal: Record<string, string> = {
          fasting: "breakfast", beforeLunch: "lunch",
          beforeSnack: "snack", beforeDinner: "dinner",
        };
        const slotLabels: Record<string, string[]> = {
          fasting: ["ناشتا / قبل صبحانه", "ناشتا"],
          beforeLunch: ["قبل ناهار"], beforeSnack: ["قبل میان‌وعده"],
          beforeDinner: ["قبل شام"], bedtime: ["قبل خواب"],
          night: ["۳ بامداد", "چک شب"],
        };
        return !a.id.split("+").some((id) => {
          const mealKey = slotMeal[id];
          return liveEntries.some((e) =>
            dayKey(new Date(e.occurredAt)) === dayKey(now)
            && ((e.kind === "glucose"
                && (slotLabels[id] ?? []).includes(payloadStr(e, "label") ?? ""))
              || (mealKey !== undefined && e.kind === "meal"
                && payloadNum(e, "glucose") !== null
                && payloadStr(e, "meal") === mealKey)));
        });
      })
      .filter((a) => !a.id.split("+").some(
        (id) => (snoozedUntil[id] ?? 0) > a.at.getTime()));
    return candidates[0] ?? null;
  })();
  const nativeAlarmKey = hasNativeAlarms()
    ? JSON.stringify([alarmSettings, sEarly?.basalTime ?? "08:00", sEarly?.twoHourMinutes ?? 120,
        sEarly?.hypoMinutes ?? 15, sEarly?.hypoThreshold ?? 70,
        sEarly?.fatProtein,
        alarmEntriesLite.map((e) =>
          [e.id, e.kind, e.status, e.occurredAt, e.glucose,
            e.fatProteinHigh, e.lateCheckMinutes, e.ketoneResult, e.sickDay]),
        hypoSessionNow?.timerEnd ?? 0, sEarly?.settingsUpdatedAt,
        sEarly?.nightCheckEnabled, snoozedUntil, permTick])
    : "";
  useEffect(() => {
    if (!nativeAlarmKey || !sEarly?.settingsUpdatedAt) return;
    const items: NativeAlarmItem[] = [];
    const dailyIds: Record<string, number> = {
      fasting: 1001, beforeLunch: 1002, beforeSnack: 1003,
      beforeDinner: 1004, bedtime: 1005, night: 1006, basal: 1007,
    };
    for (const slot of upcomingDailyAlarms(
      alarmSettings, sEarly?.basalTime ?? "08:00", new Date(),
      sEarly?.nightCheckEnabled ?? false)) {
      const dailyId = dailyIds[slot.id];
      if (dailyId === undefined) continue;
      /* Already recorded today: start the daily repeat tomorrow
         instead of nagging for something already done. */
      const slotLabels: Record<string, string[]> = {
        fasting: ["ناشتا / قبل صبحانه", "ناشتا"],
        beforeLunch: ["قبل ناهار"], beforeSnack: ["قبل میان‌وعده"],
        beforeDinner: ["قبل شام"], bedtime: ["قبل خواب"],
        night: ["۳ بامداد", "چک شب"],
      };
      const recordedToday = liveEntries.some((e) =>
        dayKey(new Date(e.occurredAt)) === dayKey(new Date())
        && (slot.id === "basal"
          ? e.kind === "basal"
          : (e.kind === "glucose"
              && (slotLabels[slot.id] ?? []).includes(
                String((e.payload as Record<string, unknown>).label ?? "")))
            || (e.kind === "meal" && payloadNum(e, "glucose") !== null
              && ({ fasting: "breakfast", beforeLunch: "lunch",
                    beforeSnack: "snack", beforeDinner: "dinner" } as Record<string, string>)[slot.id]
                === payloadStr(e, "meal"))));
      const at = (recordedToday || (snoozedUntil[slot.id] ?? 0) > slot.at.getTime())
        && dayKey(slot.at) === dayKey(new Date())
        ? new Date(slot.at.getTime() + 86400000) : slot.at;
      items.push({
        id: dailyId, title: slot.titleFa,
        body: `اپ دیابت ${childNameFa(sEarly)} را باز کن و ثبت کن.`,
        at, repeatDaily: true,
      });
    }
    // One-shot check alarms, repeated every repeatMinutes up to an hour
    // until the reading is recorded (recording re-syncs and cancels the
    // remaining repeats). Ids are allocated per alarm so two meals never
    // share or duplicate an alarm.
    const checkIds = nativeCheckAlarmIds(
      upcomingChecks.map((a) => a.id),
      nativeCheckRepeatCount(alarmSettings.repeatMinutes));
    upcomingChecks.forEach((alarm) => {
      const baseId = checkIds.get(alarm.id);
      if (baseId === undefined) return;
      // A daily slot within the merge window already rings for this
      // check; scheduling both would double-ring the phone. Hypo
      // retest is urgent and always rings on its own.
      if (alarm.kind !== "hypoRetest") {
        const nearDaily = items.find((i) => i.repeatDaily
          && Math.abs(i.at.getTime() - alarm.dueAt.getTime())
            <= ALARM_MERGE_WINDOW_MINUTES * 60000);
        if (nearDaily) {
          if (!nearDaily.body.includes(alarm.titleFa)) {
            nearDaily.body = `${alarm.titleFa} ${nearDaily.body}`;
          }
          return;
        }
      }
      const repeatTimes = nativeCheckRepeatTimes({
        dueAt: alarm.dueAt, now: new Date(),
        repeatMinutes: alarmSettings.repeatMinutes, kind: alarm.kind,
      });
      repeatTimes.forEach((at, r) => {
        if ((snoozedUntil[alarm.id] ?? 0) > at.getTime()) return;
        items.push({
          id: baseId + r, title: alarm.titleFa,
          body: `اپ دیابت ${childNameFa(sEarly)} را باز کن و ثبت کن.`, at,
        });
      });
    });
    void syncNativeAlarms(items, {
      sound: alarmSettings.sound, vibrate: alarmSettings.vibrate,
    }).then(setNativeAlarmOk).catch(() => setNativeAlarmOk(false));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [nativeAlarmKey]);

  /* Analysis result ready: the 30 s state refetch (and refetch on
     focus) picks it up while the app is open or on reopen; a native
     notification + banner announce it once per result. There is no
     push server, so a fully closed app cannot be woken for this —
     the notice appears on next open, never silently. */
  const analysisAtIso = sEarly?.learning?.aiAnalysis?.atIso ?? null;
  const analysisPending = !!sEarly?.learning?.aiPending;
  const analysisSeenRef = useRef<string | null>(null);
  useEffect(() => {
    if (!analysisAtIso || analysisPending) return;
    let seen: string | null = null;
    try { seen = localStorage.getItem(STORAGE_KEYS.analysisSeen); } catch { /* ignore */ }
    if (seen === analysisAtIso) return;
    const firstEver = seen === null && analysisSeenRef.current === null;
    try { localStorage.setItem(STORAGE_KEYS.analysisSeen, analysisAtIso); } catch { /* ignore */ }
    analysisSeenRef.current = analysisAtIso;
    if (firstEver) return;
    setNotice("نتیجه تحلیل آماده شد؛ در تنظیمات، بخش یادگیری و تحلیل ببینش.");
    void notifyNativeNow(
      "نتیجه تحلیل آماده شد",
      "برنامه را باز کن؛ نتیجه در بخش یادگیری و تحلیل است.",
      { sound: alarmSettings.sound, vibrate: alarmSettings.vibrate },
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [analysisAtIso, analysisPending]);


  if (!state) {
    return (
      <div className="min-h-screen bg-[var(--bg)] p-6 text-center text-[var(--text)]">
        <SafeAreaTopScrim backgroundColor="var(--bg)" />
        <p className="py-16 text-xl font-bold">
          {stateQuery.isPending ? "در حال باز شدن…" : "دفتر باز نشد؛ اتصال به سرور برقرار نشد و داده‌ای روی گوشی نیست. دوباره تلاش کن."}
        </p>
        {!stateQuery.isPending && (
          <div className="space-y-3">
            <button type="button" aria-label="دوباره تلاش کن" onClick={() => void stateQuery.refetch()}
              className="rounded-[var(--radius)] bg-[var(--accent)] px-6 py-4 text-lg font-bold text-[var(--on-accent)]">
              دوباره تلاش کن
            </button>
            {isNativeShell() && (
              <button type="button" aria-label="باز کردن حالت محلی همین گوشی"
                onClick={() => { disconnectSync(); void stateQuery.refetch(); }}
                className="block mx-auto rounded-[var(--radius)] bg-[var(--surface)] px-6 py-4 text-lg font-bold border border-[var(--border)]">
                باز کردن حالت محلی همین گوشی
              </button>
            )}
          </div>
        )}
      </div>
    );
  }
  const s = state.settings;

  function openHypo(glucose: number | null) { setHypoGlucose(glucose); setView("hypo"); }
  function goMeal(meal: MealKey) {
    setMealPreset({ meal, nonce: Date.now() });
    setView("meal");
  }
  function goGlucose(label: string) {
    setGlucosePreset({ label, nonce: Date.now() });
    setView("glucose");
  }

  if (state.access !== "family") {
    return (
      <div className="min-h-screen bg-[var(--bg)] p-4 text-[var(--text)]">
        <SafeAreaTopScrim backgroundColor="var(--bg)" />
        <main className="mx-auto w-full max-w-[560px] space-y-4 pt-8">
          <Card tone="danger">
            <h2 className="text-2xl font-bold">دفتر {childNameFa(s)} قفل است</h2>
            <p className="mt-2 text-lg">
              دسترسی خانواده تأیید نشده است؛ برای همین هیچ قند، غذا یا انسولینی نشان داده نمی‌شود
              و ثبت و محاسبه هم قفل است. این صفحه خالی نیست؛ دفتر فقط با حساب خانواده باز می‌شود.
            </p>
            <p className="mt-2 font-bold">قدم بعدی: با همان حسابی وارد شو که خانواده با آن دفتر را باز می‌کند، بعد دوباره تلاش کن.</p>
            {state.accessMessage && <p className="mt-2 text-sm text-[var(--dim)]">{state.accessMessage}</p>}
          </Card>
          <BigButton onClick={() => void stateQuery.refetch()}>دوباره تلاش کن</BigButton>
          <Card tone="warn">
            <p className="font-bold">اگر همین حالا نشانه افت قند دارد:</p>
            <p>اگر بیهوش است، تشنج دارد یا نمی‌تواند ببلعد، هیچ چیز از دهان نده و همین حالا اورژانس بگیر.
              وگرنه طبق برنامه‌ای که پزشک به خانواده داده عمل کن؛ این صفحه بدون دسترسی خانواده دوز حساب نمی‌کند.</p>
          </Card>
          <button type="button" aria-label="پاک کردن داده ذخیره‌شده روی این گوشی"
            onClick={() => {
              localStorage.removeItem(CACHE_KEY);
              setNotice("داده ذخیره‌شده روی این گوشی پاک شد.");
            }}
            className="w-full py-2 font-bold text-[var(--dim)]">
            پاک کردن داده ذخیره‌شده روی این گوشی
          </button>
          {notice && <p role="status" className="rounded-[var(--radius)] bg-[var(--accent-soft)] px-4 py-3 font-bold">{notice}</p>}
        </main>
      </div>
    );
  }
  const supplies = s.supplies;
  const supplyWarnings: string[] = [];
  if (supplies) {
    /* D7: zero counts warn only after the manager actually counted;
       a fresh install must not false-alarm. */
    const counted = typeof supplies.countedAt === "string"
      && supplies.countedAt.length > 0;
    if (counted && supplies.strips <= supplies.lowStrips) {
      supplyWarnings.push(supplies.strips === 0
        ? "نوار قند تمام شده است؛ همین امروز تهیه کن."
        : `نوار قند کم شده: ${faNum(supplies.strips)} عدد مانده.`);
    }
    if (counted && supplies.needles <= supplies.lowNeedles) {
      supplyWarnings.push(supplies.needles === 0
        ? "سوزن قلم تمام شده است؛ همین امروز تهیه کن."
        : `سوزن قلم کم شده: ${faNum(supplies.needles)} عدد مانده.`);
    }
    if (counted && supplies.rapidPens === 0) supplyWarnings.push("قلم انسولین سریع تمام شده است؛ همین امروز تهیه کن.");
    else if (supplies.rapidPens === 1) supplyWarnings.push("فقط یک قلم انسولین سریع مانده است.");
    if (counted && supplies.basalPens === 0) supplyWarnings.push("قلم انسولین پایه تمام شده است؛ همین امروز تهیه کن.");
    else if (supplies.basalPens === 1) supplyWarnings.push("فقط یک قلم انسولین پایه مانده است.");
    const soon = (dateStr: string, label: string) => {
      if (!dateStr) return;
      const days = (new Date(dateStr).getTime() - Date.now()) / 86400000;
      if (days < 0) supplyWarnings.push(`${label} گذشته است؛ استفاده نکن و با داروخانه/دکتر چک کن.`);
      else if (days <= 14) supplyWarnings.push(`${label} نزدیک است (${faNum(Math.ceil(days))} روز دیگر).`);
    };
    soon(supplies.penExpiryDate, "تاریخ انقضای قلم");
    soon(supplies.stripExpiryDate, "تاریخ انقضای نوار قند");
    /* D18: opened pen in use max 28 days. */
    if (supplies.penOpenedDate) {
      const openedMs = new Date(supplies.penOpenedDate).getTime();
      if (Number.isFinite(openedMs)) {
        const daysLeft = Math.ceil((openedMs + 28 * 86400000 - Date.now()) / 86400000);
        if (daysLeft < 0) supplyWarnings.push("قلم بازشده بیش از ۲۸ روز است که استفاده می‌شود؛ قلم تازه باز کن.");
        else if (daysLeft <= 3) supplyWarnings.push(`قلم بازشده ${faNum(daysLeft)} روز دیگر به ۲۸ روز می‌رسد؛ قلم تازه آماده کن.`);
      }
    }
  }

  /* Short one-line labels + icons: the full names wrapped and clipped
     in six columns («غذا و انسولین» over two lines, «آموزش» at the edge).
     Full names stay in aria-labels. */
  const nav: { key: View; label: string; short: string; icon: string }[] = [
    { key: "home", label: "خانه", short: "خانه", icon: "home" },
    { key: "glucose", label: "ثبت قند", short: "قند", icon: "droplet" },
    { key: "meal", label: "غذا و انسولین", short: "غذا", icon: "utensils" },
    { key: "log", label: "دفتر", short: "دفتر", icon: "book" },
    { key: "reports", label: "گزارش‌ها", short: "گزارش", icon: "chart" },
    { key: "learn", label: "آموزش", short: "آموزش", icon: "cap" },
  ];

  return (
    <div className={`min-h-screen bg-[var(--bg)] text-[var(--text)] ${night || view === "night" ? "night" : ""}`}>
      <SafeAreaTopScrim backgroundColor="var(--bg)" />
      {/* Top safe area: in the Android WebView env(safe-area-inset-top)
          can report 0 while the app runs edge-to-edge under the status
          bar/notch, which clipped the Tehran clock and night button on
          the family phone. The native shell therefore keeps a fixed
          minimum top padding; browsers use the real inset. */}
      <main className="mx-auto w-full max-w-[760px] px-4 pb-36"
        style={{
          ...fontScaleStyle(fontScales.main),
          paddingTop: `calc(max(env(safe-area-inset-top, 0px), ${isNativeShell() ? "2.75rem" : "0px"}) + 0.75rem)`,
        }}>
        <div className="no-print mb-3 flex flex-wrap items-center justify-center gap-1.5">
          <button type="button" aria-label={night ? "حالت روز" : "حالت شب"} onClick={() => {
            if (night) {
              setNight(false);
              if (view === "night") setView(prevView === "night" ? "home" : prevView);
            }
            else { setPrevView(view); setNight(true); setView("night"); }
          }}
            className="flex min-h-12 items-center gap-1 whitespace-nowrap rounded-full bg-[var(--surface2)] px-2 py-1.5 text-sm font-bold border border-[var(--border)]">
            <NavIcon name={night ? "sun" : "moon"} />
            {night ? "روز" : "شب"}
          </button>
          <p className="whitespace-nowrap rounded-full bg-[var(--surface2)] px-2 py-2 text-sm font-bold text-[var(--text)] border border-[var(--border)]"
            aria-label="ساعت تهران">
            تهران {fmtTime(now.toISOString())}
          </p>
          <button type="button" aria-label="ظاهر برنامه" aria-expanded={appearanceOpen}
            onClick={() => setAppearanceOpen((v) => !v)}
            className="flex min-h-12 min-w-12 items-center justify-center gap-1 whitespace-nowrap rounded-full bg-[var(--surface2)] px-2 py-1.5 text-sm font-bold border border-[var(--border)]">
            <NavIcon name="type" />
            ظاهر
          </button>
          <button type="button" aria-label="تنظیمات مدیر" onClick={() => setView("settings")}
            className="flex min-h-12 items-center gap-1 whitespace-nowrap rounded-full bg-[var(--surface2)] px-2 py-1.5 text-sm font-bold border border-[var(--border)]">
            <NavIcon name="sliders" />
            تنظیمات
          </button>
        </div>

        {appearanceOpen && (
          <Card>
            <p className="mb-2 font-bold">ظاهر برنامه</p>
            <p className="mb-2">اندازه نوشته‌ها</p>
            <div className="flex flex-wrap gap-2">
              {([["جمع‌وجور", 0.92], ["معمولی", 1], ["درشت", 1.18]] as const).map(([label, scale]) => (
                <Chip key={label} label={label}
                  active={Math.abs(fontScales.main - scale) < 0.01}
                  onClick={() => saveFontScales({
                    overall: scale, main: scale, dose: scale, food: scale, log: scale,
                  })} />
              ))}
            </div>
            <p className="mt-2 text-base">نمونه: قند قبل غذا و جمع سبد با همین اندازه دیده می‌شود.</p>
            <div className="mt-3 flex flex-wrap gap-2">
              <Chip label="حالت روز" active={!night}
                onClick={() => { setNight(false); if (view === "night") setView("home"); }} />
              <Chip label="حالت شب" active={night}
                onClick={() => { setPrevView(view === "night" ? "home" : view); setNight(true); setView("night"); }} />
              <Chip label="بستن" active={false} onClick={() => setAppearanceOpen(false)} />
            </div>
          </Card>
        )}

        {/* Home already shows the same task as «قدم بعدی» with its
            action button; the alarm banner there duplicated it
            (1.8.9 UX walk). Banner stays on other views. */}
        {dueAlarmList.length > 0 && view !== "home" && view !== "glucose" && view !== "meal" && view !== "hypo" && (
          <div className="no-print mb-3 space-y-2">
            {dueAlarmList.map((alarm) => (
              <Card key={alarm.id} tone="warn">
                <p className="text-lg font-bold">{alarm.titleFa}</p>
                <div className="mt-2 flex flex-wrap gap-2">
                  <button type="button" aria-label={`انجام شد: ${alarm.titleFa}`}
                    onClick={() => {
                      if (alarm.action.startsWith("glucose:")) goGlucose(alarm.action.slice(8));
                      else if (alarm.action === "hypo") openHypo(null);
                      else setView("home");
                    }}
                    className="rounded-full bg-[var(--accent)] px-5 py-2 font-bold text-[var(--on-accent)]">
                    الان انجام می‌دهم
                  </button>
                  <button type="button" aria-label={`تعویق آلارم: ${alarm.titleFa}`}
                    onClick={() => snoozeAlarm(alarm.id, alarmSettings.repeatMinutes)}
                    className="rounded-full bg-[var(--surface2)] px-5 py-2 font-bold border border-[var(--border)]">
                    {faNum(alarmSettings.repeatMinutes)} دقیقه دیگر یادآوری کن
                  </button>
                  {alarm.action !== "hypo" && alarm.id !== "basal" && (
                  <button type="button" aria-label={`رد کردن آلارم: ${alarm.titleFa}`}
                    onClick={() => snoozeAlarm(alarm.id, alarm.id === "bedtime" || alarm.id === "night" ? 60 : 12 * 60)}
                    className="rounded-full bg-[var(--surface2)] px-5 py-2 font-bold border border-[var(--border)]">
                    رد کن
                  </button>
                  )}
                </div>
              </Card>
            ))}
          </div>
        )}
        {supplyWarnings.length > 0 && view === "home" && (
          <div className="no-print mb-3">
            <Card tone="warn">
              <ul className="list-inside list-disc space-y-1 font-bold">
                {supplyWarnings.map((w) => <li key={w}>{w}</li>)}
              </ul>
            </Card>
          </div>
        )}
        {!stateQuery.data && (
          <div className="no-print mb-3">
            <Card tone="warn">
              <p className="font-bold">به سرور وصل نشد؛ آخرین داده ذخیره‌شده روی همین گوشی را می‌بینی.</p>
              <p className="text-sm">ثبت شد روی همین گوشی می‌ماند؛ وقتی اتصال برگشت خودش فرستاده می‌شود. چیزی پاک نمی‌شود.</p>
            </Card>
          </div>
        )}
        {!state.canWrite && (
          <div className="no-print mb-3">
            <Card tone="warn">
              <p className="font-bold">دسترسی شما فقط خواندنی است؛ ثبت تازه ذخیره نمی‌شود.</p>
            </Card>
          </div>
        )}
        {/* On local first run the setup card below already says this;
            showing both warnings stacked two red/brown cards. */}
        {state.settingsCorrupt && !(isLocalMode() && !s.settingsUpdatedAt) && (
          <div className="no-print mb-3">
            <Card tone="danger">
              <p className="font-bold">تنظیمات پزشک خوانا نیست؛ محاسبه و ثبت دوز قفل است.</p>
              <p>عددهای پیش‌فرض جای دستور پزشک را نگرفته‌اند. مدیر باید در تنظیمات، دستور پزشک را دوباره ذخیره کند.</p>
            </Card>
          </div>
        )}
        {!!getApiEndpointOverride() && view === "home" && !!stateQuery.data && (
          <div className="no-print mb-3">
            <Card tone={syncStatus.lastErrorFa ? "warn" : "plain"}>
              <p className="font-bold">
                {syncStatus.lastErrorFa
                  ?? (syncStatus.lastSyncAt
                    ? `همگام‌سازی انجام شده؛ آخرین بار ساعت ${fmtTime(syncStatus.lastSyncAt)} تهران.`
                    : "همگام‌سازی با سرور خانواده هنوز انجام نشده است.")}
              </p>
              <p className="text-sm text-[var(--dim)]">
                {pendingQueue.length > 0
                  ? `${faNum(pendingQueue.length)} ثبت در صف ارسال است و خودش فرستاده می‌شود.`
                  : "صف ارسال خالی است."}
                {" "}اگر سرور قطع باشد، ثبت و محاسبه و آلارم روی همین گوشی ادامه دارد.
              </p>
            </Card>
          </div>
        )}
        {pendingQueue.length > 0 && (
          <div className="no-print mb-3">
            <Card tone="warn">
              <p className="font-bold">{faNum(pendingQueue.length)} ثبت هنوز روی سرور ذخیره نشده (در صف ارسال).</p>
              <button type="button" aria-label="فرستادن ثبت‌های آفلاین" onClick={() => void syncQueue()}
                className="mt-2 rounded-full bg-[var(--warn)] px-4 py-2 font-bold text-[var(--on-warn)]">الان بفرست</button>
            </Card>
          </div>
        )}
        {failedQueue.length > 0 && (
          <div className="no-print mb-3">
            <Card tone="danger">
              <p className="text-lg font-bold">صندوق ثبت‌های ذخیره‌نشده ({faNum(failedQueue.length)})</p>
              <p className="text-sm">این‌ها روی سرور ذخیره نشده‌اند؛ تنها نسخه‌شان همین‌جاست. دلیل هرکدام نوشته شده.</p>
              <ul className="mt-2 space-y-3">
                {failedQueue.map((q, i) => (
                  <li key={String(q.args.clientMutationId ?? i)} className="border-t border-[var(--danger)] pt-2">
                    <p className="font-bold">
                      {q.localEntry ? entryTitle(q.localEntry) : q.action}
                      {q.localEntry ? ` — ساعت ${fmtTime(q.localEntry.occurredAt)}` : ""}
                    </p>
                    <p className="text-sm">دلیل قبول نشدن: {q.failed}</p>
                    <div className="mt-1 flex gap-2">
                      <button type="button" aria-label="تلاش دوباره برای ثبت ذخیره‌نشده"
                        onClick={() => {
                          const cleared = loadQueue().map((x) => (x === q || x.args.clientMutationId === q.args.clientMutationId
                            ? { ...x, failed: undefined, failedAt: undefined } : x));
                          saveQueue(cleared); setQueue(cleared);
                          void syncQueue(true, String(q.args.clientMutationId ?? ""));
                        }}
                        className="rounded-full bg-[var(--danger)] px-4 py-2 font-bold text-[var(--on-danger)]">
                        تلاش دوباره
                      </button>
                      {q.action === "addEntry" && (
                        <button type="button" aria-label="ثبت ذخیره‌نشده را با دلیل ثبت کن"
                          onClick={() => {
                            const reason = window.prompt(
                              "دلیل ثبت این مورد چیست؟ مثلاً وعده دوم واقعی / دستور پزشک");
                            if (!reason || reason.trim().length < 2) return;
                            const retryId = newMutationId();
                            const next = loadQueue().map((x) => {
                              if (x.args.clientMutationId !== q.args.clientMutationId) return x;
                              const payload = {
                                ...((x.args.payload ?? {}) as Record<string, unknown>),
                                duplicateReason: reason.trim(),
                                overrideReason: reason.trim(),
                              };
                              return {
                                ...x, failed: undefined, failedAt: undefined,
                                args: {
                                  ...x.args, payload,
                                  clientMutationId: retryId,
                                },
                              };
                            });
                            saveQueue(next); setQueue(next);
                            void syncQueue(true, retryId);
                          }}
                          className="rounded-full bg-[var(--warn)] px-4 py-2 font-bold text-[var(--on-warn)]">
                          با دلیل ثبت کن
                        </button>
                      )}
                      {confirmDeleteQueueId === String(q.args.clientMutationId ?? i) ? (
                        <>
                          <span className="font-bold text-[var(--danger)]">
                            تنها نسخه این ثبت است و روی سرور نیست؛ حذفش دائمی است.
                          </span>
                          <button type="button" aria-label="بله، ثبت ذخیره‌نشده دائمی حذف شود"
                            onClick={() => {
                              const rest = loadQueue().filter(
                                (x) => x.args.clientMutationId !== q.args.clientMutationId);
                              saveQueue(rest); setQueue(rest);
                              setConfirmDeleteQueueId(null);
                            }}
                            className="rounded-full bg-[var(--danger)] px-4 py-2 font-bold text-[var(--on-danger)]">
                            بله، دائمی حذف کن
                          </button>
                          <button type="button" aria-label="حذف ثبت ذخیره‌نشده لغو شود"
                            onClick={() => setConfirmDeleteQueueId(null)}
                            className="rounded-full bg-[var(--surface2)] px-4 py-2 font-bold border border-[var(--border)]">
                            نه
                          </button>
                        </>
                      ) : (
                        <button type="button" aria-label="حذف ثبت ذخیره‌نشده از صندوق"
                          onClick={() => setConfirmDeleteQueueId(
                            String(q.args.clientMutationId ?? i))}
                          className="rounded-full bg-[var(--surface2)] px-4 py-2 font-bold border border-[var(--border)]">
                          از صندوق حذف کن
                        </button>
                      )}
                    </div>
                  </li>
                ))}
              </ul>
            </Card>
          </div>
        )}
        {notice && (
          <p role="status" className="no-print mb-3 rounded-[var(--radius)] bg-[var(--accent-soft)] px-4 py-3 text-base font-bold">
            {notice}
            <button type="button" aria-label="بستن پیام" onClick={() => setNotice("")} className="float-left px-2">×</button>
          </p>
        )}

        {isLocalMode() && s.settingsUpdatedAt && view === "home" && (
          <div className="no-print mb-3">
            {/* One line on the daily path; the full explanation stays
                one tap away instead of pushing «قدم بعدی» down daily. */}
            <Card tone="warn">
              <p className="font-bold">حالت محلی این گوشی است؛ دفتر با گوشی دیگر همگام نیست.</p>
              <details className="mt-1">
                <summary className="cursor-pointer font-bold">یعنی چه؟</summary>
                <p className="mt-1 text-sm">
                  همه ثبت‌ها فقط روی همین گوشی می‌مانند و رمزگذاری‌شده نیستند؛
                  گوشی را با رمز یا اثر انگشت قفل نگه دار. برای همگام‌سازی خانواده،
                  مدیر باید آدرس سرور خانواده را در تنظیمات مدیر وارد کند.
                  از دفتر پشتیبان بگیر تا اگر گوشی گم شد، ثبت‌ها نروند.
                </p>
              </details>
            </Card>
          </div>
        )}
        {!s.settingsUpdatedAt
          && view !== "settings" && view !== "emergency" && view !== "hypo" ? (
          <div className="space-y-4">
            <Card tone="warn">
              <h2 className="text-2xl font-bold">اول دستور پزشک را وارد کن</h2>
              <p className="mt-2 text-lg">
                هنوز هیچ دستور پزشکی در برنامه ثبت نشده است.
                مدیر باید در تنظیمات، انسولین پایه، ضریب غذا، مرز اصلاحی و
                متن درمان افت قند را از روی دستور پزشک وارد کند؛ تا آن وقت
                محاسبه و ثبت دوز قفل است تا عدد اشتباه داده نشود.
              </p>
              <p className="mt-2">
                اگر همین حالا نشانه افت قند دارد، طبق برنامه‌ای که پزشک به
                خانواده داده عمل کن؛ بیهوشی، تشنج یا ناتوانی در بلع یعنی
                اورژانس فوری و هیچ چیز از دهان نده.
              </p>
            </Card>
            <BigButton onClick={() => setView("settings")}>
              وارد کردن دستور پزشک در تنظیمات مدیر
            </BigButton>
            <BigButton variant="soft" onClick={() => setView("emergency")}>
              کارت اضطراری
            </BigButton>
          </div>
        ) : (
        <>
        {view === "home" && (
          <HomeView s={s} entries={liveEntries} now={now} go={setView} openHypo={openHypo}
            write={write} goMeal={goMeal} goGlucose={goGlucose} nextAlarm={nextAlarm}
            fontScales={fontScales} saveFontScales={saveFontScales} nativeAlarmOk={nativeAlarmOk}
            showFirstRunAppearance={showFirstRunAppearance}
            dismissFirstRunAppearance={dismissFirstRunAppearance}
            snoozeAlarm={snoozeAlarm} />
        )}
        {view === "glucose" && (
          <GlucoseView key={glucosePreset.nonce} s={s} write={write} openHypo={openHypo}
            go={setView} initialLabel={glucosePreset.label} entries={liveEntries} />
        )}
        {view === "meal" && (
          <MealView key={mealPreset.nonce} s={s} state={state} entries={liveEntries}
            write={write} openHypo={openHypo} go={setView} initialMeal={mealPreset.meal}
            fontScales={fontScales} setNotice={setNotice} />
        )}
        {view === "log" && (
          <div style={fontScaleStyle(fontScales.log)}>
            <LogView s={s} entries={entries} write={write} go={setView}
              hasMore={hasMoreEntries} loadingMore={loadingMore}
              onLoadMore={() => void loadMoreEntries()} totalEntries={state.totalEntries} />
          </div>
        )}
        {(view === "reports" || view === "report") && (
          <div style={fontScaleStyle(fontScales.log)}>
            <ReportsView s={s} entries={liveEntries} state={state} go={setView}
              hasMore={hasMoreEntries} loadingMore={loadingMore}
              onLoadMore={() => void loadMoreEntries()} />
          </div>
        )}
        {view === "emergency" && (
          <EmergencyView s={s} go={setView} openHypo={openHypo} />
        )}
        {view === "learn" && <LearnView state={state} write={write} />}
        {view === "settings" && (
          <SettingsView s={s} state={state} write={write} setNotice={setNotice} invalidate={invalidate}
            fontScales={fontScales} saveFontScales={saveFontScales} entries={liveEntries} />
        )}
        {view === "night" && (
          <NightView s={s} entries={liveEntries} openHypo={openHypo} go={setView} write={write}
            goGlucose={goGlucose}
            exitNight={() => { setNight(false); setView(prevView === "night" ? "home" : prevView); }} />
        )}
        {view === "hypo" && (
          <HypoView s={s} initialGlucose={hypoGlucose} write={write} go={setView} />
        )}
        </>
        )}

        <p className="mt-8 text-center text-sm text-[var(--dim)]">
          این اپ جای پزشک نیست؛ فقط دستور پزشک شما را حساب می‌کند. اگر شک داری، اول با تیم درمان تماس بگیر.
        </p>
      </main>

      {/* Bottom safe area gets the same native-shell minimum as the top:
          the gesture bar must never cover the navigation labels. */}
      <nav aria-label="ناوبری اصلی"
        className="no-print fixed inset-x-0 bottom-0 z-10 border-t border-[var(--border)] bg-[var(--surface)]"
        style={{
          paddingBottom: `calc(max(env(safe-area-inset-bottom, 0px), ${isNativeShell() ? "0.85rem" : "0px"}) + 0.35rem)`,
        }}>
        <div className="mx-auto grid max-w-[760px] grid-cols-6 px-1 pt-1.5">
          {nav.map((n) => {
            const active = view === n.key
              || (n.key === "reports" && view === "report");
            return (
              <button key={n.key} type="button" aria-label={n.label}
                aria-current={active ? "page" : undefined}
                onClick={() => {
                  if (n.key === "meal") goMeal(smartMealDefault(new Date(),
                    liveEntries.map((e) => ({ kind: e.kind, status: e.status,
                      occurredAt: e.occurredAt, meal: payloadStr(e, "meal") })),
                    mealFromClock()));
                  else if (n.key === "glucose") goGlucose("");
                  else setView(n.key);
                }}
                className="flex min-h-14 flex-col items-center justify-center gap-0.5 px-0.5 py-1">
                <span className={`flex flex-col items-center gap-0.5 whitespace-nowrap rounded-2xl px-2.5 py-1 text-sm font-bold ${active
                  ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                  : "text-[var(--dim)]"}`}>
                  <NavIcon name={n.icon} />
                  {n.short}
                </span>
              </button>
            );
          })}
        </div>
      </nav>
    </div>
  );
}

type WriteResult = "saved" | "queued" | "failed";
type WriteFn = (
  action: string, args: Record<string, unknown>, localEntry?: Entry,
  onError?: (message: string, code?: string) => void,
) => Promise<WriteResult>;

function tempEntry(
  kind: Entry["kind"], status: string, payload: Record<string, unknown>, occurredAtIso?: string,
): Entry {
  const nowIso = new Date().toISOString();
  return {
    id: -Date.now(), kind, status, occurredAt: occurredAtIso ?? nowIso, payload,
    clientMutationId: null,
    history: [], deletedAt: null, corrupt: false, createdAt: nowIso, updatedAt: nowIso,
  };
}
function payloadNum(e: Entry, key: string): number | null {
  const v = e.payload[key];
  return typeof v === "number" ? v : null;
}
function payloadStr(e: Entry, key: string): string {
  const v = e.payload[key];
  return typeof v === "string" ? v : "";
}
function payloadFatProtein(e: Entry): {
  high?: boolean; level?: string; knownFatG?: number; knownProteinG?: number;
  unknownCount?: number; tipDoneCount?: number; lateCheckMinutes?: number;
  messageFa?: string | null; detailFa?: string;
} | null {
  const v = e.payload.fatProtein;
  return v && typeof v === "object"
    ? v as Record<string, unknown> as ReturnType<typeof payloadFatProtein>
    : null;
}

/* ---------- pending meal confirmation (H3) ---------- */
export function pendingOutcome(e: Entry): string {
  const snap = e.payload.snackRule as { outcome?: string } | null;
  return typeof snap?.outcome === "string" ? snap.outcome : "";
}
export function pendingDose(e: Entry): number {
  const outcome = pendingOutcome(e);
  /* Blocked meals store finalUnits 0 and the plain formula; normal
     pending meals store the snack-rule dose in finalUnits, which is
     what the caregiver was shown and must confirm. */
  if (outcome === "ask" || outcome === "recheck") {
    return payloadNum(e, "formulaUnits") ?? payloadNum(e, "finalUnits") ?? 0;
  }
  return payloadNum(e, "finalUnits") ?? payloadNum(e, "formulaUnits") ?? 0;
}
function PendingMealConfirm(props: {
  entry: Entry; duplicate: boolean; write: WriteFn;
  onError?: (message: string) => void;
}) {
  const e = props.entry;
  const blocked = pendingOutcome(e) === "ask" || pendingOutcome(e) === "recheck";
  const dose = pendingDose(e);
  const [reason, setReason] = useState("");
  const [pin, setPin] = useState("");
  const [error, setError] = useState("");
  const [serverDuplicate, setServerDuplicate] = useState(false);
  const duplicate = props.duplicate || serverDuplicate;
  const queued = e.id < 0;
  const overrideReady = !blocked || (reason.trim().length >= 2 && pin.trim().length >= 4);
  const duplicateReady = !duplicate || reason.trim().length >= 2;
  async function confirm(status: "injected" | "no_insulin" | "not_injected") {
    setError("");
    const needsOverride = blocked && status !== "not_injected";
    const payload: Record<string, unknown> = {
      ...e.payload,
      formulaUnits: dose,
      finalUnits: status === "injected" ? dose
        : status === "no_insulin" ? 0
        : (payloadNum(e, "finalUnits") ?? 0),
      actualUnits: status === "injected" ? dose : null,
      duplicateReason: status === "injected" && duplicate
        ? reason.trim() : (e.payload.duplicateReason ?? null),
      snackOverride: needsOverride
        ? { confirmedByManager: true, reason: reason.trim() }
        : (e.payload.snackOverride ?? null),
    };
    const ok = await props.write("updateEntry", {
      id: e.id, status, payload, actor: "خانواده",
      ...(needsOverride ? { managerPin: pin.trim() } : {}),
    }, undefined, (msg, code) => {
      if (code === "duplicate_rapid"
        || msg.includes("انسولین سریع قبلاً") || msg.includes("دلیل را بنویس")) {
        setServerDuplicate(true);
      }
      setError(msg); props.onError?.(msg);
    });
    if (ok !== "failed") { setReason(""); setPin(""); }
  }
  return (
    <div className="mt-2">
      <p className="font-bold">
        {blocked
          ? `این وعده در حالت «بپرس/دوباره بگیر» نگه داشته شده. عدد فرمول ${faNum(dose, 1)} واحد انسولین است؛ تأییدش فقط با رمز مدیر و دلیل نوشته‌شده ممکن است.`
          : `مقدار حساب‌شده ${faNum(dose, 1)} واحد انسولین است.`}
      </p>
      {duplicate && (
        <p className="mt-2 font-bold text-[var(--warn)]">
          هشدار دوز تکراری: در این بازه انسولین سریع دیگری زده شده. برای تأیید، دلیل را بنویس.
        </p>
      )}
      {(blocked || duplicate) && (
        <input aria-label="دلیل تصمیم مدیر برای وعده نگه‌داشته‌شده" value={reason}
          onChange={(ev) => setReason(ev.target.value)}
          placeholder="دلیل تصمیم چیست؟ مثلاً با پدر صحبت شد"
          className="mt-2 w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
      )}
      {blocked && (
        <NumericInput aria-label="رمز مدیر برای تأیید وعده نگه‌داشته‌شده" type="password"
          integer autoComplete="off" value={pin}
          onChange={setPin}
          placeholder="رمز مدیر"
          className="mt-2 w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3 text-center text-xl font-bold" />
      )}
      {error && <p role="alert" className="mt-2 font-bold text-[var(--danger)]">ذخیره نشد: {error}</p>}
      {queued && (
        <p className="mt-2 font-bold text-[var(--warn)]">
          این وعده هنوز در صف ارسال است؛ وقتی روی سرور ذخیره شد، تأییدش اینجا ممکن می‌شود.
        </p>
      )}
      <div className="mt-3 grid grid-cols-2 gap-3">
        <BigButton disabled={queued || !overrideReady || !duplicateReady}
          onClick={() => void confirm("injected")}>
          زدم ({faNum(dose, 1)} واحد)
        </BigButton>
        <BigButton variant="soft" disabled={queued}
          onClick={() => void confirm("not_injected")}>
          نزدم
        </BigButton>
      </div>
      {blocked && (
        <div className="mt-3">
          <BigButton variant="soft" disabled={queued || !overrideReady}
            onClick={() => void confirm("no_insulin")}>
            بدون انسولین ثبت کن (با تأیید مدیر)
          </BigButton>
        </div>
      )}
    </div>
  );
}

/* ---------- home: next step ---------- */
function HomeView(props: {
  s: Settings; entries: Entry[]; now: Date; go: (v: View) => void;
  openHypo: (g: number | null) => void; write: WriteFn;
  goMeal: (m: MealKey) => void; goGlucose: (label: string) => void;
  nextAlarm: { titleFa: string; at: Date } | null;
  fontScales: FontScales; saveFontScales: (f: FontScales) => void;
  nativeAlarmOk: boolean | null;
  showFirstRunAppearance: boolean; dismissFirstRunAppearance: () => void;
  snoozeAlarm: (id: string, minutes: number) => void;
}) {
  const { s, entries, now } = props;
  const [basalConfirm, setBasalConfirm] = useState(false);
  const [basalReason, setBasalReason] = useState("");
  const [basalManual, setBasalManual] = useState(false);
  const [basalWall, setBasalWall] = useState("");
  const [basalTimeErr, setBasalTimeErr] = useState("");
  const [homeError, setHomeError] = useState("");
  const [bedtimeResult, setBedtimeResult] = useState<BedtimeDecision | null>(null);
  const hypoSession = loadHypoSession();
  const today = dayKey(now);
  const lastReadingHome = lastMeasuredReading(entries);
  const lastRapid = entries.find((e) => e.kind === "meal" && e.status === "injected" && (e.payload as Record<string, unknown>).unverifiedImport !== true && !(e.payload as Record<string, unknown>)._queueFailed);
  const lastMealAny = entries.find((e) => e.kind === "meal");
  const basalToday = entries.find((e) => {
    if (e.kind !== "basal" || dayKey(new Date(e.occurredAt)) !== today) return false;
    const parts = tehranParts(new Date(e.occurredAt));
    return parts.hour * 60 + parts.minute >= timeToMinutes(s.basalTime) - 240;
  });
  const pendingMeal = entries.find((e) => e.kind === "meal" && e.status === "pending");

  /* One clear next stage from the log, never a clock guess: a meal
     registered today never shows its start card again; the next
     stage is its two-hour check / bedtime / basal / next meal,
     whichever the alarm schedule puts first (next-step.ts). */
  const nextStep = decideNextStep({
    now,
    entries: entries.map((e) => ({
      kind: e.kind, status: e.status, occurredAt: e.occurredAt,
      meal: payloadStr(e, "meal"), label: payloadStr(e, "label"),
      foodUnits: payloadNum(e, "foodUnits"),
      glucose: payloadNum(e, "glucose"),
    })),
    basalTime: s.basalTime, bedtimeTime: s.bedtimeTime,
    twoHourMinutes: s.twoHourMinutes,
    nightCheckEnabled: s.nightCheckEnabled,
    nightCheckTime: s.nightCheckTime,
    reminders: s.reminders,
    nextAlarm: props.nextAlarm,
  });
  // Every due-now item is shown at once: an overdue basal must not
  // hide a due glucose test (and the other way round). A future
  // stage is never stacked under due items.
  const dueItems: { title: string; label: string; action: () => void }[] = [];
  for (const kind of nextStep.due) {
    if (kind === "basal") dueItems.push({
      title: `انسولین پایه عقب افتاده: ${faNum(s.basalUnits, 1)} واحد انسولین پایه (ساعت ${faText(s.basalTime)} تهران).`,
      label: "ثبت انسولین پایه", action: () => setBasalConfirm(true),
    });
    if (kind === "night") dueItems.push({
      title: "وقت تست قند شب است (طبق برنامه پزشک).",
      label: "ثبت قند شب", action: () => props.goGlucose("۳ بامداد"),
    });
    if (kind === "twoHour") dueItems.push({
      title: "وقت تست قند دو ساعت بعد غذا است.",
      label: "ثبت قند", action: () => props.goGlucose("دو ساعت بعد غذا"),
    });
    if (kind === "bedtime") dueItems.push({
      title: "قبل خواب، قند را بگیر.",
      label: "ثبت قند قبل خواب", action: () => props.goGlucose("قبل خواب"),
    });
  }
  if (dueItems.length === 0 && nextStep.mealStart) {
    const meal = nextStep.mealStart;
    dueItems.push({
      title: meal === "snack"
        ? "برای میان‌وعده اول خوراکی را انتخاب کن؛ برنامه می‌گوید قند تازه لازم است یا نه."
        : `برای ${MEAL_LABELS[meal]} اول قند را بگیر، بعد غذا را انتخاب کن.`,
      label: meal === "snack" ? "شروع میان‌وعده" : "شروع غذا و انسولین",
      action: () => props.goMeal(meal),
    });
  }
  const pendingDuplicate = pendingMeal ? entries.some((other) => other.id !== pendingMeal.id
    && other.kind === "meal" && other.status === "injected"
    && (other.payload as Record<string, unknown>).unverifiedImport !== true
    && Math.abs(new Date(pendingMeal.occurredAt).getTime()
      - new Date(other.occurredAt).getTime()) < s.duplicateHours * 3600000) : false;
  const basalTargetIso = resolveEntryIso(basalManual, basalWall);
  const basalOnTargetDay = basalTargetIso ? entries.find((e) => e.kind === "basal"
    && dayKey(new Date(e.occurredAt)) === dayKey(new Date(basalTargetIso))) : undefined;
  async function saveBasal() {
    const timeErr = entryTimeError(basalManual, basalWall);
    if (timeErr) { setBasalTimeErr(timeErr); return; }
    setBasalTimeErr("");
    const payload: Record<string, unknown> = { units: s.basalUnits, scheduledTime: s.basalTime };
    if (basalOnTargetDay) payload.overrideReason = basalReason.trim();
    const occurredAt = resolveEntryIso(basalManual, basalWall);
    if (!occurredAt) { setBasalTimeErr("تاریخ و ساعت دستی درست نیست؛ دوباره چک کن."); return; }
    const ok = await props.write("addEntry", {
      kind: "basal", status: "done", occurredAt, payload,
    }, tempEntry("basal", "done", payload, occurredAt), setBasalTimeErr);
    if (ok !== "failed") { setBasalConfirm(false); setBasalReason(""); setBasalManual(false); setBasalWall(""); }
  }

  return (
    <div className="space-y-4">
      {hypoSession && (
        <Card tone="danger">
          <p className="mb-3 text-lg font-bold">
            یک افت قند ناتمام داری (از ساعت {fmtTime(hypoSession.startedAt)}). ادامه‌اش بده تا ثبت شود.
          </p>
          <BigButton variant="danger" ariaLabel="ادامه افت قند ناتمام" onClick={() => props.openHypo(null)}>
            ادامه افت قند
          </BigButton>
        </Card>
      )}

      {pendingMeal && (
        <Card tone="warn">
          <p className="text-xl font-bold">
            انسولین {MEAL_LABELS[(payloadStr(pendingMeal, "meal") as MealKey)] ?? "غذا"} هنوز تأیید نشده:
            {" "}{faNum(pendingDose(pendingMeal), 1)} واحد انسولین، ساعت {fmtTime(pendingMeal.occurredAt)}. زدی؟
          </p>
          {homeError && <p role="alert" className="mt-2 font-bold text-[var(--danger)]">ذخیره نشد: {homeError}</p>}
          <PendingMealConfirm entry={pendingMeal} duplicate={pendingDuplicate}
            write={props.write} onError={setHomeError} />
        </Card>
      )}

      {/* Hypo / pending-insulin cards above are the one action then;
          this card would only compete with them. */}
      {!hypoSession && !pendingMeal && (
      <Card tone="accent">
        <p className="text-base font-bold text-[var(--dim)]">قدم بعدی</p>
        {dueItems.length > 0 ? (
          <div className="space-y-3">
            {dueItems.map((item) => (
              <div key={item.label + item.title}>
                <p className="my-2 text-xl font-bold leading-relaxed">{item.title}</p>
                <BigButton onClick={item.action}>{item.label}</BigButton>
              </div>
            ))}
          </div>
        ) : nextStep.future ? (
          <p className="my-2 text-2xl font-bold leading-relaxed">
            ساعت {fmtTime(nextStep.future.at.toISOString())}
            {nextStep.future.tomorrow ? " فردا" : ""} تهران: {nextStep.future.titleFa}
          </p>
        ) : (
          <p className="my-2 text-2xl font-bold">همه‌چیز انجام شده. خیالت راحت.</p>
        )}
        <p className="mt-2 text-sm text-[var(--dim)]">
          {hasNativeAlarms()
            ? props.nativeAlarmOk === false
              ? "آلارم روی گوشی تنظیم نشد؛ اجازه اعلان برنامه را در تنظیمات گوشی بده تا آلارم‌ها بیایند."
              : "آلارم روی گوشی تنظیم شده و با برنامه بسته هم می‌آید؛ لازم نیست چیزی را دستی تنظیم کنی."
            : "در نسخه وب آلارم وقتی برنامه باز است می‌آید؛ برای آلارم با برنامه بسته، نسخه اندروید را نصب کن."}
        </p>
      </Card>
      )}

      {basalConfirm && (
        <Card tone={basalOnTargetDay ? "danger" : "warn"}>
          <div className="mb-3">
            <EntryTimeField manual={basalManual} setManual={setBasalManual}
              wall={basalWall} setWall={setBasalWall} />
            {basalTimeErr && <p role="alert" className="mt-2 font-bold text-[var(--danger)]">{basalTimeErr}</p>}
          </div>
          {basalOnTargetDay ? (
            <>
              <p className="text-lg font-bold">
                آن روز ساعت {fmtTime(basalOnTargetDay.occurredAt)} انسولین پایه زده شده. دوباره نزن.
                اگر مطمئن نیستی، اول با پدر یا مادر چک کن.
              </p>
              <p className="mt-2">
                فقط اگر واقعاً لازم است دوباره ثبت شود، دلیلش را بنویس؛ بدون دلیل ذخیره نمی‌شود.
              </p>
              <input aria-label="دلیل ثبت دوباره انسولین پایه" value={basalReason}
                onChange={(e) => setBasalReason(e.target.value)}
                placeholder="دلیل ثبت دوباره چیست؟"
                className="mt-3 w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
              <div className="mt-3 grid grid-cols-2 gap-3">
                <BigButton variant="danger" disabled={basalReason.trim().length < 2}
                  onClick={() => void saveBasal()}>
                  با این دلیل ثبت کن
                </BigButton>
                <BigButton variant="soft" onClick={() => setBasalConfirm(false)}>نمی‌زنم</BigButton>
              </div>
            </>
          ) : (
            <>
              <p className="mb-3 text-lg font-bold">
                {faNum(s.basalUnits, 1)} واحد انسولین پایه را زدی؟
              </p>
              <div className="grid grid-cols-2 gap-3">
                <BigButton onClick={() => void saveBasal()}>زدم، ثبت کن</BigButton>
                <BigButton variant="soft" onClick={() => setBasalConfirm(false)}>هنوز نزدم</BigButton>
              </div>
            </>
          )}
        </Card>
      )}

      {props.showFirstRunAppearance && (
        <Card>
          <p className="mb-2 font-bold">اندازه نوشته‌ها</p>
          <div className="flex flex-wrap gap-2">
            {([["جمع‌وجور", 0.92], ["معمولی", 1], ["درشت", 1.18]] as const).map(([label, scale]) => (
              <Chip key={label} label={label}
                active={Math.abs(props.fontScales.main - scale) < 0.01}
                onClick={() => props.saveFontScales({
                  overall: scale, main: scale, dose: scale, food: scale, log: scale,
                })} />
            ))}
          </div>
          <p className="mt-2 text-base">نمونه: قند قبل غذا و جمع سبد با همین اندازه دیده می‌شود. بعداً از دکمه «ظاهر» بالای صفحه عوضش کن.</p>
          <div className="mt-3">
            <Chip label="همین خوب است" active={false}
              onClick={() => props.dismissFirstRunAppearance()} />
          </div>
        </Card>
      )}

      {(() => {
        const hp = tehranParts(now);
        const evening = hp.hour >= 18 || hp.hour < 2;
        if (!evening || hypoSession || pendingMeal || nextStep.due.includes("bedtime")) return null;
        return (
          <>
            <BigButton variant="soft" ariaLabel="به‌زودی می‌خوابد"
              onClick={() => {
                const d = decideBedtimeCheck({
                  now,
                  entries: entries.map((e) => ({
                    kind: e.kind, status: e.status, occurredAt: e.occurredAt,
                    meal: payloadStr(e, "meal"),
                    foodUnits: payloadNum(e, "foodUnits"),
                    glucose: payloadNum(e, "glucose"),
                  })),
                  lastReading: lastReadingHome,
                  twoHourMinutes: s.twoHourMinutes, hypoThreshold: s.hypoThreshold,
                });
                if (d.kind === "test") props.goGlucose("قبل خواب");
                else {
                  /* Fresh reading satisfies tonight's bedtime check:
                     silence its alarm/next-step until tomorrow so the
                     card never contradicts «نیازی به خون‌گیری مجدد نیست». */
                  props.snoozeAlarm("bedtime", 12 * 60);
                  setBedtimeResult(d);
                }
              }}>
              <span className="text-xl">به‌زودی می‌خوابد</span>
            </BigButton>
            {bedtimeResult?.kind === "fresh" && (
              <Card tone="accent">
                <p className="text-xl font-bold leading-relaxed">
                  ساعت {fmtTime(bedtimeResult.measuredAtIso)} قند {faNum(bedtimeResult.value)} بوده و نیازی به خون‌گیری مجدد نیست.
                </p>
                <p className="mt-2 text-lg font-bold">{bedtimePlanFa(bedtimeResult.value, s)}</p>
                <p className="mt-2">
                  اگر نشانه افت قند دارد (لرزش، عرق، گرسنگی، بی‌حوصلگی)، همین حالا دوباره قند را بگیر؛ این قانون همیشه مقدم است.
                </p>
                <div className="mt-3 grid grid-cols-2 gap-3">
                  <BigButton variant="danger" onClick={() => props.openHypo(null)}>نشانه افت دارد</BigButton>
                  <BigButton variant="soft" onClick={() => setBedtimeResult(null)}>باشه</BigButton>
                </div>
              </Card>
            )}
          </>
        );
      })()}

      {nextStep.mealStart !== "snack" && (
      <BigButton ariaLabel="میان‌وعده" onClick={() => props.goMeal("snack")}>
        <span className="text-xl">میان‌وعده</span>
      </BigButton>
      )}
      <div className="grid grid-cols-2 gap-3">
        <BigButton variant="danger" ariaLabel="افت قند" onClick={() => props.openHypo(null)}>
          افت قند
        </BigButton>
        <BigButton variant="soft" ariaLabel="کارت اضطراری" onClick={() => props.go("emergency")}>
          کارت اضطراری (افت، کتون، تماس دکتر)
        </BigButton>
        {!nextStep.due.some((k) => k === "twoHour" || k === "bedtime" || k === "night") && (
        <BigButton variant="soft" ariaLabel="ثبت قند" onClick={() => props.goGlucose("")}>
          ثبت قند
        </BigButton>
        )}
      </div>

      <Card>
        <dl className="space-y-3 text-lg">
          <div className="flex items-baseline justify-between gap-3">
            <dt className="text-[var(--dim)]">آخرین قند</dt>
            <dd className="font-bold">
              {lastReadingHome
                ? `${faNum(lastReadingHome.value)} — ساعت ${fmtTime(lastReadingHome.measuredAtIso)}`
                : "هنوز ثبت نشده"}
            </dd>
          </div>
          {ageFa(s.childBirthdateJalali, now) && (
          <div className="flex items-baseline justify-between gap-3">
            <dt className="text-[var(--dim)]">سن {childNameFa(s)}</dt>
            <dd className="font-bold">
              {ageFa(s.childBirthdateJalali, now)}
              {ageBandFa(s.childBirthdateJalali, now)
                ? ` (${ageBandFa(s.childBirthdateJalali, now)})` : ""}
            </dd>
          </div>
          )}
          <div className="flex items-baseline justify-between gap-3">
            <dt className="text-[var(--dim)]">آخرین انسولین سریع</dt>
            <dd className="font-bold">
              {lastRapid
                ? `${faNum(payloadNum(lastRapid, "actualUnits") ?? payloadNum(lastRapid, "finalUnits") ?? 0, 1)} واحد انسولین — ساعت ${fmtTime(lastRapid.occurredAt)}`
                : lastMealAny && lastMealAny.status === "pending"
                  ? `${faNum(payloadNum(lastMealAny, "finalUnits") ?? 0, 1)} واحد انسولین — ساعت ${fmtTime(lastMealAny.occurredAt)} (هنوز تأیید نشده)`
                  : "هنوز ثبت نشده"}
            </dd>
          </div>
          <div className="flex items-baseline justify-between gap-3">
            <dt className="text-[var(--dim)]">انسولین پایه امروز</dt>
            <dd className="font-bold">
              {basalToday
                ? `زده شد، ساعت ${fmtTime(basalToday.occurredAt)}`
                : `هنوز نه — ساعت ${faText(s.basalTime)} تهران`}
              {!basalToday && !nextStep.due.includes("basal") && (
                <button type="button" aria-label="ثبت انسولین پایه"
                  onClick={() => setBasalConfirm(true)}
                  className="mr-2 rounded-full bg-[var(--surface2)] px-3 py-1 text-sm font-bold border border-[var(--border)]">
                  ثبت پایه
                </button>
              )}
            </dd>
          </div>
        </dl>
      </Card>

    </div>
  );
}

/* ---------- glucose entry ---------- */
function GlucoseView(props: {
  s: Settings; write: WriteFn; openHypo: (g: number | null) => void; go: (v: View) => void;
  initialLabel: string; entries: Entry[];
}) {
  const { s } = props;
  const [value, setValue] = useState("");
  const [label, setLabel] = useState(
    () => props.initialLabel || smartGlucoseLabel(new Date(),
      props.entries.map((e) => ({ kind: e.kind, status: e.status,
        occurredAt: e.occurredAt, meal: payloadStr(e, "meal") })),
      glucoseLabelFromClock(s)));
  const [labelTouched, setLabelTouched] = useState(!!props.initialLabel);
  const [note, setNote] = useState("");
  const [error, setError] = useState("");
  const [confirmBig, setConfirmBig] = useState(false);
  const [manualTime, setManualTime] = useState(false);
  const [wallTime, setWallTime] = useState("");
  const [ketone, setKetone] = useState<KetoneResult | null>(null);
  const [sick, setSick] = useState(false);
  const [symptoms, setSymptoms] = useState<KetoneSymptom[]>([]);
  const glucose = parseNumInput(value);

  async function save() {
    const err = glucoseError(glucose);
    if (err || glucose === null) { setError(err ?? "اول عدد قند را بنویس."); return; }
    if (glucose > 400 && !confirmBig) { setConfirmBig(true); return; }
    const timeErr = entryTimeError(manualTime, wallTime);
    if (timeErr) { setError(timeErr); return; }
    const payload = {
      glucose, label, note, ketoneResult: ketone,
      ketoneCheckedAt: ketone ? new Date().toISOString() : null,
      sickDay: sick || symptoms.length > 0, symptoms,
    };
    const occurredAt = resolveEntryIso(manualTime, wallTime);
    if (!occurredAt) { setError("تاریخ و ساعت دستی درست نیست؛ دوباره چک کن."); return; }
    const ok = await props.write("addEntry", {
      kind: "glucose", status: "done", occurredAt, payload,
    }, tempEntry("glucose", "done", payload, occurredAt),
    (msg) => setError(`ذخیره نشد: ${msg}`));
    if (ok === "failed") return;
    setValue(""); setNote(""); setConfirmBig(false); setError("");
    if (glucose < s.hypoThreshold) props.openHypo(glucose);
    else props.go("home");
  }

  return (
    <div className="space-y-4">
      <h2 className="text-2xl font-bold">قند الان چنده؟</h2>
      {label === "قبل خواب" && (
        <Card tone="accent"><p className="text-xl font-bold">قند را اندازه‌گیری کنید؛ این تست قبل خواب است.</p></Card>
      )}
      <NumberField label="عدد قند" value={value} onChange={(v) => { setValue(v); setConfirmBig(false); }}
        hint="عدد دستگاه قند را همان‌طور که هست بنویس." autoFocus />
      {error && <p role="alert" className="font-bold text-[var(--danger)]">{error}</p>}
      {glucose !== null && glucose <= 800 && !ketone && (
        <KetoneGuidanceCard decision={ketoneDecisionFor(s, props.entries, glucose, { sick, symptoms })} />
      )}
      {glucose !== null && glucose < s.hypoThreshold && glucose >= 20 && (
        <Card tone="danger">
          <p className="text-lg font-bold">قند پایینه: {faNum(glucose)}. اول حالت افت قند را انجام بده.</p>
        </Card>
      )}
      <div>
        <p className="mb-2 font-bold">این تست مال کی است؟</p>
        <div className="flex flex-wrap gap-2">
          {GLUCOSE_LABELS.map((l) => (
            <Chip key={l} label={l} active={label === l}
              onClick={() => { setLabel(l); setLabelTouched(true); }} />
          ))}
        </div>
      </div>
      <Card tone={sick || symptoms.length > 0 || ketone === "moderate" || ketone === "large" ? "warn" : "plain"}>
        <p className="mb-2 font-bold">حالش خوب نیست؟ روی هر کدام که هست بزن (اختیاری)</p>
        <div className="flex flex-wrap gap-2">
          <Chip label="بیمار است" active={sick} onClick={() => setSick(!sick)} />
          {(Object.keys(KETONE_SYMPTOM_LABELS) as KetoneSymptom[]).map((k) => (
            <Chip key={k} label={KETONE_SYMPTOM_LABELS[k]} active={symptoms.includes(k)}
              onClick={() => setSymptoms(symptoms.includes(k)
                ? symptoms.filter((x) => x !== k) : [...symptoms, k])} />
          ))}
        </div>
        <p className="mb-2 mt-3 font-bold">کتون چقدر شد؟ (اگر چک کردی)</p>
        <div className="flex flex-wrap gap-2">
          {(Object.keys(KETONE_LABELS) as KetoneResult[]).map((k) => (
            <Chip key={k} label={`کتون ${KETONE_LABELS[k]}`} active={ketone === k}
              onClick={() => setKetone(ketone === k ? null : k)} />
          ))}
        </div>
        {(sick || symptoms.length > 0 || ketone) && (
          <p className="mt-2 font-bold">
            {ketone
              ? ketoneAdviceFa(ketone, sick || symptoms.length > 0, s)
              : "با ثبت این تست، یادآوری چک دوباره قند و کتون ساخته می‌شود."}
          </p>
        )}
      </Card>
      {label === "قبل خواب" && glucose !== null && (
        <Card><p className="font-bold">برنامه قبل خواب: {bedtimePlanFa(glucose, s)}</p></Card>
      )}
      <details>
        <summary className="font-bold text-[var(--dim)]">یادداشت یا ساعت دستی (اختیاری)</summary>
        <div className="mt-3 space-y-3">
          <label className="block">
            <span className="mb-2 block font-bold">یادداشت</span>
            <input aria-label="یادداشت قند" value={note} onChange={(e) => setNote(e.target.value)}
              className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
          </label>
          <EntryTimeField manual={manualTime} setManual={setManualTime}
            wall={wallTime} setWall={setWallTime}
            onWallChange={(iso) => {
              if (!labelTouched) setLabel(glucoseLabelFromClock(s, new Date(iso)));
            }} />
        </div>
      </details>
      {confirmBig ? (
        <Card tone="warn">
          <p className="mb-3 text-lg font-bold">قند {faNum(glucose ?? 0)} خیلی بزرگ است. یک صفر اضافه ننوشتی؟</p>
          <div className="grid grid-cols-2 gap-3">
            <BigButton onClick={() => void save()}>درست است، ثبت کن</BigButton>
            <BigButton variant="soft" onClick={() => setConfirmBig(false)}>اصلاح می‌کنم</BigButton>
          </div>
        </Card>
      ) : (
        <BigButton onClick={() => void save()}>ثبت کن</BigButton>
      )}
    </div>
  );
}

/* ---------- night ---------- */
function NightView(props: {
  s: Settings; entries: Entry[]; openHypo: (g: number | null) => void;
  go: (v: View) => void; write: WriteFn;
  goGlucose: (label: string) => void; exitNight: () => void;
}) {
  const lastRapid = props.entries.find((e) => e.kind === "meal" && e.status === "injected" && (e.payload as Record<string, unknown>).unverifiedImport !== true && !(e.payload as Record<string, unknown>)._queueFailed);
  const lastGlucose = props.entries.find((e) => e.kind === "glucose");
  return (
    <div className="space-y-5 pt-6">
      <h2 className="text-center text-3xl font-bold">حالت شب</h2>
      <BigButton variant="danger" ariaLabel="افت شبانه" onClick={() => props.openHypo(null)}>
        <span className="text-xl">افت شبانه</span>
      </BigButton>
      <BigButton ariaLabel="ثبت قند شب"
        onClick={() => props.goGlucose(
          tehranParts(new Date()).hour >= 2 && tehranParts(new Date()).hour < 6
            ? "۳ بامداد" : "قبل خواب")}>
        <span className="text-xl">ثبت قند شب</span>
      </BigButton>
      <BigButton variant="soft" ariaLabel="خروج از حالت شب" onClick={props.exitNight}>
        برگرد به جای قبلی
      </BigButton>
      <Card>
        <p className="text-xl">
          آخرین قند: <strong>{lastGlucose ? `${faNum(payloadNum(lastGlucose, "glucose") ?? 0)}، ساعت ${fmtTime(lastGlucose.occurredAt)}` : "—"}</strong>
        </p>
        <p className="mt-2 text-xl">
          آخرین انسولین سریع: <strong>{lastRapid
            ? `${faNum(payloadNum(lastRapid, "actualUnits") ?? payloadNum(lastRapid, "finalUnits") ?? 0, 1)} واحد انسولین، ساعت ${fmtTime(lastRapid.occurredAt)}`
            : "—"}</strong>
        </p>
        <p className="mt-2 text-[var(--dim)]">{nightStatusFa(props.s)}</p>
      </Card>
    </div>
  );
}

/* ---------- meal flow ---------- */
function selectedFoodUnits(selected: SelectedFood[], byId: Map<string, FoodItem>): number {
  const items = selected
    .filter((sel) => !sel.unknownName)
    .map((sel) => ({ food: byId.get(sel.foodId), factor: sel.factor }))
    .filter((x): x is { food: FoodItem; factor: number } => !!x.food)
    .map((x) => ({
      food: {
        food_units: x.food.food_units, carbs_g: x.food.carbs_g,
        family_rule: x.food.family_rule,
      },
      factor: x.factor,
    }));
  return Math.round(selectedEffectiveFoodUnits(items).units * 1000) / 1000;
}
function selectedCarbsG(selected: SelectedFood[], byId: Map<string, FoodItem>): number {
  return selected.reduce((sum, sel) => {
    if (sel.unknownName) return sum;
    const food = byId.get(sel.foodId);
    return sum + (food ? food.carbs_g.typical * sel.factor : 0);
  }, 0);
}
function selectedZeroCarbsG(selected: SelectedFood[], byId: Map<string, FoodItem>): number {
  return selected.reduce((sum, sel) => {
    if (sel.unknownName) return sum;
    const food = byId.get(sel.foodId);
    return sum + (food && food.food_units.typical === 0
      ? food.carbs_g.typical * sel.factor : 0);
  }, 0);
}
function describeSelected(sel: SelectedFood, byId: Map<string, FoodItem>): string {
  if (sel.unknownName) {
    return `${sel.unknownName}: ${faNum(sel.unknownEaten ?? 0, 2)} ${sel.unknownUnitFa ?? ""} — کربوهیدرات نامشخص (روی برچسب کربوهیدرات کل نبود؛ در حساب انسولین نیامده و صفر حساب نشده است)`;
  }
  const food = byId.get(sel.foodId);
  if (!food) return sel.foodId;
  if (food.customKey && food.amountPerRef && food.amountUnitFa) {
    const eaten = food.amountPerRef * sel.factor;
    const carbs = food.carbs_g.typical * sel.factor;
    return `${food.name_fa}: ${faNum(eaten, 2)} ${food.amountUnitFa} = ${faNum(carbs, 1)} گرم کربوهیدرات = ${faNum(effectiveFoodUnits(food, sel.factor), 2)} واحد غذا (${food.labelInfoFa})`;
  }
  const grams = food.reference.grams ? `، حدود ${faNum(food.reference.grams * sel.factor)} گرم` : "";
  return `${food.name_fa}: ${faNum(sel.factor, 2)} × (${food.reference.label_fa})${grams} = ${faNum(effectiveFoodUnits(food, sel.factor), 2)} واحد غذا`;
}

function MealView(props: {
  s: Settings; state: State; entries: Entry[]; write: WriteFn;
  openHypo: (g: number | null) => void; go: (v: View) => void;
  initialMeal: MealKey; fontScales: FontScales;
  setNotice: (n: string) => void;
}) {
  const { s, state, entries } = props;
  const child = childNameFa(s);
  const [step, setStep] = useState<1 | 2 | 3 | 4>(props.initialMeal === "snack" ? 2 : 1);
  const [successInfo, setSuccessInfo] = useState<{
    alarmAtIso: string | null; status: string; queued?: boolean;
    lateAlarmAtIso?: string | null; fatProteinMessageFa?: string | null;
  } | null>(null);
  /* The meal the parent just tapped wins over any restored draft
     (audit C10): a draft must never resurrect a different meal. */
  const [meal, setMeal] = useState<MealKey>(props.initialMeal);
  const [mealTouched, setMealTouched] = useState(false);
  const [saveError, setSaveError] = useState("");
  const [saveErrorCode, setSaveErrorCode] = useState("");
  const [restoredDraft] = useState<{ at: number; meal?: string; count?: number; glucoseText?: string } | null>(() => {
    try {
      const d = JSON.parse(sessionStorage.getItem(STORAGE_KEYS.mealDraft) ?? "null");
      return d && Date.now() - d.at < 2 * 3600000
        && (d.glucoseText || (Array.isArray(d.selected) && d.selected.length > 0))
        ? { at: d.at, meal: d.meal, count: Array.isArray(d.selected) ? d.selected.length : 0, glucoseText: d.glucoseText } : null;
    } catch { return null; }
  });
  const [draftDismissed, setDraftDismissed] = useState(false);
  const [usualWarning, setUsualWarning] = useState("");
  const [pendingCustomKeys, setPendingCustomKeys] = useState<string[]>([]);
  const [showCount, setShowCount] = useState(FOOD_PAGE_SIZE);
  const [manualTime, setManualTime] = useState(false);
  const [wallTime, setWallTime] = useState("");
  const [glucoseText, setGlucoseText] = useState(() => {
    try {
      const d = JSON.parse(sessionStorage.getItem(STORAGE_KEYS.mealDraft) ?? "null");
      return d && Date.now() - d.at < 2 * 3600000 ? String(d.glucoseText ?? "") : "";
    } catch { return ""; }
  });
  /* Last reading reused with its time shown, never as "now". */
  const [glucoseMeasuredAt, setGlucoseMeasuredAt] = useState<string | null>(() => {
    try {
      const d = JSON.parse(sessionStorage.getItem(STORAGE_KEYS.mealDraft) ?? "null");
      if (d && Date.now() - d.at < 2 * 3600000 && d.glucoseText) {
        /* Never invent a measured time from the draft save time. */
        return typeof d.glucoseMeasuredAt === "string"
          ? d.glucoseMeasuredAt : null;
      }
    } catch { /* ignore */ }
    return null;
  });
  /* C6: value filled by «همین قند را استفاده کن» (or a restored
     draft). Typing a different number is a fresh test: its time is
     now, not the reused reading's time. */
  const reusedGlucoseRef = useRef<string | null>(
    glucoseMeasuredAt && glucoseText ? glucoseText : null);
  const onGlucoseTextChange = (v: string) => {
    setGlucoseText(v);
    if (!v.trim()) { setGlucoseMeasuredAt(null); reusedGlucoseRef.current = null; return; }
    if (reusedGlucoseRef.current !== null && v !== reusedGlucoseRef.current) {
      reusedGlucoseRef.current = null;
      setGlucoseMeasuredAt(new Date().toISOString());
      return;
    }
    setGlucoseMeasuredAt(glucoseMeasuredAt ?? new Date().toISOString());
  };
  const [staleOverrideReason, setStaleOverrideReason] = useState("");
  const [staleOverridePin, setStaleOverridePin] = useState("");
  const lastGlucoseEntry = entries.find((e) => e.kind === "glucose"
    && e.payload.unverifiedImport !== true && !e.payload._queueFailed
    && payloadNum(e, "glucose") !== null);
  /* The last measured reading, from a glucose entry or a meal entry.
     A meal that reused an older reading keeps that reading's own
     measured-at time, so its age keeps growing honestly. */
  const lastReading = lastMeasuredReading(entries, new Date().toISOString());
  const [selected, setSelected] = useState<SelectedFood[]>(() => {
    try {
      const d = JSON.parse(sessionStorage.getItem(STORAGE_KEYS.mealDraft) ?? "null");
      return d && Date.now() - d.at < 2 * 3600000 && Array.isArray(d.selected)
        ? d.selected : [];
    } catch { return []; }
  });
  const [search, setSearch] = useState("");
  const [category, setCategory] = useState<string>(
    props.initialMeal === "snack" ? "میان‌وعده‌ها" : "همه");
  const [onlyFavorites, setOnlyFavorites] = useState(false);
  const [error, setError] = useState("");
  const [ackWarnings, setAckWarnings] = useState(false);
  const [duplicateReason, setDuplicateReason] = useState("");
  const [actualText, setActualText] = useState("");
  const [actualReason, setActualReason] = useState("");
  const [usualName, setUsualName] = useState("");
  const [basketOpen, setBasketOpen] = useState(false);
  const [customAmounts, setCustomAmounts] = useState<Record<string, string>>({});
  const [amountError, setAmountError] = useState("");
  useEffect(() => {
    try {
      if (selected.length > 0 || glucoseText) {
        sessionStorage.setItem(STORAGE_KEYS.mealDraft, JSON.stringify({
          at: Date.now(), selected, glucoseText, meal, glucoseMeasuredAt,
        }));
      }
    } catch { /* draft is best-effort */ }
  }, [selected, glucoseText, meal, glucoseMeasuredAt]);
  // Label foods added in this session show immediately, even offline while
  // their save is still queued; the server list covers every later visit
  // and the other parent's phone.
  const [sessionCustom, setSessionCustom] = useState<CustomFood[]>([]);
  const [deletedCustomKeys, setDeletedCustomKeys] = useState<string[]>([]);
  const [showLabelForm, setShowLabelForm] = useState(false);
  const [labelName, setLabelName] = useState("");
  const [labelCarbsText, setLabelCarbsText] = useState("");
  const [labelFatText, setLabelFatText] = useState("");
  const [labelProteinText, setLabelProteinText] = useState("");
  const [labelAmountText, setLabelAmountText] = useState("");
  const [labelUnit, setLabelUnit] = useState<LabelUnit>("gram");
  const [labelEatenText, setLabelEatenText] = useState("");
  const [labelError, setLabelError] = useState("");
  const [confirmDeleteKey, setConfirmDeleteKey] = useState("");
  // "unknown" = the pack shows no total carbohydrate (typical Iranian
  // traffic-light label). That is unknown, never zero.
  const [labelMode, setLabelMode] = useState<"carbs" | "unknown">("carbs");
  const [snackActivity, setSnackActivity] = useState(false);
  const [highFatProtein, setHighFatProtein] = useState(false);
  const [fever, setFever] = useState(false);
  const [injectionSite, setInjectionSite] = useState("");
  const [snackIllness, setSnackIllness] = useState(false);
  const [overrideConfirmed, setOverrideConfirmed] = useState(false);
  const [overrideReason, setOverrideReason] = useState("");
  const [overridePin, setOverridePin] = useState("");
  const [manualChoice, setManualChoice] = useState("");
  const [manualUnitsText, setManualUnitsText] = useState("");
  const [zeroCarbsConfirmed, setZeroCarbsConfirmed] = useState(false);

  const customFoods = useMemo<CustomFood[]>(() => {
    const byKey = new Map<string, CustomFood>();
    for (const c of state.customFoods ?? []) byKey.set(c.clientKey, c);
    for (const c of sessionCustom) byKey.set(c.clientKey, c);
    return [...byKey.values()].filter((c) => !deletedCustomKeys.includes(c.clientKey));
  }, [state.customFoods, sessionCustom, deletedCustomKeys]);
  const allFoods = useMemo(
    () => [...customFoods.map(customToFoodItem), ...FOODS],
    [customFoods],
  );
  const allFoodById = useMemo(() => {
    const map = new Map(foodById);
    for (const f of allFoods) map.set(f.id, f);
    return map;
  }, [allFoods]);

  const glucose = parseNumInput(glucoseText);
  const coefficient = s.coefficients[meal];
  const foodUnits = selectedFoodUnits(selected, allFoodById);
  // Provisional only while a manual time is being typed; saving is
  // blocked by entryTimeError until the typed Tehran time is real.
  const entryIso = resolveEntryIso(manualTime, wallTime) ?? new Date().toISOString();
  const validRapid = (e: Entry) => e.kind === "meal" && e.status === "injected"
    && e.payload.unverifiedImport !== true && !e.payload._queueFailed
    && ((payloadNum(e, "actualUnits") ?? payloadNum(e, "finalUnits") ?? 0) > 0);
  const lastRapid = entries.find((e) => validRapid(e) && e.occurredAt < entryIso);
  const minutesSinceRapid = lastRapid
    ? (new Date(entryIso).getTime() - new Date(lastRapid.occurredAt).getTime()) / 60000 : null;
  const snackRule = { ...DEFAULT_SNACK_RULE, ...(s.snackRule ?? {}) };
  const learningSettings = { ...DEFAULT_LEARNING, ...(s.learning ?? {}) };
  const manualUnitsRaw = parseNumInput(manualUnitsText);
  const manualUnits = manualUnitsRaw !== null && manualUnitsRaw > 0
    && manualUnitsRaw <= 30 ? manualUnitsRaw : null;
  const manualLastRapid = !lastRapid && manualChoice !== "" && manualChoice !== "none"
    && manualUnits !== null && manualUnits > 0
    ? {
        units: manualUnits,
        atIso: new Date(new Date(entryIso).getTime()
          - Number(manualChoice) * 3600000).toISOString(),
      }
    : null;
  const prevGlucoseEntry = entries.find((e) => e.occurredAt < entryIso
    && e.payload.unverifiedImport !== true && !e.payload._queueFailed
    && (e.kind === "glucose" || e.kind === "meal")
    && e.payload.glucoseContextOnly !== true
    && !(typeof e.payload.glucoseAgeMinutes === "number" && e.payload.glucoseAgeMinutes > 0)
    && payloadNum(e, "glucose") !== null
    && new Date(entryIso).getTime() - new Date(e.occurredAt).getTime() < 3 * 3600000);
  const glucoseTrend = glucose !== null && prevGlucoseEntry
    ? (() => {
        const diff = glucose - (payloadNum(prevGlucoseEntry, "glucose") ?? glucose);
        return diff <= -30 ? "falling" as const : diff >= 30 ? "rising" as const : "steady" as const;
      })()
    : null;
  const recentRapids = entries
    .filter((e) => validRapid(e) && e.occurredAt < entryIso)
    .slice(0, 10)
    .map((e) => ({ units: payloadNum(e, "actualUnits") ?? payloadNum(e, "finalUnits") ?? 0, atIso: e.occurredAt }))
    .filter((d) => d.units > 0 && d.units <= 30);
  const pendingInsulin = entries.some((e) => e.kind === "meal"
    && e.status === "pending" && e.payload.unverifiedImport !== true
    && !e.payload._queueFailed
    && Math.abs(new Date(entryIso).getTime() - new Date(e.occurredAt).getTime()) <= 6 * 3600000);
  const loggedMealsToday = new Set(entries
    .filter((e) => e.kind === "meal" && e.payload.unverifiedImport !== true
      && !e.payload._queueFailed
      && dayKey(new Date(e.occurredAt)) === dayKey(new Date(entryIso)))
    .map((e) => payloadStr(e, "meal")));
  const nextMealUnlogged = (() => {
    const parts = tehranParts(new Date(entryIso));
    const nowMin = parts.hour * 60 + parts.minute;
    const upcoming = [["breakfast", 450], ["lunch", 780], ["dinner", 1170]] as const;
    const next = upcoming.find(([, m]) => m > nowMin && m - nowMin <= 120);
    return next ? !loggedMealsToday.has(next[0]) : false;
  })();
  const recentZeroDoseCarbG = entries
    .filter((e) => e.kind === "meal"
      && (e.status === "no_insulin" || e.status === "not_injected")
      && e.payload.unverifiedImport !== true && !e.payload._queueFailed
      && e.occurredAt < entryIso
      && new Date(entryIso).getTime() - new Date(e.occurredAt).getTime() <= 4 * 3600000)
    .reduce((sum, e) => sum + (payloadNum(e, "foodUnits") ?? 0) * 15, 0);
  const glucoseAgeForCalc = glucoseMeasuredAt ? assessGlucoseAge({
    measuredAtIso: glucoseMeasuredAt, nowIso: entryIso,
    foodUnits: Math.max(foodUnits, 1),
  }) : null;
  const contextOnlyGlucose = meal === "snack" && foodUnits === 0
    && !selected.some((x) => x.unknownName)
    && glucoseMeasuredAt !== null && (glucoseAgeForCalc?.stale === true);
  const lastRapidInput = lastRapid
    ? {
        units: payloadNum(lastRapid, "actualUnits")
          ?? payloadNum(lastRapid, "finalUnits") ?? 0,
        atIso: lastRapid.occurredAt,
      }
    : manualLastRapid;
  /* One engine decision for every meal: raw formula, correction,
     rounding, snack rule with active insulin, warnings. The server
     rebuilds the same result from the log before saving. */
  /* Personal learning from the log itself (offline core): episodes are
     linked to their follow-up reading, prediction errors update the
     bounded snack-layer parameters, and a similar past high snack is
     named in the reason. Doctor settings are never changed here. */
  const learned: LearningState = computeLearning(entries, {
    settings: {
      enabled: learningSettings.enabled, resetAt: learningSettings.resetAt,
    },
    beforeIso: entryIso,
    insulinDurationHours: snackRule.insulinDurationHours,
    correctionDivisor: s.correctionDivisor,
    coefficients: s.coefficients,
    hypoThreshold: s.hypoThreshold,
    currentFoodUnits: meal === "snack" ? foodUnits : undefined,
  });
  const learningInput = learningSettings.enabled ? {
    iobTrust: learned.iobTrust,
    biasUnits: snackBiasUnits(learned, s.correctionDivisor, s.coefficients.snack),
    similarHigh: learned.similarHigh,
    // Suggestion-only until the manager enables applying it (doctor
    // confirmation); the dose itself does not change silently.
    applyToDose: learningSettings.applyToDose === true,
    doctorConfirmed: learningSettings.doctorConfirmed === true,
  } : null;
  const fatProteinSettings: FatProteinSettings = {
    ...DEFAULT_FAT_PROTEIN, ...(s.fatProtein ?? {}),
  };
  const fpSummary = selectedFatProteinSummary(
    selected, allFoodById, fatProteinSettings, highFatProtein);
  const bedtimeAdvice = bedtimeFatProteinAdvice({
    entryIso, bedtimeTime: s.bedtimeTime, glucose, foodUnits,
    summary: fpSummary,
  });
  const calc = glucose !== null && glucose >= s.hypoThreshold
    ? calculateDose(glucose, foodUnits, meal,
      { ...s, snackRule, fatProtein: fatProteinSettings }, {
        hasUnknownCarbs: selected.some((x) => x.unknownName),
        activity: snackActivity, illness: snackIllness || fever,
        highFatProtein, fatProteinHigh: fpSummary.high,
        trend: glucoseTrend,
        /* Zero-carb snack: the previous reading is information only
           and never enters the calculation, fresh or old. Unknown
           carbs are not zero and keep the normal path. */
        /* Only a reused old reading is context-only; a fresh typed
           reading on a zero-carb snack still gets correction/ketone
           guidance (audit B6). */
        glucoseContextOnly: contextOnlyGlucose,
        nextMealUnlogged, pendingInsulin, recentZeroDoseCarbG,
        lastRapid: lastRapidInput, recentRapids: recentRapids.length ? recentRapids : (manualLastRapid ? [manualLastRapid] : []), entryIso,
        learning: meal === "snack" ? learningInput : null,
      })
    : null;
  const advice = meal === "snack" && calc ? calc : null;
  const suggestedUnits = calc?.suggestedUnits ?? 0;
  const actualParsed = parseNumInput(actualText);
  const blockedOutcome = calc?.outcome === "ask" || calc?.outcome === "recheck";
  const manualMinutesSinceRapid = manualLastRapid
    ? (new Date(entryIso).getTime()
      - new Date(manualLastRapid.atIso).getTime()) / 60000 : null;
  const duplicateWarning = calc?.duplicateWarning === true
    || (minutesSinceRapid !== null
      && Math.abs(minutesSinceRapid) < s.duplicateHours * 60
      && ((actualParsed ?? 0) > 0 || blockedOutcome))
    || (manualMinutesSinceRapid !== null
      && Math.abs(manualMinutesSinceRapid) < s.duplicateHours * 60
      && ((actualParsed ?? 0) > 0 || blockedOutcome
        || (calc?.suggestedUnits ?? 0) > 0));
  // H2: checkbox alone is not authentication — the manager PIN is
  // verified by the server/local gate; the owner account also counts.
  const overrideOk = overrideConfirmed && overrideReason.trim().length >= 2
    && overridePin.trim().length >= 4;
  const formulaUnits = calc?.formulaUnits ?? calc?.normalFinalUnits ?? 0;

  const unknownSelected = selected.filter((x) => x.unknownName);
  /* One clear snack state after the food is chosen (snack-flow.ts):
     zero-carb / carb-needs-fresh / carb-fresh. The UI renders exactly
     one message for it; no stacked contradictory texts. */
  const snackFlow = meal === "snack" && selected.length > 0
    ? snackFlowState({
        foodUnits, carbsG: selectedCarbsG(selected, allFoodById),
        hasUnknownCarbs: unknownSelected.length > 0,
        lastGlucose: lastReading, nowIso: entryIso,
      })
    : null;
  const zeroCarbSnack = snackFlow?.kind === "zero_carb";
  /* Manager override for a stale reading: PIN + written reason, both
     verified again by the server/local gate before saving. */
  const staleOverrideOk = staleOverrideReason.trim().length >= 2
    && staleOverridePin.trim().length >= 4;
  const warnings: string[] = [];
  if (unknownSelected.length > 0) {
    warnings.push(`«${unknownSelected.map((x) => x.unknownName).join("، ")}» کربوهیدراتش نامشخص است و در این حساب نیامده؛ صفر هم حساب نشده. عدد انسولین فقط برای بقیه غذاهاست. عکس برچسب را نگه دار و از تیم درمان بپرس؛ قند قبل وعده بعد را هم حتماً بگیر.`);
  }
  if (duplicateWarning && lastRapid) {
    warnings.push(`آخرین انسولین سریع ساعت ${fmtTime(lastRapid.occurredAt)}، ${faNum(payloadNum(lastRapid, "actualUnits") ?? payloadNum(lastRapid, "finalUnits") ?? 0, 1)} واحد انسولین بود (${faNum(Math.abs(Math.round(minutesSinceRapid ?? 0)))} دقیقه فاصله). مطمئنی دوباره لازم است؟`);
  } else if (duplicateWarning && manualLastRapid) {
    /* C5: duplicate insurance from a manually reported dose must
       still show the warning + reason field, never a dead button. */
    warnings.push(`آخرین انسولین که گفتی حدود ${faNum(Math.round((new Date(entryIso).getTime() - new Date(manualLastRapid.atIso).getTime()) / 60000))} دقیقه پیش و ${faNum(manualLastRapid.units, 1)} واحد بود (خارج از دفتر). مطمئنی دوباره لازم است؟`);
  }
  if (glucose !== null && glucose > 400 && !contextOnlyGlucose) warnings.push(`قند ${faNum(glucose)} خیلی بزرگ است. یک صفر اضافه ننوشتی؟`);
  if (glucose !== null && glucose <= 800) {
    const kd = ketoneDecisionFor(s, entries, glucose, {
      sick: snackIllness || fever,
      symptoms: fever ? ["fever"] : [],
      correctionGiven: (calc?.suggestedUnits ?? 0) > 0,
    });
    if (kd.level === "test_now" || kd.level === "urgent") warnings.push(kd.messageFa);
  }
  /* C19: fat/protein message lives on its own card below; it is
     information, not an acknowledgement gate, and must not repeat. */
  const zeroCarbsTotal = selectedZeroCarbsG(selected, allFoodById);
  if (zeroCarbsTotal > 7) {
    warnings.push(`غذاهای بدون واحد جمعاً حدود ${faNum(Math.round(zeroCarbsTotal))} گرم کربوهیدرات شدند؛ زیادی از ۷ گرم در حساب آمد.`);
  }
  if (foodUnits > 10) warnings.push(`جمع غذا ${faNum(foodUnits, 1)} واحد غذا خیلی زیاد است. مقدارها درست است؟`);
  if (calc?.exactThreshold && !s.exactThresholdDoctorConfirmed && !contextOnlyGlucose) {
    warnings.push(`قند دقیقاً ${faNum(s.threshold)} است و مرز ${faNum(s.threshold)} هنوز از دکتر پرسیده نشده. تا تأیید دکتر: اصلاحی ندارد و گرد کردن رو به پایین است. این را از دکتر بپرسید.`);
  }
  /* A1-A3/C4: engine warnings the UI does not already render must
     reach the mother (and warningsAcknowledged, which the server
     requires at/above the ketone threshold). UI equivalents
     (unknown, >400, food>10, exact threshold, fat/protein card)
     are skipped to avoid duplicates. */
  for (const w of calc?.warningsFa ?? []) {
    if (warnings.includes(w)) continue;
    if (w.includes("نامشخص در حساب نیامده")) continue;
    if (w.includes("خیلی بزرگ است")) continue;
    if (w.includes("جمع غذا خیلی زیاد")) continue;
    if (w.includes("دقیقاً روی مرز")) continue;
    if (w.includes("چربی/پروتئین زیادی دارد")) continue;
    if (w.includes("کتون تست می‌شود")
      && warnings.some((x) => x.includes("کتون"))) continue;
    warnings.push(w);
  }
  // Continuing past a duplicate-dose warning requires a written reason,
  // not just a tick; the server enforces the same rule.
  // The server may reject as duplicate even when this phone had not
  // seen the other phone's dose: then the reason field must appear.
  const serverDuplicate = saveErrorCode === "duplicate_rapid"
    || saveError.includes("انسولین سریع قبلاً")
    || saveError.includes("دلیل را بنویس");
  const duplicateReasonOk = (!duplicateWarning && !serverDuplicate)
    || duplicateReason.trim().length >= 2;
  const warningsBlocked = warnings.length > 0 && (!ackWarnings || !duplicateReasonOk);
  const actualValue = actualParsed;
  const actualErr = calc
    ? actualUnitsError(actualValue,
      blockedOutcome ? formulaUnits : suggestedUnits, s.roundingStep, actualReason)
    : null;

  const visibleFoods = useMemo(() => {
    const q = normalizeFa(search);
    // «میان‌وعده‌ها» gathers every snack-suitable food in the bank (the snack
    // category itself plus fruit, sweets, dairy, drinks and zero-unit foods);
    // «بدون واحد (صفر)» gathers every zero-unit food so it can be picked and
    // recorded with a zero calculation.
    const snackCategories = ["میان‌وعده‌ها", "خوراکی‌های من", "شیرینی و تنقلات", "میوه", "لبنیات",
      "نوشیدنی", "غذاهای بدون واحد قابل توجه"];
    const snackRank = (f: FoodItem) => (f.category_fa === "خوراکی‌های من" ? 0
      : f.category_fa === "میان‌وعده‌ها" ? 1
        : f.food_units.typical === 0 ? 2 : 3);
    if (q) {
      // Searching looks in the whole bank (the exact word first, derivatives
      // below), whatever category chip was selected before typing.
      return allFoods
        .filter((f) => !onlyFavorites || state.favorites.includes(f.id))
        .map((f) => ({ f, rank: foodSearchRank(f, q) }))
        .filter((x) => Number.isFinite(x.rank))
        .sort((a, b) => {
          if (a.rank !== b.rank) return a.rank - b.rank;
          const fa = state.favorites.includes(a.f.id) ? 0 : 1;
          const fb = state.favorites.includes(b.f.id) ? 0 : 1;
          if (fa !== fb) return fa - fb;
          const ca = a.f.customKey ? 0 : 1;
          const cb = b.f.customKey ? 0 : 1;
          if (ca !== cb) return ca - cb;
          if (a.f.name_fa.length !== b.f.name_fa.length) {
            return a.f.name_fa.length - b.f.name_fa.length;
          }
          return a.f.name_fa.localeCompare(b.f.name_fa, "fa");
        })
        .map((x) => x.f);
    }
    return allFoods.filter((f) => {
      if (onlyFavorites && !state.favorites.includes(f.id)) return false;
      if (category === "میان‌وعده‌ها" && !snackCategories.includes(f.category_fa)) return false;
      else if (category === "بدون واحد (مقدار معمول)" && f.food_units.typical !== 0) return false;
      else if (category !== "همه" && category !== "میان‌وعده‌ها"
        && category !== "بدون واحد (مقدار معمول)" && f.category_fa !== category) return false;
      return true;
    }).sort((a, b) => {
      const fa = state.favorites.includes(a.id) ? 0 : 1;
      const fb = state.favorites.includes(b.id) ? 0 : 1;
      if (fa !== fb) return fa - fb;
      if (category === "میان‌وعده‌ها" && snackRank(a) !== snackRank(b)) {
        return snackRank(a) - snackRank(b);
      }
      return a.name_fa.localeCompare(b.name_fa, "fa");
    });
  }, [search, category, onlyFavorites, state.favorites, allFoods]);

  function changeFactor(foodId: string, delta: number) {
    setSelected((prev) => {
      const existing = prev.find((x) => x.foodId === foodId);
      const nextFactor = Math.max(0, Math.round(((existing?.factor ?? 0) + delta) * 10000) / 10000);
      const rest = prev.filter((x) => x.foodId !== foodId);
      return nextFactor > 0
        ? [...rest, { foodId, factor: nextFactor, tipDone: existing?.tipDone }]
        : rest;
    });
  }
  function setFactor(foodId: string, factor: number) {
    setSelected((prev) => {
      const existing = prev.find((x) => x.foodId === foodId);
      const rest = prev.filter((x) => x.foodId !== foodId);
      return factor > 0
        ? [...rest, {
          foodId, factor: Math.round(factor * 10000) / 10000,
          tipDone: existing?.tipDone,
        }] : rest;
    });
  }
  function toggleTipDone(foodId: string) {
    setSelected((prev) => prev.map((x) => (x.foodId === foodId
      ? { ...x, tipDone: x.tipDone !== true } : x)));
  }

  /* ---- add a food that is not in the bank, from its package label ---- */
  const labelCarbs = parseNumInput(labelCarbsText);
  const labelFat = labelFatText.trim() ? parseNumInput(labelFatText) : null;
  const labelProtein = labelProteinText.trim() ? parseNumInput(labelProteinText) : null;
  const labelAmount = parseNumInput(labelAmountText);
  const labelEaten = parseNumInput(labelEatenText);
  const labelPreview = labelCarbs !== null && labelAmount !== null && labelAmount > 0
    && labelEaten !== null && labelEaten > 0
    ? {
      carbsEaten: (labelCarbs * labelEaten) / labelAmount,
      units: ((labelCarbs * labelEaten) / labelAmount) / CARBS_PER_FOOD_UNIT,
    }
    : null;

  function labelFormError(): string | null {
    if (!labelName.trim()) return "اول اسم خوراکی را بنویس؛ مثلاً «شیر فلان» یا «بیسکویت فلان».";
    if (labelCarbs === null || labelCarbs < 0 || labelCarbs > 1000) {
      return labelCarbs === null
        ? "«کربوهیدرات کل» خالی است؛ عدد روی برچسب را به گرم بنویس، بین ۰ تا ۱۰۰۰ گرم."
        : `«کربوهیدرات کل» الان ${faNum(labelCarbs, 1)} گرم است؛ باید بین ۰ تا ۱۰۰۰ گرم باشد. یک صفر اضافه ننوشتی؟`;
    }
    if (labelCarbs === 0 && !zeroCarbsConfirmed) {
      return "صفر فقط وقتی درست است که روی برچسب صریحاً «کربوهیدرات کل: ۰» نوشته باشد. قند صفر یا نبودن کربوهیدرات روی برچسب، صفر نیست؛ تیک تأیید را بزن یا حالت «نوشته نشده» را انتخاب کن.";
    }
    if (labelAmount === null || labelAmount <= 0 || labelAmount > 100000) {
      return "این کربوهیدرات برای چه مقداری است؟ مقدارش را بنویس؛ مثلاً ۱۰۰ گرم، یا ۱ بسته، یا ۱ لیوان.";
    }
    if ((labelUnit === "gram" || labelUnit === "ml") && labelCarbs > labelAmount) {
      return "کربوهیدرات از وزن خود خوراکی بیشتر شده. شاید برچسب برای هر ۱۰۰ گرم است ولی مقدار را کمتر نوشتی؛ دوباره چک کن.";
    }
    if (labelUnit !== "gram" && labelUnit !== "ml" && labelCarbs / labelAmount > 500) {
      return "این عدد کربوهیدرات غیرعادی است. یک صفر اضافه ننوشتی؟";
    }
    if (labelEaten === null || labelEaten <= 0) {
      return `${child} چقدر خورد؟ مقدارش را به ${labelUnitFa(labelUnit)} بنویس.`;
    }
    if (labelEaten / labelAmount > 100) {
      return "مقدار خورده خیلی زیاد شد. واحدها را چک کن؛ شاید گرم و بسته قاطی شده.";
    }
    if (labelPreview && labelPreview.units > 30) {
      return "جمع این خوراکی غیرعادی زیاد شد و ذخیره نمی‌شود. عددها را دوباره چک کن.";
    }
    for (const [value, label] of [[labelFat, "چربی"], [labelProtein, "پروتئین"]] as const) {
      if (value === null) continue;
      if (value < 0 || value > 1000
        || ((labelUnit === "gram" || labelUnit === "ml") && value > labelAmount)) {
        return `عدد ${label} برچسب غیرعادی است؛ خالی بگذار اگر نوشته نشده، صفر ننویس.`;
      }
    }
    return null;
  }

  async function addLabelFood() {
    const err = labelFormError();
    if (err || labelCarbs === null || labelAmount === null || labelEaten === null) {
      setLabelError(err ?? "عددهای برچسب کامل نیست.");
      return;
    }
    setLabelError("");
    const name = labelName.trim();
    // Same name and same label numbers: reuse the saved food, no duplicate.
    const existing = customFoods.find((c) => c.name === name
      && c.labelCarbsG === labelCarbs && c.labelAmount === labelAmount
      && c.labelUnit === labelUnit
      && (c.labelFatG ?? null) === labelFat
      && (c.labelProteinG ?? null) === labelProtein);
    const food: CustomFood = existing ?? {
      clientKey: newMutationId(), name,
      labelCarbsG: labelCarbs, labelFatG: labelFat, labelProteinG: labelProtein,
      labelAmount, labelUnit,
      zeroConfirmed: labelCarbs === 0 ? zeroCarbsConfirmed : false,
    };
    if (!existing) {
      setSessionCustom((prev) => [...prev, food]);
      const result = await props.write("addCustomFood", {
        ...food, zeroCarbsConfirmed: food.zeroConfirmed === true,
      }, undefined, (msg) => setLabelError(`ذخیره نشد: ${msg}`));
      if (result === "failed") {
        // Not saved: remove the temporary food and keep the form open so it
        // is never mistaken for a saved «خوراکی‌های من» item.
        setSessionCustom((prev) => prev.filter((c) => c.clientKey !== food.clientKey));
        return;
      }
      if (result === "queued") {
        setPendingCustomKeys((prev) => [...prev, food.clientKey]);
      }
    }
    setFactor(`custom:${food.clientKey}`, labelEaten / labelAmount);
    setShowLabelForm(false);
    setLabelName(""); setLabelCarbsText(""); setLabelFatText(""); setLabelProteinText(""); setLabelAmountText(""); setLabelEatenText("");
    setZeroCarbsConfirmed(false); setLabelMode("carbs");
    setCategory("خوراکی‌های من"); setOnlyFavorites(false); setSearch("");
  }

  /* No total carbohydrate on the pack: record it as unknown. It is not
     saved as a reusable food and never counted as zero. */
  /* Unknown-carb foods live on the server (shared between phones, in the
     backup). The phone-local list is only a pre-migration / offline
     cache: merged under the server list, migrated up by the app shell. */
  const [localUnknowns, setLocalUnknowns] = useState<LocalUnknownFood[]>(
    loadLocalUnknowns);
  const savedUnknowns: UnknownFood[] = mergeUnknownFoods(
    state.unknownFoods ?? [], localUnknowns);
  const [editingUnknownKey, setEditingUnknownKey] = useState("");
  function cacheLocalUnknown(unknown: LocalUnknownFood) {
    setLocalUnknowns((prev) => {
      const next = [...prev.filter((u) => u.name !== unknown.name), unknown];
      saveLocalUnknowns(next);
      return next;
    });
  }
  function uncacheLocalUnknown(name: string) {
    setLocalUnknowns((prev) => {
      const next = prev.filter((u) => u.name !== name);
      saveLocalUnknowns(next);
      return next;
    });
  }
  async function addUnknownFood() {
    if (!labelName.trim()) {
      setLabelError("اول اسم خوراکی را بنویس؛ مثلاً «بیسکویت کرم‌دار فلان».");
      return;
    }
    if (labelEaten === null || labelEaten <= 0) {
      setLabelError(`${child} چقدر خورد؟ مقدارش را به ${labelUnitFa(labelUnit)} بنویس تا در دفتر بماند.`);
      return;
    }
    setLabelError("");
    const unknown = {
      name: labelName.trim(), eaten: labelEaten, unitFa: labelUnitFa(labelUnit),
    };
    if (editingUnknownKey.startsWith("local:")) {
      const oldName = editingUnknownKey.slice("local:".length);
      if (oldName && oldName !== unknown.name) uncacheLocalUnknown(oldName);
    }
    if (editingUnknownKey && !editingUnknownKey.startsWith("local:")) {
      const result = await props.write("updateUnknownFood", {
        clientKey: editingUnknownKey, ...unknown,
      }, undefined, (msg) => setLabelError(`ذخیره نشد: ${msg}`));
      if (result === "failed") return;
      cacheLocalUnknown(unknown);
      setEditingUnknownKey("");
      setShowLabelForm(false);
      setLabelName(""); setLabelCarbsText(""); setLabelFatText(""); setLabelProteinText(""); setLabelAmountText(""); setLabelEatenText("");
      setZeroCarbsConfirmed(false); setLabelMode("carbs");
      setSearch("");
      return;
    }
    const unknownFoodId = `unknown:${newMutationId()}`;
    setSelected((prev) => [...prev, {
      foodId: unknownFoodId,
      factor: 1,
      unknownName: unknown.name,
      unknownEaten: unknown.eaten,
      unknownUnitFa: unknown.unitFa,
      fatG: labelFat, proteinG: labelProtein,
    }]);
    // Remembered on the server for both phones; the local cache keeps it
    // visible offline until the save lands.
    cacheLocalUnknown(unknown);
    void props.write("addUnknownFood", {
      clientKey: newMutationId(), ...unknown,
    }, undefined, (msg) => {
      uncacheLocalUnknown(unknown.name);
      setSelected((prev) => prev.filter((x) => x.foodId !== unknownFoodId));
      setLabelError(`ذخیره خوراکی نامشخص انجام نشد: ${msg}`);
    });
    setEditingUnknownKey("");
    setShowLabelForm(false);
    setLabelName(""); setLabelCarbsText(""); setLabelFatText(""); setLabelProteinText(""); setLabelAmountText(""); setLabelEatenText("");
    setZeroCarbsConfirmed(false); setLabelMode("carbs");
    setSearch("");
  }
  function editUnknownFood(u: UnknownFood) {
    setEditingUnknownKey(u.clientKey);
    setLabelName(u.name);
    setLabelEatenText(String(u.eaten));
    const unit = LABEL_UNITS.find((x) => x.fa === u.unitFa);
    if (unit) setLabelUnit(unit.key);
    setLabelMode("unknown");
    setLabelError("");
    setShowLabelForm(true);
    window.scrollTo({ top: 0, behavior: "smooth" });
  }
  async function deleteUnknownFood(u: UnknownFood) {
    const wasCached = localUnknowns.some((x) => x.name === u.name);
    uncacheLocalUnknown(u.name);
    if (!u.clientKey.startsWith("local:")) {
      const result = await props.write("deleteUnknownFood",
        { clientKey: u.clientKey }, undefined,
        (msg) => setLabelError(`حذف نشد: ${msg}`));
      if (result === "failed" && wasCached) {
        cacheLocalUnknown({ name: u.name, eaten: u.eaten, unitFa: u.unitFa });
      }
    }
  }

  async function removeCustomFood(food: FoodItem) {
    if (!food.customKey) return;
    const key = food.customKey;
    const removedSelected = selected.filter((x) => x.foodId === food.id);
    setDeletedCustomKeys((prev) => [...prev, key]);
    setSelected((prev) => prev.filter((x) => x.foodId !== food.id));
    setConfirmDeleteKey("");
    const result = await props.write("deleteCustomFood", { clientKey: key },
      undefined, (msg) => setError(`حذف خوراکی انجام نشد: ${msg}`));
    if (result === "failed") {
      setDeletedCustomKeys((prev) => prev.filter((k) => k !== key));
      setSelected((prev) => [...prev, ...removedSelected]);
    }
  }

  function nextFromStep1() {
    const err = glucoseError(glucose) ?? entryTimeError(manualTime, wallTime);
    if (err || glucose === null) { setError(err ?? "اول عدد قند را بنویس."); return; }
    if (glucoseMeasuredAt && !zeroCarbSnack && !staleOverrideOk
      && assessGlucoseAge({
        measuredAtIso: glucoseMeasuredAt, nowIso: entryIso,
        foodUnits: unknownSelected.length > 0 ? Math.max(foodUnits, 1) : Math.max(foodUnits, 1),
      }).needsFresh) {
      setError("این قند قدیمی است؛ قند تازه بگیر و عدد تازه را بنویس.");
      return;
    }
    setError("");
    if (glucose < s.hypoThreshold) { props.openHypo(glucose); return; }
    setStep(meal === "snack" && selected.length > 0 ? 3 : 2);
  }

  async function confirmInjection(
    status: "injected" | "pending" | "not_injected" | "no_insulin", actualUnits: number | null,
  ) {
    if (glucose === null || !calc) return;
    if (blockedOutcome && (status === "injected" || status === "no_insulin")
      && !overrideOk) {
      setSaveError("در حالت «بپرس/دوباره بگیر» اول بپرس؛ ثبت تزریق فقط با رمز مدیر و دلیل نوشته‌شده ممکن است.");
      return;
    }
    const recordedUnits = blockedOutcome && status === "injected"
      ? formulaUnits : suggestedUnits;
    if (status === "injected"
      && actualUnitsError(actualUnits, recordedUnits, s.roundingStep, actualReason)) return;
    if (status === "injected" && (duplicateWarning || serverDuplicate)
      && duplicateReason.trim().length < 2) {
      setSaveError("برای ثبت تزریق دوباره دلیل لازم است؛ دلیل را در کادر هشدار بنویس.");
      return;
    }
    const glucoseAge = glucoseMeasuredAt ? assessGlucoseAge({
      measuredAtIso: glucoseMeasuredAt, nowIso: entryIso,
      /* Unknown carbs are not zero: they need a fresh reading too. */
      foodUnits: unknownSelected.length > 0 ? Math.max(foodUnits, 1) : foodUnits,
    }) : null;
    if (blockedOutcome && overrideOk && glucoseAge?.needsFresh && staleOverrideOk
      && overridePin.trim() !== staleOverridePin.trim()) {
      setSaveError("رمز مدیر در دو کادر یکی نیست؛ همان رمز مدیر را در هر دو بنویس.");
      return;
    }
    if (glucoseAge?.needsFresh && !staleOverrideOk) {
      setSaveError(`قند مال ${faNum(glucoseAge.ageMinutes)} دقیقه پیش است؛ قند تازه بگیر. استفاده از همین قند فقط با رمز مدیر و دلیل نوشته‌شده ممکن است.`);
      return;
    }
    const payload: Record<string, unknown> = {
      meal, glucose, foodUnits: Math.round(foodUnits * 1000) / 1000, coefficient,
      glucoseMeasuredAt: glucoseMeasuredAt ?? null,
glucoseContextOnly: contextOnlyGlucose,
      glucoseAgeMinutes: glucoseAge ? glucoseAge.ageMinutes : 0,
      staleGlucoseOverrideReason: glucoseAge?.needsFresh
        ? staleOverrideReason.trim() : null,
      correctionCoefficient: s.correctionCoefficient ?? coefficient,
      threshold: s.threshold, correctionDivisor: s.correctionDivisor,
      hypoThreshold: s.hypoThreshold, ketoneThreshold: s.ketoneThreshold,
      roundingStep: s.roundingStep, exactThresholdBehavior: s.exactThresholdBehavior,
      foodInsulin: calc.foodInsulin, correction: calc.correction, raw: calc.raw,
      direction: calc.direction, finalUnits: recordedUnits,
      // H3: the plain-formula dose is stored even when pending in
      // ask/recheck (finalUnits 0), so later confirmation is possible.
      formulaUnits,
      rawFinalUnits: calc.normalFinalUnits,
      snackRule: advice ? {
        outcome: advice.outcome, reasonFa: advice.reasonFa,
        activeInsulin: advice.activeInsulin,
        minutesSinceRapid: advice.minutesSinceRapid,
        lastRapidUnits: lastRapidInput?.units ?? null,
        lastRapidAt: lastRapidInput?.atIso ?? null,
        settings: snackRule,
        learning: learningInput,
      } : null,
      /* Prediction made BEFORE the outcome, stored with the meal so the
         follow-up reading can measure the model error honestly. */
      prediction: {
        predictedEndGlucose: predictEndGlucose({
          startGlucose: glucose, foodUnits,
          insulinGiven: status === "injected" ? (actualUnits ?? suggestedUnits) : 0,
          activeInsulinAtMeal: lastRapidInput
            ? lastRapidInput.units * Math.pow(Math.max(0,
              1 - Math.max(0, (new Date(entryIso).getTime()
                - new Date(lastRapidInput.atIso).getTime()) / 60000)
                / (snackRule.insulinDurationHours * 60)), 2)
              
            : 0,
          meal, activity: snackActivity,
          illness: snackIllness || fever, highFatProtein,
        }, learned, {
          correctionDivisor: s.correctionDivisor, coefficients: s.coefficients,
        }),
        predictedLateGlucose: fpSummary.high ? predictLateGlucose({
          startGlucose: glucose, high: true,
          knownFatG: fpSummary.knownFatG,
          knownProteinG: fpSummary.knownProteinG,
        }, learned) : null,
        lateCheckMinutes: fpSummary.high ? fpSummary.lateCheckMinutes : null,
        iobTrust: learned.iobTrust,
        confidence: learned.confidence,
        certainEpisodes: learned.certainEpisodes,
      },
      fatProtein: { ...fpSummary, settings: fatProteinSettings },
      fatProteinExtraUnits: calc.fatProteinExtraUnits,
      snackOverride: blockedOutcome && overrideOk
        ? { confirmedByManager: true, reason: overrideReason.trim() } : null,
      learningSuggestion: calc.learningSuggestion,
      snackContext: {
        activity: snackActivity, illness: snackIllness || fever, fever,
        highFatProtein, manualLastRapid, trend: glucoseTrend,
      },
      actualUnits, actualReason: actualReason || null,
      items: selected.map((sel) => {
        const food = allFoodById.get(sel.foodId);
        return {
          foodId: sel.foodId,
          name: sel.unknownName ?? food?.name_fa ?? sel.foodId,
          factor: sel.factor, description: describeSelected(sel, allFoodById),
          foodUnits: sel.unknownName || !food
            ? 0
            : Math.round(effectiveFoodUnits(food, sel.factor) * 1000) / 1000,
          unknownCarbs: !!sel.unknownName,
          unknownEaten: sel.unknownEaten ?? null,
          unknownUnitFa: sel.unknownUnitFa ?? null,
          tipDone: sel.tipDone === true,
          tipFa: food?.fat_protein?.tip_fa ?? null,
          fatG: sel.unknownName ? (sel.fatG ?? null) : null,
          proteinG: sel.unknownName ? (sel.proteinG ?? null) : null,
          labelCarbsG: food?.labelCarbsG ?? null,
          labelFatG: food?.labelFatG ?? null,
          labelProteinG: food?.labelProteinG ?? null,
          labelAmount: food?.labelAmount ?? null,
          labelUnit: food?.labelUnit ?? null,
          zeroCarbsConfirmed: food?.zeroCarbsConfirmed === true,
        };
      }),
      hasUnknownCarbs: unknownSelected.length > 0,
      injectionSite: injectionSite || null,
      warningsAcknowledged: warnings,
      duplicateReason: (duplicateWarning || serverDuplicate)
        ? duplicateReason.trim() : null,
      settingsUpdatedAt: s.settingsUpdatedAt,
    };
    const timeErr = entryTimeError(manualTime, wallTime);
    const occurredAt = resolveEntryIso(manualTime, wallTime);
    if (timeErr || !occurredAt) {
      setSaveError(timeErr ?? "تاریخ و ساعت دستی درست نیست؛ دوباره چک کن.");
      return;
    }
    setSaveError("");
    const ok = await props.write("addEntry", {
      kind: "meal", status, occurredAt, payload,
      ...(blockedOutcome && overrideOk
        ? { managerPin: overridePin.trim() }
        : glucoseAge?.needsFresh && staleOverrideOk
          ? { managerPin: staleOverridePin.trim() } : {}),
    }, tempEntry("meal", status, payload, occurredAt),
    (msg, code) => {
      setSaveErrorCode(code ?? "");
      setSaveError(`ذخیره نشد: ${msg}`);
    });
    if (ok !== "failed") {
      const alarmAt = status !== "pending" && (suggestedUnits > 0 || foodUnits > 0)
        ? new Date(new Date(occurredAt).getTime() + s.twoHourMinutes * 60000)
        : null;
      const lateAlarmAt = status !== "pending" && fpSummary.high
        && fatProteinSettings.enabled && fatProteinSettings.lateCheckEnabled
        ? new Date(new Date(occurredAt).getTime()
          + fpSummary.lateCheckMinutes * 60000)
        : null;
      try { sessionStorage.removeItem(STORAGE_KEYS.mealDraft); } catch { /* ignore */ }
      setSuccessInfo({
        alarmAtIso: alarmAt?.toISOString() ?? null, status,
        queued: ok === "queued",
        lateAlarmAtIso: lateAlarmAt?.toISOString() ?? null,
        fatProteinMessageFa: fpSummary.messageFa,
      });
      setOverridePin(""); setOverrideReason("");
      setStaleOverridePin(""); setStaleOverrideReason("");
      setOverrideConfirmed(false); setActualText(""); setActualReason("");
      setStep(4);
      window.scrollTo({ top: 0 });
    }
  }

  return (
    <div className="space-y-4">
      {step < 4 && (
        <p className="text-sm font-bold text-[var(--dim)]">
          {meal === "snack"
            ? step === 2 ? "قدم ۱: خوراکی" : step === 1 ? "قدم ۲: قند" : "نتیجه"
            : `قدم ${faNum(step)} از ${faNum(3)}`}
        </p>
      )}
      {step < 4 && restoredDraft && !draftDismissed && (
        <Card tone="warn">
          <p className="font-bold">
            انتخاب قبلی برگشته است (از ساعت {fmtTime(new Date(restoredDraft.at).toISOString())}
            {restoredDraft.count ? `، ${faNum(restoredDraft.count)} خوراکی` : ""}
            {restoredDraft.glucoseText ? `، قند نوشته‌شده ${faText(String(restoredDraft.glucoseText))}` : ""}).
            وعده‌ای که الان انتخاب کردی همان می‌ماند؛ اگر این انتخاب مال این وعده نیست، پاکش کن.
          </p>
          <div className="mt-3 grid grid-cols-2 gap-3">
            <BigButton variant="danger" onClick={() => {
              setSelected([]); setGlucoseText(""); setSearch("");
              try { sessionStorage.removeItem(STORAGE_KEYS.mealDraft); } catch { /* ignore */ }
              setDraftDismissed(true);
            }}>انتخاب قبلی را پاک کن</BigButton>
            <BigButton variant="soft" onClick={() => setDraftDismissed(true)}>
              مال همین وعده است
            </BigButton>
          </div>
        </Card>
      )}
      {step === 4 && successInfo && (
        <Card tone="accent">
          <h2 className="text-2xl font-bold">
            {successInfo.queued ? "در صف ثبت است؛ هنوز روی سرور ذخیره نشده." : "ثبت شد."}
          </h2>
          {successInfo.queued && (
            <p className="mt-2 text-lg font-bold">
              وقتی اینترنت برگردد خودش فرستاده می‌شود؛ تا آن وقت در همین گوشی می‌ماند.
            </p>
          )}
          {successInfo.fatProteinMessageFa && (
            <p className="mt-2 text-lg font-bold">{successInfo.fatProteinMessageFa}</p>
          )}
          {successInfo.lateAlarmAtIso && (
            <p className="mt-2 text-lg font-bold">
              تست دیررس ساعت {fmtTime(successInfo.lateAlarmAtIso)} تهران است؛
              {hasNativeAlarms()
                ? " آلارمش خودش تنظیم شد."
                : " در نسخه وب آلارم با برنامه بسته نمی‌آید؛ ساعت را یادت بماند یا برنامه را باز نگه دار."}
            </p>
          )}
          {successInfo.alarmAtIso ? (
            <p className="mt-2 text-xl font-bold leading-relaxed">
              تست بعدی ساعت {fmtTime(successInfo.alarmAtIso)} تهران است؛
              {hasNativeAlarms()
                ? " آلارمش خودش تنظیم شد و لازم نیست چیزی را دستی تنظیم کنی."
                : " در نسخه وب آلارم با برنامه بسته نمی‌آید؛ ساعت را یادت بماند یا برنامه را باز نگه دار."}
            </p>
          ) : (
            <p className="mt-2 text-lg font-bold">
              {successInfo.status === "pending"
                ? "وقتی تزریق کردی، از صفحه خانه «زدم» را بزن تا آلارم تست بعدی تنظیم شود."
                : "در دفتر ثبت شد."}
            </p>
          )}
          <div className="mt-4">
            <BigButton onClick={() => props.go("home")}>برگرد به خانه</BigButton>
          </div>
        </Card>
      )}

      {step === 1 && snackFlow && (
        <>
          {/* Snack glucose step: ONE state, ONE message. No last-glucose
              card, no use-the-old-one button, no prefilled old number,
              no contradictory hint. The manager override for a stale
              reading is hidden in a small fold and needs PIN + reason. */}
          <h2 className="text-2xl font-bold">
            {snackFlow.kind === "zero_carb" ? "ثبت میان‌وعده" : "قند قبل میان‌وعده"}
          </h2>
          <Card tone={snackFlow.kind === "carb_needs_fresh" ? "warn" : "accent"}>
            <p className="text-xl font-bold leading-relaxed">
              {snackFlowMessageFa(snackFlow)}
            </p>
          </Card>
          {snackFlow.kind !== "carb_fresh" && (
            <NumberField
              label={snackFlow.kind === "zero_carb" ? "قند الان چنده؟" : "قند تازه چنده؟"}
              value={glucoseText}
              onChange={onGlucoseTextChange}
              autoFocus integer />
          )}
          {error && <p role="alert" className="font-bold text-[var(--danger)]">{error}</p>}
          {glucose !== null && glucose <= 800 && (
            <KetoneGuidanceCard decision={ketoneDecisionFor(s, entries, glucose, {
              sick: snackIllness || fever,
              symptoms: fever ? ["fever"] : [],
            })} />
          )}
          <BigButton onClick={() => {
            if (snackFlow.kind === "carb_fresh") {
              setGlucoseText(String(snackFlow.lastGlucose.value));
              setGlucoseMeasuredAt(snackFlow.lastGlucose.measuredAtIso);
              setError("");
              if (snackFlow.lastGlucose.value < s.hypoThreshold) {
                props.openHypo(snackFlow.lastGlucose.value);
                return;
              }
              setStep(3);
              return;
            }
            nextFromStep1();
          }}>
            {snackFlow.kind === "zero_carb" ? "ادامه" : "حساب کن"}
          </BigButton>
          {snackFlow.kind === "carb_needs_fresh" && snackFlow.lastGlucose && (
            <details className="rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] p-3">
              <summary className="text-sm font-bold text-[var(--dim)]">
                مدیر: استفاده از همان قند قبلی
              </summary>
              <p className="mt-2 text-sm text-[var(--dim)]">
                فقط مدیر، با رمز مدیر و دلیل نوشته‌شده. قند قبلی و ساعتش
                و این دلیل در دفتر ثبت می‌شود.
              </p>
              <NumericInput aria-label="رمز مدیر برای استفاده از قند قبلی"
                type="password" integer autoComplete="off"
                value={staleOverridePin} onChange={setStaleOverridePin}
                placeholder="رمز مدیر"
                className="mt-2 min-h-12 w-full rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3 text-center text-xl font-bold" />
              <input type="text" value={staleOverrideReason}
                aria-label="دلیل استفاده از قند قبلی"
                placeholder="دلیل استفاده از همین قند"
                onChange={(e) => setStaleOverrideReason(e.target.value)}
                className="mt-2 min-h-12 w-full rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3" />
              <button type="button" disabled={!staleOverrideOk}
                aria-label="با همان قند قبلی حساب کن"
                onClick={() => {
                  const last = snackFlow.lastGlucose;
                  if (!last) return;
                  setGlucoseText(String(last.value));
                  setGlucoseMeasuredAt(last.measuredAtIso);
                  setError("");
                  if (last.value < s.hypoThreshold
                    && Date.now() - new Date(last.measuredAtIso).getTime() <= 30 * 60000) {
                    props.openHypo(last.value);
                    return;
                  }
                  setStep(3);
                }}
                className="mt-3 min-h-12 w-full rounded-full bg-[var(--surface2)] px-5 py-2 font-bold border border-[var(--border)] disabled:opacity-40">
                با همان قند قبلی حساب کن
              </button>
            </details>
          )}
          <EntryTimeField manual={manualTime} setManual={setManualTime}
            wall={wallTime} setWall={setWallTime} />
          <BigButton variant="soft" onClick={() => setStep(2)}>
            برگرد به خوراکی
          </BigButton>
        </>
      )}

      {step === 1 && !snackFlow && (
        <>
          <h2 className="text-2xl font-bold">کدام وعده است؟</h2>
          <p className="text-[var(--dim)]">
            {meal === "snack"
              ? "میان‌وعده انتخاب شده؛ قند قبل میان‌وعده را بگیر."
              : "وعده از ساعت تهران انتخاب شد؛ اگر درست نیست رویش بزن."}
          </p>
          <div className="flex flex-wrap gap-2">
            {(Object.keys(MEAL_LABELS) as MealKey[]).map((m) => (
              <Chip key={m} label={MEAL_LABELS[m]} active={meal === m}
                onClick={() => {
                  setMeal(m); setMealTouched(true);
                  setCategory(m === "snack" ? "میان‌وعده‌ها" : "همه");
                }} />
            ))}
          </div>
          <div className="flex flex-wrap gap-2">
            <Chip label="بازی / فعالیت دارد" active={snackActivity}
              onClick={() => setSnackActivity(!snackActivity)} />
            <Chip label="بیمار است" active={snackIllness}
              onClick={() => setSnackIllness(!snackIllness)} />
            <Chip label="چرب / پروتئینی است" active={highFatProtein}
              onClick={() => setHighFatProtein(!highFatProtein)} />
            <Chip label="تب دارد" active={fever}
              onClick={() => setFever(!fever)} />
          </div>
          {snackActivity && <Card><p className="font-bold">برنامه ورزش: {exercisePlanFa(glucose, s)}</p></Card>}
          {lastGlucoseEntry && (() => {
            const age = assessGlucoseAge({
              measuredAtIso: lastGlucoseEntry.occurredAt,
              nowIso: new Date().toISOString(), foodUnits: 1,
            });
            return (
              <Card>
                <p className="font-bold">
                  آخرین قند: {faNum(payloadNum(lastGlucoseEntry, "glucose") ?? 0)}
                  {" "}ساعت {fmtTime(lastGlucoseEntry.occurredAt)}
                  {" "}({faNum(age.ageMinutes)} دقیقه پیش)
                </p>
                <p className="text-sm text-[var(--dim)]">
                  {age.stale
                    ? "این قند قدیمی است؛ برای خوراکی کربوهیدراتی دوباره بگیر. برای خوراکی بدون واحد (مثل مرغ گریل و سالاد) تست تازه لازم نیست."
                    : "تازه است؛ می‌توانی همین را استفاده کنی."}
                </p>
                <button type="button"
                  aria-label="استفاده از آخرین قند با ساعتش"
                  onClick={() => {
                    const reused = String(payloadNum(lastGlucoseEntry, "glucose") ?? "");
                    reusedGlucoseRef.current = reused;
                    setGlucoseText(reused);
                    setGlucoseMeasuredAt(lastGlucoseEntry.occurredAt);
                  }}
                  className="mt-2 min-h-12 rounded-full bg-[var(--surface2)] px-5 py-2 font-bold border border-[var(--border)]">
                  همین قند را استفاده کن
                </button>
              </Card>
            );
          })()}
          <NumberField
            label={meal === "snack" ? "قند قبل میان‌وعده چنده؟" : "قند قبل غذا چنده؟"}
            value={glucoseText}
            onChange={onGlucoseTextChange}
            autoFocus integer />
          {glucoseMeasuredAt && (
            <p className="font-bold">
              قند ساعت {fmtTime(glucoseMeasuredAt)} استفاده می‌شود، نه قند الان.
              اگر قند تازه گرفتی، عدد تازه را بنویس تا ساعتش همین الان شود.
            </p>
          )}
          {glucoseMeasuredAt && glucose !== null && assessGlucoseAge({
            measuredAtIso: glucoseMeasuredAt, nowIso: entryIso, foodUnits: 1,
          }).needsFresh && (
            <details className="rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] p-3">
              <summary className="text-sm font-bold text-[var(--dim)]">
                مدیر: استفاده از همان قند قبلی
              </summary>
              <p className="mt-2 text-sm text-[var(--dim)]">
                این قند قدیمی است. استفاده از آن فقط با رمز مدیر و دلیل
                نوشته‌شده ممکن است؛ راه معمول قند تازه است.
              </p>
              <NumericInput aria-label="رمز مدیر برای استفاده از قند قبلی"
                type="password" integer autoComplete="off"
                value={staleOverridePin} onChange={setStaleOverridePin}
                placeholder="رمز مدیر"
                className="mt-2 min-h-12 w-full rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3 text-center text-xl font-bold" />
              <input type="text" value={staleOverrideReason}
                aria-label="دلیل استفاده از قند قبلی"
                placeholder="دلیل استفاده از همین قند"
                onChange={(e) => setStaleOverrideReason(e.target.value)}
                className="mt-2 min-h-12 w-full rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3" />
            </details>
          )}
          {error && <p role="alert" className="font-bold text-[var(--danger)]">{error}</p>}
          {glucose !== null && glucose <= 800 && (
            <KetoneGuidanceCard decision={ketoneDecisionFor(s, entries, glucose, {
              sick: snackIllness || fever,
              symptoms: fever ? ["fever"] : [],
            })} />
          )}
          <EntryTimeField manual={manualTime} setManual={setManualTime}
            wall={wallTime} setWall={setWallTime}
            onWallChange={(iso) => {
              if (!mealTouched) {
                const guessed = mealFromClock(new Date(iso));
                setMeal(guessed);
                setCategory(guessed === "snack" ? "میان‌وعده‌ها" : "همه");
              }
            }} />
          <BigButton onClick={nextFromStep1}>بعدی: چی خورد؟</BigButton>
        </>
      )}

      {step === 2 && (
        <>
          <h2 className="text-2xl font-bold">
            {meal === "snack" ? "میان‌وعده: چی می‌خورد؟ چقدر؟" : "چی خورد؟ چقدر؟"}
          </h2>
          {(() => {
            const dup = entries.find((e) => e.kind === "meal"
              && payloadStr(e, "meal") === meal
              && dayKey(new Date(e.occurredAt)) === dayKey(new Date())
              && (meal !== "snack"
                || Date.now() - new Date(e.occurredAt).getTime() < 60 * 60000));
            return dup ? (
              <Card tone="warn">
                <p className="font-bold">
                  {meal === "snack" ? "میان‌وعده" : "این وعده"} امروز ساعت{" "}
                  {fmtTime(dup.occurredAt)} ثبت شده است. اگر این ثبت دومِ
                  واقعی است ادامه بده؛ اگر اشتباهی بازش کردی برگرد.
                </p>
              </Card>
            ) : null;
          })()}
          <p className="text-[var(--dim)]">
            {meal === "snack"
              ? "اول خوراکی را انتخاب کن؛ بعد برنامه می‌گوید قند تازه لازم است یا نه."
              : "اسم غذا را جستجو کن؛ خود غذا اول می‌آید. غذای بدون واحد در مقدار معمول واحد ندارد؛ اگر جمعشان زیاد شود اضافه‌اش حساب می‌شود."}
          </p>
          {meal === "snack" && (
            <>
              <div className="flex flex-wrap items-center gap-2">
                <button type="button" aria-label="نشانه افت قند دارد"
                  onClick={() => props.openHypo(
                    glucose !== null && glucoseMeasuredAt
                      && Date.now() - new Date(glucoseMeasuredAt).getTime() <= 30 * 60000
                      ? glucose
                      : glucose !== null && !glucoseMeasuredAt && !restoredDraft
                        ? glucose : null)}
                  className="min-h-12 rounded-full bg-[var(--danger-soft)] px-5 py-2 font-bold text-[var(--danger)] border border-[var(--border)]">
                  نشانه افت قند دارد؟
                </button>
              </div>
              <div className="flex flex-wrap gap-2">
                <Chip label="بازی / فعالیت دارد" active={snackActivity}
                  onClick={() => setSnackActivity(!snackActivity)} />
                <Chip label="بیمار است" active={snackIllness}
                  onClick={() => setSnackIllness(!snackIllness)} />
                <Chip label="چرب / پروتئینی است" active={highFatProtein}
                  onClick={() => setHighFatProtein(!highFatProtein)} />
                <Chip label="تب دارد" active={fever}
                  onClick={() => setFever(!fever)} />
              </div>
            </>
          )}
          {meal === "snack" && (() => {
            const freshGlucose = glucose
              ?? (lastReading && Date.now() - new Date(lastReading.measuredAtIso).getTime() <= 30 * 60000
                && Date.now() - new Date(lastReading.measuredAtIso).getTime() >= -5 * 60000
                ? lastReading.value : null);
            const basisFa = freshGlucose !== null && lastReading && glucose === null
              ? `بر اساس قند ${faNum(lastReading.value)} ساعت ${fmtTime(lastReading.measuredAtIso)}`
              : freshGlucose === null && lastReading
                ? `آخرین قند ${faNum(lastReading.value)} ساعت ${fmtTime(lastReading.measuredAtIso)} تازه نیست`
                : undefined;
            const parts = tehranParts(new Date());
            const sugg = fillingSnackSuggestions(allFoods, {
              glucose: freshGlucose, hypoThreshold: s.hypoThreshold,
              nowMinutes: parts.hour * 60 + parts.minute,
              bedtimeTime: s.bedtimeTime, basisFa,
            });
            return (
              <Card tone={sugg.hypoFirst ? "danger" : "accent"}>
                <p className="mb-2 text-lg font-bold">{sugg.headlineFa}</p>
                {!sugg.hypoFirst && (
                  <div className="flex flex-wrap gap-2">
                    {sugg.items.map(({ food, tagFa }) => {
                      const isSel = selected.some((x) => x.foodId === food.id);
                      return (
                        <button key={food.id} type="button"
                          aria-label={`میان‌وعده سیرکننده ${food.name_fa} ${tagFa}`}
                          aria-pressed={isSel}
                          onClick={() => isSel
                            ? setSelected((prev) => prev.filter((x) => x.foodId !== food.id))
                            : setFactor(food.id, 1)}
                          className={`min-h-12 rounded-full px-4 py-2 font-bold border ${isSel
                            ? "bg-[var(--accent)] text-[var(--on-accent)] border-[var(--accent)]"
                            : "bg-[var(--surface)] text-[var(--text)] border-[var(--border)]"}`}>
                          {food.name_fa} · {food.reference.label_fa} · {food.food_units.typical === 0 ? "بدون واحد" : `${faNum(food.food_units.typical, 2)} واحد`} · {tagFa}
                        </button>
                      );
                    })}
                  </div>
                )}
              </Card>
            );
          })()}
          {usualWarning && (
            <Card tone="warn"><p className="font-bold">{usualWarning}</p></Card>
          )}
          {savedUnknowns.length > 0 && (
            <div className="flex flex-wrap items-center gap-2">
              <span className="text-sm font-bold text-[var(--dim)]">نامشخص‌های قبلی:</span>
              {savedUnknowns.map((u) => (
                <span key={u.clientKey} className="flex items-center gap-1">
                  <button type="button" aria-label={`افزودن خوراکی نامشخص ${u.name}`}
                    onClick={() => setSelected((prev) => [...prev, {
                      foodId: `unknown:${newMutationId()}`, factor: 1,
                      unknownName: u.name, unknownEaten: u.eaten, unknownUnitFa: u.unitFa,
                    }])}
                    className="rounded-full bg-[var(--warn-soft)] px-3 py-1 text-sm font-bold border border-[var(--warn)]">
                    {u.name} (نامشخص)
                  </button>
                  <button type="button" aria-label={`اصلاح ${u.name} در نامشخص‌های قبلی`}
                    onClick={() => editUnknownFood(u)}
                    className="rounded-full px-2 py-1 text-sm font-bold text-[var(--dim)]">اصلاح</button>
                  <button type="button" aria-label={`حذف ${u.name} از نامشخص‌های قبلی`}
                    onClick={() => void deleteUnknownFood(u)}
                    className="rounded-full px-2 py-1 text-sm font-bold text-[var(--dim)]">×</button>
                </span>
              ))}
            </div>
          )}

          <Card tone={showLabelForm ? "accent" : "plain"}>
            {!showLabelForm ? (
              <>
                <p className="mb-3 text-lg font-bold">خوراکی در لیست نیست؟</p>
                <BigButton variant="soft" ariaLabel="خوراکی در لیست نیست؟ از روی برچسب اضافه کن"
                  onClick={() => {
                    if (search.trim() && !labelName) setLabelName(search.trim());
                    setEditingUnknownKey("");
                    setShowLabelForm(true);
                  }}>
                  از روی برچسب بسته اضافه کن
                </BigButton>
              </>
            ) : (
              <div className="space-y-4">
                <p className="text-xl font-bold">خوراکی تازه از روی برچسب</p>
                <Card tone="warn">
                  <p className="text-lg font-bold">نبودن کربوهیدرات روی برچسب یعنی «نامشخص»، نه صفر.</p>
                  <p className="mt-1">
                    صفر فقط وقتی درست است که صریحاً «کربوهیدرات کل: ۰» نوشته باشد.
                  </p>
                  <details className="mt-1">
                    <summary className="font-bold">چرا؟ مثال شیر و بیسکویت</summary>
                    <p className="mt-1">
                      برچسب چراغ‌راهنمای ایرانی معمولاً فقط انرژی، قند، چربی، نمک و اسید چرب ترانس را نشان می‌دهد
                      و «کربوهیدرات کل» ممکن است اصلاً نوشته نشده باشد.
                      روی شیر کم‌چرب قند را ۰ نوشته، ولی شیر لاکتوز دارد و کربوهیدراتش صفر نیست.
                      روی بیسکویت کرم‌دار هم ممکن است فقط قند و چربی نوشته باشد؛ از روی قند نمی‌شود کربوهیدرات کل را حساب کرد.
                    </p>
                  </details>
                </Card>
                <label className="block">
                  <span className="mb-2 block text-lg font-bold">۱) اسم خوراکی چیست؟</span>
                  <input {...FIELDS.addCustomFood.name} aria-label="اسم خوراکی تازه"
                    placeholder="مثلاً شیر فلان، بیسکویت فلان"
                    value={labelName} onChange={(e) => setLabelName(e.target.value)}
                    className="w-full rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-4 py-3 text-lg font-bold" />
                </label>
                <div>
                  <p className="mb-2 text-lg font-bold">۲) روی بسته «کربوهیدرات کل» نوشته؟</p>
                  <p className="mb-2 text-sm text-[var(--dim)]">
                    پشت بسته را هم نگاه کن؛ گاهی جدول کامل ارزش غذایی آنجاست و کربوهیدرات کل را نوشته.
                  </p>
                  <div className="grid grid-cols-1 gap-2">
                    <button type="button" aria-label="کربوهیدرات کل روی بسته نوشته"
                      aria-pressed={labelMode === "carbs"}
                      onClick={() => { setLabelMode("carbs"); setLabelFatText(""); setLabelProteinText(""); setLabelError("چربی و پروتئین پاک شد؛ در این حالت برای مقدار مرجع برچسب است، دوباره از روی بسته بنویس."); }}
                      className={`rounded-[var(--radius)] px-4 py-3 text-lg font-bold border ${labelMode === "carbs"
                        ? "bg-[var(--accent)] text-[var(--on-accent)] border-[var(--accent)]"
                        : "bg-[var(--surface2)] border-[var(--border)]"}`}>
                      بله، کربوهیدرات کل نوشته
                    </button>
                    <button type="button" aria-label="کربوهیدرات کل روی بسته نوشته نشده"
                      aria-pressed={labelMode === "unknown"}
                      onClick={() => { setLabelMode("unknown"); setLabelFatText(""); setLabelProteinText(""); setLabelError("چربی و پروتئین پاک شد؛ در این حالت برای مقدار خورده است، دوباره بنویس."); }}
                      className={`rounded-[var(--radius)] px-4 py-3 text-lg font-bold border ${labelMode === "unknown"
                        ? "bg-[var(--warn)] text-[var(--on-warn)] border-[var(--warn)]"
                        : "bg-[var(--surface2)] border-[var(--border)]"}`}>
                      نه، فقط قند و چربی و نمک نوشته
                    </button>
                  </div>
                </div>
                {labelMode === "unknown" && (
                  <Card tone="warn">
                    <p className="text-lg font-bold">پس کربوهیدراتش نامشخص است؛ برنامه صفر حسابش نمی‌کند.</p>
                    <p className="mt-2 font-bold">راه‌های امن:</p>
                    <ul className="mt-1 list-inside list-disc space-y-1">
                      <li>پشت بسته را نگاه کن؛ اگر جدول کامل هست و کربوهیدرات کل نوشته، دکمه «بله» را بزن و همان را وارد کن.</li>
                      <li>خوراکی مشابهش را از بانک غذا انتخاب کن تا حسابش مشخص باشد.</li>
                      <li>یا همین خوراکی را با علامت «نامشخص» ثبت کن؛ در حساب انسولین نمی‌آید و صفر هم حساب نمی‌شود. عکس برچسب را نگه دار و از تیم درمان بپرس.</li>
                    </ul>
                    <button type="button" aria-label="خوراکی مشابه را از لیست انتخاب می‌کنم"
                      onClick={() => {
                        setShowLabelForm(false); setLabelError("");
                        setCategory(meal === "snack" ? "میان‌وعده‌ها" : "همه");
                        setOnlyFavorites(false); setSearch("");
                      }}
                      className="mt-3 w-full rounded-[var(--radius)] bg-[var(--surface)] px-4 py-3 font-bold border border-[var(--warn)]">
                      خوراکی مشابه را از لیست انتخاب می‌کنم
                    </button>
                  </Card>
                )}
                {labelMode === "carbs" && (
                <>
                <label className="block">
                  <span className="mb-2 block text-lg font-bold">۳) کربوهیدرات کل چند گرم است؟</span>
                  <NumericInput aria-label="کربوهیدرات کل روی برچسب به گرم"
                    placeholder="گرم کربوهیدرات کل"
                    value={labelCarbsText} onChange={setLabelCarbsText}
                    className="w-full rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 text-center text-2xl font-bold" />
                </label>
                <div className="grid grid-cols-2 gap-3">
                  <label className="block">
                    <span className="mb-2 block font-bold">چربی روی برچسب (گرم، اگر نوشته)</span>
                    <NumericInput aria-label="چربی روی برچسب به گرم"
                      placeholder="خالی = نامشخص"
                      value={labelFatText} onChange={setLabelFatText}
                      className="w-full rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 text-center text-xl font-bold" />
                  </label>
                  <label className="block">
                    <span className="mb-2 block font-bold">پروتئین روی برچسب (گرم، اگر نوشته)</span>
                    <NumericInput aria-label="پروتئین روی برچسب به گرم"
                      placeholder="خالی = نامشخص"
                      value={labelProteinText} onChange={setLabelProteinText}
                      className="w-full rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 text-center text-xl font-bold" />
                  </label>
                </div>
                <p className="text-sm text-[var(--dim)]">
                  چربی و پروتئین برای همان مقداری است که پایین می‌نویسی.
                  اگر روی برچسب نوشته نشده خالی بگذار؛ نامشخص می‌ماند و صفر حساب نمی‌شود.
                </p>
                {labelCarbs === 0 && (
                  <Card tone="warn">
                    <label className="flex items-start gap-3 text-lg font-bold">
                      <input type="checkbox"
                        aria-label="روی برچسب صریحاً کربوهیدرات کل صفر نوشته شده است"
                        checked={zeroCarbsConfirmed}
                        onChange={(e) => setZeroCarbsConfirmed(e.target.checked)}
                        className="mt-1 h-7 w-7 shrink-0" />
                      <span>
                        روی برچسب صریحاً «کربوهیدرات کل: ۰» نوشته شده است؛
                        فقط قند صفر نیست و کربوهیدرات هم جا نیفتاده است.
                      </span>
                    </label>
                  </Card>
                )}
                <div>
                  <p className="mb-2 text-lg font-bold">۴) این عدد برای چه مقداری است؟</p>
                  <div className="flex flex-wrap gap-2">
                    {LABEL_UNITS.map((u) => (
                      <Chip key={u.key} label={u.fa} active={labelUnit === u.key}
                        onClick={() => setLabelUnit(u.key)} />
                    ))}
                  </div>
                  <NumericInput aria-label="مقدار مرجع روی برچسب"
                    placeholder={`مقدار به ${labelUnitFa(labelUnit)}`}
                    value={labelAmountText} onChange={setLabelAmountText}
                    className="mt-3 w-full rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 text-center text-2xl font-bold" />
                  <div className="mt-2 flex flex-wrap gap-2">
                    {(labelUnit === "gram" || labelUnit === "ml"
                      ? [{ label: "هر ۱۰۰", value: "100" }, { label: "هر ۱", value: "1" }]
                      : [{ label: "هر ۱", value: "1" }, { label: "هر ۲", value: "2" }]
                    ).map((preset) => (
                      <button key={preset.label} type="button"
                        aria-label={`مقدار مرجع ${preset.label} ${labelUnitFa(labelUnit)}`}
                        onClick={() => setLabelAmountText(preset.value)}
                        className="rounded-full bg-[var(--surface2)] px-3 py-1 text-sm font-bold border border-[var(--border)]">
                        {preset.label} {labelUnitFa(labelUnit)}
                      </button>
                    ))}
                  </div>
                  <p className="mt-2 text-sm text-[var(--dim)]">
                    مثال: «در هر ۱۰۰ گرم» یعنی مقدار ۱۰۰ گرم؛ «هر لیوان» یعنی ۱ لیوان؛ «هر بسته ۴۰ گرم» یعنی ۴۰ گرم.
                  </p>
                </div>
                </>
                )}
                {labelMode === "unknown" && (
                  <div className="grid grid-cols-2 gap-3">
                    <label className="block">
                      <span className="mb-2 block font-bold">چربی مقدار خورده (گرم، اگر نوشته)</span>
                      <NumericInput aria-label="چربی مقدار خورده به گرم"
                        placeholder="خالی = نامشخص"
                        value={labelFatText} onChange={setLabelFatText}
                        className="w-full rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 text-center text-xl font-bold" />
                    </label>
                    <label className="block">
                      <span className="mb-2 block font-bold">پروتئین مقدار خورده (گرم، اگر نوشته)</span>
                      <NumericInput aria-label="پروتئین مقدار خورده به گرم"
                        placeholder="خالی = نامشخص"
                        value={labelProteinText} onChange={setLabelProteinText}
                        className="w-full rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 text-center text-xl font-bold" />
                    </label>
                  </div>
                )}
                <div>
                  <p className="mb-2 text-lg font-bold">
                    {labelMode === "carbs" ? "۵" : "۳"}) {child} چقدر خورد؟ (به {labelUnitFa(labelUnit)})
                  </p>
                  {labelMode === "unknown" && (
                    <div className="mb-3 flex flex-wrap gap-2">
                      {LABEL_UNITS.map((u) => (
                        <Chip key={u.key} label={u.fa} active={labelUnit === u.key}
                          onClick={() => setLabelUnit(u.key)} />
                      ))}
                    </div>
                  )}
                  <label className="block">
                  <NumericInput aria-label="مقدار خورده‌شده"
                    placeholder={`چند ${labelUnitFa(labelUnit)}؟`}
                    value={labelEatenText} onChange={setLabelEatenText}
                    className="w-full rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 text-center text-2xl font-bold" />
                  <div className="mt-2 flex flex-wrap gap-2">
                    {(labelUnit === "gram" || labelUnit === "ml"
                      ? [{ label: "۱۰", value: "10" }, { label: "۲۰", value: "20" },
                        { label: "۳۰", value: "30" }, { label: "۵۰", value: "50" }]
                      : [{ label: "نصف", value: "0.5" }, { label: "یک", value: "1" },
                        { label: "دو", value: "2" }]).map((preset) => (
                      <button key={preset.label} type="button"
                        aria-label={`مقدار خورده ${preset.label} ${labelUnitFa(labelUnit)}`}
                        onClick={() => setLabelEatenText(preset.value)}
                        className="rounded-full bg-[var(--surface2)] px-3 py-1 text-sm font-bold border border-[var(--border)]">
                        {preset.label} {labelUnitFa(labelUnit)}
                      </button>
                    ))}
                  </div>
                  <p className="mt-2 text-sm text-[var(--dim)]">
                    نصف بسته یا نصف لیوان یعنی ۰٫۵؛ دو عدد یعنی ۲؛ ۲۰ گرم یعنی ۲۰.
                  </p>
                  </label>
                </div>
                {labelMode === "carbs" && labelPreview && !labelFormError() && (
                  <Card tone="accent">
                    <p className="text-lg font-bold">
                      حسابش: {faNum(labelEaten ?? 0, 2)} {labelUnitFa(labelUnit)} یعنی
                      {" "}{faNum(labelPreview.carbsEaten, 1)} گرم کربوهیدرات
                      {" "}= {faNum(labelPreview.units, 2)} واحد غذا
                    </p>
                    <p className="mt-1 text-sm text-[var(--dim)]">
                      هر ۱۵ گرم کربوهیدرات، ۱ واحد غذاست. این خوراکی در «خوراکی‌های من» می‌ماند
                      تا دفعه بعد فقط انتخابش کنی.
                    </p>
                  </Card>
                )}
                {labelError && <p role="alert" className="font-bold text-[var(--danger)]">{labelError}</p>}
                <div className="grid grid-cols-2 gap-3">
                  {labelMode === "carbs" ? (
                    <BigButton ariaLabel="اضافه کن و به این وعده حساب کن"
                      onClick={() => void addLabelFood()}>
                      به این وعده اضافه کن
                    </BigButton>
                  ) : (
                    <BigButton variant="warn" ariaLabel="بدون حساب قطعی با علامت نامشخص ثبت کن"
                      onClick={() => void addUnknownFood()}>
                      {editingUnknownKey
                        ? "اصلاح خوراکی نامشخص را ذخیره کن"
                        : "با علامت نامشخص ثبت کن"}
                    </BigButton>
                  )}
                  <BigButton variant="soft" ariaLabel="بستن فرم برچسب"
                    onClick={() => { setShowLabelForm(false); setLabelError(""); }}>
                    برگرد
                  </BigButton>
                </div>
              </div>
            )}
          </Card>

          {state.usualMeals.length > 0 && (
            <Card tone="accent">
              <p className="mb-2 font-bold">وعده‌های همیشگی ما</p>
              <div className="space-y-2">
                {state.usualMeals.map((u) => (
                  <div key={u.id} className="flex items-center gap-2">
                    <button type="button" aria-label={`انتخاب ${u.name}`}
                      onClick={() => {
                        if (selected.length > 0
                          && !window.confirm("انتخاب فعلی با این وعده همیشگی جایگزین شود؟")) return;
                        const missing: string[] = [];
                        setSelected(u.items.map((it) => {
                          const foodId = String(it.foodId);
                          const name = typeof it.name === "string" && it.name
                            ? it.name : "خوراکی حذف‌شده";
                          if (typeof it.unknownName === "string" && it.unknownName) {
                            return {
                              foodId, factor: Number(it.factor) || 1,
                              unknownName: it.unknownName,
                              unknownEaten: typeof it.unknownEaten === "number" ? it.unknownEaten : 1,
                              unknownUnitFa: typeof it.unknownUnitFa === "string" ? it.unknownUnitFa : "عدد",
                              fatG: typeof it.fatG === "number" ? it.fatG : null,
                              proteinG: typeof it.proteinG === "number" ? it.proteinG : null,
                            };
                          }
                          if (!allFoodById.has(foodId)) {
                            // Deleted label food: unknown, never silent zero.
                            missing.push(name);
                            return {
                              foodId: `unknown:${newMutationId()}`, factor: 1,
                              unknownName: name, unknownEaten: 1, unknownUnitFa: "عدد",
                            };
                          }
                          return { foodId, factor: Number(it.factor) || 1 };
                        }));
                        setUsualWarning(missing.length > 0
                          ? `«${missing.join("، ")}» از «خوراکی‌های من» حذف شده؛ نامشخص حساب شد و صفر نیست. از روی برچسب دوباره اضافه‌اش کن یا از این وعده حذفش کن.`
                          : "");
                      }}
                      className="flex-1 rounded-[var(--radius)] bg-[var(--surface)] px-4 py-3 text-right font-bold border border-[var(--border)]">
                      {u.name}
                    </button>
                    <button type="button" aria-label={`حذف ${u.name}`}
                      onClick={() => {
                        if (window.confirm(`وعده همیشگی «${u.name}» حذف شود؟`)) {
                          void props.write("deleteUsualMeal", { id: u.id });
                        }
                      }}
                      className="rounded-full bg-[var(--surface2)] px-3 py-2 font-bold">حذف</button>
                  </div>
                ))}
              </div>
            </Card>
          )}

          {!search.trim() && (
            <div className="mb-3">
              <p className="mb-2 text-lg font-bold">غذاهای همیشگی</p>
              <div className="flex flex-wrap gap-2">
                {frequentFoods(entries).map((ff) => {
                  const food = allFoodById.get(ff.foodId);
                  if (!food) return null;
                  const sel = selected.find((x) => x.foodId === ff.foodId);
                  if (!sel) {
                    const info0 = foodAmountInfo(food);
                    return (
                      <button key={ff.foodId} type="button"
                        aria-label={`افزودن ${food.name_fa} با مقدار قبلی`}
                        aria-pressed={false}
                        onClick={() => setFactor(ff.foodId, ff.factor)}
                        className="min-h-14 rounded-full border px-4 py-2 text-lg font-bold bg-[var(--surface)] border-[var(--border)]">
                        {food.name_fa}
                        <span className="block text-sm font-normal">
                          {ff.count > 0 && info0.amountPerRef
                            ? `مقدار قبلی: ${faNum(info0.amountPerRef * ff.factor, 1)} ${info0.amountUnitFa} = ${faNum(effectiveFoodUnits(food, ff.factor), 2)} واحد`
                            : `${food.reference.label_fa} = ${food.food_units.typical === 0 ? "بدون واحد" : `${faNum(food.food_units.typical, 2)} واحد`}`}
                        </span>
                      </button>
                    );
                  }
                  // Selected: amount controls live ON this card, in the
                  // household unit — never "adjust it below".
                  const info = foodAmountInfo(food);
                  return (
                    <div key={ff.foodId}
                      className="w-full rounded-[var(--radius)] border border-transparent bg-[var(--accent)] px-4 py-3 text-[var(--on-accent)]">
                      <p className="text-lg font-bold">{food.name_fa}</p>
                      <p className="text-base font-bold" aria-live="polite">
                        {info.amountPerRef
                          ? `${faNum(info.amountPerRef * sel.factor, 1)} ${info.amountUnitFa}`
                          : `${faNum(sel.factor, 2)} برابر`}
                        {" = "}{faNum(effectiveFoodUnits(food, sel.factor), 2)} واحد غذا
                      </p>
                      <div className="mt-2 grid grid-cols-3 gap-2">
                        <button type="button"
                          aria-label={`${info.stepLabelFa} کم کن ${food.name_fa}`}
                          onClick={() => changeFactor(food.id, -info.stepFactor)}
                          className="min-h-12 rounded-[var(--radius)] bg-[var(--surface)] px-2 py-2 font-bold text-[var(--text)]">
                          − {info.stepLabelFa}
                        </button>
                        <button type="button"
                          aria-label={`${info.stepLabelFa} اضافه کن ${food.name_fa}`}
                          onClick={() => changeFactor(food.id, info.stepFactor)}
                          className="min-h-12 rounded-[var(--radius)] bg-[var(--surface)] px-2 py-2 font-bold text-[var(--text)]">
                          + {info.stepLabelFa}
                        </button>
                        <button type="button"
                          aria-label={`حذف ${food.name_fa} از این وعده`}
                          onClick={() => setSelected((prev) => prev.filter((x) => x.foodId !== food.id))}
                          className="min-h-12 rounded-[var(--radius)] bg-[var(--danger-soft)] px-2 py-2 font-bold text-[var(--danger)]">
                          حذف
                        </button>
                      </div>
                      {info.amountPerRef !== null && info.amountPerRef > 0 && (
                        <div className="mt-2 flex items-center gap-2">
                          <NumericInput
                            aria-label={`مقدار خورده‌شده ${food.name_fa} به ${info.amountUnitFa}`}
                            placeholder={`چند ${info.amountUnitFa}؟`}
                            value={customAmounts[food.id] ?? ""}
                            onChange={(v) => setCustomAmounts({ ...customAmounts, [food.id]: v })}
                            className="w-28 rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-2 py-2 text-center font-bold text-[var(--text)]" />
                          <button type="button"
                            aria-label={`ثبت مقدار دقیق ${food.name_fa}`}
                            onClick={() => {
                              const v = parseNumInput(customAmounts[food.id] ?? "");
                              if (v === null || v <= 0 || !info.amountPerRef) {
                                setAmountError(`مقدار دقیق ${food.name_fa} درست نیست؛ یک عدد بزرگ‌تر از صفر بنویس.`);
                                return;
                              }
                              setAmountError("");
                              setFactor(food.id, v / info.amountPerRef);
                            }}
                            className="min-h-12 rounded-[var(--radius)] bg-[var(--surface)] px-4 py-2 font-bold text-[var(--text)]">
                            با این مقدار حساب کن
                          </button>
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
              <p className="mt-1 text-sm text-[var(--dim)]">
                مقدار قبلی فقط پیش‌فرض است؛ بعد از انتخاب، روی همان کارت با دکمه‌های کم و زیاد عوضش کن.
              </p>
            </div>
          )}

          <div className="sticky top-2 z-10 rounded-[var(--radius)] bg-[var(--bg)] py-2">
            <div className="flex gap-2">
              <input aria-label="جستجوی غذا" placeholder="جستجوی غذا… مثلاً شیر، برنج، نان"
                value={search}
                onChange={(e) => { setSearch(e.target.value); setOnlyFavorites(false); setShowCount(FOOD_PAGE_SIZE); }}
                className="h-14 flex-1 rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-4 text-lg" />
              {search.trim() && (
                <button type="button" aria-label="پاک کردن جستجو"
                  onClick={() => { setSearch(""); setShowCount(FOOD_PAGE_SIZE); }}
                  className="rounded-[var(--radius)] bg-[var(--surface2)] px-4 py-3 font-bold border border-[var(--border)]">
                  پاک کن
                </button>
              )}
            </div>
            {search.trim() && (
              <p className="mt-1 text-sm font-bold text-[var(--dim)]">
                {visibleFoods.length > 0
                  ? `${faNum(visibleFoods.length)} نتیجه؛ نزدیک‌ترین‌ها اول‌اند.`
                  : `برای «${search.trim()}» چیزی پیدا نشد.`}
              </p>
            )}
          </div>
          {amountError && (
            <p role="alert" className="font-bold text-[var(--danger)]">{amountError}</p>
          )}
          {!search.trim() && (
          <div className="flex flex-wrap gap-2 pb-1">
            <Chip label="همه" active={category === "همه" && !onlyFavorites}
              onClick={() => { setCategory("همه"); setOnlyFavorites(false); setShowCount(FOOD_PAGE_SIZE); }} />
            <Chip label="علاقه‌مندی‌ها" active={onlyFavorites}
              onClick={() => { setOnlyFavorites(!onlyFavorites); setShowCount(FOOD_PAGE_SIZE); }} />
            {customFoods.length > 0 && (
              <Chip label="خوراکی‌های من" active={category === "خوراکی‌های من" && !onlyFavorites}
                onClick={() => { setCategory("خوراکی‌های من"); setOnlyFavorites(false); setShowCount(FOOD_PAGE_SIZE); }} />
            )}
            <Chip label="میان‌وعده و خوراکی‌ها" active={category === "میان‌وعده‌ها" && !onlyFavorites}
              onClick={() => { setCategory("میان‌وعده‌ها"); setOnlyFavorites(false); setShowCount(FOOD_PAGE_SIZE); }} />
            <Chip label="بدون واحد (مقدار معمول)" active={category === "بدون واحد (مقدار معمول)" && !onlyFavorites}
              onClick={() => { setCategory("بدون واحد (مقدار معمول)"); setOnlyFavorites(false); setShowCount(FOOD_PAGE_SIZE); }} />
            {FOOD_BANK.categories_fa
              .filter((c) => c !== "میان‌وعده‌ها" && c !== "غذاهای بدون واحد قابل توجه")
              .map((c) => (
              <Chip key={c} label={c} active={category === c && !onlyFavorites}
                onClick={() => { setCategory(c); setOnlyFavorites(false); setShowCount(FOOD_PAGE_SIZE); }} />
            ))}
          </div>
          )}

          <div className="space-y-2 pb-40" style={fontScaleStyle(props.fontScales.food)}>
            {visibleFoodPage(visibleFoods, showCount, new Set(selected.map((x) => x.foodId))).map((food) => {
              const sel = selected.find((x) => x.foodId === food.id);
              const isFav = state.favorites.includes(food.id);
              const { amountPerRef, amountUnitFa, stepFactor, stepLabelFa } =
                foodAmountInfo(food);
              return (
                <Card key={food.id} compact tone={sel ? "accent" : "plain"}>
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <p className="text-lg font-bold">
                        {food.name_fa}
                        {food.customKey && pendingCustomKeys.includes(food.customKey) && (
                          <span className="mr-2 rounded-full bg-[var(--warn-soft)] px-2 py-1 text-sm font-bold text-[var(--warn)]">
                            هنوز روی سرور ذخیره نشده
                          </span>
                        )}
                      </p>
                      <p className="text-sm text-[var(--dim)]">
                        {food.reference.label_fa.startsWith("هر ")
                          ? food.reference.label_fa
                          : `هر ${food.reference.label_fa}`}
                        {food.reference.grams && !food.reference.label_fa.includes("گرم")
                          ? ` (حدود ${faNum(food.reference.grams)} گرم)` : ""}
                        {!food.reference.grams && food.reference.milliliters
                          && !food.reference.label_fa.includes("میلی")
                          ? ` (حدود ${faNum(food.reference.milliliters)} میلی‌لیتر)` : ""}
                        {" — "}
                        <strong className="text-[var(--text)]">
                          {food.food_units.typical === 0
                            ? "واحد ندارد (مقدار معمول)"
                            : `${food.carbs_g.max - food.carbs_g.min >= 10 ? "حدود " : ""}${faNum(food.food_units.typical, 2)} واحد غذا`}
                        </strong>
                      </p>
                      {food.uncertainty_note_fa && (sel || food.confidence_fa === "کم") && (
                        <details>
                          <summary className="text-sm font-bold text-[var(--dim)]">توضیح مقدار</summary>
                          <p className="text-sm text-[var(--dim)]">{food.uncertainty_note_fa}</p>
                        </details>
                      )}
                    </div>
                    <button type="button" aria-label={isFav ? `حذف ${food.name_fa} از علاقه‌مندی‌ها` : `افزودن ${food.name_fa} به علاقه‌مندی‌ها`} aria-pressed={isFav}
                      onClick={() => void props.write("toggleFavorite", { foodId: food.id, desired: !isFav })}
                      className="h-12 w-12 shrink-0 rounded-full bg-[var(--surface2)] text-xl">
                      {isFav ? "★" : "☆"}
                    </button>
                  </div>
                  <div className={`mt-2 grid gap-2 ${sel ? "grid-cols-4" : "grid-cols-3"}`}>
                    <button type="button" aria-label={`${stepLabelFa} کم کن ${food.name_fa}`}
                      disabled={!sel}
                      onClick={() => changeFactor(food.id, -stepFactor)}
                      className="rounded-[var(--radius)] bg-[var(--surface2)] px-2 py-1 text-sm font-bold border border-[var(--border)] disabled:opacity-40">
                      − {stepLabelFa}
                    </button>
                    <button type="button" aria-label={`${stepLabelFa} اضافه کن ${food.name_fa}`}
                      onClick={() => changeFactor(food.id, stepFactor)}
                      className="rounded-[var(--radius)] bg-[var(--surface2)] px-2 py-1 text-sm font-bold border border-[var(--border)]">
                      + {stepLabelFa}
                    </button>
                    <button type="button" aria-label={`یک مقدار کامل (${food.reference.label_fa}) اضافه کن ${food.name_fa}`}
                      onClick={() => changeFactor(food.id, 1)}
                      className="rounded-[var(--radius)] bg-[var(--accent)] px-2 py-1 text-sm font-bold text-[var(--on-accent)]">
                      + {food.reference.label_fa}
                    </button>
                    {sel && (
                      <button type="button" aria-label={`حذف ${food.name_fa} از این وعده`}
                        onClick={() => setSelected((prev) => prev.filter((x) => x.foodId !== food.id))}
                        className="rounded-[var(--radius)] bg-[var(--danger-soft)] px-2 py-1 text-sm font-bold text-[var(--danger)]">
                        حذف
                      </button>
                    )}
                  </div>
                  {sel && amountPerRef !== null && amountPerRef !== undefined && amountPerRef > 0 && (
                    <div className="mt-3 flex items-center gap-2">
                      <NumericInput aria-label={`مقدار خورده‌شده ${food.name_fa} به ${amountUnitFa}`}
                        placeholder={`چند ${amountUnitFa}؟`}
                        value={customAmounts[food.id] ?? ""}
                        onChange={(v) => setCustomAmounts({ ...customAmounts, [food.id]: v })}
                        className="w-28 rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-2 py-1 text-center font-bold" />
                      <button type="button" aria-label={`ثبت مقدار دقیق ${food.name_fa}`}
                        onClick={() => {
                          const v = parseNumInput(customAmounts[food.id] ?? "");
                          if (v === null || v <= 0 || !amountPerRef) {
                            setAmountError(`مقدار دقیق ${food.name_fa} درست نیست؛ یک عدد بزرگ‌تر از صفر بنویس.`);
                            return;
                          }
                          setAmountError("");
                          setFactor(food.id, v / amountPerRef);
                        }}
                        className="rounded-[var(--radius)] bg-[var(--surface2)] px-4 py-2 font-bold border border-[var(--border)]">
                        با این مقدار حساب کن
                      </button>
                    </div>
                  )}
                  {sel && (
                    <p className="mt-2 font-bold text-[var(--accent)]">
                      {food.customKey && food.amountPerRef
                        ? `انتخاب شده: ${faNum(food.amountPerRef * sel.factor, 2)} ${food.amountUnitFa} = ${faNum(effectiveFoodUnits(food, sel.factor), 2)} واحد غذا`
                        : `انتخاب شد: ${amountPerRef ? `${faNum(amountPerRef * sel.factor, 1)} ${amountUnitFa}` : `${faNum(sel.factor, 2)} برابر`} = ${faNum(effectiveFoodUnits(food, sel.factor), 2)} واحد غذا`}
                    </p>
                  )}
                  {sel && (
                    <details className="mt-2">
                      <summary className="text-sm font-bold text-[var(--dim)]">پیشرفته</summary>
                      <p className="text-sm text-[var(--dim)]">
                        {food.reference.grams ? `وزن انتخاب‌شده: حدود ${faNum(food.reference.grams * sel.factor)} گرم. ` : ""}
                        {food.carbs_g ? `کربوهیدرات: حدود ${faNum(food.carbs_g.typical * sel.factor, 1)} گرم. ` : ""}
                        {food.fat_protein ? `چربی حدود ${faNum(food.fat_protein.fat_g.typical * sel.factor, 1)} گرم، پروتئین حدود ${faNum(food.fat_protein.protein_g.typical * sel.factor, 1)} گرم.` : ""}
                      </p>
                    </details>
                  )}
                  {sel && food.fat_protein?.tip_fa && (
                    <div className="mt-3 rounded-[var(--radius)] bg-[var(--surface2)] p-3">
                      <p className="font-bold">پیشنهاد ساده: {food.fat_protein.tip_fa}</p>
                      <button type="button"
                        aria-label={sel.tipDone
                          ? `انجام‌نشدن پیشنهاد ${food.name_fa}`
                          : `انجام شد پیشنهاد ${food.name_fa}`}
                        aria-pressed={sel.tipDone === true}
                        onClick={() => toggleTipDone(food.id)}
                        className={`mt-2 rounded-full px-5 py-2 font-bold border ${sel.tipDone
                          ? "bg-[var(--accent)] text-[var(--on-accent)] border-[var(--accent)]"
                          : "bg-[var(--surface)] border-[var(--border)]"}`}>
                        {sel.tipDone ? "انجام شد ✓" : "انجام شد"}
                      </button>
                      <p className="mt-1 text-sm text-[var(--dim)]">
                        اگر انجام نشد اشکالی ندارد؛ فقط اندازه‌گیری دیررس می‌ماند.
                      </p>
                    </div>
                  )}
                  {food.customKey && (
                    confirmDeleteKey === food.customKey ? (
                      <div className="mt-3 flex flex-wrap items-center gap-2">
                        <span className="font-bold">از «خوراکی‌های من» حذف شود؟</span>
                        <button type="button" aria-label={`حذف قطعی ${food.name_fa}`}
                          onClick={() => void removeCustomFood(food)}
                          className="rounded-full bg-[var(--danger)] px-4 py-2 font-bold text-[var(--on-danger)]">
                          بله، حذف کن
                        </button>
                        <button type="button" aria-label="حذف نکن"
                          onClick={() => setConfirmDeleteKey("")}
                          className="rounded-full bg-[var(--surface2)] px-4 py-2 font-bold border border-[var(--border)]">
                          نه
                        </button>
                      </div>
                    ) : (
                      <button type="button" aria-label={`حذف ${food.name_fa} از خوراکی‌های من`}
                        onClick={() => setConfirmDeleteKey(food.customKey ?? "")}
                        className="mt-3 rounded-full px-3 py-2 text-sm font-bold text-[var(--dim)]">
                        حذف از خوراکی‌های من
                      </button>
                    )
                  )}
                </Card>
              );
            })}
            {visibleFoods.length === 0 && (
              <div className="py-6 text-center">
                <p className="mb-3 font-bold">
                  {search.trim()
                    ? `«${search.trim()}» در بانک غذا نیست. اسم کوتاه‌تر را امتحان کن، یا از روی برچسب بسته اضافه‌اش کن.`
                    : onlyFavorites ? "هنوز علاقه‌مندی نداری؛ روی ستاره کنار هر غذا بزن تا اینجا بیاید." : "در این دسته غذایی نیست."}
                </p>
                {search.trim() && (
                  <button type="button" aria-label="پاک کردن جستجو و دیدن همه غذاها"
                    onClick={() => { setSearch(""); setShowCount(FOOD_PAGE_SIZE); }}
                    className="mb-3 block w-full rounded-[var(--radius)] bg-[var(--surface2)] px-5 py-3 font-bold border border-[var(--border)]">
                    پاک کردن جستجو و دیدن همه غذاها
                  </button>
                )}
                <button type="button" aria-label="این خوراکی را از روی برچسب اضافه کن"
                  onClick={() => {
                    if (search.trim()) setLabelName(search.trim());
                    setShowLabelForm(true);
                    window.scrollTo({ top: 0, behavior: "smooth" });
                  }}
                  className="rounded-[var(--radius)] bg-[var(--accent)] px-5 py-3 font-bold text-[var(--on-accent)]">
                  از روی برچسب بسته اضافه‌اش کن
                </button>
              </div>
            )}
            {visibleFoods.length > showCount && (
              <>
              <button type="button" aria-label="نمایش همه غذاها"
                onClick={() => setShowCount(visibleFoods.length)}
                className="min-h-14 w-full rounded-[var(--radius)] bg-[var(--surface)] px-5 py-3 text-lg font-bold border border-[var(--border)]">
                نمایش همه ({faNum(visibleFoods.length)} غذا)
              </button>
              <button type="button" aria-label="نمایش بیشتر غذاها"
                onClick={() => setShowCount(nextShowCount(showCount, visibleFoods.length))}
                className="min-h-14 w-full rounded-[var(--radius)] bg-[var(--surface2)] px-5 py-3 text-lg font-bold border border-[var(--border)]">
                نمایش بیشتر ({faNum(Math.min(FOOD_PAGE_SIZE, visibleFoods.length - showCount))} تای بعدی از {faNum(visibleFoods.length - showCount)} تای مانده)
              </button>
              </>
            )}
          </div>

          {showLabelForm ? null : selected.length === 0 ? (
            <BigButton variant="soft" onClick={() => setStep(meal === "snack" ? 1 : 1)}>برگرد</BigButton>
          ) : (
          <div className="sticky bottom-[4.75rem] z-20 rounded-[var(--radius)] border border-[var(--accent)] bg-[var(--surface)] shadow-lg">
            <div className="flex h-[72px] items-center gap-2 overflow-hidden px-3" aria-live="polite">
              <button type="button" aria-label={basketOpen ? "بستن سبد انتخاب" : "دیدن سبد انتخاب"}
                aria-expanded={basketOpen}
                onClick={() => setBasketOpen(!basketOpen)}
                className="flex-1 text-right">
                <span className="block truncate text-base font-bold">
                  {faNum(selected.length)} خوراکی • جمع {faNum(foodUnits, 2)} واحد غذا
                </span>
                <span className="block truncate text-sm text-[var(--dim)]">
                  {selected.map((x) => x.unknownName ?? allFoodById.get(x.foodId)?.name_fa ?? "").filter(Boolean).join("، ")} — برای دیدن و کم‌وزیاد کردن بزن
                </span>
              </button>
              <button type="button"
                aria-label={snackFlow && snackFlow.kind !== "carb_fresh" ? "ادامه" : "حساب کن"}
                onClick={() => {
                  setAckWarnings(false); setSaveError(""); setError("");
                  if (snackFlow?.kind === "zero_carb") {
                    // No fresh test, no glucose field: the previous
                    // reading is recorded for information only.
                    if (snackFlow.lastGlucose) {
                      const ageMin = (Date.now()
                        - new Date(snackFlow.lastGlucose.measuredAtIso).getTime()) / 60000;
                      if (snackFlow.lastGlucose.value < s.hypoThreshold && ageMin <= 30) {
                        props.openHypo(snackFlow.lastGlucose.value);
                        return;
                      }
                      if (snackFlow.lastGlucose.value < s.hypoThreshold) {
                        setError("آخرین قند پایین بوده ولی مال الان نیست؛ اول قند تازه بگیر.");
                        setGlucoseText(""); setGlucoseMeasuredAt(null);
                        setStep(1);
                        return;
                      }
                      if (snackFlow.lastGlucose.value >= 180 && ageMin > 30) {
                        /* Zero-carb food, but the old reading was high:
                           correction can only be decided on a fresh
                           reading (audit B6). */
                        setGlucoseText(""); setGlucoseMeasuredAt(null);
                        setError("قند قبلی بالا و قدیمی است؛ برای حساب اصلاحی قند تازه بگیر.");
                        setStep(1);
                        return;
                      }
                      setGlucoseText(String(snackFlow.lastGlucose.value));
                      setGlucoseMeasuredAt(snackFlow.lastGlucose.measuredAtIso);
                      setStep(3);
                    } else {
                      // No previous reading in the log at all: the
                      // glucose step asks for one, for the record only.
                      setGlucoseText(""); setGlucoseMeasuredAt(null);
                      setStep(1);
                    }
                    return;
                  }
                  if (snackFlow?.kind === "carb_fresh") {
                    if (snackFlow.lastGlucose.value < s.hypoThreshold) {
                      props.openHypo(snackFlow.lastGlucose.value);
                      return;
                    }
                    setGlucoseText(String(snackFlow.lastGlucose.value));
                    setGlucoseMeasuredAt(snackFlow.lastGlucose.measuredAtIso);
                    setStep(3);
                    return;
                  }
                  if (snackFlow?.kind === "carb_needs_fresh") {
                    /* EMPTY field, always: never prefill the stale
                       reading, and a number typed earlier in this
                       session has no trustworthy measured-at time. */
                    setGlucoseText(""); setGlucoseMeasuredAt(null);
                    setStep(1);
                    return;
                  }
                  setStep(3);
                }}
                className="h-14 shrink-0 rounded-full bg-[var(--accent)] px-6 text-lg font-bold text-[var(--on-accent)]">
                {snackFlow && snackFlow.kind !== "carb_fresh" ? "ادامه" : "حساب کن"}
              </button>
            </div>
            {basketOpen && (
              <div className="max-h-[55dvh] overflow-y-auto border-t border-[var(--border)] p-3">
                <ul className="space-y-1">
                  {selected.map((sel) => (
                    <li key={sel.foodId}
                      className="flex min-h-14 items-center gap-2 border-b border-[var(--border)] py-1">
                      <span className="flex-1 font-bold">{describeSelected(sel, allFoodById)}</span>
                      {!sel.unknownName && allFoodById.get(sel.foodId) && (() => {
                        const bf = allFoodById.get(sel.foodId)!;
                        const bi = foodAmountInfo(bf);
                        return (<>
                          <button type="button" aria-label={`${bi.stepLabelFa} کم کن ${bf.name_fa}`}
                            onClick={() => changeFactor(bf.id, -bi.stepFactor)}
                            className="h-12 shrink-0 rounded-full bg-[var(--surface2)] px-3 font-bold border border-[var(--border)]">− {bi.stepLabelFa}</button>
                          <button type="button" aria-label={`${bi.stepLabelFa} اضافه کن ${bf.name_fa}`}
                            onClick={() => changeFactor(bf.id, bi.stepFactor)}
                            className="h-12 shrink-0 rounded-full bg-[var(--surface2)] px-3 font-bold border border-[var(--border)]">+ {bi.stepLabelFa}</button>
                        </>);
                      })()}
                      <button type="button"
                        aria-label={`حذف ${sel.unknownName ?? allFoodById.get(sel.foodId)?.name_fa ?? sel.foodId} از این وعده`}
                        onClick={() => setSelected((prev) => prev.filter((x) => x.foodId !== sel.foodId))}
                        className="h-12 shrink-0 rounded-full bg-[var(--danger-soft)] px-4 font-bold text-[var(--danger)]">
                        حذف
                      </button>
                    </li>
                  ))}
                </ul>
                {fpSummary.messageFa && (
                  <p className="mt-2 font-bold">{fpSummary.messageFa}</p>
                )}
                {bedtimeAdvice && (
                  <div className="mt-2 rounded-[var(--radius)] bg-[var(--warn-soft)] p-3">
                    <p className="font-bold">{bedtimeAdvice.messageFa}</p>
                    <ul className="mt-1 list-inside list-disc">
                      {bedtimeAdvice.suggestionsFa.map((x) => <li key={x}>{x}</li>)}
                    </ul>
                  </div>
                )}
                {unknownSelected.length > 0 && (
                  <p className="mt-2 text-sm font-bold text-[var(--warn)]">
                    خوراکی نامشخص در این جمع نیامده و صفر حساب نشده است؛ حساب قطعی نیست.
                  </p>
                )}
                {foodUnits === 0 && unknownSelected.length === 0 && (
                  <p className="mt-2 text-sm font-bold text-[var(--accent)]">
                    {meal === "snack"
                      ? "این خوراکی انسولین نمی‌خواهد."
                      : "جمع غذا صفر است و همین در دفتر ثبت می‌شود."}
                  </p>
                )}
                <div className="mt-3 flex gap-2">
                  <button type="button" aria-label="برگرد به قدم قبل"
                    onClick={() => setStep(1)}
                    className="h-12 flex-1 rounded-full bg-[var(--surface2)] font-bold border border-[var(--border)]">
                    برگرد
                  </button>
                  <button type="button" aria-label="بستن سبد و ادامه انتخاب غذا"
                    onClick={() => setBasketOpen(false)}
                    className="h-12 flex-1 rounded-full bg-[var(--surface2)] font-bold border border-[var(--border)]">
                    ادامه انتخاب غذا
                  </button>
                </div>
                <details className="mt-3">
                  <summary className="font-bold text-[var(--dim)]">ذخیره به‌عنوان وعده همیشگی</summary>
                  <div className="mt-2 flex gap-2">
                    <input {...FIELDS.saveUsualMeal.name} aria-label="نام وعده همیشگی" placeholder={`نام وعده همیشگی، مثلاً صبحانه ${child}`}
                      value={usualName} onChange={(e) => setUsualName(e.target.value)}
                      className="flex-1 rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-3 py-2" />
                    <button type="button" aria-label="ذخیره وعده همیشگی"
                      onClick={async () => {
                        if (!usualName.trim()) { setUsualWarning("اول نام وعده همیشگی را بنویس."); return; }
                        const ok = await props.write("saveUsualMeal", {
                          name: usualName.trim(),
                          items: selected.map((sel) => ({
                            foodId: sel.foodId, factor: sel.factor,
                            name: sel.unknownName ?? allFoodById.get(sel.foodId)?.name_fa ?? sel.foodId,
                            unknownName: sel.unknownName ?? null,
                            unknownEaten: sel.unknownEaten ?? null,
                            unknownUnitFa: sel.unknownUnitFa ?? null,
                            fatG: sel.fatG ?? null, proteinG: sel.proteinG ?? null,
                          })),
                        }, undefined, (msg) => setUsualWarning(`وعده همیشگی ذخیره نشد: ${msg}`));
                        if (ok !== "failed") { setUsualName(""); setUsualWarning(""); }
                      }}
                      className="rounded-[var(--radius)] bg-[var(--surface2)] px-4 py-2 font-bold border border-[var(--border)]">
                      ذخیره همیشگی
                    </button>
                  </div>
                </details>
              </div>
            )}
          </div>
          )}
        </>
      )}

      {step === 3 && glucose !== null && calc && (
        <>
          <h2 className="text-2xl font-bold">حساب {MEAL_LABELS[meal]}</h2>
          <div style={fontScaleStyle(
            props.fontScales.overall * props.fontScales.main * props.fontScales.dose)}>
          <Card tone="accent">
            {zeroCarbSnack && snackFlow && suggestedUnits === 0 ? (
              <>
                <p className="py-2 text-center text-4xl font-bold">نزن، لازم نیست</p>
                {contextOnlyGlucose ? (
                  <>
                    <p className="text-center text-lg leading-relaxed">
                      {snackFlowMessageFa(snackFlow)}
                    </p>
                    {glucoseMeasuredAt && (
                      <p className="mt-2 text-center text-lg font-bold">
                        قند قبلی: {faNum(glucose)} ساعت {fmtTime(glucoseMeasuredAt)}
                        {" "}({faNum(assessGlucoseAge({
                          measuredAtIso: glucoseMeasuredAt,
                          nowIso: new Date().toISOString(), foodUnits,
                        }).ageMinutes)} دقیقه پیش) — فقط برای اطلاع
                      </p>
                    )}
                  </>
                ) : (
                  <p className="text-center text-lg leading-relaxed">
                    {advice?.reasonFa
                      ?? "این خوراکی واحد غذا ندارد و قند تازه اصلاحی نمی‌خواهد."}
                    {" "}قند تازه {faNum(glucose)} برای حساب استفاده شد.
                  </p>
                )}
              </>
            ) : advice?.outcome === "no_separate" ? (
              <>
                <p className="py-2 text-center text-4xl font-bold">نزن، لازم نیست</p>
                <p className="text-center text-lg">{advice.reasonFa}</p>
              </>
            ) : advice?.outcome === "recheck" ? (
              <>
                <p className="py-2 text-center text-4xl font-bold">اول قند را دوباره بگیر</p>
                <p className="text-center text-lg">{advice.reasonFa}</p>
              </>
            ) : advice?.outcome === "ask" ? (
              <>
                <p className="py-2 text-center text-4xl font-bold">از {s.askContactName || "والد دیگر"} بپرس</p>
                <p className="text-center text-lg">{advice.reasonFa}</p>
              </>
            ) : (
              <>
                <p className="text-center text-xl font-bold">
                  {suggestedUnits === 0
                    ? unknownSelected.length > 0
                      ? "حساب غذاهای مشخص صفر شد؛ خوراکی نامشخص حساب نشده است:"
                      : "نزن، لازم نیست:"
                    : unknownSelected.length > 0
                      ? "این‌قدر بزن (فقط برای غذاهای مشخص):"
                      : "این‌قدر بزن:"}
                </p>
                <p className="py-2 text-center text-5xl font-bold">
                  {faNum(suggestedUnits, 1)} <span className="text-2xl">واحد انسولین</span>
                </p>
                {advice && meal === "snack" && (
                  <p className="text-center text-lg">{advice.reasonFa}</p>
                )}
              </>
            )}
            {(!zeroCarbSnack || suggestedUnits > 0) && glucoseMeasuredAt && (() => {
              const age = assessGlucoseAge({
                measuredAtIso: glucoseMeasuredAt,
                nowIso: new Date().toISOString(),
                foodUnits: unknownSelected.length > 0
                  ? Math.max(foodUnits, 1) : foodUnits,
              });
              if (!age.needsFresh) {
                return (
                  <p className="mt-2 text-center text-lg font-bold">
                    قند {faNum(glucose)} ساعت {fmtTime(glucoseMeasuredAt)}
                    {" "}({faNum(age.ageMinutes)} دقیقه پیش) برای حساب استفاده شد.
                  </p>
                );
              }
              return staleOverrideOk ? (
                <p className="mt-2 text-center font-bold">
                  با تأیید مدیر، قند ساعت {fmtTime(glucoseMeasuredAt)}
                  {" "}({faNum(age.ageMinutes)} دقیقه پیش) استفاده شد.
                </p>
              ) : (
                <details className="mt-3 rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] p-3">
                  <summary className="text-sm font-bold text-[var(--dim)]">
                    مدیر: استفاده از همان قند قبلی
                  </summary>
                  <p className="mt-2 text-sm text-[var(--dim)]">
                    این قند مال {faNum(age.ageMinutes)} دقیقه پیش است.
                    استفاده از آن فقط با رمز مدیر و دلیل نوشته‌شده ممکن است.
                  </p>
                  <NumericInput aria-label="رمز مدیر برای استفاده از قند قبلی"
                    type="password" integer autoComplete="off"
                    value={staleOverridePin} onChange={setStaleOverridePin}
                    placeholder="رمز مدیر"
                    className="mt-2 min-h-12 w-full rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3 text-center text-xl font-bold" />
                  <input type="text" value={staleOverrideReason}
                    aria-label="دلیل استفاده از قند قبلی"
                    placeholder="دلیل استفاده از همین قند"
                    onChange={(e) => setStaleOverrideReason(e.target.value)}
                    className="mt-2 min-h-12 w-full rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3" />
                </details>
              );
            })()}
            {(!zeroCarbSnack || suggestedUnits > 0) && meal === "snack" && !glucoseMeasuredAt && (
              <p className="mt-2 text-center text-lg font-bold">
                قند تازه {faNum(glucose)} برای حساب استفاده شد.
              </p>
            )}
            {meal !== "snack" && (
              <p className="text-center text-sm text-[var(--dim)]">
                قند قبل غذا {faNum(glucose)} —
                بر اساس دستور پزشک شما حساب شد
                {s.settingsUpdatedAt ? ` — آخرین تغییر تنظیمات: ${fmtDay(s.settingsUpdatedAt)}` : ""}
              </p>
            )}
            {(!zeroCarbSnack || suggestedUnits > 0) && (
            <details className="mt-3">
              <summary className="text-center font-bold text-[var(--dim)]">حساب چطور شد؟</summary>
              <dl className="mt-2 space-y-2 text-lg">
                <div className="flex justify-between gap-3">
                  <dt>بخش غذا: {faNum(foodUnits, 2)} واحد غذا × ضریب {faNum(coefficient, 2)}</dt>
                  <dd className="font-bold">{faNum(calc.foodInsulin, 2)} واحد انسولین</dd>
                </div>
                <div className="flex justify-between gap-3">
                  <dt>
                    {calc.correction > 0
                      ? `بخش اصلاحی: (قند ${faNum(glucose)} − ${faNum(s.threshold)}) ÷ ${faNum(s.correctionDivisor)} × ${faNum(s.correctionCoefficient ?? coefficient, 2)}`
                      : `اصلاحی ندارد، چون قند ${glucose === s.threshold ? "دقیقاً مرز" : "زیر"} ${faNum(s.threshold)} است`}
                  </dt>
                  <dd className="font-bold">{faNum(calc.correction, 2)} واحد انسولین</dd>
                </div>
                {calc.fatProteinExtraUnits > 0 && (
                  <div className="flex justify-between gap-3">
                    <dt>اضافه اثر دیررس چربی/پروتئین (تنظیم صریح مدیر/دکتر)</dt>
                    <dd className="font-bold">{faNum(calc.fatProteinExtraUnits, 2)} واحد انسولین</dd>
                  </div>
                )}
                <div className="flex justify-between gap-3 border-t border-[var(--border)] pt-2">
                  <dt>جمع قبل از گرد کردن</dt>
                  <dd className="font-bold">{faNum(calc.raw, 2)} واحد انسولین</dd>
                </div>
                <p className="text-base text-[var(--dim)]">
                  چون قند {glucose > s.threshold ? `بالای ${faNum(s.threshold)}` : glucose < s.threshold ? `زیر ${faNum(s.threshold)}` : `دقیقاً ${faNum(s.threshold)}`} است،
                  جمع رو به {calc.direction === "up" ? "بالا" : "پایین"} گرد شد.
                </p>
                {advice && (
                  <>
                    <div className="flex justify-between gap-3 border-t border-[var(--border)] pt-2">
                      <dt>حساب خام میان‌وعده (بدون قاعده)</dt>
                      <dd className="font-bold">{faNum(calc.raw, 2)} واحد انسولین</dd>
                    </div>
                    <div className="flex justify-between gap-3">
                      <dt>
                        {lastRapidInput
                          ? `انسولین قبلی: ${faNum(lastRapidInput.units, 1)} واحد، ساعت ${fmtTime(lastRapidInput.atIso)} (${faNum(Math.round(advice.minutesSinceRapid ?? 0))} دقیقه پیش)`
                          : "انسولین قبلی در دفتر نیست"}
                      </dt>
                      <dd className="font-bold">
                        {advice.activeInsulin !== null
                          ? `فعال تقریبی: ${faNum(advice.activeInsulin, 1)} واحد`
                          : "نامشخص"}
                      </dd>
                    </div>
                    <p className="text-base text-[var(--dim)]">
                      انسولین فعال با مدل درجه‌دو (اثرش هرچه می‌گذرد سریع‌تر کم می‌شود) {faNum(snackRule.insulinDurationHours, 1)} ساعته
                      تخمین زده می‌شود و عدد قطعی بدن نیست.
                      {!snackRule.doctorConfirmed
                        && " این قاعده میان‌وعده هنوز تأیید دکتر نشده؛ در ویزیت بعدی از دکتر بپرسید."}
                    </p>
                    {learningSettings.enabled && (
                      <p className="text-base text-[var(--dim)]">
                        یادگیری از دفتر: اعتماد به اثر باقی‌مانده انسولین قبلی
                        {" "}{faNum(Math.round(learned.iobTrust * 100))}٪ است
                        (بر اساس {faNum(learned.certainSnackEpisodes)} میان‌وعده کامل؛
                        اعتماد مدل {learned.confidence === "high" ? "بالا" : learned.confidence === "medium" ? "متوسط" : "هنوز کم"}).
                        ضریب و دستور پزشک با یادگیری عوض نمی‌شود.
                      </p>
                    )}
                  </>
                )}
              </dl>
            </details>
            )}
          </Card>
          </div>

          {glucose <= 800 && (
            <KetoneGuidanceCard decision={ketoneDecisionFor(s, entries, glucose, {
              sick: snackIllness || fever,
              symptoms: fever ? ["fever"] : [],
              correctionGiven: suggestedUnits > 0,
            })} />
          )}

          {(fpSummary.high || fpSummary.unknownCount > 0) && (
            <Card tone={fpSummary.high ? "warn" : "plain"}>
              {fpSummary.messageFa && (
                <p className="text-lg font-bold">{fpSummary.messageFa}</p>
              )}
              {fpSummary.unknownMessageFa && (
                <p className="mt-1 font-bold">{fpSummary.unknownMessageFa}</p>
              )}
              {fpSummary.high && fatProteinSettings.lateCheckEnabled && (
                <p className="mt-1 text-sm text-[var(--dim)]">
                  برای آن تست، یادآوری گذاشته می‌شود.
                </p>
              )}
              {bedtimeAdvice && (
                <div className="mt-2">
                  <p className="font-bold">{bedtimeAdvice.messageFa}</p>
                  <ul className="mt-1 list-inside list-disc">
                    {bedtimeAdvice.suggestionsFa.map((x) => <li key={x}>{x}</li>)}
                  </ul>
                </div>
              )}
            </Card>
          )}

          {calc.learningSuggestion && !blockedOutcome && (
            <details className="rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] p-3">
              <summary className="font-bold">پیشنهاد یادگیری (خودکار اعمال نشده)</summary>
              <p className="mt-1 text-lg">
                {calc.learningSuggestion.units > 0
                  ? `از تجربه دفتر، حدود ${faNum(calc.learningSuggestion.units, 1)} واحد انسولین پیشنهاد می‌شود.`
                  : "از تجربه دفتر، انسولین جدا لازم نیست."}
                {" "}{calc.learningSuggestion.reasonFa}
              </p>
              <p className="mt-1 text-sm text-[var(--dim)]">
                عدد اصلی بالا عوض نشده است. اعمال خودکار یادگیری فقط با تأیید
                پزشک و فعال‌کردن مدیر در تنظیمات روشن می‌شود؛ اگر با این پیشنهاد
                موافقی، عدد واقعی را پایین با دلیلش ثبت کن.
              </p>
            </details>
          )}

          {meal === "snack" && !zeroCarbSnack && !lastRapid && (
            <Card tone="warn">
              <p className="mb-3 text-lg font-bold">آخرین انسولین کی بود؟</p>
              <div className="flex flex-wrap gap-2">
                <Chip label="حدود ۱ ساعت پیش" active={manualChoice === "1"}
                  onClick={() => setManualChoice("1")} />
                <Chip label="حدود ۲ ساعت پیش" active={manualChoice === "2"}
                  onClick={() => setManualChoice("2")} />
                <Chip label="۳ ساعت یا بیشتر" active={manualChoice === "3.5"}
                  onClick={() => setManualChoice("3.5")} />
                <Chip label="زده نشده / نمی‌دانم" active={manualChoice === "none"}
                  onClick={() => setManualChoice("none")} />
              </div>
              {manualChoice !== "" && manualChoice !== "none" && (
                <label className="mt-3 block">
                  <span className="mb-2 block font-bold">چند واحد انسولین بود؟</span>
                  <NumericInput aria-label="مقدار آخرین انسولین"
                    value={manualUnitsText}
                    onChange={setManualUnitsText}
                    placeholder="واحد انسولین"
                    className="w-36 min-w-0 rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 text-center text-xl font-bold" />
                </label>
              )}
              {manualChoice === "none" && (
                <p className="mt-3 font-bold">
                  {suggestedUnits > 0
                    ? `سابقه انسولین معلوم نیست؛ این عدد فقط حساب معمولی غذا و قند است. اگر ممکن است انسولین زده شده باشد، اول از ${s.askContactName || "والد دیگر"} بپرس.`
                    : `سابقه انسولین معلوم نیست؛ دکمه تزریق فعال نیست. از ${s.askContactName || "والد دیگر"} بپرس.`}
                </p>
              )}
            </Card>
          )}

          {suggestedUnits > 0 && (
            <Card>
              <p className="mb-2 font-bold">محل تزریق (برای چرخش، اختیاری)</p>
              <div className="flex flex-wrap gap-2">
                {["شکم راست", "شکم چپ", "ران راست", "ران چپ", "بازوی راست", "بازوی چپ"].map((site) => (
                  <Chip key={site} label={site} active={injectionSite === site}
                    onClick={() => setInjectionSite(injectionSite === site ? "" : site)} />
                ))}
              </div>
              {(() => {
                const lastSite = entries.find((e) => e.kind === "meal"
                  && typeof e.payload.injectionSite === "string" && e.payload.injectionSite);
                return lastSite ? (
                  <p className="mt-2 text-sm text-[var(--dim)]">
                    آخرین محل ثبت‌شده: {String(lastSite.payload.injectionSite)} — این بار جای دیگری بزن.
                  </p>
                ) : null;
              })()}
            </Card>
          )}

          {warnings.length > 0 && (
            <Card tone="warn">
              <ul className="list-inside list-disc space-y-2 font-bold">
                {warnings.map((w) => <li key={w}>{w}</li>)}
              </ul>
              {duplicateWarning && (
                <>
                  <p className="mt-3 font-bold">
                    برای ادامه، دلیل تزریق دوباره را بنویس؛ بدون دلیل ذخیره نمی‌شود.
                  </p>
                  <input aria-label="دلیل ادامه با وجود هشدار دوز تکراری" value={duplicateReason}
                    onChange={(e) => setDuplicateReason(e.target.value)}
                    placeholder="چرا دوباره لازم است؟ مثلاً وعده دوم / دستور پزشک"
                    className="mt-2 w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
                </>
              )}
              <label className="mt-3 flex items-center gap-3 text-lg font-bold">
                <input type="checkbox" aria-label="هشدارها را خواندم و مطمئنم" checked={ackWarnings}
                  onChange={(e) => setAckWarnings(e.target.checked)} className="h-7 w-7" />
                خواندم و مطمئنم
              </label>
            </Card>
          )}

          {serverDuplicate && !duplicateWarning && (
            <Card tone="warn">
              <p className="font-bold">
                روی گوشی دیگر در بازه هشدار انسولین سریع ثبت شده است. برای
                ادامه، دلیل تزریق دوباره را بنویس؛ بدون دلیل ذخیره نمی‌شود.
              </p>
              <input aria-label="دلیل ادامه با وجود هشدار دوز تکراری سرور"
                value={duplicateReason}
                onChange={(e) => setDuplicateReason(e.target.value)}
                placeholder="چرا دوباره لازم است؟ مثلاً وعده دوم / دستور پزشک"
                className="mt-2 w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
            </Card>
          )}
          {saveError && (
            <Card tone="danger">
              <p role="alert" className="font-bold">{saveError}</p>
              <p className="text-sm">این وعده هنوز ذخیره نشده است؛ دلیل را برطرف کن و دوباره دکمه ثبت را بزن.</p>
            </Card>
          )}
          {blockedOutcome ? (
            <Card tone="warn">
              <p className="text-lg font-bold">
                {calc.outcome === "recheck"
                  ? "اول قند را دوباره بگیر؛ تا آن وقت دکمه تزریق فعال نیست."
                  : `اول از ${s.askContactName || "والد دیگر"} بپرس؛ تا آن وقت دکمه تزریق فعال نیست.`}
              </p>
              <p className="mt-1">
                عدد حساب معمولی فقط در «حساب چطور شد؟» بالاست و با یک لمس
                ثبت نمی‌شود.
              </p>
              <div className="mt-3">
                <BigButton variant="soft" disabled={warnings.length > 0 && !ackWarnings}
                  onClick={() => void confirmInjection("pending", null)}>
                  هنوز نزدم؛ در دفتر نگه دار
                </BigButton>
              </div>
              <label className="mt-4 flex items-center gap-3 text-lg font-bold">
                <input type="checkbox" aria-label="مدیر تأیید کرده است"
                  checked={overrideConfirmed}
                  onChange={(e) => setOverrideConfirmed(e.target.checked)}
                  className="h-7 w-7" />
                مدیر تأیید کرده و تصمیم گرفته شده است
              </label>
              <NumericInput aria-label="رمز مدیر برای تأیید تزریق" type="password"
                integer autoComplete="off" value={overridePin}
                onChange={setOverridePin}
                placeholder="رمز مدیر (برای تأیید واقعی لازم است)"
                className="mt-2 w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3 text-center text-xl font-bold" />
              <input aria-label="دلیل تصمیم مدیر" value={overrideReason}
                onChange={(e) => setOverrideReason(e.target.value)}
                placeholder="دلیل تصمیم را بنویس؛ مثلاً با پدر صحبت شد"
                className="mt-2 w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
              {overrideOk && (
                <div className="mt-3 grid grid-cols-2 gap-3">
                  <BigButton disabled={warningsBlocked}
                    onClick={() => void confirmInjection("injected", formulaUnits)}>
                    زدم ({faNum(formulaUnits, 1)} واحد)
                  </BigButton>
                  <BigButton variant="soft" disabled={warnings.length > 0 && !ackWarnings}
                    onClick={() => void confirmInjection("no_insulin", null)}>
                    بدون انسولین ثبت کن
                  </BigButton>
                </div>
              )}
            </Card>
          ) : suggestedUnits === 0 ? (
            <BigButton disabled={warnings.length > 0 && !ackWarnings}
              onClick={() => void confirmInjection("no_insulin", null)}>
              {unknownSelected.length > 0
                ? "ثبت کن؛ خوراکی نامشخص حساب نشده"
                : zeroCarbSnack ? "ثبت کن" : "خورد؛ بدون انسولین ثبت کن"}
            </BigButton>
          ) : (
            <>
              <p className="text-center text-xl font-bold">زدی؟</p>
              <div className="grid grid-cols-2 gap-3">
                <BigButton disabled={warningsBlocked}
                  onClick={() => void confirmInjection("injected", suggestedUnits)}>
                  زدم
                </BigButton>
                <BigButton variant="soft" disabled={warnings.length > 0 && !ackWarnings}
                  onClick={() => void confirmInjection("pending", null)}>
                  هنوز نزدم
                </BigButton>
              </div>
            </>
          )}
          {calc.normalFinalUnits > 0 && (!blockedOutcome || overrideOk) && (
          <Card>
            <p className="mb-2 font-bold">
              {suggestedUnits === 0
                ? "اگر با این حال انسولین زدی، عدد واقعی را با دلیلش بنویس."
                : "عدد دیگری زدی؟ همان عدد واقعی را بنویس."}
            </p>
            <div className="flex gap-2">
              <NumericInput aria-label="عدد واقعی تزریق" value={actualText}
                onChange={setActualText} placeholder="واحد انسولین"
                className="w-28 rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-2 py-1 text-center font-bold" />
              <input aria-label="دلیل تفاوت دوز" value={actualReason}
                onChange={(e) => setActualReason(e.target.value)}
                placeholder="دلیل تفاوت با حساب (لازم است)"
                className="flex-1 rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-3 py-2" />
            </div>
            {actualText.trim() !== "" && actualErr && (
              <p role="alert" className="mt-2 font-bold text-[var(--danger)]">{actualErr}</p>
            )}
            <button type="button" aria-label="ثبت عدد واقعی تزریق"
              disabled={warningsBlocked || actualErr !== null}
              onClick={() => void confirmInjection("injected", actualValue)}
              className="mt-3 w-full rounded-[var(--radius)] bg-[var(--surface2)] px-4 py-3 font-bold border border-[var(--border)] disabled:opacity-40">
              عدد واقعی را ثبت کن
            </button>
            {(
              <button type="button" aria-label="تزریق نشد"
                disabled={warnings.length > 0 && !ackWarnings}
                onClick={() => void confirmInjection("not_injected", null)}
                className="mt-2 w-full rounded-[var(--radius)] px-4 py-3 font-bold text-[var(--dim)] disabled:opacity-40">
                تزریق نشد
              </button>
            )}
          </Card>
          )}
          <BigButton variant="soft" onClick={() => setStep(2)}>برگرد به غذا</BigButton>
        </>
      )}
    </div>
  );
}

/* ---------- hypo mode ---------- */
function HypoView(props: {
  s: Settings; initialGlucose: number | null; write: WriteFn; go: (v: View) => void;
}) {
  const { s } = props;
  // Restore an unfinished hypo event (readings + timer) after the app was
  // closed; a fresh low reading joins the same event instead of replacing it.
  const [restored] = useState<HypoSession>(() => {
    const session = loadHypoSession();
    const nowIso = new Date().toISOString();
    if (session) {
      const readings = [...session.readings];
      const lastReading = readings[readings.length - 1];
      if (props.initialGlucose !== null
        && (lastReading?.glucose !== props.initialGlucose
          || !lastReading
          || Date.now() - new Date(lastReading.at).getTime() > 5 * 60000)) {
        readings.push({ glucose: props.initialGlucose, at: nowIso });
      }
      const timerExpired = session.phase === "timer"
        && (session.timerEnd === null || session.timerEnd <= Date.now());
      return {
        startedAt: session.startedAt,
        readings,
        phase: timerExpired ? "recheck" : session.phase,
        timerEnd: timerExpired ? null : session.timerEnd,
      };
    }
    return {
      startedAt: nowIso,
      readings: props.initialGlucose !== null
        ? [{ glucose: props.initialGlucose, at: nowIso }] : [],
      phase: "treat",
      timerEnd: null,
    };
  });
  const [phase, setPhase] = useState<"treat" | "timer" | "recheck" | "done">(restored.phase);
  const [readings, setReadings] = useState(restored.readings);
  const [timerEnd, setTimerEnd] = useState<number | null>(restored.timerEnd);
  const [firstText, setFirstText] = useState("");
  const [recheckText, setRecheckText] = useState("");
  const [secondsLeft, setSecondsLeft] = useState(
    restored.timerEnd ? Math.max(0, Math.round((restored.timerEnd - Date.now()) / 1000)) : s.hypoMinutes * 60,
  );
  const [error, setError] = useState("");
  const [confirmDiscard, setConfirmDiscard] = useState(false);
  const [manualTime, setManualTime] = useState(false);
  const [wallTime, setWallTime] = useState("");
  const [recheckManual, setRecheckManual] = useState(false);
  const [recheckWall, setRecheckWall] = useState("");
  const startedAtRef = useRef(restored.startedAt);

  // Persist every step so closing the app loses nothing.
  useEffect(() => {
    if (phase === "done" || (phase === "treat" && readings.length === 0)) {
      saveHypoSession(null);
      return;
    }
    saveHypoSession({
      startedAt: startedAtRef.current, readings, phase, timerEnd,
    });
  }, [phase, readings, timerEnd]);

  useEffect(() => {
    if (phase !== "timer" || timerEnd === null) return;
    const tick = () => {
      const left = Math.max(0, Math.round((timerEnd - Date.now()) / 1000));
      setSecondsLeft(left);
      if (left <= 0) {
        if (navigator.vibrate) navigator.vibrate([300, 150, 300]);
        try {
          const ctx = new AudioContext();
          const osc = ctx.createOscillator();
          osc.frequency.value = 880; osc.connect(ctx.destination);
          osc.start(); osc.stop(ctx.currentTime + 0.6);
        } catch { /* sound optional */ }
        setTimerEnd(null);
        setPhase("recheck");
      }
    };
    tick();
    const id = window.setInterval(tick, 500);
    return () => window.clearInterval(id);
  }, [phase, timerEnd]);

  function startTimer() {
    setTimerEnd(Date.now() + s.hypoMinutes * 60000);
    setSecondsLeft(s.hypoMinutes * 60);
    setPhase("timer");
  }

  async function finish(finalGlucose: number, all: { glucose: number; at: string }[]) {
    const payload = {
      readings: all, treatment: s.hypoTreatment, finalGlucose,
      hypoThreshold: s.hypoThreshold,
    };
    const ok = await props.write("addEntry", {
      kind: "hypo", status: "done", occurredAt: all[0]?.at ?? new Date().toISOString(), payload,
    }, tempEntry("hypo", "done", payload, all[0]?.at),
    (msg) => setError(`ذخیره نشد: ${msg}`));
    if (ok === "failed") {
      setError("ثبت افت انجام نشد و ذخیره نشده است؛ تست‌ها حفظ شده‌اند. عدد قند دوباره همان‌جا برگشته؛ دوباره «ثبت کن» را بزن.");
      setRecheckText(String(finalGlucose));
      setPhase("recheck");
      return;
    }
    setPhase("done");
  }

  const first = readings[readings.length - 1]?.glucose ?? parseNumInput(firstText);

  return (
    <div className="space-y-4">
      <Card tone="danger">
        <h2 className="text-3xl font-bold">افت قند</h2>
        <p className="mt-2 text-lg font-bold">
          اگر بیهوش است، تشنج دارد یا نمی‌تواند ببلعد: هیچ چیز از دهان نده. همین حالا اورژانس بگیر.
        </p>
      </Card>

      {phase === "treat" && (
        <>
          {readings.length === 0 && (
            <>
              <NumberField label="قند الان چنده؟" value={firstText} onChange={setFirstText} autoFocus />
              <details>
                <summary className="font-bold text-[var(--dim)]">ساعت دستی (اگر افت زودتر بوده)</summary>
                <div className="mt-2">
                  <EntryTimeField manual={manualTime} setManual={setManualTime}
                    wall={wallTime} setWall={setWallTime} />
                </div>
              </details>
            </>
          )}
          {first !== null && first !== undefined && (
            <p className="text-2xl font-bold">
              {first < s.hypoThreshold
                ? `قند پایینه: ${faNum(first)}`
                : `قند ${faNum(first)} زیر حد افت (${faNum(s.hypoThreshold)}) نیست؛ اگر نشانه افت دارد، قدم‌ها را انجام بده.`}
            </p>
          )}
          {readings.length > 1 && (
            <p className="text-[var(--dim)]">
              تست‌های این افت: {readings.map((r) => `${faNum(r.glucose)} ساعت ${fmtTime(r.at)}`).join("، ")}
            </p>
          )}
          <Card>
            <p className="text-xl font-bold">قدم اول: {hypoPlanFa(s, s.hypoTreatment)}</p>
            <p className="mt-2 text-[var(--dim)]">{s.hypoTreatment ? "این مقدار از برنامه پزشک در تنظیمات آمده است." : "مقدار استاندارد ISPAD بر اساس وزن ثبت‌شده؛ برنامه پزشک در تنظیمات بر آن مقدم است."}</p>
            {glucagonWarningFa(s, new Date().toISOString()) && <p className="mt-2 font-bold text-[var(--warn)]">{glucagonWarningFa(s, new Date().toISOString())}</p>}
            {s.glucagonDoseFa && <p className="mt-2 font-bold">گلوکاگون طبق تنظیمات: {s.glucagonDoseFa} — فقط اگر نمی‌تواند ببلعد، بیهوش است یا تشنج دارد؛ بعدش اورژانس.</p>}
          </Card>
          {error && <p role="alert" className="font-bold text-[var(--danger)]">{error}</p>}
          <BigButton onClick={() => {
            const g = readings[readings.length - 1]?.glucose ?? parseNumInput(firstText);
            const err = glucoseError(g ?? null);
            if (err || g === null || g === undefined) { setError(err ?? "اول عدد قند را بنویس."); return; }
            const timeErr = entryTimeError(manualTime, wallTime);
            if (timeErr) { setError(timeErr); return; }
            const hadLow = readings.some((r) => r.glucose < s.hypoThreshold);
            if (g >= s.hypoThreshold && !hadLow) {
              setError(`قند ${faNum(g)} زیر حد افت (${faNum(s.hypoThreshold)}) نیست؛ تایمر و ثبت افت شروع نمی‌شود. اگر نشانه افت دارد و مطمئن نیستی، با تیم درمان تماس بگیر.`);
              return;
            }
            setError("");
            if (readings.length === 0) {
              setReadings([{ glucose: g, at: resolveEntryIso(manualTime, wallTime) ?? new Date().toISOString() }]);
            }
            startTimer();
          }}>
            دادم — تایمر {faNum(s.hypoMinutes)} دقیقه‌ای را شروع کن
          </BigButton>
        </>
      )}

      {phase === "timer" && (
        <Card tone="warn">
          <p className="text-center text-2xl font-bold">{faNum(s.hypoMinutes)} دقیقه صبر کن. بعد دوباره تست بگیر.</p>
          <p className="py-4 text-center text-5xl font-bold" aria-live="polite">
            {faNum(Math.floor(secondsLeft / 60))}:{faText(String(secondsLeft % 60).padStart(2, "0"))}
          </p>
          <BigButton variant="soft" onClick={() => { setTimerEnd(null); setPhase("recheck"); }}>
            الان تست گرفتم
          </BigButton>
          <p className="mt-3 text-center text-sm text-[var(--dim)]">
            اگر اپ را ببندی، تایمر و تست‌ها حفظ می‌شود و با باز کردن اپ همین‌جا ادامه می‌دهی.
          </p>
        </Card>
      )}

      {phase === "recheck" && (
        <>
          <NumberField label="حالا دوباره تست بگیر. قند چنده؟" value={recheckText}
            onChange={setRecheckText} autoFocus />
          <details>
            <summary className="font-bold text-[var(--dim)]">ساعت تست دوباره دستی (اگر دیر برنامه را باز کردی)</summary>
            <div className="mt-2">
              <EntryTimeField manual={recheckManual} setManual={setRecheckManual}
                wall={recheckWall} setWall={setRecheckWall} />
            </div>
          </details>
          {error && <p role="alert" className="font-bold text-[var(--danger)]">{error}</p>}
          <BigButton onClick={() => {
            const g = parseNumInput(recheckText);
            const err = glucoseError(g);
            if (err || g === null) { setError(err ?? "عدد قند درست نیست."); return; }
            const timeErr = entryTimeError(recheckManual, recheckWall);
            if (timeErr) { setError(timeErr); return; }
            setError("");
            const atIso = resolveEntryIso(recheckManual, recheckWall)
              ?? new Date().toISOString();
            const last = readings[readings.length - 1];
            const isRetry = last?.glucose === g
              && Math.abs(new Date(atIso).getTime()
                - new Date(last.at).getTime()) < 2 * 60000;
            const all = isRetry ? readings : [...readings, { glucose: g, at: atIso }];
            setReadings(all); setRecheckText("");
            if (g < s.hypoThreshold) setPhase("treat");
            else void finish(g, all);
          }}>
            ثبت کن
          </BigButton>
          {readings.length > 1 && (
            <p className="text-[var(--dim)]">
              تست‌های این افت: {readings.map((r) => `${faNum(r.glucose)} ساعت ${fmtTime(r.at)}`).join("، ")}
            </p>
          )}
        </>
      )}

      {phase === "done" && (
        <Card tone="accent">
          <p className="text-2xl font-bold">خوب شد. قند بالا آمد و ثبت شد. خیالت راحت.</p>
          <p className="mt-2">اگر وعده بعدی بیش از یک ساعت دیگر است، خوراکی کربوهیدراتی بعدی فقط طبق برنامه پزشک؛ علت افت را در یادداشت دفتر بنویس.</p>
          <div className="mt-4"><BigButton onClick={() => props.go("home")}>برگرد به خانه</BigButton></div>
        </Card>
      )}

      {phase !== "done" && (
        <>
          <BigButton variant="soft" onClick={() => props.go("home")}>
            بعداً کامل می‌کنم (حفظ می‌شود)
          </BigButton>
          {confirmDiscard ? (
            <Card tone="warn">
              <p className="mb-3 font-bold">این افت بدون ثبت بسته شود؟ تست‌هایش پاک می‌شود.</p>
              <div className="grid grid-cols-2 gap-3">
                <BigButton variant="danger" onClick={() => {
                  saveHypoSession(null);
                  setPhase("done");
                  props.go("home");
                }}>
                  بله، ببند
                </BigButton>
                <BigButton variant="soft" onClick={() => setConfirmDiscard(false)}>نه، ادامه می‌دهم</BigButton>
              </div>
            </Card>
          ) : (
            <button type="button" aria-label="بستن این افت بدون ثبت"
              onClick={() => setConfirmDiscard(true)}
              className="w-full py-2 font-bold text-[var(--dim)]">
              بستن این افت بدون ثبت
            </button>
          )}
        </>
      )}
    </div>
  );
}

/* ---------- log ---------- */
function entryTitle(e: Entry): string {
  if (e.kind === "glucose") return `قند ${faNum(payloadNum(e, "glucose") ?? 0)} — ${payloadStr(e, "label")}`;
  if (e.kind === "meal") {
    const meal = MEAL_LABELS[(payloadStr(e, "meal") as MealKey)] ?? "غذا";
    const status = e.status === "injected" ? "تزریق شد"
      : e.status === "pending" ? "هنوز تأیید نشده"
        : e.status === "no_insulin" ? "بدون انسولین" : "تزریق نشد";
    const snackOutcome = (e.payload.snackRule as { outcome?: string } | null)?.outcome;
    const snackNote = snackOutcome === "no_separate" ? "، بدون انسولین جدا (قاعده میان‌وعده)" : "";
    const shownUnits = e.status === "not_injected" || e.status === "no_insulin"
      ? 0 : (payloadNum(e, "actualUnits") ?? payloadNum(e, "finalUnits") ?? 0);
    return `${meal}: قند ${faNum(payloadNum(e, "glucose") ?? 0)}، ${faNum(payloadNum(e, "foodUnits") ?? 0, 2)} واحد غذا، ${faNum(shownUnits, 1)} واحد انسولین (${status})${snackNote}`;
  }
  if (e.kind === "basal") return `انسولین پایه: ${faNum(payloadNum(e, "units") ?? 0, 1)} واحد انسولین`;
  if (e.kind === "hypo") return `افت قند: از ${faNum(((e.payload.readings as { glucose: number }[] | undefined)?.[0]?.glucose) ?? 0)} تا ${faNum(payloadNum(e, "finalGlucose") ?? 0)}`;
  return "یادداشت";
}

function LogView(props: {
  s: Settings; entries: Entry[]; write: WriteFn; go: (v: View) => void;
  hasMore: boolean; loadingMore: boolean; onLoadMore: () => void; totalEntries: number;
}) {
  const [editing, setEditing] = useState<Entry | null>(null);
  const [editValue, setEditValue] = useState("");
  const [editNote, setEditNote] = useState("");
  const [editError, setEditError] = useState("");
  const [editReason, setEditReason] = useState("");
  const [editDuplicate, setEditDuplicate] = useState(false);
  const [editWall, setEditWall] = useState("");
  const [showDeleted, setShowDeleted] = useState(false);
  const [logError, setLogError] = useState("");

  const visible = props.entries.filter((e) => showDeleted || !e.deletedAt);
  const groups = useMemo(() => {
    const map = new Map<string, Entry[]>();
    for (const e of visible) {
      const key = dayKey(new Date(e.occurredAt));
      map.set(key, [...(map.get(key) ?? []), e]);
    }
    return [...map.entries()];
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [props.entries, showDeleted]);

  async function saveEdit() {
    if (!editing) return;
    if (editDuplicate && editReason.trim().length < 2) {
      setEditError("برای این ویرایش دلیل لازم است؛ دلیل را در کادر هشدار بنویس.");
      return;
    }
    const v = parseNumInput(editValue);
    const payload: Record<string, unknown> = { ...editing.payload, note: editNote };
    let status = editing.status;
    // Same validation as the server: no negative or absurd number is saved.
    if (editing.kind === "glucose") {
      const err = glucoseError(v);
      if (err || v === null) { setEditError(err ?? "عدد قند درست نیست."); return; }
      payload.glucose = v;
    } else if (editing.kind === "basal") {
      const basalStep = props.s.penStepBasal ?? 1;
      if (v === null || v <= 0 || v > 100 || Math.abs(v / basalStep - Math.round(v / basalStep)) > 1e-6) {
        setEditError("مقدار انسولین پایه غیرعادی است و ذخیره نمی‌شود.");
        return;
      }
      payload.units = v;
    } else if (editing.kind === "meal") {
      const finalUnits = payloadNum(editing, "finalUnits") ?? 0;
      const step = props.s.roundingStep;
      const reason = editNote.trim().length >= 2 ? editNote : String(editing.payload.actualReason ?? "");
      const err = editing.status === "injected"
        ? actualUnitsError(v, finalUnits, step, reason) : null;
      if (err || (editing.status === "injected" && v === null)) {
        setEditError(err === "عدد واقعی با حساب فرق دارد؛ دلیلش را هم بنویس."
          ? "عدد واقعی با حساب فرق دارد؛ دلیلش را در یادداشت بنویس."
          : err ?? "عدد واقعی درست نیست.");
        return;
      }
      /* Editing a note/time never confirms an injection: only an
         already-injected meal keeps its actual units editable here.
         Pending/no-insulin/not-injected status is preserved exactly. */
      if (editing.status === "injected" && v !== null) {
        payload.actualUnits = v;
        if (Math.abs(v - finalUnits) > 0.001) payload.actualReason = reason;
      }
      status = editing.status;
    }
    const timeErr = entryTimeError(true, editWall);
    if (timeErr) { setEditError(timeErr); return; }
    if (editDuplicate && editReason.trim().length >= 2) {
      if (editing.kind === "basal") payload.overrideReason = editReason.trim();
      else payload.duplicateReason = editReason.trim();
    }
    setEditError("");
    const ok = await props.write("updateEntry", {
      id: editing.id, status, payload, actor: "خانواده",
      occurredAt: tehranWallToIso(editWall) ?? undefined,
    }, undefined, (msg, code) => {
      if (code === "duplicate_rapid" || code === "duplicate_basal"
        || msg.includes("دلیل را بنویس")) setEditDuplicate(true);
      setEditError(`ذخیره نشد: ${msg}`);
    });
    if (ok !== "failed") { setEditing(null); setEditReason(""); setEditDuplicate(false); }
  }

  function pendingDuplicate(e: Entry): boolean {
    const windowMs = props.s.duplicateHours * 3600000;
    return props.entries.some((other) => other.id !== e.id && !other.deletedAt
      && other.kind === "meal" && other.status === "injected"
      && (other.payload as Record<string, unknown>).unverifiedImport !== true
      && Math.abs(new Date(e.occurredAt).getTime() - new Date(other.occurredAt).getTime()) < windowMs);
  }

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between gap-2">
        <h2 className="text-2xl font-bold">دفتر ثبت</h2>
        <button type="button" aria-label="گزارش پزشک" onClick={() => props.go("reports")}
          className="rounded-full bg-[var(--accent)] px-4 py-2 font-bold text-[var(--on-accent)]">
          گزارش پزشک
        </button>
      </div>
      <label className="flex items-center gap-3 font-bold">
        <input type="checkbox" aria-label="نمایش حذف‌شده‌ها" checked={showDeleted}
          onChange={(e) => setShowDeleted(e.target.checked)} className="h-6 w-6" />
        حذف‌شده‌ها را هم نشان بده
      </label>

      {logError && (
        <Card tone="danger"><p role="alert" className="font-bold">ذخیره نشد: {logError}</p></Card>
      )}
      {groups.length === 0 && (
        <Card>
          <p className="mb-3 text-lg font-bold">دفتر هنوز خالی است؛ چیزی گم نشده.</p>
          <div className="grid grid-cols-2 gap-3">
            <BigButton onClick={() => props.go("glucose")}>ثبت قند</BigButton>
            <BigButton variant="soft" onClick={() => props.go("meal")}>غذا و انسولین</BigButton>
          </div>
        </Card>
      )}

      {groups.map(([key, dayEntries]) => (
        <div key={key} className="space-y-2">
          <h3 className="pt-2 text-lg font-bold text-[var(--dim)]">{fmtDay(dayEntries[0]?.occurredAt ?? new Date().toISOString())}</h3>
          {dayEntries.map((e) => (
            <Card key={e.id} tone={e.deletedAt ? "warn" : e.kind === "hypo" ? "danger" : "plain"}>
              <p className="font-bold">
                ساعت {fmtTime(e.occurredAt)} — {e.corrupt ? "این ردیف خوانا نیست" : entryTitle(e)}
                {typeof e.payload._queueFailed === "string" && e.payload._queueFailed
                  ? " (ذخیره نشده — در صندوق بالای صفحه)"
                  : e.id < 0 && " (آفلاین، در انتظار ارسال)"}
                {e.deletedAt && " (حذف‌شده)"}
                {e.history.length > 0 && " (اصلاح شد)"}
              </p>
              {e.corrupt && (
                <p className="mt-1 font-bold text-[var(--danger)]">
                  داده این ردیف خراب است و خوانده نمی‌شود؛ بقیه دفتر سالم است. آن را حذف نکن و به مدیر بگو.
                </p>
              )}
              {e.kind === "meal" && Array.isArray(e.payload.items) && (
                <ul className="mt-1 text-sm text-[var(--dim)]">
                  {(e.payload.items as { description?: string }[]).map((it, i) => (
                    <li key={i}>{it.description}</li>
                  ))}
                </ul>
              )}
              {e.kind === "meal" && payloadFatProtein(e)?.high && (
                <p className="mt-1 font-bold">
                  {payloadFatProtein(e)?.messageFa
                    ?? "این غذا چربی/پروتئین زیادی دارد؛ قند ممکن است دیرتر و طولانی‌تر بالا برود."}
                  {" "}{payloadFatProtein(e)?.detailFa ?? ""}
                  {(payloadFatProtein(e)?.tipDoneCount ?? 0) > 0
                    && " پیشنهاد عملی انجام شد."}
                </p>
              )}
              {e.kind === "meal" && (payloadFatProtein(e)?.unknownCount ?? 0) > 0 && (
                <p className="mt-1 font-bold text-[var(--warn)]">
                  چربی یا پروتئین یکی از خوراکی‌ها نامشخص است و صفر حساب نشده است.
                </p>
              )}
              {payloadStr(e, "note") && <p className="mt-1 text-sm">{payloadStr(e, "note")}</p>}
              {e.history.length > 0 && (
                <details className="mt-2 text-sm text-[var(--dim)]">
                  <summary className="font-bold">تاریخچه اصلاح</summary>
                  <ul className="mt-1 space-y-1">
                    {e.history.map((h, i) => (
                      <li key={i}>
                        {fmtDay(String(h.at ?? ""))} ساعت {fmtTime(String(h.at ?? ""))} — {String(h.action ?? "")}
                        {h.reason ? `: ${String(h.reason)}` : ""}
                      </li>
                    ))}
                  </ul>
                </details>
              )}
              {e.id > 0 && (
                <div className="mt-3 flex flex-wrap gap-2">
                  {!e.deletedAt && (
                    <button type="button" aria-label={`اصلاح ثبت ساعت ${fmtTime(e.occurredAt)}`}
                      onClick={() => {
                        setEditing(e);
                        setEditWall(isoToTehranWall(e.occurredAt));
                        setEditError(""); setEditReason(""); setEditDuplicate(false);
                        setEditValue(String(
                          e.kind === "glucose" ? payloadNum(e, "glucose") ?? ""
                            : e.kind === "basal" ? payloadNum(e, "units") ?? ""
                              : payloadNum(e, "actualUnits") ?? payloadNum(e, "finalUnits") ?? "",
                        ));
                        setEditNote(payloadStr(e, "note"));
                      }}
                      className="rounded-full bg-[var(--surface2)] px-4 py-2 font-bold border border-[var(--border)]">
                      اصلاح
                    </button>
                  )}
                  {e.deletedAt ? (
                    <button type="button" aria-label={`برگرداندن ثبت ساعت ${fmtTime(e.occurredAt)}`}
                      onClick={() => void props.write("deleteEntry", { id: e.id, restore: true }, undefined, setLogError)}
                      className="rounded-full bg-[var(--surface2)] px-4 py-2 font-bold border border-[var(--border)]">
                      برگردان
                    </button>
                  ) : (
                    <button type="button" aria-label={`حذف ثبت ساعت ${fmtTime(e.occurredAt)}`}
                      onClick={() => void props.write("deleteEntry", { id: e.id, restore: false }, undefined, setLogError)}
                      className="rounded-full bg-[var(--danger-soft)] px-4 py-2 font-bold text-[var(--danger)]">
                      حذف
                    </button>
                  )}
                  {e.kind === "meal" && e.status === "pending" && !e.deletedAt && (
                    <div className="w-full">
                      <PendingMealConfirm entry={e} duplicate={pendingDuplicate(e)}
                        write={props.write} onError={setLogError} />
                    </div>
                  )}
                </div>
              )}
            </Card>
          ))}
        </div>
      ))}

      {props.hasMore && (
        <BigButton variant="soft" disabled={props.loadingMore} onClick={props.onLoadMore}>
          {props.loadingMore
            ? "در حال بارگذاری…"
            : `سابقه قدیمی‌تر را نشان بده (جمعاً ${faNum(props.totalEntries)} ثبت)`}
        </BigButton>
      )}

      {editing && (
        <div className="fixed inset-0 z-20 flex items-end bg-black/50 p-4" role="dialog" aria-label="اصلاح ثبت">
          <div className="max-h-[90dvh] w-full overflow-y-auto rounded-[var(--radius)] bg-[var(--surface)] p-4">
            <h3 className="mb-3 text-xl font-bold">اصلاح ثبت</h3>
            <p className="mb-3 text-sm text-[var(--dim)]">مقدار قبلی در تاریخچه می‌ماند و پاک نمی‌شود.</p>
            {(editing.kind === "glucose" || editing.kind === "basal"
              || (editing.kind === "meal" && editing.status === "injected")) ? (
              <NumberField
                label={editing.kind === "glucose" ? "عدد قند" : editing.kind === "basal" ? "واحد انسولین پایه" : "واحد انسولین واقعی"}
                value={editValue} onChange={setEditValue} />
            ) : editing.kind === "meal" ? (
              <p className="text-sm text-[var(--dim)]">
                این وعده {editing.status === "pending" ? "هنوز تأیید نشده"
                  : editing.status === "no_insulin" ? "بدون انسولین ثبت شده"
                  : "تزریق‌نشده ثبت شده"} است؛ عدد انسولین واقعی ندارد و از
                اینجا تزریق تأیید نمی‌شود. فقط یادداشت و ساعت اصلاح می‌شود.
              </p>
            ) : (
              <p className="text-sm text-[var(--dim)]">این نوع ثبت مقدار انسولین جدا ندارد؛ فقط یادداشت و ساعت اصلاح می‌شود.</p>
            )}
            <label className="mt-3 block">
              <span className="mb-2 block font-bold">تاریخ و ساعت (به وقت تهران)</span>
              <DateTimePickerFa label="تاریخ و ساعت ثبت به وقت تهران" wall={editWall}
                onChange={setEditWall} />
            </label>
            <label className="mt-3 block">
              <span className="mb-2 block font-bold">یادداشت</span>
              <input aria-label="یادداشت اصلاح" value={editNote} onChange={(e) => setEditNote(e.target.value)}
                className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
            </label>
            {editDuplicate && (
              <label className="mt-3 block">
                <span className="mb-2 block font-bold">دلیل تازه برای این ساعت (دوز تکراری)</span>
                <input aria-label="دلیل تازه دوز تکراری در اصلاح ثبت" value={editReason}
                  onChange={(e) => setEditReason(e.target.value)}
                  placeholder="چرا این ساعت درست است؟"
                  className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
              </label>
            )}
            {editError && <p role="alert" className="mt-3 font-bold text-[var(--danger)]">{editError}</p>}
            <div className="mt-4 grid grid-cols-2 gap-3">
              <BigButton onClick={() => void saveEdit()}>ذخیره اصلاح</BigButton>
              <BigButton variant="soft" onClick={() => setEditing(null)}>برگرد</BigButton>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

/* ---------- daily education ---------- */
function EmergencyView(props: {
  s: Settings; go: (v: View) => void; openHypo: (g: number | null) => void;
}) {
  const { s } = props;
  const child = childNameFa(s);
  const em = s.emergency ?? { doctorName: "", doctorPhone: "", parentPhone: "", hospital: "", notes: "" };
  return (
    <div className="space-y-4">
      <h2 className="text-2xl font-bold">کارت اضطراری {child}</h2>
      <Card tone="danger">
        <h3 className="text-xl font-bold">افت قند (زیر {faNum(s.hypoThreshold)})</h3>
        <p className="mt-2 text-lg">{s.hypoTreatment}</p>
        <p className="mt-2">بعد از {faNum(s.hypoMinutes)} دقیقه دوباره قند را بگیر.</p>
        <p className="mt-2 font-bold">
          اگر بیهوش است، تشنج دارد یا نمی‌تواند ببلعد: هیچ چیز از دهان نده و همین حالا اورژانس بگیر.
        </p>
        <div className="mt-3">
          <BigButton variant="danger" ariaLabel="شروع حالت افت قند" onClick={() => props.openHypo(null)}>
            حالت افت قند را شروع کن
          </BigButton>
        </div>
      </Card>
      <Card tone="warn">
        <h3 className="text-xl font-bold">قند بالا و کتون</h3>
        <p className="mt-2 text-lg">
          یک قند {faNum(s.ketoneThreshold)} یا بالاتر به‌تنهایی هشدار کتون نیست: اصلاحی طبق دستور پزشک و ۲ ساعت دیگر قند را دوباره بگیر. اگر آن وقت هم بالا بود، یا {child} بیمار است، یا تهوع، دل‌درد، نفس تند، خواب‌آلودگی شدید یا بوی کتون دارد، همین حالا کتون را تست کن و با پزشک یا اورژانس تماس بگیر.
        </p>
      </Card>
      <Card>
        <h3 className="text-xl font-bold">تماس‌ها</h3>
        <ul className="mt-2 space-y-2 text-lg">
          {em.doctorName && <li>دکتر: {em.doctorName}</li>}
          {em.doctorPhone && (
            <li>تلفن دکتر: <a href={`tel:${em.doctorPhone}`} className="font-bold text-[var(--accent)] underline">{faText(em.doctorPhone)}</a></li>
          )}
          {em.parentPhone && (
            <li>تلفن خانواده: <a href={`tel:${em.parentPhone}`} className="font-bold text-[var(--accent)] underline">{faText(em.parentPhone)}</a></li>
          )}
          {em.hospital && <li>بیمارستان: {em.hospital}</li>}
          {em.notes && <li>{em.notes}</li>}
          {!em.doctorPhone && !em.parentPhone && (
            <li className="text-[var(--dim)]">شماره‌ها را مدیر در تنظیمات مدیر، بخش کارت اضطراری، وارد می‌کند.</li>
          )}
        </ul>
      </Card>
      <Card>
        <h3 className="text-xl font-bold">دستور فعلی پزشک</h3>
        <p className="mt-2 text-lg">
          انسولین پایه {faNum(s.basalUnits, 1)} واحد ساعت {faText(s.basalTime)}؛
          {" "}{coefficientSummaryFa(s)}.
        </p>
        {(s.glucagonDoseFa || s.glucagonExpiryDate) && (
          <p className="mt-2 text-lg font-bold">
            گلوکاگون: {s.glucagonDoseFa || "مقدار در تنظیمات نیست"}
            {s.glucagonExpiryDate ? `؛ انقضا ${faText(s.glucagonExpiryDate)}` : ""}
          </p>
        )}
        {s.childWeightKg ? (
          <p className="mt-2 text-lg">وزن ثبت‌شده: {faNum(s.childWeightKg, 1)} کیلوگرم</p>
        ) : null}
        {s.sickDayPlanFa && (
          <p className="mt-2 text-lg">برنامه روز بیماری پزشک: {s.sickDayPlanFa}</p>
        )}
      </Card>
      <BigButton variant="soft" onClick={() => props.go("home")}>برگرد به خانه</BigButton>
    </div>
  );
}

function LearnView(props: { state: State; write: WriteFn }) {
  const childSettings = props.state.settings;
  const [ty = 2026, tm = 1, td = 1] = dayKey(new Date()).split("-").map(Number);
  const dayIndex = Math.floor(Date.UTC(ty, tm - 1, td) / 86400000) % EDUCATION.length;
  const today = EDUCATION[dayIndex] ?? EDUCATION[0];
  const [openId, setOpenId] = useState<string | null>(null);
  if (!today) return null;
  const read = new Set(props.state.educationRead);
  return (
    <div className="space-y-4">
      <h2 className="text-2xl font-bold">آموزش امروز</h2>
      <Card tone="accent">
        <h3 className="text-xl font-bold">{withChildName(today.title, childSettings)}</h3>
        <p className="mt-2 text-lg leading-relaxed">{withChildName(today.body, childSettings)}</p>
        {read.has(today.id)
          ? <p className="mt-3 font-bold text-[var(--accent)]">خوانده شد. کارت بعدی فردا می‌آید.</p>
          : (
            <div className="mt-4">
              <BigButton onClick={() => void props.write("markEducation", { cardId: today.id })}>خواندم</BigButton>
            </div>
          )}
      </Card>
      <h3 className="pt-2 text-lg font-bold text-[var(--dim)]">کارت‌های دیگر</h3>
      <div className="space-y-2">
        {EDUCATION.filter((c) => c.id !== today.id).map((c) => (
          <Card key={c.id}>
            <button type="button" aria-label={`باز کردن کارت ${withChildName(c.title, childSettings)}`}
              onClick={() => setOpenId(openId === c.id ? null : c.id)}
              className="w-full text-right text-lg font-bold">
              {withChildName(c.title, childSettings)} {read.has(c.id) ? "✓" : ""}
            </button>
            {openId === c.id && (
              <>
                <p className="mt-2 leading-relaxed">{withChildName(c.body, childSettings)}</p>
                {!read.has(c.id) && (
                  <button type="button" aria-label={`خواندم ${withChildName(c.title, childSettings)}`}
                    onClick={() => void props.write("markEducation", { cardId: c.id })}
                    className="mt-3 rounded-full bg-[var(--accent)] px-4 py-2 font-bold text-[var(--on-accent)]">
                    خواندم
                  </button>
                )}
              </>
            )}
          </Card>
        ))}
      </div>
      <p className="text-sm text-[var(--dim)]">
        این کارت‌ها آموزش عمومی‌اند و دوز تعیین نمی‌کنند؛ دستور {childNameFa(childSettings)} همان است که پزشکش داده.
      </p>
    </div>
  );
}

/* ---------- family server connection (manager only) ---------- */
/* The device name entered at pairing is kept on this phone so the
   settings section shows the saved state on re-entry instead of
   resetting to the «گوشی خانواده» default. */
function loadSavedDeviceName(): string {
  try {
    return localStorage.getItem(STORAGE_KEYS.deviceName)?.trim()
      || "گوشی خانواده";
  } catch { return "گوشی خانواده"; }
}
function saveSavedDeviceName(name: string) {
  try {
    localStorage.setItem(STORAGE_KEYS.deviceName,
      name.trim() || "گوشی خانواده");
  } catch { /* best effort */ }
}
function ServerConnectionCard(props: { setNotice: (n: string) => void; pin: string }) {
  const [endpoint, setEndpoint] = useState(
    () => getApiEndpointOverride() || DEFAULT_SYNC_ENDPOINT);
  const connected = !!getApiEndpointOverride();
  const [editing, setEditing] = useState(false);
  const [mergeInfo, setMergeInfo] = useState("");
  const [settingsConflict, setSettingsConflict] = useState<null | {
    serverSettingsUpdatedAt: string | null;
    localSummary: string; serverSummary: string;
  }>(null);
  const [token, setToken] = useState(getApiToken);
  const [pairCode, setPairCode] = useState("");
  const [deviceName, setDeviceName] = useState(loadSavedDeviceName);
  const [pairing, setPairing] = useState(false);
  const [error, setError] = useState("");
  const [installReady, setInstallReady] = useState(canPromptInstall);
  const [busy, setBusy] = useState("");

  useEffect(() => onInstallAvailability(() => setInstallReady(canPromptInstall())), []);

  async function run(label: string, fn: () => Promise<void>) {
    setBusy(label); setError("");
    try { await fn(); }
    catch (e) { setError(e instanceof Error && e.message ? e.message : "انجام نشد؛ دوباره تلاش کن."); }
    finally { setBusy(""); }
  }

  return (
    <Card>
      <h3 className="mb-2 text-lg font-bold">اتصال به سرور خانواده</h3>
      <p>
        {isLocalMode()
          ? " این گوشی در حالت محلی است: دفتر و دستور پزشک فقط روی همین گوشی‌اند و با گوشی دیگر همگام نیستند."
          : isNativeShell()
            ? " این گوشی به سرور خانواده وصل است و دفتر با گوشی‌های دیگر همگام می‌شود؛ آفلاین، ثبت‌ها در صف ارسال می‌مانند."
            : " برای همگام‌سازی دفتر با گوشی‌های دیگر، این گوشی را با کد یک‌بارمصرف به سرور خانواده جفت کن."}
      </p>
      {isNativeShell() && (
        <div className="mt-3 space-y-2">
          <BigButton variant="soft" ariaLabel="اجازه اعلان آلارم اندروید"
            onClick={async () => {
              const granted = await requestNativeAlarmPermission();
              props.setNotice(granted
                ? "اجازه اعلان داده شد؛ آلارم‌ها با برنامه بسته هم می‌آیند."
                : "اجازه اعلان داده نشد؛ آلارم فقط داخل برنامه کار می‌کند.");
            }}>
            اجازه اعلان آلارم اندروید
          </BigButton>
          <BigButton variant="soft" ariaLabel="اجازه آلارم دقیق اندروید"
            onClick={async () => {
              const state = await nativeExactAlarmState();
              if (state === "granted") {
                props.setNotice("آلارم دقیق فعال است.");
              } else {
                await openNativeExactAlarmSettings();
                props.setNotice("در صفحه تنظیمات اندروید، «آلارم‌ها و یادآوری‌ها» را برای این برنامه روشن کن تا آلارم سر وقت بیاید.");
              }
            }}>
            اجازه آلارم دقیق (سر وقت)
          </BigButton>
          <p className="text-sm text-[var(--dim)]">
            اگر گوشی در حالت «مزاحم نشوید» است یا سازنده گوشی برنامه را
            می‌خواباند، آلارم ممکن است دیر بیاید؛ این برنامه را از بهینه‌سازی
            باتری گوشی مستثنا کن.
          </p>
        </div>
      )}
      <div className="mt-4 space-y-3">
        {!isStandalone() && (
          installReady ? (
            <BigButton variant="soft" disabled={busy !== ""} ariaLabel="نصب برنامه روی گوشی"
              onClick={() => void run("install", async () => {
                const ok = await promptInstall();
                props.setNotice(ok
                  ? "برنامه روی گوشی نصب شد؛ از آیکنش بازش کن."
                  : "نصب انجام نشد؛ از منوی مرورگر «افزودن به صفحه اصلی» را بزن.");
              })}>
              نصب برنامه روی گوشی (آیکن روی صفحه اصلی)
            </BigButton>
          ) : (
            <p className="text-sm text-[var(--dim)]">
              برای آیکن روی صفحه اصلی: از منوی مرورگر گوشی «افزودن به صفحه
              اصلی» یا «نصب برنامه» را بزن. اگر دکمه نصب اینجا نیامد،
              مرورگر این گوشی نصب مستقیم را پیشنهاد نمی‌دهد.
            </p>
          )
        )}
      </div>

      <div className="mt-5 border-t border-[var(--border)] pt-4">
        {connected && !editing && (
          <div className="rounded-[var(--radius)] bg-[var(--surface2)] p-3">
            <p className="text-lg font-bold">وصل به سرور خانواده</p>
            <dl className="mt-2 space-y-1">
              <div className="flex flex-wrap gap-2">
                <dt className="text-[var(--dim)]">نام این گوشی:</dt>
                <dd className="font-bold">{loadSavedDeviceName()}</dd>
              </div>
              <div className="flex flex-wrap gap-2">
                <dt className="text-[var(--dim)]">آدرس سرور:</dt>
                <dd className="font-bold" dir="ltr">{getApiEndpointOverride()}</dd>
              </div>
              <div className="flex flex-wrap gap-2">
                <dt className="text-[var(--dim)]">آخرین همگام‌سازی:</dt>
                <dd className="font-bold">
                  {loadSyncStatus().lastSyncAt
                    ? `${fmtDay(loadSyncStatus().lastSyncAt!)}، ساعت ${fmtTime(loadSyncStatus().lastSyncAt!)} تهران`
                    : "هنوز همگام‌سازی موفقی ثبت نشده"}
                </dd>
              </div>
            </dl>
            {loadSyncStatus().lastErrorFa && (
              <p className="mt-2 text-sm font-bold text-[var(--warn)]">
                {loadSyncStatus().lastErrorFa}
              </p>
            )}
            <div className="mt-3 flex flex-wrap gap-2">
              <button type="button" aria-label="ویرایش اتصال سرور خانواده"
                onClick={() => {
                  setEndpoint(getApiEndpointOverride() || DEFAULT_SYNC_ENDPOINT);
                  setToken(getApiToken());
                  setDeviceName(loadSavedDeviceName());
                  setPairCode(""); setError("");
                  setEditing(true);
                }}
                className="min-h-12 rounded-full bg-[var(--accent)] px-5 py-3 font-bold text-[var(--on-accent)]">
                ویرایش
              </button>
              <button type="button" aria-label="قطع اتصال از سرور خانواده"
                onClick={() => {
                  disconnectSync(); setToken(""); setEditing(false);
                  props.setNotice("اتصال قطع شد؛ دفتر روی گوشی و سرور هر دو می‌مانند و برنامه در حالت محلی ادامه می‌دهد.");
                }}
                className="min-h-12 rounded-full bg-[var(--surface)] px-5 py-3 font-bold border border-[var(--border)]">
                قطع اتصال
              </button>
              <button type="button" aria-label="باطل کردن این دستگاه روی سرور"
                onClick={async () => {
                  const res = await revokeSyncDevice();
                  setToken(""); setEditing(false);
                  props.setNotice(res.message);
                }}
                className="min-h-12 rounded-full bg-[var(--danger-soft)] px-5 py-3 font-bold text-[var(--danger)]">
                باطل‌کردن این دستگاه
              </button>
            </div>
            <p className="mt-2 text-sm text-[var(--dim)]">
              «قطع اتصال» فقط همین گوشی را جدا می‌کند. «باطل‌کردن» توکن این
              گوشی را روی سرور هم از کار می‌اندازد؛ برای وصل‌شدن دوباره کد
              جفت‌سازی تازه لازم است.
            </p>
          </div>
        )}
        {(!connected || editing) && (
        <>
        <p className="font-bold">
          {connected ? "ویرایش اتصال سرور خانواده" : "جفت‌سازی با سرور خانواده"}
        </p>
        <p className="mt-1 text-sm text-[var(--dim)]">
          نشانی سرور خانواده از پیش پر شده و قابل تغییر است. برای
          همگام‌سازی، کد یک‌بارمصرف جفت‌سازی را وارد کن یا توکن همین گوشی
          را دستی بگذار. بدون اتصال، برنامه در حالت محلی همین گوشی کامل
          کار می‌کند.
          {hasSecureTokenStorage()
            ? "توکن همگام‌سازی در ذخیره امن اندروید با کلید سخت‌افزاری نگه داشته می‌شود."
            : "در این نسخه توکن در حافظه برنامه روی گوشی است؛ گوشی را قفل نگه دار و توکن را برای کسی نفرست."}
          راه درست: کد یک‌بارمصرف جفت‌سازی را از سرور بگیر و پایین وارد کن؛
          توکن را دستی جابه‌جا نکن.
          بعد از جفت‌سازی همگام‌سازی همان لحظه شروع می‌شود. دفتر محلی این
          گوشی با دکمه «یکی‌کردن دفتر محلی با سرور» پایین، بدون گم‌شدن و
          بدون تکراری‌شدن به سرور می‌رود؛ تعارض تنظیمات پزشک هم همان‌جا
          به مدیر نشان داده می‌شود و خودش انتخاب می‌کند.
        </p>
        <label className="mt-3 block">
          <span className="mb-2 block font-bold">آدرس سرور (https)</span>
          <input aria-label="آدرس سرور خانواده" dir="ltr" inputMode="url"
            placeholder="https://example.com/actions"
            value={endpoint} onChange={(e) => setEndpoint(e.target.value)}
            className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3 text-left" />
        </label>
        <div className="mt-4 rounded-[var(--radius)] bg-[var(--surface2)] p-3">
          <p className="font-bold">جفت‌سازی این گوشی با کد یک‌بارمصرف</p>
          <ol className="mt-2 list-inside list-decimal space-y-1 text-sm">
            <li>
              کد جفت‌سازی داخل برنامه یا APK نیست و از داخل برنامه ساخته
              نمی‌شود؛ مدیر سرور خانواده باید یک کد یک‌بارمصرف تازه بسازد
              و به تو بدهد. اگر کد نداری یا مهلتش تمام شده، از مدیر سرور
              کد تازه بگیر.
            </li>
            <li>نام این گوشی را بنویس تا روی سرور معلوم باشد کدام گوشی است.</li>
            <li>کد را در خانه زیر وارد کن و «این گوشی را جفت کن» را بزن.</li>
          </ol>
          <label className="mt-2 block">
            <span className="mb-2 block font-bold">نام این گوشی</span>
            <input aria-label="نام این گوشی برای جفت‌سازی" value={deviceName}
              onChange={(e) => setDeviceName(e.target.value)}
              className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
          </label>
          <label className="mt-2 block">
            <span className="mb-2 block font-bold">کد یک‌بارمصرف سرور</span>
            <input aria-label="کد یک‌بارمصرف جفت‌سازی" dir="ltr" autoComplete="one-time-code"
              value={pairCode} onChange={(e) => setPairCode(e.target.value)}
              placeholder="کد جفت‌سازی"
              className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3 text-center text-lg font-bold" />
          </label>
          <button type="button" aria-label="جفت‌سازی این گوشی با سرور"
            disabled={pairing}
            onClick={async () => {
              setPairing(true); setError("");
              const res = await pairWithSyncServer(endpoint, pairCode, deviceName.trim() || "گوشی خانواده");
              setPairing(false);
              if (res.ok) {
                saveSavedDeviceName(deviceName);
                setPairCode(""); setEditing(false);
                props.setNotice(res.message);
              }
              else setError(res.message);
            }}
            className="mt-3 w-full rounded-full bg-[var(--accent)] px-5 py-3 font-bold text-[var(--on-accent)] disabled:opacity-50">
            {pairing ? "در حال جفت‌سازی…" : "این گوشی را جفت کن"}
          </button>
          <p className="mt-2 text-sm text-[var(--dim)]">
            کد فقط یک بار مصرف می‌شود و ذخیره نمی‌شود. اگر سرور قطع باشد،
            ثبت و محاسبه و آلارم روی همین گوشی ادامه دارد و ثبت‌ها در صف می‌مانند.
          </p>
        </div>
        <label className="mt-3 block">
          <span className="mb-2 block font-bold">توکن خانواده (فقط اگر جفت‌سازی ممکن نیست)</span>
          <input aria-label="توکن سرور خانواده" dir="ltr" type="password"
            autoComplete="off" value={token}
            onChange={(e) => setToken(e.target.value)}
            className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3 text-left" />
        </label>
        {error && <p role="alert" className="mt-2 font-bold text-[var(--danger)]">{error}</p>}
        <div className="mt-3 flex flex-wrap gap-2">
          <button type="button" aria-label="ذخیره آدرس سرور خانواده"
            onClick={() => {
              if (endpoint.trim() && !token.trim()) {
                setError("نشانی سرور بدون جفت‌سازی ذخیره نمی‌شود؛ اول با کد یک‌بارمصرف این گوشی را جفت کن، یا توکن همین گوشی را وارد کن. تا آن وقت برنامه در حالت محلی همین گوشی کار می‌کند.");
                return;
              }
              const err = saveApiConfig(endpoint, token);
              if (err) { setError(err); return; }
              if (endpoint.trim()) saveSavedDeviceName(deviceName);
              setEditing(false);
              setError("");
              props.setNotice(endpoint.trim()
                ? "آدرس سرور روی این گوشی ذخیره شد و همگام‌سازی از همین حالا با همین آدرس انجام می‌شود."
                : "اتصال سرور جدا پاک شد؛ برنامه به حالت پیش‌فرض برگشت.");
            }}
            className="rounded-full bg-[var(--accent)] px-5 py-3 font-bold text-[var(--on-accent)]">
            ذخیره اتصال سرور
          </button>
          <button type="button" aria-label="پاک کردن آدرس سرور خانواده"
            onClick={() => {
              setEndpoint(""); setToken(""); setEditing(false);
              saveApiConfig("", "");
              props.setNotice("اتصال سرور جدا پاک شد؛ برنامه در حالت محلی همین گوشی ادامه می‌دهد.");
            }}
            className="rounded-full bg-[var(--surface2)] px-5 py-3 font-bold border border-[var(--border)]">
            پاک کردن اتصال
          </button>
          {connected && editing && (
            <button type="button" aria-label="لغو ویرایش اتصال سرور خانواده"
              onClick={() => {
                setEndpoint(getApiEndpointOverride() || DEFAULT_SYNC_ENDPOINT);
                setToken(getApiToken());
                setDeviceName(loadSavedDeviceName());
                setPairCode(""); setError("");
                setEditing(false);
              }}
              className="rounded-full bg-[var(--surface2)] px-5 py-3 font-bold border border-[var(--border)]">
              لغو ویرایش
            </button>
          )}
        </div>
        </>
        )}
        <div className="mt-4 rounded-[var(--radius)] bg-[var(--surface2)] p-3">
          <p className="font-bold">یکی‌کردن دفتر محلی این گوشی با سرور</p>
          <p className="mt-1 text-sm text-[var(--dim)]">
            ثبت‌های دفتر محلی با همان شناسه یکتای خودشان به سرور
            می‌روند؛ سرور تکراری‌ها را نمی‌سازد و چیزی از دفتر محلی پاک
            نمی‌شود. اول این گوشی را جفت کن، بعد این دکمه را بزن.
          </p>
          <button type="button" aria-label="یکی کردن دفتر محلی با سرور"
            disabled={!connected}
            onClick={async () => {
              setError(""); setMergeInfo("");
              try {
                const local = readLocalLogForMerge();
                /* Merge through importBackup, not the write queue: a
                   meal recorded under a different doctor order becomes
                   «بازبینی‌نشده» on the server instead of a failed queue
                   item, and foods move in batches of 500. Nothing local
                   is deleted; if the server is unreachable the local log
                   stays exactly as it was. */
                const batches = Math.max(1,
                  Math.ceil(local.entries.length / 2000),
                  Math.ceil(local.customFoods.length / 500),
                  Math.ceil(local.unknownFoods.length / 500));
                let added = 0; let skipped = 0;
                for (let b = 0; b < batches; b += 1) {
                  const res = await api.importBackup({
                    pin: props.pin,
                    entries: local.entries.slice(b * 2000, b * 2000 + 2000)
                      .map((e) => ({
                        kind: e.kind as "glucose" | "meal" | "basal" | "hypo" | "note", status: e.status,
                        occurredAt: e.occurredAt, payload: e.payload,
                        clientMutationId: e.clientMutationId
                          ?? `merge-${e.id}-${e.occurredAt}`,
                      })),
                    customFoods: local.customFoods
                      .slice(b * 500, b * 500 + 500).map((f) => ({
                        clientKey: f.clientKey, name: f.name,
                        labelCarbsG: f.labelCarbsG,
                        labelFatG: f.labelFatG ?? null,
                        labelProteinG: f.labelProteinG ?? null,
                        labelAmount: f.labelAmount, labelUnit: f.labelUnit as CustomFood["labelUnit"],
                        zeroConfirmed: f.zeroConfirmed === true,
                      })),
                    unknownFoods: local.unknownFoods
                      .slice(b * 500, b * 500 + 500).map((f) => ({
                        clientKey: f.clientKey, name: f.name,
                        eaten: f.eaten, unitFa: f.unitFa,
                      })),
                    favorites: b === 0 ? local.favorites : [],
                    usualMeals: b === 0 ? local.usualMeals.map((u) => ({
                      name: u.name, items: u.items,
                    })) : [],
                    educationRead: b === 0 ? local.educationRead : [],
                  });
                  if (!res.ok) throw new Error(res.message);
                  added += res.imported; skipped += res.skipped ?? 0;
                }
                const server = await api.getState({ limit: 1, offset: 0 });
                const key = (st: Record<string, unknown>) => {
                  const strip = (v: unknown): unknown => {
                    if (Array.isArray(v)) return v.map(strip);
                    if (v && typeof v === "object") {
                      return Object.fromEntries(Object.entries(
                        v as Record<string, unknown>)
                        .filter(([k]) => k !== "settingsUpdatedAt")
                        .sort(([a], [b]) => a.localeCompare(b))
                        .map(([k, val]) => [k, strip(val)]));
                    }
                    return v;
                  };
                  return JSON.stringify(strip(st));
                };
                const localSettings = normalizeSettingsLocal(local.settings) as unknown as Record<string, unknown>;
                const serverSettings = server.settings as unknown as Record<string, unknown>;
                if (local.settingsUpdatedAt
                  && key(localSettings) !== key(serverSettings)) {
                  const summary = (st: Record<string, unknown>) => {
                    const coef = (st.coefficients ?? {}) as Record<string, unknown>;
                    const snack = (st.snackRule ?? {}) as Record<string, unknown>;
                    return `پایه ${faNum(Number(st.basalUnits ?? 0))} واحد ساعت ${String(st.basalTime ?? "")}، مرز اصلاحی ${faNum(Number(st.threshold ?? 0))}، ضریب‌ها ${faNum(Number(coef.breakfast ?? 0), 2)}/${faNum(Number(coef.lunch ?? 0), 2)}/${faNum(Number(coef.dinner ?? 0), 2)}/${faNum(Number(coef.snack ?? 0), 2)}، قاعده میان‌وعده ${snack.enabled ? "روشن" : "خاموش"}${snack.doctorConfirmed ? " (تأیید دکتر)" : " (بدون تأیید دکتر)"}`;
                  };
                  setSettingsConflict({
                    serverSettingsUpdatedAt: server.settings.settingsUpdatedAt,
                    localSummary: summary(localSettings),
                    serverSummary: summary(serverSettings),
                  });
                  setMergeInfo(`${faNum(added)} ثبت محلی به سرور رفت${skipped > 0 ? ` و ${faNum(skipped)} ثبت رد شد یا از قبل روی سرور بود` : ""}. تنظیمات پزشک این گوشی با سرور فرق دارد؛ پایین انتخاب کن کدام بماند.`);
                } else {
                  setSettingsConflict(null);
                  setMergeInfo(skipped > 0
                    ? `${faNum(added)} ثبت محلی به سرور رفت و ${faNum(skipped)} ثبت رد شد یا از قبل روی سرور بود؛ دفتر محلی پاک نشده و برای بررسی می‌ماند.`
                    : added > 0
                      ? `${faNum(added)} ثبت محلی به سرور رفت؛ تکراری ساخته نمی‌شود.`
                      : "ثبت محلی تازه‌ای برای فرستادن نبود؛ دفترها یکی‌اند.");
                }
              } catch {
                setError("یکی‌کردن انجام نشد؛ دفتر محلی دست نخورده ماند. اتصال سرور را بررسی کن و دوباره بزن.");
              }
            }}
            className="mt-3 rounded-full bg-[var(--accent)] px-5 py-3 font-bold text-[var(--on-accent)] disabled:opacity-50">
            دفتر محلی را با سرور یکی کن
          </button>
          {mergeInfo && <p role="status" className="mt-2 font-bold">{mergeInfo}</p>}
          {settingsConflict && (
            <div className="mt-3 rounded-[var(--radius)] bg-[var(--warn-soft)] p-3">
              <p className="font-bold">تعارض تنظیمات پزشک</p>
              <p className="mt-1">تنظیمات این گوشی: {settingsConflict.localSummary}</p>
              <p>تنظیمات سرور: {settingsConflict.serverSummary}</p>
              <p className="mt-1 text-sm">
                هیچ‌کدام خودکار عوض نمی‌شود. مدیر انتخاب کند کدام دستور
                پزشک بماند؛ انتخاب در سابقه تنظیمات ثبت می‌شود.
              </p>
              <div className="mt-2 flex flex-wrap gap-2">
                <button type="button" aria-label="نگه داشتن تنظیمات سرور"
                  onClick={() => {
                    setSettingsConflict(null);
                    props.setNotice("تنظیمات سرور ماند؛ تنظیمات محلی این گوشی اعمال نشد.");
                  }}
                  className="rounded-full bg-[var(--surface)] px-5 py-3 font-bold border border-[var(--border)]">
                  تنظیمات سرور بماند
                </button>
                <button type="button" aria-label="فرستادن تنظیمات این گوشی به سرور"
                  onClick={async () => {
                    const local = readLocalLogForMerge();
                    const res = await api.updateSettings({
                      settings: local.settings as never,
                      pin: props.pin,
                      reason: "یکی‌کردن دفتر محلی: مدیر تنظیمات این گوشی را انتخاب کرد",
                      doctorConfirmed: false,
                      expectedSettingsUpdatedAt:
                        settingsConflict.serverSettingsUpdatedAt,
                    });
                    if (res.ok) {
                      setSettingsConflict(null);
                      props.setNotice("تنظیمات این گوشی روی سرور ذخیره شد و در سابقه ثبت شد.");
                    } else {
                      setError(res.message || "ذخیره تنظیمات انجام نشد؛ شاید تنظیمات سرور همین حالا عوض شده باشد. دوباره یکی‌کردن را بزن.");
                    }
                  }}
                  className="rounded-full bg-[var(--accent)] px-5 py-3 font-bold text-[var(--on-accent)]">
                  تنظیمات این گوشی به سرور برود
                </button>
              </div>
            </div>
          )}
        </div>
      </div>
    </Card>
  );
}

/* ---------- backup / restore (manager only) ---------- */
function BackupCard(props: {
  pin: string; entries: Entry[]; settings: Settings;
  setNotice: (n: string) => void; invalidate: () => Promise<unknown>;
}) {
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [restoreSettings, setRestoreSettings] = useState(false);

  async function downloadBackup() {
    setBusy(true); setError("");
    try {
      // Every page from the server, not just what is on screen: a backup
      // that silently stops at 2000 entries is not a backup.
      const allEntries: Entry[] = [];
      let page = await api.getState({ limit: 2000, offset: 0 });
      allEntries.push(...page.entries);
      while (page.hasMoreEntries && page.entries.length > 0) {
        const last = page.entries[page.entries.length - 1];
        if (!last) break;
        page = await api.getState({
          limit: 2000, offset: 0,
          cursorOccurredAt: last.occurredAt, cursorId: last.id,
        });
        allEntries.push(...page.entries);
      }
      const backup = {
        app: BACKUP_APP_ID, version: 3,
        exportedAt: new Date().toISOString(),
        settings: page.settings,
        unknownFoods: page.unknownFoods ?? [],
        customFoods: page.customFoods ?? [],
        favorites: page.favorites ?? [],
        usualMeals: (page.usualMeals ?? []).map((u) => ({
          name: u.name, items: u.items,
        })),
        educationRead: page.educationRead ?? [],
        entries: allEntries.filter((e) => !e.deletedAt).map((e) => ({
          kind: e.kind, status: e.status, occurredAt: e.occurredAt,
          payload: e.payload, clientMutationId: e.clientMutationId,
        })),
      };
      await downloadTextFile(
        `diabetes-app-backup-${dayKey(new Date())}.json`,
        JSON.stringify(backup, null, 2),
      );
      props.setNotice("فایل پشتیبان آماده شد؛ آن را جای امن نگه دار. این فایل داده پزشکی دارد.");
    } catch { setError("پشتیبان ساخته نشد؛ اینترنت را بررسی کن."); }
    finally { setBusy(false); }
  }

  async function restore(file: File) {
    setBusy(true); setError("");
    try {
      const parsed = JSON.parse(await file.text()) as {
        app?: string;
        settings?: Settings;
        entries?: {
          kind: Entry["kind"]; status: string; occurredAt: string;
          payload: Record<string, unknown>; clientMutationId: string | null;
        }[];
        unknownFoods?: {
          clientKey?: string; name: string; eaten: number; unitFa: string;
        }[];
        customFoods?: CustomFood[];
        favorites?: string[];
        usualMeals?: { name: string; items: Record<string, unknown>[] }[];
        educationRead?: string[];
      };
      if (!isBackupAppId(parsed.app) || !Array.isArray(parsed.entries)) {
        setError("این فایل پشتیبان این برنامه نیست.");
        return;
      }
      const valid = parsed.entries
        .filter((e) => ["glucose", "meal", "basal", "hypo", "note"].includes(e.kind));
      let imported = 0;
      let skipped = 0;
      let lastMessage = "";
      // Restore in batches so a backup with more than 2000 entries works.
      const unknownAll = Array.isArray(parsed.unknownFoods)
        ? parsed.unknownFoods : [];
      const customAll = Array.isArray(parsed.customFoods)
        ? parsed.customFoods : [];
      const batches = Math.max(1, Math.ceil(valid.length / 2000),
        Math.ceil(unknownAll.length / 500),
        Math.ceil(customAll.length / 500));
      for (let b = 0; b < batches; b += 1) {
        const i = b * 2000;
        const res = await api.importBackup({
          pin: props.pin,
          entries: valid.slice(i, i + 2000).map((e) => ({
            kind: e.kind as "glucose" | "meal" | "basal" | "hypo" | "note",
            status: e.status, occurredAt: e.occurredAt,
            payload: e.payload, clientMutationId: e.clientMutationId ?? null,
          })),
          unknownFoods: unknownAll.slice(b * 500, b * 500 + 500)
            .map((u) => ({
                clientKey: u.clientKey ?? "", name: u.name,
                eaten: u.eaten, unitFa: u.unitFa,
              })),
          customFoods: customAll.slice(b * 500, b * 500 + 500)
            .map((c) => ({
                clientKey: c.clientKey, name: c.name,
                labelCarbsG: c.labelCarbsG,
                labelFatG: c.labelFatG ?? null,
                labelProteinG: c.labelProteinG ?? null,
                labelAmount: c.labelAmount, labelUnit: c.labelUnit,
                zeroConfirmed: c.zeroConfirmed === true,
              })),
          favorites: b === 0 && Array.isArray(parsed.favorites)
            ? parsed.favorites.filter((x) => typeof x === "string") : [],
          usualMeals: b === 0 && Array.isArray(parsed.usualMeals)
            ? parsed.usualMeals.filter((u) => u && typeof u.name === "string"
              && Array.isArray(u.items)) : [],
          educationRead: b === 0 && Array.isArray(parsed.educationRead)
            ? parsed.educationRead.filter((x) => typeof x === "string") : [],
        });
        if (!res.ok) { setError(res.message); return; }
        imported += res.imported;
        skipped += res.skipped;
        lastMessage = res.message;
      }
      let settingsNote = "";
      const restoredSettingsValid = !!parsed.settings
        && ["breakfast", "lunch", "dinner", "snack"].every((m) => {
          const v = (parsed.settings?.coefficients as Record<string, unknown> | undefined)?.[m];
          return typeof v === "number" && Number.isFinite(v) && v > 0;
        })
        && [parsed.settings?.threshold, parsed.settings?.correctionDivisor,
          parsed.settings?.roundingStep].every(
          (v) => typeof v === "number" && Number.isFinite(v) && v > 0);
      if (restoreSettings && parsed.settings && !restoredSettingsValid) {
        settingsNote = " تنظیمات فایل پشتیبان کامل/درست نبود و برنگشت؛ تنظیمات فعلی ماند.";
      } else if (restoreSettings && parsed.settings) {
        const res = await api.updateSettings({
          settings: {
            ...parsed.settings,
            learning: {
              ...DEFAULT_LEARNING, ...(parsed.settings.learning ?? {}),
            },
            fatProtein: {
              ...DEFAULT_FAT_PROTEIN, ...(parsed.settings.fatProtein ?? {}),
            },
          },
          pin: props.pin, actor: "مدیر",
          reason: "بازیابی تنظیمات از فایل پشتیبان",
          doctorConfirmed: false,
          expectedSettingsUpdatedAt: props.settings.settingsUpdatedAt,
        });
        settingsNote = res.ok
          ? " تنظیمات فایل پشتیبان هم برگشت و در سابقه ثبت شد."
          : ` تنظیمات برنگشت: ${res.message}`;
      }
      props.setNotice((valid.length > 2000
        ? `${faNum(imported)} ثبت برگشت؛ ${faNum(skipped)} ثبت تکراری یا نامعتبر رد شد.`
        : lastMessage) + settingsNote);
      await props.invalidate();
    } catch { setError("بازیابی انجام نشد؛ فایل را بررسی کن."); }
    finally { setBusy(false); }
  }

  return (
    <Card>
      <h3 className="mb-2 text-lg font-bold">پشتیبان‌گیری و بازیابی دفتر</h3>
      <p className="mb-3">
        فایل پشتیبان همه ثبت‌های دفتر و تنظیمات را دارد و داده پزشکی است؛
        جای امن نگهش دار و برای کسی نفرست. بازیابی فقط ثبت‌های گمشده را
        برمی‌گرداند و هیچ ثبت موجودی را پاک یا عوض نمی‌کند. تنظیمات فقط
        اگر تیک پایین را بزنی برمی‌گردد و در سابقه تنظیمات ثبت می‌شود.
        ثبت‌هایی که اعتبارسنجی دوز را رد کنند «بازبینی‌نشده» علامت
        می‌خورند و در یادگیری و حساب دوز استفاده نمی‌شوند.
      </p>
      {error && <p role="alert" className="mb-2 font-bold text-[var(--danger)]">{error}</p>}
      <div className="space-y-3">
        <BigButton variant="soft" disabled={busy} ariaLabel="دانلود فایل پشتیبان دفتر"
          onClick={() => void downloadBackup()}>
          دانلود فایل پشتیبان
        </BigButton>
        <label className="flex items-center gap-3 font-bold">
          <input type="checkbox" aria-label="تنظیمات فایل پشتیبان هم برگردد"
            checked={restoreSettings}
            onChange={(e) => setRestoreSettings(e.target.checked)}
            className="h-6 w-6 shrink-0" />
          تنظیمات داخل فایل پشتیبان هم برگردد (دستور پزشک فعلی عوض می‌شود)
        </label>
        <label className="block">
          <span className="mb-2 block font-bold">بازیابی از فایل پشتیبان</span>
          <input aria-label="انتخاب فایل پشتیبان" type="file" accept="application/json"
            disabled={busy}
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) void restore(file);
              e.target.value = "";
            }}
            className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
        </label>
      </div>
    </Card>
  );
}

/* ---------- locked manager settings ---------- */

/* Manager learning panel: model state, episodes, suggestions with
   accept/reject, on/off + reset, and the optional AI analysis layer.
   Doctor settings are never changed here — accepting a suggestion only
   adds it to the doctor questions. */
function LearningSettingsCard(props: {
  draft: Settings; setDraft: (s: Settings) => void; entries: Entry[];
  pin: string; setNotice: (n: string) => void;
  invalidate: () => Promise<unknown>; setError: (e: string) => void;
}) {
  const { draft } = props;
  const learning = { ...DEFAULT_LEARNING, ...(draft.learning ?? {}) };
  const [analyzing, setAnalyzing] = useState(false);
  const [analysisStatus, setAnalysisStatus] = useState("");
  const learned = computeLearning(props.entries, {
    settings: { enabled: learning.enabled, resetAt: learning.resetAt },
    beforeIso: new Date().toISOString(),
    insulinDurationHours: draft.snackRule.insulinDurationHours,
    correctionDivisor: draft.correctionDivisor,
    coefficients: draft.coefficients,
    hypoThreshold: draft.hypoThreshold,
  });
  const visibleSuggestions = learned.suggestions.filter(
    (x) => !learning.dismissedSuggestionIds.includes(x.id));
  const mealFa: Record<string, string> = {
    breakfast: "صبحانه", lunch: "ناهار", dinner: "شام", snack: "میان‌وعده",
  };
  async function dismiss(id: string) {
    const next = [...learning.dismissedSuggestionIds, id];
    props.setDraft({ ...draft, learning: { ...learning, dismissedSuggestionIds: next } });
    try {
      await api.updateLearningState({ pin: props.pin, dismissedSuggestionIds: next });
      await props.invalidate();
    } catch { /* draft copy still holds it until settings save */ }
  }
  async function aiStatus(id: string, status: "accepted" | "rejected") {
    try {
      const res = await api.updateLearningState({
        pin: props.pin, aiSuggestion: { id, status },
      });
      props.setNotice(res.message);
      await props.invalidate();
    } catch { props.setError("ثبت تصمیم انجام نشد؛ اینترنت را بررسی کن."); }
  }
  return (
    <Card>
      <h3 className="mb-3 text-lg font-bold">یادگیری از پاسخ واقعی {childNameFa(draft)}</h3>
      <p className="mb-3">
        برنامه هر وعده و میان‌وعده را به اندازه‌گیری بعدی وصل می‌کند، خطای
        پیش‌بینی را می‌سنجد و فقط لایه میان‌وعده و برآورد اثر باقی‌مانده
        انسولین را محدود و تدریجی اصلاح می‌کند. ضریب اصلی، انسولین پایه و
        فرمول اصلاحی پزشک خودکار عوض نمی‌شود؛ برای آن‌ها فقط پیشنهاد
        ساخته می‌شود تا با دکتر تصمیم بگیرید. بدون اینترنت هم کار می‌کند.
      </p>
      <label className="mb-3 flex items-center gap-3 text-base font-bold">
        <input type="checkbox" aria-label="یادگیری فعال است"
          checked={learning.enabled}
          onChange={(e) => props.setDraft({
            ...draft, learning: { ...learning, enabled: e.target.checked },
          })}
          className="h-6 w-6 shrink-0" />
        یادگیری فعال است (فقط مشاهده و پیشنهاد)
      </label>
      <label className="mb-3 flex items-center gap-3 text-base font-bold">
        <input type="checkbox" aria-label="پزشک اعمال یادگیری روی دوز را تأیید کرده است"
          checked={learning.doctorConfirmed === true}
          onChange={(e) => props.setDraft({
            ...draft, learning: { ...learning, doctorConfirmed: e.target.checked },
          })}
          className="h-6 w-6 shrink-0" />
        پزشک تأیید کرده یادگیری می‌تواند دوز میان‌وعده را عوض کند
      </label>
      <label className="mb-3 flex items-center gap-3 text-base font-bold">
        <input type="checkbox" aria-label="اعمال یادگیری روی دوز میان‌وعده"
          disabled={!learning.enabled || learning.doctorConfirmed !== true}
          checked={learning.applyToDose === true}
          onChange={(e) => props.setDraft({
            ...draft, learning: { ...learning, applyToDose: e.target.checked },
          })}
          className="h-6 w-6 shrink-0" />
        اعمال یادگیری روی دوز میان‌وعده
      </label>
      <p className="mb-3 font-bold text-[var(--warn)]">
        {learning.applyToDose === true && learning.doctorConfirmed === true
          ? "هشدار: یادگیری الان دوز میان‌وعده را خودکار عوض می‌کند. این را فقط بعد از تأیید پزشک روشن نگه دار؛ تغییرش در سابقه تنظیمات ثبت می‌شود."
          : "یادگیری الان فقط پیشنهاد می‌دهد و دوز را خودکار عوض نمی‌کند؛ تا تأیید پزشک، اعمال روی دوز روشن نمی‌شود. اعمال روی دوز را فقط بعد از تأیید پزشک روشن کن."}
      </p>
      {learned.dataState === "insufficient" && (
        <p className="mb-3 font-bold">
          هنوز داده کم است ({faNum(learned.certainEpisodes)} مشاهده کامل)؛
          برنامه فقط مشاهده می‌کند و پیشنهاد قطعی نمی‌دهد. با ثبت وعده و
          تست دو ساعت بعد، یادگیری خودش کامل‌تر می‌شود؛ کار اضافه‌ای
          لازم نیست.
        </p>
      )}
      {learned.dataState === "building" && (
        <p className="mb-3 font-bold">
          داده در حال جمع‌شدن است ({faNum(learned.certainEpisodes)} مشاهده
          کامل)؛ پیشنهادها هنوز اولیه‌اند و فقط برای صحبت با دکترند.
        </p>
      )}
      <dl className="grid grid-cols-2 gap-2.5 text-base">
        <div><dt className="text-[var(--dim)]">اعتماد به اثر باقی‌مانده انسولین</dt>
          <dd className="font-bold">{faNum(Math.round(learned.iobTrust * 100))}٪</dd></div>
        <div><dt className="text-[var(--dim)]">مشاهده کامل / میان‌وعده کامل</dt>
          <dd className="font-bold">{faNum(learned.certainEpisodes)} / {faNum(learned.certainSnackEpisodes)}</dd></div>
        <div><dt className="text-[var(--dim)]">میانگین خطای پیش‌بینی</dt>
          <dd className="font-bold">{learned.meanAbsError !== null ? `${faNum(learned.meanAbsError)} واحد قند` : "هنوز داده کافی نیست"}</dd></div>
        <div><dt className="text-[var(--dim)]">اعتماد مدل</dt>
          <dd className="font-bold">{learned.confidence === "high" ? "بالا" : learned.confidence === "medium" ? "متوسط" : "هنوز کم"}</dd></div>
        <div><dt className="text-[var(--dim)]">سوگیری میان‌وعده / صبحانه / ناهار / شام</dt>
          <dd className="font-bold">
            {faNum(Math.round(learned.mealBias.snack))} / {faNum(Math.round(learned.mealBias.breakfast))} / {faNum(Math.round(learned.mealBias.lunch))} / {faNum(Math.round(learned.mealBias.dinner))}
          </dd></div>
        <div><dt className="text-[var(--dim)]">حساسیت اصلاحی مشاهده‌شده</dt>
          <dd className="font-bold">{faNum(learned.correctionSensitivity, 2)} (از {faNum(learned.correctionEpisodes)} وعده)</dd></div>
        <div><dt className="text-[var(--dim)]">اثر دیررس چربی/پروتئین (۳ تا ۵ ساعت)</dt>
          <dd className="font-bold">
            سوگیری {faNum(Math.round(learned.lateFatProteinBias))}؛
            {" "}{faNum(learned.lateEpisodes)} وعده با تست دیررس،
            {" "}{faNum(learned.lateHighCount)} بالا
          </dd></div>
        <div><dt className="text-[var(--dim)]">نتیجه پیشنهادهای عملی</dt>
          <dd className="font-bold">
            با انجام پیشنهاد: {faNum(learned.tipStats.withTip.episodes)} وعده
            {learned.tipStats.withTip.avgLateRise !== null
              ? `، میانگین بالا رفتن ${faNum(learned.tipStats.withTip.avgLateRise)}` : ""}
            {" — "}بدون پیشنهاد: {faNum(learned.tipStats.withoutTip.episodes)} وعده
            {learned.tipStats.withoutTip.avgLateRise !== null
              ? `، میانگین بالا رفتن ${faNum(learned.tipStats.withoutTip.avgLateRise)}` : ""}
          </dd></div>
        <div><dt className="text-[var(--dim)]">اثر فعالیت، بیماری</dt>
          <dd className="font-bold">
            {faNum(Math.round(learned.activityBias))}، {faNum(Math.round(learned.illnessBias))}
          </dd></div>
        <div><dt className="text-[var(--dim)]">بالا رفتن شب تا ناشتا</dt>
          <dd className="font-bold">
            {learned.morningRise.pairs > 0
              ? `${faNum(learned.morningRise.rises)} از ${faNum(learned.morningRise.pairs)} شب، میانگین ${faNum(learned.morningRise.avgRise ?? 0)}`
              : "هنوز تست شب و ناشتای جفت نیست"}
          </dd></div>
        <div><dt className="text-[var(--dim)]">افت قند ۱۴ روز اخیر</dt>
          <dd className="font-bold">{faNum(learned.hypoCount14d)} مورد</dd></div>
        <div><dt className="text-[var(--dim)]">نظم ساعت انسولین پایه</dt>
          <dd className="font-bold">
            {learned.basalTiming.count > 0
              ? `${faNum(learned.basalTiming.count)} تزریق${learned.basalTiming.spreadMinutes !== null ? `، اختلاف ساعت تا ${faNum(learned.basalTiming.spreadMinutes)} دقیقه` : ""}`
              : "ثبت نشده"}
          </dd></div>
        <div><dt className="text-[var(--dim)]">ناشتا / قبل خواب / شب (میانگین)</dt>
          <dd className="font-bold">
            {learned.fasting.mean !== null ? faNum(learned.fasting.mean) : "—"} / {learned.bedtime.mean !== null ? faNum(learned.bedtime.mean) : "—"} / {learned.night.mean !== null ? faNum(learned.night.mean) : "—"}
          </dd></div>
      </dl>
      <div className="mt-3 flex flex-wrap gap-2">
        <button type="button" aria-label="بازنشانی یادگیری"
          onClick={() => props.setDraft({
            ...draft,
            learning: { ...learning, resetAt: new Date().toISOString() },
          })}
          className="rounded-full bg-[var(--surface2)] px-5 py-2 font-bold border border-[var(--border)]">
          بازنشانی یادگیری از امروز
        </button>
        {learning.resetAt && (
          <span className="self-center text-sm font-bold text-[var(--dim)]">
            بازنشانی از {fmtDay(learning.resetAt)}؛ با ذخیره تنظیمات اعمال می‌شود.
          </span>
        )}
      </div>

      {visibleSuggestions.length > 0 && (
        <div className="mt-4">
          <p className="mb-2 font-bold">پیشنهادهای مدل برای صحبت با دکتر (خودکار اعمال نمی‌شود):</p>
          <ul className="space-y-3">
            {visibleSuggestions.map((x) => (
              <li key={x.id} className="border-t border-[var(--border)] pt-2">
                <p className="font-bold">{x.textFa}</p>
                <p className="text-sm text-[var(--dim)]">{x.evidenceFa}</p>
                <div className="mt-1 flex gap-2">
                  <button type="button" aria-label={`پذیرش پیشنهاد: ${x.textFa}`}
                    onClick={() => {
                      props.setDraft({
                        ...draft,
                        doctorQuestions: [draft.doctorQuestions, x.textFa]
                          .filter(Boolean).join("\n"),
                        learning: {
                          ...learning,
                          dismissedSuggestionIds: [...learning.dismissedSuggestionIds, x.id],
                        },
                      });
                      props.setNotice("به پرسش‌های دکتر اضافه شد؛ تنظیمات را با دلیل ذخیره کن تا بماند.");
                    }}
                    className="rounded-full bg-[var(--accent)] px-4 py-1 font-bold text-[var(--on-accent)]">
                    به پرسش دکتر اضافه کن
                  </button>
                  <button type="button" aria-label={`رد پیشنهاد: ${x.textFa}`}
                    onClick={() => void dismiss(x.id)}
                    className="rounded-full bg-[var(--surface2)] px-4 py-1 font-bold border border-[var(--border)]">
                    رد کن
                  </button>
                </div>
              </li>
            ))}
          </ul>
        </div>
      )}

      <details className="mt-4">
        <summary className="cursor-pointer font-bold">
          مشاهده‌های اخیر ({faNum(learned.episodes.length)})
        </summary>
        <ul className="mt-2 space-y-2 text-base">
          {[...learned.episodes].reverse().slice(0, 14).map((ep) => (
            <li key={String(ep.mealEntryId)} className="border-t border-[var(--border)] pt-2">
              <span className="font-bold">
                {fmtDay(ep.atIso)} {fmtTime(ep.atIso)} — {mealFa[ep.meal]}
              </span>
              {" "}قند {faNum(ep.startGlucose)}، {faNum(ep.carbsG, 1)} گرم کربوهیدرات،
              انسولین {faNum(ep.insulinGiven, 1)} واحد
              {ep.endGlucose !== null
                ? ` ← بعد از ${faNum(ep.endMinutes ?? 0)} دقیقه ${faNum(ep.endGlucose)} (پیش‌بینی ${faNum(ep.predictedEndGlucose ?? 0)}، خطا ${faNum(ep.residual ?? 0)})`
                : " ← اندازه‌گیری بعدی ندارد"}
              {ep.itemsFa ? ` — ${ep.itemsFa}` : ""}
              {!ep.certain && (
                <span className="font-bold text-[var(--warn)]">
                  {" "}نامطمئن: {ep.uncertainReasonFa} در یادگیری حساب نشد.
                </span>
              )}
              {(ep.activity || ep.illness) && (
                <span className="text-[var(--dim)]">
                  {" "}({ep.illness ? "بیماری" : "فعالیت"}؛ وزن یادگیری کم)
                </span>
              )}
            </li>
          ))}
          {learned.episodes.length === 0 && (
            <li>هنوز وعده‌ای با اندازه‌گیری بعدی ثبت نشده است.</li>
          )}
        </ul>
      </details>

      <div className="mt-5 border-t border-[var(--border)] pt-4">
        <p className="mb-2 font-bold">تحلیل الگو توسط پدرام (اختیاری)</p>
        <p className="mb-3 text-base text-[var(--dim)]">
          دکمه زیر درخواست تحلیل را روی سرور خانواده ثبت می‌کند. پدرام
          دفتر کامل را که از اول دارد بررسی می‌کند و نتیجه را همین‌جا
          می‌نویسد؛ تحلیل فوری نیست. پیشنهادها فقط برای صحبت با دکترند و
          بدون تأیید مدیر اعمال نمی‌شوند. بدون اینترنت هسته محلی کامل
          کار می‌کند.
        </p>
        <p className="mb-3 text-base text-[var(--dim)]">
          ارائه‌دهنده: پدرام (Muse). نیازی به ناشناس‌سازی نیست؛ همه
          اطلاعات دفتر نزد اوست. روشن‌کردن این گزینه یعنی رضایت مدیر به
          همین بررسی، و رضایت با تاریخش در سابقه تنظیمات ثبت می‌شود.
          {learning.aiConsentAt
            ? ` رضایت ثبت‌شده: ${fmtDay(learning.aiConsentAt)} ساعت ${fmtTime(learning.aiConsentAt)} تهران.`
            : ""}
        </p>
        <label className="mb-3 flex items-center gap-3 font-bold">
          <input type="checkbox" aria-label="رضایت تحلیل توسط پدرام و فعال‌سازی آن"
            checked={learning.aiEnabled}
            onChange={(e) => props.setDraft({
              ...draft,
              learning: {
                ...learning,
                aiEnabled: e.target.checked,
                aiConsentAt: e.target.checked
                  ? (learning.aiConsentAt ?? new Date().toISOString())
                  : learning.aiConsentAt,
              },
            })}
            className="h-6 w-6 shrink-0" />
          رضایت می‌دهم و تحلیل توسط پدرام فعال است (با ذخیره تنظیمات)
        </label>
        <BigButton variant="soft" disabled={analyzing}
          ariaLabel="درخواست تحلیل از پدرام"
          onClick={async () => {
            if (!learning.aiEnabled) {
              setAnalysisStatus("اول تیک رضایت بالا را بزن و تنظیمات را ذخیره کن، بعد درخواست بده.");
              return;
            }
            if (learning.aiPending) {
              /* The pending line below the button already says it;
                 repeating it as a status showed the same text twice. */
              setAnalysisStatus("");
              return;
            }
            setAnalyzing(true);
            setAnalysisStatus("در حال فرستادن درخواست به سرور…");
            try {
              const res = await api.analyzePatterns({ pin: props.pin });
              /* On success the pending line below (with date/time) is
                 the single message; status only carries failures. */
              setAnalysisStatus(res.ok ? "" : res.message);
              if (res.ok) await props.invalidate();
            } catch {
              setAnalysisStatus("درخواست ثبت نشد؛ به سرور وصل نشد. اینترنت را بررسی کن و دوباره بزن. هسته محلی همچنان کار می‌کند.");
            } finally { setAnalyzing(false); }
          }}>
          {analyzing ? "در حال ثبت درخواست…" : "درخواست تحلیل از پدرام"}
        </BigButton>
        {analysisStatus && (
          <p className="mt-3 text-lg font-bold" role="status">{analysisStatus}</p>
        )}
        {learning.aiPending && (
          <p className="mt-3 font-bold">
            درخواست تحلیل ثبت شد ({fmtDay(learning.aiPending.requestedAt)}{" "}
            ساعت {fmtTime(learning.aiPending.requestedAt)} تهران)؛ پدرام
            بررسی می‌کند و نتیجه همین‌جا می‌آید.
          </p>
        )}
        {learning.aiAnalysis && (
          <div className="mt-3">
            <p className="text-sm font-bold text-[var(--dim)]">
              آخرین تحلیل: {fmtDay(learning.aiAnalysis.atIso)} {fmtTime(learning.aiAnalysis.atIso)}
            </p>
            <p className="mt-1 whitespace-pre-wrap">{learning.aiAnalysis.summaryFa}</p>
            <ul className="mt-2 space-y-3">
              {learning.aiAnalysis.suggestions.map((x) => (
                <li key={x.id} className="border-t border-[var(--border)] pt-2">
                  <p className="font-bold">{x.textFa}</p>
                  <p className="text-sm text-[var(--dim)]">
                    وضعیت: {x.status === "accepted" ? "پذیرفته شد (برای صحبت با دکتر)" : x.status === "rejected" ? "رد شد" : "در انتظار تصمیم مدیر"}
                  </p>
                  {x.status === "pending" && (
                    <div className="mt-1 flex gap-2">
                      <button type="button" aria-label={`پذیرش پیشنهاد هوش مصنوعی: ${x.textFa}`}
                        onClick={() => void aiStatus(x.id, "accepted")}
                        className="rounded-full bg-[var(--accent)] px-4 py-1 font-bold text-[var(--on-accent)]">
                        بپذیر
                      </button>
                      <button type="button" aria-label={`رد پیشنهاد هوش مصنوعی: ${x.textFa}`}
                        onClick={() => void aiStatus(x.id, "rejected")}
                        className="rounded-full bg-[var(--surface2)] px-4 py-1 font-bold border border-[var(--border)]">
                        رد کن
                      </button>
                    </div>
                  )}
                </li>
              ))}
            </ul>
          </div>
        )}
      </div>
    </Card>
  );
}

/* Native alarm permission status, in simple Persian, with one button
   per missing permission and a one-minute test alarm. Shown inside the
   alarms card so the family never has to hunt through phone settings
   blind; battery guidance is step-by-step because Android gives apps
   no silent way to exempt themselves. */
function AlarmPermissionCard(props: {
  sound: boolean; vibrate: boolean;
  setNotice: (n: string) => void;
}) {
  const [notif, setNotif] = useState("unknown");
  const [exact, setExact] = useState("unknown");
  const refresh = async () => {
    setNotif(await nativeNotificationState());
    setExact(await nativeExactAlarmState());
  };
  useEffect(() => { void refresh(); }, []);
  if (!hasNativeAlarms()) return null;
  const line = (ok: boolean, okFa: string, badFa: string) => (
    <p className={`font-bold ${ok ? "" : "text-[var(--warn)]"}`}>
      {ok ? "✓ " : "✗ "}{ok ? okFa : badFa}
    </p>
  );
  return (
    <div className="mb-4 rounded-[var(--radius)] bg-[var(--surface2)] p-3">
      <p className="mb-2 font-bold">وضعیت آلارم روی این گوشی</p>
      <div className="space-y-1">
        {line(notif === "granted",
          "اجازه اعلان داده شده؛ آلارم با برنامه بسته هم می‌آید.",
          "اجازه اعلان داده نشده؛ آلارم با برنامه بسته نمی‌آید.")}
        {line(exact === "granted",
          "آلارم دقیق فعال است؛ سر وقت می‌آید.",
          "آلارم دقیق فعال نیست؛ ممکن است چند دقیقه دیر بیاید.")}
      </div>
      <div className="mt-3 space-y-2">
        {notif !== "granted" && (
          <BigButton variant="soft" ariaLabel="اجازه اعلان آلارم"
            onClick={async () => {
              const granted = await requestNativeAlarmPermission();
              props.setNotice(granted
                ? "اجازه اعلان داده شد."
                : "اجازه اعلان داده نشد؛ در تنظیمات گوشی، اعلان‌های این برنامه را روشن کن.");
              await refresh();
            }}>
            اجازه اعلان را بده
          </BigButton>
        )}
        {exact !== "granted" && (
          <BigButton variant="soft" ariaLabel="اجازه آلارم دقیق"
            onClick={async () => {
              await openNativeExactAlarmSettings();
              props.setNotice("در صفحه تنظیمات اندروید، «آلارم‌ها و یادآوری‌ها» را برای این برنامه روشن کن، بعد برگرد اینجا.");
            }}>
            اجازه آلارم دقیق (سر وقت)
          </BigButton>
        )}
        <BigButton variant="soft" ariaLabel="تست آلارم یک دقیقه دیگر"
          onClick={async () => {
            const ok = await scheduleNativeTestAlarm({
              sound: props.sound, vibrate: props.vibrate,
            });
            props.setNotice(ok
              ? "آلارم آزمایشی برای یک دقیقه دیگر تنظیم شد؛ برنامه را ببند و منتظر صدا و لرزش بمان."
              : "آلارم آزمایشی تنظیم نشد؛ اول اجازه اعلان را بده.");
            await refresh();
          }}>
          تست آلارم (یک دقیقه دیگر، با برنامه بسته)
        </BigButton>
      </div>
      <p className="mt-3 text-sm text-[var(--dim)]">
        برای اینکه گوشی برنامه را نخواباند: تنظیمات گوشی ← برنامه‌ها ←
        اپ دیابت کودک ← باتری ← «بدون محدودیت» را انتخاب کن. در حالت
        «مزاحم نشوید» هم اعلان این برنامه را مجاز کن تا آلارم شب و افت
        قند صدا بدهد.
      </p>
    </div>
  );
}

function SettingsView(props: {
  s: Settings; state: State; write: WriteFn;
  setNotice: (n: string) => void; invalidate: () => Promise<unknown>;
  fontScales: FontScales; saveFontScales: (f: FontScales) => void;
  entries: Entry[];
}) {
  const { s, state } = props;
  const [unlocked, setUnlocked] = useState(false);
  const [pin, setPin] = useState("");
  const [unlockBusy, setUnlockBusy] = useState(false);
  const [newPin, setNewPin] = useState("");
  const [managerConfirm, setManagerConfirm] = useState(false);
  const withDefaults = (x: Settings): Settings => syncNightSettings({
    ...x,
    childName: typeof x.childName === "string" ? x.childName : "",
    childBirthdateJalali: typeof x.childBirthdateJalali === "string" ? x.childBirthdateJalali : "",
    askContactName: typeof x.askContactName === "string" ? x.askContactName : "",
    /* Settings from before the fixed-coefficient tick: four equal
       coefficients open as one fixed coefficient; differing per-meal
       coefficients stay per-meal. */
    useFixedCoefficient: (typeof x.useFixedCoefficient === "boolean"
      ? x.useFixedCoefficient
      : x.coefficients.breakfast === x.coefficients.lunch
        && x.coefficients.lunch === x.coefficients.dinner
        && x.coefficients.dinner === x.coefficients.snack)
      /* Corrupt legacy shape: fixed tick with no fixed number and
         differing per-meal values opens per-meal, never hides them. */
      && !(!(typeof x.fixedCoefficient === "number" && x.fixedCoefficient > 0)
        && !(x.coefficients.breakfast === x.coefficients.lunch
          && x.coefficients.lunch === x.coefficients.dinner
          && x.coefficients.dinner === x.coefficients.snack)),
    fixedCoefficient: typeof x.fixedCoefficient === "number"
      && x.fixedCoefficient > 0
      ? x.fixedCoefficient
      : (x.coefficients.breakfast === x.coefficients.lunch
        && x.coefficients.lunch === x.coefficients.dinner
        && x.coefficients.dinner === x.coefficients.snack
        ? x.coefficients.breakfast : x.fixedCoefficient),
    snackRule: { ...DEFAULT_SNACK_RULE, ...(x.snackRule ?? {}) },
    fatProtein: { ...DEFAULT_FAT_PROTEIN, ...(x.fatProtein ?? {}) },
    learning: { ...DEFAULT_LEARNING, ...(x.learning ?? {}) },
    alarms: x.alarms ?? structuredClone(DEFAULT_ALARMS),
    ketonePersistenceMinutes: x.ketonePersistenceMinutes ?? 120,
    ketoneTestOnFirstHigh: x.ketoneTestOnFirstHigh ?? false,
    emergency: x.emergency ?? { doctorName: "", doctorPhone: "", parentPhone: "", hospital: "", notes: "" },
    supplies: {
      rapidPens: 0, basalPens: 0, strips: 0, needles: 0,
      lowStrips: 20, lowNeedles: 20, penOpenedDate: "", penExpiryDate: "",
      stripExpiryDate: "", countedAt: "",
      ...((x.supplies ?? {}) as Partial<Settings["supplies"]>),
    },
  }) as Settings;
  /* C17: unsaved settings draft survives leaving/re-entering the
     section (session only, tied to the base version it started from). */
  const [restoredDraft] = useState<{ draft: Settings; reason: string } | null>(() => {
    try {
      const raw = JSON.parse(
        sessionStorage.getItem(STORAGE_KEYS.settingsDraft) ?? "null") as
        { base: string | null; draft: Settings; reason: string } | null;
      if (raw && raw.base === s.settingsUpdatedAt && raw.draft) {
        return { draft: withDefaults(raw.draft), reason: raw.reason ?? "" };
      }
    } catch { /* no draft */ }
    return null;
  });
  const [draft, setDraftState] = useState<Settings>(
    () => restoredDraft?.draft ?? withDefaults(s));
  const [reason, setReason] = useState(restoredDraft?.reason ?? "");
  const [doctorConfirmed, setDoctorConfirmed] = useState(false);
  const [error, setError] = useState("");
  const [fieldErrors, setFieldErrors] = useState<SettingsFieldError[]>([]);
  const errorFor = (field: string) =>
    fieldErrors.find((e) => e.field === field)?.messageFa;
  const clearFieldError = (field: string) =>
    setFieldErrors((prev) => prev.filter((e) => e.field !== field));
  const [saving, setSaving] = useState(false);
  // Optimistic concurrency: remember which settings version this draft
  // started from. A refresh from the other phone must not silently
  // overwrite unsaved edits here, and saving over a newer version is
  // refused by the server instead of overwriting it.
  const draftDirtyRef = useRef(restoredDraft !== null);
  const baseUpdatedAtRef = useRef<string | null>(s.settingsUpdatedAt);
  const [settingsConflict, setSettingsConflict] = useState(false);
  const setDraft = (next: Settings) => {
    draftDirtyRef.current = true;
    setDraftState(next);
    try {
      sessionStorage.setItem(STORAGE_KEYS.settingsDraft, JSON.stringify({
        base: baseUpdatedAtRef.current, draft: next, reason,
      }));
    } catch { /* session storage unavailable */ }
  };
  useEffect(() => {
    if (!draftDirtyRef.current) return;
    try {
      sessionStorage.setItem(STORAGE_KEYS.settingsDraft, JSON.stringify({
        base: baseUpdatedAtRef.current, draft, reason,
      }));
    } catch { /* session storage unavailable */ }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [reason]);
  const clearSettingsDraft = () => {
    try { sessionStorage.removeItem(STORAGE_KEYS.settingsDraft); } catch { /* ignore */ }
  };

  useEffect(() => {
    if (!draftDirtyRef.current) {
      setDraftState(withDefaults(s));
      baseUpdatedAtRef.current = s.settingsUpdatedAt;
      setSettingsConflict(false);
    } else if (s.settingsUpdatedAt !== baseUpdatedAtRef.current) {
      setSettingsConflict(true);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [s]);

  if (!state.isOwner) {
    return (
      <div className="space-y-3">
        <h2 className="text-xl font-bold">دستور فعلی پزشک</h2>
        <Card>
          <p className="text-base leading-relaxed">
            انسولین پایه {faNum(s.basalUnits, 1)} واحد ساعت {faText(s.basalTime)}؛
            {" "}{coefficientSummaryFa(s)}.
          </p>
          <p className="mt-2 font-bold">تنظیمات فقط با حساب مدیر عوض می‌شود.</p>
        </Card>
      </div>
    );
  }

  if (!unlocked) {
    return (
      <div className="space-y-3 no-native-selection">
        <h2 className="text-xl font-bold">تنظیمات مدیر</h2>
        <Card tone="warn">
          <p className="font-bold">این بخش برای مدیر است.</p>
          <p>عددهای اینجا دستور پزشک است. بدون دستور پزشک ضریب، پایه یا مرز را عوض نکن.
            هر تغییر با دلیل و وضعیت تأیید پزشک در تاریخچه ثبت می‌شود و پاک نمی‌شود.</p>
        </Card>
        {state.pinSet ? (
          <>
            <NumberField label="رمز مدیر" password integer value={pin}
              onChange={(v) => { setPin(v); setError(""); }} />
            {error && <p role="alert" className="font-bold text-[var(--danger)]">{error}</p>}
            {unlockBusy && (
              <p role="status" className="font-bold">در حال بررسی رمز…</p>
            )}
            <BigButton disabled={unlockBusy} onClick={async () => {
              if (unlockBusy) return;
              setUnlockBusy(true);
              setError("");
              try {
                /* Paired mode verifies on the server and can hang
                   when it is unreachable: busy state + 8s timeout,
                   and every outcome is shown. Never unlock without
                   verification; local mode verifies on this phone. */
                const outcome = await verifyPinWithTimeout(
                  pin, (candidate) => api.verifyPin({ pin: candidate }));
                if (outcome.kind === "unlocked") {
                  setUnlocked(true); setError("");
                } else {
                  setError(outcome.messageFa);
                }
              } finally {
                setUnlockBusy(false);
              }
            }}>
              {unlockBusy ? "در حال بررسی رمز…" : "باز کن"}
            </BigButton>
          </>
        ) : (
          <>
            <label className="flex items-center gap-3 text-base font-bold">
              <input type="checkbox" aria-label="من مدیرم" checked={managerConfirm}
                onChange={(e) => setManagerConfirm(e.target.checked)} className="h-6 w-6 shrink-0" />
              من مدیرم و این عددها را با دستور پزشک عوض می‌کنم.
            </label>
            <p className="font-bold text-[var(--danger)]">
              رمز مدیر نداری و بدون آن تنظیمات پزشک ذخیره نمی‌شود. اول یک
              رمز حداقل ۶ رقمی بگذار؛ بعد وارد تنظیمات شو.
            </p>
            <NumberField label="رمز مدیر تازه (حداقل ۶ رقم، اجباری)" password integer value={newPin} onChange={setNewPin}
              hint="دفعه بعد برای باز کردن تنظیمات و تأییدهای مدیر لازم است. رمز را جایی امن نگه دار؛ بازیابی خودکار ندارد." />
            <BigButton disabled={!managerConfirm || newPin.trim().length < 6}
              onClick={async () => {
                if (newPin.trim().length < 6) { setError("رمز باید حداقل ۶ رقم باشد."); return; }
                const ok = await props.write("setPin", { pin: newPin.trim(), currentPin: "" });
                if (ok === "failed") { setError("رمز ذخیره نشد."); return; }
                setPin(newPin.trim());
                setUnlocked(true);
              }}>
              رمز را بگذار و وارد تنظیمات شو
            </BigButton>
            {error && <p role="alert" className="font-bold text-[var(--danger)]">{error}</p>}
          </>
        )}
      </div>
    );
  }

  const numField = (
    fieldId: string, label: string, value: number,
    onChange: (n: number) => void, hint?: string, integer?: boolean,
    onRestorePrevious?: () => void,
  ) => (
    <SettingsNumberField fieldId={fieldId} label={label} value={value}
      hint={hint} integer={integer} error={errorFor(fieldId)}
      onRestorePrevious={onRestorePrevious}
      onChange={(n) => { clearFieldError(fieldId); onChange(n); }} />
  );

  async function save() {
    /* Every problem is listed with its exact field, current value and
       correct range; the first bad field is scrolled into view and
       focused, and each one is marked red under its own input. */
    const errors = validateSettingsFields(draft);
    if (!reason.trim()) {
      errors.push({
        field: "reason", labelFa: "دلیل تغییر",
        messageFa: "«دلیل تغییر» خالی است؛ در یک جمله بنویس چرا این عددها عوض شدند، مثلاً «شروع اول» یا «دستور تازه پزشک».",
      });
    }
    if (errors.length > 0) {
      setFieldErrors(errors);
      setError(errors.length === 1
        ? "ذخیره نشد؛ یک مورد باید درست شود:"
        : `ذخیره نشد؛ ${faNum(errors.length)} مورد باید درست شود:`);
      const first = errors[0];
      if (first) {
        requestAnimationFrame(() => {
          const el = document.getElementById(`field-${first.field}`);
          el?.scrollIntoView({ behavior: "smooth", block: "center" });
          el?.focus({ preventScroll: true });
        });
      }
      return;
    }
    setFieldErrors([]);
    setSaving(true);
    try {
      /* Fixed mode: the one number applies to every meal. The server
         and offline store apply the same rule again on save. */
      const settingsToSave: Settings = draft.useFixedCoefficient
        ? {
          ...draft,
          coefficients: {
            breakfast: draft.fixedCoefficient, lunch: draft.fixedCoefficient,
            dinner: draft.fixedCoefficient, snack: draft.fixedCoefficient,
          },
        }
        : draft;
      const res = await api.updateSettings({
        settings: settingsToSave, pin, actor: "مدیر",
        reason: reason.trim(), doctorConfirmed,
        expectedSettingsUpdatedAt: baseUpdatedAtRef.current,
      });
      if (!res.ok) { setError(res.message); return; }
      props.setNotice(doctorConfirmed
        ? "تنظیمات ذخیره شد."
        : "تنظیمات ذخیره شد و با برچسب «بدون هماهنگی پزشک» در تاریخچه نشست.");
      setReason(""); setDoctorConfirmed(false); setError("");
      clearSettingsDraft();
      draftDirtyRef.current = false;
      setSettingsConflict(false);
      await props.invalidate();
    } catch {
      setError("ذخیره نشد؛ اینترنت را بررسی کن. تنظیمات آفلاین ذخیره نمی‌شود.");
    } finally { setSaving(false); }
  }

  return (
    <div className="space-y-3 no-native-selection">
      <h2 className="text-xl font-bold">تنظیمات مدیر</h2>
      {restoredDraft && draftDirtyRef.current && (
        <Card tone="warn">
          <p className="font-bold">
            تغییرهای ذخیره‌نشده قبلی برگشته‌اند و هنوز ذخیره نشده‌اند؛
            عددها را بررسی کن و با دلیل ذخیره کن، یا از دکمه زیر کنارشان بگذار.
          </p>
          <button type="button" aria-label="کنار گذاشتن تغییرهای ذخیره‌نشده تنظیمات"
            onClick={() => {
              draftDirtyRef.current = false;
              clearSettingsDraft();
              setDraftState(withDefaults(s));
              setReason("");
            }}
            className="mt-2 rounded-full bg-[var(--surface2)] px-4 py-2 font-bold border border-[var(--border)]">
            تغییرهای ذخیره‌نشده را کنار بگذار
          </button>
        </Card>
      )}
      <p className="text-sm text-[var(--dim)]">
        روی هر عدد بزنی، خودش پاک می‌شود تا عدد تازه را بنویسی؛ اگر چیزی
        ننویسی و به خانه دیگری بروی، عدد قبلی خودش برمی‌گردد.
      </p>
      {state.settingsCorrupt && (
        <Card tone="danger">
          {isLocalMode() && !s.settingsUpdatedAt ? (
            <>
              <p className="font-bold">هنوز دستور پزشک وارد نشده است.</p>
              <p>عددهای زیر پیش‌فرض‌اند، نه دستور پزشک. دستور پزشک را وارد کن و با دلیل ذخیره کن؛ بعد از آن محاسبه و آلارم روشن می‌شود.</p>
            </>
          ) : (
            <>
              <p className="font-bold">تنظیمات ذخیره‌شده خوانا نیست و محاسبه دوز قفل است.</p>
              <p>عددهای زیر پیش‌فرض‌اند، نه دستور پزشک. دستور واقعی پزشک را وارد و با دلیل ذخیره کن تا قفل باز شود. آلارم‌ها هم تا ذخیره دوباره تنظیمات خاموش‌اند.</p>
            </>
          )}
        </Card>
      )}
      {settingsConflict && (
        <Card tone="danger">
          <p className="text-base font-bold">تنظیمات روی گوشی دیگری عوض شده است.</p>
          <p className="mt-1">
            تغییرهای ذخیره‌نشده این صفحه نگه داشته شده و چیزی بازنویسی نشده.
            اول تنظیمات تازه را ببین؛ اگر خواستی همین تغییرها را روی آن اعمال کنی،
            بعد از دیدن عددهای تازه دوباره ذخیره کن.
          </p>
          <button type="button" aria-label="دیدن تنظیمات تازه و کنار گذاشتن تغییرهای این صفحه"
            onClick={() => {
              draftDirtyRef.current = false;
              clearSettingsDraft();
              setDraftState(withDefaults(s));
              baseUpdatedAtRef.current = s.settingsUpdatedAt;
              setSettingsConflict(false);
              setError("");
            }}
            className="mt-3 rounded-full bg-[var(--danger)] px-5 py-3 font-bold text-[var(--on-danger)]">
            تنظیمات تازه را نشان بده
          </button>
        </Card>
      )}
      {!draft.exactThresholdDoctorConfirmed && (
        <Card tone="warn">
          <p className="font-bold">مرز دقیق {faNum(draft.threshold)} نیازمند تأیید دکتر است.</p>
          <p>رفتار موقت فعلی در قند دقیقاً {faNum(draft.threshold)}: اصلاحی ندارد و گرد کردن رو به {draft.exactThresholdBehavior === "down" ? "پایین" : "بالا"}.
            بعد از پرسیدن از دکتر، رفتار و تیک تأیید را اینجا ثبت کن.</p>
        </Card>
      )}

      <Card>
        <h3 className="mb-3 text-lg font-bold">نام کودک</h3>
        <label className="block">
          <span className="mb-2 block text-base font-bold">نام کودک در همه متن‌ها و گزارش‌ها</span>
          <input {...FIELDS.updateSettings.settings.childName}
            id="field-childName" aria-label="نام کودک"
            aria-invalid={errorFor("childName") ? true : undefined}
            placeholder="خالی یعنی برنامه فقط «کودک» می‌گوید"
            value={draft.childName}
            onChange={(e) => {
              clearFieldError("childName");
              setDraft({ ...draft, childName: e.target.value });
            }}
            className={`w-full rounded-[var(--radius)] border-2 bg-[var(--surface)] px-4 py-3 text-center text-xl font-bold ${errorFor("childName") ? "border-[var(--danger)] bg-[var(--danger-soft)]" : "border-[var(--border)]"}`} />
          {errorFor("childName") && (
            <span role="alert" className="mt-2 block font-bold text-[var(--danger)]">
              {errorFor("childName")}
            </span>
          )}
        </label>
        <p className="mt-2 text-sm text-[var(--dim)]">
          این نام داخل برنامه ثابت نیست؛ هر وقت عوضش کنی و تنظیمات را ذخیره
          کنی، آموزش، کارت اضطراری، غذا و گزارش‌ها همان نام تازه را نشان می‌دهند.
        </p>
        <div className="mt-4">
          <span className="mb-2 block text-base font-bold">تاریخ تولد (شمسی)</span>
          {(() => {
            const parts = (draft.childBirthdateJalali || "").split("-");
            const setPart = (idx: number, v: string) => {
              const next = [parts[0] ?? "", parts[1] ?? "", parts[2] ?? ""];
              next[idx] = v.replace(/[^0-9۰-۹]/g, "")
                .replace(/[۰-۹]/g, (d) => String("۰۱۲۳۴۵۶۷۸۹".indexOf(d)));
              const joined = next.every((x) => x === "")
                ? "" : next.map((x, i) => i === 0 ? x : x.padStart(2, "0")).join("-");
              clearFieldError("childBirthdateJalali");
              setDraft({ ...draft, childBirthdateJalali: joined });
            };
            const birth = parseJalali(draft.childBirthdateJalali);
            const age = ageFa(draft.childBirthdateJalali, new Date());
            const band = ageBandFa(draft.childBirthdateJalali, new Date());
            const cls = "w-full rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-3 py-3 text-center text-xl font-bold";
            return (
              <>
                <div className="grid grid-cols-3 gap-2.5" dir="rtl">
                  <label className="block">
                    <span className="mb-1 block text-sm font-bold">روز</span>
                    <input id="field-childBirthdateJalali" aria-label="روز تولد"
                      inputMode="numeric" placeholder="۲۸"
                      value={parts[2] ? faText(String(Number(parts[2]))) : ""}
                      onChange={(e) => setPart(2, e.target.value)} className={cls} />
                  </label>
                  <label className="block">
                    <span className="mb-1 block text-sm font-bold">ماه</span>
                    <FaSelect label="ماه تولد" placeholder="ماه"
                      value={parts[1] ? String(Number(parts[1])) : ""}
                      options={JALALI_MONTHS_FA.map((m, i) => ({
                        value: String(i + 1), label: m,
                      }))}
                      onChange={(v) => setPart(1, v)} />
                  </label>
                  <label className="block">
                    <span className="mb-1 block text-sm font-bold">سال</span>
                    <input aria-label="سال تولد" inputMode="numeric" placeholder="۱۳۹۳"
                      value={parts[0] ? faText(parts[0]) : ""}
                      onChange={(e) => setPart(0, e.target.value)} className={cls} />
                  </label>
                </div>
                {birth && age ? (
                  <p className="mt-2 text-lg font-bold">
                    سن {childNameFa(draft)}: {age}
                    {band ? ` (${band})` : ""} — سن خودش از تاریخ تولد حساب می‌شود.
                  </p>
                ) : draft.childBirthdateJalali ? (
                  <p role="alert" className="mt-2 font-bold text-[var(--danger)]">
                    این تاریخ درست نیست؛ روز و ماه و سال را چک کن.
                  </p>
                ) : (
                  <p className="mt-2 text-sm text-[var(--dim)]">
                    تاریخ تولد را وارد کن تا سن در گزارش‌ها و راهنماها خودش حساب شود.
                  </p>
                )}
                {errorFor("childBirthdateJalali") && (
                  <span role="alert" className="mt-2 block font-bold text-[var(--danger)]">
                    {errorFor("childBirthdateJalali")}
                  </span>
                )}
              </>
            );
          })()}
        </div>
      </Card>

      <Card>
        <h3 className="mb-3 text-lg font-bold">انسولین پایه</h3>
        <div className="grid grid-cols-2 gap-2.5">
          {numField("basalUnits", "مقدار پایه (واحد)", draft.basalUnits,
            (n) => setDraft({ ...draft, basalUnits: n }))}
          <label className="block">
            <span className="mb-2 block text-base font-bold">ساعت پایه (تهران)</span>
            <TimePickerFa id="field-basalTime" label="ساعت انسولین پایه" value={draft.basalTime} onChange={(v) => { clearFieldError("basalTime"); setDraft({ ...draft, basalTime: v }); }} />
            {errorFor("basalTime") && (
              <span role="alert" className="mt-2 block font-bold text-[var(--danger)]">
                {errorFor("basalTime")}
              </span>
            )}
          </label>
        </div>
      </Card>

      <Card>
        <h3 className="mb-3 text-lg font-bold">ضریب غذا و اصلاحی</h3>
        {/* One fixed coefficient for every meal while the doctor's order
            is a single number; untick when the doctor gives a separate
            coefficient per meal. */}
        <label className="mb-3 flex items-center gap-3 text-base font-bold">
          <input type="checkbox" aria-label="ضریب ثابت برای همه وعده‌ها"
            checked={draft.useFixedCoefficient}
            onChange={(e) => {
              setFieldErrors([]);
              setDraft(e.target.checked
                ? {
                  ...draft, useFixedCoefficient: true,
                  fixedCoefficient: draft.coefficients.breakfast > 0
                    ? draft.coefficients.breakfast : draft.fixedCoefficient,
                }
                : { ...draft, useFixedCoefficient: false });
            }}
            className="h-6 w-6 shrink-0" />
          ضریب ثابت برای همه وعده‌ها
        </label>
        <div className="grid grid-cols-2 gap-2.5">
          {draft.useFixedCoefficient ? (
            <div className="col-span-2">
              {numField("fixedCoefficient", "ضریب ثابت همه وعده‌ها",
                draft.fixedCoefficient,
                (n) => setDraft({ ...draft, fixedCoefficient: n }),
                "همین یک عدد برای صبحانه، ناهار، شام و میان‌وعده حساب می‌شود؛ مثلاً ۱٫۲. اگر دکتر بعداً برای هر وعده ضریب جدا داد، تیک بالا را بردار.")}
            </div>
          ) : (
            <>
              {numField("coefficient-breakfast", "ضریب صبحانه", draft.coefficients.breakfast,
                (n) => setDraft({ ...draft, coefficients: { ...draft.coefficients, breakfast: n } }))}
              {numField("coefficient-lunch", "ضریب ناهار", draft.coefficients.lunch,
                (n) => setDraft({ ...draft, coefficients: { ...draft.coefficients, lunch: n } }))}
              {numField("coefficient-dinner", "ضریب شام", draft.coefficients.dinner,
                (n) => setDraft({ ...draft, coefficients: { ...draft.coefficients, dinner: n } }))}
              {numField("coefficient-snack", "ضریب میان‌وعده", draft.coefficients.snack,
                (n) => setDraft({ ...draft, coefficients: { ...draft.coefficients, snack: n } }))}
            </>
          )}
          {numField("threshold", "مرز اصلاحی", draft.threshold,
            (n) => setDraft({ ...draft, threshold: n }),
            "اصلاحی و گرد کردن بالای این عدد است.")}
          {numField("correctionDivisor", "مخرج فرمول اصلاحی", draft.correctionDivisor,
            (n) => setDraft({ ...draft, correctionDivisor: n }),
            "فرمول: (قند − مرز) ÷ مخرج × ضریب")}
          {numField("correctionCoefficient", "ضریب اصلاحی جدا", draft.correctionCoefficient ?? 0,
            (n) => setDraft({ ...draft, correctionCoefficient: n === 0 ? null : n }),
            "۰ یعنی همان ضریب غذا.")}
        </div>
        <div className="mt-4">
          <p className="mb-2 font-bold">کمترین گام قلم انسولین سریع</p>
          <p className="mb-2 text-[var(--dim)]">
            قلم فعلی فقط واحد کامل می‌زند؛ پیش‌فرض ۱ واحد است. همه دوزها با
            همین گام گرد می‌شوند و عدد غیرقابل تنظیم روی قلم پیشنهاد نمی‌شود.
          </p>
          <div className="flex flex-wrap gap-2">
            {[1, 0.5, 0.1].map((step) => (
              <Chip key={step} label={`${faNum(step, 1)} واحد`}
                active={draft.roundingStep === step}
                onClick={() => setDraft({ ...draft, roundingStep: step })} />
            ))}
          </div>
          <p className="mb-2 mt-4 font-bold">کمترین گام قلم انسولین پایه</p>
          <div className="flex flex-wrap gap-2">
            {[1, 0.5, 0.1].map((step) => (
              <Chip key={step} label={`${faNum(step, 1)} واحد`}
                active={(draft.penStepBasal ?? 1) === step}
                onClick={() => setDraft({ ...draft, penStepBasal: step })} />
            ))}
          </div>
        </div>
        <div className="mt-4">
          <p className="mb-2 font-bold">در قند دقیقاً {faNum(draft.threshold)} گرد کردن چطور باشد؟</p>
          <div className="flex gap-2">
            <Chip label="رو به پایین" active={draft.exactThresholdBehavior === "down"}
              onClick={() => setDraft({ ...draft, exactThresholdBehavior: "down" })} />
            {draft.exactThresholdDoctorConfirmed ? (
              <Chip label="رو به بالا" active={draft.exactThresholdBehavior === "up"}
                onClick={() => setDraft({ ...draft, exactThresholdBehavior: "up" })} />
            ) : (
              <span className="self-center text-sm font-bold text-[var(--dim)]">
                رو به بالا فقط بعد از تأیید دکتر؛ تا آن وقت رو به پایین است.
              </span>
            )}
          </div>
          <label className="mt-3 flex items-center gap-3 font-bold">
            <input type="checkbox" aria-label="مرز دقیق را دکتر تأیید کرده"
              checked={draft.exactThresholdDoctorConfirmed}
              onChange={(e) => setDraft({ ...draft, exactThresholdDoctorConfirmed: e.target.checked })}
              className="h-6 w-6 shrink-0" />
            مرز دقیق {faNum(draft.threshold)} را دکتر تأیید کرده است
          </label>
        </div>
      </Card>

      <Card>
        <h3 className="mb-3 text-lg font-bold">قاعده میان‌وعده (نیازمند تأیید پزشک)</h3>
        <p className="mb-3">
          میان‌وعده کوچک با قند در بازه و انسولین قبلیِ هنوز فعال، بدون
          انسولین جدا ثبت می‌شود و برنامه روشن می‌گوید «نزن، لازم نیست».
          انسولین فعال با مدل درجه‌دو تخمین زده می‌شود؛ این قاعده هنوز
          تأیید دکتر نشده و باید در ویزیت بعدی پرسیده شود. تا آن وقت
          عددها را محافظه‌کارانه نگه دار.
        </p>
        <p className="mb-3 text-sm text-[var(--dim)]">
          مبنای عمومی عددها: راهنمای NHS کودکان برای میان‌وعده (تا حدود
          ۱۵ گرم کربوهیدرات؛ بیشتر از آن پوشش انسولین می‌خواهد)، آموزش
          ISPAD (توجه به انسولین فعال و فعالیت) و ADA Standards of Care
          ۲۰۲۶ کودکان. این‌ها آستانه عمومی‌اند، نه نسخه {childNameFa(draft)}؛ مدت اثر
          انسولین سریع ۳ تا ۵ ساعت است و عدد دقیقش را دکتر مشخص می‌کند.
        </p>
        <label className="mb-3 flex items-center gap-3 text-base font-bold">
          <input type="checkbox" aria-label="قاعده میان‌وعده فعال است"
            checked={draft.snackRule.enabled}
            onChange={(e) => setDraft({
              ...draft, snackRule: { ...draft.snackRule, enabled: e.target.checked },
            })}
            className="h-6 w-6 shrink-0" />
          قاعده میان‌وعده فعال است
        </label>
        <div className="grid grid-cols-2 gap-2.5">
          {numField("snackMaxFoodUnits", "حداکثر واحد غذا", draft.snackRule.maxFoodUnits,
            (n) => setDraft({ ...draft, snackRule: { ...draft.snackRule, maxFoodUnits: n } }))}
          {numField("snackInsulinDurationHours", "مدت اثر انسولین (ساعت)", draft.snackRule.insulinDurationHours,
            (n) => setDraft({ ...draft, snackRule: { ...draft.snackRule, insulinDurationHours: n } }))}
          {numField("snackGlucoseMin", "کمترین قند میان‌وعده", draft.snackRule.glucoseMin,
            (n) => setDraft({ ...draft, snackRule: { ...draft.snackRule, glucoseMin: n } }))}
          {numField("snackGlucoseMax", "بیشترین قند میان‌وعده", draft.snackRule.glucoseMax,
            (n) => setDraft({ ...draft, snackRule: { ...draft.snackRule, glucoseMax: n } }))}
          {numField("snackMinMinutes", "کمترین فاصله از تزریق (دقیقه)", draft.snackRule.minMinutesSinceRapid,
            (n) => setDraft({
              ...draft,
              snackRule: { ...draft.snackRule, minMinutesSinceRapid: n },
            }), undefined, true)}
        </div>
        <p className="mb-2 mt-4 font-bold">انسولین فعال چطور حساب شود؟</p>
        <div className="flex flex-wrap gap-2">
          <Chip label="فقط اگر حساب خام را پوشش می‌دهد، صفر"
            active={draft.snackRule.mode === "cover"}
            onClick={() => setDraft({
              ...draft, snackRule: { ...draft.snackRule, mode: "cover" },
            })} />
          <Chip label="از حساب خام کم شود"
            active={draft.snackRule.mode === "subtract"}
            onClick={() => setDraft({
              ...draft, snackRule: { ...draft.snackRule, mode: "subtract" },
            })} />
        </div>
        <label className="mt-4 flex items-center gap-3 font-bold">
          <input type="checkbox" aria-label="دکتر قاعده میان‌وعده را تأیید کرده"
            checked={draft.snackRule.doctorConfirmed}
            onChange={(e) => setDraft({
              ...draft, snackRule: { ...draft.snackRule, doctorConfirmed: e.target.checked },
            })}
            className="h-6 w-6 shrink-0" />
          دکتر این قاعده را تأیید کرده است
        </label>
        {!draft.snackRule.doctorConfirmed && (
          <p className="mt-2 font-bold text-[var(--warn)]">
            هنوز تأیید دکتر نشده؛ پس این قاعده دوز را کم نمی‌کند و فرمول دکتر حساب می‌شود. در ویزیت از دکتر بپرسید: میان‌وعده تا چند
            واحد غذا، در چه بازه قندی و با چه فاصله‌ای از تزریق قبلی
            بدون انسولین جدا باشد؟
          </p>
        )}
      </Card>

      <Card>
        <h3 className="mb-3 text-lg font-bold">اثر دیررس چربی و پروتئین</h3>
        <p className="mb-3">
          غذای پرچرب/پرپروتئین قند را دیرتر و طولانی‌تر بالا می‌برد.
          پیش‌فرض فقط اطلاع‌رسانی، پیشنهاد عملی، آلارم اندازه‌گیری دیررس
          و گزارش است؛ دوز خودکار اضافه نمی‌شود. دوز اضافه فقط با تنظیم
          صریح مدیر و تأیید پزشک فعال می‌شود.
        </p>
        {(() => {
          const fp = { ...DEFAULT_FAT_PROTEIN, ...(draft.fatProtein ?? {}) };
          const setFp = (patch: Partial<FatProteinSettings>) =>
            setDraft({ ...draft, fatProtein: { ...fp, ...patch } });
          return (
            <>
              <label className="mb-3 flex items-center gap-3 text-base font-bold">
                <input type="checkbox" aria-label="اطلاع‌رسانی اثر دیررس چربی و پروتئین فعال است"
                  checked={fp.enabled}
                  onChange={(e) => setFp({ enabled: e.target.checked })}
                  className="h-6 w-6 shrink-0" />
                اطلاع‌رسانی و پیشنهاد عملی اثر دیررس فعال است
              </label>
              <label className="mb-3 flex items-center gap-3 text-base font-bold">
                <input type="checkbox" aria-label="آلارم اندازه‌گیری دیررس فعال است"
                  checked={fp.lateCheckEnabled}
                  onChange={(e) => setFp({ lateCheckEnabled: e.target.checked })}
                  className="h-6 w-6 shrink-0" />
                آلارم اندازه‌گیری دیررس بعد غذای پرچرب
              </label>
              <div className="grid grid-cols-2 gap-2.5">
                {numField("fatLateCheckMinutes", "دقیقه تا اندازه‌گیری دیررس (۱۸۰ تا ۳۰۰)", fp.lateCheckMinutes,
                  (n) => setFp({ lateCheckMinutes: n }), undefined, true)}
                {numField("fatExtraInsulinUnits", "انسولین اضافه اثر دیررس (واحد)", fp.extraInsulinUnits,
                  (n) => setFp({ extraInsulinUnits: n }))}
              </div>
              <label className="mt-3 flex items-center gap-3 font-bold">
                <input type="checkbox" aria-label="دوز اضافه اثر دیررس فعال است"
                  checked={fp.doseAdjustmentEnabled}
                  onChange={(e) => setFp({ doseAdjustmentEnabled: e.target.checked })}
                  className="h-6 w-6 shrink-0" />
                دوز اضافه برای غذای پرچرب فعال شود
              </label>
              <label className="mt-3 flex items-center gap-3 font-bold">
                <input type="checkbox" aria-label="دکتر دوز اضافه اثر دیررس را تأیید کرده"
                  checked={fp.doctorConfirmed}
                  onChange={(e) => setFp({ doctorConfirmed: e.target.checked })}
                  className="h-6 w-6 shrink-0" />
                دکتر این دوز اضافه را تأیید کرده است
              </label>
              {fp.doseAdjustmentEnabled && !fp.doctorConfirmed && (
                <p className="mt-2 font-bold text-[var(--warn)]">
                  بدون تأیید پزشک، دوز اضافه اعمال نمی‌شود؛ فقط اطلاع‌رسانی و آلارم می‌ماند.
                </p>
              )}
            </>
          );
        })()}
      </Card>

      <LearningSettingsCard
        draft={draft} setDraft={setDraft} entries={props.entries}
        pin={pin} setNotice={props.setNotice} invalidate={props.invalidate}
        setError={setError}
      />

      <Card>
        <h3 className="mb-3 text-lg font-bold">افت قند و هشدارها</h3>
        <div className="grid grid-cols-2 gap-2.5">
          {numField("hypoThreshold", "حد افت قند", draft.hypoThreshold,
            (n) => setDraft({ ...draft, hypoThreshold: n }))}
          {numField("hypoMinutes", "دقیقه تا تست دوباره افت", draft.hypoMinutes,
            (n) => setDraft({ ...draft, hypoMinutes: n }), undefined, true)}
          {numField("duplicateHours", "بازه هشدار دوز تکراری (ساعت)", draft.duplicateHours,
            (n) => setDraft({ ...draft, duplicateHours: n }))}
          {numField("twoHourMinutes", "دقیقه تا تست دو ساعت بعد غذا", draft.twoHourMinutes,
            (n) => setDraft({ ...draft, twoHourMinutes: n }), undefined, true)}
        </div>
        <div className="mt-4 grid grid-cols-2 gap-2.5">
          {numField("ketoneThreshold", "آستانه هشدار کتون (قند)", draft.ketoneThreshold,
            (n) => setDraft({ ...draft, ketoneThreshold: n }),
            "یک قند بالای تنها هشدار کتون نیست؛ اگر تا مدت ماندگاری پایین نیامد، کتون تست می‌شود. نیازمند تأیید پزشک.")}
          {numField("ketonePersistenceMinutes", "دقیقه ماندگاری قند بالا برای تست کتون", draft.ketonePersistenceMinutes ?? 120,
            (n) => setDraft({ ...draft, ketonePersistenceMinutes: n }),
            "پیش‌فرض ۱۲۰ دقیقه (۲ ساعت)؛ بازبینی قند در همین زمان یادآوری می‌شود.", true)}
          <label className="block">
            <span className="mb-2 block text-base font-bold">اسم در پیام «از … بپرس»</span>
            <input {...FIELDS.updateSettings.settings.askContactName}
              id="field-askContactName"
              aria-label="اسم مخاطب در پیام از بپرس" value={draft.askContactName}
              aria-invalid={errorFor("askContactName") ? true : undefined}
              onChange={(e) => {
                clearFieldError("askContactName");
                setDraft({ ...draft, askContactName: e.target.value });
              }}
              className={`w-full rounded-[var(--radius)] border-2 bg-[var(--surface)] px-4 py-3 text-center text-xl font-bold ${errorFor("askContactName") ? "border-[var(--danger)] bg-[var(--danger-soft)]" : "border-[var(--border)]"}`} />
            {errorFor("askContactName") && (
              <span role="alert" className="mt-2 block font-bold text-[var(--danger)]">
                {errorFor("askContactName")}
              </span>
            )}
          </label>
        </div>
        <label className="mt-3 flex items-center gap-3 font-bold">
          <input type="checkbox" aria-label="آستانه کتون را دکتر تأیید کرده"
            checked={draft.ketoneDoctorConfirmed}
            onChange={(e) => setDraft({ ...draft, ketoneDoctorConfirmed: e.target.checked })}
            className="h-6 w-6 shrink-0" />
          آستانه کتون {faNum(draft.ketoneThreshold)} را دکتر تأیید کرده است
        </label>
        {!draft.ketoneDoctorConfirmed && (
          <p className="mt-2 font-bold text-[var(--warn)]">
            آستانه کتون هنوز تأیید دکتر نشده؛ در ویزیت بعدی بپرسید از چه قندی
            کتون بررسی شود و چه نتیجه‌ای یعنی تماس فوری.
          </p>
        )}
        <label className="mt-3 flex items-center gap-3 font-bold">
          <input type="checkbox" aria-label="دکتر گفته در همان قند بالای اول کتون تست شود"
            checked={draft.ketoneTestOnFirstHigh ?? false}
            onChange={(e) => setDraft({ ...draft, ketoneTestOnFirstHigh: e.target.checked })}
            className="h-6 w-6 shrink-0" />
          دکتر گفته در همان قند بالای اول کتون تست شود (بدون صبر برای بازبینی)
        </label>
        {(() => {
          const birth = parseJalali(draft.childBirthdateJalali);
          const age = birth ? ageFromJalali(birth, new Date()) : null;
          const note = ketoneAgeNoteFa(age ? age.years + age.months / 12 : null);
          return note ? <p className="mt-2 text-[var(--dim)]">{note}</p> : null;
        })()}
        <label className="mt-3 block">
          <span className="mb-2 block font-bold">متن درمان افت (برنامه پزشک)</span>
          <textarea id="field-hypoTreatment" {...FIELDS.updateSettings.settings.hypoTreatment} aria-label="متن درمان افت قند" value={draft.hypoTreatment} rows={2}
            onChange={(e) => setDraft({ ...draft, hypoTreatment: e.target.value })}
            className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
        </label>
        <div className="mt-3 grid grid-cols-2 gap-2.5">
          <label className="block"><span className="mb-2 block font-bold">وزن کودک (کیلو، برای درمان افت)</span>
            <input aria-label="وزن کودک" inputMode="decimal" value={draft.childWeightKg ?? ""}
              onChange={(e) => setDraft({ ...draft, childWeightKg: parseNumInput(e.target.value) })}
              className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3 text-center text-lg font-bold" /></label>
          <label className="block"><span className="mb-2 block font-bold">انقضای گلوکاگون</span>
            <JalaliDatePickerFa label="انقضای گلوکاگون" value={draft.glucagonExpiryDate} onChange={(v) => setDraft({ ...draft, glucagonExpiryDate: v })} /></label>
        </div>
        {([["glucagonDoseFa","دوز گلوکاگون طبق پزشک"],["sickDayPlanFa","برنامه روز بیماری پزشک"],["exercisePlanFa","برنامه ورزش پزشک"],["bedtimePlanFa","برنامه قبل خواب پزشک"]] as const).map(([key,label]) => (
          <label key={key} className="mt-3 block"><span className="mb-2 block font-bold">{label} (خالی = استاندارد عمومی)</span>
            <textarea aria-label={label} value={draft[key]} rows={2}
              onChange={(e) => setDraft({ ...draft, [key]: e.target.value })}
              className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" /></label>
        ))}
      </Card>

      <Card>
        <h3 className="mb-3 text-lg font-bold">یادآوری‌ها و زمان تست‌ها</h3>
        <p className="mb-3 font-bold text-[var(--warn)]">
          {hasNativeAlarms()
            ? "در نسخه اندروید، آلارم‌ها با اعلان گوشی تنظیم می‌شوند و با اپ بسته هم می‌آیند؛ اجازه اعلان و آلارم دقیق را در تنظیمات گوشی روشن نگه دار."
            : "در نسخه وب، آلارم وقتی اپ باز است می‌آید؛ با اپ بسته صدایی نمی‌آید. برای آلارم با اپ بسته، نسخه اندروید را نصب کن."}
        </p>
        <div className="grid grid-cols-2 gap-2.5">
          <label className="block">
            <span className="mb-2 block font-bold">ساعت تست قبل خواب (تهران)</span>
            <TimePickerFa label="ساعت تست قبل خواب" value={draft.bedtimeTime} onChange={(v) => setDraft({ ...draft, bedtimeTime: v })} />
          </label>
          <label className="block">
            <span className="mb-2 block font-bold">ساعت تست شب (تهران)</span>
            <TimePickerFa label="ساعت تست شب" value={draft.nightCheckTime} onChange={(v) => setDraft(withNightCheckTime(draft, v) as Settings)} />
          </label>
        </div>
        <div className="mt-3 space-y-2">
          {([
            ["basal", "یادآوری انسولین پایه"],
            ["beforeMeal", "یادآوری قند قبل غذا"],
            ["twoHour", "یادآوری تست دو ساعت بعد غذا"],
            ["bedtime", "یادآوری تست قبل خواب"],
          ] as const).map(([key, label]) => (
            <label key={key} className="flex items-center gap-3 font-bold">
              <input type="checkbox" aria-label={label} checked={draft.reminders[key]}
                onChange={(e) => setDraft({
                  ...draft, reminders: { ...draft.reminders, [key]: e.target.checked },
                })}
                className="h-6 w-6 shrink-0" />
              {label}
            </label>
          ))}
          <label className="flex items-center gap-3 font-bold">
            <input type="checkbox" aria-label="چک شب طبق برنامه پزشک فعال است"
              checked={draft.nightCheckEnabled}
              onChange={(e) => setDraft(withNightCheck(draft, e.target.checked) as Settings)}
              className="h-6 w-6 shrink-0" />
            چک شب طبق برنامه پزشک فعال است (یادآوری و آلارم شب با همین تیک روشن و خاموش می‌شوند؛ ساعت آلارم همان ساعت تست شب است)
          </label>
          <p className="font-bold text-[var(--dim)]">{nightStatusFa(draft)}</p>
        </div>
        <label className="mt-3 block">
          <span className="mb-2 block font-bold">پرسش‌های خانواده از دکتر</span>
          <textarea {...FIELDS.updateSettings.settings.doctorQuestions} aria-label="پرسش‌های خانواده از دکتر" value={draft.doctorQuestions} rows={3}
            onChange={(e) => setDraft({ ...draft, doctorQuestions: e.target.value })}
            className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
        </label>
      </Card>

      <Card tone="warn">
        <h3 className="mb-3 text-lg font-bold">ثبت تغییر</h3>
        <label className="block">
          <span className="mb-2 block font-bold">دلیل تغییر چیست؟</span>
          <input {...FIELDS.updateSettings.reason} id="field-reason"
            aria-label="دلیل تغییر تنظیمات" value={reason}
            aria-invalid={errorFor("reason") ? true : undefined}
            onChange={(e) => { clearFieldError("reason"); setReason(e.target.value); }}
            className={`w-full rounded-[var(--radius)] border-2 bg-[var(--surface)] px-4 py-3 ${errorFor("reason") ? "border-[var(--danger)] bg-[var(--danger-soft)]" : "border-[var(--border)]"}`} />
          {errorFor("reason") && (
            <span role="alert" className="mt-2 block font-bold text-[var(--danger)]">
              {errorFor("reason")}
            </span>
          )}
        </label>
        <label className="mt-3 flex items-center gap-3 text-base font-bold">
          <input type="checkbox" aria-label="این تغییر را پزشک گفته است" checked={doctorConfirmed}
            onChange={(e) => setDoctorConfirmed(e.target.checked)} className="h-6 w-6 shrink-0" />
          این تغییر را پزشک گفته است
        </label>
        {!doctorConfirmed && (
          <p className="mt-2 font-bold text-[var(--warn)]">
            بدون دستور پزشک ضریب را عوض نکن. اگر ذخیره کنی، با برچسب «بدون هماهنگی پزشک» ثبت می‌شود.
          </p>
        )}
        {error && <p role="alert" className="mt-2 font-bold text-[var(--danger)]">{error}</p>}
        {fieldErrors.length > 0 && (
          <ul className="mt-2 space-y-2">
            {fieldErrors.map((e) => (
              <li key={e.field}>
                <button type="button" aria-label={`رفتن به فیلد ${e.labelFa}`}
                  onClick={() => {
                    const el = document.getElementById(`field-${e.field}`);
                    el?.scrollIntoView({ behavior: "smooth", block: "center" });
                    el?.focus({ preventScroll: true });
                  }}
                  className="w-full rounded-[var(--radius)] bg-[var(--danger-soft)] px-4 py-3 text-right font-bold text-[var(--danger)]">
                  {e.messageFa}
                </button>
              </li>
            ))}
          </ul>
        )}
        <div className="mt-4">
          <BigButton disabled={saving} onClick={() => void save()}>
            {saving ? "در حال ذخیره…" : "ذخیره تنظیمات"}
          </BigButton>
        </div>
      </Card>

      <Card>
        <h3 className="mb-2 text-lg font-bold">تاریخچه تغییر تنظیمات</h3>
        {state.settingsHistory.length === 0 && <p className="text-[var(--dim)]">هنوز تغییری ثبت نشده.</p>}
        <ul className="space-y-3">
          {state.settingsHistory.map((h) => (
            <li key={h.id} className="border-b border-[var(--border)] pb-2">
              <p className="font-bold">
                {fmtDay(h.changedAt)} ساعت {fmtTime(h.changedAt)} — {h.actor}
                {h.doctorConfirmedClaimed ?? h.doctorConfirmed
                  ? " (مدیر گفته با دستور پزشک است)"
                  : " (بدون هماهنگی پزشک)"}
              </p>
              <p>{h.reason}</p>
              {h.corrupt ? (
                <p className="text-sm font-bold text-[var(--danger)]">
                  عددهای این سابقه خوانا نیست و نشان داده نمی‌شود تا عدد اشتباه
                  جای دستور پزشک گرفته نشود.
                </p>
              ) : (
                <p className="text-sm text-[var(--dim)]">
                  پایه: {faNum(h.before.basalUnits, 1)} ← {faNum(h.after.basalUnits, 1)} واحد انسولین؛
                  ضریب ناهار: {faNum(h.before.coefficients.lunch, 2)} ← {faNum(h.after.coefficients.lunch, 2)}؛
                  مرز: {faNum(h.before.threshold)} ← {faNum(h.after.threshold)}
                </p>
              )}
            </li>
          ))}
        </ul>
      </Card>

      <Card>
        <h3 className="mb-2 text-lg font-bold">رمز مدیر</h3>
        <p className="mb-3">
          رمز تازه حداقل ۶ رقم باشد. اگر رمز فعلی‌ات کمتر از ۶ رقم است،
          همین حالا عوضش کن؛ رمز کوتاه زود حدس زده می‌شود.
        </p>
        <NumberField label="رمز مدیر تازه (حداقل ۶ رقم)" password integer value={newPin} onChange={setNewPin} />
        <div className="mt-3">
          <BigButton variant="soft" disabled={newPin.trim().length < 6}
            onClick={async () => {
              const ok = await props.write("setPin", {
                pin: newPin.trim(), currentPin: pin,
              });
              if (ok === "failed") { setError("رمز عوض نشد؛ رمز فعلی را بررسی کن."); return; }
              setPin(newPin.trim()); setNewPin(""); setError("");
              props.setNotice("رمز مدیر عوض شد.");
            }}>
            رمز مدیر را عوض کن
          </BigButton>
        </div>
      </Card>

      <Card>
        <h3 className="mb-3 text-lg font-bold">آلارم‌ها و یادآوری‌ها</h3>
        <p className="mb-3 text-sm text-[var(--dim)]">
          آلارم با بنر، صدا و لرزش می‌آید و تا ثبت یا تعویق آگاهانه
          تکرار می‌شود. وضعیت اجازه‌ها و تست آلارم همین‌جاست.
        </p>
        <AlarmPermissionCard sound={draft.alarms.sound}
          vibrate={draft.alarms.vibrate} setNotice={props.setNotice} />
        <div className="mb-3 flex flex-wrap gap-4">
          <label className="flex items-center gap-2 font-bold">
            <input type="checkbox" aria-label="صدای آلارم" checked={draft.alarms.sound}
              onChange={(e) => setDraft({ ...draft, alarms: { ...draft.alarms, sound: e.target.checked } })}
              className="h-6 w-6 shrink-0" /> صدا
          </label>
          <label className="flex items-center gap-2 font-bold">
            <input type="checkbox" aria-label="لرزش آلارم" checked={draft.alarms.vibrate}
              onChange={(e) => setDraft({ ...draft, alarms: { ...draft.alarms, vibrate: e.target.checked } })}
              className="h-6 w-6 shrink-0" /> لرزش
          </label>
        </div>
        <div className="grid grid-cols-2 gap-2.5">
          {numField("alarmRepeatMinutes", "تکرار آلارم عقب‌افتاده (دقیقه)", draft.alarms.repeatMinutes,
            (n) => setDraft({ ...draft, alarms: { ...draft.alarms, repeatMinutes: n } }), undefined, true)}
        </div>
        <div className="mt-3 space-y-3">
          {([
            ["fasting", "قند ناشتا"], ["beforeLunch", "قند قبل ناهار"],
            ["beforeSnack", "قند قبل میان‌وعده"], ["beforeDinner", "قند قبل شام"],
            ["bedtime", "قند قبل خواب"],
          ] as const).map(([key, label]) => (
            <div key={key} className="flex flex-wrap items-center gap-3">
              <label className="flex items-center gap-2 font-bold">
                <input type="checkbox" aria-label={`آلارم ${label}`}
                  checked={draft.alarms[key].enabled}
                  onChange={(e) => setDraft({
                    ...draft,
                    alarms: { ...draft.alarms, [key]: { ...draft.alarms[key], enabled: e.target.checked } },
                  })}
                  className="h-6 w-6 shrink-0" />
                {label}
              </label>
              <TimePickerFa label={`ساعت آلارم ${label}`} value={draft.alarms[key].time} onChange={(v) => setDraft({ ...draft, alarms: { ...draft.alarms, [key]: { ...draft.alarms[key], time: v } } })} />
            </div>
          ))}
          {([
            ["basal", `انسولین پایه ساعت ${faText(draft.basalTime)}`],
            ["twoHourAfterMeal", "قند دو ساعت بعد غذا/میان‌وعده"],
            ["hypoRetest", `تست دوباره افت قند بعد از ${faNum(draft.hypoMinutes)} دقیقه`],
          ] as const).map(([key, label]) => (
            <label key={key} className="flex items-center gap-2 font-bold">
              <input type="checkbox" aria-label={`آلارم ${label}`}
                checked={draft.alarms[key].enabled}
                onChange={(e) => setDraft({
                  ...draft,
                  alarms: { ...draft.alarms, [key]: { enabled: e.target.checked } },
                })}
                className="h-6 w-6 shrink-0" />
              {label}
            </label>
          ))}
        </div>
        {!isNativeShell() && (
        <button type="button" aria-label="اجازه اعلان مرورگر"
          onClick={async () => {
            try {
              if (!("Notification" in window)) {
                props.setNotice("این مرورگر اعلان ندارد؛ آلارم داخل اپ کار می‌کند.");
                return;
              }
              const perm = await Notification.requestPermission();
              props.setNotice(perm === "granted"
                ? "اجازه اعلان داده شد."
                : "اجازه اعلان داده نشد؛ آلارم داخل اپ همچنان کار می‌کند.");
            } catch { props.setNotice("درخواست اجازه اعلان انجام نشد."); }
          }}
          className="mt-4 rounded-full bg-[var(--surface2)] px-5 py-3 font-bold border border-[var(--border)]">
          اجازه اعلان گوشی (نسخه وب)
        </button>
        )}
        <div className="mt-4 border-t border-[var(--border)] pt-3">
          <p className="mb-2 font-bold">آلارم‌های پیش‌رو</p>
          <p className="mb-2 text-sm text-[var(--dim)]">
            خودشان از دفتر و تنظیمات ساخته می‌شوند. طبق استاندارد بین‌المللی
            دیابت کودکان (ISPAD) تست‌ها قبل غذا، ۲ تا ۳ ساعت بعد غذا، قبل
            خواب و در صورت برنامه پزشک نیمه‌شب‌اند؛ پس اگر دو تست کمتر از
            ۲۵ دقیقه با هم فاصله داشته باشند (مثلاً تست دو ساعت بعد شام و
            تست قبل خواب) یک تست کافی است و آلارم‌ها یکی می‌شوند تا انگشت
            دوبار سوراخ نشود. تست دوباره افت قند همیشه جداست و سر وقتش
            می‌آید. ویرایش یا حذف یک ثبت، آلارمش را جابه‌جا یا لغو می‌کند.
          </p>
          <ul className="space-y-1">
            {upcomingAlarms({
              now: new Date(), alarms: draft.alarms,
              basalTime: draft.basalTime, twoHourMinutes: draft.twoHourMinutes,
              hypoMinutes: draft.hypoMinutes, hypoThreshold: draft.hypoThreshold,
              fatProtein: draft.fatProtein,
              nightCheckEnabled: draft.nightCheckEnabled,
              ketoneThreshold: draft.ketoneThreshold,
              ketonePersistenceMinutes: draft.ketonePersistenceMinutes ?? 120,
              entries: props.entries.map((e) => ({
                id: e.id, clientMutationId: e.clientMutationId,
                kind: e.kind, status: e.status, occurredAt: e.occurredAt,
                meal: payloadStr(e, "meal"),
                foodUnits: payloadNum(e, "foodUnits"),
                glucose: payloadNum(e, "glucose"),
                fatProteinHigh: payloadFatProtein(e)?.high === true, sickDay: (e.payload as Record<string, unknown>).sickDay === true,
                ketoneResult: typeof (e.payload as Record<string, unknown>).ketoneResult === "string"
                  ? (e.payload as Record<string, unknown>).ketoneResult as string : null,
                glucoseContextOnly: (e.payload as Record<string, unknown>).glucoseContextOnly === true,
                fatProteinLevel: payloadFatProtein(e)?.level,
                lateCheckMinutes: payloadFatProtein(e)?.lateCheckMinutes ?? null,
              })),
            }).slice(0, 8).map((a) => (
              <li key={a.id} className="flex flex-wrap gap-2">
                <span className="font-bold">
                  {fmtDay(a.at.toISOString())} ساعت {fmtTime(a.at.toISOString())}
                </span>
                <span>{a.titleFa}</span>
              </li>
            ))}
          </ul>
        </div>
      </Card>

      <Card>
        <h3 className="mb-3 text-lg font-bold">اندازه فونت (وزیرمتن)</h3>
        <p className="mb-3 text-sm text-[var(--dim)]">
          اندازه‌ها روی همین گوشی ذخیره می‌شود و همان لحظه اعمال می‌شود.
        </p>
        {([
          ["overall", "کلی برنامه"], ["main", "متن اصلی و دکمه‌ها"],
          ["dose", "عدد قند و انسولین"], ["food", "فهرست غذا"],
          ["log", "دفتر و گزارش"],
        ] as const).map(([key, label]) => (
          <label key={key} className="mb-3 block">
            <span className="mb-1 flex justify-between font-bold">
              <span>{label}</span>
              <span>{faNum(Math.round(props.fontScales[key] * 100))}٪</span>
            </span>
            <input aria-label={`اندازه فونت ${label}`} type="range"
              min={0.85} max={1.3} step={0.05} value={props.fontScales[key]}
              onChange={(e) => props.saveFontScales({
                ...props.fontScales, [key]: Number(e.target.value),
              })}
              className="w-full" />
          </label>
        ))}
        <div className="rounded-[var(--radius)] bg-[var(--surface2)] p-4"
          style={fontScaleStyle(
            props.fontScales.overall * props.fontScales.main * props.fontScales.dose)}>
          <p className="text-center text-2xl font-bold">پیش‌نمایش: نزن، لازم نیست — قند ۱۲۹</p>
        </div>
        <button type="button" aria-label="برگشت اندازه فونت به پیش‌فرض"
          onClick={() => props.saveFontScales({ ...DEFAULT_FONT_SCALES })}
          className="mt-3 rounded-full bg-[var(--surface2)] px-5 py-3 font-bold border border-[var(--border)]">
          برگشت به پیش‌فرض
        </button>
      </Card>

      <Card>
        <h3 className="mb-3 text-lg font-bold">کارت اضطراری و موجودی وسایل</h3>
        <div className="grid grid-cols-2 gap-2.5">
          {([
            ["doctorName", "نام دکتر"], ["doctorPhone", "تلفن دکتر"],
            ["parentPhone", "تلفن خانواده"], ["hospital", "بیمارستان"],
          ] as const).map(([key, label]) => (
            <label key={key} className="block">
              <span className="mb-2 block font-bold">{label}</span>
              <input aria-label={label} value={draft.emergency[key]}
                onChange={(e) => setDraft({
                  ...draft, emergency: { ...draft.emergency, [key]: e.target.value },
                })}
                className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
            </label>
          ))}
        </div>
        <label className="mt-3 block">
          <span className="mb-2 block font-bold">یادداشت کارت اضطراری</span>
          <textarea aria-label="یادداشت کارت اضطراری" rows={2} value={draft.emergency.notes}
            onChange={(e) => setDraft({
              ...draft, emergency: { ...draft.emergency, notes: e.target.value },
            })}
            className="w-full rounded-[var(--radius)] border border-[var(--border)] bg-[var(--surface)] px-4 py-3" />
        </label>
        <div className="mt-4 grid grid-cols-2 gap-2.5">
          {numField("suppliesRapidPens", "قلم انسولین سریع (عدد)", draft.supplies.rapidPens,
            (n) => setDraft({ ...draft, supplies: { ...draft.supplies, rapidPens: n, countedAt: new Date().toISOString() } }), undefined, true)}
          {numField("suppliesBasalPens", "قلم انسولین پایه (عدد)", draft.supplies.basalPens,
            (n) => setDraft({ ...draft, supplies: { ...draft.supplies, basalPens: n, countedAt: new Date().toISOString() } }), undefined, true)}
          {numField("suppliesStrips", "نوار قند (عدد)", draft.supplies.strips,
            (n) => setDraft({ ...draft, supplies: { ...draft.supplies, strips: n, countedAt: new Date().toISOString() } }), undefined, true)}
          {numField("suppliesNeedles", "سوزن قلم (عدد)", draft.supplies.needles,
            (n) => setDraft({ ...draft, supplies: { ...draft.supplies, needles: n, countedAt: new Date().toISOString() } }), undefined, true)}
          {numField("suppliesLowStrips", "هشدار کم‌شدن نوار (این عدد یا کمتر)", draft.supplies.lowStrips,
            (n) => setDraft({ ...draft, supplies: { ...draft.supplies, lowStrips: n, countedAt: new Date().toISOString() } }), undefined, true)}
          {numField("suppliesLowNeedles", "هشدار کم‌شدن سوزن (این عدد یا کمتر)", draft.supplies.lowNeedles,
            (n) => setDraft({ ...draft, supplies: { ...draft.supplies, lowNeedles: n, countedAt: new Date().toISOString() } }), undefined, true)}
        </div>
        <div className="mt-3 grid grid-cols-3 gap-3">
          {([
            ["penOpenedDate", "تاریخ بازکردن قلم"],
            ["penExpiryDate", "انقضای قلم"],
            ["stripExpiryDate", "انقضای نوار"],
          ] as const).map(([key, label]) => (
            <label key={key} className="block">
              <span className="mb-2 block font-bold">{label}</span>
              <JalaliDatePickerFa label={label} value={draft.supplies[key]} onChange={(v) => setDraft({ ...draft, supplies: { ...draft.supplies, [key]: v } })} />
            </label>
          ))}
        </div>
        <p className="mt-2 text-sm text-[var(--dim)]">
          موجودی را بعد از خرید یا تمام‌شدن به‌روز کن؛ کم‌شدن و نزدیک‌شدن
          انقضا روی صفحه خانه هشدار می‌دهد.
        </p>
      </Card>

      <BackupCard pin={pin} entries={props.entries} settings={s}
        setNotice={props.setNotice} invalidate={props.invalidate} />

      <ServerConnectionCard setNotice={props.setNotice} pin={pin} />

      <Card>
        <h3 className="mb-2 text-lg font-bold">بانک غذا</h3>
        <p>
          {FOOD_BANK.title_fa} — {faNum(FOOD_BANK.item_count)} غذا، بررسی‌شده در {(() => { const j = gregorianToJalali(FOOD_BANK.checked_date); return j ? `${faNum(j.day)} ${JALALI_MONTHS_FA[j.month - 1]} ${faNum(j.year)}` : ""; })()}.
          اعداد تقریبی‌اند؛ برچسب محصول و وزن واقعی مقدم است. این بانک جای نظر پزشک یا کارشناس تغذیه نیست و در حال بازبینی است.
        </p>
        <ul className="mt-2 list-inside list-disc text-sm text-[var(--dim)]">
          {FOOD_BANK.family_rules_fa.map((r) => <li key={r}>{r}</li>)}
        </ul>
        <details className="mt-3">
          <summary className="font-bold">منابع بانک غذا</summary>
          <ul className="mt-2 space-y-1 text-sm">
            {FOOD_BANK.sources.map((src) => (
              <li key={src.id}>
                <a href={src.url} target="_blank" rel="noreferrer" className="text-[var(--accent)] underline">
                  {src.title_fa}
                </a>
              </li>
            ))}
          </ul>
        </details>
      </Card>
    </div>
  );
}
