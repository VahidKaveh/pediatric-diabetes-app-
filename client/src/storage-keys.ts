/* Neutral browser-storage keys + one-time migration from the legacy
 * name-bearing keys.
 *
 * Earlier builds stored phone-local data under keys prefixed with the
 * child's name. Those keys must not survive in the source or the clean
 * source package, but the data already on the family's phones (offline
 * queue, local log, API config, hypo session, meal draft…) must not be
 * lost either. So migration never names the legacy prefix: it scans the
 * storage for keys ending in the known legacy suffixes, validates the
 * value shape, and moves each one to its neutral key.
 *
 * Safety rules:
 * - A value already stored under the neutral key always wins; the legacy
 *   copy is left untouched (never overwritten, never silently deleted)
 *   except for the offline queue, whose entries are merged and deduped
 *   so an unsynced write can never be stranded.
 * - Only single-word prefixes are considered, and generic suffixes
 *   (api-endpoint / api-token) additionally require a plausible value
 *   (an https URL, and a token only alongside its endpoint), so another
 *   app's keys on a shared origin are not touched.
 * - Any storage failure (private mode, quota) leaves the legacy data
 *   where it is; migration is best-effort and idempotent. */

export const STORAGE_KEYS = {
  queue: "diabetes-app-queue",
  cache: "diabetes-app-cache",
  fontScales: "diabetes-app-font-scales",
  hypoSession: "diabetes-app-hypo-session",
  alarmSnooze: "diabetes-app-alarm-snooze",
  mealDraft: "diabetes-app-meal-draft",
  localDb: "diabetes-app-local-db-v1",
  apiEndpoint: "diabetes-app-api-endpoint",
  apiToken: "diabetes-app-api-token",
  unknownFoods: "diabetes-app-unknown-foods",
  syncStatus: "diabetes-app-sync-status",
  appearanceSeen: "diabetes-app-appearance-seen",
  deviceName: "diabetes-app-device-name",
  analysisSeen: "diabetes-app-analysis-seen",
  settingsDraft: "diabetes-app-settings-draft",
} as const;

/** Backup-file identifier; restore also accepts the legacy form. */
export const BACKUP_APP_ID = "diabetes-app";

/** True for a backup `app` field from this app, current or legacy. */
export function isBackupAppId(value: unknown): boolean {
  return value === BACKUP_APP_ID
    || (typeof value === "string" && /^[a-z]+-diabetes$/.test(value));
}

export interface StorageLike {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
  key(index: number): string | null;
  readonly length: number;
}

type Shape = "json-array" | "json-object" | "https-url" | "token" | "number";

interface LegacyRule {
  suffix: string;
  target: string | null; // null: obsolete key, remove only
  shape: Shape;
  mergeQueue?: boolean;
}

const LOCAL_RULES: LegacyRule[] = [
  { suffix: "-diabetes-queue", target: STORAGE_KEYS.queue, shape: "json-array", mergeQueue: true },
  { suffix: "-diabetes-cache", target: STORAGE_KEYS.cache, shape: "json-object" },
  { suffix: "-font-scales", target: STORAGE_KEYS.fontScales, shape: "json-object" },
  { suffix: "-hypo-session", target: STORAGE_KEYS.hypoSession, shape: "json-object" },
  { suffix: "-hypo-timer-end", target: null, shape: "number" },
  { suffix: "-alarm-snooze", target: STORAGE_KEYS.alarmSnooze, shape: "json-object" },
  { suffix: "-local-db-v1", target: STORAGE_KEYS.localDb, shape: "json-object" },
  { suffix: "-api-endpoint", target: STORAGE_KEYS.apiEndpoint, shape: "https-url" },
  { suffix: "-api-token", target: STORAGE_KEYS.apiToken, shape: "token" },
  { suffix: "-unknown-foods", target: STORAGE_KEYS.unknownFoods, shape: "json-array" },
];

const SESSION_RULES: LegacyRule[] = [
  { suffix: "-meal-draft", target: STORAGE_KEYS.mealDraft, shape: "json-object" },
];

