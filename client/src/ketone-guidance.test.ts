import { describe, expect, test } from "bun:test";
import { decideKetone, ketoneAgeNoteFa } from "./ketone-guidance";

const H = 3600000;
const now = new Date("2026-12-26T12:00:00+03:30").getTime();

describe("smart ketone rule", () => {
  test("single 377, well child, correction given: calm watch, no ketone alarm", () => {
    const d = decideKetone({ glucose: 377, nowMs: now, correctionGiven: true });
    expect(d.level).toBe("watch");
    expect(d.recheckGlucoseMinutes).toBe(120);
    expect(d.messageFa).toContain("فعلاً هشدار کتون نیست");
    expect(d.messageFa).not.toContain("همین حالا کتون را تست کن");
  });
  test("single 250 without correction: watch, correction per doctor", () => {
    const d = decideKetone({ glucose: 250, nowMs: now });
    expect(d.level).toBe("watch");
    expect(d.messageFa).toContain("اصلاحی را طبق دستور پزشک بده");
  });
  test("recheck below 250 and lower closes the episode", () => {
    const d = decideKetone({
      glucose: 210, nowMs: now,
      priorReadings: [{ glucose: 377, atMs: now - 2 * H }],
    });
    expect(d.level).toBe("closed");
  });
  test("recheck still >=250 at 2h: test now (two consecutive)", () => {
    const d = decideKetone({
      glucose: 260, nowMs: now,
      priorReadings: [{ glucose: 377, atMs: now - 2 * H }],
    });
    expect(d.level).toBe("test_now");
    expect(d.reason).toBe("persistent_high");
  });
  test("not falling at recheck: test now", () => {
    const d = decideKetone({
      glucose: 390, nowMs: now,
      priorReadings: [{ glucose: 377, atMs: now - 2 * H }],
    });
    expect(d.level).toBe("test_now");
    expect(d.reason).toBe("not_falling");
  });
  test("over 300 at 3h despite correction: test now", () => {
    const d = decideKetone({
      glucose: 310, nowMs: now,
      priorReadings: [{ glucose: 377, atMs: now - 3 * H }],
    });
    expect(d.level).toBe("test_now");
  });
  test("second high inside window and falling: still watch", () => {
    const d = decideKetone({
      glucose: 300, nowMs: now,
      priorReadings: [{ glucose: 377, atMs: now - H }],
    });
    expect(d.level).toBe("watch");
    expect(d.recheckGlucoseMinutes).toBe(60);
  });
  test("illness/fever at any glucose: test now", () => {
    expect(decideKetone({ glucose: 140, nowMs: now, sick: true }).level)
      .toBe("test_now");
    expect(decideKetone({ glucose: 140, nowMs: now, symptoms: ["fever"] }).level)
      .toBe("test_now");
    expect(decideKetone({ glucose: 90, nowMs: now, symptoms: ["poor_intake"] }).level)
      .toBe("test_now");
  });
  test("danger symptoms at any glucose: urgent", () => {
    const d = decideKetone({
      glucose: 160, nowMs: now, symptoms: ["nausea_vomiting"],
    });
    expect(d.level).toBe("urgent");
  });
  test("missed insulin: test now", () => {
    expect(decideKetone({
      glucose: 300, nowMs: now, symptoms: ["missed_insulin"],
    }).level).toBe("test_now");
  });
  test("doctor overrides: first-high test + lower threshold + plan text", () => {
    const d = decideKetone({
      glucose: 210, nowMs: now, threshold: 200, testOnFirstHigh: true,
      doctorPlanFa: "برنامه مخصوص پزشک",
    });
    expect(d.level).toBe("test_now");
    expect(d.messageFa).toContain("برنامه مخصوص پزشک");
  });
  test("ketone result already logged closes prompting", () => {
    const d = decideKetone({
      glucose: 280, nowMs: now,
      priorReadings: [{ glucose: 377, atMs: now - 2 * H, ketoneResult: "negative" }],
    });
    expect(d.level).toBe("watch"); // fresh episode, not persistent
  });
  test("age 12.5: no separate threshold note", () => {
    expect(ketoneAgeNoteFa(12.5)).toContain("آستانه جداگانه‌ای");
    expect(ketoneAgeNoteFa(3)).toContain("زیر ۵ سال");
    expect(ketoneAgeNoteFa(null)).toBeNull();
  });
});

describe("review regressions 1.8.17", () => {
  test("second high at 1h not lower: still watch, no early ketone alarm", () => {
    const d = decideKetone({ glucose: 380, nowMs: now, correctionGiven: true,
      priorReadings: [{ glucose: 377, atMs: now - H }] });
    expect(d.level).toBe("watch");
  });
  test("recent moderate ketone + still high: test now, never calm watch", () => {
    const d = decideKetone({ glucose: 300, nowMs: now,
      priorReadings: [{ glucose: 320, atMs: now - H, ketoneResult: "moderate" }] });
    expect(d.level).toBe("test_now");
    expect(d.messageFa).not.toContain("هشدار کتون نیست");
  });
  test("danger symptom message has unconditional contact instruction", () => {
    const d = decideKetone({ glucose: 180, nowMs: now, symptoms: ["drowsiness"] });
    expect(d.level).toBe("urgent");
    expect(d.messageFa).toContain("منتظر نمان؛ با پزشک یا اورژانس تماس بگیر");
  });
});
