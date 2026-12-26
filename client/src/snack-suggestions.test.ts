import { describe, expect, test } from "bun:test";
import { fillingSnackSuggestions } from "./snack-suggestions";
import foodBank from "./food-bank.json";

const foods = (foodBank as unknown as { items: { id: string; name_fa: string; food_units: { typical: number }; reference: { label_fa: string } }[] }).items;
const at = (glucose: number | null, nowMinutes: number) =>
  fillingSnackSuggestions(foods, {
    glucose, nowMinutes, bedtimeTime: "22:00", hypoThreshold: 70,
  });

describe("filling snack suggestions", () => {
  test("high glucose: zero-unit filling first", () => {
    const s = at(230, 16 * 60);
    expect(s.hypoFirst).toBe(false);
    expect(s.items[0]?.units).toBe(0);
    expect(s.headlineFa).toContain("قند بالاست");
    expect(s.items.length).toBeLessThanOrEqual(8);
  });
  test("near bedtime: zero-unit first even at normal glucose", () => {
    const s = at(140, 21 * 60);
    expect(s.items[0]?.units).toBe(0);
    expect(s.headlineFa).toContain("نزدیک خواب");
  });
  test("lower glucose daytime: low-unit first, then zero", () => {
    const s = at(120, 16 * 60);
    expect(s.items[0]?.units).toBeGreaterThan(0);
    expect(s.items[0]?.units).toBeLessThanOrEqual(0.5);
    expect(s.items.some((i) => i.units <= 0.15)).toBe(true);
  });
  test("below hypo threshold: treat low first, no snack list", () => {
    const s = at(62, 16 * 60);
    expect(s.hypoFirst).toBe(true);
    expect(s.items.length).toBe(0);
  });
  test("curated list never offers processed meat or diet drinks", () => {
    for (const glucose of [120, 230]) {
      const names = at(glucose, 16 * 60).items.map((i) => i.food.name_fa).join(" ");
      expect(names).not.toContain("سوسیس");
      expect(names).not.toContain("کالباس");
      expect(names).not.toContain("نوشابه");
    }
  });
  test("unknown glucose still gives a simple list", () => {
    const s = at(null, 16 * 60);
    expect(s.items.length).toBeGreaterThan(0);
  });
});

describe("review regressions 1.8.17", () => {
  test("post-midnight bedtime is not near-bedtime all day", () => {
    const s = fillingSnackSuggestions(foods, {
      glucose: 140, nowMinutes: 15 * 60, bedtimeTime: "00:30", hypoThreshold: 70,
    });
    expect(s.headlineFa).toContain("گرسنه است؟");
  });
  test("high glucose list contains only zero/near-zero items", () => {
    const s = at(260, 16 * 60);
    expect(s.items.every((x) => x.units <= 0.15)).toBe(true);
  });
});
