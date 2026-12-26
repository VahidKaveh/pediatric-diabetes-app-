import { describe, expect, test } from "bun:test";
import {
  entriesCsv, extractReadings, formatJalali, jalaliDayStartIso, jalaliOf,
  rangeStats, type ReportEntry,
} from "./report-stats";

const tehran = (day: string, time: string) =>
  new Date(`${day}T${time}:00+03:30`).toISOString();

describe("jalali dates", () => {
  test("known conversions round-trip", () => {
    expect(jalaliOf(tehran("2026-12-25", "12:00"))).toEqual({ jy: 1405, jm: 10, jd: 4 });
    expect(formatJalali(tehran("2026-12-25", "12:00"))).toBe("4 دی 1405");
    const start = jalaliDayStartIso(1405, 10, 4);
    expect(start).not.toBeNull();
    expect(jalaliOf(start!)).toEqual({ jy: 1405, jm: 10, jd: 4 });
    expect(jalaliDayStartIso(1405, 12, 30)).toBeNull(); // Esfand 30 invalid in 1405
    expect(jalaliDayStartIso(1405, 13, 1)).toBeNull();
  });
});

function sample(): ReportEntry[] {
  return [
    { id: 1, kind: "glucose", status: "done", occurredAt: tehran("2026-12-24", "07:30"),
      payload: { glucose: 140, label: "ناشتا / قبل صبحانه" } },
    { id: 2, kind: "meal", status: "injected", occurredAt: tehran("2026-12-24", "13:00"),
      payload: { meal: "lunch", glucose: 120, foodUnits: 3, actualUnits: 4, items: [{ name: "برنج", description: "۱۵ قاشق برنج" }] } },
    { id: 3, kind: "glucose", status: "done", occurredAt: tehran("2026-12-24", "15:00"),
      payload: { glucose: 165, label: "دو ساعت بعد غذا" } },
    { id: 4, kind: "glucose", status: "done", occurredAt: tehran("2026-12-24", "22:00"),
      payload: { glucose: 62, label: "قبل خواب" } },
    { id: 5, kind: "basal", status: "done", occurredAt: tehran("2026-12-24", "11:00"),
      payload: { units: 21 } },
    { id: 6, kind: "meal", status: "no_insulin", occurredAt: tehran("2026-12-25", "17:05"),
      payload: { meal: "snack", glucose: 129, foodUnits: 1.87, finalUnits: 0, items: [{ name: "شیر", description: "نصف لیوان شیر" }] } },
  ];
}

