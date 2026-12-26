import { describe, expect, test } from "bun:test";
import {
  ageBandFa, ageFa, ageFromJalali, isValidJalali, jalaliToGregorian,
  parseJalali,
} from "./jalali";

describe("jalali birthdate", () => {
  test("28 Ordibehesht 1393 converts to 2014-05-18", () => {
    expect(jalaliToGregorian({ year: 1393, month: 2, day: 28 }))
      .toBe("2014-05-18");
  });
  test("known anchors: 1 Farvardin 1403 = 2024-03-20, 1404 = 2025-03-21", () => {
    expect(jalaliToGregorian({ year: 1403, month: 1, day: 1 })).toBe("2024-03-20");
    expect(jalaliToGregorian({ year: 1404, month: 1, day: 1 })).toBe("2025-03-21");
  });
  test("validation: Esfand 30 only in leap years, month lengths", () => {
    expect(isValidJalali({ year: 1403, month: 12, day: 30 })).toBe(true); // leap
    expect(isValidJalali({ year: 1404, month: 12, day: 30 })).toBe(false);
    expect(isValidJalali({ year: 1393, month: 7, day: 31 })).toBe(false);
    expect(isValidJalali({ year: 1393, month: 13, day: 1 })).toBe(false);
    expect(parseJalali("1393-02-28")).toEqual({ year: 1393, month: 2, day: 28 });
    expect(parseJalali("1393-12-30")).toBeNull();
    expect(parseJalali("")).toBeNull();
    expect(parseJalali("garbage")).toBeNull();
  });
  test("age on 2026-12-26 for 1393-02-28 is 12 years 7 months", () => {
    const now = new Date("2026-12-26T12:00:00Z");
    expect(ageFromJalali({ year: 1393, month: 2, day: 28 }, now))
      .toEqual({ years: 12, months: 7, totalMonths: 151 });
    expect(ageFa("1393-02-28", now)).toBe("۱۲ سال و ۷ ماهه");
    expect(ageBandFa("1393-02-28", now)).toBe("۶ تا ۱۲ سال");
  });
  test("future birthdate has no age", () => {
    expect(ageFa("1410-01-01", new Date("2026-12-26T12:00:00Z"))).toBeNull();
  });
});
import { gregorianToJalali } from "./jalali";
describe("gregorian to jalali", () => {
  test("2026-12-26 is 5 Dey 1405; roundtrip birthdate", () => {
    expect(gregorianToJalali("2026-12-26")).toEqual({ year: 1405, month: 10, day: 5 });
    expect(gregorianToJalali("2014-05-18")).toEqual({ year: 1393, month: 2, day: 28 });
  });
});
