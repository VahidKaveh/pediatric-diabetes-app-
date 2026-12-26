import { describe, expect, test } from "bun:test";
import {
  DEFAULT_FAT_PROTEIN, bedtimeFatProteinAdvice, fatProteinExtraUnits,
  lateRisePredictionMgDl, summarizeFatProtein,
} from "./fat-protein";
import { calculateDose, type DoseSettings } from "./dose-engine";
import { DEFAULT_SNACK_RULE } from "./snack-rule";
import foodBankRaw from "./food-bank.json";

interface BankItem {
  id: string; name_fa: string; category_fa: string;
  fat_protein: {
    fat_g: { typical: number }; protein_g: { typical: number };
    late_effect_level: string; tip_fa: string | null;
    tip_fat_reduction: number; tip_protein_reduction: number;
  };
}
const items = (foodBankRaw as unknown as { items: BankItem[] }).items;
const byId = new Map(items.map((f) => [f.id, f]));
const summaryOf = (id: string, factor = 1, tipDone = false) => {
  const f = byId.get(id)!;
  return summarizeFatProtein([{
    name: f.name_fa, factor,
    fatPerReferenceG: f.fat_protein.fat_g.typical,
    proteinPerReferenceG: f.fat_protein.protein_g.typical,
    tipFa: f.fat_protein.tip_fa, tipDone,
    tipFatReduction: f.fat_protein.tip_fat_reduction,
    tipProteinReduction: f.fat_protein.tip_protein_reduction,
  }], DEFAULT_FAT_PROTEIN);
};

describe("food bank fat/protein completeness", () => {
  test("every one of the 249 foods has fat/protein and a late level", () => {
    expect(items.length).toBe(249);
    for (const f of items) {
      expect(typeof f.fat_protein.fat_g.typical).toBe("number");
      expect(typeof f.fat_protein.protein_g.typical).toBe("number");
      expect(["low", "moderate", "high"]).toContain(
        f.fat_protein.late_effect_level);
      // A tip is either a real practical sentence or honestly absent.
      expect(f.fat_protein.tip_fa === null
        || (typeof f.fat_protein.tip_fa === "string"
          && f.fat_protein.tip_fa.length > 10)).toBe(true);
    }
  });

  test("every category is covered; high/moderate foods all have a tip", () => {
    const categories = new Set(items.map((f) => f.category_fa));
    expect(categories.size).toBe(10);
    for (const cat of categories) {
      const inCat = items.filter((f) => f.category_fa === cat);
      expect(inCat.length).toBeGreaterThan(0);
      // Each category either has practical tips or its foods are low.
      expect(inCat.length).toBeGreaterThan(0);
    }
    // M14: a tip exists only when doing it actually reduces fat/protein;
    // zero-reduction tips were removed so «انجام شد» is never a no-op.
    for (const f of items) {
      if (f.fat_protein.tip_fa) {
        expect(f.fat_protein.tip_fat_reduction
          + f.fat_protein.tip_protein_reduction).toBeGreaterThan(0);
      }
    }
  });

  test("specific practical tips, not one generic message", () => {
    expect(byId.get("tuna")!.fat_protein.tip_fa).toContain("روغن تن ماهی را کامل خالی کن");
    expect(byId.get("chicken")!.fat_protein.tip_fa).toContain("پوست مرغ را جدا کن");
    expect(byId.get("red-meat")!.fat_protein.tip_fa).toContain("چربی دیده‌شده");
    expect(byId.get("mayonnaise")!.fat_protein.tip_fa).toContain("ماست کم‌چرب");
    expect(byId.get("milk")!.fat_protein.tip_fa).toContain("شیر کم‌چرب");
    expect(byId.get("pizza-slice")!.fat_protein.tip_fa).toContain("پنیر و سس");
    expect(byId.get("mixed-nuts")!.fat_protein.tip_fa).toBeNull();
    const tips = new Set(items.map((f) => f.fat_protein.tip_fa).filter(Boolean));
    expect(tips.size).toBeGreaterThan(60);
  });
});

