import { describe, expect, test } from "bun:test";
import { checkAlarms, DEFAULT_ALARMS, dueAlarms, upcomingDailyAlarms } from "./alarms";
import { nativeCheckAlarmIds } from "./platform";

/* Tehran = UTC+03:30. 08:00 Tehran = 04:30 UTC. */
const at = (utc: string) => new Date(`2026-12-25T${utc}:00.000Z`);
const base = {
  alarms: structuredClone(DEFAULT_ALARMS),
  basalTime: "11:00", twoHourMinutes: 120, entries: [], snoozedUntil: {},
};

describe("alarm engine", () => {
  test("fasting due at 08:00 Tehran, cleared by a glucose entry", () => {
    expect(dueAlarms({ ...base, now: at("04:30") }).map((a) => a.id)).toContain("fasting");
    const done = dueAlarms({
      ...base, now: at("04:30"),
      entries: [{ kind: "glucose", status: "done", occurredAt: at("04:15").toISOString() }],
    });
    expect(done.map((a) => a.id)).not.toContain("fasting");
  });

  test("basal due after 11:00 Tehran until recorded; snooze hides it", () => {
    const due = dueAlarms({ ...base, now: at("08:00") }); // 11:30 Tehran
    expect(due.map((a) => a.id)).toContain("basal");
    const snoozed = dueAlarms({
      ...base, now: at("08:00"),
      snoozedUntil: { basal: at("08:00").getTime() + 15 * 60000 },
    });
    expect(snoozed.map((a) => a.id)).not.toContain("basal");
    const recorded = dueAlarms({
      ...base, now: at("08:00"),
      entries: [{ kind: "basal", status: "done", occurredAt: at("07:35").toISOString() }],
    });
    expect(recorded.map((a) => a.id)).not.toContain("basal");
  });

  test("two-hour-after-meal and hypo retest", () => {
    const meal = {
      id: 7, kind: "meal", status: "injected", meal: "lunch",
      foodUnits: 3, glucose: 120, occurredAt: at("06:00").toISOString(),
    };
    expect(dueAlarms({ ...base, now: at("08:05"), entries: [meal] })
      .map((a) => a.id)).toContain("twoHour:7");
    expect(dueAlarms({
      ...base, now: at("08:05"), entries: [meal,
        { kind: "glucose", status: "done", glucose: 165, occurredAt: at("08:00").toISOString() }],
    }).map((a) => a.id)).not.toContain("twoHour:7");
    expect(dueAlarms({
      ...base, now: at("08:20"), hypoStartedAt: at("08:00").toISOString(), hypoMinutes: 15,
    }).map((a) => a.id)).toContain("hypoRetest:session");
  });

  test("snack without insulin gets its own alarm; edit moves, delete cancels, no duplicates", () => {
    const snack = {
      id: 9, kind: "meal", status: "no_insulin", meal: "snack",
      foodUnits: 1.87, glucose: 132, occurredAt: at("13:35").toISOString(), // 17:05 Tehran
    };
    const alarms = checkAlarms({ ...base, now: at("14:00"), entries: [snack, snack] });
    // Same entry twice in the list still yields one alarm per entry id
    // in the app because entries are deduped upstream; here the key is
    // stable so native scheduling replaces rather than duplicates.
    expect(new Set(alarms.map((a) => a.id)).size).toBe(1);
    expect(alarms[0]?.dueAt.toISOString()).toBe(at("15:35").toISOString());
    const edited = { ...snack, occurredAt: at("14:05").toISOString() };
    expect(checkAlarms({ ...base, now: at("14:10"), entries: [edited] })[0]
      ?.dueAt.toISOString()).toBe(at("16:05").toISOString());
    expect(checkAlarms({ ...base, now: at("14:10"), entries: [] }).length).toBe(0);
    const checked = checkAlarms({
      ...base, now: at("16:00"),
      entries: [snack, { kind: "glucose", status: "done", glucose: 228, occurredAt: at("15:40").toISOString() }],
    });
    expect(checked.length).toBe(0);
  });

  test("low glucose creates 15-minute retest; daily slots upcoming in Tehran", () => {
    const low = {
      id: 3, kind: "glucose", status: "done", glucose: 62,
      occurredAt: at("08:00").toISOString(),
    };
    const alarms = checkAlarms({
      ...base, now: at("08:05"), entries: [low], hypoMinutes: 15, hypoThreshold: 70,
    });
    expect(alarms.map((a) => a.id)).toContain("hypoRetest:3");
    expect(alarms[0]?.dueAt.toISOString()).toBe(at("08:15").toISOString());
    const daily = upcomingDailyAlarms(base.alarms, "11:00", at("04:30"));
    expect(daily.find((d) => d.id === "basal")?.at.toISOString())
      .toBe(at("07:30").toISOString()); // 11:00 Tehran
  });

  test("night alarm only when enabled, in the small hours", () => {
    // 03:30 Tehran = 00:00 UTC
    expect(dueAlarms({ ...base, now: at("00:00") }).map((a) => a.id)).not.toContain("night");
    const alarms = structuredClone(DEFAULT_ALARMS);
    alarms.night.enabled = true;
    expect(dueAlarms({ ...base, alarms, now: at("00:00") }).map((a) => a.id)).toContain("night");
  });

  test("disabled slot never fires", () => {
    const alarms = structuredClone(DEFAULT_ALARMS);
    alarms.fasting.enabled = false;
    expect(dueAlarms({ ...base, alarms, now: at("04:30") }).map((a) => a.id))
      .not.toContain("fasting");
  });
});

