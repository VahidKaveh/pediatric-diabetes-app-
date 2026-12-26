import { describe, expect, test } from "bun:test";
import {
  mergeUnknownFoods, unknownMigrationCandidates, type UnknownFood,
} from "./unknown-foods";

const server: UnknownFood[] = [
  { clientKey: "k1", name: "بیسکویت فلان", eaten: 2, unitFa: "عدد" },
];

describe("unknown foods server/local merge", () => {
  test("server copy wins, local-only items stay visible", () => {
    const merged = mergeUnknownFoods(server, [
      { name: "بیسکویت فلان", eaten: 5, unitFa: "عدد" },
      { name: "شیر فلان", eaten: 1, unitFa: "لیوان" },
    ]);
    expect(merged.length).toBe(2);
    expect(merged.find((u) => u.name === "بیسکویت فلان")?.eaten).toBe(2);
    expect(merged.find((u) => u.name === "شیر فلان")?.clientKey)
      .toBe("local:شیر فلان");
  });

  test("migration sends only what the server lacks, once each", () => {
    const candidates = unknownMigrationCandidates(server, [
      { name: "بیسکویت فلان", eaten: 2, unitFa: "عدد" },
      { name: "شیر فلان", eaten: 1, unitFa: "لیوان" },
      { name: "شیر فلان", eaten: 1, unitFa: "لیوان" },
      { name: "  ", eaten: 1, unitFa: "عدد" },
      { name: "خراب", eaten: 0, unitFa: "عدد" },
    ]);
    expect(candidates).toEqual([{ name: "شیر فلان", eaten: 1, unitFa: "لیوان" }]);
  });

  test("empty server + empty local stays empty", () => {
    expect(mergeUnknownFoods([], [])).toEqual([]);
    expect(unknownMigrationCandidates([], [])).toEqual([]);
  });
});
