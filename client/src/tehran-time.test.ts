import { describe, expect, test } from "bun:test";
import {
  entryTimeError, isoToTehranWall, resolveEntryIso, tehranDayKeyOf,
  tehranParts, tehranWallToIso,
} from "./tehran-time";

describe("Tehran wall time conversion", () => {
  test("midnight boundary: Tehran is UTC+03:30 whatever the phone timezone", () => {
    // 23:45 Tehran on Dec 25 is 20:15 UTC the same day.
    expect(tehranWallToIso("2026-12-25T23:45")).toBe("2026-12-25T20:15:00.000Z");
    // 00:15 Tehran on Dec 26 is still Dec 25 in UTC.
    expect(tehranWallToIso("2026-12-26T00:15")).toBe("2026-12-25T20:45:00.000Z");
    expect(tehranWallToIso("2026-12-26T00:00")).toBe("2026-12-25T20:30:00.000Z");
  });

  test("round trip wall -> instant -> wall", () => {
    for (const wall of ["2026-12-25T11:00", "2026-01-01T00:30", "2026-06-15T23:59"]) {
      const iso = tehranWallToIso(wall);
      expect(iso).not.toBeNull();
      expect(isoToTehranWall(iso as string)).toBe(wall);
    }
  });

  test("invalid calendar dates are refused, never rolled over", () => {
    expect(tehranWallToIso("2026-02-30T10:00")).toBeNull();
    expect(tehranWallToIso("2026-02-29T10:00")).toBeNull(); // 2026 is not a leap year
    expect(tehranWallToIso("2024-02-29T10:00")).not.toBeNull(); // 2024 is
    expect(tehranWallToIso("2026-13-01T10:00")).toBeNull();
    expect(tehranWallToIso("2026-00-10T10:00")).toBeNull();
    expect(tehranWallToIso("2026-04-31T10:00")).toBeNull();
    expect(tehranWallToIso("2026-12-00T10:00")).toBeNull();
  });

  test("invalid clock times are refused", () => {
    expect(tehranWallToIso("2026-12-25T24:00")).toBeNull();
    expect(tehranWallToIso("2026-12-25T25:30")).toBeNull();
    expect(tehranWallToIso("2026-12-25T10:60")).toBeNull();
    expect(tehranWallToIso("2026-12-25T10:00:60")).toBeNull();
    expect(tehranWallToIso("2026-12-25")).toBeNull();
    expect(tehranWallToIso("")).toBeNull();
    expect(tehranWallToIso("دیروز ساعت ده")).toBeNull();
  });

  test("manual entry never falls back silently to now", () => {
    expect(resolveEntryIso(true, "2026-02-30T10:00")).toBeNull();
    expect(resolveEntryIso(true, "")).toBeNull();
    expect(resolveEntryIso(true, "2026-12-25T11:00")).toBe("2026-12-25T07:30:00.000Z");
    const auto = resolveEntryIso(false, "2026-02-30T10:00");
    expect(auto).not.toBeNull();
    expect(Math.abs(new Date(auto as string).getTime() - Date.now())).toBeLessThan(5000);
  });

  test("entryTimeError speaks plain Persian and catches the future", () => {
    const now = new Date("2026-12-25T12:00:00.000Z").getTime(); // 15:30 Tehran
    expect(entryTimeError(false, "", now)).toBeNull();
    expect(entryTimeError(true, "", now)).toContain("کامل وارد کن");
    expect(entryTimeError(true, "2026-02-30T10:00", now)).toContain("درست نیست");
    expect(entryTimeError(true, "2026-12-25T24:00", now)).toContain("درست نیست");
    expect(entryTimeError(true, "2026-12-25T16:00", now)).toContain("آینده");
    expect(entryTimeError(true, "2026-12-25T15:30", now)).toBeNull();
    expect(entryTimeError(true, "2026-12-25T11:00", now)).toBeNull();
  });

  test("day key and parts follow Tehran, not the device", () => {
    expect(tehranDayKeyOf(new Date("2026-12-25T20:45:00.000Z"))).toBe("2026-12-26");
    expect(tehranDayKeyOf(new Date("2026-12-25T20:15:00.000Z"))).toBe("2026-12-25");
    const p = tehranParts(new Date("2026-12-25T20:45:00.000Z"));
    expect([p.year, p.month, p.day, p.hour, p.minute]).toEqual([2026, 12, 26, 0, 15]);
  });
});

describe("invalid instants are safe", () => {
  test("tehranDayKeyOf returns empty string instead of throwing", () => {
    expect(tehranDayKeyOf(new Date("not-a-date"))).toBe("");
    expect(tehranDayKeyOf(new Date("2026-12-25T20:45:00.000Z"))).toBe("2026-12-26");
  });
});
