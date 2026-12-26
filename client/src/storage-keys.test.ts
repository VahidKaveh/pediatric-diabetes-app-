import { describe, expect, test } from "bun:test";
import {
  STORAGE_KEYS, isBackupAppId, migrateLegacyStorageKeys, type StorageLike,
} from "./storage-keys";

/* Legacy keys are simulated with a neutral stand-in prefix: migration
   matches on suffix + value shape, never on the old name itself. */
const L = "legacyname";

function fakeStorage(initial: Record<string, string>): StorageLike & { map: Map<string, string> } {
  const map = new Map(Object.entries(initial));
  return {
    map,
    getItem: (k) => map.get(k) ?? null,
    setItem: (k, v) => { map.set(k, v); },
    removeItem: (k) => { map.delete(k); },
    key: (i) => [...map.keys()][i] ?? null,
    get length() { return map.size; },
  };
}

describe("neutral storage keys + legacy migration", () => {
  test("every legacy key moves to its neutral key, data intact", () => {
    const local = fakeStorage({
      [`${L}-diabetes-queue`]: JSON.stringify([{ action: "addEntry", args: { clientMutationId: "q1" } }]),
      [`${L}-diabetes-cache`]: JSON.stringify({ access: "family" }),
      [`${L}-font-scales`]: JSON.stringify({ overall: 1.1 }),
      [`${L}-hypo-session`]: JSON.stringify({ startedAt: "2026-12-25T00:00:00Z", readings: [] }),
      [`${L}-alarm-snooze`]: JSON.stringify({ basal: 123 }),
      [`${L}-local-db-v1`]: JSON.stringify({ entries: [], pinHash: "pbkdf2$x" }),
      [`${L}-api-endpoint`]: "https://family.example/actions",
      [`${L}-api-token`]: "tok-123",
      [`${L}-unknown-foods`]: JSON.stringify([{ name: "x", eaten: 1, unitFa: "عدد" }]),
      [`${L}-hypo-timer-end`]: "1735689600000",
    });
    const session = fakeStorage({
      [`${L}-meal-draft`]: JSON.stringify({ at: 1, selected: [], glucoseText: "129" }),
    });
    migrateLegacyStorageKeys(local, session);
    expect(JSON.parse(local.map.get(STORAGE_KEYS.queue) ?? "[]")).toHaveLength(1);
    expect(local.map.get(STORAGE_KEYS.cache)).toContain("family");
    expect(local.map.get(STORAGE_KEYS.fontScales)).toContain("1.1");
    expect(local.map.get(STORAGE_KEYS.hypoSession)).toContain("readings");
    expect(local.map.get(STORAGE_KEYS.alarmSnooze)).toContain("basal");
    expect(local.map.get(STORAGE_KEYS.localDb)).toContain("pbkdf2");
    expect(local.map.get(STORAGE_KEYS.apiEndpoint)).toBe("https://family.example/actions");
    expect(local.map.get(STORAGE_KEYS.apiToken)).toBe("tok-123");
    expect(local.map.get(STORAGE_KEYS.unknownFoods)).toContain("عدد");
    expect(session.map.get(STORAGE_KEYS.mealDraft)).toContain("129");
    // No legacy-prefixed key survives, including the obsolete timer key.
    for (const key of [...local.map.keys(), ...session.map.keys()]) {
      expect(key.startsWith(`${L}-`)).toBe(false);
    }
    // Idempotent: a second run changes nothing.
    const before = JSON.stringify([...local.map.entries()].sort());
    migrateLegacyStorageKeys(local, session);
    expect(JSON.stringify([...local.map.entries()].sort())).toBe(before);
  });

  test("neutral value wins; legacy copy is not deleted unseen", () => {
    const local = fakeStorage({
      [STORAGE_KEYS.localDb]: JSON.stringify({ entries: [{ id: 2 }] }),
      [`${L}-local-db-v1`]: JSON.stringify({ entries: [{ id: 1 }] }),
      [STORAGE_KEYS.mealDraft]: JSON.stringify({ at: 2 }),
    });
    migrateLegacyStorageKeys(local, fakeStorage({
      [`${L}-meal-draft`]: JSON.stringify({ at: 1 }),
    }));
    expect(local.map.get(STORAGE_KEYS.localDb)).toContain('"id":2');
    expect(local.map.get(`${L}-local-db-v1`)).toContain('"id":1');
  });

  test("offline queues merge and dedupe by clientMutationId", () => {
    const local = fakeStorage({
      [STORAGE_KEYS.queue]: JSON.stringify([
        { action: "addEntry", args: { clientMutationId: "a" } },
      ]),
      [`${L}-diabetes-queue`]: JSON.stringify([
        { action: "addEntry", args: { clientMutationId: "a" } },
        { action: "addEntry", args: { clientMutationId: "b" } },
      ]),
    });
    migrateLegacyStorageKeys(local, null);
    const merged = JSON.parse(local.map.get(STORAGE_KEYS.queue) ?? "[]") as
      { args: { clientMutationId: string } }[];
    expect(merged.map((q) => q.args.clientMutationId)).toEqual(["a", "b"]);
    expect(local.map.has(`${L}-diabetes-queue`)).toBe(false);
  });

  test("unrelated or malformed keys are left alone", () => {
    const local = fakeStorage({
      "other-app-settings": JSON.stringify({ theme: "dark" }),
      "someone-api-token": "not-ours", // lone token, no matching endpoint
      [`${L}-api-endpoint`]: "not a url",
      [`${L}-diabetes-cache`]: "not json",
      "multi-word-prefix-font-scales": JSON.stringify({ overall: 1 }),
    });
    migrateLegacyStorageKeys(local, null);
    expect(local.map.get("other-app-settings")).toContain("dark");
    expect(local.map.get("someone-api-token")).toBe("not-ours");
    expect(local.map.has(STORAGE_KEYS.apiToken)).toBe(false);
    expect(local.map.has(STORAGE_KEYS.apiEndpoint)).toBe(false);
    expect(local.map.has(STORAGE_KEYS.cache)).toBe(false);
    expect(local.map.has(STORAGE_KEYS.fontScales)).toBe(false);
  });

  test("backup app id accepts current and legacy, rejects others", () => {
    expect(isBackupAppId("diabetes-app")).toBe(true);
    expect(isBackupAppId(`${L}-diabetes`)).toBe(true);
    expect(isBackupAppId("other-app")).toBe(false);
    expect(isBackupAppId(undefined)).toBe(false);
    expect(isBackupAppId(42)).toBe(false);
  });
});