describe("staleness guard", () => {
  test("long silence in waking hours alarms; recent reading clears it", () => {
    const old = [{
      kind: "glucose", status: "done", glucose: 140,
      occurredAt: at("04:30").toISOString(), // 08:00 Tehran
    }];
    // Stale reason merges into the single glucose banner id.
    expect(dueAlarms({ ...base, now: at("10:00"), entries: old })
      .some((a) => a.id.includes("staleGlucose"))).toBe(true); // 13:30 Tehran
    const fresh = [{
      kind: "glucose", status: "done", glucose: 140,
      occurredAt: at("09:30").toISOString(),
    }];
    expect(dueAlarms({ ...base, now: at("10:00"), entries: fresh })
      .some((a) => a.id.includes("staleGlucose"))).toBe(false);
  });
});

describe("late fat/protein alarm", () => {
  const fp = { enabled: true, lateCheckEnabled: true, lateCheckMinutes: 210 };
  const meal = {
    id: 21, kind: "meal", status: "injected", meal: "dinner",
    foodUnits: 3, glucose: 130, occurredAt: at("15:00").toISOString(),
    fatProteinHigh: true, fatProteinLevel: "high", lateCheckMinutes: 210,
  };
  test("created once, two-hour reading does not clear, late reading does", () => {
    const alarms = checkAlarms({
      ...base, now: at("15:30"), entries: [meal, meal], fatProtein: fp,
    });
    expect(alarms.filter((a) => a.kind === "lateFatProtein").length).toBe(1);
    expect(alarms.find((a) => a.kind === "lateFatProtein")?.dueAt.toISOString())
      .toBe(at("18:30").toISOString());
    const twoHour = checkAlarms({
      ...base, now: at("17:10"), fatProtein: fp,
      entries: [meal, {
        kind: "glucose", status: "done", glucose: 170,
        occurredAt: at("17:00").toISOString(),
      }],
    });
    expect(twoHour.some((a) => a.kind === "lateFatProtein")).toBe(true);
    const late = checkAlarms({
      ...base, now: at("18:40"), fatProtein: fp,
      entries: [meal, {
        kind: "glucose", status: "done", glucose: 235,
        occurredAt: at("18:35").toISOString(),
      }],
    });
    expect(late.some((a) => a.kind === "lateFatProtein")).toBe(false);
  });
  test("edit moves, delete cancels, pending and low-fat create none", () => {
    const edited = { ...meal, occurredAt: at("16:00").toISOString() };
    expect(checkAlarms({ ...base, now: at("16:10"), entries: [edited], fatProtein: fp })
      .find((a) => a.kind === "lateFatProtein")?.dueAt.toISOString())
      .toBe(at("19:30").toISOString());
    expect(checkAlarms({ ...base, now: at("16:10"), entries: [], fatProtein: fp })
      .some((a) => a.kind === "lateFatProtein")).toBe(false);
    expect(checkAlarms({
      ...base, now: at("15:30"), fatProtein: fp,
      entries: [{ ...meal, status: "pending" }],
    }).some((a) => a.kind === "lateFatProtein")).toBe(false);
    expect(checkAlarms({
      ...base, now: at("15:30"), fatProtein: fp,
      entries: [{ ...meal, fatProteinHigh: false, fatProteinLevel: "low" }],
    }).some((a) => a.kind === "lateFatProtein")).toBe(false);
  });
});

