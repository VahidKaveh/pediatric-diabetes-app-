/* Local offline mode for the Android APK when no family server endpoint
   is configured: the whole log lives on this one phone (localStorage),
   clearly labeled as not synced with the other parent's phone.
 *
 * Safety shape mirrors the server actions: idempotency keys, duplicate
 * basal/rapid guards, PIN lockout, settings compare-and-swap with
 * history, unknown-carb foods never zero. It starts from NEUTRAL
 * settings — no doctor order, log, PIN or secret is baked into the APK;
 * the manager enters the doctor's order on the phone before first use
 * (settingsUpdatedAt stays null and dose entry is gated until then).
 * Configuring a server endpoint later switches to server mode; the two
 * logs are not merged automatically — move data with backup/restore. */
import { DEFAULT_ALARMS } from "./alarms";
import { DEFAULT_SNACK_RULE, type SnackRuleSettings } from "./snack-rule";
import { computeLearning, DEFAULT_LEARNING, snackBiasUnits } from "./learning";
import { calculateDose, type MealKey } from "./dose-engine";
import { tehranDayKeyOf } from "./tehran-time";
import {
  DEFAULT_FAT_PROTEIN, summarizeFatProtein,
  type FatProteinItemInput, type FatProteinSettings,
} from "./fat-protein";
import { validateSettingsFields } from "./settings-validation";
import { syncNightSettings } from "./night-settings";
import foodBankRaw from "./food-bank.json";
import { STORAGE_KEYS, migrateLegacyStorageKeys } from "./storage-keys";

interface BankItemLite {
  id: string; food_units: { typical: number };
  carbs_g: { typical: number };
  fat_protein?: {
    fat_g: { typical: number }; protein_g: { typical: number };
    tip_fat_reduction: number; tip_protein_reduction: number;
  };
}
const BANK_ITEMS = ((foodBankRaw as unknown as { items: BankItemLite[] })
  .items ?? []);
const BANK_FOOD_UNITS: Record<string, number> = Object.fromEntries(
  BANK_ITEMS.map((f) => [f.id, f.food_units.typical]),
);
const BANK_CARBS_G: Record<string, number> = Object.fromEntries(
  BANK_ITEMS.map((f) => [f.id, f.carbs_g.typical]),
);
/** Effective units mirror of food-list.ts: family rounding only on
    the first reference; zero-unit cumulative excess added by caller. */
function effectiveBankUnits(foodId: string, factor: number): number {
  const typical = BANK_FOOD_UNITS[foodId] ?? 0;
  if (typical <= 0) return 0;
  const carbUnits = (BANK_CARBS_G[foodId] ?? 0) / 15;
  if (typical > carbUnits + 0.05 && factor > 1) {
    return typical + (factor - 1) * carbUnits;
  }
  return typical * factor;
}
const BANK_FAT_PROTEIN: Record<string, {
  fatG: number; proteinG: number;
  tipFatReduction: number; tipProteinReduction: number;
}> = Object.fromEntries(BANK_ITEMS.map((f) => [f.id, {
  fatG: f.fat_protein?.fat_g.typical ?? 0,
  proteinG: f.fat_protein?.protein_g.typical ?? 0,
  tipFatReduction: f.fat_protein?.tip_fat_reduction ?? 0,
  tipProteinReduction: f.fat_protein?.tip_protein_reduction ?? 0,
}]));

const DB_KEY = STORAGE_KEYS.localDb;

type Payload = Record<string, unknown>;

interface LocalEntry {
  id: number; kind: string; status: string; occurredAt: string;
  payload: Payload; clientMutationId: string | null;
  history: Payload[]; deletedAt: string | null; corrupt: boolean;
  createdAt: string; updatedAt: string;
}

interface LocalDb {
  settings: Payload;
  pinHash: string | null;
  pinFailedCount: number;
  pinLockedUntil: number | null;
  pinLockCount?: number;
  entries: LocalEntry[];
  favorites: string[];
  usualMeals: { id: number; name: string; items: Payload[] }[];
  customFoods: {
    clientKey: string; name: string; labelCarbsG: number;
    labelFatG?: number | null; labelProteinG?: number | null;
    labelAmount: number; labelUnit: string; zeroConfirmed: boolean;
  }[];
  unknownFoods: { clientKey: string; name: string; eaten: number; unitFa: string }[];
  educationRead: string[];
  settingsHistory: {
    id: number; changedAt: string; actor: string; reason: string;
    doctorConfirmed: boolean; doctorConfirmedClaimed?: boolean;
    corrupt?: boolean; before: Payload; after: Payload;
  }[];
  processed: Record<string, number | null>;
  nextId: number;
}

/** Neutral placeholders only — the manager enters the real doctor order. */
export function neutralSettings(): Payload {
  return {
    childName: "", childBirthdateJalali: "",
    basalUnits: 0, basalTime: "08:00",
    coefficients: { breakfast: 0, lunch: 0, dinner: 0, snack: 0 },
    useFixedCoefficient: true, fixedCoefficient: 0,
    correctionCoefficient: null, threshold: 150, correctionDivisor: 100,
    roundingStep: 1, penStepBasal: 1, exactThresholdBehavior: "down",
    exactThresholdDoctorConfirmed: false, hypoThreshold: 70,
    ketoneThreshold: 250, ketonePersistenceMinutes: 120, ketoneTestOnFirstHigh: false, ketoneDoctorConfirmed: false, askContactName: "",
    hypoMinutes: 15, hypoTreatment: "", childWeightKg: null, glucagonDoseFa: "", glucagonExpiryDate: "", sickDayPlanFa: "", exercisePlanFa: "", bedtimePlanFa: "", duplicateHours: 3,
    bedtimeTime: "22:00", nightCheckEnabled: false, nightCheckTime: "03:00",
    twoHourMinutes: 120,
    reminders: { basal: true, beforeMeal: true, twoHour: true, bedtime: true, night: false },
    doctorQuestions: "",
    snackRule: { ...DEFAULT_SNACK_RULE },
    fatProtein: { ...DEFAULT_FAT_PROTEIN },
    learning: { ...DEFAULT_LEARNING },
    alarms: structuredClone(DEFAULT_ALARMS),
    emergency: { doctorName: "", doctorPhone: "", parentPhone: "", hospital: "", notes: "" },
    supplies: {
      rapidPens: 0, basalPens: 0, strips: 0, needles: 0,
      lowStrips: 20, lowNeedles: 20,
      penOpenedDate: "", penExpiryDate: "", stripExpiryDate: "", countedAt: "",
    },
    settingsUpdatedAt: null,
  };
}

/** Deep-merge stored settings over neutral defaults so a log written by
 * an older APK version (missing alarms/snackRule/learning/…) can never
 * crash the boot render. Stored values always win. */
export function normalizeSettingsLocal(raw: unknown): Payload {
  const base = neutralSettings();
  const r = (raw && typeof raw === "object" && !Array.isArray(raw))
    ? raw as Payload : {};
  const sub = (key: string): Payload => ({
    ...((base[key] as Payload) ?? {}),
    ...(((r[key] && typeof r[key] === "object" && !Array.isArray(r[key]))
      ? r[key] : {}) as Payload),
  });
  const alarmsBase = base.alarms as Payload;
  const alarmsRaw = (r.alarms && typeof r.alarms === "object")
    ? r.alarms as Payload : {};
  const alarms: Payload = { ...alarmsBase, ...alarmsRaw };
  for (const key of Object.keys(alarmsBase)) {
    const b = alarmsBase[key];
    if (b && typeof b === "object" && !Array.isArray(b)) {
      alarms[key] = {
        ...(b as Payload),
        ...(((alarmsRaw[key] && typeof alarmsRaw[key] === "object")
          ? alarmsRaw[key] : {}) as Payload),
      };
    }
  }
  const coefficients = sub("coefficients");
  /* Older APK settings have no fixed-coefficient tick: four equal
     coefficients open as one fixed coefficient; differing per-meal
     coefficients are the doctor's order and stay untouched. */
  const coeffVals = ["breakfast", "lunch", "dinner", "snack"]
    .map((k) => coefficients[k]);
  const allEqual = coeffVals.every((v) => v === coeffVals[0]);
  return syncNightSettings({
    ...base, ...r,
    childName: typeof r.childName === "string" ? r.childName : "",
    childBirthdateJalali: typeof r.childBirthdateJalali === "string" ? r.childBirthdateJalali : "",
    askContactName: typeof r.askContactName === "string" ? r.askContactName : "",
    coefficients,
    /* Fixed mode with a missing/zero fixed number must never zero the
       dose: derive from equal per-meal coefficients, else fall back to
       per-meal mode keeping the doctor's values. */
    useFixedCoefficient: (typeof r.useFixedCoefficient === "boolean"
      ? r.useFixedCoefficient : allEqual)
      && !((typeof r.fixedCoefficient !== "number" || r.fixedCoefficient <= 0)
        && !allEqual),
    fixedCoefficient: typeof r.fixedCoefficient === "number"
        && r.fixedCoefficient > 0
      ? r.fixedCoefficient
      : (allEqual && typeof coeffVals[0] === "number" ? coeffVals[0] : 0),
    reminders: sub("reminders"),
    snackRule: { ...DEFAULT_SNACK_RULE, ...sub("snackRule") },
    fatProtein: { ...DEFAULT_FAT_PROTEIN, ...sub("fatProtein") },
    learning: { ...DEFAULT_LEARNING, ...sub("learning") },
    alarms,
    emergency: sub("emergency"),
    supplies: sub("supplies"),
  });
}

function loadDb(): LocalDb {
  migrateLegacyStorageKeys();
  const fresh: LocalDb = {
    settings: neutralSettings(), pinHash: null, pinFailedCount: 0,
    pinLockedUntil: null, pinLockCount: 0, entries: [], favorites: [],
    usualMeals: [], customFoods: [], unknownFoods: [], educationRead: [],
    settingsHistory: [], processed: {}, nextId: 1,
  };
  try {
    const raw = JSON.parse(localStorage.getItem(DB_KEY) ?? "null") as
      Partial<LocalDb> | null;
    if (raw && typeof raw === "object" && Array.isArray(raw.entries)) {
      // Normalize every field: an older/corrupt shape must degrade to
      // defaults for the missing parts, never a blank screen, and the
      // stored log entries themselves are kept as-is.
      const arr = <T,>(v: unknown): T[] => (Array.isArray(v) ? v as T[] : []);
      return {
        settings: normalizeSettingsLocal(raw.settings),
        pinHash: typeof raw.pinHash === "string" ? raw.pinHash : null,
        pinFailedCount: typeof raw.pinFailedCount === "number" ? raw.pinFailedCount : 0,
        pinLockedUntil: typeof raw.pinLockedUntil === "number" ? raw.pinLockedUntil : null,
        pinLockCount: typeof raw.pinLockCount === "number" ? raw.pinLockCount : 0,
        entries: arr<LocalEntry>(raw.entries).filter(
          (e) => e && typeof e === "object" && typeof e.id === "number"),
        favorites: arr<string>(raw.favorites),
        usualMeals: arr(raw.usualMeals),
        customFoods: arr(raw.customFoods),
        unknownFoods: arr(raw.unknownFoods),
        educationRead: arr<string>(raw.educationRead),
        settingsHistory: arr(raw.settingsHistory),
        processed: (raw.processed && typeof raw.processed === "object"
          && !Array.isArray(raw.processed)) ? raw.processed : {},
        nextId: typeof raw.nextId === "number" && raw.nextId > 0
          ? raw.nextId
          : Math.max(1, ...arr<LocalEntry>(raw.entries).map((e) => (e.id ?? 0) + 1)),
      };
    }
  } catch { /* start fresh below; stored bytes are left untouched */ }
  return fresh;
}

