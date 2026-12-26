import { describe, expect, test } from "bun:test";
import { calculateDose, type DoseSettings } from "./dose-engine";
import { computeLearning, snackBiasUnits, type LearningEntry } from "./learning";
import { DEFAULT_SNACK_RULE } from "./snack-rule";

/* Tehran = UTC+03:30. Neutral example episode (not family data):
   lunch 6 u, glucose 132 about two hours later, ~28 g snack with no
   separate insulin, then 228 before dinner. The fixed model trusted
   the lunch dose too much. Example coefficient 1.0 throughout. */
const tehran = (day: string, time: string) =>
  new Date(`${day}T${time}:00+03:30`).toISOString();

const settings: DoseSettings = {
  coefficients: { breakfast: 1, lunch: 1, dinner: 1, snack: 1 },
  correctionCoefficient: null, threshold: 150, correctionDivisor: 100,
  roundingStep: 1, exactThresholdBehavior: "down",
  exactThresholdDoctorConfirmed: false, hypoThreshold: 70,
  ketoneThreshold: 250, ketoneDoctorConfirmed: false,
  askContactName: "", duplicateHours: 3, bedtimeTime: "22:00",
  snackRule: { ...DEFAULT_SNACK_RULE, doctorConfirmed: true },
};
const learningOpts = {
  settings: { enabled: true, resetAt: null },
  insulinDurationHours: 4, correctionDivisor: 100,
  coefficients: settings.coefficients, hypoThreshold: 70,
};

function todayEntries(): LearningEntry[] {
  return [
    {
      id: 1, kind: "meal", status: "injected",
      occurredAt: tehran("2026-12-25", "15:05"),
      payload: {
        meal: "lunch", glucose: 120, foodUnits: 5, coefficient: 1,
        raw: 5, finalUnits: 6, actualUnits: 6, correction: 0,
        items: [{ name: "برنج" }],
      },
    },
    {
      id: 2, kind: "meal", status: "no_insulin",
      occurredAt: tehran("2026-12-25", "17:05"),
      payload: {
        meal: "snack", glucose: 132, foodUnits: 1.87, coefficient: 1,
        raw: 1.87, finalUnits: 0, actualUnits: null, correction: 0,
        items: [
          { name: "شیر کم‌چرب" }, { name: "بیسکویت کرم‌دار" },
          { name: "بادام‌زمینی" },
        ],
      },
    },
    {
      id: 3, kind: "meal", status: "injected",
      occurredAt: tehran("2026-12-25", "19:40"),
      payload: {
        meal: "dinner", glucose: 228, foodUnits: 2.25, coefficient: 1,
        raw: 3.03, finalUnits: 4, actualUnits: 4, correction: 0.78,
        items: [{ name: "نان جو" }],
      },
    },
  ];
}