describe("round-1 review regressions", () => {
  test("night slot never fires without the doctor night-check plan", () => {
    const alarms = structuredClone(DEFAULT_ALARMS);
    alarms.night.enabled = true;
    const due = dueAlarms({ ...base, alarms, now: at("23:30"),
      nightCheckEnabled: false });
    expect(due.map((a) => a.id)).not.toContain("night");
    const upcoming = upcomingDailyAlarms(alarms, "11:00", at("12:00"), false);
    expect(upcoming.map((a) => a.id)).not.toContain("night");
    const planned = upcomingDailyAlarms(alarms, "11:00", at("12:00"), true);
    expect(planned.map((a) => a.id)).toContain("night");
  });

  test("native check alarm ids are unique beyond twelve alarms", () => {
    const ids = Array.from({ length: 40 }, (_, i) => `twoHour:${1000 + i}`);
    const map = nativeCheckAlarmIds(ids, 4);
    const all = [...map.values()].flatMap(
      (baseId) => [0, 1, 2, 3].map((r) => baseId + r));
    expect(new Set(all).size).toBe(160);
    expect(Math.min(...all)).toBeGreaterThanOrEqual(10000);
    expect(Math.max(...all)).toBeLessThan(100000);
  });
});

describe("round-2 review regressions", () => {
  test("later snack pre-meal glucose clears lunch two-hour check (one stick, ISPAD spacing)", () => {
    const lunch = { id: 1, kind: "meal", status: "injected", meal: "lunch",
      foodUnits: 3, glucose: 120, occurredAt: at("09:30").toISOString() };
    const snack = { id: 2, kind: "meal", status: "no_insulin", meal: "snack",
      foodUnits: 1, glucose: 130, occurredAt: at("11:30").toISOString() };
    const alarms = checkAlarms({ ...base, now: at("11:35"),
      entries: [lunch, snack] });
    expect(alarms.map((a) => a.id)).not.toContain("twoHour:1");
    // But a snack glucose long before the due time does not clear it.
    const earlySnack = { ...snack, occurredAt: at("10:30").toISOString() };
    expect(checkAlarms({ ...base, now: at("11:35"),
      entries: [lunch, earlySnack] }).map((a) => a.id)).toContain("twoHour:1");
    const checked = checkAlarms({ ...base, now: at("11:35"),
      entries: [lunch, snack,
        { kind: "glucose", status: "done", glucose: 165,
          occurredAt: at("11:32").toISOString() }] });
    expect(checked.map((a) => a.id)).not.toContain("twoHour:1");
  });

  test("200 native check alarms get unique ids", () => {
    const ids = Array.from({ length: 200 }, (_, i) => `twoHour:${i}`);
    const map = nativeCheckAlarmIds(ids, 5);
    const all = [...map.values()].flatMap(
      (b) => [0, 1, 2, 3, 4].map((r) => b + r));
    expect(new Set(all).size).toBe(1000);
  });
});

import { mergeNearbyAlarms, upcomingAlarms } from "./alarms";