function saveDb(db: LocalDb): void {
  localStorage.setItem(DB_KEY, JSON.stringify(db));
}

const PIN_KDF_ITERATIONS = 210000;
const toHex = (buf: ArrayBuffer | Uint8Array) =>
  [...new Uint8Array(buf as ArrayBuffer)].map((b) => b.toString(16).padStart(2, "0")).join("");
const fromHex = (hex: string) =>
  new Uint8Array((hex.match(/../g) ?? []).map((h) => parseInt(h, 16)));

/** Salted PBKDF2-SHA256; legacy fixed-salt SHA-256 verifies once and
 *  upgrades in place, mirroring the server. */
async function hashPin(pin: string): Promise<string> {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const key = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(pin), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt, iterations: PIN_KDF_ITERATIONS },
    key, 256);
  return `pbkdf2$${PIN_KDF_ITERATIONS}$${toHex(salt)}$${toHex(bits)}`;
}

async function verifyPinValue(
  pin: string, stored: string,
): Promise<{ ok: boolean; needsUpgrade: boolean }> {
  if (stored.startsWith("pbkdf2$")) {
    const [, iterRaw, saltHex, hashHex] = stored.split("$");
    const iterations = Number(iterRaw);
    if (!iterations || !saltHex || !hashHex) return { ok: false, needsUpgrade: false };
    const key = await crypto.subtle.importKey(
      "raw", new TextEncoder().encode(pin), "PBKDF2", false, ["deriveBits"]);
    const bits = await crypto.subtle.deriveBits(
      { name: "PBKDF2", hash: "SHA-256", salt: fromHex(saltHex), iterations },
      key, 256);
    return { ok: timingSafeEqualHex(toHex(bits), hashHex), needsUpgrade: iterations < PIN_KDF_ITERATIONS };
  }
  const legacy = toHex(await crypto.subtle.digest(
    "SHA-256", new TextEncoder().encode(`diabetes-app:${pin}`)));
  return { ok: timingSafeEqualHex(legacy, stored), needsUpgrade: true };
}

