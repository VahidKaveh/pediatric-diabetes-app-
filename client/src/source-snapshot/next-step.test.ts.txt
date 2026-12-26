import { describe, expect, test } from "bun:test";
import { decideNextStep, type NextStepEntryLite } from "./next-step";

const at = (time: string, day = "2026-12-26") =>
  new Date(`${day}T${time}:00+03:30`);
const meal = (mealKey: string, time: string, extra: Partial<NextStepEntryLite> = {}): NextStepEntryLite => ({
  kind: "meal", status: "injected", occurredAt: at(time).toISOString(),
  meal: mealKey, foodUnits: 3, glucose: 160, ...extra,
});
const glucose = (time: string, label = "دیگر", value = 150): NextStepEntryLite => ({
  kind: "glucose", status: "done", occurredAt: at(time).toISOString(),
  label, glucose: value,
});
const basal = (time: string): NextStepEntryLite => ({
  kind: "basal", status: "done", occurredAt: at(time).toISOString(),
});
const decide = (
  now: Date, entries: NextStepEntryLite[],
  nextAlarm: { titleFa: string; at: Date } | null = null,
  extra: Record<string, unknown> = {},
) => decideNextStep({
  now, entries, basalTime: "11:00", bedtimeTime: "22:00",
  twoHourMinutes: 120, nightCheckEnabled: true,
  reminders: { basal: true, twoHour: true, bedtime: true, night: true, beforeMeal: true },
  nextAlarm, ...extra,
} as Parameters<typeof decideNextStep>[0]);

