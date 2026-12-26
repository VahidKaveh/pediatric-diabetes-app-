import { defineAction, z, type ActionsModule, type Ctx } from "@hatch/space-sdk";
import { asc, desc, eq, sql } from "drizzle-orm";
import { BANK_CARBS_G, BANK_FAT_PROTEIN, BANK_FOOD_UNITS } from "./food-units";
import * as schema from "./schema";
import { DEFAULT_SNACK_RULE, type SnackRuleSettings } from "./snack-rule";
import { calculateDose, type MealKey } from "./dose-engine";
import { validateSettingsFields } from "./settings-validation";
import { computeLearning, DEFAULT_LEARNING, snackBiasUnits } from "./learning";
import { sourcePackageFiles } from "./source-texts";
import {
  DEFAULT_FAT_PROTEIN, summarizeFatProtein,
  type FatProteinItemInput,
} from "./fat-protein";

export const DEFAULT_SETTINGS = {
  // PLACEHOLDERS ONLY in this exported source: the family's doctor order
  // is medical data and was removed. The manager enters the real order in
  // manager settings; do not run a family log on these numbers.
  childName: "", childBirthdateJalali: "",
  basalUnits: 0,
  basalTime: "00:00",
  coefficients: { breakfast: 0, lunch: 0, dinner: 0, snack: 0 },
  useFixedCoefficient: true,
  fixedCoefficient: 0,
  correctionCoefficient: null as number | null,
  threshold: 150,
  correctionDivisor: 100,
  roundingStep: 1,
  penStepBasal: 1,
  exactThresholdBehavior: "down" as "down" | "up",
  exactThresholdDoctorConfirmed: false,
  hypoThreshold: 70,
  hypoMinutes: 15,
  hypoTreatment: "",
  childWeightKg: null as number | null,
  glucagonDoseFa: "", glucagonExpiryDate: "",
  sickDayPlanFa: "", exercisePlanFa: "", bedtimePlanFa: "",
  ketoneThreshold: 250,
  ketonePersistenceMinutes: 120,
  ketoneTestOnFirstHigh: false,
  ketoneDoctorConfirmed: false,
  askContactName: "",
  duplicateHours: 3,
  bedtimeTime: "22:00",
  nightCheckEnabled: false,
  nightCheckTime: "03:00",
  twoHourMinutes: 120,
  reminders: { basal: true, beforeMeal: true, twoHour: true, bedtime: true, night: false },
  doctorQuestions: "",
  snackRule: { ...DEFAULT_SNACK_RULE },
  fatProtein: { ...DEFAULT_FAT_PROTEIN },
  learning: {
    enabled: true, applyToDose: false, doctorConfirmed: false,
    resetAt: null as string | null, aiEnabled: false,
    aiConsentAt: null as string | null,
    dismissedSuggestionIds: [] as string[],
    aiPending: null as null | { requestedAt: string },
    aiAnalysis: null as null | {
      atIso: string; summaryFa: string;
      suggestions: { id: string; textFa: string; status: "pending" | "accepted" | "rejected" }[];
    },
  },
  alarms: {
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
  },
  emergency: { doctorName: "", doctorPhone: "", parentPhone: "", hospital: "", notes: "" },
  supplies: {
    rapidPens: 0, basalPens: 0, strips: 0, needles: 0,
    lowStrips: 20, lowNeedles: 20,
    penOpenedDate: "", penExpiryDate: "", stripExpiryDate: "", countedAt: "",
  },
  settingsUpdatedAt: null as string | null,
};

/** Neutral placeholder settings for denied viewers: the family's doctor
 *  order is medical data and is never sent to a public/wrong account. */
const DENIED_SETTINGS = {
  ...DEFAULT_SETTINGS,
  threshold: 0, correctionDivisor: 100, roundingStep: 1, penStepBasal: 1,
  correctionCoefficient: null, exactThresholdBehavior: "down" as const,
  exactThresholdDoctorConfirmed: false, hypoThreshold: 70, hypoMinutes: 15,
  ketoneThreshold: 250, ketonePersistenceMinutes: 120,
  ketoneTestOnFirstHigh: false, ketoneDoctorConfirmed: false,
  duplicateHours: 3, bedtimeTime: "00:00", nightCheckEnabled: false,
  nightCheckTime: "00:00", twoHourMinutes: 120,
  reminders: { basal: false, beforeMeal: false, twoHour: false, bedtime: false, night: false },
  alarms: {
    sound: false, vibrate: false, repeatMinutes: 15,
    fasting: { enabled: false, time: "00:00" },
    beforeLunch: { enabled: false, time: "00:00" },
    beforeSnack: { enabled: false, time: "00:00" },
    beforeDinner: { enabled: false, time: "00:00" },
    bedtime: { enabled: false, time: "00:00" },
    night: { enabled: false, time: "00:00" },
    basal: { enabled: false }, twoHourAfterMeal: { enabled: false },
    hypoRetest: { enabled: false },
  },
  childWeightKg: null, glucagonDoseFa: "", glucagonExpiryDate: "",
  sickDayPlanFa: "", exercisePlanFa: "", bedtimePlanFa: "",
  basalUnits: 0, basalTime: "00:00",
  coefficients: { breakfast: 0, lunch: 0, dinner: 0, snack: 0 },
  useFixedCoefficient: true, fixedCoefficient: 0,
  childName: "", childBirthdateJalali: "", hypoTreatment: "", doctorQuestions: "", askContactName: "",
  snackRule: { ...DEFAULT_SNACK_RULE, enabled: false },
  fatProtein: { ...DEFAULT_FAT_PROTEIN, enabled: false, lateCheckEnabled: false, doseAdjustmentEnabled: false, extraInsulinUnits: 0 },
  learning: { ...DEFAULT_LEARNING, enabled: false, applyToDose: false, aiEnabled: false },
  emergency: { doctorName: "", doctorPhone: "", parentPhone: "", hospital: "", notes: "" },
  supplies: {
    rapidPens: 0, basalPens: 0, strips: 0, needles: 0,
    lowStrips: 0, lowNeedles: 0, penOpenedDate: "", penExpiryDate: "", stripExpiryDate: "", countedAt: "",
  },
};

const settingsSchema = z.object({
  childName: z.string().trim().max(40).default(""),
  childBirthdateJalali: z.string().trim().max(10).regex(/^(\d{4}-\d{2}-\d{2})?$/).default(""),
  basalUnits: z.number().min(0).max(100),
  basalTime: z.string().regex(/^\d{2}:\d{2}$/),
  coefficients: z.object({
    breakfast: z.number().min(0).max(10),
    lunch: z.number().min(0).max(10),
    dinner: z.number().min(0).max(10),
    snack: z.number().min(0).max(10),
  }),
  useFixedCoefficient: z.boolean().default(true),
  fixedCoefficient: z.number().min(0).max(10).default(0),
  correctionCoefficient: z.number().min(0).max(10).nullable(),
  threshold: z.number().min(50).max(400),
  correctionDivisor: z.number().min(10).max(1000),
  roundingStep: z.number().min(0.1).max(5),
  penStepBasal: z.number().min(0.1).max(5).default(1),
  exactThresholdBehavior: z.enum(["down", "up"]),
  exactThresholdDoctorConfirmed: z.boolean(),
  hypoThreshold: z.number().min(40).max(120),
  ketoneThreshold: z.number().min(140).max(600),
  ketonePersistenceMinutes: z.number().int().min(30).max(360).default(120),
  ketoneTestOnFirstHigh: z.boolean().default(false),
  ketoneDoctorConfirmed: z.boolean(),
  askContactName: z.string().trim().max(40),
  hypoMinutes: z.number().int().min(5).max(60),
  hypoTreatment: z.string().max(500),
  childWeightKg: z.number().min(5).max(200).nullable().default(null),
  glucagonDoseFa: z.string().max(200).default(""),
  glucagonExpiryDate: z.string().max(20).default(""),
  sickDayPlanFa: z.string().max(1000).default(""),
  exercisePlanFa: z.string().max(1000).default(""),
  bedtimePlanFa: z.string().max(1000).default(""),
  duplicateHours: z.number().min(0.5).max(12),
  bedtimeTime: z.string().regex(/^\d{2}:\d{2}$/),
  nightCheckEnabled: z.boolean(),
  nightCheckTime: z.string().regex(/^\d{2}:\d{2}$/),
  twoHourMinutes: z.number().int().min(30).max(360),
  reminders: z.object({
    basal: z.boolean(), beforeMeal: z.boolean(), twoHour: z.boolean(),
    bedtime: z.boolean(), night: z.boolean(),
  }),
  doctorQuestions: z.string().max(2000),
  snackRule: z.object({
    enabled: z.boolean(),
    doctorConfirmed: z.boolean(),
    maxFoodUnits: z.number().min(0).max(2),
    glucoseMin: z.number().min(40).max(150),
    glucoseMax: z.number().min(80).max(250),
    minMinutesSinceRapid: z.number().int().min(0).max(360),
    insulinDurationHours: z.number().min(1).max(6),
    mode: z.enum(["cover", "subtract"]),
  }),
  fatProtein: z.object({
    enabled: z.boolean(),
    lateCheckEnabled: z.boolean(),
    lateCheckMinutes: z.number().int().min(180).max(300),
    doseAdjustmentEnabled: z.boolean(),
    doctorConfirmed: z.boolean(),
    extraInsulinUnits: z.number().min(0).max(5),
  }).default({ ...DEFAULT_FAT_PROTEIN }),
  learning: z.object({
    enabled: z.boolean(),
    applyToDose: z.boolean().default(false),
    doctorConfirmed: z.boolean().default(false),
    resetAt: z.string().max(40).nullable(),
    aiEnabled: z.boolean(),
    aiConsentAt: z.string().max(40).nullable().default(null),
    dismissedSuggestionIds: z.array(z.string().max(80)).max(100),
    aiPending: z.object({ requestedAt: z.string().max(40) }).nullable().default(null),
    aiAnalysis: z.object({
      atIso: z.string().max(40),
      summaryFa: z.string().max(4000),
      suggestions: z.array(z.object({
        id: z.string().max(80), textFa: z.string().max(600),
        status: z.enum(["pending", "accepted", "rejected"]),
      })).max(20),
    }).nullable(),
  }),
  alarms: z.object({
    sound: z.boolean(), vibrate: z.boolean(),
    repeatMinutes: z.number().int().min(1).max(120),
    fasting: z.object({ enabled: z.boolean(), time: z.string().regex(/^\d{2}:\d{2}$/) }), beforeLunch: z.object({ enabled: z.boolean(), time: z.string().regex(/^\d{2}:\d{2}$/) }), beforeSnack: z.object({ enabled: z.boolean(), time: z.string().regex(/^\d{2}:\d{2}$/) }),
    beforeDinner: z.object({ enabled: z.boolean(), time: z.string().regex(/^\d{2}:\d{2}$/) }), bedtime: z.object({ enabled: z.boolean(), time: z.string().regex(/^\d{2}:\d{2}$/) }), night: z.object({ enabled: z.boolean(), time: z.string().regex(/^\d{2}:\d{2}$/) }),
    basal: z.object({ enabled: z.boolean() }),
    twoHourAfterMeal: z.object({ enabled: z.boolean() }),
    hypoRetest: z.object({ enabled: z.boolean() }),
  }),
  emergency: z.object({
    doctorName: z.string().max(120), doctorPhone: z.string().max(40),
    parentPhone: z.string().max(40), hospital: z.string().max(200),
    notes: z.string().max(1000),
  }),
  supplies: z.object({
    rapidPens: z.number().int().min(0).max(100),
    basalPens: z.number().int().min(0).max(100),
    strips: z.number().int().min(0).max(10000),
    needles: z.number().int().min(0).max(10000),
    lowStrips: z.number().int().min(0).max(1000),
    lowNeedles: z.number().int().min(0).max(1000),
    penOpenedDate: z.string().max(20), penExpiryDate: z.string().max(20),
    stripExpiryDate: z.string().max(20),
    countedAt: z.string().max(40).default(""),
  }),
  settingsUpdatedAt: z.string().nullable(),
});

/** Stored settings from before a field existed merge over the defaults,
 *  nested objects included, instead of reading as corrupt. */
function mergeSettings(raw: unknown): unknown {
  const r = (raw && typeof raw === "object" ? raw : {}) as Record<string, unknown>;
  const coefficients = {
    ...DEFAULT_SETTINGS.coefficients, ...(r.coefficients as object ?? {}),
  };
  /* Settings saved before the fixed-coefficient tick existed: four equal
     coefficients open as one fixed coefficient; differing per-meal
     coefficients are the doctor's order and are never flattened here. */
  const allEqual = coefficients.breakfast === coefficients.lunch
    && coefficients.lunch === coefficients.dinner
    && coefficients.dinner === coefficients.snack;
  const useFixedCoefficient = typeof r.useFixedCoefficient === "boolean"
    ? r.useFixedCoefficient : allEqual;
  const fixedCoefficient = typeof r.fixedCoefficient === "number"
    ? r.fixedCoefficient : coefficients.breakfast;
  return {
    ...DEFAULT_SETTINGS, ...r,
    childName: typeof r.childName === "string" ? r.childName : "",
    childBirthdateJalali: typeof r.childBirthdateJalali === "string" ? r.childBirthdateJalali : "",
    askContactName: typeof r.askContactName === "string" ? r.askContactName : "",
    coefficients, useFixedCoefficient, fixedCoefficient,
    reminders: {
      ...DEFAULT_SETTINGS.reminders, ...(r.reminders as object ?? {}),
      night: r.nightCheckEnabled === true,
    },
    snackRule: { ...DEFAULT_SNACK_RULE, ...(r.snackRule as object ?? {}) },
    fatProtein: { ...DEFAULT_FAT_PROTEIN, ...(r.fatProtein as object ?? {}) },
    learning: {
      ...DEFAULT_LEARNING, ...(r.learning as object ?? {}),
      doctorConfirmed:
        (r.learning as { doctorConfirmed?: unknown } | undefined)
          ?.doctorConfirmed === true,
    },
    alarms: (() => {
      const merged = {
        ...DEFAULT_SETTINGS.alarms, ...(r.alarms as object ?? {}),
      } as typeof DEFAULT_SETTINGS.alarms;
      /* One doctor night-check toggle drives reminder+alarm+time;
         stored half-on combos migrate to the doctor toggle. */
      const enabled = r.nightCheckEnabled === true;
      const time = typeof r.nightCheckTime === "string"
        && /^([01]\d|2[0-3]):[0-5]\d$/.test(r.nightCheckTime)
        ? r.nightCheckTime : "03:00";
      merged.night = { enabled, time };
      return merged;
    })(),
    emergency: { ...DEFAULT_SETTINGS.emergency, ...(r.emergency as object ?? {}) },
    supplies: { ...DEFAULT_SETTINGS.supplies, ...(r.supplies as object ?? {}) },
  };
}

const payloadSchema = z.record(z.string(), z.unknown());
const entrySchema = z.object({
  id: z.number(), kind: z.string(), status: z.string(),
  occurredAt: z.string(), payload: payloadSchema,
  clientMutationId: z.string().nullable(),
  history: z.array(payloadSchema), deletedAt: z.string().nullable(),
  corrupt: z.boolean(),
  createdAt: z.string(), updatedAt: z.string(),
});
const okSchema = z.object({ ok: z.boolean(), id: z.number().nullable(), message: z.string(), code: z.string().optional() });

type Settings = z.infer<typeof settingsSchema>;

async function loadSettings(ctx: Ctx): Promise<{ settings: Settings; pinSet: boolean; corrupt: boolean }> {
  const db = ctx.db<typeof schema>();
  const rows = await db.select().from(schema.settings).where(eq(schema.settings.id, 1));
  const row = rows[0];
  if (!row) return { settings: { ...DEFAULT_SETTINGS }, pinSet: false, corrupt: false };
  // Corrupt settings must never silently become defaults: the flag locks
  // dose recording until the manager re-saves the doctor's order.
  try {
    const parsed = settingsSchema.safeParse(mergeSettings(JSON.parse(row.payload)));
    if (parsed.success) return { settings: parsed.data, pinSet: !!row.pinHash, corrupt: false };
  } catch { /* fall through to corrupt */ }
  return { settings: { ...DEFAULT_SETTINGS }, pinSet: !!row.pinHash, corrupt: true };
}