export function timingSafeEqualHex(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

const PIN_MAX_FAILURES = 5;
/** Exponential backoff per lock round: 1m, 5m, 15m, 60m, cap 4h. */
export function pinLockMsLocal(lockCount: number): number {
  const steps = [1, 5, 15, 60, 240];
  return (steps[Math.min(Math.max(lockCount, 0), steps.length - 1)] ?? 240) * 60000;
}

async function pinGate(db: LocalDb, pin: string): Promise<string | null> {
  if (!db.pinHash) return null;
  if (db.pinLockedUntil && db.pinLockedUntil > Date.now()) {
    const mins = Math.max(1, Math.ceil((db.pinLockedUntil - Date.now()) / 60000));
    return `رمز چند بار اشتباه زده شد؛ تنظیمات حدود ${mins} دقیقه قفل است.`;
  }
  const verified = await verifyPinValue(pin, db.pinHash);
  if (verified.ok) {
    if (verified.needsUpgrade) db.pinHash = await hashPin(pin);
    db.pinFailedCount = 0;
    db.pinLockCount = 0;
    db.pinLockedUntil = null;
    saveDb(db);
    return null;
  }
  db.pinFailedCount += 1;
  if (db.pinFailedCount % PIN_MAX_FAILURES === 0) {
    const lockMs = pinLockMsLocal(db.pinLockCount ?? 0);
    db.pinLockCount = (db.pinLockCount ?? 0) + 1;
    db.pinLockedUntil = Date.now() + lockMs;
    saveDb(db);
    return `رمز چند بار اشتباه زده شد؛ تنظیمات حدود ${Math.round(lockMs / 60000)} دقیقه قفل شد.`;
  }
  saveDb(db);
  return "رمز مدیر درست نیست.";
}

const num = (v: unknown): number | null =>
  (typeof v === "number" && Number.isFinite(v) ? v : null);
const ok = (id: number | null, message: string) => ({ ok: true, id, message });
const fail = (message: string, code?: string) => ({ ok: false, id: null, message, code });
const ALREADY = "قبلاً ثبت شده بود؛ دوباره ساخته نشد.";

function processed(db: LocalDb, mutationId: unknown, action?: string):
  { resultId: number | null; mismatch?: boolean } | null {
  if (typeof mutationId !== "string" || !mutationId) return null;
  if (!(mutationId in db.processed)) return null;
  const v = db.processed[mutationId] as
    number | null | { resultId: number | null; action?: string };
  if (v && typeof v === "object") {
    if (action && v.action && v.action !== action) {
      return { resultId: null, mismatch: true };
    }
    return { resultId: v.resultId ?? null };
  }
  return { resultId: v ?? null };
}
const MUTATION_MISMATCH_MSG_LOCAL =
  "کلید تکرارشونده برای ثبت دیگری استفاده شده است؛ دوباره ثبت کن.";
function record(db: LocalDb, mutationId: unknown, resultId: number | null,
  action?: string): void {
  if (typeof mutationId === "string" && mutationId) {
    db.processed[mutationId] = { resultId, action } as never;
    const keys = Object.keys(db.processed);
    if (keys.length > 5000) {
      for (const k of keys.slice(0, keys.length - 5000)) delete db.processed[k];
    }
  }
}

const KIND_STATUSES: Record<string, string[]> = {
  glucose: ["done"], basal: ["done"], hypo: ["done"], note: ["done"],
  meal: ["injected", "pending", "not_injected", "no_insulin"],
};

function duplicateGuard(
  db: LocalDb, kind: string, status: string, occurredAt: string,
  payload: Payload, excludeId = 0,
  ignoreReasonKeys: string[] = [],
): string | null {
  const at = new Date(occurredAt).getTime();
  const reason = (key: string) => ignoreReasonKeys.includes(key) ? ""
    : (typeof payload[key] === "string" ? (payload[key] as string).trim() : "");
  if (kind === "basal" && reason("overrideReason").length < 2) {
    const day = tehranDayKeyOf(new Date(at));
    if (db.entries.some((e) => e.id !== excludeId && e.kind === "basal"
      && !e.deletedAt && tehranDayKeyOf(new Date(e.occurredAt)) === day)) {
      return "امروز انسولین پایه قبلاً ثبت شده است. برای ثبت دوباره دلیل را بنویس.";
    }
  }
  if (kind === "meal" && status === "injected" && reason("duplicateReason").length < 2) {
    const hours = num(db.settings.duplicateHours) ?? 3;
    if (db.entries.some((e) => e.id !== excludeId && e.kind === "meal"
      && e.status === "injected" && !e.deletedAt
      && Math.abs(new Date(e.occurredAt).getTime() - at) < hours * 3600000)) {
      return "در بازه هشدار، انسولین سریع قبلاً زده شده است. برای ادامه دلیل را بنویس.";
    }
  }
  return null;
}


/* ---- validation mirroring the server actions ---- */
const MAX_RAPID_UNITS = 50;
const MAX_BASAL_UNITS = 100;
const isStepMultiple = (value: number, step: number) =>
  step > 0 && Math.abs(value / step - Math.round(value / step)) < 1e-6;

function validateGlucoseValue(g: number | null): string | null {
  return g === null || !Number.isInteger(g) || g < 20 || g > 800
    ? "عدد قند باید یک عدد کامل بین ۲۰ تا ۸۰۰ باشد." : null;
}
function validateOccurredAtMs(at: number, maxAgeDays = 366): string | null {
  if (!Number.isFinite(at)) return "زمان ثبت درست نیست.";
  if (at > Date.now() + 5 * 60000) {
    return "ساعت ثبت در آینده است. تاریخ و ساعت تهران را دوباره چک کن.";
  }
  if (at < Date.now() - maxAgeDays * 86400000) {
    return "تاریخ ثبت خیلی قدیمی است؛ سال را دوباره چک کن.";
  }
  return null;
}
function validateBasalUnits(payload: Payload, penStep = 0.5): string | null {
  const units = num(payload.units);
  const step = [0.1, 0.5, 1].includes(penStep) ? penStep : 0.5;
  return units === null || units <= 0 || units > MAX_BASAL_UNITS
    || !isStepMultiple(units, step)
    ? "مقدار انسولین پایه غیرعادی است و ذخیره نمی‌شود." : null;
}
function validateHypoPayload(payload: Payload): string | null {
  const readings = payload.readings;
  if (!Array.isArray(readings) || readings.length < 1 || readings.length > 20) {
    return "تست‌های افت قند کامل نیست.";
  }
  let prevAt = 0;
  for (const r of readings) {
    const rec = r as Payload;
    const err = validateGlucoseValue(num(rec?.glucose));
    if (err) return err;
    const at = typeof rec?.at === "string" ? new Date(rec.at).getTime() : NaN;
    if (!Number.isFinite(at) || at > Date.now() + 5 * 60000 || at < prevAt) {
      return "ساعت تست‌های افت قند درست نیست.";
    }
    prevAt = at;
  }
  const finalErr = validateGlucoseValue(num(payload.finalGlucose));
  if (finalErr) return finalErr;
  const last = readings[readings.length - 1] as Payload;
  if (num(last?.glucose) !== num(payload.finalGlucose)) {
    return "عدد پایانی افت با آخرین تست نمی‌خواند.";
  }
  return null;
}

/** Settings ranges mirror the server schema; NaN/Infinity/zero divisor
 *  or threshold can never be saved. */
export function validateSettingsLocal(s: Payload): string | null {
  /* Precise per-field errors first (name, current value, correct
     range); the structural checks below keep their own plain wording. */
  const fieldErrors = validateSettingsFields(s);
  if (fieldErrors.length > 0) {
    return `ذخیره نشد. ${fieldErrors.map((e) => e.messageFa).join(" ")}`;
  }
  const bad = "یکی از عددهای تنظیمات غیرعادی است و ذخیره نشد.";
  const inRange = (v: unknown, lo: number, hi: number) => {
    const n = num(v); return n !== null && n >= lo && n <= hi;
  };
  const timeOk = (v: unknown) =>
    typeof v === "string" && /^([01]\d|2[0-3]):[0-5]\d$/.test(v);
  if (!inRange(s.basalUnits, 0.5, MAX_BASAL_UNITS) || !timeOk(s.basalTime)) return bad;
  const coeff = (s.coefficients ?? {}) as Payload;
  for (const k of ["breakfast", "lunch", "dinner", "snack"]) {
    if (!inRange(coeff[k], 0.01, 5)) return bad;
  }
  if (s.useFixedCoefficient !== undefined
    && typeof s.useFixedCoefficient !== "boolean") return bad;
  if (s.useFixedCoefficient === true && !inRange(s.fixedCoefficient, 0.01, 5)) {
    return bad;
  }
  if (s.correctionCoefficient !== null && s.correctionCoefficient !== undefined
    && !inRange(s.correctionCoefficient, 0.01, 5)) return bad;
  if (!inRange(s.threshold, 50, 400)) return bad;
  if (!inRange(s.correctionDivisor, 10, 1000)) return bad;
  if (!inRange(s.roundingStep, 0.1, 5)) return bad;
  if (s.penStepBasal !== undefined && !inRange(s.penStepBasal, 0.1, 5)) return bad;
  if (!inRange(s.hypoThreshold, 40, 120)) return bad;
  if (!inRange(s.ketoneThreshold, 140, 600)) return bad;
  if (s.ketonePersistenceMinutes !== undefined
    && !inRange(s.ketonePersistenceMinutes, 30, 360)) return bad;
  if (!inRange(s.hypoMinutes, 5, 60)) return bad;
  if (!inRange(s.duplicateHours, 0.5, 12)) return bad;
  if (!inRange(s.twoHourMinutes, 30, 360)) return bad;
  if (!timeOk(s.bedtimeTime) || !timeOk(s.nightCheckTime)) return bad;
  const rule = { ...DEFAULT_SNACK_RULE, ...((s.snackRule as Payload) ?? {}) };
  if (!inRange(rule.maxFoodUnits, 0, 2) || !inRange(rule.glucoseMin, 40, 150)
    || !inRange(rule.glucoseMax, 80, 250)
    || !inRange(rule.minMinutesSinceRapid, 0, 360)
    || !inRange(rule.insulinDurationHours, 1, 6)
    || (rule.mode !== "cover" && rule.mode !== "subtract")) return bad;
  const fp = { ...DEFAULT_FAT_PROTEIN, ...((s.fatProtein as Payload) ?? {}) };
  if (typeof fp.enabled !== "boolean" || typeof fp.lateCheckEnabled !== "boolean"
    || typeof fp.doseAdjustmentEnabled !== "boolean"
    || typeof fp.doctorConfirmed !== "boolean"
    || !inRange(fp.lateCheckMinutes, 180, 300)
    || !inRange(fp.extraInsulinUnits, 0, 5)) return bad;
  const learning = (s.learning ?? {}) as Payload;
  if (typeof learning.enabled !== "boolean"
    || (learning.applyToDose !== undefined
      && typeof learning.applyToDose !== "boolean")) return bad;
  return null;
}

function validateActualUnitsLocal(
  payload: Payload, finalUnits: number, step: number, status: string,
): string | null {
  const actual = payload.actualUnits;
  if (status !== "injected") {
    return actual !== null && actual !== undefined
      ? "برای تزریق انجام‌نشده عدد واقعی نباید ثبت شود." : null;
  }
  const a = num(actual);
  if (a === null) return "عدد واقعی تزریق ثبت نشده است.";
  if (a < 0 || a > MAX_RAPID_UNITS) return "عدد واقعی تزریق غیرعادی است و ذخیره نمی‌شود.";
  if (a === 0) return "تزریق صفر واحد معنا ندارد؛ اگر انسولین نزدی، «بدون انسولین» ثبت کن.";
  if (!isStepMultiple(a, step)) return "عدد واقعی تزریق با گام قلم انسولین نمی‌خواند.";
  if (Math.abs(a - finalUnits) > 0.001) {
    const reason = typeof payload.actualReason === "string"
      ? payload.actualReason.trim() : "";
    if (reason.length < 2) return "عدد واقعی با حساب فرق دارد؛ دلیلش را بنویس.";
  }
  return null;
}

/** Meal validation mirroring server validateMeal: food units rebuilt
 *  from items, dose rebuilt with the unified engine from the local log,
 *  ask/recheck needs manager override, learning suggestion-only unless
 *  applyToDose. strict=false is edit/import against the stored snapshot. */
export function canonicalJsonLocal(v: unknown): string {
  if (Array.isArray(v)) return `[${v.map(canonicalJsonLocal).join(",")}]`;
  if (v && typeof v === "object") {
    return `{${Object.keys(v as Record<string, unknown>).sort()
      .map((k) => `${JSON.stringify(k)}:${canonicalJsonLocal((v as Record<string, unknown>)[k])}`)
      .join(",")}}`;
  }
  return JSON.stringify(v) ?? "null";
}
function stripImportFlags(p: Payload): Payload {
  const clean = { ...p };
  delete clean.unverifiedImport;
  delete clean.contextChangedWhileOffline;
  delete clean.settingsChangedWhileOffline;
  return clean;
}

function validateMealLocal(
  db: LocalDb, payload: Payload, status: string, strict: boolean,
  occurredAtIso: string, excludeId = 0,
  originalPayload: Payload | null = null,
): string | null {
  const s = db.settings;
  const glucose = num(payload.glucose);
  const foodUnits = num(payload.foodUnits);
  const coefficient = num(payload.coefficient);
  const finalUnits = num(payload.finalUnits);
  if (glucose === null || foodUnits === null || coefficient === null
    || finalUnits === null) return "عددهای محاسبه کامل نیست.";
  const glucoseErr = validateGlucoseValue(glucose);
  if (glucoseErr) return glucoseErr;
  const hypoThreshold = strict
    ? (num(s.hypoThreshold) ?? 70) : (num(payload.hypoThreshold) ?? num(s.hypoThreshold) ?? 70);
  if (glucose < hypoThreshold) return "قند زیر حد افت است؛ اول حالت افت قند.";
  if (foodUnits < 0 || foodUnits > 30) return "جمع واحد غذا غیرعادی است و ذخیره نمی‌شود.";
  const mealKey = typeof payload.meal === "string" ? payload.meal : "";
  if (!["breakfast", "lunch", "dinner", "snack"].includes(mealKey)) {
    return "وعده غذا مشخص نیست.";
  }
  const coeffs = (s.coefficients ?? {}) as Record<string, number>;
  const expectedCoeff = coeffs[mealKey];
  if (expectedCoeff === undefined || !Number.isFinite(expectedCoeff)) return "وعده غذا مشخص نیست.";
  const threshold = strict ? (num(s.threshold) ?? 150) : (num(payload.threshold) ?? num(s.threshold) ?? 150);
  const divisor = strict ? (num(s.correctionDivisor) ?? 100) : (num(payload.correctionDivisor) ?? num(s.correctionDivisor) ?? 100);
  const step = strict ? (num(s.roundingStep) ?? 1) : (num(payload.roundingStep) ?? num(s.roundingStep) ?? 1);
  if (coefficient <= 0 || coefficient > 10 || threshold < 50 || threshold > 400
    || divisor < 10 || divisor > 1000 || step < 0.1 || step > 5) {
    return "عددهای محاسبه غیرعادی است و ذخیره نمی‌شود.";
  }
  if (strict && Math.abs(coefficient - expectedCoeff) > 1e-9) {
    return "ضریب غذا با تنظیمات پزشک نمی‌خواند.";
  }
  const corrCoeff = strict
    ? (num(s.correctionCoefficient) ?? coefficient)
    : (num(payload.correctionCoefficient) ?? coefficient);
  if (corrCoeff <= 0 || corrCoeff > 10) return "ضریب اصلاحی غیرعادی است.";
  if (num(payload.correctionCoefficient) === null
    || Math.abs((num(payload.correctionCoefficient) as number) - corrCoeff) > 1e-9) {
    return "ضریب اصلاحی با تنظیمات پزشک نمی‌خواند.";
  }
  if (strict && (num(payload.threshold) !== num(s.threshold)
    || num(payload.correctionDivisor) !== num(s.correctionDivisor)
    || num(payload.roundingStep) !== num(s.roundingStep))) {
    return "مرز یا فرمول اصلاحی با تنظیمات پزشک نمی‌خواند.";
  }
  if (!strict && originalPayload) {
    if (typeof originalPayload.meal === "string"
      && payload.meal !== originalPayload.meal) {
      return "وعده غذای ثبت‌شده در ویرایش عوض نمی‌شود.";
    }
    for (const key of ["coefficient", "correctionCoefficient", "threshold",
      "correctionDivisor", "roundingStep", "hypoThreshold", "ketoneThreshold"]) {
      const orig = num(originalPayload[key]);
      if (orig !== null && num(payload[key]) !== orig) {
        return "عددهای دستور پزشک در ویرایش با ثبت اصلی نمی‌خواند و ذخیره نمی‌شود.";
      }
    }
    const origSnap = (originalPayload.snackRule
      && typeof originalPayload.snackRule === "object")
      ? originalPayload.snackRule as Payload : null;
    const newSnap = (payload.snackRule && typeof payload.snackRule === "object")
      ? payload.snackRule as Payload : null;
    if (origSnap?.settings && JSON.stringify(origSnap.settings)
      !== JSON.stringify(newSnap?.settings ?? null)) {
      return "تنظیمات قاعده میان‌وعده در ویرایش با ثبت اصلی نمی‌خواند.";
    }
    if (origSnap?.learning && JSON.stringify(origSnap.learning)
      !== JSON.stringify(newSnap?.learning ?? null)) {
      return "حالت یادگیری در ویرایش با ثبت اصلی نمی‌خواند.";
    }
    const origFp = (originalPayload.fatProtein
      && typeof originalPayload.fatProtein === "object")
      ? originalPayload.fatProtein as Payload : null;
    const newFp = (payload.fatProtein && typeof payload.fatProtein === "object")
      ? payload.fatProtein as Payload : null;
    if (origFp?.settings && JSON.stringify(origFp.settings)
      !== JSON.stringify(newFp?.settings ?? null)) {
      return "تنظیمات اثر دیررس چربی/پروتئین در ویرایش با ثبت اصلی نمی‌خواند.";
    }
  }
  const items = payload.items;
  if (!Array.isArray(items) || items.length < 1 || items.length > 30) {
    return "فهرست غذا کامل نیست و ذخیره نمی‌شود.";
  }
  let rebuilt = 0;
  let zeroCarbsG = 0;
  let unknownCount = 0;
  const fpItems: FatProteinItemInput[] = [];
  for (const raw of items) {
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
      return "مقدار یکی از غذاها غیرعادی است.";
    }
    const it = raw as Payload;
    const foodId = typeof it.foodId === "string" ? it.foodId : "";
    const factor = num(it.factor);
    if (!foodId || factor === null || factor <= 0 || factor > 100) {
      return "مقدار یکی از غذاها غیرعادی است.";
    }
    const claimed = num(it.foodUnits);
    if (claimed === null || claimed < 0) return "واحد یکی از غذاها مشخص نیست.";
    let expected: number;
    if (it.unknownCarbs === true || foodId.startsWith("unknown:")) {
      unknownCount += 1;
      const name = typeof it.name === "string" ? it.name.trim() : "";
      const eaten = num(it.unknownEaten);
      const legacyUnknown = !strict && name.length >= 1;
      if (it.unknownCarbs !== true || name.length < 1
        || (!legacyUnknown && (eaten === null || eaten <= 0
          || typeof it.unknownUnitFa !== "string" || !it.unknownUnitFa))) {
        return "خوراکی نامشخص کامل ثبت نشده است.";
      }
      expected = 0;
      fpItems.push({
        name, factor: 1,
        fatPerReferenceG: num(it.fatG), proteinPerReferenceG: num(it.proteinG),
      });
    } else if (foodId.startsWith("custom:")) {
      const saved = db.customFoods.find(
        (c) => c.clientKey === foodId.slice("custom:".length));
      let labelCarbsG: number | null = saved ? saved.labelCarbsG : null;
      if (!saved && !strict) {
        labelCarbsG = num(it.labelCarbsG);
        if (labelCarbsG === 0 && it.zeroCarbsConfirmed !== true) labelCarbsG = null;
      }
      if (labelCarbsG === null || labelCarbsG < 0 || labelCarbsG > 1000) {
        return "یکی از خوراکی‌های برچسبی در «خوراکی‌های من» نیست؛ صفر حساب نمی‌شود.";
      }
      if (saved && saved.labelCarbsG === 0 && !saved.zeroConfirmed && strict) {
        return "خوراکی صفر بدون تأیید صریح برچسب ذخیره نمی‌شود.";
      }
      expected = (labelCarbsG / 15) * factor;
      fpItems.push({
        factor,
        fatPerReferenceG: saved ? (saved.labelFatG ?? null) : num(it.labelFatG),
        proteinPerReferenceG: saved ? (saved.labelProteinG ?? null) : num(it.labelProteinG),
      });
    } else {
      const bankUnits = BANK_FOOD_UNITS[foodId];
      if (bankUnits === undefined) return "یکی از غذاها در بانک غذا نیست و ذخیره نمی‌شود.";
      expected = effectiveBankUnits(foodId, factor);
      if (bankUnits <= 0) zeroCarbsG += (BANK_CARBS_G[foodId] ?? 0) * factor;
      const bankFp = BANK_FAT_PROTEIN[foodId];
      fpItems.push({
        factor,
        fatPerReferenceG: bankFp ? bankFp.fatG : null,
        proteinPerReferenceG: bankFp ? bankFp.proteinG : null,
        tipFa: it.tipDone === true ? "done" : null,
        tipDone: it.tipDone === true,
        tipFatReduction: bankFp?.tipFatReduction ?? 0,
        tipProteinReduction: bankFp?.tipProteinReduction ?? 0,
      });
    }
    if (Math.abs(expected - claimed) > 0.01) {
      return "واحد یکی از غذاها با بانک غذا نمی‌خواند و ذخیره نمی‌شود.";
    }
    rebuilt += expected;
  }
  rebuilt += Math.max(0, zeroCarbsG - 7) / 15;
  if (Math.abs(rebuilt - foodUnits) > 0.01) {
    return "جمع واحد غذا با غذاهای انتخاب‌شده نمی‌خواند و ذخیره نمی‌شود.";
  }
  if ((payload.hasUnknownCarbs === true) !== (unknownCount > 0)) {
    return "علامت خوراکی نامشخص با فهرست غذا نمی‌خواند.";
  }
  const ack = payload.warningsAcknowledged;
  const ackCount = Array.isArray(ack)
    ? ack.filter((w) => typeof w === "string" && w.length > 2).length : 0;
  const ketoneThreshold = strict
    ? (num(s.ketoneThreshold) ?? 250)
    : (num(payload.ketoneThreshold) ?? num(s.ketoneThreshold) ?? 250);
  /* Zero-carb snack: previous reading is information only (see
     server validateMeal). Unknown carbs are not zero. */
  const zeroCarbSnack = mealKey === "snack" && foodUnits === 0
    && unknownCount === 0;
  /* Context-only only when the reading really is reused/old: a fresh
     typed reading in the zero-carb flow runs the correction and
     ketone path like any other (audit B6). */
  let contextOnly = false;
  if (typeof payload.glucoseMeasuredAt === "string") {
    const measuredMs = new Date(payload.glucoseMeasuredAt).getTime();
    const occurredMs = new Date(occurredAtIso).getTime();
    if (!Number.isFinite(measuredMs)) return "ساعت اندازه‌گیری قند خوانا نیست.";
    if (Number.isFinite(occurredMs)
      && measuredMs > occurredMs + 5 * 60000) {
      return "ساعت اندازه‌گیری قند جلوتر از ساعت ثبت است؛ ساعتش را چک کن.";
    }
    if (Number.isFinite(occurredMs)) {
      payload.glucoseAgeMinutes = Math.max(
        0, Math.round((occurredMs - measuredMs) / 60000));
    }
    contextOnly = zeroCarbSnack
      && (num(payload.glucoseAgeMinutes) ?? 0) > 30;
    const staleReason = typeof payload.staleGlucoseOverrideReason === "string"
      ? payload.staleGlucoseOverrideReason.trim() : "";
    if (strict && !contextOnly
      && Number.isFinite(occurredMs)
      && occurredMs - measuredMs > 30 * 60000 && staleReason.length < 2) {
      return "قند مال بیش از ۳۰ دقیقه پیش است؛ قند تازه بگیر. استفاده از همین قند فقط با رمز مدیر و دلیل نوشته‌شده ممکن است.";
    }
  }
  if (typeof payload.glucoseMeasuredAt !== "string") {
    contextOnly = zeroCarbSnack
      && (num(payload.glucoseAgeMinutes) ?? 0) > 30;
  }
  if (contextOnly) payload.glucoseContextOnly = true;
  else if (zeroCarbSnack) delete payload.glucoseContextOnly;
  const needsAck = unknownCount > 0 || foodUnits > 10
    || glucose >= ketoneThreshold
    || (!contextOnly && (glucose > 400
      || (strict && glucose === threshold
        && s.exactThresholdDoctorConfirmed !== true)));
  if (needsAck && ackCount < 1) {
    return "هشدار این ثبت تأیید نشده است؛ اول هشدار را بخوان و تأیید کن.";
  }
  const snackSnapshot = (payload.snackRule && typeof payload.snackRule === "object")
    ? payload.snackRule as Payload : null;
  const snackContext = (payload.snackContext && typeof payload.snackContext === "object")
    ? payload.snackContext as Payload : {};
  const claimedFp = (payload.fatProtein && typeof payload.fatProtein === "object")
    ? payload.fatProtein as Payload : null;
  const fpSettings: FatProteinSettings = strict
    ? { ...DEFAULT_FAT_PROTEIN, ...((s.fatProtein as Payload) ?? {}) } as FatProteinSettings
    : { ...DEFAULT_FAT_PROTEIN, ...((claimedFp?.settings as Payload) ?? {}) } as FatProteinSettings;
  const fpSummary = summarizeFatProtein(
    fpItems, fpSettings, snackContext.highFatProtein === true);
  if (strict && !claimedFp) {
    return "خلاصه چربی/پروتئین این ثبت کامل نیست و ذخیره نمی‌شود.";
  }
  if (claimedFp) {
    const near = (a: unknown, b: number) =>
      num(a) !== null && Math.abs((num(a) as number) - b) <= 0.21;
    if (claimedFp.high !== fpSummary.high
      || claimedFp.level !== fpSummary.level
      || !near(claimedFp.knownFatG, fpSummary.knownFatG)
      || !near(claimedFp.knownProteinG, fpSummary.knownProteinG)
      || num(claimedFp.unknownCount) !== fpSummary.unknownCount
      || num(claimedFp.tipDoneCount) !== fpSummary.tipDoneCount
      || !near(claimedFp.extraInsulinUnits, fpSummary.extraInsulinUnits)
      || num(claimedFp.lateCheckMinutes) !== fpSummary.lateCheckMinutes) {
      return "خلاصه چربی/پروتئین با غذاهای انتخاب‌شده نمی‌خواند و ذخیره نمی‌شود.";
    }
  }
  const atMs = new Date(occurredAtIso).getTime();
  const prev = [...db.entries]
    .filter((e) => e.id !== excludeId && e.kind === "meal"
      && e.status === "injected" && !e.deletedAt
      && e.payload.unverifiedImport !== true
      && new Date(e.occurredAt).getTime() < atMs)
    .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt))[0];
  let lastRapid: { units: number; atIso: string } | null = null;
  if (prev) {
    const units = num(prev.payload.actualUnits) ?? num(prev.payload.finalUnits);
    if (units !== null && units > 0) lastRapid = { units, atIso: prev.occurredAt };
  }
  if (!lastRapid) {
    const manual = snackContext.manualLastRapid as Payload | null;
    const manualUnits = manual ? num(manual.units) : null;
    const manualAt = manual && typeof manual.atIso === "string" ? manual.atIso : null;
    if (manualUnits !== null && manualUnits > 0 && manualUnits <= MAX_RAPID_UNITS
      && manualAt && new Date(manualAt).getTime() < atMs) {
      lastRapid = { units: manualUnits, atIso: manualAt };
    }
  }
  const recentRapids = [...db.entries]
    .filter((e) => e.id !== excludeId && e.kind === "meal"
      && e.status === "injected" && !e.deletedAt
      && e.payload.unverifiedImport !== true
      && new Date(e.occurredAt).getTime() < atMs)
    .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt))
    .map((e) => ({
      units: num(e.payload.actualUnits) ?? num(e.payload.finalUnits) ?? 0,
      atIso: e.occurredAt,
    }))
    .filter((d) => d.units > 0 && d.units <= MAX_RAPID_UNITS)
    .slice(0, 10);
  if (!lastRapid && recentRapids.length) lastRapid = recentRapids[0] ?? null;
  const pendingInsulin = db.entries.some((e) => e.id !== excludeId
    && e.kind === "meal" && e.status === "pending" && !e.deletedAt
    && e.payload.unverifiedImport !== true
    && Math.abs(new Date(e.occurredAt).getTime() - atMs) < 6 * 3600000);
  const dayKeyOf = (iso: string) => tehranDayKeyOf(new Date(iso));
  const loggedMealsToday = new Set(db.entries
    .filter((e) => e.id !== excludeId && e.kind === "meal" && !e.deletedAt
      && dayKeyOf(e.occurredAt) === dayKeyOf(occurredAtIso))
    .map((e) => String(e.payload.meal ?? "")));
  const nextMealUnlogged = !["breakfast", "lunch", "dinner"]
    .every((m) => loggedMealsToday.has(m))
    && (() => {
      const mins = (() => {
        const parts = new Intl.DateTimeFormat("en-GB", {
          timeZone: "Asia/Tehran", hour: "2-digit", minute: "2-digit",
          hour12: false,
        }).formatToParts(new Date(occurredAtIso));
        const get = (x: string) => Number(parts.find((y) => y.type === x)?.value ?? 0);
        return get("hour") * 60 + get("minute");
      })();
      const upcoming = [[450, "breakfast"], [780, "lunch"], [1170, "dinner"]]
        .find(([m]) => (m as number) > mins && (m as number) - mins <= 120);
      return upcoming ? !loggedMealsToday.has(upcoming[1] as string) : false;
    })();
  const recentZeroDoseCarbG = db.entries
    .filter((e) => e.id !== excludeId && e.kind === "meal"
      && (e.status === "no_insulin" || e.status === "not_injected") && !e.deletedAt
      && e.payload.unverifiedImport !== true
      && new Date(e.occurredAt).getTime() < atMs
      && new Date(e.occurredAt).getTime() > atMs - 4 * 3600000)
    .reduce((sum, e) => sum + (num(e.payload.foodUnits) ?? 0) * 15, 0);
  let trend: "falling" | "rising" | "steady" | null = null;
  const prevGlucose = [...db.entries]
    .filter((e) => e.id !== excludeId && !e.deletedAt
      && (e.kind === "glucose" || e.kind === "meal")
      && e.payload.unverifiedImport !== true
      && e.payload.glucoseContextOnly !== true
      && !(typeof e.payload.glucoseAgeMinutes === "number" && e.payload.glucoseAgeMinutes > 0)
      && new Date(e.occurredAt).getTime() < atMs
      && new Date(e.occurredAt).getTime() > atMs - 3 * 3600000)
    .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt))
    .find((e) => num(e.payload.glucose) !== null);
  if (prevGlucose) {
    const diff = glucose - (num(prevGlucose.payload.glucose) as number);
    trend = diff <= -30 ? "falling" : diff >= 30 ? "rising" : "steady";
  }
  const rule: SnackRuleSettings = strict
    ? { ...DEFAULT_SNACK_RULE, ...((s.snackRule as Payload) ?? {}) } as SnackRuleSettings
    : { ...DEFAULT_SNACK_RULE, ...((snackSnapshot?.settings as Payload) ?? {}) } as SnackRuleSettings;
  const learningSettings = { ...DEFAULT_LEARNING, ...((s.learning as Payload) ?? {}) };
  let learningInput: {
    iobTrust: number; biasUnits: number;
    similarHigh: { startGlucose: number; endGlucose: number; carbsG: number } | null;
    applyToDose?: boolean;
    doctorConfirmed?: boolean;
  } | null = null;
  if (mealKey === "snack" && strict
    && learningSettings.enabled === true) {
    const learned = computeLearning(
      db.entries.filter((e) => e.id !== excludeId && !e.deletedAt)
        .map((e) => ({
          id: e.id, kind: e.kind, status: e.status,
          occurredAt: e.occurredAt, payload: e.payload,
        })),
      {
        settings: {
          enabled: learningSettings.enabled === true,
          resetAt: (learningSettings.resetAt as string | null) ?? null,
        },
        beforeIso: occurredAtIso,
        insulinDurationHours: rule.insulinDurationHours,
        correctionDivisor: divisor,
        coefficients: coeffs as Record<MealKey, number>,
        hypoThreshold, currentFoodUnits: foodUnits,
      });
    learningInput = {
      iobTrust: learned.iobTrust,
      biasUnits: snackBiasUnits(learned, divisor, coefficient),
      similarHigh: learned.similarHigh,
      applyToDose: learningSettings.applyToDose === true,
      doctorConfirmed: learningSettings.doctorConfirmed === true,
    };
  } else if (mealKey === "snack" && snackSnapshot?.learning
    && typeof snackSnapshot.learning === "object") {
    const snap = snackSnapshot.learning as Payload;
    const snapSimilar = snap.similarHigh as Payload | null;
    learningInput = {
      iobTrust: num(snap.iobTrust) ?? 1,
      biasUnits: num(snap.biasUnits) ?? 0,
      applyToDose: snap.applyToDose === true,
      doctorConfirmed: snap.doctorConfirmed === true,
      similarHigh: snapSimilar && num(snapSimilar.startGlucose) !== null
        && num(snapSimilar.endGlucose) !== null
        ? {
          startGlucose: num(snapSimilar.startGlucose) as number,
          endGlucose: num(snapSimilar.endGlucose) as number,
          carbsG: num(snapSimilar.carbsG) ?? 0,
        } : null,
    };
  }
  const dose = calculateDose(glucose, foodUnits, mealKey as MealKey, {
    coefficients: strict ? coeffs as Record<MealKey, number>
      : { ...coeffs, [mealKey]: coefficient } as Record<MealKey, number>,
    correctionCoefficient: corrCoeff, threshold,
    correctionDivisor: divisor, roundingStep: step,
    exactThresholdBehavior: strict
      ? (s.exactThresholdBehavior === "up" ? "up" : "down")
      : (payload.exactThresholdBehavior === "up" ? "up" : "down"),
    exactThresholdDoctorConfirmed: s.exactThresholdDoctorConfirmed === true,
    hypoThreshold, ketoneThreshold,
    ketoneDoctorConfirmed: s.ketoneDoctorConfirmed === true,
    askContactName: typeof s.askContactName === "string" ? s.askContactName : "",
    duplicateHours: num(s.duplicateHours) ?? 3,
    bedtimeTime: typeof s.bedtimeTime === "string" ? s.bedtimeTime : "22:00",
    snackRule: rule, fatProtein: fpSettings,
  }, {
    hasUnknownCarbs: unknownCount > 0,
    activity: snackContext.activity === true,
    illness: snackContext.illness === true,
    highFatProtein: snackContext.highFatProtein === true,
    fatProteinHigh: fpSummary.high,
    trend, lastRapid, recentRapids, entryIso: occurredAtIso,
    learning: learningInput,
    nextMealUnlogged, pendingInsulin, recentZeroDoseCarbG,
    glucoseContextOnly: contextOnly,
  });
  /* Learning-feeding fields are rebuilt, never trusted (D10). */
  payload.foodInsulin = dose.foodInsulin;
  payload.correction = dose.correction;
  payload.raw = dose.raw;
  payload.direction = dose.direction;
  payload.fatProteinExtraUnits = dose.fatProteinExtraUnits;
  payload.formulaUnits = dose.normalFinalUnits;
  if (payload.prediction && typeof payload.prediction === "object") {
    const pred = num((payload.prediction as Payload).predictedEndGlucose);
    const rough = glucose + foodUnits * divisor
      - finalUnits * (divisor / (coefficient || 1.2));
    if (pred === null || Math.abs(pred - rough) > 120) {
      delete payload.prediction;
    }
  }
  let expectedFinal = mealKey === "snack" && !strict && !snackSnapshot
    ? dose.normalFinalUnits : dose.suggestedUnits;
  if (dose.outcome === "ask" || dose.outcome === "recheck") {
    if (status === "injected" || status === "no_insulin") {
      const ov = (payload.snackOverride && typeof payload.snackOverride === "object")
        ? payload.snackOverride as Payload : null;
      const ovReason = ov && typeof ov.reason === "string" ? ov.reason.trim() : "";
      if (!ov || ov.confirmedByManager !== true || ovReason.length < 2) {
        return "در حالت «بپرس/دوباره بگیر» تزریق فقط با تأیید صریح مدیر و دلیل نوشته‌شده ثبت می‌شود.";
      }
      expectedFinal = status === "injected" ? dose.normalFinalUnits : 0;
    } else expectedFinal = 0;
  }
  if (dose.outcome !== "ask" && dose.outcome !== "recheck") {
    delete payload.snackOverride;
  }
  const claimedFormula = num(payload.formulaUnits);
  if (claimedFormula !== null
    && Math.abs(claimedFormula - dose.normalFinalUnits) > 0.001) {
    return "عدد فرمول ذخیره‌شده با فرمول تنظیمات نمی‌خواند و ذخیره نمی‌شود.";
  }
  if (snackSnapshot && typeof snackSnapshot.outcome === "string"
    && snackSnapshot.outcome !== dose.outcome) {
    return "نتیجه قاعده میان‌وعده با سابقه تزریق در دفتر نمی‌خواند و ذخیره نمی‌شود.";
  }
  if (!Number.isFinite(expectedFinal) || !Number.isFinite(dose.normalFinalUnits)
    || Math.abs(expectedFinal - finalUnits) > 0.001) {
    return "عدد نهایی با فرمول تنظیمات نمی‌خواند.";
  }
  if (finalUnits < 0 || finalUnits > MAX_RAPID_UNITS) return "عدد نهایی انسولین غیرعادی است.";
  if (status === "no_insulin" && finalUnits !== 0) {
    return "حساب صفر نیست؛ «بدون انسولین» ثبت نمی‌شود.";
  }
  if (status === "injected" && finalUnits === 0 && num(payload.actualUnits) === 0) {
    return "حساب صفر است؛ با «بدون انسولین» ثبت کن.";
  }
  return validateActualUnitsLocal(payload, finalUnits, step, status);
}