describe("personal learning", () => {
  test("example episode teaches: similar snack suggests ~1 unit, not applied silently", () => {
    const learned = computeLearning(todayEntries(), {
      ...learningOpts, beforeIso: tehran("2026-12-26", "17:05"),
      currentFoodUnits: 1.87,
    });
    const snack = learned.episodes.find((e) => e.meal === "snack");
    expect(snack?.certain).toBe(true);
    expect(snack?.endGlucose).toBe(228);
    expect(snack?.outcome).toBe("high");
    // Spec cap: one episode moves trust at most 0.04 (no parameter jump);
    // the episodic anti-zero memory carries the repeat decision.
    expect(learned.iobTrust).toBeCloseTo(0.96, 2);
    expect(learned.iobTrust).toBeGreaterThanOrEqual(0.65);
    expect(learned.similarHigh?.startGlucose).toBe(132);
    expect(learned.similarHigh?.endGlucose).toBe(228);

    const learning = {
      iobTrust: learned.iobTrust,
      biasUnits: snackBiasUnits(learned, 100, 1),
      similarHigh: learned.similarHigh,
    };
    // Default: suggestion only — the dose itself does not change.
    const dose = calculateDose(132, 1.87, "snack", settings, {
      entryIso: tehran("2026-12-26", "17:05"),
      lastRapid: { units: 6, atIso: tehran("2026-12-26", "15:05") },
      learning,
    });
    expect(dose.outcome).toBe("no_separate");
    expect(dose.suggestedUnits).toBe(0);
    expect(dose.learningSuggestion?.units).toBe(1);
    expect(dose.learningSuggestion?.reasonFa).toContain("132");
    expect(dose.learningSuggestion?.reasonFa).toContain("228");
    // Manager-enabled applying (after doctor confirmation): 1 unit.
    const applied = calculateDose(132, 1.87, "snack", settings, {
      entryIso: tehran("2026-12-26", "17:05"),
      lastRapid: { units: 6, atIso: tehran("2026-12-26", "15:05") },
      learning: { ...learning, applyToDose: true, doctorConfirmed: true },
    });
    expect(applied.outcome).toBe("normal");
    expect(applied.suggestedUnits).toBe(1);
  });

  test("without learning the fixed model still says no separate insulin", () => {
    const dose = calculateDose(132, 1.87, "snack", settings, {
      entryIso: tehran("2026-12-26", "17:05"),
      lastRapid: { units: 6, atIso: tehran("2026-12-26", "15:05") },
    });
    expect(dose.outcome).toBe("no_separate");
  });

  test("incomplete episode is uncertain and teaches nothing", () => {
    const entries = todayEntries().slice(0, 2); // no follow-up reading
    const learned = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-26", "17:05"),
      currentFoodUnits: 1.87,
    });
    const snack = learned.episodes.find((e) => e.meal === "snack");
    expect(snack?.certain).toBe(false);
    expect(snack?.uncertainReasonFa).toContain("اندازه‌گیری بعدی");
    expect(learned.iobTrust).toBe(1);
    expect(learned.similarHigh).toBeNull();
  });

  test("other food in between marks the episode uncertain", () => {
    const entries = todayEntries();
    entries.splice(2, 0, {
      id: 9, kind: "meal", status: "no_insulin",
      occurredAt: tehran("2026-12-25", "18:30"),
      payload: {
        meal: "snack", foodUnits: 1, coefficient: 1,
        raw: 1, finalUnits: 0, items: [{ name: "کیک" }],
      },
    });
    const learned = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-26", "17:05"),
    });
    const snack = learned.episodes.find((e) => e.mealEntryId === 2);
    expect(snack?.certain).toBe(false);
    expect(learned.iobTrust).toBe(1);
  });

  test("illness episode does not move trust; reset and disable work", () => {
    const entries = todayEntries();
    (entries[1]!.payload as Record<string, unknown>).snackContext = { illness: true };
    const ill = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-26", "17:05"),
    });
    expect(ill.iobTrust).toBe(1);

    const reset = computeLearning(todayEntries(), {
      ...learningOpts,
      settings: { enabled: true, resetAt: tehran("2026-12-25", "23:00") },
      beforeIso: tehran("2026-12-26", "17:05"),
    });
    expect(reset.episodes.length).toBe(0);
    expect(reset.iobTrust).toBe(1);

    const off = computeLearning(todayEntries(), {
      ...learningOpts,
      settings: { enabled: false, resetAt: null },
      beforeIso: tehran("2026-12-26", "17:05"),
    });
    expect(off.iobTrust).toBe(1);
    expect(off.episodes.length).toBeGreaterThan(0); // history still visible
  });

  test("multi-day simulation: trust floors, recovers gradually, bias caps", () => {
    const entries: LearningEntry[] = [];
    let id = 1;
    // Five high snack days in a row, then five calm days.
    for (let d = 0; d < 10; d += 1) {
      const day = `2026-12-${String(10 + d).padStart(2, "0")}`;
      const high = d < 5;
      entries.push({
        id: id++, kind: "meal", status: "injected",
        occurredAt: tehran(day, "15:00"),
        payload: {
          meal: "lunch", glucose: 120, foodUnits: 3, coefficient: 1,
          raw: 3, finalUnits: 6, actualUnits: 6, correction: 0, items: [],
        },
      });
      entries.push({
        id: id++, kind: "meal", status: "no_insulin",
        occurredAt: tehran(day, "17:00"),
        payload: {
          meal: "snack", glucose: 132, foodUnits: 1.87, coefficient: 1,
          raw: 1.87, finalUnits: 0, correction: 0, items: [],
        },
      });
      entries.push({
        id: id++, kind: "glucose", status: "done",
        occurredAt: tehran(day, "19:30"),
        payload: { glucose: high ? 235 : 140, label: "قبل شام" },
      });
    }
    const learned = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-21", "17:00"),
      currentFoodUnits: 1.87,
    });
    expect(learned.certainSnackEpisodes).toBe(10);
    expect(learned.iobTrust).toBeGreaterThanOrEqual(0.65);
    expect(learned.iobTrust).toBeLessThan(0.85); // recovered some, not all
    expect(Math.abs(learned.mealBias.snack)).toBeLessThanOrEqual(60);
    expect(learned.confidence).not.toBe("low");
  });

  test("doctor-setting suggestions need repeated evidence", () => {
    const learned = computeLearning(todayEntries(), {
      ...learningOpts, beforeIso: tehran("2026-12-26", "17:05"),
    });
    // One dinner episode must not produce a coefficient suggestion.
    expect(learned.suggestions.map((x) => x.id)).not.toContain("coef-up-dinner");
  });
});