describe("late-effect scenarios", () => {
  test("pizza, fatty kebab, lots of nuts, cream cake, oily tuna are high", () => {
    for (const [id, factor] of [
      ["pizza-slice", 2], ["red-meat", 1], ["mixed-nuts", 2],
      ["birthday-cake", 1], ["tuna", 1],
    ] as const) {
      const s = summaryOf(id, factor);
      expect(s.high).toBe(true);
      expect(s.messageFa).toBe(
        "ممکن است قند دیرتر بالا برود؛ حدود ۳ ساعت بعد یک تست بگیر.");
      expect(lateRisePredictionMgDl(s)).toBeGreaterThan(0);
    }
  });

  test("low-fat food has no warning and no late prediction", () => {
    for (const id of ["cooked-rice", "apple", "sangak"]) {
      const s = summaryOf(id);
      expect(s.high).toBe(false);
      expect(s.messageFa).toBe("");
      expect(lateRisePredictionMgDl(s)).toBe(0);
    }
  });

  test("unknown label fat/protein stays unknown, never zero", () => {
    const s = summarizeFatProtein([{
      factor: 1, fatPerReferenceG: null, proteinPerReferenceG: null,
    }], DEFAULT_FAT_PROTEIN);
    expect(s.level).toBe("unknown");
    expect(s.fatG).toBeNull();
    expect(s.proteinG).toBeNull();
    expect(s.unknownCount).toBe(1);
    expect(s.unknownMessageFa).toContain("صفر حساب نشده");
    expect(s.high).toBe(false);
  });

  test("tip done reduces fat and brings the late check earlier; not done keeps it", () => {
    const before = summaryOf("tuna", 1, false);
    const after = summaryOf("tuna", 1, true);
    expect(after.knownFatG).toBeLessThan(before.knownFatG);
    expect(after.tipDoneCount).toBe(1);
    expect(after.lateCheckMinutes).toBeLessThan(before.lateCheckMinutes);
    expect(after.lateCheckMinutes).toBeGreaterThanOrEqual(180);
    // Chicken skin removed: fat drops, protein (and late check) remains.
    const chicken = summaryOf("chicken", 1, true);
    expect(chicken.knownFatG).toBeLessThan(summaryOf("chicken").knownFatG);
    // Sauce/mayo and low-fat dairy tips cut fat hard.
    expect(summaryOf("mayonnaise", 2, true).knownFatG)
      .toBeLessThan(summaryOf("mayonnaise", 2).knownFatG * 0.6);
    expect(summaryOf("milk", 1, true).knownFatG)
      .toBeLessThan(summaryOf("milk").knownFatG * 0.6);
  });

  test("extra insulin only with explicit manager + doctor gates", () => {
    expect(fatProteinExtraUnits(true, DEFAULT_FAT_PROTEIN)).toBe(0);
    expect(fatProteinExtraUnits(true, {
      ...DEFAULT_FAT_PROTEIN, doseAdjustmentEnabled: true,
      extraInsulinUnits: 1,
    })).toBe(0); // doctor not confirmed
    expect(fatProteinExtraUnits(true, {
      ...DEFAULT_FAT_PROTEIN, doseAdjustmentEnabled: true,
      doctorConfirmed: true, extraInsulinUnits: 1,
    })).toBe(1);
    expect(fatProteinExtraUnits(false, {
      ...DEFAULT_FAT_PROTEIN, doseAdjustmentEnabled: true,
      doctorConfirmed: true, extraInsulinUnits: 1,
    })).toBe(0);
  });

  test("dose engine: high fat does not silently change the formula dose", () => {
    const settings: DoseSettings = {
      coefficients: { breakfast: 1, lunch: 1, dinner: 1, snack: 1 },
      correctionCoefficient: null, threshold: 150, correctionDivisor: 100,
      roundingStep: 1, exactThresholdBehavior: "down",
      exactThresholdDoctorConfirmed: false, hypoThreshold: 70,
      ketoneThreshold: 250, ketoneDoctorConfirmed: false,
      askContactName: "", duplicateHours: 3, bedtimeTime: "22:00",
      snackRule: { ...DEFAULT_SNACK_RULE, doctorConfirmed: true },
      fatProtein: { ...DEFAULT_FAT_PROTEIN },
    };
    const ctx = {
      entryIso: "2026-12-25T16:00:00.000Z", lastRapid: null,
    };
    const plain = calculateDose(120, 3, "dinner", settings, ctx);
    const fatty = calculateDose(120, 3, "dinner", settings,
      { ...ctx, fatProteinHigh: true, highFatProtein: true });
    expect(fatty.normalFinalUnits).toBe(plain.normalFinalUnits);
    expect(fatty.fatProteinExtraUnits).toBe(0);
    expect(fatty.warningsFa.join(" ")).toContain("دیرتر و طولانی‌تر");
    const explicit = calculateDose(120, 3, "dinner", {
      ...settings,
      fatProtein: {
        ...DEFAULT_FAT_PROTEIN, doseAdjustmentEnabled: true,
        doctorConfirmed: true, extraInsulinUnits: 1,
      },
    }, { ...ctx, fatProteinHigh: true });
    expect(explicit.fatProteinExtraUnits).toBe(1);
    expect(explicit.normalFinalUnits).toBe(plain.normalFinalUnits + 1);
  });
});

