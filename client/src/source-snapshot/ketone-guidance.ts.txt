/* Smart ketone guidance (2026-12-26, family correction + research).
 *
 * One high reading is NOT a ketone alarm. ADA asks for a ketone test
 * when glucose stays >=250 for at least 2 hours, or the child is ill /
 * unwell; UCSF and Seattle Children's say the same in practice:
 * above 250 on two consecutive readings, or illness/vomiting.
 * Seattle also flags >300 for >3 hours. ISPAD 2022 covers sick-day
 * monitoring and pump failure, with no fixed persistence duration
 * for a well child on pens. So: a single >=threshold (even 377) in a
 * well child with correction given = calm watch + recheck glucose in
 * 2 hours, no ketone alarm. Test ketones now when the recheck is
 * still >=threshold (two consecutive / >=2 h persistence), glucose
 * is not falling or rising, >300 at 3 h despite correction, illness/
 * fever/poor intake/dehydration at any glucose, symptoms at any
 * glucose, or missed/uncertain insulin. No recheck logged at +2 h =
 * reminder to recheck glucose only, never a ketone alarm.
 * The doctor's plan (threshold, persistence, test-on-first-high,
 * sick-day text) always overrides this. No ketone insulin dose is
 * ever prescribed here. Age ~12.5 has no separate threshold. */

export type KetoneSymptom =
  | "fever" | "nausea_vomiting" | "abdominal_pain" | "fast_breathing"
  | "fruity_breath" | "drowsiness" | "poor_intake" | "dehydration"
  | "missed_insulin";

export const KETONE_SYMPTOM_LABELS: Record<KetoneSymptom, string> = {
  fever: "تب دارد",
  nausea_vomiting: "تهوع / استفراغ",
  abdominal_pain: "دل‌درد",
  fast_breathing: "نفسش تند است",
  fruity_breath: "بوی میوه‌ای دهان",
  drowsiness: "خواب‌آلود / بی‌حال است",
  poor_intake: "کم می‌خورد / نمی‌نوشد",
  dehydration: "کم‌آب شده",
  missed_insulin: "انسولین جا افتاده / نامطمئن",
};

/** Symptoms that mean test now + urgent contact wording. */
export const DANGER_SYMPTOMS: KetoneSymptom[] = [
  "nausea_vomiting", "abdominal_pain", "fast_breathing",
  "fruity_breath", "drowsiness",
];

export interface KetoneReadingLite {
  glucose: number;
  atMs: number;
  ketoneResult?: string | null;
}

export interface KetoneDecisionInput {
  /** Glucose being registered now (null = no number yet). */
  glucose: number | null;
  nowMs: number;
  /** Configurable doctor threshold, default 250. */
  threshold?: number;
  /** Configurable persistence window, default 120 minutes. */
  persistenceMinutes?: number;
  /** Doctor option: test on the very first high reading. */
  testOnFirstHigh?: boolean;
  /** Prior readings, any order; the current one is not included. */
  priorReadings?: KetoneReadingLite[];
  /** Correction/meal insulin was given for this high. */
  correctionGiven?: boolean;
  sick?: boolean;
  symptoms?: KetoneSymptom[];
  /** Doctor's own sick-day/ketone plan text; overrides generic text. */
  doctorPlanFa?: string;
  /** Age in years from birthdate, when known. */
  ageYears?: number | null;
}

export type KetoneLevel = "none" | "watch" | "closed" | "test_now" | "urgent";

export interface KetoneDecision {
  level: KetoneLevel;
  /** One clear action for the mother, plain Persian. */
  messageFa: string;
  reason: string;
  /** Minutes until the glucose recheck alarm, when watching. */
  recheckGlucoseMinutes: number | null;
}

const fa = (n: number) => String(n).replace(/[0-9]/g,
  (c) => "۰۱۲۳۴۵۶۷۸۹"[Number(c)] ?? c);

