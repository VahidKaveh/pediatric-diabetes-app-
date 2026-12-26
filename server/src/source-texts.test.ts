import { describe, expect, test } from "bun:test";
import { scrubFamilyIdentifiers, sourcePackageFiles } from "./source-texts";

describe("exported source-texts stub", () => {
  test("identity scrub and empty package", () => {
    expect(scrubFamilyIdentifiers("x")).toBe("x");
    expect(sourcePackageFiles()).toEqual([]);
  });
});
