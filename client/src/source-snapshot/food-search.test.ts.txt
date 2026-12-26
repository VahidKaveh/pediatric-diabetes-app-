import { describe, expect, test } from "bun:test";
import { frequentFoods, normalizeFa, searchFoods, type SearchableFood } from "./food-search";
import foodBankRaw from "./food-bank.json";

interface BankItem extends SearchableFood { food_units: { typical: number } }
const FOODS = (foodBankRaw as unknown as { items: BankItem[] }).items;
const ids = (q: string) => searchFoods(FOODS, q).map((f) => f.id);
const names = (q: string) => searchFoods(FOODS, q).map((f) => f.name_fa);

describe("Persian food search ranking (real food bank)", () => {
  test("«شیر» puts شیر ساده first, derivatives below", () => {
    const result = ids("شیر");
    expect(result[0]).toBe("milk");
    const milkAt = result.indexOf("milk");
    for (const derivative of ["chocolate-milk", "banana-milk", "shir-berenj",
      "danish-pastry", "shireh", "sarshir-khameh", "shirmal"]) {
      const at = result.indexOf(derivative);
      if (at >= 0) expect(at).toBeGreaterThan(milkAt);
    }
    // شیرینی / شیره must not outrank the milk itself or its plain forms.
    expect(result.indexOf("danish-pastry")).toBeGreaterThan(result.indexOf("chocolate-milk"));
  });

  test("Arabic ي/ك spelling finds the same first result", () => {
    expect(ids("شير")[0]).toBe("milk");
    expect(ids("شير كاكائو")[0]).toBe("chocolate-milk");
    expect(normalizeFa("شير")).toBe(normalizeFa("شیر"));
    expect(normalizeFa("كيك")).toBe(normalizeFa("کیک"));
  });

  test("«شیر کاکائو» and joined «شیرکاکائو» put chocolate milk first", () => {
    expect(ids("شیر کاکائو")[0]).toBe("chocolate-milk");
    expect(ids("شیرکاکائو")[0]).toBe("chocolate-milk");
  });

  test("«اوریو» finds the cream biscuit first", () => {
    expect(ids("اوریو")[0]).toBe("cream-biscuit");
    expect(names("اوریو")[0]).toContain("بیسکویت کرم‌دار");
  });

  test("ZWNJ, space and joined spellings agree", () => {
    const zwnj = ids("بیسکویت کرم‌دار");
    const space = ids("بیسکویت کرم دار");
    expect(zwnj[0]).toBe("cream-biscuit");
    expect(space[0]).toBe("cream-biscuit");
    expect(normalizeFa("کرم‌دار")).toBe(normalizeFa("کرم دار"));
    expect(ids("تخم‌مرغ")[0]).toBe(ids("تخم مرغ")[0]);
  });

  test("ی/ي and ک/ك inside longer queries", () => {
    expect(ids("كيك")[0]).toBe(ids("کیک")[0]);
    expect(ids("ماست يوناني")[0]).toBe(ids("ماست یونانی")[0]);
  });

  test("empty or unknown query returns nothing, never the whole bank", () => {
    expect(searchFoods(FOODS, "")).toEqual([]);
    expect(searchFoods(FOODS, "   ")).toEqual([]);
    expect(searchFoods(FOODS, "zzzzqqqq")).toEqual([]);
  });
});

describe("frequent foods: last portion is a changeable default", () => {
  const meal = (at: string, items: unknown[]) => ({
    kind: "meal", occurredAt: at, payload: { items } });
  test("frequency first, last portion remembered, seeds fill gaps", () => {
    const f = frequentFoods([
      meal("2026-12-25T13:00:00Z", [{ foodId: "cooked-rice", factor: 3 }]),
      meal("2026-12-26T13:00:00Z", [{ foodId: "cooked-rice", factor: 2.5 },
        { foodId: "chicken", factor: 1 }]),
    ]);
    expect(f[0]).toMatchObject({ foodId: "cooked-rice", factor: 2.5, count: 2 });
    expect(f.some((x) => x.foodId === "barley-bread")).toBe(true);
    expect(f.length).toBe(8);
  });
  test("changed portion becomes the new last portion", () => {
    const f = frequentFoods([
      meal("2026-12-26T13:00:00Z", [{ foodId: "cooked-rice", factor: 4 }]),
      meal("2026-12-25T13:00:00Z", [{ foodId: "cooked-rice", factor: 2.5 }]),
    ]);
    expect(f[0]?.factor).toBe(4);
  });
});
