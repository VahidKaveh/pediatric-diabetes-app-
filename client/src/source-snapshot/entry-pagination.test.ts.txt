import { describe, expect, test } from "bun:test";
import {
  firstPageSignature, hasMorePages, mergeServerEntries, nextPageOffset,
  shouldResetOlderPages, type PageEntry,
} from "./entry-pagination";

function entry(id: number, over: Partial<PageEntry> = {}): PageEntry {
  return {
    id,
    clientMutationId: `m-${id}`,
    occurredAt: new Date(Date.UTC(2026, 11, 25) - id * 3600000).toISOString(),
    deletedAt: null,
    updatedAt: "2026-12-25T00:00:00.000Z",
    ...over,
  };
}

describe("log pagination over 1000 entries", () => {
  test("first page + older page merge unique and sorted", () => {
    const all = Array.from({ length: 1500 }, (_, i) => entry(i + 1));
    const firstPage = all.slice(0, 1000);
    const older = all.slice(1000);
    const merged = mergeServerEntries(firstPage, older);
    expect(merged.length).toBe(1500);
    expect(new Set(merged.map((e) => e.id)).size).toBe(1500);
    for (let i = 1; i < merged.length; i++) {
      expect((merged[i - 1] as PageEntry).occurredAt
        >= (merged[i] as PageEntry).occurredAt).toBe(true);
    }
    expect(hasMorePages(merged.length, nextPageOffset(1000, 500), 1500)).toBe(false);
    expect(hasMorePages(1000, 1000, 1500)).toBe(true);
  });

  test("overlap between pages never duplicates (id or mutation key)", () => {
    const firstPage = [entry(1), entry(2), entry(3)];
    // Page fetched with a shifted offset: repeats 3, and carries the same
    // mutation key as entry 2 under a different id (queue resend).
    const older = [entry(3), entry(99, { clientMutationId: "m-2" }), entry(4)];
    const merged = mergeServerEntries(firstPage, older);
    expect(merged.map((e) => e.id)).toEqual([1, 2, 3, 4]);
  });

  test("edit after loadMore: fresh copy wins over the stale older page", () => {
    const stale = entry(1200, { updatedAt: "2026-12-20T00:00:00.000Z" });
    const edited = entry(1200, {
      updatedAt: "2026-12-25T10:00:00.000Z",
      occurredAt: "2026-12-25T09:00:00.000Z",
    });
    const merged = mergeServerEntries([entry(1), edited], [stale]);
    expect(merged.filter((e) => e.id === 1200).length).toBe(1);
    expect(merged.find((e) => e.id === 1200)?.updatedAt)
      .toBe("2026-12-25T10:00:00.000Z");
  });

  test("delete after loadMore: signature change forces older pages to reset", () => {
    const firstPage = Array.from({ length: 1000 }, (_, i) => entry(i + 1));
    const before = firstPageSignature(firstPage, 1500);
    // Same page refetched unchanged: keep the older pages.
    expect(shouldResetOlderPages(before, firstPageSignature(firstPage, 1500), 500))
      .toBe(false);
    // An older entry was deleted on the other phone: total moved.
    expect(shouldResetOlderPages(before, firstPageSignature(firstPage, 1499), 500))
      .toBe(true);
    // A first-page entry was edited: updatedAt moved.
    const editedPage = firstPage.map((e) => (e.id === 5
      ? { ...e, updatedAt: "2026-12-25T11:00:00.000Z" } : e));
    expect(shouldResetOlderPages(before, firstPageSignature(editedPage, 1500), 500))
      .toBe(true);
    // Nothing loaded yet: nothing to reset.
    expect(shouldResetOlderPages(before, firstPageSignature(editedPage, 1500), 0))
      .toBe(false);
    expect(shouldResetOlderPages(null, before, 500)).toBe(false);
  });

  test("offset advances by fetched page size even when rows dedupe away", () => {
    expect(nextPageOffset(1000, 1000)).toBe(2000);
    // Unique count can lag the offset after overlap; fetching stops at total.
    expect(hasMorePages(1400, 1500, 1500)).toBe(false);
    expect(hasMorePages(1400, 1200, 1500)).toBe(true);
  });
});