export function decideKetone(input: KetoneDecisionInput): KetoneDecision {
  const threshold = input.threshold ?? 250;
  const persistence = input.persistenceMinutes ?? 120;
  const symptoms = input.symptoms ?? [];
  const danger = symptoms.filter((s) => DANGER_SYMPTOMS.includes(s));
  const plan = input.doctorPlanFa?.trim();
  const planSuffix = plan ? ` برنامه پزشک: ${plan}` : "";

  if (danger.length > 0) {
    return {
      level: "urgent", reason: "danger_symptoms", recheckGlucoseMinutes: null,
      messageFa: `این علامت‌ها مهم‌اند. همین حالا کتون را تست کن و منتظر نمان؛ با پزشک یا اورژانس تماس بگیر.${planSuffix}`,
    };
  }
  if (symptoms.includes("missed_insulin")) {
    return {
      level: "test_now", reason: "missed_insulin", recheckGlucoseMinutes: null,
      messageFa: `ممکن است انسولین نرسیده باشد. همین حالا کتون را تست کن و نتیجه‌اش را اینجا بزن.${planSuffix}`,
    };
  }
  if (input.sick || symptoms.length > 0) {
    return {
      level: "test_now", reason: "illness", recheckGlucoseMinutes: null,
      messageFa: `چون بیمار است، کتون را تست کن؛ حتی اگر قند بالا نیست. نتیجه‌اش را اینجا بزن.${planSuffix}`,
    };
  }

  const g = input.glucose;
  /* A recent POSITIVE ketone result never resets to calm watch: still
     high after small/moderate/large means recheck + contact per result. */
  if (g !== null && Number.isFinite(g) && g >= threshold) {
    const recentPositive = [...(input.priorReadings ?? [])]
      .filter((r) => r.atMs < input.nowMs
        && input.nowMs - r.atMs <= 4 * 3600000
        && (r.ketoneResult === "small" || r.ketoneResult === "moderate"
          || r.ketoneResult === "large"))
      .sort((a, b) => b.atMs - a.atMs)[0];
    if (recentPositive) {
      const large = recentPositive.ketoneResult === "large";
      return {
        level: large ? "urgent" : "test_now",
        reason: "ketone_positive_still_high", recheckGlucoseMinutes: null,
        messageFa: large
          ? `کتون زیاد بود و قند هنوز بالاست. منتظر نمان؛ همین حالا اورژانس یا پزشک را بگیر.${planSuffix}`
          : `کتون مثبت بود و قند هنوز بالاست. همین حالا کتون را دوباره تست کن و نتیجه را بزن؛ اگر متوسط یا زیاد شد با پزشک تماس بگیر.${planSuffix}`,
      };
    }
  }
  if (g === null || !Number.isFinite(g)) {
    return { level: "none", reason: "no_glucose", messageFa: "", recheckGlucoseMinutes: null };
  }

  const prior = [...(input.priorReadings ?? [])]
    .filter((r) => Number.isFinite(r.glucose) && r.atMs < input.nowMs)
    .sort((a, b) => b.atMs - a.atMs);
  /* Episode start: the latest prior high with no ketone result and no
     below-threshold reading after it (a below-threshold recheck that
     fell closes the episode; the next high starts a fresh one). */
  let episodeStart: KetoneReadingLite | null = null;
  for (const r of prior) {
    if (r.ketoneResult || r.glucose < threshold) break;
    episodeStart = r; // walk back to the first high of this episode
  }
  const minsSinceStart = episodeStart
    ? (input.nowMs - episodeStart.atMs) / 60000 : null;

  if (g < threshold) {
    if (episodeStart && g < episodeStart.glucose) {
      return {
        level: "closed", reason: "recheck_fell", recheckGlucoseMinutes: null,
        messageFa: "قند پایین آمده. ادامه بده و طبق برنامه چک کن؛ فعلاً تست کتون لازم نیست.",
      };
    }
    return { level: "none", reason: "below_threshold", messageFa: "", recheckGlucoseMinutes: null };
  }

  /* g >= threshold from here. */
  if (input.testOnFirstHigh) {
    return {
      level: "test_now", reason: "doctor_first_high", recheckGlucoseMinutes: null,
      messageFa: `طبق دستور پزشک، همین حالا کتون را تست کن و نتیجه‌اش را اینجا بزن.${planSuffix}`,
    };
  }
  if (episodeStart && minsSinceStart !== null) {
    const latestPriorHigh = prior.find((r) => r.glucose >= threshold);
    if (latestPriorHigh && g >= latestPriorHigh.glucose
      && minsSinceStart >= persistence) {
      return {
        level: "test_now", reason: "not_falling", recheckGlucoseMinutes: null,
        messageFa: input.correctionGiven
          ? `قند با اصلاحی پایین نیامده. همین حالا کتون را تست کن و نتیجه‌اش را اینجا بزن.${planSuffix}`
          : `قند پایین نیامده. همین حالا کتون را تست کن و نتیجه‌اش را اینجا بزن.${planSuffix}`,
      };
    }
    if (g > 300 && minsSinceStart >= 180) {
      return {
        level: "test_now", reason: "over300_3h", recheckGlucoseMinutes: null,
        messageFa: `قند هنوز بالای ${fa(300)} است. همین حالا کتون را تست کن و نتیجه‌اش را اینجا بزن.${planSuffix}`,
      };
    }
    if (minsSinceStart >= persistence) {
      return {
        level: "test_now", reason: "persistent_high", recheckGlucoseMinutes: null,
        messageFa: `قند هنوز بالاست و پایین نیامده. همین حالا کتون را تست کن و نتیجه‌اش را اینجا بزن.${planSuffix}`,
      };
    }
    /* Second high inside the persistence window, falling: keep
       watching until the window ends; no ketone alarm yet. */
    return {
      level: "watch", reason: "falling_within_window",
      recheckGlucoseMinutes: Math.max(15, Math.round(persistence - minsSinceStart)),
      messageFa: g < episodeStart.glucose
        ? "قند هنوز بالاست ولی در حال پایین‌آمدن است. آب بخورد و در ساعت یادآوری قند را دوباره بگیر؛ فعلاً هشدار کتون نیست."
        : "قند هنوز بالاست. آب بخورد و در ساعت یادآوری قند را دوباره بگیر؛ اگر آن وقت هم بالا بود، کتون تست می‌شود.",
    };
  }

  /* Single transient high, well child: calm watch, no ketone alarm. */
  return {
    level: "watch", reason: "single_high",
    recheckGlucoseMinutes: persistence,
    messageFa: input.correctionGiven
      ? `قند ${fa(g)} بالاست. اصلاحی داده شد؛ آب بخورد و ${persistence % 60 === 0 ? `${fa(persistence / 60)} ساعت` : `${fa(persistence)} دقیقه`} دیگر قند را دوباره بگیر. فعلاً هشدار کتون نیست.`
      : `قند ${fa(g)} بالاست. اصلاحی را طبق دستور پزشک بده، آب بخورد و ${persistence % 60 === 0 ? `${fa(persistence / 60)} ساعت` : `${fa(persistence)} دقیقه`} دیگر قند را دوباره بگیر. فعلاً هشدار کتون نیست.`,
  };
}

/** Age note: no separate ketone threshold at ~12.5 years. */
export function ketoneAgeNoteFa(ageYears: number | null | undefined): string | null {
  if (ageYears === null || ageYears === undefined || !Number.isFinite(ageYears)) return null;
  if (ageYears < 5) {
    return "برای زیر ۵ سال احتیاط بیشتر است؛ با علامت یا استفراغ زودتر با پزشک تماس بگیر.";
  }
  if (ageYears < 18) {
    return "برای این سن آستانه جداگانه‌ای برای کتون نیست؛ همان قاعده کودک و نوجوان اجرا می‌شود.";
  }
  return null;
}
