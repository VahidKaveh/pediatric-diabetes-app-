import { beforeEach, describe, expect, test } from "bun:test";

/* Minimal localStorage for the local offline mode tests. */
const store = new Map<string, string>();
(globalThis as Record<string, unknown>).localStorage = {
  getItem: (k: string) => store.get(k) ?? null,
  setItem: (k: string, v: string) => { store.set(k, v); },
  removeItem: (k: string) => { store.delete(k); },
  key: (i: number) => [...store.keys()][i] ?? null,
  get length() { return store.size; },
};

const { localApi, neutralSettings, normalizeSettingsLocal } = await import("./local-db");
const { summarizeFatProtein, DEFAULT_FAT_PROTEIN } = await import("./fat-protein");

/* Real fat/protein summary for one sangak, as the meal UI stores it. */
function sangakFatProtein() {
  return {
    ...summarizeFatProtein([{
      factor: 1, fatPerReferenceG: 0.5, proteinPerReferenceG: 3,
    }], DEFAULT_FAT_PROTEIN),
    settings: { ...DEFAULT_FAT_PROTEIN },
  };
}

beforeEach(() => { store.clear(); });

const TEST_PIN = "123456";
async function configure() {
  const s = neutralSettings();
  s.basalUnits = 10;
  s.coefficients = { breakfast: 1, lunch: 1, dinner: 1, snack: 1 };
  s.hypoTreatment = "طبق برنامه پزشک";
  // L1: manager PIN (min 6) is required before the first settings save.
  expect((await localApi.setPin({ pin: TEST_PIN })).ok).toBe(true);
  const res = await localApi.updateSettings({
    settings: s, pin: TEST_PIN, reason: "دستور پزشک", doctorConfirmed: true,
    expectedSettingsUpdatedAt: null,
  });
  expect(res.ok).toBe(true);
  return (await localApi.getState({})).settings;
}