describe("nearby alarm merging (2026-12-26)", () => {
  test("two checks 15 min apart merge at earliest with both reasons", () => {
    const merged = mergeNearbyAlarms([
      { id: "a", titleFa: "تست دو ساعت بعد ناهار", at: at("10:00") },
      { id: "b", titleFa: "تست قبل خواب", at: at("10:15") },
      { id: "c", titleFa: "تست شب", at: at("12:00") },
    ]);
    expect(merged).toHaveLength(2);
    expect(merged[0]?.at.toISOString()).toBe(at("10:00").toISOString());
    expect(merged[0]?.titleFa).toContain("دو ساعت بعد ناهار");
    expect(merged[0]?.titleFa).toContain("قبل خواب");
    expect(merged[0]?.id).toBe("a+b");
  });

  test("hypo retest never merges or moves", () => {
    const merged = mergeNearbyAlarms([
      { id: "a", titleFa: "تست دو ساعت بعد شام", at: at("10:00") },
      { id: "h", titleFa: "تست دوباره افت", at: at("10:10"), urgent: true },
    ]);
    expect(merged).toHaveLength(2);
    expect(merged[1]?.at.toISOString()).toBe(at("10:10").toISOString());
  });

  test("no chaining: 0/20/40 minutes stays two alarms", () => {
    const merged = mergeNearbyAlarms([
      { id: "a", titleFa: "الف", at: at("10:00") },
      { id: "b", titleFa: "ب", at: at("10:20") },
      { id: "c", titleFa: "ج", at: at("10:40") },
    ]);
    expect(merged).toHaveLength(2);
  });

  test("checkAlarms merges close meal checks; edit/delete re-derive", () => {
    const lunch = { id: 1, kind: "meal", status: "injected", meal: "lunch",
      foodUnits: 3, glucose: 120, occurredAt: at("08:00").toISOString() };
    const snack = { id: 2, kind: "meal", status: "no_insulin", meal: "snack",
      foodUnits: 1, glucose: 130, occurredAt: at("08:15").toISOString() };
    const alarms = checkAlarms({ ...base, now: at("08:30"),
      entries: [lunch, snack] });
    expect(alarms).toHaveLength(1);
    expect(alarms[0]?.dueAt.toISOString()).toBe(at("10:00").toISOString());
    expect(alarms[0]?.titleFa).toContain("ناهار");
    expect(alarms[0]?.titleFa).toContain("میان‌وعده");
    // Deleting the snack leaves only the lunch check.
    expect(checkAlarms({ ...base, now: at("08:30"), entries: [lunch] }))
      .toHaveLength(1);
    expect(checkAlarms({ ...base, now: at("08:30"), entries: [] }))
      .toHaveLength(0);
  });

  test("upcoming list merges daily slot with close two-hour check", () => {
    // Dinner 16:45 UTC = 20:15 Tehran; two-hour check 22:15 Tehran,
    // bedtime slot 22:00 Tehran -> one merged alarm at 22:00.
    const dinner = { id: 5, kind: "meal", status: "injected", meal: "dinner",
      foodUnits: 3, glucose: 140, occurredAt: at("16:45").toISOString() };
    const upcoming = upcomingAlarms({ ...base, now: at("17:00"),
      entries: [dinner], nightCheckEnabled: false });
    const bedtime = upcoming.filter((a) => a.id.includes("bedtime"));
    expect(bedtime).toHaveLength(1);
    expect(bedtime[0]?.titleFa).toContain("قبل خواب");
    expect(bedtime[0]?.titleFa).toContain("دو ساعت بعد شام");
    expect(upcoming.filter((a) => a.id.includes("twoHour"))).toHaveLength(1);
  });

  test("due glucose reasons combine into one banner; basal separate", () => {
    // 11:30 Tehran: basal due + before-lunch slot (12:30) not yet;
    // use 13:00 Tehran = 09:30 UTC: beforeLunch due, basal due,
    // lunch two-hour check due (meal 07:00 UTC).
    const meal = { id: 8, kind: "meal", status: "injected", meal: "lunch",
      foodUnits: 3, glucose: 120, occurredAt: at("07:00").toISOString() };
    const due = dueAlarms({ ...base, now: at("09:30"), entries: [meal] });
    const glucoseBanners = due.filter((a) => a.action.startsWith("glucose:"));
    expect(glucoseBanners).toHaveLength(1);
    expect(glucoseBanners[0]?.titleFa).toContain("قبل ناهار");
    expect(glucoseBanners[0]?.titleFa).toContain("دو ساعت بعد ناهار");
    expect(due.map((a) => a.id)).toContain("basal");
  });
});