/** M1 local mirror: imported meal trusted only if its regimen snapshot
 * equals the current settings on this phone. */
export function importRegimenMatchesLocal(db: LocalDb, payload: Payload): boolean {
  const s = db.settings;
  const mealKey = typeof payload.meal === "string" ? payload.meal : "";
  const coeffs = (s.coefficients ?? {}) as Record<string, number>;
  const coeff = coeffs[mealKey];
  if (coeff === undefined) return false;
  const eq = (a: unknown, b: number | null) =>
    b !== null && num(a) !== null && Math.abs((num(a) as number) - b) < 1e-9;
  if (!eq(payload.coefficient, coeff)) return false;
  if (!eq(payload.correctionCoefficient, num(s.correctionCoefficient) ?? coeff)) return false;
  if (!eq(payload.threshold, num(s.threshold))) return false;
  if (!eq(payload.correctionDivisor, num(s.correctionDivisor))) return false;
  if (!eq(payload.roundingStep, num(s.roundingStep))) return false;
  if (!eq(payload.hypoThreshold, num(s.hypoThreshold))) return false;
  if (!eq(payload.ketoneThreshold, num(s.ketoneThreshold))) return false;
  const snap = (payload.snackRule && typeof payload.snackRule === "object")
    ? payload.snackRule as Payload : null;
  const currentRule = { ...DEFAULT_SNACK_RULE, ...((s.snackRule as Payload) ?? {}) };
  if (snap?.settings
    && JSON.stringify(snap.settings) !== JSON.stringify(currentRule)) return false;
  const snapLearning = (snap?.learning && typeof snap.learning === "object")
    ? snap.learning as Payload : null;
  const learning = { ...DEFAULT_LEARNING, ...((s.learning as Payload) ?? {}) };
  if (snapLearning?.applyToDose === true && learning.applyToDose !== true) return false;
  const fp = (payload.fatProtein && typeof payload.fatProtein === "object")
    ? payload.fatProtein as Payload : null;
  const currentFp = { ...DEFAULT_FAT_PROTEIN, ...((s.fatProtein as Payload) ?? {}) };
  if (fp?.settings
    && JSON.stringify(fp.settings) !== JSON.stringify(currentFp)) return false;
  if (!fp && (num(payload.fatProteinExtraUnits) ?? 0) > 0) return false;
  return true;
}