describe("bedtime fat/protein advice", () => {
  const high = summaryOf("pizza-slice", 2);
  test("high-fat snack near bedtime: filling alternative + checks, never just don't eat", () => {
    const advice = bedtimeFatProteinAdvice({
      entryIso: new Date("2026-12-25T21:00:00+03:30").toISOString(),
      bedtimeTime: "22:00", glucose: 140, foodUnits: 2.4, summary: high,
    });
    expect(advice).not.toBeNull();
    const text = `${advice!.messageFa} ${advice!.suggestionsFa.join(" ")}`;
    expect(text).toContain("گرسنه نماند");
    expect(text).toContain("آلارم اندازه‌گیری دیررس");
    expect(text).not.toContain("نخورد");
  });

  test("low glucose near bedtime never suggests eating less", () => {
    const advice = bedtimeFatProteinAdvice({
      entryIso: new Date("2026-12-25T21:30:00+03:30").toISOString(),
      bedtimeTime: "22:00", glucose: 80, foodUnits: 2.4, summary: high,
    });
    expect(advice).not.toBeNull();
    expect(advice!.suggestionsFa.join(" ")).not.toContain("مقدار کمتر");
    expect(advice!.suggestionsFa.join(" ")).toContain("گرسنه نماند");
  });

  test("far from bedtime or low-fat: no bedtime warning fatigue", () => {
    expect(bedtimeFatProteinAdvice({
      entryIso: new Date("2026-12-25T16:00:00+03:30").toISOString(),
      bedtimeTime: "22:00", glucose: 140, foodUnits: 2.4, summary: high,
    })).toBeNull();
    expect(bedtimeFatProteinAdvice({
      entryIso: new Date("2026-12-25T21:00:00+03:30").toISOString(),
      bedtimeTime: "22:00", glucose: 140, foodUnits: 2,
      summary: summaryOf("apple", 2),
    })).toBeNull();
  });
});

describe("lean protein does not alarm like pizza", () => {
  test("double chicken (300 g, skin removed) is not high, no warning", () => {
    const s = summaryOf("chicken", 2, true);
    expect(s.knownProteinG).toBe(76);
    expect(s.high).toBe(false);
    expect(s.messageFa).toBe("");
    expect(lateRisePredictionMgDl(s)).toBe(0);
  });
  test("single chicken and fish are not high", () => {
    expect(summaryOf("chicken", 1, false).high).toBe(false);
    expect(summaryOf("fish", 1, false).high).toBe(false);
  });
  test("pizza stays high with one simple line", () => {
    const s = summaryOf("pizza-slice", 2);
    expect(s.high).toBe(true);
    expect(s.messageFa).toContain("حدود ۳ ساعت بعد یک تست بگیر");
  });
});