describe("pen step rounding", () => {
  test("0.5 and 0.1 pen steps round by glucose direction, never off-step", () => {
    for (const step of [1, 0.5, 0.1]) {
      const s = { ...settings, roundingStep: step };
      const low = calculateDose(132, 2.25, "dinner", s, {
        entryIso: tehran("2026-12-26", "19:40"), lastRapid: null,
      });
      const high = calculateDose(228, 2.25, "dinner", s, {
        entryIso: tehran("2026-12-26", "19:40"), lastRapid: null,
      });
      for (const d of [low, high]) {
        const units = d.suggestedUnits;
        expect(Math.abs(units / step - Math.round(units / step))).toBeLessThan(1e-6);
      }
      // raw dinner dose 2.25: down at 132, up (with correction) at 228
      expect(low.suggestedUnits).toBeLessThanOrEqual(2.7);
      expect(high.suggestedUnits).toBeGreaterThan(2.7);
    }
  });
});

describe("late fat/protein learning", () => {
  const fpMeal = (
    id: number, day: string, tipDone: boolean, lateGlucose: number,
  ): LearningEntry[] => [
    {
      id, kind: "meal", status: "injected",
      occurredAt: tehran(day, "19:00"),
      payload: {
        meal: "dinner", glucose: 130, foodUnits: 3, coefficient: 1,
        raw: 3, finalUnits: 3, actualUnits: 3, correction: 0,
        items: [{ name: "پیتزا" }],
        snackContext: { highFatProtein: true },
        fatProtein: {
          high: true, level: "high", knownFatG: 24, knownProteinG: 22,
          unknownCount: 0, tipDoneCount: tipDone ? 1 : 0, tipCount: 1,
          lateCheckMinutes: 210,
        },
        prediction: { predictedEndGlucose: 135, predictedLateGlucose: 165 },
      },
    },
    {
      id: id + 100, kind: "glucose", status: "done",
      occurredAt: tehran(day, "21:00"),
      payload: { glucose: 150, label: "دو ساعت بعد غذا" },
    },
    {
      id: id + 200, kind: "glucose", status: "done",
      occurredAt: tehran(day, "22:45"),
      payload: { glucose: lateGlucose, label: "دیررس بعد غذای چرب" },
    },
  ];

  test("3-5h rise teaches the late bias, not the main coefficient or dose", () => {
    const entries = [
      ...fpMeal(1, "2026-12-20", false, 245),
      ...fpMeal(2, "2026-12-21", false, 238),
      ...fpMeal(3, "2026-12-22", true, 175),
      ...fpMeal(4, "2026-12-23", true, 168),
    ];
    const learned = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-25", "12:00"),
    });
    expect(learned.lateEpisodes).toBe(4);
    expect(learned.lateHighCount).toBe(2);
    expect(learned.lateFatProteinBias).toBeGreaterThan(0);
    // Tip outcomes recorded separately: with tip, late rise was smaller.
    expect(learned.tipStats.withTip.episodes).toBe(2);
    expect(learned.tipStats.withoutTip.episodes).toBe(2);
    expect(learned.tipStats.withTip.avgLateRise!)
      .toBeLessThan(learned.tipStats.withoutTip.avgLateRise!);
    expect(learned.suggestions.some(
      (x) => x.id === "fat-protein-late-rise")).toBe(true);
    // The ordinary formula dose is unchanged by late learning.
    const dose = calculateDose(130, 3, "dinner", settings, {
      entryIso: tehran("2026-12-25", "19:00"),
      fatProteinHigh: true, highFatProtein: true, lastRapid: null,
    });
    expect(dose.normalFinalUnits).toBe(3);
    expect(dose.fatProteinExtraUnits).toBe(0);
  });

  test("uncertain late episode (other food between) teaches nothing", () => {
    const entries = [
      ...fpMeal(1, "2026-12-20", false, 260),
      {
        id: 50, kind: "meal", status: "no_insulin",
        occurredAt: tehran("2026-12-20", "21:30"),
        payload: {
          meal: "snack", glucose: 170, foodUnits: 1, coefficient: 1,
          raw: 1, finalUnits: 0, correction: 0, items: [{ name: "کیک" }],
        },
      } as LearningEntry,
    ];
    const learned = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-25", "12:00"),
    });
    expect(learned.lateEpisodes).toBe(0);
    expect(learned.lateFatProteinBias).toBe(0);
  });

  test("morning rise 151->230 repeated suggests basal discussion, dataState honest", () => {
    const entries: LearningEntry[] = [];
    const nights: [string, number, string, number][] = [
      ["2026-12-21", 151, "2026-12-21", 230],
      ["2026-12-22", 160, "2026-12-22", 225],
      ["2026-12-23", 170, "2026-12-23", 185],
    ];
    nights.forEach(([d1, g1, d2, g2], i) => {
      entries.push({ id: 100 + i * 2, kind: "glucose", status: "done",
        occurredAt: tehran(d1, "03:00"),
        payload: { glucose: g1, label: "۳ بامداد" } });
      entries.push({ id: 101 + i * 2, kind: "glucose", status: "done",
        occurredAt: tehran(d2, "10:40"),
        payload: { glucose: g2, label: "ناشتا / قبل صبحانه" } });
    });
    const learned = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-24", "12:00"),
    });
    expect(learned.morningRise.pairs).toBe(3);
    expect(learned.morningRise.rises).toBe(2);
    expect(learned.suggestions.some((x) => x.id === "morning-rise")).toBe(true);
    expect(learned.dataState).toBe("insufficient");
  });

  test("hypo pattern and basal timing spread suggest, never auto-change", () => {
    const entries: LearningEntry[] = [
      { id: 200, kind: "hypo", status: "done",
        occurredAt: tehran("2026-12-20", "16:00"),
        payload: { readings: [{ glucose: 62, at: tehran("2026-12-20", "16:00") }] } },
      { id: 201, kind: "glucose", status: "done",
        occurredAt: tehran("2026-12-22", "03:00"),
        payload: { glucose: 65, label: "۳ بامداد" } },
    ];
    ["2026-12-20|11:00", "2026-12-21|11:05", "2026-12-22|14:30",
     "2026-12-23|11:00"].forEach((x, i) => {
      const [d = "", t = ""] = x.split("|");
      entries.push({ id: 210 + i, kind: "basal", status: "done",
        occurredAt: tehran(d, t), payload: { units: 21 } });
    });
    const learned = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-24", "12:00"),
    });
    expect(learned.hypoCount14d).toBeGreaterThanOrEqual(2);
    expect(learned.suggestions.some((x) => x.id === "hypo-pattern")).toBe(true);
    expect(learned.basalTiming.spreadMinutes).toBe(205);
    expect(learned.suggestions.some(
      (x) => x.id === "basal-timing-spread")).toBe(true);
  });

  test("coefficient suggestion needs proportion, not just 3 highs in many meals", () => {
    const entries: LearningEntry[] = [];
    for (let i = 0; i < 10; i++) {
      const day = `2026-12-${String(10 + i).padStart(2, "0")}`;
      entries.push({ id: 300 + i * 2, kind: "meal", status: "injected",
        occurredAt: tehran(day, "13:00"),
        payload: { meal: "lunch", glucose: 130, foodUnits: 3,
          coefficient: 1, raw: 3, finalUnits: 3, actualUnits: 3,
          correction: 0, items: [{ name: "برنج" }] } });
      entries.push({ id: 301 + i * 2, kind: "glucose", status: "done",
        occurredAt: tehran(day, "15:00"),
        payload: { glucose: i < 3 ? 240 : 140, label: "دو ساعت بعد" } });
    }
    const learned = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-21", "12:00"),
    });
    expect(learned.suggestions.some((x) => x.id === "coef-up-lunch")).toBe(false);
    expect(learned.dataState).toBe("enough");
  });

  test("reused glucose on zero-unit snack is not a new reading", () => {
    const entries: LearningEntry[] = [{
      id: 400, kind: "meal", status: "no_insulin",
      occurredAt: tehran("2026-12-26", "15:40"),
      payload: { meal: "snack", glucose: 190, glucoseAgeMinutes: 45,
        glucoseMeasuredAt: tehran("2026-12-26", "14:55"),
        label: "ناشتا / قبل صبحانه", foodUnits: 0, coefficient: 1,
        raw: 0, finalUnits: 0, correction: 0,
        items: [{ name: "مرغ گریل" }, { name: "سالاد" }] },
    }];
    const learned = computeLearning(entries, {
      ...learningOpts, beforeIso: tehran("2026-12-26", "18:00"),
    });
    expect(learned.fasting.count).toBe(0);
  });
});

