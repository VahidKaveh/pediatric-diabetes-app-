import { describe, expect, test } from "bun:test";
import {
  numericBlurValue, numericContextMenuAllowed, sanitizeNumericPaste,
} from "./numeric-input";

/* Focus/blur contract (owner request 2026-12-25): touching a numeric
 * field clears it for a fresh number; leaving it empty brings the
 * previous value back; a typed number stays. The component clears the
 * display on focus and settles through numericBlurValue on blur, so
 * these cases pin the settle half; the browser probe pins the focus
 * half on the rendered settings field. */
describe("numeric field focus/blur settle", () => {
  test("focus then leave empty restores the previous value", () => {
    expect(numericBlurValue("", "21")).toBe("21");
    expect(numericBlurValue("   ", "150")).toBe("150");
  });

  test("a default zero clears and restores like any value", () => {
    expect(numericBlurValue("", "0")).toBe("0");
    expect(numericBlurValue("2", "0")).toBe("2");
  });

  test("typed new number stays, Persian digits and decimal included", () => {
    expect(numericBlurValue("1.2", "0")).toBe("1.2");
    expect(numericBlurValue("۱٫۲", "1")).toBe("۱٫۲");
    expect(numericBlurValue("129", "")).toBe("129");
    expect(numericBlurValue("0", "21")).toBe("0");
  });

  test("no number typed (separator/sign/garbage) restores previous", () => {
    expect(numericBlurValue(".", "1.2")).toBe("1.2");
    expect(numericBlurValue("٫", "1.2")).toBe("1.2");
    expect(numericBlurValue("-", "21")).toBe("21");
    expect(numericBlurValue("abc", "21")).toBe("21");
  });

  test("previous empty stays empty when nothing is typed", () => {
    expect(numericBlurValue("", "")).toBe("");
  });

  test("custom validity (report date parts) restores on invalid", () => {
    const day = (t: string) => /^\d{1,2}$/.test(t);
    expect(numericBlurValue("5", "1", day)).toBe("5");
    expect(numericBlurValue("1404", "1", day)).toBe("1");
  });
});

describe("safe numeric paste", () => {
  test("plain and Persian numbers paste as typed", () => {
    expect(sanitizeNumericPaste("129")).toBe("129");
    expect(sanitizeNumericPaste("۱۲۹")).toBe("۱۲۹");
    expect(sanitizeNumericPaste("1.2")).toBe("1.2");
    expect(sanitizeNumericPaste("۱٫۲")).toBe("۱٫۲");
  });

  test("surrounding words are dropped, first number wins", () => {
    expect(sanitizeNumericPaste("قند: ۱۲۹")).toBe("۱۲۹");
    expect(sanitizeNumericPaste(" 21 units")).toBe("21");
  });

  test("no number in the paste is refused", () => {
    expect(sanitizeNumericPaste("hello")).toBeNull();
    expect(sanitizeNumericPaste("")).toBeNull();
  });

  test("negative paste is refused unless the field allows it", () => {
    expect(sanitizeNumericPaste("-5")).toBeNull();
    expect(sanitizeNumericPaste("-5", { allowNegative: true })).toBe("-5");
  });

  test("integer fields refuse a real fraction, accept .0", () => {
    expect(sanitizeNumericPaste("12.9", { integer: true })).toBeNull();
    expect(sanitizeNumericPaste("129.0", { integer: true })).toBe("129");
    expect(sanitizeNumericPaste("۱۲۹٫۰", { integer: true })).toBe("۱۲۹");
  });
});

describe("native selection guard", () => {
  test("long-press menu never allowed, empty field included", () => {
    // Regression: focus clears the field, so "empty" is exactly the
    // state a long-press meets; allowing it reopened the white
    // Cut/Translate/Copy overlay on the real phone (1.8.1).
    expect(numericContextMenuAllowed("")).toBe(false);
    expect(numericContextMenuAllowed("150")).toBe(false);
    expect(numericContextMenuAllowed("0")).toBe(false);
  });
});