describe("range stats", () => {
  const from = new Date(tehran("2026-12-24", "00:00")).getTime();
  const to = new Date(tehran("2026-12-26", "00:00")).getTime();
  const stats = rangeStats(sample(), from, to, { hypoThreshold: 70, ketoneThreshold: 250 });

  test("real readings only, coverage explicit, no fake HbA1c", () => {
    expect(stats.readings.length).toBe(5);
    expect(stats.avg).toBe(Math.round((140 + 120 + 165 + 62 + 129) / 5));
    expect(stats.min).toBe(62);
    expect(stats.lowReadings).toBe(1);
    expect(stats.inRangePct).toBe(80);
    expect(stats.coverage.daysWithReadings).toBe(2);
    expect(stats.hba1cEstimate).toBeNull(); // too little data
    expect(stats.labelAvg["ناشتا"]?.avg).toBe(140);
    expect(stats.labelAvg["دو ساعت بعد غذا"]?.avg).toBe(165);
    expect(stats.totalCarbsG).toBe(Math.round((3 + 1.87) * 15));
    expect(stats.rapidUnits).toBe(4);
    expect(stats.basalUnits).toBe(21);
    expect(stats.snacksCount).toBe(1);
  });

  test("empty range stays empty and honest", () => {
    const empty = rangeStats([], from, to, { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(empty.avg).toBeNull();
    expect(empty.inRangePct).toBeNull();
    expect(empty.coverage.pct).toBe(0);
  });

  test("csv has jalali + gregorian + tehran time", () => {
    const csv = entriesCsv(sample());
    expect(csv).toContain("تاریخ شمسی");
    expect(csv).toContain("4 دی 1405");
    expect(csv).toContain("2026-12-25");
    expect(csv).toContain("نصف لیوان شیر");
  });
});

describe("fat/protein report section", () => {
  test("high-fat meals and late rises are separate; CSV carries fat/protein", () => {
    const entries: ReportEntry[] = [
      { id: 1, kind: "meal", status: "injected",
        occurredAt: tehran("2026-12-24", "19:00"),
        payload: {
          meal: "dinner", glucose: 130, foodUnits: 3, actualUnits: 3,
          items: [{ name: "پیتزا", description: "دو برش پیتزا" }],
          fatProtein: {
            high: true, level: "high", knownFatG: 24, knownProteinG: 22,
            unknownCount: 0, tipDoneCount: 1,
          },
        } },
      { id: 2, kind: "glucose", status: "done",
        occurredAt: tehran("2026-12-24", "22:45"),
        payload: { glucose: 242, label: "دیررس بعد غذای چرب" } },
      { id: 3, kind: "meal", status: "injected",
        occurredAt: tehran("2026-12-25", "13:00"),
        payload: {
          meal: "lunch", glucose: 120, foodUnits: 2, actualUnits: 2,
          items: [{ name: "برنج", description: "برنج" }],
          fatProtein: {
            high: false, level: "unknown", knownFatG: 2, knownProteinG: 4,
            unknownCount: 1, tipDoneCount: 0,
          },
        } },
    ];
    const stats = rangeStats(entries,
      new Date(tehran("2026-12-24", "00:00")).getTime(),
      new Date(tehran("2026-12-26", "00:00")).getTime(),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(stats.fatProtein.highMeals).toBe(1);
    expect(stats.fatProtein.unknownMeals).toBe(1);
    expect(stats.fatProtein.lateChecked).toBe(1);
    expect(stats.fatProtein.lateHigh).toBe(1);
    expect(stats.fatProtein.avgLateRise).toBe(112);
    expect(stats.fatProtein.tipDoneMeals).toBe(1);
    expect(stats.labelAvg["دیررس بعد غذای چرب"]?.avg).toBe(242);
    const csv = entriesCsv(entries);
    expect(csv).toContain("چربی گرم");
    expect(csv).toContain("انجام شد");
  });
});

describe("round-1 review regressions", () => {
  test("same-value recheck four minutes later is a real reading", () => {
    const entries: ReportEntry[] = [
      { id: 1, kind: "glucose", status: "done",
        occurredAt: tehran("2026-12-24", "22:00"),
        payload: { glucose: 62, label: "قبل خواب" } },
      { id: 2, kind: "glucose", status: "done",
        occurredAt: tehran("2026-12-24", "22:04"),
        payload: { glucose: 62, label: "تست دوباره" } },
    ];
    const stats = rangeStats(entries,
      new Date(tehran("2026-12-24", "00:00")).getTime(),
      new Date(tehran("2026-12-25", "00:00")).getTime(),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(stats.readings.length).toBe(2);
  });

  test("hypo CSV carries start glucose and the recheck sequence", () => {
    const csv = entriesCsv([{
      id: 1, kind: "hypo", status: "done",
      occurredAt: tehran("2026-12-24", "22:00"),
      payload: { finalGlucose: 95, readings: [
        { glucose: 62, at: tehran("2026-12-24", "22:00") },
        { glucose: 95, at: tehran("2026-12-24", "22:15") },
      ] },
    }]);
    expect(csv).toContain(",62,");
    expect(csv).toContain("62");
    expect(csv).toContain("95");
  });
});

describe("meal-entry glucose dedupe", () => {
  const glucose = (id: number, time: string, value: number): ReportEntry => ({
    id, kind: "glucose", status: "done",
    occurredAt: tehran("2026-12-26", time), payload: { glucose: value },
  });
  const meal = (id: number, time: string, value: number,
    mealKind = "lunch"): ReportEntry => ({
    id, kind: "meal", status: "injected",
    occurredAt: tehran("2026-12-26", time),
    payload: { meal: mealKind, glucose: value, foodUnits: 2, actualUnits: 2 },
  });

  test("2026-12-26: meal copies of 208 and 190 count once (6 tests, avg 192)", () => {
    // Real day: 8 entries but only 6 fingersticks — the lunch meal
    // repeats the 208 test and the snack entry repeats the 190 test,
    // each also saved standalone ~7 minutes apart.
    const entries: ReportEntry[] = [
      glucose(1, "03:30", 151),
      glucose(2, "10:40", 230),
      meal(3, "13:00", 208),
      glucose(4, "13:07", 208),
      meal(41, "16:00", 190, "snack"),
      glucose(6, "16:07", 190),
      glucose(7, "18:30", 212),
      glucose(8, "21:00", 160),
    ];
    const readings = extractReadings(entries);
    expect(readings.map((r) => r.value)).toEqual([151, 230, 208, 190, 212, 160]);
    // The standalone entry wins over the meal copy, either order.
    expect(readings.find((r) => r.value === 208)?.entryId).toBe(4);
    expect(readings.find((r) => r.value === 190)?.entryId).toBe(6);
    const stats = rangeStats(entries,
      new Date(tehran("2026-12-26", "00:00")).getTime(),
      new Date(tehran("2026-12-27", "00:00")).getTime(),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(stats.readings.length).toBe(6);
    expect(stats.avg).toBe(192);
    expect(stats.inRangeCount).toBe(2);
    expect(stats.inRangePct).toBe(33);
    expect(stats.below54Count).toBe(0);
    expect(stats.above250Count).toBe(0);
  });

  test("standalone first, meal copy after: still once, standalone kept", () => {
    const readings = extractReadings([glucose(1, "13:00", 208), meal(2, "13:07", 208)]);
    expect(readings.length).toBe(1);
    expect(readings[0]?.kind).toBe("glucose");
    expect(readings[0]?.entryId).toBe(1);
  });

  test("window is 20 minutes: exactly 20 merges, 21 stays two tests", () => {
    expect(extractReadings([meal(1, "13:00", 208), glucose(2, "13:20", 208)]).length).toBe(1);
    expect(extractReadings([meal(1, "13:00", 208), glucose(2, "13:21", 208)]).length).toBe(2);
  });

  test("different values within 20 minutes are two real tests", () => {
    expect(extractReadings([meal(1, "13:00", 208), glucose(2, "13:07", 195)]).length).toBe(2);
  });

  test("two meal entries carrying the same test count once", () => {
    expect(extractReadings([meal(1, "13:00", 190), meal(2, "13:07", 190, "snack")]).length).toBe(1);
  });

  test("two standalone rechecks with the same value both stay", () => {
    expect(extractReadings([glucose(1, "13:00", 208), glucose(2, "13:07", 208)]).length).toBe(2);
  });

  test("hypo rechecks stay; a meal copy of a hypo value merges into it", () => {
    const hypo: ReportEntry = {
      id: 9, kind: "hypo", status: "done",
      occurredAt: tehran("2026-12-26", "22:00"),
      payload: { readings: [
        { glucose: 62, at: tehran("2026-12-26", "22:00") },
        { glucose: 62, at: tehran("2026-12-26", "22:15") },
      ] },
    };
    expect(extractReadings([hypo]).length).toBe(2);
    // Standalone recheck beside a hypo reading is not merged either.
    expect(extractReadings([hypo, glucose(10, "22:07", 62)]).length).toBe(3);
    // But a meal entry repeating the hypo test is the same fingerstick.
    const merged = extractReadings([meal(11, "21:55", 62, "snack"), hypo]);
    expect(merged.length).toBe(2);
    expect(merged.every((r) => r.kind === "hypo")).toBe(true);
  });

  test("flagged context-only meal glucose is still not a reading", () => {
    const snack: ReportEntry = {
      id: 1, kind: "meal", status: "no_insulin",
      occurredAt: tehran("2026-12-26", "16:00"),
      payload: { meal: "snack", glucose: 190, glucoseContextOnly: true, foodUnits: 1 },
    };
    expect(extractReadings([snack]).length).toBe(0);
  });
});

describe("1.8.17 reports audit regressions", () => {
  const day = (d: string) => new Date(tehran(d, "00:00")).getTime();
  const g = (id: number, d: string, time: string, value: number,
    payload: Record<string, unknown> = {}): ReportEntry => ({
    id, kind: "glucose", status: "done",
    occurredAt: tehran(d, time), payload: { glucose: value, ...payload },
  });

  test("R1/R11: five bands, percents sum to 100, boundaries exact", () => {
    const entries = [53, 54, 69, 70, 180, 181, 250, 251]
      .map((v, i) => g(i + 1, "2026-12-26", `${String(6 + i).padStart(2, "0")}:00`, v));
    const s = rangeStats(entries, day("2026-12-26"), day("2026-12-27"),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(s.bands.map((b) => b.count)).toEqual([1, 2, 2, 2, 1]);
    expect(s.bands.reduce((a, b) => a + (b.pct ?? 0), 0)).toBe(100);
    expect((s.belowPct ?? 0) + (s.inRangePct ?? 0) + (s.abovePct ?? 0)).toBe(100);
    expect(s.ketoneHighs).toBe(2); // >=250 includes exactly 250
    expect(s.above250Count).toBe(1);
  });

  test("R3: hypo recheck after midnight counts in its own day", () => {
    const hypo: ReportEntry = {
      id: 1, kind: "hypo", status: "done",
      occurredAt: tehran("2026-12-26", "23:50"),
      payload: { readings: [
        { glucose: 62, at: tehran("2026-12-26", "23:50") },
        { glucose: 95, at: tehran("2026-12-27", "00:10") },
      ] },
    };
    const d1 = rangeStats([hypo], day("2026-12-26"), day("2026-12-27"),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    const d2 = rangeStats([hypo], day("2026-12-27"), day("2026-12-28"),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(d1.readings.map((r) => r.value)).toEqual([62]);
    expect(d1.hypoEvents).toBe(1);
    expect(d1.coverage.pct).toBe(100);
    expect(d2.readings.map((r) => r.value)).toEqual([95]);
    expect(d2.hypoEvents).toBe(0);
  });

  test("R5: pending/not-injected excluded, unknown carbs flagged, CSV marks", () => {
    const entries: ReportEntry[] = [
      { id: 1, kind: "meal", status: "pending", occurredAt: tehran("2026-12-26", "13:00"),
        payload: { meal: "lunch", glucose: 200, foodUnits: 4, finalUnits: 5 } },
      { id: 2, kind: "meal", status: "not_injected", occurredAt: tehran("2026-12-26", "19:00"),
        payload: { meal: "dinner", glucose: 210, foodUnits: 3, finalUnits: 3 } },
      { id: 3, kind: "meal", status: "injected", occurredAt: tehran("2026-12-26", "08:00"),
        payload: { meal: "breakfast", glucose: 150, foodUnits: 2, actualUnits: 2, hasUnknownCarbs: true } },
    ];
    const s = rangeStats(entries, day("2026-12-26"), day("2026-12-27"),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(s.totalCarbsG).toBe(30);
    expect(s.mealsCount).toBe(1);
    expect(s.pendingMeals).toBe(1);
    expect(s.notInjectedMeals).toBe(1);
    expect(s.unknownCarbsMeals).toBe(1);
    const csv = entriesCsv(entries);
    expect(csv).toContain("تأییدنشده (pending)");
    expect(csv).toContain("کربوهیدرات نامعلوم");
    expect(csv).toContain("انسولین پیشنهادشده");
  });

  test("R6: context-only with measured-at counts once at that time", () => {
    const snack: ReportEntry = {
      id: 1, kind: "meal", status: "no_insulin",
      occurredAt: tehran("2026-12-26", "16:45"),
      payload: {
        meal: "snack", glucose: 190, glucoseContextOnly: true,
        glucoseAgeMinutes: 45, glucoseMeasuredAt: tehran("2026-12-26", "16:00"),
        foodUnits: 0,
      },
    };
    const readings = extractReadings([snack]);
    expect(readings.length).toBe(1);
    expect(readings[0]?.atMs).toBe(new Date(tehran("2026-12-26", "16:00")).getTime());
    const csv = entriesCsv([snack]);
    expect(csv).toContain("context-only");
  });

  test("R7: unlabeled/other row, night label, snack separate, label inherited", () => {
    const entries: ReportEntry[] = [
      g(1, "2026-12-26", "03:30", 140),
      g(2, "2026-12-26", "03:35", 150, { label: "چک شب" }),
      { id: 3, kind: "meal", status: "injected", occurredAt: tehran("2026-12-26", "13:00"),
        payload: { meal: "lunch", glucose: 208, foodUnits: 2, actualUnits: 2 } },
      g(4, "2026-12-26", "13:07", 208),
      { id: 5, kind: "meal", status: "no_insulin", occurredAt: tehran("2026-12-26", "16:00"),
        payload: { meal: "snack", glucose: 160, foodUnits: 0 } },
    ];
    const s = rangeStats(entries, day("2026-12-26"), day("2026-12-27"),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    const total = Object.values(s.labelAvg).reduce((a, v) => a + v.count, 0);
    expect(total).toBe(s.readings.length);
    expect(s.labelAvg["۳ بامداد"]?.count).toBe(1);
    expect(s.labelAvg["قبل غذا"]?.count).toBe(1); // inherited from meal copy
    expect(s.labelAvg["قبل میان‌وعده"]?.count).toBe(1);
    expect(s.labelAvg["سایر / بدون برچسب"]?.count).toBe(1);
  });

  test("R8: dedupe chain cannot creep; duplicate id and implausible dropped", () => {
    const meal = (id: number, time: string): ReportEntry => ({
      id, kind: "meal", status: "injected", occurredAt: tehran("2026-12-26", time),
      payload: { meal: "lunch", glucose: 208, foodUnits: 2, actualUnits: 2 },
    });
    const chain = extractReadings([meal(1, "13:00"), g(2, "2026-12-26", "13:20", 208), meal(3, "13:40")]);
    expect(chain.length).toBe(2);
    expect(extractReadings([g(1, "2026-12-26", "10:00", 150), g(1, "2026-12-26", "10:00", 150)]).length).toBe(1);
    expect(extractReadings([g(1, "2026-12-26", "10:00", 0), g(2, "2026-12-26", "11:00", 9999)]).length).toBe(0);
    const unverified = g(1, "2026-12-26", "10:00", 150, { unverifiedImport: true });
    expect(extractReadings([unverified]).length).toBe(0);
  });

  test("R1: ketone results and sick days in stats + CSV", () => {
    const entries = [
      g(1, "2026-12-26", "10:00", 300, { ketoneResult: "moderate", sickDay: true, symptoms: ["fever"] }),
      g(2, "2026-12-26", "12:00", 280, { ketoneResult: "small", sickDay: true }),
    ];
    const s = rangeStats(entries, day("2026-12-26"), day("2026-12-27"),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(s.ketoneResults.map((k) => k.result)).toEqual(["moderate", "small"]);
    expect(s.sickDays).toBe(1);
    expect(entriesCsv(entries)).toContain("متوسط (++)");
  });

  test("R12/R17: median, empty days listed, fat rise denominator", () => {
    const entries: ReportEntry[] = [
      { id: 1, kind: "meal", status: "injected", occurredAt: tehran("2026-12-24", "19:00"),
        payload: { meal: "dinner", foodUnits: 3, actualUnits: 3,
          fatProtein: { high: true, level: "high", knownFatG: 24, knownProteinG: 22, unknownCount: 0, tipDoneCount: 0 } } },
      { id: 2, kind: "meal", status: "injected", occurredAt: tehran("2026-12-24", "19:30"),
        payload: { meal: "dinner", glucose: 130, foodUnits: 3, actualUnits: 3,
          fatProtein: { high: true, level: "high", knownFatG: 24, knownProteinG: 22, unknownCount: 0, tipDoneCount: 0 } } },
      g(3, "2026-12-24", "22:45", 242, { label: "دیررس بعد غذای چرب" }),
    ];
    const s = rangeStats(entries, day("2026-12-24"), day("2026-12-27"),
      { hypoThreshold: 70, ketoneThreshold: 250 });
    expect(s.daily.length).toBe(3);
    expect(s.daily[1]?.count).toBe(0);
    expect(s.median).toBe(186);
    expect(s.fatProtein.avgLateRise).toBe(112);
  });
});
