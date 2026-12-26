import { describe, expect, test } from "bun:test";
import { scrubFamilyIdentifiers } from "./source-texts";

/* M9: the scrub must be a real control, including in the exported
   package where this very file has been scrubbed. Names are assembled
   from parts here too, so the test file itself stays clean. */
const child = ["moh", "ammad"].join("");
const mother = ["Ne", "da"].join("");
const manager = ["Va", "hab"].join("");
const faChild = "\u0645\u062d\u0645\u062f";
const faMother = "\u0646\u062f\u0627";
const faManager = "\u0648\u0647\u0627\u0628";

describe("scrubFamilyIdentifiers", () => {
  test("package id, names and slug become neutral", () => {
    const input = [
      `ir.family.${child}.diabetes`,
      `${child}-diabetes-1.3.0.apk`,
      mother, manager, "p-dybt-" + "app",
      faChild, faMother, faManager,
    ].join(" ");
    const out = scrubFamilyIdentifiers(input);
    expect(out).not.toContain(child);
    expect(out).not.toContain(mother);
    expect(out).not.toContain(manager);
    expect(out).not.toContain(faChild);
    expect(out).not.toContain(faManager);
    expect(out).toContain("ir.example.diabetesapp");
  });
  test("Persian words containing a name as substring survive", () => {
    // «ندارد» contains the mother's name letters but is a common word.
    const word = "\u0646\u062f\u0627\u0631\u062f";
    expect(scrubFamilyIdentifiers(word)).toBe(word);
  });
  test("neutral text is unchanged", () => {
    const text = "diabetes-app ir.example.diabetesapp";
    expect(scrubFamilyIdentifiers(text)).toBe(text);
  });
});