describe("APK local offline mode", () => {
  test("child name starts empty and old settings gain no personal name", () => {
    expect(neutralSettings().childName).toBe("");
    expect(normalizeSettingsLocal({}).childName).toBe("");
    expect(normalizeSettingsLocal({ childName: "نام نمونه" }).childName)
      .toBe("نام نمونه");
    expect(normalizeSettingsLocal({ childName: 123 }).childName).toBe("");
  });

  test("starts neutral: no doctor order, dose entry gated until setup", async () => {
    const state = await localApi.getState({});
    expect(state.settings.settingsUpdatedAt).toBeNull();
    expect(state.settingsCorrupt).toBe(true);
    const meal = await localApi.addEntry({
      kind: "meal", status: "injected", occurredAt: new Date().toISOString(),
      payload: { glucose: 132, finalUnits: 2 },
      clientMutationId: "test-meal-1",
    });
    expect(meal.ok).toBe(false);
    await configure();
    const after = await localApi.getState({});
    expect(after.settingsCorrupt).toBe(false);
  });

  test("glucose, duplicate basal guard, idempotent resend", async () => {
    await configure();
    const now = new Date().toISOString();
    const g = await localApi.addEntry({
      kind: "glucose", status: "done", occurredAt: now,
      payload: { glucose: 132 }, clientMutationId: "test-g-1",
    });
    expect(g.ok).toBe(true);
    const again = await localApi.addEntry({
      kind: "glucose", status: "done", occurredAt: now,
      payload: { glucose: 132 }, clientMutationId: "test-g-1",
    });
    expect(again.id).toBe(g.id);
    const basal = await localApi.addEntry({
      kind: "basal", status: "done", occurredAt: now,
      payload: { units: 10 }, clientMutationId: "test-b-1",
    });
    expect(basal.ok).toBe(true);
    const basal2 = await localApi.addEntry({
      kind: "basal", status: "done", occurredAt: now,
      payload: { units: 10 }, clientMutationId: "test-b-2",
    });
    expect(basal2.ok).toBe(false);
    expect((await localApi.getState({})).totalEntries).toBe(2);
  });

  test("settings compare-and-swap refuses stale save", async () => {
    const s = await configure();
    const stale = await localApi.updateSettings({
      settings: s, pin: TEST_PIN, reason: "قدیمی", doctorConfirmed: false,
      expectedSettingsUpdatedAt: null,
    });
    expect(stale.ok).toBe(false);
    const fresh = await localApi.updateSettings({
      settings: s, pin: TEST_PIN, reason: "تازه", doctorConfirmed: false,
      expectedSettingsUpdatedAt: s.settingsUpdatedAt as string,
    });
    expect(fresh.ok).toBe(true);
  });

  test("PIN lockout after five failures; short PIN refused", async () => {
    expect((await localApi.setPin({ pin: "1234" })).ok).toBe(false);
    await localApi.setPin({ pin: TEST_PIN });
    for (let i = 0; i < 4; i++) {
      expect((await localApi.verifyPin({ pin: "999999" })).ok).toBe(false);
    }
    const fifth = await localApi.verifyPin({ pin: "999999" });
    expect(fifth.message).toContain("قفل");
    expect((await localApi.verifyPin({ pin: TEST_PIN })).ok).toBe(false);
  });

  test("legacy SHA-256 PIN verifies once and upgrades to PBKDF2", async () => {
    const legacy = [...new Uint8Array(await crypto.subtle.digest(
      "SHA-256", new TextEncoder().encode("diabetes-app:4321")))]
      .map((b) => b.toString(16).padStart(2, "0")).join("");
    store.set("legacyname-local-db-v1", JSON.stringify({
      settings: neutralSettings(), pinHash: legacy, pinFailedCount: 0,
      pinLockedUntil: null, entries: [], favorites: [], usualMeals: [],
      customFoods: [], unknownFoods: [], educationRead: [],
      settingsHistory: [], processed: {}, nextId: 1,
    }));
    expect((await localApi.verifyPin({ pin: "4321" })).ok).toBe(true);
    // The legacy name-bearing key was migrated to the neutral key.
    expect(store.has("legacyname-local-db-v1")).toBe(false);
    const saved = JSON.parse(store.get("diabetes-app-local-db-v1") ?? "{}") as
      { pinHash?: string };
    expect(saved.pinHash?.startsWith("pbkdf2$")).toBe(true);
    expect((await localApi.verifyPin({ pin: "4321" })).ok).toBe(true);
    expect((await localApi.verifyPin({ pin: "0000" })).ok).toBe(false);
  });

  test("keyset pagination never skips or duplicates", async () => {
    await configure();
    const base = Date.now() - 100 * 60000;
    for (let i = 0; i < 25; i++) {
      await localApi.addEntry({
        kind: "glucose", status: "done",
        occurredAt: new Date(base + i * 60000).toISOString(),
        payload: { glucose: 100 + i }, clientMutationId: `keyset-${i}`,
      });
    }
    const seen: number[] = [];
    let cursor: { cursorOccurredAt: string; cursorId: number } | undefined;
    for (let page = 0; page < 5; page++) {
      const state = await localApi.getState({ limit: 10, ...cursor });
      seen.push(...state.entries.map((e) => e.id));
      const last = state.entries[state.entries.length - 1];
      if (!state.hasMoreEntries || !last) break;
      cursor = { cursorOccurredAt: last.occurredAt, cursorId: last.id };
    }
    expect(seen.length).toBe(25);
    expect(new Set(seen).size).toBe(25);
  });

  test("unknown foods upsert by name; backup import dedupes", async () => {
    await configure();
    await localApi.addUnknownFood({
      clientKey: "unknown-key-1", name: "بیسکویت فلان", eaten: 2, unitFa: "عدد",
    });
    await localApi.addUnknownFood({
      clientKey: "unknown-key-2", name: "بیسکویت فلان", eaten: 3, unitFa: "عدد",
    });
    const state = await localApi.getState({});
    expect(state.unknownFoods.length).toBe(1);
    expect(state.unknownFoods[0]?.eaten).toBe(3);
    const entry = {
      kind: "glucose", status: "done", occurredAt: new Date().toISOString(),
      payload: { glucose: 100 }, clientMutationId: "backup-g-1",
    };
    const first = await localApi.importBackup({ pin: TEST_PIN, entries: [entry] });
    const second = await localApi.importBackup({ pin: TEST_PIN, entries: [entry] });
    expect(first.imported).toBe(1);
    expect(second.imported).toBe(0);
    expect(second.skipped).toBe(1);
  });

  test("settings validation refuses zero divisor/threshold and NaN", async () => {
    await localApi.setPin({ pin: TEST_PIN });
    const s = neutralSettings();
    s.basalUnits = 10;
    s.coefficients = { breakfast: 1, lunch: 1, dinner: 1, snack: 1 };
    for (const bad of [
      { ...s, correctionDivisor: 0 },
      { ...s, threshold: 0 },
      { ...s, threshold: Number.NaN },
      { ...s, correctionDivisor: Number.POSITIVE_INFINITY },
      { ...s, coefficients: { breakfast: 0, lunch: 1, dinner: 1, snack: 1 } },
    ]) {
      const res = await localApi.updateSettings({
        settings: bad, pin: TEST_PIN, reason: "تست", doctorConfirmed: false,
        expectedSettingsUpdatedAt: null,
      });
      expect(res.ok).toBe(false);
    }
  });

  test("meal validation rebuilds food units and dose; ask needs override", async () => {
    await configure();
    const now = new Date().toISOString();
    const base = {
      meal: "lunch", glucose: 132, foodUnits: 1, coefficient: 1,
      correctionCoefficient: 1, threshold: 150, correctionDivisor: 100,
      hypoThreshold: 70, ketoneThreshold: 250, roundingStep: 1,
      items: [{ foodId: "sangak", factor: 1, foodUnits: 1, name: "نان سنگک" }],
      hasUnknownCarbs: false, warningsAcknowledged: [],
      snackRule: null, snackContext: {},
      fatProtein: sangakFatProtein(), fatProteinExtraUnits: 0,
    };
    const good = await localApi.addEntry({
      kind: "meal", status: "injected", occurredAt: now,
      payload: { ...base, finalUnits: 1, actualUnits: 1 },
      clientMutationId: "meal-good-1",
    });
    expect(good.ok).toBe(true);
    const wrongUnits = await localApi.addEntry({
      kind: "meal", status: "injected",
      occurredAt: new Date(Date.now() + 4 * 3600000).toISOString(),
      payload: { ...base, foodUnits: 5, finalUnits: 5, actualUnits: 5 },
      clientMutationId: "meal-bad-1",
    });
    expect(wrongUnits.ok).toBe(false);
    const overCap = await localApi.addEntry({
      kind: "meal", status: "injected",
      occurredAt: new Date(Date.now() + 4 * 3600000).toISOString(),
      payload: { ...base, finalUnits: 51, actualUnits: 51 },
      clientMutationId: "meal-bad-2",
    });
    expect(overCap.ok).toBe(false);
    const doctoredFp = await localApi.addEntry({
      kind: "meal", status: "injected",
      occurredAt: new Date(Date.now() + 8 * 3600000).toISOString(),
      payload: {
        ...base, finalUnits: 1, actualUnits: 1,
        fatProtein: { ...sangakFatProtein(), high: true, knownFatG: 99 },
      },
      clientMutationId: "meal-bad-fp",
    });
    expect(doctoredFp.ok).toBe(false);
  });

  test("import marks invalid meal unverified and skips absurd rows", async () => {
    await configure();
    const res = await localApi.importBackup({
      pin: TEST_PIN,
      entries: [
        {
          kind: "meal", status: "injected",
          occurredAt: new Date(Date.now() - 3600000).toISOString(),
          payload: {
            meal: "lunch", glucose: 132, foodUnits: 9, coefficient: 9,
            correctionCoefficient: 9, threshold: 150, correctionDivisor: 100,
            finalUnits: 40, actualUnits: 40,
            items: [{ foodId: "sangak", factor: 1, foodUnits: 1 }],
          },
          clientMutationId: "import-bad-meal",
        },
        {
          kind: "glucose", status: "done",
          occurredAt: new Date(Date.now() + 86400000).toISOString(),
          payload: { glucose: 100 }, clientMutationId: "import-future",
        },
      ],
    });
    expect(res.imported).toBe(1);
    expect(res.skipped).toBe(1);
    const state = await localApi.getState({});
    const imported = state.entries.find(
      (e) => e.clientMutationId === "import-bad-meal");
    expect(imported?.payload.unverifiedImport).toBe(true);
  });

  test("updateLearningState requires PIN when set", async () => {
    await configure();
    const denied = await localApi.updateLearningState({
      dismissedSuggestionIds: ["x"],
    });
    expect(denied.ok).toBe(false);
    const allowed = await localApi.updateLearningState({
      pin: TEST_PIN, dismissedSuggestionIds: ["x"],
    });
    expect(allowed.ok).toBe(true);
  });

  test("settings save without a PIN is refused (L1)", async () => {
    const s = neutralSettings();
    s.basalUnits = 10;
    s.coefficients = { breakfast: 1, lunch: 1, dinner: 1, snack: 1 };
    const res = await localApi.updateSettings({
      settings: s, reason: "دستور پزشک", doctorConfirmed: true,
      expectedSettingsUpdatedAt: null,
    });
    expect(res.ok).toBe(false);
    expect(res.message).toContain("رمز مدیر");
  });

  test("ask pending meal confirms later only with manager PIN (H2/H3)", async () => {
    await configure();
    const now = new Date().toISOString();
    const payload = {
      meal: "snack", glucose: 132, foodUnits: 1, coefficient: 1,
      correctionCoefficient: 1, threshold: 150, correctionDivisor: 100,
      hypoThreshold: 70, ketoneThreshold: 250, roundingStep: 1,
      finalUnits: 0, formulaUnits: 1, actualUnits: null,
      items: [{ foodId: "sangak", factor: 1, foodUnits: 1, name: "نان سنگک" }],
      hasUnknownCarbs: false, warningsAcknowledged: [],
      snackRule: {
        outcome: "ask", reasonFa: "بیمار است",
        settings: (await localApi.getState({})).settings.snackRule,
        learning: null,
      },
      snackContext: { illness: true },
      snackOverride: null,
      fatProtein: sangakFatProtein(), fatProteinExtraUnits: 0,
    };
    const pending = await localApi.addEntry({
      kind: "meal", status: "pending", occurredAt: now,
      payload, clientMutationId: "ask-pending-1",
    });
    expect(pending.ok).toBe(true);
    const confirmPayload = {
      ...payload, finalUnits: 1, actualUnits: 1,
      snackOverride: { confirmedByManager: true, reason: "با پدر صحبت شد" },
    };
    // Checkbox flag alone (no PIN) must not confirm the injection.
    const noPin = await localApi.updateEntry({
      id: pending.id as number, status: "injected", payload: confirmPayload,
      clientMutationId: "ask-confirm-nopin",
    });
    expect(noPin.ok).toBe(false);
    const wrongPin = await localApi.updateEntry({
      id: pending.id as number, status: "injected", payload: confirmPayload,
      managerPin: "999999", clientMutationId: "ask-confirm-wrongpin",
    });
    expect(wrongPin.ok).toBe(false);
    const withPin = await localApi.updateEntry({
      id: pending.id as number, status: "injected", payload: confirmPayload,
      managerPin: TEST_PIN, clientMutationId: "ask-confirm-pin",
    });
    expect(withPin.ok).toBe(true);
    const state = await localApi.getState({});
    const entry = state.entries.find((e) => e.id === pending.id);
    expect(entry?.status).toBe("injected");
    const ov = entry?.payload.snackOverride as { verifiedActor?: string };
    expect(ov.verifiedActor).toContain("رمز مدیر");
    // The PIN itself is never stored in the log.
    expect(JSON.stringify(entry?.payload)).not.toContain(TEST_PIN);
  });

  test("doctored backup meal imports unverified (M1)", async () => {
    await configure();
    const res = await localApi.importBackup({
      pin: TEST_PIN,
      entries: [{
        kind: "meal", status: "injected",
        occurredAt: new Date(Date.now() - 3600000).toISOString(),
        payload: {
          meal: "lunch", glucose: 132, foodUnits: 1, coefficient: 5,
          correctionCoefficient: 5, threshold: 150, correctionDivisor: 100,
          hypoThreshold: 70, ketoneThreshold: 250, roundingStep: 1,
          finalUnits: 5, actualUnits: 5, formulaUnits: 5,
          items: [{ foodId: "sangak", factor: 1, foodUnits: 1 }],
          hasUnknownCarbs: false, warningsAcknowledged: [],
          snackRule: null, snackContext: {},
        },
        clientMutationId: "import-doctored-1",
      }],
    });
    expect(res.imported).toBe(1);
    const state = await localApi.getState({});
    const imported = state.entries.find(
      (e) => e.clientMutationId === "import-doctored-1");
    expect(imported?.payload.unverifiedImport).toBe(true);
  });

  test("old-shape local DB normalizes instead of crashing (boot)", async () => {
    store.set("diabetes-app-local-db-v1", JSON.stringify({
      settings: { basalUnits: 10, coefficients: { lunch: 1 } },
      entries: [{
        id: 1, kind: "glucose", status: "done",
        occurredAt: new Date().toISOString(), payload: { glucose: 120 },
        clientMutationId: null, history: [], deletedAt: null,
        corrupt: false, createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
      }],
      // favorites/usualMeals/customFoods/… missing (older APK shape)
    }));
    const state = await localApi.getState({});
    expect(state.totalEntries).toBe(1);
    expect(state.settings.alarms).toBeTruthy();
    expect(state.settings.snackRule).toBeTruthy();
    expect((state.settings.learning as { aiConsentAt?: unknown }).aiConsentAt).toBeNull();
    expect(state.customFoods).toEqual([]);
    expect(state.unknownFoods).toEqual([]);
  });

  test("custom food and usual meal bounds mirror server (L5)", async () => {
    await configure();
    const badFood = await localApi.addCustomFood({
      clientKey: "custom-key-1", name: "بیسکویت", labelCarbsG: 5000,
      labelAmount: 10, labelUnit: "gram",
    });
    expect(badFood.ok).toBe(false);
    const badMeal = await localApi.saveUsualMeal({
      name: "وعده", items: [{ foodId: "not-a-food", factor: 1 }],
    });
    expect(badMeal.ok).toBe(false);
    const badFactor = await localApi.saveUsualMeal({
      name: "وعده", items: [{ foodId: "sangak", factor: 500 }],
    });
    expect(badFactor.ok).toBe(false);
  });

  test("fixed coefficient applies to every meal; bad fields named precisely", async () => {
    const s = neutralSettings();
    s.basalUnits = 10;
    s.useFixedCoefficient = true;
    s.fixedCoefficient = 1.2;
    // Per-meal values are stale zeros; the one fixed number must win.
    s.coefficients = { breakfast: 0, lunch: 0, dinner: 0, snack: 0 };
    s.hypoTreatment = "طبق برنامه پزشک";
    expect((await localApi.setPin({ pin: TEST_PIN })).ok).toBe(true);
    const res = await localApi.updateSettings({
      settings: s, pin: TEST_PIN, reason: "شروع اول", doctorConfirmed: true,
      expectedSettingsUpdatedAt: null,
    });
    expect(res.ok).toBe(true);
    const saved = (await localApi.getState({})).settings;
    expect(saved.coefficients).toEqual(
      { breakfast: 1.2, lunch: 1.2, dinner: 1.2, snack: 1.2 });
    expect(saved.fixedCoefficient).toBe(1.2);

    const bad = {
      ...saved, basalUnits: 0, fixedCoefficient: 0,
      coefficients: { breakfast: 0, lunch: 0, dinner: 0, snack: 0 },
    };
    const refused = await localApi.updateSettings({
      settings: bad, pin: TEST_PIN, reason: "تست", doctorConfirmed: true,
      expectedSettingsUpdatedAt: saved.settingsUpdatedAt as string,
    });
    expect(refused.ok).toBe(false);
    expect(refused.message).toContain("مقدار پایه");
    expect(refused.message).toContain("ضریب ثابت همه وعده‌ها");
    expect(refused.message).not.toContain("یکی از عددها");
  });

  test("stale duplicate reason does not cover moving a dose; fresh reason does", async () => {
    await configure();
    const t0 = Date.now() - 10 * 3600000;
    const base = {
      meal: "lunch", glucose: 132, foodUnits: 1, coefficient: 1,
      correctionCoefficient: 1, threshold: 150, correctionDivisor: 100,
      hypoThreshold: 70, ketoneThreshold: 250, roundingStep: 1,
      finalUnits: 1, actualUnits: 1,
      items: [{ foodId: "sangak", factor: 1, foodUnits: 1, name: "نان سنگک" }],
      hasUnknownCarbs: false, warningsAcknowledged: [],
      snackRule: null, snackContext: {},
      fatProtein: sangakFatProtein(), fatProteinExtraUnits: 0,
      duplicateReason: "دلیل قبلی",
    };
    const first = await localApi.addEntry({
      kind: "meal", status: "injected",
      occurredAt: new Date(t0).toISOString(), payload: base,
      clientMutationId: "stale-reason-1",
    });
    const second = await localApi.addEntry({
      kind: "meal", status: "injected",
      occurredAt: new Date(t0 + 5 * 3600000).toISOString(), payload: base,
      clientMutationId: "stale-reason-2",
    });
    expect(first.ok).toBe(true); expect(second.ok).toBe(true);
    const movedStale = await localApi.updateEntry({
      id: second.id as number, status: "injected", payload: base,
      occurredAt: new Date(t0 + 3600000).toISOString(),
      clientMutationId: "stale-reason-move",
    });
    expect(movedStale.ok).toBe(false);
    expect((movedStale as { code?: string }).code).toBe("duplicate_rapid");
    const movedFresh = await localApi.updateEntry({
      id: second.id as number, status: "injected",
      payload: { ...base, duplicateReason: "ساعت واقعی همین بود" },
      occurredAt: new Date(t0 + 3600000).toISOString(),
      clientMutationId: "stale-reason-move-fresh",
    });
    expect(movedFresh.ok).toBe(true);
  });

  test("import refuses second same-day basal without a reason", async () => {
    await configure();
    const at = new Date(Date.now() - 3600000).toISOString();
    const res = await localApi.importBackup({
      pin: TEST_PIN,
      entries: [
        { kind: "basal", status: "done", occurredAt: at,
          payload: { units: 10 }, clientMutationId: "import-basal-1" },
        { kind: "basal", status: "done", occurredAt: at,
          payload: { units: 10 }, clientMutationId: "import-basal-2" },
      ],
    });
    expect(res.imported).toBe(1);
    expect(res.skipped).toBe(1);
  });

  test("note edit of old snack keeps snapshot after settings change", async () => {
    const s0 = await configure();
    const payload = {
      meal: "snack", glucose: 132, foodUnits: 1, coefficient: 1,
      correctionCoefficient: 1, threshold: 150, correctionDivisor: 100,
      hypoThreshold: 70, ketoneThreshold: 250, roundingStep: 1,
      finalUnits: 1, actualUnits: 1,
      items: [{ foodId: "sangak", factor: 1, foodUnits: 1, name: "نان سنگک" }],
      hasUnknownCarbs: false, warningsAcknowledged: [],
      snackRule: { outcome: "normal", settings: s0.snackRule, learning: null },
      snackContext: { manualLastRapid: {
        units: 1, atIso: "2026-12-20T07:30:00.000Z",
      } },
      fatProtein: sangakFatProtein(), fatProteinExtraUnits: 0,
    };
    const added = await localApi.addEntry({
      kind: "meal", status: "injected",
      occurredAt: "2026-12-20T13:30:00.000Z",
      payload, clientMutationId: "old-snack-1",
    });
    expect(added.message).toBe("ثبت شد.");
    const changed = {
      ...s0, coefficients: { breakfast: 2, lunch: 2, dinner: 2, snack: 2 },
      snackRule: { ...(s0.snackRule as Record<string, unknown>), insulinDurationHours: 5 },
    };
    const saved = await localApi.updateSettings({
      settings: changed, pin: TEST_PIN, reason: "دستور تازه پزشک",
      doctorConfirmed: true,
      expectedSettingsUpdatedAt: s0.settingsUpdatedAt as string,
    });
    expect(saved.ok).toBe(true);
    const edited = await localApi.updateEntry({
      id: added.id as number, status: "injected",
      payload: { ...payload, note: "یادداشت تازه" },
      clientMutationId: "old-snack-note",
    });
    expect(edited.ok).toBe(true);
    const doctored = await localApi.updateEntry({
      id: added.id as number, status: "injected",
      payload: { ...payload,
        snackRule: { ...payload.snackRule,
          settings: { ...(s0.snackRule as Record<string, unknown>), insulinDurationHours: 9 } } },
      clientMutationId: "old-snack-doctored",
    });
    expect(doctored.ok).toBe(false);
  });

  test("stripping snackRule cannot confirm blocked meal as zero injection", async () => {
    await configure();
    const payload = {
      meal: "snack", glucose: 132, foodUnits: 1, coefficient: 1,
      correctionCoefficient: 1, threshold: 150, correctionDivisor: 100,
      hypoThreshold: 70, ketoneThreshold: 250, roundingStep: 1,
      finalUnits: 0, formulaUnits: 1, actualUnits: null,
      items: [{ foodId: "sangak", factor: 1, foodUnits: 1, name: "نان سنگک" }],
      hasUnknownCarbs: false, warningsAcknowledged: [],
      snackRule: {
        outcome: "ask", reasonFa: "بیمار است",
        settings: (await localApi.getState({})).settings.snackRule,
        learning: null,
      },
      snackContext: { illness: true }, snackOverride: null,
      fatProtein: sangakFatProtein(), fatProteinExtraUnits: 0,
    };
    const pending = await localApi.addEntry({
      kind: "meal", status: "pending",
      occurredAt: new Date().toISOString(), payload,
      clientMutationId: "strip-pending-1",
    });
    expect(pending.ok).toBe(true);
    const stripped = { ...payload, snackRule: null,
      finalUnits: 0, actualUnits: 0 };
    const res = await localApi.updateEntry({
      id: pending.id as number, status: "injected", payload: stripped,
      clientMutationId: "strip-confirm-1",
    });
    expect(res.ok).toBe(false);
  });
});