describe("synthetic weeks: observation -> confidence -> suggestion -> withdrawal", () => {
  let seq = 1000;
  const lunchDay = (day: string, end: number, food = "برنج"): LearningEntry[] => [
    { id: seq++, kind: "meal", status: "injected",
      occurredAt: tehran(day, "13:00"),
      payload: { meal: "lunch", glucose: 130, foodUnits: 3, coefficient: 1,
        raw: 3, finalUnits: 3, actualUnits: 3, correction: 0,
        items: [{ name: food }] } },
    { id: seq++, kind: "glucose", status: "done",
      occurredAt: tehran(day, "15:00"),
      payload: { glucose: end, label: "دو ساعت بعد" } },
  ];
  const snackDay = (day: string, end: number): LearningEntry[] => [
    { id: seq++, kind: "meal", status: "injected",
      occurredAt: tehran(day, "15:00"),
      payload: { meal: "lunch", glucose: 120, foodUnits: 3, coefficient: 1,
        raw: 3, finalUnits: 6, actualUnits: 6, correction: 0, items: [] } },
    { id: seq++, kind: "meal", status: "no_insulin",
      occurredAt: tehran(day, "17:00"),
      payload: { meal: "snack", glucose: 129, foodUnits: 1.87, coefficient: 1,
        raw: 1.87, finalUnits: 0, correction: 0,
        items: [{ name: "شیر" }, { name: "بیسکویت" }] } },
    { id: seq++, kind: "glucose", status: "done",
      occurredAt: tehran(day, "19:30"),
      payload: { glucose: end, label: "قبل شام" } },
  ];
  const ids = (x: ReturnType<typeof computeLearning>) =>
    x.suggestions.map((s) => s.id);

  test("week 1, little data: no firm suggestion, honest dataState", () => {
    const lunch = computeLearning(
      [...lunchDay("2026-12-10", 240), ...lunchDay("2026-12-11", 238)],
      { ...learningOpts, beforeIso: tehran("2026-12-12", "12:00") });
    expect(lunch.dataState).toBe("insufficient");
    expect(lunch.confidence).toBe("low");
    expect(ids(lunch)).not.toContain("coef-up-lunch");

    // One 129 -> 231 snack: episodic safety memory only, no written
    // pattern suggestion yet (that would be nagging on n=1).
    const snack = computeLearning(snackDay("2026-12-10", 231),
      { ...learningOpts, beforeIso: tehran("2026-12-11", "17:00"),
        currentFoodUnits: 1.87 });
    expect(snack.similarHigh?.endGlucose).toBe(231);
    expect(ids(snack)).not.toContain("snack-pattern-high");

    // One 151 -> 230 morning: observed, not suggested.
    const morning = computeLearning([
      { id: seq++, kind: "glucose", status: "done",
        occurredAt: tehran("2026-12-10", "03:00"),
        payload: { glucose: 151, label: "۳ بامداد" } },
      { id: seq++, kind: "glucose", status: "done",
        occurredAt: tehran("2026-12-10", "10:40"),
        payload: { glucose: 230, label: "ناشتا / قبل صبحانه" } },
    ], { ...learningOpts, beforeIso: tehran("2026-12-11", "12:00") });
    expect(morning.morningRise.pairs).toBe(1);
    expect(ids(morning)).not.toContain("morning-rise");
  });

  test("repeated pattern over weeks: suggestion with confidence + counts", () => {
    const entries: LearningEntry[] = [];
    for (let d = 10; d <= 15; d += 1) {
      entries.push(...lunchDay(`2026-12-${d}`, 242));
    }
    const learned = computeLearning(entries,
      { ...learningOpts, beforeIso: tehran("2026-12-16", "12:00") });
    const s = learned.suggestions.find((x) => x.id === "coef-up-lunch");
    expect(s).toBeDefined();
    expect(s?.confidence).toBe("high");
    expect(s?.sampleCount).toBe(6);
    expect(s?.patternCount).toBe(6);
    expect(s?.evidenceFa).toContain("۶");
    expect(s?.textFa).toContain("دکتر");

    const snacks = computeLearning(
      [...snackDay("2026-12-10", 231), ...snackDay("2026-12-11", 235),
       ...snackDay("2026-12-12", 228)],
      { ...learningOpts, beforeIso: tehran("2026-12-13", "17:00") });
    const ss = snacks.suggestions.find((x) => x.id === "snack-pattern-high");
    expect(ss?.confidence).toBe("medium");
    expect(ss?.sampleCount).toBe(3);
    expect(ss?.patternCount).toBe(3);
  });

  test("pattern resolves: suggestions withdrawn, similar-snack memory decays", () => {
    const entries: LearningEntry[] = [];
    for (let d = 10; d <= 13; d += 1) entries.push(...lunchDay(`2026-12-${d}`, 242));
    for (let d = 14; d <= 16; d += 1) entries.push(...lunchDay(`2026-12-${d}`, 142));
    const learned = computeLearning(entries,
      { ...learningOpts, beforeIso: tehran("2026-12-17", "12:00") });
    expect(ids(learned)).not.toContain("coef-up-lunch");

    const snacks = computeLearning(
      [...snackDay("2026-12-10", 231), ...snackDay("2026-12-11", 235),
       ...snackDay("2026-12-12", 228), ...snackDay("2026-12-13", 145),
       ...snackDay("2026-12-14", 148)],
      { ...learningOpts, beforeIso: tehran("2026-12-15", "17:00"),
        currentFoodUnits: 1.87 });
    expect(ids(snacks)).not.toContain("snack-pattern-high");
    expect(snacks.similarHigh).toBeNull();
  });

  test("morning pattern resolves: withdrawn after flat nights", () => {
    const entries: LearningEntry[] = [];
    const pairs: [string, number, number][] = [
      ["2026-12-10", 151, 230], ["2026-12-11", 155, 228],
      ["2026-12-12", 160, 225], ["2026-12-13", 150, 165],
      ["2026-12-14", 148, 162], ["2026-12-15", 152, 168],
    ];
    for (const [day, night, fasting] of pairs) {
      entries.push({ id: seq++, kind: "glucose", status: "done",
        occurredAt: tehran(day, "03:00"),
        payload: { glucose: night, label: "۳ بامداد" } });
      entries.push({ id: seq++, kind: "glucose", status: "done",
        occurredAt: tehran(day, "10:40"),
        payload: { glucose: fasting, label: "ناشتا / قبل صبحانه" } });
    }
    const learned = computeLearning(entries,
      { ...learningOpts, beforeIso: tehran("2026-12-16", "12:00") });
    expect(learned.morningRise.rises).toBe(3);
    expect(ids(learned)).not.toContain("morning-rise");
    expect(ids(learned)).not.toContain("basal-fasting-high");
  });

  test("fat/protein late rise stays out of the carb coefficient", () => {
    const fpDay = (day: string, late: number): LearningEntry[] => [
      { id: seq++, kind: "meal", status: "injected",
        occurredAt: tehran(day, "19:00"),
        payload: { meal: "dinner", glucose: 130, foodUnits: 3, coefficient: 1,
          raw: 3, finalUnits: 3, actualUnits: 3, correction: 0,
          items: [{ name: "غذای چرب نمونه" }],
          snackContext: { highFatProtein: true },
          fatProtein: { high: true, level: "high", knownFatG: 24,
            knownProteinG: 22, unknownCount: 0, tipDoneCount: 0,
            tipCount: 1, lateCheckMinutes: 210 },
          prediction: { predictedEndGlucose: 135, predictedLateGlucose: 165 } } },
      { id: seq++, kind: "glucose", status: "done",
        occurredAt: tehran(day, "21:00"),
        payload: { glucose: 150, label: "دو ساعت بعد غذا" } },
      { id: seq++, kind: "glucose", status: "done",
        occurredAt: tehran(day, "22:45"),
        payload: { glucose: late, label: "دیررس بعد غذای چرب" } },
    ];
    const learned = computeLearning(
      [...fpDay("2026-12-10", 245), ...fpDay("2026-12-11", 240),
       ...fpDay("2026-12-12", 248)],
      { ...learningOpts, beforeIso: tehran("2026-12-13", "12:00") });
    expect(learned.lateFatProteinBias).toBeGreaterThan(0);
    expect(Math.abs(learned.mealBias.dinner)).toBeLessThan(10);
    expect(learned.carbResponse.dinner).toBeGreaterThan(0.9);
    expect(learned.carbResponse.dinner).toBeLessThan(1.1);
    expect(ids(learned)).toContain("fat-protein-late-rise");

    // 2 late highs among 8 mostly-fine late checks: proportion gate.
    const mixed: LearningEntry[] = [];
    for (let d = 10; d <= 17; d += 1) {
      mixed.push(...fpDay(`2026-12-${d}`, d <= 11 ? 245 : 170));
    }
    const mixedLearned = computeLearning(mixed,
      { ...learningOpts, beforeIso: tehran("2026-12-18", "12:00") });
    expect(ids(mixedLearned)).not.toContain("fat-protein-late-rise");
  });

  test("per-food pattern needs repeats; one meal teaches no food rule", () => {
    const one = computeLearning(lunchDay("2026-12-10", 245, "غذای نمونه"),
      { ...learningOpts, beforeIso: tehran("2026-12-11", "12:00") });
    expect(one.foodPatterns.length).toBe(0);
    expect(ids(one).some((x) => x.startsWith("food-pattern"))).toBe(false);

    const entries = [
      ...lunchDay("2026-12-10", 245, "غذای نمونه"),
      ...lunchDay("2026-12-11", 140, "برنج"),
      ...lunchDay("2026-12-12", 248, "غذای نمونه"),
      ...lunchDay("2026-12-13", 142, "برنج"),
      ...lunchDay("2026-12-14", 242, "غذای نمونه"),
    ];
    const learned = computeLearning(entries,
      { ...learningOpts, beforeIso: tehran("2026-12-15", "12:00") });
    const fp = learned.foodPatterns.find((x) => x.nameFa === "غذای نمونه");
    expect(fp?.episodes).toBe(3);
    expect(fp?.highCount).toBe(3);
    expect(fp?.meanResidual).toBeGreaterThan(30);
    const s = learned.suggestions.find(
      (x) => x.id === "food-pattern-غذای نمونه");
    expect(s?.sampleCount).toBe(3);
    expect(s?.evidenceFa).toContain("۳");
  });

  test("prediction genuinely improves as consistent data accumulates", () => {
    const entries: LearningEntry[] = [];
    for (let d = 10; d <= 17; d += 1) entries.push(...lunchDay(`2026-12-${d}`, 210));
    const learned = computeLearning(entries,
      { ...learningOpts, beforeIso: tehran("2026-12-18", "12:00") });
    const residuals = learned.episodes
      .filter((ep) => ep.meal === "lunch" && ep.certain)
      .map((ep) => Math.abs(ep.residual ?? 0));
    expect(residuals.length).toBe(8);
    expect(residuals[residuals.length - 1]!)
      .toBeLessThan(residuals[0]! * 0.7);
    expect(learned.mealBias.lunch).toBeGreaterThan(10);
    expect(learned.confidence).not.toBe("low");
  });

  test("small sample is shrunk; big drop landing in range is not a low", () => {
    const one = computeLearning(lunchDay("2026-12-10", 240),
      { ...learningOpts, beforeIso: tehran("2026-12-11", "12:00") });
    // Raw EMA step would be 8 mg/dL; shrunk by n/(n+2) it stays <= 3.
    expect(one.mealBias.lunch).toBeGreaterThan(0);
    expect(one.mealBias.lunch).toBeLessThanOrEqual(3);

    const dropDay = (day: string): LearningEntry[] => [
      { id: seq++, kind: "meal", status: "injected",
        occurredAt: tehran(day, "13:00"),
        payload: { meal: "lunch", glucose: 300, foodUnits: 3, coefficient: 1,
          raw: 3, finalUnits: 3, actualUnits: 3, correction: 0, items: [] } },
      { id: seq++, kind: "glucose", status: "done",
        occurredAt: tehran(day, "15:00"),
        payload: { glucose: 240, label: "دو ساعت بعد" } },
    ];
    const drops = computeLearning(
      [...dropDay("2026-12-10"), ...dropDay("2026-12-11"),
       ...dropDay("2026-12-12")],
      { ...learningOpts, beforeIso: tehran("2026-12-13", "12:00") });
    expect(drops.episodes.every((ep) => ep.outcome !== "low")).toBe(true);
    expect(ids(drops)).not.toContain("coef-down-lunch");
  });

  test("hypo entry + its low reading count once; stale data loses confidence", () => {
    const hypo = computeLearning([
      { id: seq++, kind: "hypo", status: "done",
        occurredAt: tehran("2026-12-20", "16:00"),
        payload: { readings: [{ glucose: 62, at: tehran("2026-12-20", "16:00") }] } },
      { id: seq++, kind: "glucose", status: "done",
        occurredAt: tehran("2026-12-20", "16:05"),
        payload: { glucose: 65, label: "قبل شام" } },
    ], { ...learningOpts, beforeIso: tehran("2026-12-21", "12:00") });
    expect(hypo.hypoCount14d).toBe(1);
    expect(ids(hypo)).not.toContain("hypo-pattern");

    const entries: LearningEntry[] = [];
    for (let d = 6; d <= 9; d += 1) {
      const day = `2026-12-0${d}`;
      entries.push(...lunchDay(day, 145));
      entries.push(
        { id: seq++, kind: "meal", status: "injected",
          occurredAt: tehran(day, "19:00"),
          payload: { meal: "dinner", glucose: 130, foodUnits: 3,
            coefficient: 1, raw: 3, finalUnits: 3, actualUnits: 3,
            correction: 0, items: [] } },
        { id: seq++, kind: "glucose", status: "done",
          occurredAt: tehran(day, "21:00"),
          payload: { glucose: 145, label: "دو ساعت بعد" } });
    }
    const stale = computeLearning(entries,
      { ...learningOpts, beforeIso: tehran("2026-12-24", "12:00") });
    expect(stale.certainEpisodes).toBeGreaterThanOrEqual(8);
    expect(stale.confidence).toBe("low");
  });
});
