import { describe, expect, test } from "bun:test";
import { PIN_UNREACHABLE_FA, verifyPinWithTimeout } from "./pin-unlock";

describe("settings PIN unlock outcomes", () => {
  test("empty PIN answers immediately and never calls verify", async () => {
    let calls = 0;
    const out = await verifyPinWithTimeout("  ", async () => {
      calls += 1;
      return { ok: true };
    });
    expect(out).toEqual({ kind: "empty", messageFa: "اول رمز مدیر را بنویس." });
    expect(calls).toBe(0);
  });

  test("correct PIN unlocks", async () => {
    const out = await verifyPinWithTimeout("123456", async (pin) => {
      expect(pin).toBe("123456");
      return { ok: true };
    });
    expect(out.kind).toBe("unlocked");
  });

  test("wrong PIN is a clear wrong outcome, never unlocked", async () => {
    const out = await verifyPinWithTimeout("999999", async () => ({
      ok: false, message: "رمز مدیر درست نیست.",
    }));
    expect(out).toEqual({ kind: "wrong", messageFa: "رمز مدیر درست نیست." });
  });

  test("lockout message from the server is kept, not flattened", async () => {
    const out = await verifyPinWithTimeout("999999", async () => ({
      ok: false,
      message: "رمز چند بار اشتباه زده شد؛ برای این حساب حدود ۱ دقیقه قفل شد.",
    }));
    expect(out.kind).toBe("wrong");
    if (out.kind === "wrong") expect(out.messageFa).toContain("قفل شد");
  });

  test("network failure is unreachable with the VPN message", async () => {
    const out = await verifyPinWithTimeout("123456", async () => {
      throw new Error("Failed to fetch");
    });
    expect(out).toEqual({ kind: "unreachable", messageFa: PIN_UNREACHABLE_FA });
    expect(PIN_UNREACHABLE_FA).toBe(
      "سرور جواب نداد؛ رمز روی این گوشی بررسی نشد. اینترنت/VPN را بررسی کن و دوباره بزن.");
  });

  test("hanging server times out as unreachable; late ok never unlocks", async () => {
    const out = await verifyPinWithTimeout("123456", () =>
      new Promise((resolve) =>
        setTimeout(() => resolve({ ok: true }), 60)), 15);
    expect(out).toEqual({ kind: "unreachable", messageFa: PIN_UNREACHABLE_FA });
  });

  test("answer before the timeout wins", async () => {
    const out = await verifyPinWithTimeout("123456", () =>
      new Promise((resolve) =>
        setTimeout(() => resolve({ ok: true }), 5)), 1000);
    expect(out.kind).toBe("unlocked");
  });
});
