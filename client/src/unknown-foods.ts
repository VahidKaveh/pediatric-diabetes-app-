/* Unknown-carb foods («نامشخص‌ها»): remembered so the same food can be
   re-added, but never counted as zero. They live on the server (shared
   between the parents' phones and included in the backup); a legacy
   phone-local list is migrated up once, without losing any item. */
import { STORAGE_KEYS, migrateLegacyStorageKeys } from "./storage-keys";

export interface UnknownFood {
  clientKey: string;
  name: string;
  eaten: number;
  unitFa: string;
}

export interface LocalUnknownFood {
  name: string;
  eaten: number;
  unitFa: string;
}

const nameKey = (name: string) => name.trim().replace(/\s+/g, " ");

/** Server list wins; local items the server does not have yet stay visible. */
export function mergeUnknownFoods(
  server: UnknownFood[], local: LocalUnknownFood[],
): UnknownFood[] {
  const byName = new Map<string, UnknownFood>();
  for (const u of server) byName.set(nameKey(u.name), u);
  for (const u of local) {
    const key = nameKey(u.name);
    if (key && !byName.has(key)) {
      byName.set(key, { clientKey: `local:${key}`, ...u });
    }
  }
  return [...byName.values()];
}

/** Local items that still need to be sent to the server (migration). */
export function unknownMigrationCandidates(
  server: UnknownFood[], local: LocalUnknownFood[],
): LocalUnknownFood[] {
  const serverNames = new Set(server.map((u) => nameKey(u.name)));
  const seen = new Set<string>();
  return local.filter((u) => {
    const key = nameKey(u.name);
    if (!key || serverNames.has(key) || seen.has(key)) return false;
    if (!(u.eaten > 0) || !u.unitFa) return false;
    seen.add(key);
    return true;
  });
}

export const UNKNOWN_LOCAL_KEY = STORAGE_KEYS.unknownFoods;

export function loadLocalUnknowns(): LocalUnknownFood[] {
  migrateLegacyStorageKeys();
  try {
    const raw = JSON.parse(
      localStorage.getItem(UNKNOWN_LOCAL_KEY) ?? "[]") as LocalUnknownFood[];
    if (!Array.isArray(raw)) return [];
    return raw.filter((u) => u && typeof u.name === "string"
      && typeof u.eaten === "number" && typeof u.unitFa === "string");
  } catch { return []; }
}

export function saveLocalUnknowns(list: LocalUnknownFood[]): void {
  try { localStorage.setItem(UNKNOWN_LOCAL_KEY, JSON.stringify(list)); }
  catch { /* private mode: server copy is the source of truth */ }
}