function shapeOk(shape: Shape, value: string): boolean {
  try {
    switch (shape) {
      case "json-array": return Array.isArray(JSON.parse(value));
      case "json-object": {
        const parsed: unknown = JSON.parse(value);
        return typeof parsed === "object" && parsed !== null && !Array.isArray(parsed);
      }
      case "https-url": {
        const url = new URL(value.trim());
        return url.protocol === "https:"
          || (url.protocol === "http:"
            && (url.hostname === "localhost" || url.hostname === "127.0.0.1"));
      }
      case "token": return value.trim().length > 0 && !/\s/.test(value.trim());
      case "number": return value.trim() !== "" && Number.isFinite(Number(value));
    }
  } catch { return false; }
}

/** Legacy keys were "<single-word>-<suffix>"; the neutral keys and any
 *  multi-word key are never migration candidates. */
function legacyPrefix(key: string, suffix: string): string | null {
  if (!key.endsWith(suffix)) return null;
  const prefix = key.slice(0, -suffix.length);
  return /^[a-z]+$/.test(prefix) ? prefix : null;
}

function allKeys(storage: StorageLike): string[] {
  const keys: string[] = [];
  for (let i = 0; i < storage.length; i++) {
    const key = storage.key(i);
    if (key) keys.push(key);
  }
  return keys;
}

/** Merge two offline queues, deduped by clientMutationId (falling back
 *  to the serialized write), neutral-key entries first. */
function mergedQueue(current: string, legacy: string): string | null {
  try {
    const a = JSON.parse(current) as unknown[];
    const b = JSON.parse(legacy) as unknown[];
    if (!Array.isArray(a) || !Array.isArray(b)) return null;
    const seen = new Set<string>();
    const out: unknown[] = [];
    for (const item of [...a, ...b]) {
      const id = (item as { args?: { clientMutationId?: unknown } } | null)
        ?.args?.clientMutationId;
      const dedupe = typeof id === "string" ? `id:${id}` : `raw:${JSON.stringify(item)}`;
      if (seen.has(dedupe)) continue;
      seen.add(dedupe);
      out.push(item);
    }
    return JSON.stringify(out);
  } catch { return null; }
}

function migrateStorage(storage: StorageLike, rules: LegacyRule[]): void {
  const keys = allKeys(storage);
  // A legacy API token is only trusted next to its own endpoint key with
  // the same prefix; a lone "<word>-api-token" may belong to another app.
  const endpointPrefixes = new Set(
    keys.map((k) => legacyPrefix(k, "-api-endpoint")).filter(Boolean),
  );
  for (const rule of rules) {
    for (const key of keys) {
      if (key === rule.target) continue;
      const prefix = legacyPrefix(key, rule.suffix);
      if (!prefix) continue;
      if (rule.shape === "token" && !endpointPrefixes.has(prefix)) continue;
      const value = storage.getItem(key);
      if (value === null || !shapeOk(rule.shape, value)) continue;
      if (rule.target === null) {
        storage.removeItem(key);
        continue;
      }
      const current = storage.getItem(rule.target);
      if (current === null) {
        storage.setItem(rule.target, value);
        storage.removeItem(key);
      } else if (rule.mergeQueue) {
        const merged = mergedQueue(current, value);
        if (merged !== null) {
          storage.setItem(rule.target, merged);
          storage.removeItem(key);
        }
      }
      // Otherwise the neutral value wins and the legacy copy is left
      // untouched rather than deleted unseen.
    }
  }
}

/* Idempotent and cheap (a scan of the handful of stored keys), so
 * callers may run it before every read; that also picks up a legacy key
 * written by an older build in the same session. Storages may be
 * injected by tests; by default the real ones. */
export function migrateLegacyStorageKeys(
  local?: StorageLike | null,
  session?: StorageLike | null,
): void {
  if (local === undefined && session === undefined) {
    try { local = window.localStorage; } catch {
      local = (globalThis as { localStorage?: StorageLike }).localStorage ?? null;
    }
    try { session = window.sessionStorage; } catch {
      session = (globalThis as { sessionStorage?: StorageLike }).sessionStorage ?? null;
    }
  }
  try { if (local) migrateStorage(local, LOCAL_RULES); } catch { /* keep legacy data */ }
  try { if (session) migrateStorage(session, SESSION_RULES); } catch { /* keep legacy data */ }
}