describe("Pedram analysis request (1.8.8)", () => {
  test("local offline mode honestly requires family server connection", async () => {
    const res = await localApi.analyzePatterns();
    expect(res.ok).toBe(false);
    expect(res.message).toContain("سرور خانواده");
    expect(res.message).toContain("جفت‌سازی");
  });
});

describe("snack flow states (1.8.9)", () => {
  async function snackPayload(over: Record<string, unknown>) {
    return {
      meal: "snack", glucose: 190, foodUnits: 1, coefficient: 1,
      correctionCoefficient: 1, threshold: 150, correctionDivisor: 100,
      hypoThreshold: 70, ketoneThreshold: 250, roundingStep: 1,
      finalUnits: 2, formulaUnits: 2, actualUnits: 2,
      items: [{ foodId: "sangak", factor: 1, foodUnits: 1, name: "نان سنگک" }],
      hasUnknownCarbs: false, warningsAcknowledged: [],
      snackRule: {
        outcome: "normal", reasonFa: "قند بالاست",
        settings: (await localApi.getState({})).settings.snackRule,
        learning: null,
      },
      snackContext: {}, snackOverride: null,
      fatProtein: sangakFatProtein(), fatProteinExtraUnits: 0,
      ...over,
    };
  }

  test("carb snack from a 51-minute-old reading needs PIN + reason", async () => {
    await configure();
    const now = Date.now();
    const payload = await snackPayload({
      glucoseMeasuredAt: new Date(now - 51 * 60000).toISOString(),
      glucoseAgeMinutes: 51,
      staleGlucoseOverrideReason: "دستگاه قند در دسترس نبود",
    });
    const occurredAt = new Date(now).toISOString();
    const noPin = await localApi.addEntry({
      kind: "meal", status: "injected", occurredAt, payload,
      clientMutationId: "stale-nopin-1",
    });
    expect(noPin.ok).toBe(false);
    expect(noPin.message).toContain("رمز مدیر");
    const wrongPin = await localApi.addEntry({
      kind: "meal", status: "injected", occurredAt, payload,
      managerPin: "999999", clientMutationId: "stale-wrongpin-1",
    });
    expect(wrongPin.ok).toBe(false);
    const noReason = await localApi.addEntry({
      kind: "meal", status: "injected", occurredAt,
      payload: { ...payload, staleGlucoseOverrideReason: null },
      managerPin: TEST_PIN, clientMutationId: "stale-noreason-1",
    });
    expect(noReason.ok).toBe(false);
    expect(noReason.message).toContain("قند تازه بگیر");
    const withPin = await localApi.addEntry({
      kind: "meal", status: "injected", occurredAt, payload,
      managerPin: TEST_PIN, clientMutationId: "stale-pin-1",
    });
    expect(withPin.ok).toBe(true);
    const state = await localApi.getState({});
    const entry = state.entries.find((e) => e.id === withPin.id);
    const auth = entry?.payload.staleGlucoseOverrideAuth as
      { verifiedActor?: string } | undefined;
    expect(auth?.verifiedActor).toContain("رمز مدیر");
    expect(JSON.stringify(entry?.payload)).not.toContain(TEST_PIN);
  });

  test("zero-carb snack: fresh 190 gets correction (B6)", async () => {
    await configure();
    const now = Date.now();
    const payload = await snackPayload({
      foodUnits: 0, finalUnits: 1, formulaUnits: 1, actualUnits: 1,
      items: [{ foodId: "chicken", factor: 1, foodUnits: 0, name: "مرغ پخته" }],
      glucoseMeasuredAt: new Date(now - 10 * 60000).toISOString(),
      glucoseAgeMinutes: 10, staleGlucoseOverrideReason: null,
      snackRule: {
        outcome: "normal", reasonFa: "قند تازه بالاست؛ اصلاحی لازم است",
        settings: (await localApi.getState({})).settings.snackRule,
        learning: null,
      },
      fatProtein: {
        ...summarizeFatProtein([{
          factor: 1, fatPerReferenceG: 6, proteinPerReferenceG: 38,
          tipDone: false, tipFatReduction: 0.4, tipProteinReduction: 0,
        }], DEFAULT_FAT_PROTEIN),
        settings: { ...DEFAULT_FAT_PROTEIN },
      },
    });
    const res = await localApi.addEntry({
      kind: "meal", status: "injected",
      occurredAt: new Date(now).toISOString(), payload,
      clientMutationId: "zero-fresh-1",
    });
    expect(res.ok).toBe(true);
  });

  test("zero-carb snack at exactly the threshold saves without ack", async () => {
    await configure();
    const now = Date.now();
    const payload = await snackPayload({
      glucose: 150, foodUnits: 0, finalUnits: 0, formulaUnits: 0,
      actualUnits: null,
      items: [{ foodId: "chicken", factor: 1, foodUnits: 0, name: "مرغ پخته" }],
      glucoseMeasuredAt: new Date(now - 51 * 60000).toISOString(),
      glucoseAgeMinutes: 51, staleGlucoseOverrideReason: null,
      snackRule: {
        outcome: "no_separate", reasonFa: "خوراکی بدون واحد است",
        settings: (await localApi.getState({})).settings.snackRule,
        learning: null,
      },
      fatProtein: {
        ...summarizeFatProtein([{
          factor: 1, fatPerReferenceG: 6, proteinPerReferenceG: 38,
          tipDone: false, tipFatReduction: 0.4, tipProteinReduction: 0,
        }], DEFAULT_FAT_PROTEIN),
        settings: { ...DEFAULT_FAT_PROTEIN },
      },
    });
    const res = await localApi.addEntry({
      kind: "meal", status: "no_insulin",
      occurredAt: new Date(now).toISOString(), payload,
      clientMutationId: "zero-threshold-1",
    });
    expect(res.ok).toBe(true);
  });
});
