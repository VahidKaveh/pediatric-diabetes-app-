import { describe, expect, test } from "bun:test";
import {
  FOOD_PAGE_SIZE, foodAmountInfo, nextShowCount, visibleFoodPage,
} from "./food-list";

const foods = Array.from({ length: 23 }, (_, i) => ({ id: `f${i}` }));

describe("progressive food list reveal", () => {
  test("shows 5 first, then 5 more each tap, capped at total", () => {
    expect(visibleFoodPage(foods, FOOD_PAGE_SIZE, new Set())).toHaveLength(5);
    expect(nextShowCount(5, 23)).toBe(10);
    expect(nextShowCount(10, 23)).toBe(15);
    expect(nextShowCount(20, 23)).toBe(23);
    expect(nextShowCount(23, 23)).toBe(23);
  });

  test("selected food beyond the page stays visible", () => {
    const page = visibleFoodPage(foods, 5, new Set(["f17", "f2"]));
    expect(page.map((f) => f.id)).toEqual(["f17", "f2", "f0", "f1", "f3", "f4"]);
  });

  test("short lists render whole; showCount below page size is clamped", () => {
    expect(visibleFoodPage(foods.slice(0, 3), 5, new Set())).toHaveLength(3);
    expect(visibleFoodPage(foods, 0, new Set())).toHaveLength(5);
  });
});

describe("household amount info", () => {
  test("rice: spoons, one-spoon step", () => {
    const info = foodAmountInfo({ reference: { label_fa: "۵ قاشق", grams: 75 } });
    expect(info.amountPerRef).toBe(5);
    expect(info.amountUnitFa).toBe("قاشق");
    expect(info.stepFactor).toBeCloseTo(0.2);
    expect(info.stepLabelFa).toBe("۱ قاشق");
  });

  test("barley bread: grams, 15 g step", () => {
    const info = foodAmountInfo({ reference: { label_fa: "۱ کف دست", grams: 30 } });
    expect(info.amountPerRef).toBe(30);
    expect(info.amountUnitFa).toBe("گرم");
    expect(info.stepFactor).toBeCloseTo(0.5);
    expect(info.stepLabelFa).toBe("۱۵ گرم");
  });

  test("milk: glass; custom label food keeps its own unit", () => {
    expect(foodAmountInfo({ reference: { label_fa: "۱ لیوان", milliliters: 240 } })
      .amountUnitFa).toBe("لیوان");
    const custom = foodAmountInfo({
      reference: { label_fa: "۱ بسته" }, amountPerRef: 40, amountUnitFa: "گرم",
    });
    expect(custom.amountPerRef).toBe(40);
    expect(custom.amountUnitFa).toBe("گرم");
  });

  test("Persian digits in reference label parse", () => {
    const info = foodAmountInfo({ reference: { label_fa: "۲۰ عدد" } });
    expect(info.amountPerRef).toBe(20);
    expect(info.amountUnitFa).toBe("عدد");
    expect(info.stepFactor).toBeCloseTo(0.05);
  });
});