function validateEntryLocal(
  db: LocalDb, kind: string, status: string, payload: Payload,
  occurredAtIso: string, strict: boolean, excludeId = 0,
  originalPayload: Payload | null = null,
): string | null {
  if (kind === "meal") {
    return validateMealLocal(db, payload, status, strict, occurredAtIso, excludeId, originalPayload);
  }
  if (kind === "glucose") return validateGlucoseValue(num(payload.glucose));
  if (kind === "basal") return validateBasalUnits(payload, num(db.settings.penStepBasal) ?? 0.5);
  if (kind === "hypo") return validateHypoPayload(payload);
  return null;
}

/** H2/H3 local mirror: ask/recheck override needs the real manager PIN
 * on this phone, never a client-asserted flag. */
async function overrideAuthLocal(
  db: LocalDb, kind: string, status: string, payload: Payload,
  managerPin: string | undefined,
  originalPayload: Payload | null = null,
  originalStatus = "",
): Promise<{ payload: Payload; error: string | null }> {
  const outcomeOf = (p: Payload | null) => {
    const snap = (p?.snackRule && typeof p.snackRule === "object")
      ? p.snackRule as Payload : null;
    return snap?.outcome;
  };
  const blocked = [outcomeOf(payload), outcomeOf(originalPayload)]
    .some((o) => o === "ask" || o === "recheck")
    || (originalStatus === "pending" && payload.meal !== undefined
      && !outcomeOf(payload) && !outcomeOf(originalPayload));
  const staleReason = typeof payload.staleGlucoseOverrideReason === "string"
    ? payload.staleGlucoseOverrideReason.trim() : "";
  const origStaleReason = typeof originalPayload?.staleGlucoseOverrideReason === "string"
    ? originalPayload.staleGlucoseOverrideReason.trim() : "";
  const needed = kind === "meal" && (!!payload.snackOverride
    || (staleReason.length >= 2 && staleReason !== origStaleReason)
    || (blocked && (status === "injected" || status === "no_insulin")));
  if (!needed) return { payload, error: null };
  if (!db.pinHash) {
    return { payload, error: "برای تأیید مدیر اول در تنظیمات رمز مدیر بگذار؛ بدون آن این تزریق ثبت نمی‌شود." };
  }
  if (!managerPin) {
    return { payload, error: "برای تأیید مدیر رمز مدیر را وارد کن تا تأیید واقعی ثبت شود." };
  }
  const gate = await pinGate(db, managerPin);
  if (gate) return { payload, error: gate };
  const ov = (payload.snackOverride && typeof payload.snackOverride === "object")
    ? payload.snackOverride as Payload : {};
  return {
    payload: {
      ...payload,
      snackOverride: {
        ...ov, confirmedByManager: true,
        verifiedActor: "مدیر (رمز مدیر، همین گوشی)",
        authAt: new Date().toISOString(),
      },
      ...(staleReason.length >= 2 ? {
        staleGlucoseOverrideAuth: {
          verifiedActor: "مدیر (رمز مدیر، همین گوشی)",
          authAt: new Date().toISOString(),
        },
      } : {}),
    },
    error: null,
  };
}