describe("ISPAD spacing: meal + snack sequences", () => {
  test("snack 10 min after lunch check merges, not two rings", () => {
    // Lunch 09:30 UTC, snack 09:40 UTC: two-hour checks 11:30/11:40.
    const lunch = { id: 1, kind: "meal", status: "injected", meal: "lunch",
      foodUnits: 3, glucose: 120, occurredAt: at("09:30").toISOString() };
    const snack = { id: 2, kind: "meal", status: "no_insulin", meal: "snack",
      foodUnits: 1, glucose: 130, occurredAt: at("09:40").toISOString() };
    const alarms = checkAlarms({ ...base, now: at("10:00"),
      entries: [lunch, snack] });
    expect(alarms).toHaveLength(1);
    expect(alarms[0]?.dueAt.toISOString()).toBe(at("11:30").toISOString());
  });

  test("snack 1 h after lunch keeps its own later check", () => {
    const lunch = { id: 1, kind: "meal", status: "injected", meal: "lunch",
      foodUnits: 3, glucose: 120, occurredAt: at("09:30").toISOString() };
    const snack = { id: 2, kind: "meal", status: "no_insulin", meal: "snack",
      foodUnits: 1, glucose: 130, occurredAt: at("10:30").toISOString() };
    const alarms = checkAlarms({ ...base, now: at("10:40"),
      entries: [lunch, snack] });
    expect(alarms).toHaveLength(2);
  });

  test("overdue slots hours apart do not merge into one banner", () => {
    // 19:05 Tehran: beforeSnack (16:30) and beforeDinner (19:00) due.
    const due = dueAlarms({ ...base, now: at("15:35") });
    const ids = due.map((a) => a.id);
    expect(ids).toContain("beforeSnack");
    expect(ids).toContain("beforeDinner");
  });
});

describe("1.8.17 ketone/high recheck alarms", () => {
  test("single high: glucose recheck at +2h, never a ketone alarm", () => {
    const entries = [{
      id: 1, kind: "glucose", status: "done", glucose: 377,
      occurredAt: at("04:30").toISOString(),
    }];
    const alarms = checkAlarms({ ...base, now: at("05:00"), entries });
    const high = alarms.find((a) => a.kind === "highRecheck");
    expect(high).toBeDefined();
    expect(high?.titleFa).toBe("وقت چک دوباره قند است.");
    expect(high?.dueAt.getTime()).toBe(at("06:30").getTime());
    expect(alarms.some((a) => a.kind === "ketoneRecheck")).toBe(false);
    // No recheck logged at +2h: stays due as glucose reminder only.
    const due = dueAlarms({ ...base, now: at("07:00"), entries });
    expect(due.map((a) => a.id)).toContain("highRecheck:1");
    // Recheck logged lower: alarm gone.
    const closed = checkAlarms({
      ...base, now: at("07:00"),
      entries: [...entries, {
        id: 2, kind: "glucose", status: "done", glucose: 210,
        occurredAt: at("06:35").toISOString(),
      }],
    });
    expect(closed.some((a) => a.kind === "highRecheck")).toBe(false);
  });
  test("positive ketone: recheck ~2h, 90 min while sick, cleared by result", () => {
    const entries = [{
      id: 1, kind: "glucose", status: "done", glucose: 300,
      ketoneResult: "small", occurredAt: at("04:30").toISOString(),
    }];
    const alarms = checkAlarms({ ...base, now: at("05:00"), entries });
    expect(alarms.find((a) => a.kind === "ketoneRecheck")?.dueAt.getTime())
      .toBe(at("06:30").getTime());
    const sick = checkAlarms({
      ...base, now: at("05:00"),
      entries: [{ ...entries[0]!, sickDay: true }],
    });
    expect(sick.find((a) => a.kind === "ketoneRecheck")?.dueAt.getTime())
      .toBe(at("06:00").getTime());
    const cleared = checkAlarms({
      ...base, now: at("07:00"),
      entries: [...entries, {
        id: 2, kind: "glucose", status: "done", glucose: 220,
        ketoneResult: "negative", occurredAt: at("06:35").toISOString(),
      }],
    });
    expect(cleared.some((a) => a.kind === "ketoneRecheck")).toBe(false);
  });
});
