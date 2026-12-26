/* Log/report pagination merge.
   The first page (freshest state) always wins over older loaded pages:
   an entry that was edited or deleted after "load older history" must
   never reappear in its stale form, and the same record must never show
   twice — neither by id nor by its offline-queue mutation key. */

export interface PageEntry {
  id: number;
  clientMutationId: string | null;
  occurredAt: string;
  deletedAt: string | null;
  updatedAt: string;
}

/**
 * Merge the fresh first page with previously loaded older pages.
 * First-page rows win on id and on clientMutationId; result is sorted
 * newest first (occurredAt desc, then id desc for same-moment rows,
 * matching the server page order).
 */
export function mergeServerEntries<T extends PageEntry>(
  firstPage: T[], olderPages: T[],
): T[] {
  const byId = new Map<number, T>();
  const seenMutationIds = new Set<string>();
  for (const e of firstPage) {
    if (!byId.has(e.id)) byId.set(e.id, e);
    if (e.clientMutationId) seenMutationIds.add(e.clientMutationId);
  }
  for (const e of olderPages) {
    if (byId.has(e.id)) continue; // fresh copy already present
    if (e.clientMutationId && seenMutationIds.has(e.clientMutationId)) continue;
    byId.set(e.id, e);
    if (e.clientMutationId) seenMutationIds.add(e.clientMutationId);
  }
  return [...byId.values()].sort((a, b) => {
    const byTime = b.occurredAt.localeCompare(a.occurredAt);
    return byTime !== 0 ? byTime : b.id - a.id;
  });
}

/**
 * A fingerprint of the fresh first page. When it changes (an entry was
 * added, edited or deleted, or the total moved), older loaded pages are
 * stale and must be dropped and re-fetched, not merged.
 */
export function firstPageSignature(
  entries: PageEntry[], totalEntries: number,
): string {
  return `${totalEntries}|${entries
    .map((e) => `${e.id}:${e.updatedAt}:${e.deletedAt ?? ""}:${e.occurredAt}`)
    .join(",")}`;
}

export function shouldResetOlderPages(
  previousSignature: string | null, nextSignature: string, olderCount: number,
): boolean {
  return olderCount > 0
    && previousSignature !== null
    && previousSignature !== nextSignature;
}

/** Next server offset after a page, and whether more can be fetched. */
export function nextPageOffset(currentOffset: number, pageLength: number): number {
  return currentOffset + pageLength;
}

export function hasMorePages(
  uniqueLoaded: number, nextOffset: number, totalEntries: number,
): boolean {
  return uniqueLoaded < totalEntries && nextOffset < totalEntries;
}