/** The local action client: same {action, args} surface as the server. */
export const localApi = {
  async getState(args: {
    limit?: number; offset?: number;
    cursorOccurredAt?: string; cursorId?: number;
  }) {
    const db = loadDb();
    const limit = args.limit ?? 1000;
    const offset = args.offset ?? 0;
    const all = [...db.entries].sort((a, b) => {
      const byTime = b.occurredAt.localeCompare(a.occurredAt);
      return byTime !== 0 ? byTime : b.id - a.id;
    });
    const cursorMs = args.cursorOccurredAt && args.cursorId
      ? new Date(args.cursorOccurredAt).getTime() : NaN;
    const sorted = Number.isFinite(cursorMs)
      ? all.filter((e) => {
          const ms = new Date(e.occurredAt).getTime();
          return ms < cursorMs || (ms === cursorMs && e.id < (args.cursorId ?? 0));
        })
      : all;
    return {
      settings: db.settings, pinSet: !!db.pinHash, isOwner: true,
      access: "family" as const, accessMessage: "", canWrite: true,
      settingsCorrupt: !db.settings.settingsUpdatedAt,
      totalEntries: all.length,
      hasMoreEntries: Number.isFinite(cursorMs)
        ? sorted.length > limit
        : offset + limit < sorted.length,
      entries: Number.isFinite(cursorMs)
        ? sorted.slice(0, limit)
        : sorted.slice(offset, offset + limit),
      favorites: db.favorites, customFoods: db.customFoods,
      usualMeals: db.usualMeals, unknownFoods: db.unknownFoods,
      educationRead: db.educationRead,
      settingsHistory: db.settingsHistory.map((h) => ({
        ...h,
        doctorConfirmedClaimed: h.doctorConfirmedClaimed ?? h.doctorConfirmed,
        corrupt: h.corrupt ?? false,
        before: normalizeSettingsLocal(h.before),
        after: normalizeSettingsLocal(h.after),
      })),
    };
  },

  async addEntry(args: {
    kind: string; status?: string; occurredAt: string;
    payload: Payload; managerPin?: string; clientMutationId?: string;
  }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "addEntry");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    const existingByKey = args.clientMutationId
      ? db.entries.find((e) => e.clientMutationId === args.clientMutationId)
      : undefined;
    if (existingByKey) {
      record(db, args.clientMutationId, existingByKey.id, "addEntry");
      saveDb(db);
      return ok(existingByKey.id, ALREADY);
    }
    const status = args.status ?? "done";
    if (!(KIND_STATUSES[args.kind] ?? []).includes(status)) {
      return fail("وضعیت این ثبت درست نیست و ذخیره نمی‌شود.");
    }
    const at = new Date(args.occurredAt).getTime();
    const timeErr = validateOccurredAtMs(at);
    if (timeErr) return fail(timeErr);
    if (!db.settings.settingsUpdatedAt && (args.kind === "meal" || args.kind === "basal")) {
      return fail("اول دستور پزشک را در تنظیمات مدیر وارد کن؛ بدون آن دوز ذخیره نمی‌شود.");
    }
    const authz = await overrideAuthLocal(
      db, args.kind, status, args.payload, args.managerPin);
    if (authz.error) return fail(authz.error);
    const payload = authz.payload;
    const entryErr = validateEntryLocal(
      db, args.kind, status, payload, args.occurredAt, true);
    if (entryErr) return fail(entryErr);
    const guard = duplicateGuard(db, args.kind, status, args.occurredAt, payload);
    if (guard) return fail(guard, args.kind === "basal" ? "duplicate_basal" : "duplicate_rapid");
    const now = new Date().toISOString();
    const entry: LocalEntry = {
      id: db.nextId++, kind: args.kind, status, occurredAt: args.occurredAt,
      payload, clientMutationId: args.clientMutationId ?? null,
      history: [], deletedAt: null, corrupt: false,
      createdAt: now, updatedAt: now,
    };
    db.entries.push(entry);
    record(db, args.clientMutationId, entry.id, "addEntry");
    saveDb(db);
    return ok(entry.id, "ثبت شد.");
  },

  async updateEntry(args: {
    id: number; status?: string; occurredAt?: string; payload: Payload;
    actor?: string; managerPin?: string; clientMutationId?: string;
  }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "updateEntry");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    const entry = db.entries.find((e) => e.id === args.id);
    if (!entry) return fail("این ثبت پیدا نشد.");
    if (entry.corrupt) {
      return fail("این ثبت خوانا نیست و ویرایشش ذخیره نمی‌شود؛ با مدیر بررسی‌اش کن.");
    }
    const nextStatus = args.status ?? entry.status;
    if (!(KIND_STATUSES[entry.kind] ?? []).includes(nextStatus)) {
      return fail("وضعیت این ثبت درست نیست و ذخیره نمی‌شود.");
    }
    const nextOccurredAt = args.occurredAt ?? entry.occurredAt;
    const timeErr = validateOccurredAtMs(new Date(nextOccurredAt).getTime());
    if (timeErr) return fail(timeErr);
    if (!db.settings.settingsUpdatedAt
      && (entry.kind === "meal" || entry.kind === "basal")) {
      return fail("اول دستور پزشک را در تنظیمات مدیر وارد کن؛ بدون آن دوز ذخیره نمی‌شود.");
    }
    const authz = await overrideAuthLocal(
      db, entry.kind, nextStatus, args.payload, args.managerPin,
      entry.payload, entry.status);
    if (authz.error) return fail(authz.error);
    const payload = authz.payload;
    const entryErr = validateEntryLocal(
      db, entry.kind, nextStatus, payload, nextOccurredAt, false,
      entry.id, entry.payload);
    if (entryErr) return fail(entryErr);
    const moved = nextOccurredAt !== entry.occurredAt
      || nextStatus !== entry.status;
    const staleReasonKeys = moved
      ? ["duplicateReason", "overrideReason"].filter((key) =>
          (typeof payload[key] === "string" ? (payload[key] as string).trim() : "")
          === (typeof entry.payload[key] === "string"
            ? (entry.payload[key] as string).trim() : ""))
      : [];
    const guard = duplicateGuard(
      db, entry.kind, nextStatus, nextOccurredAt, payload, entry.id,
      staleReasonKeys);
    if (guard) return fail(guard, entry.kind === "basal" ? "duplicate_basal" : "duplicate_rapid");
    entry.history.push({
      at: new Date().toISOString(), actor: "خانواده (همین گوشی)",
      actorLabel: args.actor ?? "خانواده",
      action: "edit", previousPayload: entry.payload,
      previousStatus: entry.status, previousOccurredAt: entry.occurredAt,
    });
    entry.status = nextStatus;
    entry.occurredAt = nextOccurredAt;
    entry.payload = payload;
    entry.updatedAt = new Date().toISOString();
    record(db, args.clientMutationId, entry.id, "updateEntry");
    saveDb(db);
    return ok(entry.id, "اصلاح شد.");
  },

  async deleteEntry(args: {
    id: number; restore?: boolean; actor?: string; reason?: string;
    clientMutationId?: string;
  }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "deleteEntry");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    const entry = db.entries.find((e) => e.id === args.id);
    if (!entry) return fail("این ثبت پیدا نشد.");
    entry.history.push({
      at: new Date().toISOString(), actor: "خانواده (همین گوشی)",
      actorLabel: args.actor ?? "خانواده",
      action: args.restore ? "restore" : "delete", reason: args.reason ?? "",
    });
    entry.deletedAt = args.restore ? null : new Date().toISOString();
    entry.updatedAt = new Date().toISOString();
    record(db, args.clientMutationId, entry.id, "deleteEntry");
    saveDb(db);
    return ok(entry.id, args.restore ? "برگردانده شد." : "حذف شد.");
  },

  async verifyPin(args: { pin: string }) {
    const db = loadDb();
    const gate = await pinGate(db, args.pin);
    return gate ? { ok: false, message: gate } : { ok: true, message: "" };
  },

  async setPin(args: { pin: string; currentPin?: string }) {
    if (!args.pin || args.pin.length < 6 || args.pin.length > 12) {
      return fail("رمز مدیر باید حداقل ۶ رقم باشد.");
    }
    const db = loadDb();
    if (db.pinHash) {
      const gate = await pinGate(db, args.currentPin ?? "");
      if (gate) return fail(gate);
    }
    db.pinHash = await hashPin(args.pin);
    db.pinFailedCount = 0;
    db.pinLockCount = 0;
    db.pinLockedUntil = null;
    saveDb(db);
    return ok(null, "رمز مدیر ثبت شد.");
  },

  async updateSettings(args: {
    settings: Payload; pin?: string; actor?: string; reason: string;
    doctorConfirmed: boolean; expectedSettingsUpdatedAt?: string | null;
  }) {
    const db = loadDb();
    if (!db.pinHash) {
      return fail("اول رمز مدیر (حداقل ۶ رقم) را بگذار؛ بدون رمز، تنظیمات پزشک ذخیره نمی‌شود.");
    }
    const gate = await pinGate(db, args.pin ?? "");
    if (gate) return fail(gate);
    const learningIn = { ...DEFAULT_LEARNING, ...((args.settings.learning as Payload) ?? {}) };
    if (learningIn.aiEnabled === true && !learningIn.aiConsentAt) {
      return fail("برای تحلیل پدرام اول رضایت را در تنظیمات تأیید کن.");
    }
    /* Fixed-coefficient mode applied here, mirroring the server: stored
       per-meal coefficients always equal the one fixed number shown. */
    /* Older settings may carry fixed mode with fixedCoefficient 0 and
       four equal per-meal coefficients: derive the fixed number from
       them instead of flattening a valid order to zero. */
    const coeffIn = (args.settings.coefficients ?? {}) as Payload;
    const fixedRaw = typeof args.settings.fixedCoefficient === "number"
      ? args.settings.fixedCoefficient : 0;
    const derivedFixed = fixedRaw > 0 ? fixedRaw
      : (typeof coeffIn.breakfast === "number" && coeffIn.breakfast > 0
        && coeffIn.breakfast === coeffIn.lunch
        && coeffIn.lunch === coeffIn.dinner
        && coeffIn.dinner === coeffIn.snack
        ? coeffIn.breakfast : fixedRaw);
    const settingsIn: Payload = args.settings.useFixedCoefficient === true
      ? {
        ...args.settings,
        fixedCoefficient: derivedFixed,
        coefficients: {
          breakfast: derivedFixed, lunch: derivedFixed,
          dinner: derivedFixed, snack: derivedFixed,
        },
      }
      : args.settings;
    const settingsErr = validateSettingsLocal(settingsIn);
    if (settingsErr) return fail(settingsErr);
    if (args.expectedSettingsUpdatedAt === undefined) {
      return fail("نسخه تنظیمات مشخص نیست و این ذخیره انجام نشد. صفحه را تازه کن و دوباره ذخیره کن.");
    }
    const expected = args.expectedSettingsUpdatedAt;
    if (expected !== (db.settings.settingsUpdatedAt as string | null)) {
      return fail("تنظیمات عوض شده و این ذخیره انجام نشد تا عددهای تازه بازنویسی نشوند. صفحه را تازه کن و دوباره ذخیره کن.");
    }
    const before = db.settings;
    const after = { ...settingsIn, settingsUpdatedAt: new Date().toISOString() };
    db.settings = after;
    db.settingsHistory.unshift({
      id: db.nextId++, changedAt: new Date().toISOString(),
      actor: "مدیر (همین گوشی)",
      reason: args.reason
        + (learningIn.aiEnabled === true
          && ((before.learning as Payload | undefined)?.aiEnabled !== true)
          ? " | رضایت تحلیل ثبت شد (ارائه‌دهنده: پدرام Muse؛ بررسی دفتر کامل خانواده)"
          : ""),
      doctorConfirmed: args.doctorConfirmed,
      doctorConfirmedClaimed: args.doctorConfirmed,
      corrupt: false, before, after,
    });
    saveDb(db);
    return ok(null, "تنظیمات ذخیره شد.");
  },

  async toggleFavorite(args: {
    foodId: string; desired?: boolean; clientMutationId?: string;
  }) {
    const db = loadDb();
    const has = db.favorites.includes(args.foodId);
    if (args.desired !== undefined) {
      db.favorites = args.desired
        ? (has ? db.favorites : [...db.favorites, args.foodId])
        : db.favorites.filter((f) => f !== args.foodId);
      record(db, args.clientMutationId, null, "toggleFavorite");
      saveDb(db);
      return { ok: true, favorite: args.desired };
    }
    const favAlready = processed(db, args.clientMutationId, "toggleFavorite");
    if (favAlready?.mismatch) return { ok: false, favorite: false };
    if (favAlready) {
      return { ok: true, favorite: has };
    }
    db.favorites = has
      ? db.favorites.filter((f) => f !== args.foodId)
      : [...db.favorites, args.foodId];
    record(db, args.clientMutationId, null, "toggleFavorite");
    saveDb(db);
    return { ok: true, favorite: !has };
  },

  async saveUsualMeal(args: {
    name: string; items: Payload[]; clientMutationId?: string;
  }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "saveUsualMeal");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    if (!args.name?.trim() || args.name.trim().length > 80
      || !Array.isArray(args.items) || args.items.length < 1
      || args.items.length > 30) {
      return fail("وعده همیشگی کامل نیست و ذخیره نمی‌شود.");
    }
    for (const it of args.items) {
      const foodId = typeof it.foodId === "string" ? it.foodId : "";
      const factor = num(it.factor);
      if (!foodId || factor === null || factor <= 0 || factor > 100) {
        return fail("یکی از غذاهای وعده همیشگی درست نیست.");
      }
      if (!foodId.startsWith("custom:") && !foodId.startsWith("unknown:")
        && BANK_FOOD_UNITS[foodId] === undefined) {
        return fail("یکی از غذاهای وعده همیشگی در بانک غذا نیست.");
      }
    }
    const meal = { id: db.nextId++, name: args.name.trim(), items: args.items };
    db.usualMeals.push(meal);
    record(db, args.clientMutationId, meal.id, "saveUsualMeal");
    saveDb(db);
    return ok(meal.id, "وعده همیشگی ذخیره شد.");
  },

  async deleteUsualMeal(args: { id: number; clientMutationId?: string }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "deleteUsualMeal");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    db.usualMeals = db.usualMeals.filter((m) => m.id !== args.id);
    record(db, args.clientMutationId, args.id, "deleteUsualMeal");
    saveDb(db);
    return ok(args.id, "حذف شد.");
  },

  async addCustomFood(args: {
    clientKey: string; name: string; labelCarbsG: number;
    labelFatG?: number | null; labelProteinG?: number | null;
    labelAmount: number; labelUnit: string; zeroCarbsConfirmed?: boolean;
    clientMutationId?: string;
  }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "addCustomFood");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    const labelUnits = ["gram", "ml", "piece", "glass", "package", "spoon"];
    if (!args.clientKey || args.clientKey.length < 8 || args.clientKey.length > 80
      || !args.name?.trim() || args.name.trim().length > 80
      || num(args.labelCarbsG) === null || args.labelCarbsG < 0
      || args.labelCarbsG > 1000
      || num(args.labelAmount) === null || args.labelAmount <= 0
      || args.labelAmount > 100000
      || !labelUnits.includes(args.labelUnit)) {
      return fail("عددهای برچسب خوراکی درست نیست و ذخیره نمی‌شود.");
    }
    if (args.labelCarbsG === 0 && !args.zeroCarbsConfirmed) {
      return fail("کربوهیدرات صفر فقط با تأیید صریح «روی برچسب کربوهیدرات کل: ۰ نوشته» ذخیره می‌شود.");
    }
    if ((args.labelUnit === "gram" || args.labelUnit === "ml")
      && args.labelCarbsG > args.labelAmount) {
      return fail("کربوهیدرات از وزن خود خوراکی بیشتر شده؛ عدد برچسب یا مقدارش را دوباره چک کن.");
    }
    if (args.labelUnit !== "gram" && args.labelUnit !== "ml"
      && args.labelCarbsG / args.labelAmount > 500) {
      return fail("عدد کربوهیدرات برچسب غیرعادی است و ذخیره نمی‌شود.");
    }
    for (const [value, label] of [
      [args.labelFatG, "چربی"], [args.labelProteinG, "پروتئین"],
    ] as const) {
      if (value === null || value === undefined) continue;
      if (num(value) === null || value < 0 || value > 1000
        || ((args.labelUnit === "gram" || args.labelUnit === "ml")
          && value > args.labelAmount)
        || (args.labelUnit !== "gram" && args.labelUnit !== "ml"
          && value / args.labelAmount > 500)) {
        return fail(`عدد ${label} برچسب غیرعادی است و ذخیره نمی‌شود.`);
      }
    }
    if (!db.customFoods.some((c) => c.clientKey === args.clientKey)) {
      db.customFoods.push({
        clientKey: args.clientKey, name: args.name,
        labelCarbsG: args.labelCarbsG,
        labelFatG: args.labelFatG ?? null,
        labelProteinG: args.labelProteinG ?? null,
        labelAmount: args.labelAmount,
        labelUnit: args.labelUnit, zeroConfirmed: args.zeroCarbsConfirmed === true,
      });
    }
    record(db, args.clientMutationId, null, "addCustomFood");
    saveDb(db);
    return ok(null, "خوراکی به «خوراکی‌های من» اضافه شد.");
  },

  async deleteCustomFood(args: { clientKey: string; clientMutationId?: string }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "deleteCustomFood");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    db.customFoods = db.customFoods.filter((c) => c.clientKey !== args.clientKey);
    record(db, args.clientMutationId, null, "deleteCustomFood");
    saveDb(db);
    return ok(null, "حذف شد.");
  },

  async addUnknownFood(args: {
    clientKey: string; name: string; eaten: number; unitFa: string;
    clientMutationId?: string;
  }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "addUnknownFood");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    if (!args.clientKey || args.clientKey.length < 8
      || !args.name?.trim() || args.name.trim().length > 80
      || num(args.eaten) === null || args.eaten <= 0 || args.eaten > 100000
      || !args.unitFa?.trim() || args.unitFa.trim().length > 20) {
      return fail("خوراکی نامشخص کامل نیست و ذخیره نمی‌شود.");
    }
    const existing = db.unknownFoods.find((u) => u.name === args.name.trim());
    if (existing) { existing.eaten = args.eaten; existing.unitFa = args.unitFa; }
    else db.unknownFoods.push({ ...args });
    record(db, args.clientMutationId, null, "addUnknownFood");
    saveDb(db);
    return ok(null, "خوراکی نامشخص برای دفعات بعد نگه داشته شد.");
  },

  async updateUnknownFood(args: {
    clientKey: string; name: string; eaten: number; unitFa: string;
    clientMutationId?: string;
  }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "updateUnknownFood");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    const clash = db.unknownFoods.find(
      (u) => u.name === args.name && u.clientKey !== args.clientKey);
    if (clash) return fail("خوراکی نامشخص دیگری با همین اسم هست؛ اسم را کمی فرق بده.");
    const row = db.unknownFoods.find((u) => u.clientKey === args.clientKey);
    if (!row) return fail("این خوراکی نامشخص پیدا نشد.");
    row.name = args.name; row.eaten = args.eaten; row.unitFa = args.unitFa;
    record(db, args.clientMutationId, null, "updateUnknownFood");
    saveDb(db);
    return ok(null, "خوراکی نامشخص اصلاح شد.");
  },

  async deleteUnknownFood(args: { clientKey: string; clientMutationId?: string }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "deleteUnknownFood");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    db.unknownFoods = db.unknownFoods.filter((u) => u.clientKey !== args.clientKey);
    record(db, args.clientMutationId, null, "deleteUnknownFood");
    saveDb(db);
    return ok(null, "حذف شد.");
  },

  async markEducation(args: { cardId: string; clientMutationId?: string }) {
    const db = loadDb();
    const already = processed(db, args.clientMutationId, "markEducation");
    if (already?.mismatch) return fail(MUTATION_MISMATCH_MSG_LOCAL);
    if (already) return ok(already.resultId, ALREADY);
    if (!db.educationRead.includes(args.cardId)) db.educationRead.push(args.cardId);
    record(db, args.clientMutationId, null, "markEducation");
    saveDb(db);
    return ok(null, "خوانده شد.");
  },

  async importBackup(args: {
    pin?: string;
    entries: {
      kind: string; status: string; occurredAt: string;
      payload: Payload; clientMutationId: string | null;
    }[];
    unknownFoods?: { clientKey?: string; name: string; eaten: number; unitFa: string }[];
    customFoods?: {
      clientKey: string; name: string; labelCarbsG: number;
      labelFatG?: number | null; labelProteinG?: number | null;
      labelAmount: number; labelUnit: string; zeroConfirmed?: boolean;
    }[];
    favorites?: string[];
    usualMeals?: { name: string; items: Payload[] }[];
    educationRead?: string[];
  }) {
    const db = loadDb();
    if (db.pinHash) {
      const gate = await pinGate(db, args.pin ?? "");
      if (gate) return { ok: false, message: gate, imported: 0, skipped: 0 };
    }
    for (const c of args.customFoods ?? []) {
      const labelUnits = ["gram", "ml", "piece", "glass", "package", "spoon"];
      const bad = !c.clientKey || c.clientKey.length < 8 || !c.name?.trim()
        || num(c.labelCarbsG) === null || c.labelCarbsG < 0 || c.labelCarbsG > 1000
        || num(c.labelAmount) === null || c.labelAmount <= 0
        || !labelUnits.includes(c.labelUnit)
        || (c.labelCarbsG === 0 && !c.zeroConfirmed)
        || ((c.labelUnit === "gram" || c.labelUnit === "ml")
          && (c.labelCarbsG > c.labelAmount
            || (c.labelFatG ?? 0) > c.labelAmount
            || (c.labelProteinG ?? 0) > c.labelAmount))
        || (c.labelUnit !== "gram" && c.labelUnit !== "ml"
          && (c.labelCarbsG / c.labelAmount > 500
            || (c.labelFatG ?? 0) / c.labelAmount > 500
            || (c.labelProteinG ?? 0) / c.labelAmount > 500));
      if (bad || db.customFoods.some((x) => x.clientKey === c.clientKey)) continue;
      db.customFoods.push({
        clientKey: c.clientKey, name: c.name, labelCarbsG: c.labelCarbsG,
        labelFatG: c.labelFatG ?? null, labelProteinG: c.labelProteinG ?? null,
        labelAmount: c.labelAmount, labelUnit: c.labelUnit,
        zeroConfirmed: c.zeroConfirmed === true,
      });
    }
    let imported = 0;
    let skipped = 0;
    let unverified = 0;
    /* Ascending order: a snack whose outcome depended on lunch IOB
       must be revalidated after lunch exists (audit D3). */
    const sortedEntries = [...args.entries].sort(
      (a, b) => a.occurredAt.localeCompare(b.occurredAt));
    for (const e of sortedEntries) {
      if (!(KIND_STATUSES[e.kind] ?? []).includes(e.status)
        || validateOccurredAtMs(new Date(e.occurredAt).getTime(), 3650)) {
        skipped += 1; continue;
      }
      if (e.clientMutationId
        && db.entries.some((x) => x.clientMutationId === e.clientMutationId)) {
        skipped += 1; continue;
      }
      // B7/D6: no-key rows dedupe by content fingerprint.
      if (!e.clientMutationId && db.entries.some((x) =>
        !x.clientMutationId && x.kind === e.kind && x.status === e.status
        && x.occurredAt === e.occurredAt
        && canonicalJsonLocal(stripImportFlags(x.payload))
          === canonicalJsonLocal(stripImportFlags(e.payload)))) {
        skipped += 1; continue;
      }
      let payload: Payload = { ...e.payload };
      let err = validateEntryLocal(db, e.kind, e.status, payload, e.occurredAt, false);
      if (err && e.kind === "meal") {
        const fu = num(payload.finalUnits);
        if (validateGlucoseValue(num(payload.glucose)) || fu === null
          || fu < 0 || fu > MAX_RAPID_UNITS || !Array.isArray(payload.items)) {
          skipped += 1; continue;
        }
      } else if (err) { skipped += 1; continue; }
      if (!err && e.kind === "meal" && !importRegimenMatchesLocal(db, payload)) {
        err = "دستور ذخیره‌شده با تنظیمات فعلی نمی‌خواند";
      }
      if (!err && ((e.kind === "meal" && e.status === "injected")
        || e.kind === "basal")) {
        err = duplicateGuard(db, e.kind, e.status, e.occurredAt, payload);
        if (err && e.kind === "basal") { skipped += 1; continue; }
      }
      if (err) { payload = { ...payload, unverifiedImport: true }; unverified += 1; }
      const now = new Date().toISOString();
      db.entries.push({
        id: db.nextId++, kind: e.kind, status: e.status,
        occurredAt: e.occurredAt, payload,
        clientMutationId: e.clientMutationId, history: [], deletedAt: null,
        corrupt: false, createdAt: now, updatedAt: now,
      });
      imported += 1;
    }
    let unknowns = 0;
    for (const u of args.unknownFoods ?? []) {
      const existing = db.unknownFoods.find((x) => x.name === u.name);
      if (existing) { existing.eaten = u.eaten; existing.unitFa = u.unitFa; }
      else {
        db.unknownFoods.push({
          clientKey: u.clientKey && u.clientKey.length >= 8
            ? u.clientKey : `backup-${db.nextId++}`,
          name: u.name, eaten: u.eaten, unitFa: u.unitFa,
        });
      }
      unknowns += 1;
    }
    for (const id of args.favorites ?? []) {
      if (typeof id === "string" && !db.favorites.includes(id)) {
        db.favorites.push(id);
      }
    }
    for (const u of args.usualMeals ?? []) {
      if (u && typeof u.name === "string" && Array.isArray(u.items)
        && !db.usualMeals.some((x) => x.name === u.name)) {
        db.usualMeals.push({ id: db.nextId++, name: u.name, items: u.items });
      }
    }
    for (const id of args.educationRead ?? []) {
      if (typeof id === "string" && !db.educationRead.includes(id)) {
        db.educationRead.push(id);
      }
    }
    saveDb(db);
    return {
      ok: true, imported, skipped,
      message: `${imported} ثبت برگشت؛ ${skipped} ثبت تکراری یا نامعتبر رد شد.`
        + (unverified > 0
          ? ` ${unverified} ثبت «بازبینی‌نشده» علامت خورد و در یادگیری و حساب دوز استفاده نمی‌شود.` : "")
        + (unknowns > 0 ? ` ${unknowns} خوراکی نامشخص هم برگشت.` : ""),
    };
  },

  async analyzePatterns() {
    return {
      ok: false,
      message: "درخواست تحلیل فقط وقتی گوشی به سرور خانواده وصل است ثبت می‌شود؛ اول جفت‌سازی و اتصال را بررسی کن. هسته یادگیری محلی کامل کار می‌کند.",
    };
  },

  async updateLearningState(args: {
    pin?: string;
    dismissedSuggestionIds?: string[];
    aiSuggestion?: { id: string; status: string };
    expectedSettingsUpdatedAt?: string | null;
  }) {
    const db = loadDb();
    if (db.pinHash) {
      const gate = await pinGate(db, args.pin ?? "");
      if (gate) return { ok: false, message: gate };
    }
    if (args.expectedSettingsUpdatedAt !== undefined
      && args.expectedSettingsUpdatedAt
        !== (db.settings.settingsUpdatedAt as string | null)) {
      return {
        ok: false,
        message: "تنظیمات هم‌زمان عوض شد؛ این تغییر ذخیره نشد. صفحه را تازه کن و دوباره بزن.",
      };
    }
    if (args.dismissedSuggestionIds
      && (!Array.isArray(args.dismissedSuggestionIds)
        || args.dismissedSuggestionIds.length > 100
        || args.dismissedSuggestionIds.some(
          (x) => typeof x !== "string" || x.length > 80))) {
      return { ok: false, message: "فهرست پیشنهادها درست نیست." };
    }
    const learning = {
      ...DEFAULT_LEARNING,
      ...((db.settings.learning as Payload | undefined) ?? {}),
    } as Payload;
    if (args.dismissedSuggestionIds) {
      learning.dismissedSuggestionIds = args.dismissedSuggestionIds;
    }
    if (args.aiSuggestion
      && !["pending", "accepted", "rejected"].includes(args.aiSuggestion.status)) {
      return { ok: false, message: "وضعیت پیشنهاد درست نیست." };
    }
    if (args.aiSuggestion) {
      const ai = learning.aiAnalysis as Payload | null | undefined;
      if (ai && Array.isArray(ai.suggestions)) {
        learning.aiAnalysis = {
          ...ai,
          suggestions: (ai.suggestions as Payload[]).map((x) =>
            x.id === args.aiSuggestion?.id
              ? { ...x, status: args.aiSuggestion?.status } : x),
        };
      }
    }
    db.settings = { ...db.settings, learning };
    saveDb(db);
    return { ok: true, message: "ثبت شد." };
  },

  async getSourcePackage() {
    return {
      ok: false,
      message: "بسته سورس داخل APK نیست؛ از نسخه Muse یا فایل سورس جدا بگیرش.",
      files: [] as { path: string; content: string }[],
    };
  },
};

/** Read-only snapshot of this phone's local log for the first-connection
 *  merge into the family server. Entries keep their clientMutationId so
 *  the server's idempotency makes re-sending safe (no duplicates). */
export function readLocalLogForMerge() {
  const db = loadDb();
  return {
    entries: db.entries.filter((e) => !e.deletedAt),
    settings: db.settings,
    settingsUpdatedAt: (db.settings.settingsUpdatedAt as string | null) ?? null,
    customFoods: db.customFoods,
    unknownFoods: db.unknownFoods,
    favorites: db.favorites,
    usualMeals: db.usualMeals,
    educationRead: db.educationRead,
  };
}