describe("next step card", () => {
  /* The screenshot defect: dinner logged 19:00 (no insulin, 0.25
     unit), home at 19:19 must show the 21:00 two-hour check as the
     next stage — never «شروع غذا و انسولین» for dinner again. */
  test("dinner logged: next stage is the 21:00 check, no dinner card", () => {
    const d = decide(at("19:19"), [
      basal("11:00"),
      meal("dinner", "19:00", { status: "no_insulin", foodUnits: 0.25 }),
    ], { titleFa: "وقت تست قند دو ساعت بعد شام است.", at: at("21:00") });
    expect(d.due).toEqual([]);
    expect(d.mealStart).toBeNull();
    expect(d.future?.titleFa).toContain("دو ساعت بعد شام");
    expect(d.future?.tomorrow).toBe(false);
  });

  test("dinner not logged in window: dinner start card", () => {
    const d = decide(at("19:05"), [basal("11:00")],
      { titleFa: "وقت تست قند قبل شام است.", at: at("19:00") });
    expect(d.mealStart).toBe("dinner");
    expect(d.future).toBeNull();
  });

  test("pre-dinner glucose only: still dinner start, not a repeat test", () => {
    const d = decide(at("19:02"), [basal("11:00"), glucose("19:00", "قبل شام", 160)]);
    expect(d.mealStart).toBe("dinner");
  });

  test("breakfast logged: next is two-hour check / basal, no breakfast card", () => {
    const d = decide(at("08:30"), [meal("breakfast", "08:00")],
      { titleFa: "وقت تست قند دو ساعت بعد صبحانه است.", at: at("10:00") });
    expect(d.mealStart).toBeNull();
    expect(d.future?.titleFa).toContain("صبحانه");
  });

  test("before breakfast window ends, not logged: breakfast card", () => {
    expect(decide(at("07:45"), []).mealStart).toBe("breakfast");
  });

  test("early morning before window: fasting alarm is next, no meal guess", () => {
    const d = decide(at("06:00"), [],
      { titleFa: "وقت تست قند ناشتاست.", at: at("07:30") });
    expect(d.mealStart).toBeNull();
    expect(d.future?.titleFa).toContain("ناشتا");
  });

  test("lunch logged: no lunch card; basal overdue still due", () => {
    const d = decide(at("13:00"), [meal("lunch", "12:40")]);
    expect(d.due).toContain("basal");
    expect(d.mealStart).toBeNull();
  });

  test("lunch not logged at 12:40 with basal done: lunch card", () => {
    const d = decide(at("12:40"), [basal("11:00")]);
    expect(d.mealStart).toBe("lunch");
  });

  test("snack logged: no snack card, next is pre-dinner stage", () => {
    const d = decide(at("17:20"), [
      basal("11:00"),
      meal("snack", "17:13", { status: "no_insulin", foodUnits: 0, glucose: null }),
    ], { titleFa: "وقت تست قند قبل شام است.", at: at("19:00") });
    expect(d.mealStart).toBeNull();
    expect(d.future?.titleFa).toContain("قبل شام");
  });

  test("snack not logged in window: snack card", () => {
    expect(decide(at("16:45"), [basal("11:00")]).mealStart).toBe("snack");
  });

  test("two-hour check due after no-insulin dinner", () => {
    const d = decide(at("21:05"), [
      basal("11:00"),
      meal("dinner", "19:00", { status: "no_insulin", foodUnits: 0.25 }),
    ], { titleFa: "قبل خواب قند را بگیر.", at: at("22:00") });
    expect(d.due).toEqual(["twoHour"]);
    expect(d.future).toBeNull();
  });

  test("two-hour reading logged: next stage moves on to bedtime", () => {
    const d = decide(at("21:10"), [
      basal("11:00"),
      meal("dinner", "19:00", { status: "no_insulin", foodUnits: 0.25 }),
      glucose("21:00", "دو ساعت بعد غذا", 170),
    ], { titleFa: "قبل خواب قند را بگیر.", at: at("22:00") });
    expect(d.due).toEqual([]);
    expect(d.mealStart).toBeNull();
    expect(d.future?.titleFa).toContain("قبل خواب");
  });

  test("basal due at 11:05 not done; done at 11:00 clears it", () => {
    expect(decide(at("11:05"), [meal("breakfast", "08:00"), glucose("10:00")]).due)
      .toContain("basal");
    const done = decide(at("11:05"),
      [meal("breakfast", "08:00"), glucose("10:00"), basal("11:00")],
      { titleFa: "وقت تست قند قبل ناهار است.", at: at("12:30") });
    expect(done.due).toEqual([]);
    expect(done.future?.titleFa).toContain("ناهار");
  });

  test("bedtime due, then done: next is night / tomorrow fasting", () => {
    const entries = [basal("11:00"), meal("dinner", "19:00"), glucose("21:00")];
    expect(decide(at("22:05"), entries).due).toEqual(["bedtime"]);
    const done = decide(at("22:20"),
      [...entries, glucose("22:10", "قبل خواب", 140)],
      { titleFa: "وقت تست قند شب است (طبق برنامه پزشک).", at: at("03:00", "2026-12-27") });
    expect(done.due).toEqual([]);
    expect(done.mealStart).toBeNull();
    expect(done.future?.tomorrow).toBe(true);
  });

  test("night check due at 03:05, done clears to fasting", () => {
    expect(decide(at("03:05", "2026-12-27"), []).due).toEqual(["night"]);
    const done = decide(at("03:20", "2026-12-27"),
      [{ ...glucose("03:10", "۳ بامداد", 150),
         occurredAt: at("03:10", "2026-12-27").toISOString() }],
      { titleFa: "وقت تست قند ناشتاست.", at: at("07:30", "2026-12-27") });
    expect(done.due).toEqual([]);
    expect(done.future?.titleFa).toContain("ناشتا");
  });

  test("pending meal counts as registered: no duplicate start card", () => {
    const d = decide(at("19:10"), [
      basal("11:00"), meal("dinner", "19:00", { status: "pending" }),
    ], { titleFa: "قبل خواب قند را بگیر.", at: at("22:00") });
    expect(d.mealStart).toBeNull();
  });

  test("yesterday dinner does not block today dinner", () => {
    const y = { ...meal("dinner", "19:00"),
      occurredAt: at("19:00", "2026-12-25").toISOString() };
    expect(decide(at("19:05"), [basal("11:00"), y]).mealStart).toBe("dinner");
  });

  test("after 23:00 no dinner guess; future stage only", () => {
    const d = decide(at("23:30"),
      [basal("11:00"), meal("dinner", "19:00"), glucose("21:00"),
       glucose("22:10", "قبل خواب", 140)],
      { titleFa: "وقت تست قند ناشتاست.", at: at("07:30", "2026-12-27") });
    expect(d.mealStart).toBeNull();
    expect(d.future?.tomorrow).toBe(true);
  });

  test("nothing due, no alarm: all done", () => {
    const d = decide(at("21:10"), [basal("11:00"), meal("dinner", "19:00"), glucose("21:00")]);
    expect(d).toEqual({ due: [], mealStart: null, future: null });
  });
});

import { smartGlucoseLabel, smartMealDefault } from "./next-step";
describe("context defaults", () => {
  test("food nav after dinner logged defaults to snack", () => {
    expect(smartMealDefault(at("19:19"), [meal("dinner", "19:00")], "dinner"))
      .toBe("snack");
    expect(smartMealDefault(at("19:05"), [], "dinner")).toBe("dinner");
  });
  test("glucose label 21:00 after 19:00 dinner is two-hour check", () => {
    expect(smartGlucoseLabel(at("21:00"), [meal("dinner", "19:00")], "قبل شام"))
      .toBe("دو ساعت بعد غذا");
    expect(smartGlucoseLabel(at("19:00"), [], "قبل شام")).toBe("قبل شام");
  });
});

describe("1.8.17 night check time", () => {
  test("01:30 plan is due at 01:35, not fixed 02-06", () => {
    const d = decide(at("01:35"), [], null, { nightCheckTime: "01:30" });
    expect(d.due).toContain("night");
  });
  test("04:30 plan is not due at 03:05, due at 04:35, done clears", () => {
    expect(decide(at("03:05"), [], null, { nightCheckTime: "04:30" }).due)
      .not.toContain("night");
    expect(decide(at("04:35"), [], null, { nightCheckTime: "04:30" }).due)
      .toContain("night");
    expect(decide(at("04:35"), [glucose("04:32", "چک شب")], null,
      { nightCheckTime: "04:30" }).due).not.toContain("night");
  });
});