const PIN_KDF_ITERATIONS = 210000;
const toHex = (buf: ArrayBuffer | Uint8Array) =>
  [...new Uint8Array(buf as ArrayBuffer)].map((b) => b.toString(16).padStart(2, "0")).join("");
const fromHex = (hex: string) =>
  new Uint8Array((hex.match(/../g) ?? []).map((h) => parseInt(h, 16)));

/** Salted PBKDF2-SHA256 for new PINs. Legacy fixed-salt SHA-256 hashes
 *  still verify once and are upgraded in place on success, so the
 *  family's existing PIN keeps working. */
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


/** Constant-time hex comparison for PIN hashes (L8). */
export function timingSafeEqualHex(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

/** Fail closed: medical records need a verified family viewer (owner or invited peer). */
export function familyAccess(ctx: Ctx, write: boolean): string | null {
  // Allow-list, fail closed (M3): only a verified local family viewer or
  // an invited peer with a known role may touch the medical log. Public
  // share links (cloudflare) and any unknown viewer shape are denied.
  const v = ctx.viewer;
  if (!v || v.authenticated !== true) return "دسترسی تأیید نشده است.";
  if (v.source === "local") {
    // A delegate acting for a peer connection carries that peer's role.
    const role = v.onBehalfOf?.role;
    if (role !== undefined) {
      if (role !== "view" && role !== "use" && role !== "edit"
        && role !== "manager") {
        return "دسترسی تأیید نشده است.";
      }
      if (write && role === "view") return "دسترسی شما فقط خواندنی است.";
      return null;
    }
    // B13: a local session that is not the owner and carries no peer
    // delegation is not a verified family viewer. Fail closed.
    if (v.isOwner !== true) return "دسترسی تأیید نشده است.";
    return null;
  }
  if (v.source === "peer") {
    if (v.role !== "view" && v.role !== "use" && v.role !== "edit"
      && v.role !== "manager") {
      return "دسترسی تأیید نشده است.";
    }
    if (write && v.role === "view") return "دسترسی شما فقط خواندنی است.";
    return null;
  }
  return "این داده پزشکی با لینک عمومی باز نمی‌شود.";
}

/** Verified actor label from ctx.viewer only (M4): history can never be
 *  attributed to «مدیر» by a client-supplied string. The free-text label
 *  the client sends is stored separately as actorLabel. */
export function verifiedActor(ctx: Ctx): string {
  const v = ctx.viewer;
  if (!v) return "نامشخص";
  if (v.source === "local" && v.onBehalfOf) {
    return `همراه خانواده (${v.onBehalfOf.role})`;
  }
  if (v.isOwner) return "مدیر (حساب مالک)";
  if (v.source === "peer") return `همراه خانواده (${v.role})`;
  return "خانواده (حساب تأییدشده)";
}
function ownerAccess(ctx: Ctx): string | null {
  if (!ctx.viewer || !ctx.viewer.isOwner) return "تنظیمات فقط با حساب مدیر عوض می‌شود.";
  return null;
}

function num(v: unknown): number | null {
  return typeof v === "number" && Number.isFinite(v) ? v : null;
}

const MAX_RAPID_UNITS = 50;
const MAX_BASAL_UNITS = 100;

function isStepMultiple(value: number, step: number): boolean {
  if (step <= 0) return false;
  const ratio = value / step;
  return Math.abs(ratio - Math.round(ratio)) < 1e-6;
}

/** A glucose meter reading: whole number in a plausible range, never negative or absurd. */
function validateGlucoseValue(g: number | null): string | null {
  if (g === null || !Number.isInteger(g) || g < 20 || g > 800) {
    return "عدد قند باید یک عدد کامل بین ۲۰ تا ۸۰۰ باشد.";
  }
  return null;
}

/** The actually injected rapid dose: bounded, dial-able on the pen, reason required when it differs. */
function validateActualUnits(
  payload: Record<string, unknown>, finalUnits: number, s: Settings, status: string,
): string | null {
  const actual = payload.actualUnits;
  if (status !== "injected") {
    if (actual !== null && actual !== undefined) return "برای تزریق انجام‌نشده عدد واقعی نباید ثبت شود.";
    return null;
  }
  const a = num(actual);
  if (a === null) return "عدد واقعی تزریق ثبت نشده است.";
  if (a < 0 || a > MAX_RAPID_UNITS) return "عدد واقعی تزریق غیرعادی است و ذخیره نمی‌شود.";
  if (a === 0) return "تزریق صفر واحد معنا ندارد؛ اگر انسولین نزدی، «بدون انسولین» ثبت کن.";
  if (!isStepMultiple(a, s.roundingStep)) {
    return "عدد واقعی تزریق با گام قلم انسولین نمی‌خواند.";
  }
  if (Math.abs(a - finalUnits) > 0.001) {
    const reason = typeof payload.actualReason === "string" ? payload.actualReason.trim() : "";
    if (reason.length < 2) return "عدد واقعی با حساب فرق دارد؛ دلیلش را بنویس.";
  }
  return null;
}

const CARBS_PER_FOOD_UNIT = 15;

/**
 * Server-side rebuild of a meal: the food-unit total is recomputed from the
 * items themselves (bank map, saved label foods, explicit unknowns), never
 * trusted from the client. A deleted label food is an error, not a silent
 * zero; an unknown-carb food must be flagged and its warning acknowledged.
 */
/** Effective units mirror of client food-list.ts. */
function effectiveBankUnits(foodId: string, factor: number): number {
  const typical = BANK_FOOD_UNITS[foodId] ?? 0;
  if (typical <= 0) return 0;
  const carbUnits = (BANK_CARBS_G[foodId] ?? 0) / 15;
  if (typical > carbUnits + 0.05 && factor > 1) {
    return typical + (factor - 1) * carbUnits;
  }
  return typical * factor;
}

async function validateMeal(
  ctx: Ctx, payload: Record<string, unknown>, s: Settings, status: string,
  strictSettings = true, allowLabelSnapshot = false,
  occurredAtIso = "", excludeEntryId = 0,
  originalPayload: Record<string, unknown> | null = null,
): Promise<string | null> {
  const glucose = num(payload.glucose);
  const foodUnits = num(payload.foodUnits);
  const coefficient = num(payload.coefficient);
  const finalUnits = num(payload.finalUnits);
  if (glucose === null || foodUnits === null || coefficient === null || finalUnits === null) {
    return "عددهای محاسبه کامل نیست.";
  }
  const glucoseErr = validateGlucoseValue(glucose);
  if (glucoseErr) return glucoseErr;
  const hypoThreshold = strictSettings
    ? s.hypoThreshold : (num(payload.hypoThreshold) ?? s.hypoThreshold);
  if (glucose < hypoThreshold) return "قند زیر حد افت است؛ اول حالت افت قند.";
  if (foodUnits < 0 || foodUnits > 30) return "جمع واحد غذا غیرعادی است و ذخیره نمی‌شود.";
  const mealKey = typeof payload.meal === "string" ? payload.meal : "";
  if (!["breakfast", "lunch", "dinner", "snack"].includes(mealKey)) {
    return "وعده غذا مشخص نیست.";
  }
  const expectedCoeff = s.coefficients[mealKey as MealKey];
  if (!Number.isFinite(expectedCoeff)) return "وعده غذا مشخص نیست.";
  // New entries must match the doctor's current settings exactly. Editing an
  // old entry re-checks against the settings snapshot stored with that meal,
  // so a later doctor-order change does not make history uneditable.
  const threshold = strictSettings ? s.threshold : (num(payload.threshold) ?? s.threshold);
  const divisor = strictSettings ? s.correctionDivisor : (num(payload.correctionDivisor) ?? s.correctionDivisor);
  const step = strictSettings ? s.roundingStep : (num(payload.roundingStep) ?? s.roundingStep);
  if (coefficient <= 0 || coefficient > 10 || threshold < 50 || threshold > 400
    || divisor < 10 || divisor > 1000 || step < 0.1 || step > 5) {
    return "عددهای محاسبه غیرعادی است و ذخیره نمی‌شود.";
  }
  if (strictSettings && Math.abs(coefficient - expectedCoeff) > 1e-9) {
    return "ضریب غذا با تنظیمات پزشک نمی‌خواند.";
  }
  const corrCoeff = strictSettings
    ? (s.correctionCoefficient ?? coefficient)
    : (num(payload.correctionCoefficient) ?? coefficient);
  if (corrCoeff <= 0 || corrCoeff > 10) return "ضریب اصلاحی غیرعادی است.";
  const payloadCorr = num(payload.correctionCoefficient);
  if (payloadCorr === null || Math.abs(payloadCorr - corrCoeff) > 1e-9) {
    return "ضریب اصلاحی با تنظیمات پزشک نمی‌خواند.";
  }
  if (strictSettings && (num(payload.threshold) !== s.threshold
    || num(payload.correctionDivisor) !== s.correctionDivisor
    || num(payload.roundingStep) !== s.roundingStep)) {
    return "مرز یا فرمول اصلاحی با تنظیمات پزشک نمی‌خواند.";
  }
  if (!strictSettings && originalPayload) {
    if (typeof originalPayload.meal === "string"
      && payload.meal !== originalPayload.meal) {
      return "وعده غذای ثبت‌شده در ویرایش عوض نمی‌شود.";
    }
    // Editing history: regimen numbers must equal the snapshot stored
    // with the original entry, never fresh numbers from the payload.
    for (const key of ["coefficient", "correctionCoefficient", "threshold",
      "correctionDivisor", "roundingStep", "hypoThreshold", "ketoneThreshold"]) {
      const orig = num(originalPayload[key]);
      if (orig !== null && num(payload[key]) !== orig) {
        return "عددهای دستور پزشک در ویرایش با ثبت اصلی نمی‌خواند و ذخیره نمی‌شود.";
      }
    }
    const origSnap = (originalPayload.snackRule && typeof originalPayload.snackRule === "object")
      ? originalPayload.snackRule as Record<string, unknown> : null;
    const newSnap = (payload.snackRule && typeof payload.snackRule === "object")
      ? payload.snackRule as Record<string, unknown> : null;
    if (origSnap?.settings && JSON.stringify(origSnap.settings)
      !== JSON.stringify(newSnap?.settings ?? null)) {
      return "تنظیمات قاعده میان‌وعده در ویرایش با ثبت اصلی نمی‌خواند.";
    }
    if (origSnap?.learning && JSON.stringify(origSnap.learning)
      !== JSON.stringify(newSnap?.learning ?? null)) {
      return "حالت یادگیری در ویرایش با ثبت اصلی نمی‌خواند.";
    }
    const origFp = (originalPayload.fatProtein && typeof originalPayload.fatProtein === "object")
      ? originalPayload.fatProtein as Record<string, unknown> : null;
    const newFp = (payload.fatProtein && typeof payload.fatProtein === "object")
      ? payload.fatProtein as Record<string, unknown> : null;
    if (origFp?.settings && JSON.stringify(origFp.settings)
      !== JSON.stringify(newFp?.settings ?? null)) {
      return "تنظیمات اثر دیررس چربی/پروتئین در ویرایش با ثبت اصلی نمی‌خواند.";
    }
  }
  const items = payload.items;
  if (!Array.isArray(items) || items.length < 1 || items.length > 30) {
    return "فهرست غذا کامل نیست و ذخیره نمی‌شود.";
  }
  const db = ctx.db<typeof schema>();
  let rebuilt = 0;
  let zeroCarbsG = 0;
  let unknownCount = 0;
  const fpItems: FatProteinItemInput[] = [];
  for (const raw of items) {
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
      return "مقدار یکی از غذاها غیرعادی است.";
    }
    const it = raw as Record<string, unknown>;
    const foodId = typeof it.foodId === "string" ? it.foodId : "";
    const factor = num(it.factor);
    if (!foodId || factor === null || factor <= 0 || factor > 100) {
      return "مقدار یکی از غذاها غیرعادی است.";
    }
    const claimed = num(it.foodUnits);
    if (claimed === null || claimed < 0) return "واحد یکی از غذاها مشخص نیست.";
    let expected: number;
    if (it.unknownCarbs === true || foodId.startsWith("unknown:")) {
      // Unknown carbohydrate: named, amount recorded, never counted, and
      // never silently zero — the flags below must all agree.
      unknownCount += 1;
      const name = typeof it.name === "string" ? it.name.trim() : "";
      const eaten = num(it.unknownEaten);
      // Legacy entries (before unknown amount was stored) stay editable;
      // new entries must carry the amount and unit.
      const legacyUnknown = allowLabelSnapshot && name.length >= 1;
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
      const clientKey = foodId.slice("custom:".length);
      const rows = await db.select().from(schema.customFoods)
        .where(eq(schema.customFoods.clientKey, clientKey));
      const saved = rows[0];
      let labelCarbsG: number | null = saved ? saved.labelCarbsG : null;
      if (!saved && allowLabelSnapshot) {
        // Editing history after the label food was deleted: recompute from
        // the label snapshot stored with the meal, still never zero-by-default.
        labelCarbsG = num(it.labelCarbsG);
        if (labelCarbsG === 0 && it.zeroCarbsConfirmed !== true) labelCarbsG = null;
      }
      if (!saved && allowLabelSnapshot && labelCarbsG === null
        && typeof it.description === "string" && it.description.includes("برچسب")) {
        // Legacy meal whose label food was deleted before snapshots existed:
        // keep history editable from its stored item units, never re-zeroed.
        if (claimed > 30) return "واحد یکی از غذاها غیرعادی است و ذخیره نمی‌شود.";
        expected = claimed;
        fpItems.push({ factor, fatPerReferenceG: null, proteinPerReferenceG: null });
        rebuilt += expected;
        continue;
      }
      if (labelCarbsG === null || labelCarbsG < 0 || labelCarbsG > 1000) {
        return "یکی از خوراکی‌های برچسبی در «خوراکی‌های من» نیست؛ صفر حساب نمی‌شود. دوباره از روی برچسب اضافه‌اش کن یا نامشخص ثبتش کن.";
      }
      if (saved && saved.labelCarbsG === 0 && saved.zeroConfirmed !== 1 && strictSettings) {
        return "خوراکی صفر بدون تأیید صریح برچسب ذخیره نمی‌شود.";
      }
      expected = (labelCarbsG / CARBS_PER_FOOD_UNIT) * factor;
      fpItems.push({
        factor,
        fatPerReferenceG: saved ? saved.labelFatG : num(it.labelFatG),
        proteinPerReferenceG: saved ? saved.labelProteinG : num(it.labelProteinG),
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
  // Warnings the family must have seen and acknowledged, enforced here too:
  // unknown carbs, duplicate window (reason checked separately), exact
  // threshold before the doctor confirmed it, very high glucose/food total.
  const ack = payload.warningsAcknowledged;
  const ackCount = Array.isArray(ack) ? ack.filter((w) => typeof w === "string" && w.length > 2).length : 0;
  const ketoneThreshold = strictSettings
    ? s.ketoneThreshold : (num(payload.ketoneThreshold) ?? s.ketoneThreshold);
  /* Zero-carb snack: the previous reading is information only and
     never enters the calculation, so glucose-value warnings (very
     high / exact threshold) do not gate the save. The ketone prompt
     still does. Unknown carbs are not zero. */
  const zeroCarbSnack = mealKey === "snack" && foodUnits === 0
    && unknownCount === 0;
  let contextOnly = false;
  if (typeof payload.glucoseMeasuredAt === "string") {
    const measuredMs = new Date(payload.glucoseMeasuredAt).getTime();
    const occurredMs = new Date(occurredAtIso).getTime();
    if (!Number.isFinite(measuredMs)) return "ساعت اندازه‌گیری قند خوانا نیست.";
    if (Number.isFinite(occurredMs) && measuredMs > occurredMs + 5 * 60000) {
      return "ساعت اندازه‌گیری قند جلوتر از ساعت ثبت است؛ ساعتش را چک کن.";
    }
    if (Number.isFinite(occurredMs)) {
      payload.glucoseAgeMinutes = Math.max(
        0, Math.round((occurredMs - measuredMs) / 60000));
    }
  }
  /* B5: context-only is decided from the RECOMPUTED age of the
     reading, never from a client flag alone: a fresh reading keeps
     its correction even if the payload claims context-only. Without
     a measured-at time, context-only is never granted. */
  contextOnly = zeroCarbSnack
    && typeof payload.glucoseMeasuredAt === "string"
    && (num(payload.glucoseAgeMinutes) ?? 0) > 30;
  if (contextOnly) payload.glucoseContextOnly = true;
  else if (zeroCarbSnack) delete payload.glucoseContextOnly;
  /* Carb/unknown food calculated from a reading older than 30 minutes
     needs the manager override reason (PIN auth in applyOverrideAuth);
     a fresh test is the normal path. New entries only: editing
     history keeps the rule it was recorded under. */
  if (strictSettings && !contextOnly
    && typeof payload.glucoseMeasuredAt === "string") {
    const measuredMs = new Date(payload.glucoseMeasuredAt).getTime();
    const occurredMs = new Date(occurredAtIso).getTime();
    const staleReason = typeof payload.staleGlucoseOverrideReason === "string"
      ? payload.staleGlucoseOverrideReason.trim() : "";
    if (Number.isFinite(measuredMs) && Number.isFinite(occurredMs)
      && occurredMs - measuredMs > 30 * 60000 && staleReason.length < 2) {
      return "قند مال بیش از ۳۰ دقیقه پیش است؛ قند تازه بگیر. استفاده از همین قند فقط با رمز مدیر و دلیل نوشته‌شده ممکن است.";
    }
  }
  const needsAck = unknownCount > 0 || foodUnits > 10
    || glucose >= ketoneThreshold
    || (!contextOnly && (glucose > 400
      || (strictSettings && glucose === threshold
        && !s.exactThresholdDoctorConfirmed)));
  if (needsAck && ackCount < 1) {
    return "هشدار این ثبت تأیید نشده است؛ اول هشدار را بخوان و تأیید کن.";
  }
  // Unified dose engine, rebuilt here from the log itself: the client
  // cannot claim "no separate insulin" unless the recorded previous
  // dose, elapsed time, glucose and snack size satisfy the manager's
  // rule. Legacy snack entries without a rule snapshot keep the plain
  // formula on edit. Family-attested context (activity/illness/
  // fat-protein toggles, manually answered last-dose question) is
  // recorded in the payload; everything else is rebuilt from the log.
  const snackSnapshot = (payload.snackRule && typeof payload.snackRule === "object")
    ? payload.snackRule as Record<string, unknown> : null;
  const snackContext = (payload.snackContext && typeof payload.snackContext === "object")
    ? payload.snackContext as Record<string, unknown> : {};
  // Delayed fat/protein summary rebuilt from the foods themselves.
  const claimedFp = (payload.fatProtein && typeof payload.fatProtein === "object")
    ? payload.fatProtein as Record<string, unknown> : null;
  const fpSettings = strictSettings ? s.fatProtein
    : { ...DEFAULT_FAT_PROTEIN, ...((claimedFp?.settings as object) ?? {}) };
  const fpSummary = summarizeFatProtein(
    fpItems, fpSettings, snackContext.highFatProtein === true);
  if (strictSettings && !claimedFp) {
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
  const prevRows = await db.select().from(schema.entries)
    .where(sql`kind = 'meal' AND status = 'injected' AND deleted_at IS NULL
      AND COALESCE(json_extract(payload, '$.unverifiedImport'), 0) = 0
      AND id <> ${excludeEntryId}
      AND occurred_at < ${new Date(occurredAtIso).getTime()}`)
    .orderBy(desc(schema.entries.occurredAt)).limit(10);
  let lastRapid: { units: number; atIso: string } | null = null;
  const recentRapids: { units: number; atIso: string }[] = [];
  for (const prev of prevRows) {
    try {
      const pp = JSON.parse(prev.payload) as Record<string, unknown>;
      const units = num(pp.actualUnits) ?? num(pp.finalUnits);
      if (units !== null && units > 0) {
        recentRapids.push({ units, atIso: prev.occurredAt.toISOString() });
      }
    } catch { /* skip corrupt */ }
  }
  lastRapid = recentRapids[0] ?? null;
  if (!lastRapid) {
    const manual = snackContext.manualLastRapid as Record<string, unknown> | null;
    const manualUnits = manual ? num(manual.units) : null;
    const manualAt = manual && typeof manual.atIso === "string" ? manual.atIso : null;
    if (manualUnits !== null && manualUnits > 0 && manualUnits <= MAX_RAPID_UNITS
      && manualAt && new Date(manualAt).getTime() < new Date(occurredAtIso).getTime()) {
      lastRapid = { units: manualUnits, atIso: manualAt };
    }
  }
  const prevGlucoseRows = await db.select().from(schema.entries)
    .where(sql`(kind = 'glucose' OR kind = 'meal') AND deleted_at IS NULL
      AND COALESCE(json_extract(payload, '$.unverifiedImport'), 0) = 0
      AND COALESCE(json_extract(payload, '$.glucoseContextOnly'), 0) = 0
      AND COALESCE(json_extract(payload, '$.glucoseAgeMinutes'), 0) = 0
      AND id <> ${excludeEntryId}
      AND occurred_at < ${new Date(occurredAtIso).getTime()}
      AND occurred_at > ${new Date(occurredAtIso).getTime() - 3 * 3600000}`)
    .orderBy(desc(schema.entries.occurredAt)).limit(5);
  let trend: "falling" | "rising" | "steady" | null = null;
  for (const row of prevGlucoseRows) {
    try {
      const pp = JSON.parse(row.payload) as Record<string, unknown>;
      const prevGlucose = num(pp.glucose);
      if (prevGlucose !== null) {
        const diff = glucose - prevGlucose;
        trend = diff <= -30 ? "falling" : diff >= 30 ? "rising" : "steady";
        break;
      }
    } catch { /* keep looking */ }
  }
  const contextRows = await db.select().from(schema.entries)
    .where(sql`kind = 'meal' AND deleted_at IS NULL
      AND COALESCE(json_extract(payload, '$.unverifiedImport'), 0) = 0
      AND id <> ${excludeEntryId}
      AND occurred_at > ${new Date(occurredAtIso).getTime() - 86400000}
      AND occurred_at < ${new Date(occurredAtIso).getTime() + 86400000}`)
    .orderBy(desc(schema.entries.occurredAt)).limit(100);
  const atMsCtx = new Date(occurredAtIso).getTime();
  const tehranDay = (ms: number) => new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Tehran", year: "numeric", month: "2-digit", day: "2-digit",
  }).format(new Date(ms));
  let pendingInsulin = false;
  let recentZeroDoseCarbG = 0;
  const loggedMealsToday = new Set<string>();
  for (const row of contextRows) {
    try {
      const pp = JSON.parse(row.payload) as Record<string, unknown>;
      const rowMs = row.occurredAt.getTime();
      if (row.status === "pending"
        && Math.abs(rowMs - atMsCtx) < 6 * 3600000) pendingInsulin = true;
      if ((row.status === "no_insulin" || row.status === "not_injected")
        && rowMs < atMsCtx
        && rowMs > atMsCtx - 4 * 3600000) {
        recentZeroDoseCarbG += (num(pp.foodUnits) ?? 0) * 15;
      }
      if (tehranDay(rowMs) === tehranDay(atMsCtx)
        && typeof pp.meal === "string") loggedMealsToday.add(pp.meal);
    } catch { /* skip corrupt */ }
  }
  const nextMealUnlogged = (() => {
    const parts = new Intl.DateTimeFormat("en-GB", {
      timeZone: "Asia/Tehran", hour: "2-digit", minute: "2-digit",
      hour12: false,
    }).formatToParts(new Date(occurredAtIso));
    const get = (x: string) => Number(parts.find((y) => y.type === x)?.value ?? 0);
    const mins = get("hour") * 60 + get("minute");
    const upcoming = [[450, "breakfast"], [780, "lunch"], [1170, "dinner"]]
      .find(([m]) => (m as number) > mins && (m as number) - mins <= 120);
    return upcoming ? !loggedMealsToday.has(upcoming[1] as string) : false;
  })();
  const rule: SnackRuleSettings = strictSettings
    ? s.snackRule
    : { ...DEFAULT_SNACK_RULE, ...((snackSnapshot?.settings as object) ?? {}) };
  const engineSettings = {
    coefficients: strictSettings ? s.coefficients
      : { ...s.coefficients, [mealKey]: coefficient },
    correctionCoefficient: corrCoeff,
    threshold, correctionDivisor: divisor, roundingStep: step,
    exactThresholdBehavior: strictSettings ? s.exactThresholdBehavior
      : (payload.exactThresholdBehavior === "up" ? "up" : "down"),
    exactThresholdDoctorConfirmed: s.exactThresholdDoctorConfirmed,
    hypoThreshold, ketoneThreshold,
    ketoneDoctorConfirmed: s.ketoneDoctorConfirmed,
    askContactName: s.askContactName, duplicateHours: s.duplicateHours,
    bedtimeTime: s.bedtimeTime, snackRule: rule, fatProtein: fpSettings,
  };
  // Personal learning, rebuilt from the log itself (learning.ts): the
  // client cannot claim a learned «نزن» or a learned extra unit unless
  // the recorded episodes actually teach it. Editing an old snack uses
  // the learning snapshot stored with that meal.
  let learningInput: {
    iobTrust: number; biasUnits: number;
    similarHigh: { startGlucose: number; endGlucose: number; carbsG: number } | null;
    applyToDose?: boolean;
    doctorConfirmed?: boolean;
  } | null = null;
  if (mealKey === "snack" && strictSettings && s.learning.enabled) {
    const sinceMs = new Date(occurredAtIso).getTime() - 22 * 86400000;
    const rows = await db.select().from(schema.entries)
      .where(sql`deleted_at IS NULL AND id <> ${excludeEntryId}
        AND occurred_at < ${new Date(occurredAtIso).getTime()}
        AND occurred_at > ${sinceMs}`)
      .orderBy(desc(schema.entries.occurredAt)).limit(2000);
    const learningEntries = rows.flatMap((row) => {
      try {
        return [{
          id: row.id, kind: row.kind, status: row.status,
          occurredAt: row.occurredAt.toISOString(),
          payload: JSON.parse(row.payload) as Record<string, unknown>,
        }];
      } catch { return []; }
    });
    const learned = computeLearning(learningEntries, {
      settings: { enabled: s.learning.enabled, resetAt: s.learning.resetAt },
      beforeIso: occurredAtIso,
      insulinDurationHours: rule.insulinDurationHours,
      correctionDivisor: divisor,
      coefficients: s.coefficients,
      hypoThreshold: s.hypoThreshold,
      currentFoodUnits: foodUnits,
    });
    learningInput = {
      iobTrust: learned.iobTrust,
      biasUnits: snackBiasUnits(learned, divisor, coefficient),
      similarHigh: learned.similarHigh,
      applyToDose: s.learning.applyToDose === true,
      doctorConfirmed: s.learning.doctorConfirmed === true,
    };
  } else if (mealKey === "snack" && snackSnapshot?.learning
    && typeof snackSnapshot.learning === "object") {
    const snap = snackSnapshot.learning as Record<string, unknown>;
    const snapSimilar = snap.similarHigh as Record<string, unknown> | null;
    learningInput = {
      iobTrust: num(snap.iobTrust) ?? 1,
      biasUnits: num(snap.biasUnits) ?? 0,
      applyToDose: snap.applyToDose === true,
      doctorConfirmed: snap.doctorConfirmed === true,
      similarHigh: snapSimilar
        && num(snapSimilar.startGlucose) !== null
        && num(snapSimilar.endGlucose) !== null
        ? {
          startGlucose: num(snapSimilar.startGlucose) as number,
          endGlucose: num(snapSimilar.endGlucose) as number,
          carbsG: num(snapSimilar.carbsG) ?? 0,
        } : null,
    };
  }
  const dose = calculateDose(glucose, foodUnits, mealKey as MealKey, engineSettings, {
    hasUnknownCarbs: unknownCount > 0,
    activity: snackContext.activity === true,
    illness: snackContext.illness === true,
    highFatProtein: snackContext.highFatProtein === true,
    fatProteinHigh: fpSummary.high,
    trend, lastRapid, recentRapids, entryIso: occurredAtIso,
    glucoseContextOnly: contextOnly,
    nextMealUnlogged, pendingInsulin, recentZeroDoseCarbG,
    learning: learningInput,
  });
  payload.foodInsulin = dose.foodInsulin;
  payload.correction = dose.correction;
  payload.raw = dose.raw;
  payload.direction = dose.direction;
  payload.fatProteinExtraUnits = dose.fatProteinExtraUnits;
  payload.formulaUnits = dose.normalFinalUnits;
  if (payload.prediction && typeof payload.prediction === "object") {
    const pred = num((payload.prediction as Record<string, unknown>)
      .predictedEndGlucose);
    const rough = glucose + foodUnits * divisor
      - finalUnits * (divisor / (coefficient || 1.2));
    if (pred === null || Math.abs(pred - rough) > 120) {
      delete payload.prediction;
    }
  }
  // Legacy snack edit without a snapshot: plain formula, not today's rule.
  let expectedFinal = mealKey === "snack" && !strictSettings && !snackSnapshot
    ? dose.normalFinalUnits : dose.suggestedUnits;
  if (dose.outcome === "ask" || dose.outcome === "recheck") {
    // No actionable dose in ask/recheck. Recording an injection (or a
    // no-insulin decision) needs an explicit manager override with a
    // written reason; the recorded dose is then the plain formula.
    if (status === "injected" || status === "no_insulin") {
      const ov = (payload.snackOverride && typeof payload.snackOverride === "object")
        ? payload.snackOverride as Record<string, unknown> : null;
      const ovReason = ov && typeof ov.reason === "string" ? ov.reason.trim() : "";
      if (!ov || ov.confirmedByManager !== true || ovReason.length < 2) {
        return "در حالت «بپرس/دوباره بگیر» تزریق فقط با تأیید صریح مدیر و دلیل نوشته‌شده ثبت می‌شود.";
      }
      expectedFinal = status === "injected" ? dose.normalFinalUnits : 0;
    } else {
      expectedFinal = 0;
    }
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
  return validateActualUnits(payload, finalUnits, { ...s, roundingStep: step }, status);
}

/** M1: an imported meal is trusted (learning / last-dose) only when its
 * regimen snapshot equals the CURRENT doctor settings. A doctored or
 * old-regimen backup meal is kept as «بازبینی‌نشده» instead. */
export function canonicalJson(v: unknown): string {
  if (Array.isArray(v)) return `[${v.map(canonicalJson).join(",")}]`;
  if (v && typeof v === "object") {
    return `{${Object.keys(v as Record<string, unknown>).sort()
      .map((k) => `${JSON.stringify(k)}:${canonicalJson((v as Record<string, unknown>)[k])}`)
      .join(",")}}`;
  }
  return JSON.stringify(v) ?? "null";
}

export function importRegimenMatchesCurrent(
  payload: Record<string, unknown>, s: Settings,
): boolean {
  const mealKey = typeof payload.meal === "string" ? payload.meal : "";
  if (!["breakfast", "lunch", "dinner", "snack"].includes(mealKey)) return false;
  const coeff = s.coefficients[mealKey as MealKey];
  if (!Number.isFinite(coeff)) return false;
  const eq = (a: unknown, b: number) => num(a) !== null && Math.abs((num(a) as number) - b) < 1e-9;
  if (!eq(payload.coefficient, coeff)) return false;
  if (!eq(payload.correctionCoefficient, s.correctionCoefficient ?? coeff)) return false;
  if (!eq(payload.threshold, s.threshold)) return false;
  if (!eq(payload.correctionDivisor, s.correctionDivisor)) return false;
  if (!eq(payload.roundingStep, s.roundingStep)) return false;
  if (!eq(payload.hypoThreshold, s.hypoThreshold)) return false;
  if (!eq(payload.ketoneThreshold, s.ketoneThreshold)) return false;
  const snap = (payload.snackRule && typeof payload.snackRule === "object")
    ? payload.snackRule as Record<string, unknown> : null;
  if (snap?.settings
    && canonicalJson(snap.settings) !== canonicalJson(s.snackRule)) return false;
  const snapLearning = (snap?.learning && typeof snap.learning === "object")
    ? snap.learning as Record<string, unknown> : null;
  if (snapLearning?.applyToDose === true && s.learning.applyToDose !== true) {
    return false;
  }
  const fp = (payload.fatProtein && typeof payload.fatProtein === "object")
    ? payload.fatProtein as Record<string, unknown> : null;
  if (fp?.settings
    && canonicalJson(fp.settings) !== canonicalJson(s.fatProtein)) return false;
  if (!fp && (num(payload.fatProteinExtraUnits) ?? 0) > 0) return false;
  return true;
}

/** B2: the offline fallback may only trust a regimen snapshot that
 *  provably was the doctor order: current settings, or a before/after
 *  version recorded in settings_history. A self-made snapshot (e.g.
 *  coefficient 5, snack rule disabled) is rejected, so the ask/recheck
 *  manager gate cannot be bypassed by claiming old settings. */
async function snapshotMatchesKnownSettings(
  ctx: Ctx, payload: Record<string, unknown>, s: Settings,
): Promise<boolean> {
  if (importRegimenMatchesCurrent(payload, s)) return true;
  const db = ctx.db<typeof schema>();
  const hist = await db.select().from(schema.settingsHistory)
    .orderBy(desc(schema.settingsHistory.id)).limit(100);
  for (const h of hist) {
    for (const text of [h.beforePayload, h.afterPayload]) {
      try {
        const parsed = settingsSchema.safeParse(mergeSettings(JSON.parse(text)));
        if (parsed.success
          && importRegimenMatchesCurrent(payload, parsed.data)) return true;
      } catch { /* corrupt history row proves nothing */ }
    }
  }
  return false;
}

function validateBasalUnits(payload: Record<string, unknown>, penStep = 0.5): string | null {
  const units = num(payload.units);
  const step = [0.1, 0.5, 1].includes(penStep) ? penStep : 0.5;
  if (units === null || units <= 0 || units > MAX_BASAL_UNITS || !isStepMultiple(units, step)) {
    return "مقدار انسولین پایه غیرعادی است و ذخیره نمی‌شود.";
  }
  return null;
}

function validateHypoPayload(payload: Record<string, unknown>): string | null {
  const readings = payload.readings;
  if (!Array.isArray(readings) || readings.length < 1 || readings.length > 20) {
    return "تست‌های افت قند کامل نیست.";
  }
  let prevAt = 0;
  for (const r of readings) {
    const rec = r as Record<string, unknown>;
    const g = num(rec?.glucose);
    const err = validateGlucoseValue(g);
    if (err) return err;
    const at = typeof rec?.at === "string" ? new Date(rec.at).getTime() : NaN;
    if (!Number.isFinite(at) || at > Date.now() + 5 * 60000 || at < prevAt) {
      return "ساعت تست‌های افت قند درست نیست.";
    }
    prevAt = at;
  }
  const finalErr = validateGlucoseValue(num(payload.finalGlucose));
  if (finalErr) return finalErr;
  const last = readings[readings.length - 1] as Record<string, unknown>;
  if (num(last?.glucose) !== num(payload.finalGlucose)) {
    return "عدد پایانی افت با آخرین تست نمی‌خواند.";
  }
  return null;
}

function reasonText(payload: Record<string, unknown>, key: string): string {
  const v = payload[key];
  return typeof v === "string" ? v.trim() : "";
}

/** Statuses are a strict enum per kind; anything else is refused. */
const KIND_STATUSES: Record<string, string[]> = {
  glucose: ["done"], basal: ["done"], hypo: ["done"], note: ["done"],
  meal: ["injected", "pending", "not_injected", "no_insulin"],
};
function validateKindStatus(kind: string, status: string): string | null {
  return (KIND_STATUSES[kind] ?? []).includes(status)
    ? null : "وضعیت این ثبت درست نیست و ذخیره نمی‌شود.";
}

/** Entry time sanity: not in the future, not implausibly old. */
function validateOccurredAt(d: Date, maxAgeDays = 366): string | null {
  if (Number.isNaN(d.getTime())) return "زمان ثبت درست نیست.";
  if (d.getTime() > Date.now() + 5 * 60000) {
    return "ساعت ثبت در آینده است. تاریخ و ساعت تهران را دوباره چک کن.";
  }
  if (d.getTime() < Date.now() - maxAgeDays * 86400000) {
    return "تاریخ ثبت خیلی قدیمی است؛ سال را دوباره چک کن.";
  }
  return null;
}

/**
 * Duplicate-dose guard, atomic in a single SQL statement and scanning the
 * whole table (indexed), so two phones sending at once cannot both pass and
 * an old manually-timed dose is still seen. Tehran is UTC+03:30 year-round.
 * Returns the new entry id, or null when the guard blocked the insert.
 */
async function insertEntryGuarded(
  ctx: Ctx, kind: string, status: string, occurredAt: Date,
  payload: Record<string, unknown>, clientMutationId: string | undefined,
  s: Settings,
): Promise<number | null> {
  const db = ctx.db<typeof schema>();
  const nowMs = Date.now();
  const atMs = occurredAt.getTime();
  const payloadText = JSON.stringify(payload);
  const mutationId = clientMutationId ?? null;
  const basalGuarded = kind === "basal" && reasonText(payload, "overrideReason").length < 2;
  const rapidGuarded = kind === "meal" && status === "injected"
    && reasonText(payload, "duplicateReason").length < 2;
  if (!basalGuarded && !rapidGuarded) {
    // Unique client_mutation_id index + onConflictDoNothing: the same
    // offline-queue write arriving twice at once creates one record.
    const [row] = await db.insert(schema.entries).values({
      kind: kind as "glucose" | "meal" | "basal" | "hypo" | "note", status,
      occurredAt, payload: payloadText, clientMutationId: mutationId,
    }).onConflictDoNothing().returning();
    return row?.id ?? null;
  }
  const windowMs = Math.round(s.duplicateHours * 3600000);
  const rows = basalGuarded
    ? await db.all<{ id: number }>(sql`
        INSERT INTO entries (kind, status, occurred_at, payload, client_mutation_id, history, created_at, updated_at)
        SELECT 'basal', ${status}, ${atMs}, ${payloadText}, ${mutationId}, '[]', ${nowMs}, ${nowMs}
        WHERE (${mutationId} IS NULL OR NOT EXISTS (
          SELECT 1 FROM entries WHERE client_mutation_id = ${mutationId}))
        AND NOT EXISTS (
          SELECT 1 FROM entries WHERE kind = 'basal' AND deleted_at IS NULL
          AND date(occurred_at / 1000, 'unixepoch', '+3 hours', '+30 minutes')
            = date(${atMs} / 1000, 'unixepoch', '+3 hours', '+30 minutes'))
        RETURNING id`)
    : await db.all<{ id: number }>(sql`
        INSERT INTO entries (kind, status, occurred_at, payload, client_mutation_id, history, created_at, updated_at)
        SELECT 'meal', ${status}, ${atMs}, ${payloadText}, ${mutationId}, '[]', ${nowMs}, ${nowMs}
        WHERE (${mutationId} IS NULL OR NOT EXISTS (
          SELECT 1 FROM entries WHERE client_mutation_id = ${mutationId}))
        AND NOT EXISTS (
          SELECT 1 FROM entries WHERE kind = 'meal' AND status = 'injected'
          AND deleted_at IS NULL AND abs(occurred_at - ${atMs}) < ${windowMs})
        RETURNING id`);
  return rows[0]?.id ?? null;
}

const DUPLICATE_BASAL_MSG = "امروز انسولین پایه قبلاً ثبت شده است. برای ثبت دوباره دلیل را بنویس.";
const DUPLICATE_RAPID_MSG = "در بازه هشدار، انسولین سریع قبلاً زده شده است. برای ادامه دلیل را بنویس.";

/** Same atomic guard for edits (e.g. confirming a pending dose from the log). */
async function updateEntryGuarded(
  ctx: Ctx, id: number, kind: string, status: string, occurredAt: Date,
  payload: Record<string, unknown>, historyText: string, s: Settings,
  guardPayload: Record<string, unknown> = payload,
): Promise<boolean> {
  const db = ctx.db<typeof schema>();
  const atMs = occurredAt.getTime();
  const payloadText = JSON.stringify(payload);
  const nowMs = Date.now();
  const basalGuarded = kind === "basal" && reasonText(guardPayload, "overrideReason").length < 2;
  const rapidGuarded = kind === "meal" && status === "injected"
    && reasonText(guardPayload, "duplicateReason").length < 2;
  if (!basalGuarded && !rapidGuarded) {
    await db.update(schema.entries).set({
      status, occurredAt, payload: payloadText,
      history: historyText, updatedAt: new Date(),
    }).where(eq(schema.entries.id, id));
    return true;
  }
  const windowMs = Math.round(s.duplicateHours * 3600000);
  const rows = basalGuarded
    ? await db.all<{ id: number }>(sql`
        UPDATE entries SET status = ${status}, occurred_at = ${atMs},
          payload = ${payloadText}, history = ${historyText}, updated_at = ${nowMs}
        WHERE id = ${id} AND NOT EXISTS (
          SELECT 1 FROM entries WHERE kind = 'basal' AND deleted_at IS NULL AND id <> ${id}
          AND date(occurred_at / 1000, 'unixepoch', '+3 hours', '+30 minutes')
            = date(${atMs} / 1000, 'unixepoch', '+3 hours', '+30 minutes'))
        RETURNING id`)
    : await db.all<{ id: number }>(sql`
        UPDATE entries SET status = ${status}, occurred_at = ${atMs},
          payload = ${payloadText}, history = ${historyText}, updated_at = ${nowMs}
        WHERE id = ${id} AND NOT EXISTS (
          SELECT 1 FROM entries WHERE kind = 'meal' AND status = 'injected'
          AND deleted_at IS NULL AND id <> ${id}
          AND abs(occurred_at - ${atMs}) < ${windowMs})
        RETURNING id`);
  return rows.length > 0;
}

/* Manager PIN (M2): per-viewer throttling with exponential backoff.
 * One viewer guessing locks only that viewer; the manager on another
 * account/device is never locked out by someone else's failures. New
 * PINs are at least 6 digits (setPin schema); an existing shorter PIN
 * still verifies so the family is not locked out, and settings asks
 * the manager to change it. */
const PIN_MAX_FAILURES = 5;
export function pinLockMs(lockCount: number): number {
  // 1m, 5m, 15m, 60m, then capped at 4h per lock round.
  const steps = [1, 5, 15, 60, 240];
  return (steps[Math.min(Math.max(lockCount, 0), steps.length - 1)] ?? 240) * 60000;
}
async function pinViewerKey(ctx: Ctx): Promise<string> {
  const v = ctx.viewer;
  const raw = !v ? "none"
    : v.source === "peer" ? `peer:${v.museId}`
    : v.source === "local" ? `local:${v.userId}:${v.onBehalfOf?.museId ?? ""}`
    : `other:${v.source}`;
  const digest = await crypto.subtle.digest(
    "SHA-256", new TextEncoder().encode(`pin-attempt:${raw}`));
  return toHex(digest);
}
async function pinGate(ctx: Ctx, pin: string): Promise<string | null> {
  const db = ctx.db<typeof schema>();
  const rows = await db.select().from(schema.settings).where(eq(schema.settings.id, 1));
  const row = rows[0];
  if (!row?.pinHash) return null;
  const viewerKey = await pinViewerKey(ctx);
  const nowMs = Date.now();
  const attemptRows = await db.select().from(schema.pinAttempts)
    .where(eq(schema.pinAttempts.viewerKey, viewerKey));
  const attempt = attemptRows[0];
  if (attempt?.lockedUntil && attempt.lockedUntil.getTime() > nowMs) {
    const mins = Math.max(1, Math.ceil((attempt.lockedUntil.getTime() - nowMs) / 60000));
    return `رمز چند بار اشتباه زده شد؛ برای این حساب حدود ${mins} دقیقه قفل است.`;
  }
  const storedHash = row.pinHash;
  const verified = await verifyPinValue(pin, storedHash);
  if (verified.ok) {
    const nextHash = verified.needsUpgrade ? await hashPin(pin) : storedHash;
    await db.all(sql`
      UPDATE settings SET pin_hash = ${nextHash},
        pin_failed_count = 0, pin_locked_until = NULL
      WHERE id = 1 AND pin_hash = ${storedHash}`);
    await db.delete(schema.pinAttempts)
      .where(eq(schema.pinAttempts.viewerKey, viewerKey));
    return null;
  }
  // Wrong PIN: one atomic upsert counts the failure for THIS viewer.
  // Every PIN_MAX_FAILURES failures engage the next backoff lock; the
  // failure counter is never reset by locking, so guessing stays slow.
  const updated = await db.all<{
    failed_count: number; lock_count: number; locked_until: number | null;
  }>(sql`
    INSERT INTO pin_attempts (viewer_key, failed_count, lock_count, locked_until, updated_at)
    VALUES (${viewerKey}, 1, 0, NULL, ${nowMs})
    ON CONFLICT(viewer_key) DO UPDATE SET
      failed_count = failed_count + 1,
      lock_count = CASE
        WHEN (failed_count + 1) % ${PIN_MAX_FAILURES} = 0 THEN lock_count + 1
        ELSE lock_count END,
      locked_until = CASE
        WHEN (failed_count + 1) % ${PIN_MAX_FAILURES} = 0
          THEN ${nowMs} + CASE lock_count
            WHEN 0 THEN 60000 WHEN 1 THEN 300000 WHEN 2 THEN 900000
            WHEN 3 THEN 3600000 ELSE 14400000 END
        ELSE locked_until END,
      updated_at = ${nowMs}
    WHERE locked_until IS NULL OR locked_until <= ${nowMs}
    RETURNING failed_count, lock_count, locked_until`);
  const after = updated[0];
  if (after?.locked_until && after.locked_until > nowMs) {
    const mins = Math.max(1, Math.ceil((after.locked_until - nowMs) / 60000));
    return `رمز چند بار اشتباه زده شد؛ برای این حساب حدود ${mins} دقیقه قفل شد.`;
  }
  return "رمز مدیر درست نیست.";
}

/** H2: an ask/recheck override is authenticated, never a client flag.
 * The owner account itself, or a correct manager PIN via pinGate,
 * authorizes it; the verified actor is recorded in history. */
export async function overrideAuth(
  ctx: Ctx, managerPin: string | undefined,
): Promise<{ ok: boolean; actor: string; message: string }> {
  const actor = verifiedActor(ctx);
  if (ctx.viewer?.isOwner && ctx.viewer.source === "local" && !ctx.viewer.onBehalfOf) {
    return { ok: true, actor, message: "" };
  }
  const db = ctx.db<typeof schema>();
  const rows = await db.select().from(schema.settings).where(eq(schema.settings.id, 1));
  if (!rows[0]?.pinHash) {
    return {
      ok: false, actor,
      message: "برای تأیید مدیر اول در تنظیمات رمز مدیر بگذار؛ بدون آن این تزریق ثبت نمی‌شود.",
    };
  }
  if (!managerPin) {
    return {
      ok: false, actor,
      message: "برای تأیید مدیر رمز مدیر را وارد کن تا تأیید واقعی ثبت شود.",
    };
  }
  const gate = await pinGate(ctx, managerPin);
  return gate
    ? { ok: false, actor, message: gate }
    : { ok: true, actor: `${actor} + رمز مدیر`, message: "" };
}

/** Idempotency: an offline-queue resend with the same key never creates a second record. */
async function processedResult(
  ctx: Ctx, mutationId: string | undefined, action?: string,
): Promise<{ resultId: number | null; mismatch?: boolean } | null> {
  if (!mutationId) return null;
  const db = ctx.db<typeof schema>();
  const rows = await db.select().from(schema.processedMutations)
    .where(eq(schema.processedMutations.mutationId, mutationId));
  const row = rows[0];
  if (!row) return null;
  // B10: a key reused for a different action is an error, never a
  // silent success that drops the new record.
  if (action && row.action !== action) {
    return { resultId: null, mismatch: true };
  }
  return { resultId: row.resultId };
}
const MUTATION_MISMATCH_MSG =
  "کلید تکرارشونده برای ثبت دیگری استفاده شده است؛ دوباره ثبت کن.";
async function recordProcessed(
  ctx: Ctx, mutationId: string | undefined, action: string, resultId: number | null,
): Promise<void> {
  if (!mutationId) return;
  const db = ctx.db<typeof schema>();
  await db.insert(schema.processedMutations)
    .values({ mutationId, action, resultId })
    .onConflictDoNothing();
  // Bounded growth (L2): idempotency keys older than 90 days are pruned;
  // the entry's own unique client_mutation_id still prevents duplicates.
  await db.all(sql`DELETE FROM processed_mutations
    WHERE created_at < ${Date.now() - 90 * 86400000}`);
}

async function entryIdByMutation(
  ctx: Ctx, mutationId: string | undefined,
): Promise<number | null> {
  if (!mutationId) return null;
  const db = ctx.db<typeof schema>();
  const rows = await db.select({ id: schema.entries.id }).from(schema.entries)
    .where(eq(schema.entries.clientMutationId, mutationId));
  return rows[0]?.id ?? null;
}

const mutationIdSchema = z.string().min(8).max(80).optional();

function serializeEntry(row: typeof schema.entries.$inferSelect) {
  // One corrupt row must not take the whole state down: it is flagged and
  // shown as unreadable instead of crashing the family's log.
  let payload: Record<string, unknown> = {};
  let history: Record<string, unknown>[] = [];
  let corrupt = false;
  try {
    const parsed = JSON.parse(row.payload) as unknown;
    if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
      payload = parsed as Record<string, unknown>;
    } else corrupt = true;
  } catch { corrupt = true; }
  try {
    const parsedHistory = JSON.parse(row.history) as unknown;
    if (Array.isArray(parsedHistory)) history = parsedHistory as Record<string, unknown>[];
    else corrupt = true;
  } catch { corrupt = true; }
  return {
    id: row.id, kind: row.kind, status: row.status,
    occurredAt: row.occurredAt.toISOString(),
    payload, clientMutationId: row.clientMutationId,
    history, corrupt,
    deletedAt: row.deletedAt ? row.deletedAt.toISOString() : null,
    createdAt: row.createdAt.toISOString(), updatedAt: row.updatedAt.toISOString(),
  };
}

/** Compare-and-swap settings save: never overwrite a newer save from
 *  the other phone. Returns false on conflict. */
async function saveSettingsCas(
  ctx: Ctx, before: Settings, after: Settings,
): Promise<boolean> {
  const db = ctx.db<typeof schema>();
  const saved = await db.all<{ id: number }>(sql`
    UPDATE settings SET payload = ${JSON.stringify(after)},
      updated_at = ${Date.now()}
    WHERE id = 1
      AND COALESCE(json_extract(payload, '$.settingsUpdatedAt'), '')
        = ${before.settingsUpdatedAt ?? ""}
    RETURNING id`);
  if (saved.length > 0) return true;
  const rows = await db.select().from(schema.settings)
    .where(eq(schema.settings.id, 1));
  if (rows[0]) return false;
  const inserted = await db.insert(schema.settings)
    .values({ id: 1, payload: JSON.stringify(after) })
    .onConflictDoNothing().returning();
  return inserted.length > 0;
}

/** H2/H3: a meal write carrying an override, or confirming an
 * ask/recheck meal as injected/no-insulin, needs authenticated manager
 * confirmation. The PIN travels in args only — never in the payload,
 * the log, or the offline queue. */
function needsOverrideAuth(
  kind: string, status: string, payload: Record<string, unknown>,
  originalPayload: Record<string, unknown> | null = null,
  originalStatus = "",
): boolean {
  if (kind !== "meal") return false;
  if (payload.snackOverride) return true;
  /* Using a stale reading for a carb calculation is a manager
     override: PIN + written reason. Re-saving the same reason on an
     edit does not re-demand the PIN. */
  const staleReason = typeof payload.staleGlucoseOverrideReason === "string"
    ? payload.staleGlucoseOverrideReason.trim() : "";
  const origStaleReason = typeof originalPayload?.staleGlucoseOverrideReason === "string"
    ? originalPayload.staleGlucoseOverrideReason.trim() : "";
  if (staleReason.length >= 2 && staleReason !== origStaleReason) return true;
  const outcomeOf = (p: Record<string, unknown> | null) => {
    const snap = (p?.snackRule && typeof p.snackRule === "object")
      ? p.snackRule as Record<string, unknown> : null;
    return snap?.outcome;
  };
  /* The STORED outcome decides too: stripping snackRule from an edit
     payload must not skip the manager gate for a blocked meal. */
  const blocked = [outcomeOf(payload), outcomeOf(originalPayload)]
    .some((o) => o === "ask" || o === "recheck")
    /* A pending meal is by construction a blocked confirmation;
       a missing snapshot must fail closed, not skip the PIN. */
    || (originalStatus === "pending" && payload.meal !== undefined
      && !outcomeOf(payload) && !outcomeOf(originalPayload));
  return blocked && (status === "injected" || status === "no_insulin");
}
async function applyOverrideAuth(
  ctx: Ctx, kind: string, status: string,
  payload: Record<string, unknown>, managerPin: string | undefined,
  originalPayload: Record<string, unknown> | null = null,
  originalStatus = "",
): Promise<{ payload: Record<string, unknown>; error: string | null }> {
  if (!needsOverrideAuth(kind, status, payload, originalPayload, originalStatus)) {
    return { payload, error: null };
  }
  const auth = await overrideAuth(ctx, managerPin);
  if (!auth.ok) return { payload, error: auth.message };
  const ov = (payload.snackOverride && typeof payload.snackOverride === "object")
    ? payload.snackOverride as Record<string, unknown> : {};
  const staleReason = typeof payload.staleGlucoseOverrideReason === "string"
    ? payload.staleGlucoseOverrideReason.trim() : "";
  return {
    payload: {
      ...payload,
      snackOverride: {
        ...ov, confirmedByManager: true,
        verifiedActor: auth.actor, authAt: new Date().toISOString(),
      },
      ...(staleReason.length >= 2 ? {
        staleGlucoseOverrideAuth: {
          verifiedActor: auth.actor, authAt: new Date().toISOString(),
        },
      } : {}),
    },
    error: null,
  };
}

export const Actions = {
  getState: defineAction({
    description: "Returns settings, log entries, favorites, usual meals, education progress and settings history.",
    request: z.object({
      limit: z.number().int().min(1).max(2000).default(1000),
      offset: z.number().int().min(0).max(100000).default(0),
      // Keyset cursor (occurred_at, id) of the oldest loaded row: pages
      // never skip/duplicate when another phone adds or edits rows.
      cursorOccurredAt: z.string().optional(),
      cursorId: z.number().int().min(1).optional(),
    }),
    response: z.object({
      settings: settingsSchema, pinSet: z.boolean(), isOwner: z.boolean(),
      access: z.enum(["family", "denied"]), accessMessage: z.string(),
      canWrite: z.boolean(), settingsCorrupt: z.boolean(),
      totalEntries: z.number(), hasMoreEntries: z.boolean(),
      entries: z.array(entrySchema),
      favorites: z.array(z.string()),
      customFoods: z.array(z.object({
        clientKey: z.string(), name: z.string(),
        labelCarbsG: z.number(),
        labelFatG: z.number().nullable(), labelProteinG: z.number().nullable(),
        labelAmount: z.number(),
        labelUnit: z.enum(["gram", "ml", "piece", "glass", "package", "spoon"]),
        zeroConfirmed: z.boolean(),
      })),
      usualMeals: z.array(z.object({ id: z.number(), name: z.string(), items: z.array(payloadSchema) })),
      unknownFoods: z.array(z.object({
        clientKey: z.string(), name: z.string(),
        eaten: z.number(), unitFa: z.string(),
      })),
      educationRead: z.array(z.string()),
      settingsHistory: z.array(z.object({
        id: z.number(), changedAt: z.string(), actor: z.string(), reason: z.string(),
        doctorConfirmed: z.boolean(), doctorConfirmedClaimed: z.boolean(),
        corrupt: z.boolean(),
        before: settingsSchema, after: settingsSchema,
      })),
    }),
    async handler(ctx, args) {
      const denied = familyAccess(ctx, false);
      if (denied) {
        // No medical data without a verified family viewer. The access flag
        // is explicit so the page shows a locked screen, never an empty log
        // that could be mistaken for "nothing was recorded today".
        return {
          settings: { ...DENIED_SETTINGS }, pinSet: false, isOwner: false,
          access: "denied" as const, accessMessage: denied,
          canWrite: false, settingsCorrupt: false,
          totalEntries: 0, hasMoreEntries: false,
          entries: [], favorites: [], customFoods: [], usualMeals: [],
          unknownFoods: [], educationRead: [], settingsHistory: [],
        };
      }
      const db = ctx.db<typeof schema>();
      const { settings: s, pinSet, corrupt } = await loadSettings(ctx);
      const cursorMs = args.cursorOccurredAt && args.cursorId
        ? new Date(args.cursorOccurredAt).getTime() : NaN;
      const rows = Number.isFinite(cursorMs)
        ? await db.select().from(schema.entries)
          .where(sql`occurred_at < ${cursorMs}
            OR (occurred_at = ${cursorMs} AND id < ${args.cursorId})`)
          .orderBy(desc(schema.entries.occurredAt), desc(schema.entries.id))
          .limit(args.limit)
        : await db.select().from(schema.entries)
          // Stable order across pages: same-moment rows never swap pages.
          .orderBy(desc(schema.entries.occurredAt), desc(schema.entries.id))
          .limit(args.limit).offset(args.offset);
      const countRows = await db.all<{ n: number }>(
        sql`SELECT COUNT(*) AS n FROM entries`);
      const totalEntries = countRows[0]?.n ?? rows.length;
      const favs = await db.select().from(schema.favorites);
      const custom = await db.select().from(schema.customFoods).orderBy(asc(schema.customFoods.id));
      const meals = await db.select().from(schema.usualMeals).orderBy(asc(schema.usualMeals.id));
      const unknowns = await db.select().from(schema.unknownFoods)
        .orderBy(asc(schema.unknownFoods.id));
      const edu = await db.select().from(schema.educationProgress);
      const hist = await db.select().from(schema.settingsHistory)
        .orderBy(desc(schema.settingsHistory.id)).limit(100);
      const parseSettings = (t: string): { settings: Settings; corrupt: boolean } => {
        try {
          const p = settingsSchema.safeParse(mergeSettings(JSON.parse(t)));
          // L9: a corrupt history row is flagged, never shown as neutral
          // numbers that could be mistaken for the real doctor order.
          return p.success
            ? { settings: p.data, corrupt: false }
            : { settings: { ...DENIED_SETTINGS }, corrupt: true };
        } catch { return { settings: { ...DENIED_SETTINGS }, corrupt: true }; }
      };
      return {
        settings: s, pinSet, isOwner: ctx.viewer?.isOwner ?? false,
        access: "family" as const, accessMessage: "",
        canWrite: familyAccess(ctx, true) === null,
        settingsCorrupt: corrupt,
        totalEntries,
        hasMoreEntries: rows.length >= args.limit
          && (Number.isFinite(cursorMs) || args.offset + rows.length < totalEntries),
        entries: rows.map(serializeEntry),
        favorites: favs.map((f) => f.foodId),
        customFoods: custom.map((c) => ({
          clientKey: c.clientKey, name: c.name,
          labelCarbsG: c.labelCarbsG, labelFatG: c.labelFatG,
          labelProteinG: c.labelProteinG,
          labelAmount: c.labelAmount, labelUnit: c.labelUnit,
          zeroConfirmed: c.zeroConfirmed === 1,
        })),
        usualMeals: meals.map((m) => {
          let items: Record<string, unknown>[] = [];
          try {
            const parsed = JSON.parse(m.items) as unknown;
            if (Array.isArray(parsed)) items = parsed as Record<string, unknown>[];
          } catch { items = []; }
          return { id: m.id, name: m.name, items };
        }),
        unknownFoods: unknowns.map((u) => ({
          clientKey: u.clientKey, name: u.name, eaten: u.eaten, unitFa: u.unitFa,
        })),
        educationRead: edu.map((e) => e.cardId),
        settingsHistory: hist.map((h) => {
          const before = parseSettings(h.beforePayload);
          const after = parseSettings(h.afterPayload);
          return {
            id: h.id, changedAt: h.changedAt.toISOString(), actor: h.actor, reason: h.reason,
            doctorConfirmed: h.doctorConfirmed === 1,
            // M4: this is the manager's own claim, not a verified fact.
            doctorConfirmedClaimed: h.doctorConfirmed === 1,
            corrupt: before.corrupt || after.corrupt,
            before: before.settings, after: after.settings,
          };
        }),
      };
    },
  }),

  addEntry: defineAction({
    description: "Adds one log entry (glucose, meal with transparent calculation, basal, hypo event or note).",
    request: z.object({
      kind: z.enum(["glucose", "meal", "basal", "hypo", "note"]),
      status: z.string().max(40).default("done"),
      occurredAt: z.string(),
      payload: payloadSchema,
      managerPin: z.string().max(12).optional(),
      clientMutationId: mutationIdSchema,
    }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "addEntry");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      // B6: crash between insert and recordProcessed: the entry is
      // already stored under this key; return it instead of
      // revalidating against a log that now contains itself.
      const existingByKey = await entryIdByMutation(ctx, args.clientMutationId);
      if (existingByKey !== null) {
        await recordProcessed(ctx, args.clientMutationId, "addEntry", existingByKey);
        return { ok: true, id: existingByKey, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      }
      const occurredAt = new Date(args.occurredAt);
      const timeErr = validateOccurredAt(occurredAt);
      if (timeErr) return { ok: false, id: null, message: timeErr };
      const statusErr = validateKindStatus(args.kind, args.status);
      if (statusErr) return { ok: false, id: null, message: statusErr };
      const { settings: s, corrupt } = await loadSettings(ctx);
      if (corrupt && (args.kind === "meal" || args.kind === "basal")) {
        return { ok: false, id: null, message: "تنظیمات پزشک خوانا نیست و دوز ذخیره نمی‌شود. مدیر باید تنظیمات را دوباره ذخیره کند." };
      }
      const authz = await applyOverrideAuth(
        ctx, args.kind, args.status, args.payload, args.managerPin);
      if (authz.error) return { ok: false, id: null, message: authz.error };
      let payload = authz.payload;
      let err: string | null = null;
      if (args.kind === "meal") {
        err = await validateMeal(ctx, payload, s, args.status, true, false, args.occurredAt);
        /* Offline-queued meal calculated under the previous doctor
           order: keep the record (marked unverified, excluded from
           learning/last-dose) instead of rejecting a correctly logged
           meal after a settings change while offline. */
        if (err) {
          /* Context changed while offline (settings changed, or the
             other phone recorded a dose first): if the stored
             snapshot validates on its own, keep the record marked
             unverified instead of rejecting it forever (D2). */
          const knownSnapshot = await snapshotMatchesKnownSettings(ctx, payload, s);
          const retryErr = knownSnapshot
            ? await validateMeal(
              ctx, { ...payload }, s, args.status, false, true,
              args.occurredAt, 0, payload)
            : "snapshot ناشناخته";
          if (!retryErr) {
            err = null;
            payload = { ...payload, unverifiedImport: true,
              contextChangedWhileOffline: true,
              settingsChangedWhileOffline:
                typeof payload.settingsUpdatedAt === "string"
                && payload.settingsUpdatedAt !== s.settingsUpdatedAt };
          }
        }
      }
      else if (args.kind === "glucose") err = validateGlucoseValue(num(payload.glucose));
      else if (args.kind === "basal") err = validateBasalUnits(payload, s.penStepBasal);
      else if (args.kind === "hypo") err = validateHypoPayload(payload);
      if (err) return { ok: false, id: null, message: err };
      const newId = await insertEntryGuarded(
        ctx, args.kind, args.status, occurredAt, payload, args.clientMutationId, s,
      );
      if (newId === null) {
        const existingId = await entryIdByMutation(ctx, args.clientMutationId);
        if (existingId !== null) {
          await recordProcessed(ctx, args.clientMutationId, "addEntry", existingId);
          return { ok: true, id: existingId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
        }
        return {
          ok: false, id: null,
          code: args.kind === "basal" ? "duplicate_basal" : "duplicate_rapid",
          message: args.kind === "basal" ? DUPLICATE_BASAL_MSG : DUPLICATE_RAPID_MSG,
        };
      }
      await recordProcessed(ctx, args.clientMutationId, "addEntry", newId);
      ctx.invalidateQueries();
      return { ok: true, id: newId, message: "ثبت شد." };
    },
  }),

  updateEntry: defineAction({
    description: "Edits a log entry, keeping the previous version in its history.",
    request: z.object({
      id: z.number().int(), status: z.string().max(40).optional(),
      occurredAt: z.string().optional(), payload: payloadSchema,
      actor: z.string().max(60).default("خانواده"),
      managerPin: z.string().max(12).optional(),
      clientMutationId: mutationIdSchema,
    }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "updateEntry");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      const db = ctx.db<typeof schema>();
      const rows = await db.select().from(schema.entries).where(eq(schema.entries.id, args.id));
      const row = rows[0];
      if (!row) return { ok: false, id: null, message: "این ثبت پیدا نشد." };
      const { settings: s, corrupt } = await loadSettings(ctx);
      if (corrupt && (row.kind === "meal" || row.kind === "basal")) {
        return { ok: false, id: null, message: "تنظیمات پزشک خوانا نیست و ویرایش دوز ذخیره نمی‌شود. مدیر باید تنظیمات را دوباره ذخیره کند." };
      }
      const nextStatus = args.status ?? row.status;
      // B3/L7: leaving an injected dose (status or time change) is
      // owner-only, exactly like deleting it; otherwise a use-role
      // peer could flip injected -> not_injected and then delete it.
      const wasDose = row.kind === "basal"
        || (row.kind === "meal" && (row.status === "injected"
          || row.status === "pending"));
      let storedDosePayload: Record<string, unknown> | null = null;
      try {
        const parsed = JSON.parse(row.payload) as unknown;
        if (parsed && typeof parsed === "object") {
          storedDosePayload = parsed as Record<string, unknown>;
        }
      } catch { storedDosePayload = null; }
      const dosePayloadChanged = wasDose && storedDosePayload !== null
        && ["actualUnits", "finalUnits", "units"].some((k) =>
          JSON.stringify(args.payload?.[k] ?? null)
            !== JSON.stringify(storedDosePayload?.[k] ?? null));
      const leavingDose = wasDose && (nextStatus !== row.status
        || dosePayloadChanged
        || (args.occurredAt !== undefined
          && new Date(args.occurredAt).getTime() !== row.occurredAt.getTime()));
      if (leavingDose && ownerAccess(ctx)) {
        return { ok: false, id: null,
          message: "تغییر وضعیت یا زمان ثبت تزریق فقط با حساب مدیر ممکن است." };
      }
      const statusErr = validateKindStatus(row.kind, nextStatus);
      if (statusErr) return { ok: false, id: null, message: statusErr };
      let storedPayload: Record<string, unknown> | null = null;
      try {
        const parsedStored = JSON.parse(row.payload) as unknown;
        if (parsedStored && typeof parsedStored === "object") {
          storedPayload = parsedStored as Record<string, unknown>;
        }
      } catch { storedPayload = null; }
      const authz = await applyOverrideAuth(
        ctx, row.kind, nextStatus, args.payload, args.managerPin,
        storedPayload, row.status);
      if (authz.error) return { ok: false, id: null, message: authz.error };
      const payload = authz.payload;
      let err: string | null = null;
      if (row.kind === "meal") {
        const editOccurredAt = args.occurredAt ?? row.occurredAt.toISOString();
        let originalPayload: Record<string, unknown> | null = null;
        try {
          const parsedOrig = JSON.parse(row.payload) as unknown;
          if (parsedOrig && typeof parsedOrig === "object") {
            originalPayload = parsedOrig as Record<string, unknown>;
          }
        } catch { originalPayload = null; }
        if (!originalPayload) {
          return { ok: false, id: null, message: "این ثبت خوانا نیست و ویرایشش ذخیره نمی‌شود؛ با مدیر بررسی‌اش کن." };
        }
        err = await validateMeal(ctx, payload, s, nextStatus, false, true, editOccurredAt, args.id, originalPayload);
      }
      else if (row.kind === "glucose") err = validateGlucoseValue(num(payload.glucose));
      else if (row.kind === "basal") err = validateBasalUnits(payload, s.penStepBasal);
      else if (row.kind === "hypo") err = validateHypoPayload(payload);
      if (err) return { ok: false, id: null, message: err };
      const nextOccurredAt = args.occurredAt ? new Date(args.occurredAt) : row.occurredAt;
      const timeErr = validateOccurredAt(nextOccurredAt);
      if (timeErr) return { ok: false, id: null, message: timeErr };
      let history: Record<string, unknown>[] = [];
      try {
        const parsed = JSON.parse(row.history) as unknown;
        if (Array.isArray(parsed)) history = parsed as Record<string, unknown>[];
      } catch { history = []; }
      let previousPayload: unknown = null;
      try { previousPayload = JSON.parse(row.payload) as unknown; } catch { previousPayload = null; }
      if (args.clientMutationId
        && history.some((h) => h.clientMutationId === args.clientMutationId)) {
        await recordProcessed(ctx, args.clientMutationId, "updateEntry", args.id);
        return { ok: true, id: args.id, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      }
      history.push({
        clientMutationId: args.clientMutationId ?? null,
        at: new Date().toISOString(), actor: verifiedActor(ctx),
        actorLabel: args.actor, action: "edit",
        previousPayload, previousStatus: row.status,
        previousOccurredAt: row.occurredAt.toISOString(),
      });
      /* A reason written for the ORIGINAL time/status does not cover
         moving the dose into another duplicate window: when time or
         status changes and the reason text is unchanged, the guard
         ignores it and a fresh reason is required. */
      const guardPayload = { ...payload };
      if (nextOccurredAt.getTime() !== row.occurredAt.getTime()
        || nextStatus !== row.status) {
        let orig: Record<string, unknown> = {};
        try { orig = JSON.parse(row.payload) as Record<string, unknown>; } catch { orig = {}; }
        for (const key of ["duplicateReason", "overrideReason"]) {
          if (reasonText(guardPayload, key) === reasonText(orig, key)) {
            delete guardPayload[key];
          }
        }
      }
      const updated = await updateEntryGuarded(
        ctx, args.id, row.kind, nextStatus, nextOccurredAt,
        payload, JSON.stringify(history), s, guardPayload,
      );
      if (!updated) {
        return {
          ok: false, id: null,
          code: row.kind === "basal" ? "duplicate_basal" : "duplicate_rapid",
          message: row.kind === "basal" ? DUPLICATE_BASAL_MSG : DUPLICATE_RAPID_MSG,
        };
      }
      await recordProcessed(ctx, args.clientMutationId, "updateEntry", args.id);
      ctx.invalidateQueries();
      return { ok: true, id: args.id, message: "اصلاح شد." };
    },
  }),

  deleteEntry: defineAction({
    description: "Soft-deletes a log entry (kept in history, excluded from the doctor report) or restores it.",
    request: z.object({
      id: z.number().int(), restore: z.boolean().default(false),
      actor: z.string().max(60).default("خانواده"), reason: z.string().max(300).default(""),
      clientMutationId: mutationIdSchema,
    }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "deleteEntry");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      const db = ctx.db<typeof schema>();
      const rows = await db.select().from(schema.entries).where(eq(schema.entries.id, args.id));
      const row = rows[0];
      if (!row) return { ok: false, id: null, message: "این ثبت پیدا نشد." };
      // L7: deleting/restoring an injected dose record is owner-only.
      let rowPayload: Record<string, unknown> = {};
      try {
        const parsed = JSON.parse(row.payload) as unknown;
        if (parsed && typeof parsed === "object") {
          rowPayload = parsed as Record<string, unknown>;
        }
      } catch { rowPayload = {}; }
      const isDose = row.kind === "basal"
        || (row.kind === "meal" && (row.status === "injected"
          || row.status === "pending"
          || ["ask", "recheck"].includes(
            String((rowPayload.snackRule as { outcome?: unknown } | null)
              ?.outcome ?? ""))));
      if (isDose && ownerAccess(ctx)) {
        return {
          ok: false, id: null,
          message: "حذف یا برگرداندن ثبت تزریق فقط با حساب مدیر ممکن است.",
        };
      }
      let history: Record<string, unknown>[] = [];
      try {
        const parsed = JSON.parse(row.history) as unknown;
        if (Array.isArray(parsed)) history = parsed as Record<string, unknown>[];
      } catch { history = []; }
      if (args.clientMutationId
        && history.some((h) => h.clientMutationId === args.clientMutationId)) {
        await recordProcessed(ctx, args.clientMutationId, "deleteEntry", args.id);
        return { ok: true, id: args.id, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      }
      history.push({
        clientMutationId: args.clientMutationId ?? null,
        at: new Date().toISOString(), actor: verifiedActor(ctx),
        actorLabel: args.actor,
        action: args.restore ? "restore" : "delete", reason: args.reason,
      });
      await db.update(schema.entries).set({
        deletedAt: args.restore ? null : new Date(),
        history: JSON.stringify(history), updatedAt: new Date(),
      }).where(eq(schema.entries.id, args.id));
      await recordProcessed(ctx, args.clientMutationId, "deleteEntry", args.id);
      ctx.invalidateQueries();
      return { ok: true, id: args.id, message: args.restore ? "برگردانده شد." : "حذف شد." };
    },
  }),

  verifyPin: defineAction({
    description: "Checks the manager PIN for the settings area.",
    request: z.object({ pin: z.string().min(4).max(12) }),
    response: z.object({ ok: z.boolean(), message: z.string() }),
    async handler(ctx, args) {
      if (ownerAccess(ctx)) return { ok: false, message: "تنظیمات فقط با حساب مدیر باز می‌شود." };
      const gate = await pinGate(ctx, args.pin);
      return gate ? { ok: false, message: gate } : { ok: true, message: "" };
    },
  }),

  setPin: defineAction({
    description: "Sets or changes the manager PIN (owner only; current PIN required when one exists).",
    request: z.object({ pin: z.string().min(6).max(12), currentPin: z.string().max(12).default("") }),
    response: okSchema,
    async handler(ctx, args) {
      const deniedPin = ownerAccess(ctx);
      if (deniedPin) return { ok: false, id: null, message: deniedPin };
      const db = ctx.db<typeof schema>();
      const rows = await db.select().from(schema.settings).where(eq(schema.settings.id, 1));
      const row = rows[0];
      if (row?.pinHash) {
        const gate = await pinGate(ctx, args.currentPin);
        if (gate) return { ok: false, id: null, message: gate };
      }
      const pinHash = await hashPin(args.pin);
      await db.delete(schema.pinAttempts);
      if (row) {
        await db.update(schema.settings).set({
          pinHash, pinFailedCount: 0, pinLockedUntil: null, updatedAt: new Date(),
        }).where(eq(schema.settings.id, 1));
      } else {
        const { settings: s } = await loadSettings(ctx);
        await db.insert(schema.settings).values({ id: 1, payload: JSON.stringify(s), pinHash });
      }
      ctx.invalidateQueries();
      return { ok: true, id: null, message: "رمز مدیر ثبت شد." };
    },
  }),

  updateSettings: defineAction({
    description: "Updates doctor-order settings (owner + PIN when set) and appends an immutable history record.",
    request: z.object({
      settings: settingsSchema,
      pin: z.string().max(12).default(""),
      actor: z.string().max(60).default("مدیر"),
      reason: z.string().trim().min(1).max(500),
      doctorConfirmed: z.boolean(),
      // The settings version the manager was looking at. If the other
      // phone saved meanwhile, this save is refused instead of silently
      // overwriting the newer doctor order.
      expectedSettingsUpdatedAt: z.string().nullable().optional(),
    }),
    response: okSchema,
    async handler(ctx, args) {
      const deniedSettings = ownerAccess(ctx);
      if (deniedSettings) return { ok: false, id: null, message: deniedSettings };
      const db = ctx.db<typeof schema>();
      const rows = await db.select().from(schema.settings).where(eq(schema.settings.id, 1));
      const row = rows[0];
      // L1: no doctor-order save without a manager PIN. The UI sets the
      // PIN first in the same flow; this refuses any bypass.
      if (!row?.pinHash) {
        return {
          ok: false, id: null,
          message: "اول رمز مدیر (حداقل ۶ رقم) را بگذار؛ بدون رمز، تنظیمات پزشک ذخیره نمی‌شود.",
        };
      }
      const gate = await pinGate(ctx, args.pin);
      if (gate) return { ok: false, id: null, message: gate };
      /* Fixed-coefficient mode is applied here, not trusted from the
         client: the stored per-meal coefficients always equal the one
         fixed number the manager saw, so dose validation can never
         read a different coefficient than the settings screen showed. */
      /* An older client sends no fixed fields: schema defaults would
         read as fixed=0 and flatten a valid equal-coefficient order to
         zero. Derive the fixed number from the equal coefficients. */
      const coeffIn = args.settings.coefficients;
      const derivedFixed = args.settings.fixedCoefficient > 0
        ? args.settings.fixedCoefficient
        : (coeffIn.breakfast > 0
          && coeffIn.breakfast === coeffIn.lunch
          && coeffIn.lunch === coeffIn.dinner
          && coeffIn.dinner === coeffIn.snack
          ? coeffIn.breakfast : args.settings.fixedCoefficient);
      if (args.settings.useFixedCoefficient && !(derivedFixed > 0)) {
        return {
          ok: false, id: null,
          message: "ضریب ثابت صفر است؛ اول ضریب ثابت یا ضریب هر وعده را درست بنویس.",
        };
      }
      const ns = args.settings.useFixedCoefficient
        ? {
          ...args.settings,
          fixedCoefficient: derivedFixed,
          coefficients: {
            breakfast: derivedFixed, lunch: derivedFixed,
            dinner: derivedFixed, snack: derivedFixed,
          },
        }
        : args.settings;
      if (ns.learning.aiEnabled && !ns.learning.aiConsentAt) {
        return {
          ok: false, id: null,
          message: "برای تحلیل پدرام اول رضایت را در تنظیمات تأیید کن.",
        };
      }
      /* Precise per-field errors (name, current value, correct range),
         never a generic "one of the numbers is wrong". */
      const fieldErrors = validateSettingsFields(ns);
      if (fieldErrors.length > 0) {
        return {
          ok: false, id: null,
          message: `ذخیره نشد. ${fieldErrors.map((e) => e.messageFa).join(" ")}`,
        };
      }
      const { settings: before } = await loadSettings(ctx);
      const after: Settings = { ...ns, settingsUpdatedAt: new Date().toISOString() };
      if (args.expectedSettingsUpdatedAt === undefined) {
        return { ok: false, id: null,
          message: "نسخه تنظیمات مشخص نیست و این ذخیره انجام نشد. صفحه را تازه کن و دوباره ذخیره کن." };
      }
      const expected = args.expectedSettingsUpdatedAt;
      const conflict = {
        ok: false, id: null,
        message: "تنظیمات روی گوشی دیگری عوض شده و این ذخیره انجام نشد تا عددهای تازه بازنویسی نشوند. صفحه را تازه کن، تنظیمات تازه را ببین و بعد دوباره ذخیره کن.",
      };
      if (row) {
        // Compare-and-swap in one statement: only save over the exact
        // version the manager saw.
        const saved = await db.all<{ id: number }>(sql`
          UPDATE settings SET payload = ${JSON.stringify(after)},
            updated_at = ${Date.now()}
          WHERE id = 1
            AND COALESCE(json_extract(payload, '$.settingsUpdatedAt'), '')
              = ${expected ?? ""}
          RETURNING id`);
        if (saved.length === 0) return conflict;
      } else {
        if (expected !== null) return conflict;
        const inserted = await db.insert(schema.settings)
          .values({ id: 1, payload: JSON.stringify(after) })
          .onConflictDoNothing().returning();
        if (inserted.length === 0) return conflict;
      }
      await db.insert(schema.settingsHistory).values({
        actor: verifiedActor(ctx),
        reason: args.reason
          + (ns.learning.aiEnabled && !before.learning.aiEnabled
            ? " | رضایت تحلیل ثبت شد (ارائه‌دهنده: پدرام Muse؛ بررسی دفتر کامل خانواده)"
            : ""),
        doctorConfirmed: args.doctorConfirmed ? 1 : 0,
        beforePayload: JSON.stringify(before), afterPayload: JSON.stringify(after),
      });
      ctx.invalidateQueries();
      return { ok: true, id: null, message: "تنظیمات ذخیره شد." };
    },
  }),

  toggleFavorite: defineAction({
    description: "Adds or removes a food from favorites.",
    request: z.object({
      foodId: z.string().min(1).max(80),
      /* Explicit desired state makes a resend idempotent (D14):
         toggling twice on a lost response silently un-favorites. */
      desired: z.boolean().optional(),
      clientMutationId: mutationIdSchema,
    }),
    response: z.object({ ok: z.boolean(), favorite: z.boolean() }),
    async handler(ctx, args) {
      if (familyAccess(ctx, true)) return { ok: false, favorite: false };
      const db = ctx.db<typeof schema>();
      const rows = await db.select().from(schema.favorites).where(eq(schema.favorites.foodId, args.foodId));
      if (args.desired !== undefined) {
        if (args.desired && !rows[0]) {
          await db.insert(schema.favorites).values({ foodId: args.foodId })
            .onConflictDoNothing();
        }
        if (!args.desired && rows[0]) {
          await db.delete(schema.favorites)
            .where(eq(schema.favorites.foodId, args.foodId));
        }
        await recordProcessed(ctx, args.clientMutationId, "toggleFavorite", null);
        ctx.invalidateQueries();
        return { ok: true, favorite: args.desired };
      }
      const favAlready = await processedResult(ctx, args.clientMutationId, "toggleFavorite");
      if (favAlready?.mismatch) return { ok: false, favorite: !!rows[0] };
      if (favAlready) {
        return { ok: true, favorite: !!rows[0] };
      }
      if (rows[0]) {
        await db.delete(schema.favorites).where(eq(schema.favorites.foodId, args.foodId));
        await recordProcessed(ctx, args.clientMutationId, "toggleFavorite", null);
        ctx.invalidateQueries();
        return { ok: true, favorite: false };
      }
      await db.insert(schema.favorites).values({ foodId: args.foodId });
      await recordProcessed(ctx, args.clientMutationId, "toggleFavorite", null);
      ctx.invalidateQueries();
      return { ok: true, favorite: true };
    },
  }),

  saveUsualMeal: defineAction({
    description: "Saves a usual meal (named set of foods) for one-tap reuse.",
    request: z.object({
      name: z.string().trim().min(1).max(80), items: z.array(payloadSchema).min(1).max(30),
      clientMutationId: mutationIdSchema,
    }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "saveUsualMeal");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      for (const it of args.items) {
        const foodId = typeof it.foodId === "string" ? it.foodId : "";
        const factor = num(it.factor);
        if (!foodId || factor === null || factor <= 0 || factor > 100) {
          return { ok: false, id: null, message: "یکی از غذاهای وعده همیشگی درست نیست." };
        }
        if (!foodId.startsWith("custom:") && !foodId.startsWith("unknown:")
          && BANK_FOOD_UNITS[foodId] === undefined) {
          return { ok: false, id: null, message: "یکی از غذاهای وعده همیشگی در بانک غذا نیست." };
        }
      }
      const db = ctx.db<typeof schema>();
      const itemsText = JSON.stringify(args.items);
      const dup = (await db.select().from(schema.usualMeals)
        .where(eq(schema.usualMeals.name, args.name)))
        .find((u) => u.items === itemsText);
      if (dup) {
        await recordProcessed(ctx, args.clientMutationId, "saveUsualMeal", dup.id);
        return { ok: true, id: dup.id, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      }
      const [row] = await db.insert(schema.usualMeals)
        .values({ name: args.name, items: itemsText }).returning();
      await recordProcessed(ctx, args.clientMutationId, "saveUsualMeal", row?.id ?? null);
      ctx.invalidateQueries();
      return { ok: true, id: row?.id ?? null, message: "وعده همیشگی ذخیره شد." };
    },
  }),

  deleteUsualMeal: defineAction({
    description: "Deletes a saved usual meal.",
    request: z.object({ id: z.number().int(), clientMutationId: mutationIdSchema }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "deleteUsualMeal");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      const db = ctx.db<typeof schema>();
      await db.delete(schema.usualMeals).where(eq(schema.usualMeals.id, args.id));
      await recordProcessed(ctx, args.clientMutationId, "deleteUsualMeal", args.id);
      ctx.invalidateQueries();
      return { ok: true, id: args.id, message: "حذف شد." };
    },
  }),

  addCustomFood: defineAction({
    description: "Saves a family-added food from its package label (total carbohydrate grams for a stated amount) so it can be picked and calculated like bank foods.",
    request: z.object({
      clientKey: z.string().min(8).max(80),
      name: z.string().trim().min(1).max(80),
      labelCarbsG: z.number().min(0).max(1000),
      labelFatG: z.number().min(0).max(1000).nullable().default(null),
      labelProteinG: z.number().min(0).max(1000).nullable().default(null),
      labelAmount: z.number().gt(0).max(100000),
      labelUnit: z.enum(["gram", "ml", "piece", "glass", "package", "spoon"]),
      zeroCarbsConfirmed: z.boolean().default(false),
      clientMutationId: mutationIdSchema,
    }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "addCustomFood");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      // Zero only with the family's explicit confirmation that the label
      // itself says total carbohydrate 0 — missing carbs are unknown.
      if (args.labelCarbsG === 0 && !args.zeroCarbsConfirmed) {
        return {
          ok: false, id: null,
          message: "کربوهیدرات صفر فقط با تأیید صریح «روی برچسب کربوهیدرات کل: ۰ نوشته» ذخیره می‌شود.",
        };
      }
      // Carbohydrate cannot weigh more than the food itself: catches the
      // classic per-100g vs per-pack mix-up and extra-zero typos.
      if ((args.labelUnit === "gram" || args.labelUnit === "ml")
        && args.labelCarbsG > args.labelAmount) {
        return {
          ok: false, id: null,
          message: "کربوهیدرات از وزن خود خوراکی بیشتر شده؛ عدد برچسب یا مقدارش را دوباره چک کن.",
        };
      }
      if (args.labelUnit !== "gram" && args.labelUnit !== "ml"
        && args.labelCarbsG / args.labelAmount > 500) {
        return { ok: false, id: null, message: "عدد کربوهیدرات برچسب غیرعادی است و ذخیره نمی‌شود." };
      }
      // Fat/protein: blank stays unknown (null), never zero. When printed,
      // the same impossible-weight guards apply.
      for (const [value, label] of [
        [args.labelFatG, "چربی"], [args.labelProteinG, "پروتئین"],
      ] as const) {
        if (value === null) continue;
        if ((args.labelUnit === "gram" || args.labelUnit === "ml")
          && value > args.labelAmount) {
          return { ok: false, id: null, message: `${label} از وزن خود خوراکی بیشتر شده؛ عدد برچسب یا مقدارش را دوباره چک کن.` };
        }
        if (args.labelUnit !== "gram" && args.labelUnit !== "ml"
          && value / args.labelAmount > 500) {
          return { ok: false, id: null, message: `عدد ${label} برچسب غیرعادی است و ذخیره نمی‌شود.` };
        }
      }
      const db = ctx.db<typeof schema>();
      const [row] = await db.insert(schema.customFoods).values({
        clientKey: args.clientKey, name: args.name,
        labelCarbsG: args.labelCarbsG, labelFatG: args.labelFatG,
        labelProteinG: args.labelProteinG,
        labelAmount: args.labelAmount,
        labelUnit: args.labelUnit,
        zeroConfirmed: args.zeroCarbsConfirmed ? 1 : 0,
      }).onConflictDoNothing().returning();
      await recordProcessed(ctx, args.clientMutationId, "addCustomFood", row?.id ?? null);
      ctx.invalidateQueries();
      return { ok: true, id: row?.id ?? null, message: "خوراکی به «خوراکی‌های من» اضافه شد." };
    },
  }),

  deleteCustomFood: defineAction({
    description: "Deletes a family-added label food from «خوراکی‌های من».",
    request: z.object({ clientKey: z.string().min(8).max(80), clientMutationId: mutationIdSchema }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "deleteCustomFood");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      const db = ctx.db<typeof schema>();
      await db.delete(schema.customFoods)
        .where(eq(schema.customFoods.clientKey, args.clientKey));
      await recordProcessed(ctx, args.clientMutationId, "deleteCustomFood", null);
      ctx.invalidateQueries();
      return { ok: true, id: null, message: "حذف شد." };
    },
  }),

  addUnknownFood: defineAction({
    description: "Remembers an unknown-carb food (pack printed no total carbohydrate) by name and amount, shared between family phones; never counted as zero.",
    request: z.object({
      clientKey: z.string().min(8).max(80),
      name: z.string().trim().min(1).max(80),
      eaten: z.number().gt(0).max(100000),
      unitFa: z.string().trim().min(1).max(20),
      clientMutationId: mutationIdSchema,
    }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "addUnknownFood");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      const db = ctx.db<typeof schema>();
      // One row per exact name: migrating the same phone-local list from
      // both parents' phones converges to one shared reminder.
      const [row] = await db.insert(schema.unknownFoods).values({
        clientKey: args.clientKey, name: args.name,
        eaten: args.eaten, unitFa: args.unitFa,
      }).onConflictDoUpdate({
        target: schema.unknownFoods.name,
        set: { eaten: args.eaten, unitFa: args.unitFa, updatedAt: new Date() },
      }).returning();
      await recordProcessed(ctx, args.clientMutationId, "addUnknownFood", row?.id ?? null);
      ctx.invalidateQueries();
      return { ok: true, id: row?.id ?? null, message: "خوراکی نامشخص برای دفعات بعد نگه داشته شد." };
    },
  }),

  updateUnknownFood: defineAction({
    description: "Edits a remembered unknown-carb food (name, amount or unit).",
    request: z.object({
      clientKey: z.string().min(8).max(80),
      name: z.string().trim().min(1).max(80),
      eaten: z.number().gt(0).max(100000),
      unitFa: z.string().trim().min(1).max(20),
      clientMutationId: mutationIdSchema,
    }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "updateUnknownFood");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      const db = ctx.db<typeof schema>();
      // L3: one atomic UPDATE; a same-name row on the other phone can
      // never surface as a raw unique-constraint 500.
      const updated = await db.all<{ id: number }>(sql`
        UPDATE unknown_foods SET name = ${args.name}, eaten = ${args.eaten},
          unit_fa = ${args.unitFa}, updated_at = ${Date.now()}
        WHERE client_key = ${args.clientKey}
          AND NOT EXISTS (SELECT 1 FROM unknown_foods
            WHERE name = ${args.name} AND client_key <> ${args.clientKey})
        RETURNING id`);
      if (updated.length === 0) {
        const clash = await db.select().from(schema.unknownFoods)
          .where(eq(schema.unknownFoods.name, args.name));
        if (clash[0] && clash[0].clientKey !== args.clientKey) {
          return { ok: false, id: null, message: "خوراکی نامشخص دیگری با همین اسم هست؛ اسم را کمی فرق بده." };
        }
        return { ok: false, id: null, message: "این خوراکی نامشخص پیدا نشد؛ شاید روی گوشی دیگری حذف شده." };
      }
      const rowId = updated[0]?.id ?? null;
      await recordProcessed(ctx, args.clientMutationId, "updateUnknownFood", rowId);
      ctx.invalidateQueries();
      return { ok: true, id: rowId, message: "خوراکی نامشخص اصلاح شد." };
    },
  }),

  deleteUnknownFood: defineAction({
    description: "Deletes a remembered unknown-carb food from the shared list.",
    request: z.object({
      clientKey: z.string().min(8).max(80), clientMutationId: mutationIdSchema,
    }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "deleteUnknownFood");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      const db = ctx.db<typeof schema>();
      await db.delete(schema.unknownFoods)
        .where(eq(schema.unknownFoods.clientKey, args.clientKey));
      await recordProcessed(ctx, args.clientMutationId, "deleteUnknownFood", null);
      ctx.invalidateQueries();
      return { ok: true, id: null, message: "حذف شد." };
    },
  }),

  markEducation: defineAction({
    description: "Marks a daily education card as read.",
    request: z.object({ cardId: z.string().min(1).max(80), clientMutationId: mutationIdSchema }),
    response: okSchema,
    async handler(ctx, args) {
      const denied = familyAccess(ctx, true);
      if (denied) return { ok: false, id: null, message: denied };
      const already = await processedResult(ctx, args.clientMutationId, "markEducation");
      if (already?.mismatch) return { ok: false, id: null, message: MUTATION_MISMATCH_MSG };
      if (already) return { ok: true, id: already.resultId, message: "قبلاً ثبت شده بود؛ دوباره ساخته نشد." };
      const db = ctx.db<typeof schema>();
      const rows = await db.select().from(schema.educationProgress)
        .where(eq(schema.educationProgress.cardId, args.cardId));
      if (!rows[0]) await db.insert(schema.educationProgress).values({ cardId: args.cardId });
      await recordProcessed(ctx, args.clientMutationId, "markEducation", null);
      ctx.invalidateQueries();
      return { ok: true, id: null, message: "خوانده شد." };
    },
  }),

  importBackup: defineAction({
    description: "Restores log entries from a family backup file (owner + PIN; existing records are never duplicated or overwritten).",
    request: z.object({
      pin: z.string().max(12).default(""),
      entries: z.array(z.object({
        kind: z.enum(["glucose", "meal", "basal", "hypo", "note"]),
        status: z.string().max(40),
        occurredAt: z.string().max(40),
        payload: payloadSchema,
        clientMutationId: z.string().max(80).nullable().default(null),
      })).max(2000),
      unknownFoods: z.array(z.object({
        clientKey: z.string().max(80).default(""),
        name: z.string().trim().min(1).max(80),
        eaten: z.number().gt(0).max(100000),
        unitFa: z.string().trim().min(1).max(20),
      })).max(500).default([]),
      customFoods: z.array(z.object({
        clientKey: z.string().min(8).max(80),
        name: z.string().trim().min(1).max(80),
        labelCarbsG: z.number().min(0).max(1000),
        labelFatG: z.number().min(0).max(1000).nullable().default(null),
        labelProteinG: z.number().min(0).max(1000).nullable().default(null),
        labelAmount: z.number().gt(0).max(100000),
        labelUnit: z.enum(["gram", "ml", "piece", "glass", "package", "spoon"]),
        zeroConfirmed: z.boolean().default(false),
      })).max(500).default([]),
      favorites: z.array(z.string().max(80)).max(500).default([]),
      usualMeals: z.array(z.object({
        name: z.string().trim().min(1).max(80),
        items: z.array(payloadSchema).min(1).max(30),
      })).max(100).default([]),
      educationRead: z.array(z.string().max(80)).max(500).default([]),
    }),
    response: z.object({
      ok: z.boolean(), message: z.string(),
      imported: z.number(), skipped: z.number(),
    }),
    async handler(ctx, args) {
      const denied = ownerAccess(ctx);
      if (denied) return { ok: false, message: denied, imported: 0, skipped: 0 };
      const gate = await pinGate(ctx, args.pin);
      if (gate) return { ok: false, message: gate, imported: 0, skipped: 0 };
      const db = ctx.db<typeof schema>();
      const { settings: s, corrupt } = await loadSettings(ctx);
      // L2: preload dedupe/duplicate state once instead of per-row queries.
      const existingMutationIds = new Set(
        (await db.all<{ client_mutation_id: string }>(sql`
          SELECT client_mutation_id FROM entries
          WHERE client_mutation_id IS NOT NULL`))
          .map((r) => r.client_mutation_id));
      // B7/D6: rows without a mutation id dedupe by content fingerprint,
      // so restoring the same old backup twice never duplicates them.
      const fingerprint = (kind: string, status: string,
        occurredMs: number, payload: Record<string, unknown>) => {
        const clean = { ...payload };
        delete clean.unverifiedImport;
        delete clean.contextChangedWhileOffline;
        delete clean.settingsChangedWhileOffline;
        return `${kind}|${status}|${occurredMs}|${canonicalJson(clean)}`;
      };
      const existingFingerprints = new Set<string>();
      for (const r of await db.all<{ kind: string; status: string;
        occurred_at: number; payload: string }>(sql`
          SELECT kind, status, occurred_at, payload FROM entries
          WHERE client_mutation_id IS NULL`)) {
        try {
          existingFingerprints.add(fingerprint(r.kind, r.status,
            r.occurred_at, JSON.parse(r.payload) as Record<string, unknown>));
        } catch { /* corrupt row: no fingerprint */ }
      }
      const injectedTimes = (await db.all<{ occurred_at: number }>(sql`
        SELECT occurred_at FROM entries
        WHERE kind = 'meal' AND status = 'injected' AND deleted_at IS NULL`))
        .map((r) => r.occurred_at);
      const basalDays = new Set(
        (await db.all<{ occurred_at: number }>(sql`
          SELECT occurred_at FROM entries
          WHERE kind = 'basal' AND deleted_at IS NULL`))
          .map((r) => new Date(r.occurred_at + 210 * 60000)
            .toISOString().slice(0, 10)));
      // Label foods first (validated like addCustomFood), so restored
      // meals rebuild against the same label values incl. fat/protein.
      for (const c of args.customFoods) {
        const bad = (c.labelCarbsG === 0 && !c.zeroConfirmed)
          || ((c.labelUnit === "gram" || c.labelUnit === "ml")
            && (c.labelCarbsG > c.labelAmount
              || (c.labelFatG ?? 0) > c.labelAmount
              || (c.labelProteinG ?? 0) > c.labelAmount));
        if (bad) continue;
        await db.insert(schema.customFoods).values({
          clientKey: c.clientKey, name: c.name,
          labelCarbsG: c.labelCarbsG, labelFatG: c.labelFatG,
          labelProteinG: c.labelProteinG, labelAmount: c.labelAmount,
          labelUnit: c.labelUnit, zeroConfirmed: c.zeroConfirmed ? 1 : 0,
        }).onConflictDoNothing();
      }
      let imported = 0;
      let skipped = 0;
      let unverified = 0;
      const sortedEntries = [...args.entries].sort(
        (a, b) => a.occurredAt.localeCompare(b.occurredAt));
      for (const e of sortedEntries) {
        const occurredAt = new Date(e.occurredAt);
        if (validateKindStatus(e.kind, e.status) || validateOccurredAt(occurredAt, 3650)) {
          skipped += 1;
          continue;
        }
        if (e.clientMutationId && existingMutationIds.has(e.clientMutationId)) {
          skipped += 1; continue;
        }
        if (!e.clientMutationId && existingFingerprints.has(fingerprint(
          e.kind, e.status, occurredAt.getTime(),
          e.payload as Record<string, unknown>))) {
          skipped += 1; continue;
        }
        // Validate like a live entry (meal dose rebuilt from its stored
        // snapshot within bounded ranges, basal/hypo/glucose rules).
        // Anything that fails basic sanity is skipped; a meal that
        // fails dose validation is kept only as «بازبینی‌نشده» and is
        // excluded from learning and last-dose calculations.
        let payload: Record<string, unknown> = { ...e.payload };
        let err: string | null = null;
        if (e.kind === "meal") {
          err = corrupt ? "تنظیمات خوانا نیست"
            : await validateMeal(ctx, payload, s, e.status, false, true, e.occurredAt);
          const g = num(payload.glucose);
          const fu = num(payload.finalUnits);
          if (err && (validateGlucoseValue(g) || fu === null || fu < 0
            || fu > MAX_RAPID_UNITS || !Array.isArray(payload.items))) {
            skipped += 1; continue;
          }
        } else if (e.kind === "glucose") err = validateGlucoseValue(num(payload.glucose));
        else if (e.kind === "basal") err = validateBasalUnits(payload, s.penStepBasal);
        else if (e.kind === "hypo") err = validateHypoPayload(payload);
        if (err && e.kind !== "meal") { skipped += 1; continue; }
        if (!err && e.kind === "basal"
          && reasonText(payload, "overrideReason").length < 2) {
          const day = new Date(occurredAt.getTime() + 210 * 60000)
            .toISOString().slice(0, 10);
          if (basalDays.has(day)) { skipped += 1; continue; }
        }
        // M1: regimen snapshot must equal current doctor settings, or
        // the meal is kept only as unverified (never learning/last-dose).
        if (!err && e.kind === "meal" && !importRegimenMatchesCurrent(payload, s)) {
          err = "دستور ذخیره‌شده با تنظیمات فعلی نمی‌خواند";
        }
        // Duplicate-dose check against the existing log (preloaded).
        if (!err && e.kind === "meal" && e.status === "injected"
          && reasonText(payload, "duplicateReason").length < 2) {
          const windowMs = Math.round(s.duplicateHours * 3600000);
          if (injectedTimes.some(
            (at) => Math.abs(at - occurredAt.getTime()) < windowMs)) {
            err = "دوز تکراری در بازه هشدار";
          }
        }
        if (err) {
          payload = { ...payload, unverifiedImport: true };
          unverified += 1;
        }
        const inserted = await db.insert(schema.entries).values({
          kind: e.kind, status: e.status, occurredAt,
          payload: JSON.stringify(payload),
          clientMutationId: e.clientMutationId,
        }).onConflictDoNothing().returning();
        if (inserted.length === 0) { skipped += 1; continue; }
        if (e.clientMutationId) existingMutationIds.add(e.clientMutationId);
        else existingFingerprints.add(fingerprint(
          e.kind, e.status, occurredAt.getTime(), payload));
        if (e.kind === "meal" && e.status === "injected" && !err) {
          injectedTimes.push(occurredAt.getTime());
        }
        if (e.kind === "basal") {
          basalDays.add(new Date(occurredAt.getTime() + 210 * 60000)
            .toISOString().slice(0, 10));
        }
        imported += 1;
      }
      let unknownsRestored = 0;
      for (const u of args.unknownFoods) {
        await db.insert(schema.unknownFoods).values({
          clientKey: u.clientKey.length >= 8 ? u.clientKey : `backup-${Date.now()}-${unknownsRestored}`,
          name: u.name, eaten: u.eaten, unitFa: u.unitFa,
        }).onConflictDoUpdate({
          target: schema.unknownFoods.name,
          set: { eaten: u.eaten, unitFa: u.unitFa, updatedAt: new Date() },
        });
        unknownsRestored += 1;
      }
      for (const foodId of args.favorites) {
        await db.insert(schema.favorites).values({ foodId })
          .onConflictDoNothing();
      }
      const existingUsual = new Set(
        (await db.select().from(schema.usualMeals)).map((u) => u.name));
      for (const u of args.usualMeals) {
        if (!existingUsual.has(u.name)) {
          await db.insert(schema.usualMeals)
            .values({ name: u.name, items: JSON.stringify(u.items) });
        }
      }
      for (const cardId of args.educationRead) {
        await db.insert(schema.educationProgress).values({ cardId })
          .onConflictDoNothing();
      }
      ctx.invalidateQueries();
      return {
        ok: true, imported, skipped,
        message: `${imported} ثبت برگشت؛ ${skipped} ثبت تکراری یا نامعتبر رد شد.`
          + (unverified > 0
            ? ` ${unverified} ثبت «بازبینی‌نشده» علامت خورد و در یادگیری و حساب دوز استفاده نمی‌شود.` : "")
          + (unknownsRestored > 0
            ? ` ${unknownsRestored} خوراکی نامشخص هم برگشت.` : ""),
      };
    },
  }),


  analyzePatterns: defineAction({
    description: "Optional AI pattern analysis over anonymized aggregates only (owner + PIN, manager opt-in); suggestions are for doctor discussion, never an immediate dose.",
    request: z.object({ pin: z.string().max(12).default("") }),
    response: z.object({ ok: z.boolean(), message: z.string() }),
    async handler(ctx, args) {
      const denied = ownerAccess(ctx);
      if (denied) return { ok: false, message: denied };
      const gate = await pinGate(ctx, args.pin);
      if (gate) return { ok: false, message: gate };
      const { settings: s, corrupt } = await loadSettings(ctx);
      if (corrupt) return { ok: false, message: "تنظیمات خوانا نیست؛ اول دستور پزشک را در تنظیمات ذخیره کن." };
      if (!s.learning.aiEnabled || !s.learning.aiConsentAt) {
        return { ok: false, message: "تحلیل هوش مصنوعی در تنظیمات مدیر خاموش است یا رضایتش ثبت نشده؛ هسته یادگیری محلی بدون آن کار می‌کند." };
      }
      if (!s.learning.enabled) {
        return { ok: false, message: "یادگیری در تنظیمات خاموش است؛ تحلیل هوش مصنوعی هم انجام نمی‌شود." };
      }
      const db = ctx.db<typeof schema>();
      const sinceMs = Date.now() - 30 * 86400000;
      const rows = await db.select().from(schema.entries)
        .where(sql`deleted_at IS NULL AND occurred_at > ${sinceMs}`)
        .orderBy(asc(schema.entries.occurredAt)).limit(3000);
      const learningEntries = rows.flatMap((row) => {
        try {
          return [{
            id: row.id, kind: row.kind, status: row.status,
            occurredAt: row.occurredAt.toISOString(),
            payload: JSON.parse(row.payload) as Record<string, unknown>,
          }];
        } catch { return []; }
      });
      const learned = computeLearning(learningEntries, {
        settings: { enabled: s.learning.enabled, resetAt: s.learning.resetAt },
        beforeIso: new Date().toISOString(),
        insulinDurationHours: s.snackRule.insulinDurationHours,
        correctionDivisor: s.correctionDivisor,
        coefficients: s.coefficients,
        hypoThreshold: s.hypoThreshold,
      });
      if (learned.certainEpisodes < 3) {
        return { ok: false, message: "هنوز مشاهده کامل کافی نیست؛ بعد از چند وعده با اندازه‌گیری بعدی دوباره تلاش کن." };
      }
      // Anonymized aggregates ONLY: no name, id, location, date, food name
      // or free text leaves this server. Meal kind, glucose/insulin
      // numbers and learned parameters are the whole payload.
      const mealAgg = (meal: string) => {
        const eps = learned.episodes.filter((e) => e.meal === meal && e.certain);
        const mean = (xs: (number | null)[]) => {
          const vs = xs.filter((v): v is number => v !== null);
          return vs.length ? Math.round(vs.reduce((a, b) => a + b, 0) / vs.length) : null;
        };
        return {
          episodes: eps.length,
          meanStartGlucose: mean(eps.map((e) => e.startGlucose)),
          meanEndGlucose: mean(eps.map((e) => e.endGlucose)),
          meanResidual: mean(eps.map((e) => e.residual)),
          highEndings: eps.filter((e) => e.outcome === "high").length,
          lowEndings: eps.filter((e) => e.outcome === "low").length,
        };
      };
      // M6 minimization: no basal/coefficients/thresholds leave the
      // server — only learned parameters and meal aggregates.
      const aggregates = {
        condition: "child with type 1 diabetes, insulin pens, fingerstick checks",
        learned: {
          iobTrust: learned.iobTrust, mealBias: learned.mealBias,
          carbResponse: learned.carbResponse,
          fatProteinBias: learned.fatProteinBias,
          activityBias: learned.activityBias, illnessBias: learned.illnessBias,
          correctionSensitivity: learned.correctionSensitivity,
          meanAbsPredictionError: learned.meanAbsError,
          confidence: learned.confidence,
        },
        meals: {
          breakfast: mealAgg("breakfast"), lunch: mealAgg("lunch"),
          dinner: mealAgg("dinner"), snack: mealAgg("snack"),
        },
        fasting: learned.fasting, bedtime: learned.bedtime, night: learned.night,
        hypoEvents30d: rows.filter((r) => r.kind === "hypo").length,
      };
      const aiSchema = z.object({
        summaryFa: z.string().max(2000),
        suggestionsFa: z.array(z.string().max(500)).max(6),
      });
      let result: z.infer<typeof aiSchema>;
      try {
        result = await ctx.inference.complete(
          `Aggregated, anonymized diabetes log patterns (no identifiers):\n${JSON.stringify(aggregates)}\n\n`
          + "Write in simple Persian: (1) a short summary of the patterns, "
          + "(2) up to 6 suggestions the family should DISCUSS WITH THE DOCTOR. "
          + "Never instruct an immediate dose change, never change basal/coefficients yourself, "
          + "and say when data is too thin for a conclusion.",
          { schema: aiSchema },
        );
      } catch {
        return { ok: false, message: "تحلیل هوش مصنوعی انجام نشد؛ هسته یادگیری محلی همچنان کار می‌کند. بعداً دوباره تلاش کن." };
      }
      const after: Settings = {
        ...s,
        learning: {
          ...s.learning,
          aiAnalysis: {
            atIso: new Date().toISOString(),
            summaryFa: result.summaryFa,
            suggestions: result.suggestionsFa.map((textFa, i) => ({
              id: `ai-${Date.now()}-${i}`, textFa, status: "pending" as const,
            })),
          },
        },
        settingsUpdatedAt: new Date().toISOString(),
      };
      if (!(await saveSettingsCas(ctx, s, after))) {
        return { ok: false, message: "تنظیمات هم‌زمان روی گوشی دیگری عوض شد؛ تحلیل ذخیره نشد تا تنظیمات تازه بازنویسی نشوند. دوباره تلاش کن." };
      }
      await db.insert(schema.settingsHistory).values({
        actor: verifiedActor(ctx),
        reason: "تحلیل الگوی هوش مصنوعی (جمع‌بندی ناشناس، با رضایت ثبت‌شده مدیر) ذخیره شد",
        doctorConfirmed: 0,
        beforePayload: JSON.stringify(s), afterPayload: JSON.stringify(after),
      });
      ctx.invalidateQueries();
      return { ok: true, message: "تحلیل آماده شد؛ پیشنهادها پایین همین بخش است و بدون تأیید تو اعمال نمی‌شود." };
    },
  }),

  updateLearningState: defineAction({
    description: "Records manager accept/reject decisions on learning/AI suggestions (owner + PIN); never changes doctor settings.",
    request: z.object({
      pin: z.string().max(12).default(""),
      dismissedSuggestionIds: z.array(z.string().max(80)).max(100).optional(),
      aiSuggestion: z.object({
        id: z.string().max(80),
        status: z.enum(["pending", "accepted", "rejected"]),
      }).optional(),
    }),
    response: z.object({ ok: z.boolean(), message: z.string() }),
    async handler(ctx, args) {
      const denied = ownerAccess(ctx);
      if (denied) return { ok: false, message: denied };
      const gate = await pinGate(ctx, args.pin);
      if (gate) return { ok: false, message: gate };
      const { settings: s, corrupt } = await loadSettings(ctx);
      if (corrupt) return { ok: false, message: "تنظیمات خوانا نیست." };
      const aiAnalysis = s.learning.aiAnalysis && args.aiSuggestion
        ? {
          ...s.learning.aiAnalysis,
          suggestions: s.learning.aiAnalysis.suggestions.map((x) =>
            x.id === args.aiSuggestion?.id
              ? { ...x, status: args.aiSuggestion.status } : x),
        }
        : s.learning.aiAnalysis;
      const after: Settings = {
        ...s,
        learning: {
          ...s.learning,
          dismissedSuggestionIds: args.dismissedSuggestionIds
            ?? s.learning.dismissedSuggestionIds,
          aiAnalysis,
        },
        /* Learning decisions are not doctor-order data: keep the
           settings CAS version so a dirty settings draft on the same
           phone does not false-conflict. */
        settingsUpdatedAt: s.settingsUpdatedAt,
      };
      if (!(await saveSettingsCas(ctx, s, after))) {
        return { ok: false, message: "تنظیمات هم‌زمان عوض شد؛ این تغییر ذخیره نشد. صفحه را تازه کن و دوباره بزن." };
      }
      ctx.invalidateQueries();
      return { ok: true, message: "ثبت شد." };
    },
  }),

  getSourcePackage: defineAction({
    description: "Returns the clean source package files for review/APK building (owner + manager PIN only; no medical data or secrets).",
    request: z.object({ pin: z.string().max(12).default("") }),
    response: z.object({
      ok: z.boolean(), message: z.string(),
      files: z.array(z.object({ path: z.string(), content: z.string() })),
    }),
    async handler(ctx, args) {
      const denied = ownerAccess(ctx);
      if (denied) return { ok: false, message: denied, files: [] };
      const gate = await pinGate(ctx, args.pin);
      if (gate) return { ok: false, message: gate, files: [] };
      return { ok: true, message: "", files: sourcePackageFiles() };
    },
  }),
} satisfies ActionsModule;
