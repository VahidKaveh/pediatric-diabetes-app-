import { describe, expect, test } from "bun:test";
import {
  DEFAULT_SETTINGS, familyAccess, importRegimenMatchesCurrent,
  pinLockMs, timingSafeEqualHex, verifiedActor,
} from "./actions";

/* Security-review regression tests (H2/M1-M4/L8): pure helpers only —
   the action handlers themselves need the Space runtime ctx.db. */

function ctxWith(viewer: unknown) {
  return { viewer } as never;
}

describe("familyAccess allow-list (M3)", () => {
  test("owner local viewer may read and write", () => {
    const ctx = ctxWith({
      source: "local", authenticated: true, isOwner: true,
      userId: "u1", ownerUserId: "u1", spaceSlug: "x",
    });
    expect(familyAccess(ctx, false)).toBeNull();
    expect(familyAccess(ctx, true)).toBeNull();
  });
  test("peer view is read-only, peer use may write", () => {
    const view = ctxWith({
      source: "peer", authenticated: true, isOwner: false,
      museId: "m1", role: "view", spaceSlug: "x",
    });
    expect(familyAccess(view, false)).toBeNull();
    expect(familyAccess(view, true)).not.toBeNull();
    const use = ctxWith({
      source: "peer", authenticated: true, isOwner: false,
      museId: "m1", role: "use", spaceSlug: "x",
    });
    expect(familyAccess(use, true)).toBeNull();
  });
  test("public share link and unknown viewers fail closed", () => {
    const pub = ctxWith({
      source: "cloudflare", authenticated: true, isOwner: true,
      shareId: "s", spaceSlug: "x", tokenExpiresAt: 0, tokenId: "t",
    });
    expect(familyAccess(pub, false)).not.toBeNull();
    expect(familyAccess(pub, true)).not.toBeNull();
    expect(familyAccess(ctxWith(undefined), false)).not.toBeNull();
    expect(familyAccess(ctxWith({ source: "mystery", authenticated: true }), false))
      .not.toBeNull();
    expect(familyAccess(ctxWith({
      source: "peer", authenticated: true, isOwner: false,
      museId: "m1", role: "admin", spaceSlug: "x",
    }), true)).not.toBeNull();
  });
  test("delegate for a view-only peer cannot write", () => {
    const ctx = ctxWith({
      source: "local", authenticated: true, isOwner: false,
      userId: "u1", ownerUserId: "u1", spaceSlug: "x", delegate: "agent",
      onBehalfOf: { source: "peer", museId: "m1", role: "view" },
    });
    expect(familyAccess(ctx, false)).toBeNull();
    expect(familyAccess(ctx, true)).not.toBeNull();
  });
});

describe("verifiedActor (M4)", () => {
  test("actor comes from the viewer, never the client label", () => {
    expect(verifiedActor(ctxWith({
      source: "local", authenticated: true, isOwner: true,
      userId: "u1", ownerUserId: "u1", spaceSlug: "x",
    }))).toContain("مدیر");
    expect(verifiedActor(ctxWith({
      source: "peer", authenticated: true, isOwner: false,
      museId: "m1", role: "use", spaceSlug: "x",
    }))).not.toContain("حساب مالک");
    expect(verifiedActor(ctxWith(undefined))).toBe("نامشخص");
  });
});

describe("PIN backoff + constant-time compare (M2/L8)", () => {
  test("lock duration grows exponentially and caps", () => {
    expect(pinLockMs(0)).toBe(60000);
    expect(pinLockMs(1)).toBe(300000);
    expect(pinLockMs(2)).toBe(900000);
    expect(pinLockMs(3)).toBe(3600000);
    expect(pinLockMs(4)).toBe(14400000);
    expect(pinLockMs(99)).toBe(14400000);
  });
  test("hex compare", () => {
    expect(timingSafeEqualHex("abcd", "abcd")).toBe(true);
    expect(timingSafeEqualHex("abcd", "abce")).toBe(false);
    expect(timingSafeEqualHex("abc", "abcd")).toBe(false);
  });
});

describe("import regimen match (M1)", () => {
  const s = {
    ...DEFAULT_SETTINGS,
    coefficients: { breakfast: 1, lunch: 1, dinner: 1, snack: 1 },
    correctionCoefficient: null,
    threshold: 150, correctionDivisor: 100, roundingStep: 1,
    hypoThreshold: 70, ketoneThreshold: 250,
  };
  const good = {
    meal: "lunch", coefficient: 1, correctionCoefficient: 1,
    threshold: 150, correctionDivisor: 100, roundingStep: 1,
    hypoThreshold: 70, ketoneThreshold: 250,
    snackRule: { settings: s.snackRule },
  };
  test("matching snapshot is trusted", () => {
    expect(importRegimenMatchesCurrent(good, s as never)).toBe(true);
  });
  test("doctored coefficient/threshold is not trusted", () => {
    expect(importRegimenMatchesCurrent(
      { ...good, coefficient: 9, correctionCoefficient: 9 }, s as never,
    )).toBe(false);
    expect(importRegimenMatchesCurrent(
      { ...good, threshold: 400 }, s as never,
    )).toBe(false);
    expect(importRegimenMatchesCurrent(
      { ...good, snackRule: { settings: { ...s.snackRule, enabled: false } } },
      s as never,
    )).toBe(false);
  });
});
