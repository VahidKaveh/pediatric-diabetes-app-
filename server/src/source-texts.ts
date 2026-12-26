/* Clean source package, served only by the owner-authorized
 * getSourcePackage action. The texts are the build-time snapshot copies
 * under client/src/source-snapshot/ (refreshed by client/build.mjs on
 * every build), embedded in the SERVER bundle only — never in the client
 * bundle, so a denied/public viewer cannot extract them from the page.
 *
 * The family's doctor order is medical data: DEFAULT_SETTINGS in the
 * exported server source is replaced with neutral placeholders. The
 * package contains no log entries, settings values from the database,
 * manager PIN, API token or any secret. */

import appTsx from "../../client/src/source-snapshot/App.tsx.txt";
import apiTs from "../../client/src/source-snapshot/api.ts.txt";
import mainTsx from "../../client/src/source-snapshot/main.tsx.txt";
import themeCss from "../../client/src/source-snapshot/theme.css.txt";
import platformTs from "../../client/src/source-snapshot/platform.ts.txt";
import platformTestTs from "../../client/src/source-snapshot/platform.test.ts.txt";
import snackRuleTs from "../../client/src/source-snapshot/snack-rule.ts.txt";
import learningTs from "../../client/src/source-snapshot/learning.ts.txt";
import learningTestTs from "../../client/src/source-snapshot/learning.test.ts.txt";
import reportsTsx from "../../client/src/source-snapshot/reports.tsx.txt";
import reportStatsTs from "../../client/src/source-snapshot/report-stats.ts.txt";
import reportStatsTestTs from "../../client/src/source-snapshot/report-stats.test.ts.txt";
import snackRuleTestTs from "../../client/src/source-snapshot/snack-rule.test.ts.txt";
import doseEngineTs from "../../client/src/source-snapshot/dose-engine.ts.txt";
import fatProteinTs from "../../client/src/source-snapshot/fat-protein.ts.txt";
import fatProteinTestTs from "../../client/src/source-snapshot/fat-protein.test.ts.txt";
import alarmsTs from "../../client/src/source-snapshot/alarms.ts.txt";
import alarmsTestTs from "../../client/src/source-snapshot/alarms.test.ts.txt";
import sourcePackageTs from "../../client/src/source-snapshot/source-package.ts.txt";
import globalsDts from "../../client/src/source-snapshot/globals.d.ts.txt";
import indexHtml from "../../client/src/source-snapshot/index.html.txt";
import buildMjs from "../../client/src/source-snapshot/build.mjs.txt";
import clientTsconfig from "../../client/src/source-snapshot/client-tsconfig.json.txt";
import serverActions from "../../client/src/source-snapshot/server-actions.ts.txt";
import serverSchema from "../../client/src/source-snapshot/server-schema.ts.txt";
import serverFoodUnits from "../../client/src/source-snapshot/server-food-units.ts.txt";
import serverSnackRule from "../../client/src/source-snapshot/server-snack-rule.ts.txt";
import serverLearning from "../../client/src/source-snapshot/server-learning.ts.txt";
import serverSourceTexts from "../../client/src/source-snapshot/server-source-texts.ts.txt";
import serverDoseEngine from "../../client/src/source-snapshot/server-dose-engine.ts.txt";
import serverFatProtein from "../../client/src/source-snapshot/server-fat-protein.ts.txt";
import serverDoseScenarios from "../../client/src/source-snapshot/server-dose-scenarios.ts.txt";
import serverDoseEngineTest from "../../client/src/source-snapshot/server-dose-engine.test.ts.txt";
import serverGenerateMatrix from "../../client/src/source-snapshot/server-generate-test-matrix.ts.txt";
import testMatrix from "../../client/src/source-snapshot/TEST-MATRIX-fa.md.txt";
import serverTsconfig from "../../client/src/source-snapshot/server-tsconfig.json.txt";
import migration1 from "../../client/src/source-snapshot/0001_initial.sql.txt";
import migration2 from "../../client/src/source-snapshot/0002_diabetes_app_tables.sql.txt";
import migration3 from "../../client/src/source-snapshot/0003_idempotency_keys.sql.txt";
import migration4 from "../../client/src/source-snapshot/0004_custom_foods_from_label.sql.txt";
import migration5 from "../../client/src/source-snapshot/0005_pin_lockout_zero_confirm_indexes.sql.txt";
import migration6 from "../../client/src/source-snapshot/0006_unknown_foods_shared_list.sql.txt";
import migration7 from "../../client/src/source-snapshot/0007_pin_attempts_per_viewer.sql.txt";
import migration8 from "../../client/src/source-snapshot/0008_custom_food_fat_protein.sql.txt";
import syncProtocol from "../../client/src/source-snapshot/SYNC-PROTOCOL-fa.md.txt";
import sourceTextsTest from "../../client/src/source-snapshot/server-source-texts.test.ts.txt";
import actionsSecurityTest from "../../client/src/source-snapshot/server-actions-security.test.ts.txt";
import tehranTimeTs from "../../client/src/source-snapshot/tehran-time.ts.txt";
import tehranTimeTestTs from "../../client/src/source-snapshot/tehran-time.test.ts.txt";
import foodSearchTs from "../../client/src/source-snapshot/food-search.ts.txt";
import foodSearchTestTs from "../../client/src/source-snapshot/food-search.test.ts.txt";
import entryPaginationTs from "../../client/src/source-snapshot/entry-pagination.ts.txt";
import entryPaginationTestTs from "../../client/src/source-snapshot/entry-pagination.test.ts.txt";
import unknownFoodsTs from "../../client/src/source-snapshot/unknown-foods.ts.txt";
import storageKeysTs from "../../client/src/source-snapshot/storage-keys.ts.txt";
import storageKeysTestTs from "../../client/src/source-snapshot/storage-keys.test.ts.txt";
import unknownFoodsTestTs from "../../client/src/source-snapshot/unknown-foods.test.ts.txt";
import localDbTs from "../../client/src/source-snapshot/local-db.ts.txt";
import settingsValidationTs from "../../client/src/source-snapshot/settings-validation.ts.txt";
import numericInputTsx from "../../client/src/source-snapshot/numeric-input.tsx.txt";
import numericInputTestTs from "../../client/src/source-snapshot/numeric-input.test.ts.txt";
import settingsValidationTestTs from "../../client/src/source-snapshot/settings-validation.test.ts.txt";
import serverSettingsValidation from "../../client/src/source-snapshot/server-settings-validation.ts.txt";
import uiUxRoadmap from "../../client/src/source-snapshot/UI-UX-ROADMAP-fa.md.txt";
import localDbTestTs from "../../client/src/source-snapshot/local-db.test.ts.txt";
import dayStatesTestTs from "../../client/src/source-snapshot/day-states.test.ts.txt";
import testTableMd from "../../client/src/source-snapshot/TEST-TABLE-fa.md.txt";
import packageJson from "../../client/src/source-snapshot/package.json.txt";
import tsconfigBase from "../../client/src/source-snapshot/tsconfig.base.json.txt";
import spaceJson from "../../client/src/source-snapshot/space.json.txt";
import capacitorConfig from "../../client/src/source-snapshot/capacitor.config.ts.txt";
import readmeApk from "../../client/src/source-snapshot/README-APK-fa.md.txt";
import reviewPrompt from "../../client/src/source-snapshot/REVIEW-PROMPT-fa.md.txt";
import manifestWebmanifest from "../../client/src/source-snapshot/manifest.webmanifest.txt";
import serviceWorker from "../../client/src/source-snapshot/sw.js.txt";
import journalJson from "../../client/src/source-snapshot/journal.json.txt";
import readmeSource from "../../client/src/source-snapshot/README-SOURCE-fa.md.txt";
import projectState from "../../client/src/source-snapshot/PROJECT-STATE-fa.md.txt";
import androidBuildGradle from "../../client/src/source-snapshot/android-build.gradle.txt";
import androidManifest from "../../client/src/source-snapshot/android-manifest.xml.txt";
import mainActivityJava from "../../client/src/source-snapshot/MainActivity.java.txt";
import secureTokenPluginJava from "../../client/src/source-snapshot/SecureTokenPlugin.java.txt";
import androidStrings from "../../client/src/source-snapshot/android-strings.xml.txt";
import androidStyles from "../../client/src/source-snapshot/android-styles.xml.txt";
import androidColors from "../../client/src/source-snapshot/android-colors.xml.txt";
import androidStylesNight from "../../client/src/source-snapshot/android-styles-night.xml.txt";
import androidColorsNight from "../../client/src/source-snapshot/android-colors-night.xml.txt";

const ENV_EXAMPLE = `# Sample only — never put real values in the source tree.
# The APK/standalone app reads its API endpoint and token from manager
# settings on each phone (localStorage), not from this file. A family
# backend implementing POST /actions {action, args} should read its own
# secrets from its server environment, for example:
# FAMILY_API_TOKEN=change-me-on-the-server-only
# DATABASE_PATH=/var/lib/diabetes-app/app.db
`;

/** Replace the family's doctor order with neutral placeholders. */
function redactRegimen(actionsText: string): string {
  const placeholder = `export const DEFAULT_SETTINGS = {
  // PLACEHOLDERS ONLY in this exported source: the family's doctor order
  // is medical data and was removed. The manager enters the real order in
  // manager settings; do not run a family log on these numbers.
  childName: "",
  basalUnits: 0,
  basalTime: "00:00",
  coefficients: { breakfast: 0, lunch: 0, dinner: 0, snack: 0 },
  useFixedCoefficient: true,
  fixedCoefficient: 0,
  correctionCoefficient: null as number | null,
  threshold: 150,
  correctionDivisor: 100,
  roundingStep: 1,
  penStepBasal: 1,
  exactThresholdBehavior: "down" as "down" | "up",
  exactThresholdDoctorConfirmed: false,
  hypoThreshold: 70,
  hypoMinutes: 15,
  hypoTreatment: "",
  ketoneThreshold: 250,
  ketonePersistenceMinutes: 120,
  ketoneTestOnFirstHigh: false,
  ketoneDoctorConfirmed: false,
  askContactName: "",
  duplicateHours: 3,
  bedtimeTime: "22:00",
  nightCheckEnabled: false,
  nightCheckTime: "03:00",
  twoHourMinutes: 120,
  reminders: { basal: true, beforeMeal: true, twoHour: true, bedtime: true, night: false },
  doctorQuestions: "",
  snackRule: { ...DEFAULT_SNACK_RULE },
  fatProtein: { ...DEFAULT_FAT_PROTEIN },
  learning: {
    enabled: true, applyToDose: false,
    resetAt: null as string | null, aiEnabled: false,
    aiConsentAt: null as string | null,
    dismissedSuggestionIds: [] as string[],
    aiPending: null as null | { requestedAt: string },
    aiAnalysis: null as null | {
      atIso: string; summaryFa: string;
      suggestions: { id: string; textFa: string; status: "pending" | "accepted" | "rejected" }[];
    },
  },
  alarms: {
    sound: true, vibrate: true, repeatMinutes: 15,
    fasting: { enabled: true, time: "07:30" },
    beforeLunch: { enabled: true, time: "12:30" },
    beforeSnack: { enabled: true, time: "16:30" },
    beforeDinner: { enabled: true, time: "19:00" },
    bedtime: { enabled: true, time: "22:00" },
    night: { enabled: false, time: "03:00" },
    basal: { enabled: true },
    twoHourAfterMeal: { enabled: true },
    hypoRetest: { enabled: true },
  },
  emergency: { doctorName: "", doctorPhone: "", parentPhone: "", hospital: "", notes: "" },
  supplies: {
    rapidPens: 0, basalPens: 0, strips: 0, needles: 0,
    lowStrips: 20, lowNeedles: 20,
    penOpenedDate: "", penExpiryDate: "", stripExpiryDate: "",
  },
  settingsUpdatedAt: null as string | null,
};`;
  return actionsText.replace(
    /export const DEFAULT_SETTINGS = \{[\s\S]*?\n\};/,
    placeholder,
  );
}

/** Clean-package scrub: family names, package id, storage keys and
 *  export file names become neutral, consistently in every file so
 *  the exported project still builds and runs. Persian names are
 *  replaced only as whole words (مادر inside ندارد must survive). */
export function scrubFamilyIdentifiers(text: string): string {
  // Patterns are assembled from parts on purpose (M9): this file is
  // itself scrubbed into the clean package, and literal patterns would
  // be rewritten into no-op self-replacements there. Assembled at
  // runtime, the exported copy keeps scrubbing for real.
  const child = ["moh", "ammad"].join("");
  const Child = ["Moh", "ammad"].join("");
  const mother = ["Ne", "da"].join("");
  const manager = ["Va", "hab"].join("");
  const pkg = ["ir.family.", child, ".diabetes"].join("");
  const slug = ["p-dybt-", "mh", "md"].join("");
  const syncHost = ["console", "kar", ".cv:8445"].join("");
  const faChild = ["\u0645\u062d\u0645\u062f"].join("");
  const faMother = ["\u0646\u062f\u0627"].join("");
  const faManager = ["\u0648\u0647\u0627\u0628"].join("");
  const faWord = (word: string) => new RegExp(
    "(?<![\\u0600-\\u06FF\\u200C])" + word
    + "(?![\\u0600-\\u06FF\\u200C])",
    "g",
  );
  return text
    .replaceAll(pkg, "ir.example.diabetesapp")
    .replaceAll(child + "-diabetes", "diabetes-app")
    .replaceAll(Child, "Child")
    .replaceAll(child, "child")
    .replaceAll(mother, "Mother")
    .replaceAll(manager, "Manager")
    .replaceAll(slug, "diabetes-app")
    .replaceAll(syncHost, "sync.example.com")
    .replace(new RegExp("\\b" + "mh" + "md" + "\\b", "g"), "app")
    .replace(faWord(faChild), "\u06a9\u0648\u062f\u06a9")
    .replace(faWord(faMother), "\u0645\u0627\u062f\u0631")
    .replace(faWord(faManager), "\u0645\u062f\u06cc\u0631");
}

export interface SourceFile { path: string; content: string }

export function sourcePackageFiles(): SourceFile[] {
  const files: SourceFile[] = [
    { path: "README-APK-fa.md", content: readmeApk },
    { path: "REVIEW-PROMPT-fa.md", content: reviewPrompt },
    { path: "docs/README-APK-fa.md", content: readmeApk },
    { path: "docs/REVIEW-PROMPT-fa.md", content: reviewPrompt },
    { path: "docs/TEST-MATRIX-fa.md", content: testMatrix },
    { path: "docs/SYNC-PROTOCOL-fa.md", content: syncProtocol },
    { path: "TEST-MATRIX-fa.md", content: testMatrix },
    { path: "capacitor.config.ts", content: capacitorConfig },
    { path: "package.json", content: packageJson },
    { path: "tsconfig.base.json", content: tsconfigBase },
    { path: "space.json", content: spaceJson },
    { path: ".env.example", content: ENV_EXAMPLE },
    { path: "client/index.html", content: indexHtml },
    { path: "client/build.mjs", content: buildMjs },
    { path: "client/tsconfig.json", content: clientTsconfig },
    { path: "client/src/App.tsx", content: appTsx },
    { path: "client/src/api.ts", content: apiTs },
    { path: "client/src/main.tsx", content: mainTsx },
    { path: "client/src/theme.css", content: themeCss },
    { path: "client/src/platform.ts", content: platformTs },
    { path: "client/src/platform.test.ts", content: platformTestTs },
    { path: "client/src/snack-rule.ts", content: snackRuleTs },
    { path: "client/src/learning.ts", content: learningTs },
    { path: "client/src/learning.test.ts", content: learningTestTs },
    { path: "client/src/reports.tsx", content: reportsTsx },
    { path: "client/src/report-stats.ts", content: reportStatsTs },
    { path: "client/src/report-stats.test.ts", content: reportStatsTestTs },
    { path: "client/src/snack-rule.test.ts", content: snackRuleTestTs },
    { path: "client/src/dose-engine.ts", content: doseEngineTs },
    { path: "client/src/fat-protein.ts", content: fatProteinTs },
    { path: "client/src/fat-protein.test.ts", content: fatProteinTestTs },
    { path: "client/src/alarms.ts", content: alarmsTs },
    { path: "client/src/alarms.test.ts", content: alarmsTestTs },
    { path: "client/src/source-package.ts", content: sourcePackageTs },
    { path: "client/src/tehran-time.ts", content: tehranTimeTs },
    { path: "client/src/tehran-time.test.ts", content: tehranTimeTestTs },
    { path: "client/src/food-search.ts", content: foodSearchTs },
    { path: "client/src/food-search.test.ts", content: foodSearchTestTs },
    { path: "client/src/entry-pagination.ts", content: entryPaginationTs },
    { path: "client/src/entry-pagination.test.ts", content: entryPaginationTestTs },
    { path: "client/src/unknown-foods.ts", content: unknownFoodsTs },
    { path: "client/src/storage-keys.ts", content: storageKeysTs },
    { path: "client/src/storage-keys.test.ts", content: storageKeysTestTs },
    { path: "client/src/unknown-foods.test.ts", content: unknownFoodsTestTs },
    { path: "client/src/local-db.ts", content: localDbTs },
    { path: "client/src/settings-validation.ts", content: settingsValidationTs },
    { path: "client/src/numeric-input.tsx", content: numericInputTsx },
    { path: "client/src/numeric-input.test.ts", content: numericInputTestTs },
    { path: "client/src/settings-validation.test.ts", content: settingsValidationTestTs },
    { path: "docs/UI-UX-ROADMAP-fa.md", content: uiUxRoadmap },
    { path: "client/src/local-db.test.ts", content: localDbTestTs },
    { path: "client/src/day-states.test.ts", content: dayStatesTestTs },
    { path: "docs/TEST-TABLE-fa.md", content: testTableMd },
    { path: "client/src/globals.d.ts", content: globalsDts },
    { path: "server/tsconfig.json", content: serverTsconfig },
    { path: "server/src/actions.ts", content: redactRegimen(serverActions) },
    { path: "server/src/schema.ts", content: serverSchema },
    { path: "server/src/food-units.ts", content: serverFoodUnits },
    { path: "server/src/snack-rule.ts", content: serverSnackRule },
    { path: "server/src/learning.ts", content: serverLearning },
    { path: "server/src/source-texts.ts", content: serverSourceTexts },
    { path: "server/src/dose-engine.ts", content: serverDoseEngine },
    { path: "server/src/fat-protein.ts", content: serverFatProtein },
    { path: "server/src/settings-validation.ts", content: serverSettingsValidation },
    { path: "server/src/dose-scenarios.ts", content: serverDoseScenarios },
    { path: "server/src/dose-engine.test.ts", content: serverDoseEngineTest },
    { path: "server/src/generate-test-matrix.ts", content: serverGenerateMatrix },
    { path: "drizzle/0001_initial.sql", content: migration1 },
    { path: "drizzle/0002_diabetes_app_tables.sql", content: migration2 },
    { path: "drizzle/0003_idempotency_keys.sql", content: migration3 },
    { path: "drizzle/0004_custom_foods_from_label.sql", content: migration4 },
    { path: "drizzle/0005_pin_lockout_zero_confirm_indexes.sql", content: migration5 },
    { path: "drizzle/0006_unknown_foods_shared_list.sql", content: migration6 },
    { path: "drizzle/0007_pin_attempts_per_viewer.sql", content: migration7 },
    { path: "drizzle/0008_custom_food_fat_protein.sql", content: migration8 },
    { path: "server/src/source-texts.test.ts", content: sourceTextsTest },
    { path: "server/src/actions-security.test.ts", content: actionsSecurityTest },
    { path: "public/manifest.webmanifest", content: manifestWebmanifest },
    { path: "public/sw.js", content: serviceWorker },
    { path: "drizzle/meta/_journal.json", content: journalJson },
    { path: "README-SOURCE-fa.md", content: readmeSource },
    { path: "docs/README-SOURCE-fa.md", content: readmeSource },
    { path: "PROJECT-STATE-fa.md", content: projectState },
    { path: "android/app/build.gradle", content: androidBuildGradle },
    {
      path: "android/app/src/main/AndroidManifest.xml",
      content: androidManifest,
    },
    {
      path: "android/app/src/main/java/ir/example/diabetesapp/MainActivity.java",
      content: mainActivityJava,
    },
    {
      path: "android/app/src/main/java/ir/example/diabetesapp/SecureTokenPlugin.java",
      content: secureTokenPluginJava,
    },
    {
      path: "android/app/src/main/res/values/strings.xml",
      content: androidStrings,
    },
    // Native theme: translucent selection highlight + force-dark off.
    // Without these files a rebuilt APK brings back the opaque white
    // select-all frame on the family phone.
    {
      path: "android/app/src/main/res/values/styles.xml",
      content: androidStyles,
    },
    {
      path: "android/app/src/main/res/values/colors.xml",
      content: androidColors,
    },
    {
      path: "android/app/src/main/res/values-night/styles.xml",
      content: androidStylesNight,
    },
    {
      path: "android/app/src/main/res/values-night/colors.xml",
      content: androidColorsNight,
    },
  ];
  // The snapshot text copies themselves, so a fresh checkout can build
  // the server (which imports them) before the client build refreshes
  // them. Same scrub as every other file.
  const snapshotFiles: SourceFile[] = ([

    ["App.tsx.txt", appTsx], ["api.ts.txt", apiTs],
    ["main.tsx.txt", mainTsx], ["theme.css.txt", themeCss],
    ["platform.ts.txt", platformTs], ["platform.test.ts.txt", platformTestTs], ["snack-rule.ts.txt", snackRuleTs],
    ["learning.ts.txt", learningTs],
    ["learning.test.ts.txt", learningTestTs],
    ["reports.tsx.txt", reportsTsx],
    ["report-stats.ts.txt", reportStatsTs],
    ["report-stats.test.ts.txt", reportStatsTestTs],
    ["snack-rule.test.ts.txt", snackRuleTestTs],
    ["dose-engine.ts.txt", doseEngineTs],
    ["fat-protein.ts.txt", fatProteinTs],
    ["fat-protein.test.ts.txt", fatProteinTestTs],
    ["alarms.ts.txt", alarmsTs],
    ["alarms.test.ts.txt", alarmsTestTs],
    ["source-package.ts.txt", sourcePackageTs],
    ["tehran-time.ts.txt", tehranTimeTs],
    ["tehran-time.test.ts.txt", tehranTimeTestTs],
    ["food-search.ts.txt", foodSearchTs],
    ["food-search.test.ts.txt", foodSearchTestTs],
    ["entry-pagination.ts.txt", entryPaginationTs],
    ["entry-pagination.test.ts.txt", entryPaginationTestTs],
    ["unknown-foods.ts.txt", unknownFoodsTs],
    ["storage-keys.ts.txt", storageKeysTs],
    ["storage-keys.test.ts.txt", storageKeysTestTs],
    ["unknown-foods.test.ts.txt", unknownFoodsTestTs],
    ["local-db.ts.txt", localDbTs],
    ["settings-validation.ts.txt", settingsValidationTs],
    ["numeric-input.tsx.txt", numericInputTsx],
    ["numeric-input.test.ts.txt", numericInputTestTs],
    ["settings-validation.test.ts.txt", settingsValidationTestTs],
    ["server-settings-validation.ts.txt", serverSettingsValidation],
    ["UI-UX-ROADMAP-fa.md.txt", uiUxRoadmap],
    ["local-db.test.ts.txt", localDbTestTs],
    ["day-states.test.ts.txt", dayStatesTestTs],
    ["TEST-TABLE-fa.md.txt", testTableMd],
    ["globals.d.ts.txt", globalsDts], ["index.html.txt", indexHtml],
    ["build.mjs.txt", buildMjs],
    ["client-tsconfig.json.txt", clientTsconfig],
    ["server-actions.ts.txt", redactRegimen(serverActions)],
    ["server-schema.ts.txt", serverSchema],
    ["server-food-units.ts.txt", serverFoodUnits],
    ["server-snack-rule.ts.txt", serverSnackRule],
    ["server-learning.ts.txt", serverLearning],
    ["server-source-texts.ts.txt", serverSourceTexts],
    ["server-dose-engine.ts.txt", serverDoseEngine],
    ["server-fat-protein.ts.txt", serverFatProtein],
    ["server-dose-scenarios.ts.txt", serverDoseScenarios],
    ["server-dose-engine.test.ts.txt", serverDoseEngineTest],
    ["server-generate-test-matrix.ts.txt", serverGenerateMatrix],
    ["TEST-MATRIX-fa.md.txt", testMatrix],
    ["server-tsconfig.json.txt", serverTsconfig],
    ["0001_initial.sql.txt", migration1],
    ["0002_diabetes_app_tables.sql.txt", migration2],
    ["0003_idempotency_keys.sql.txt", migration3],
    ["0004_custom_foods_from_label.sql.txt", migration4],
    ["0005_pin_lockout_zero_confirm_indexes.sql.txt", migration5],
    ["0006_unknown_foods_shared_list.sql.txt", migration6],
    ["0007_pin_attempts_per_viewer.sql.txt", migration7],
    ["0008_custom_food_fat_protein.sql.txt", migration8],
    ["SYNC-PROTOCOL-fa.md.txt", syncProtocol],
    ["server-source-texts.test.ts.txt", sourceTextsTest],
    ["server-actions-security.test.ts.txt", actionsSecurityTest],
    ["package.json.txt", packageJson],
    ["tsconfig.base.json.txt", tsconfigBase],
    ["space.json.txt", spaceJson],
    ["capacitor.config.ts.txt", capacitorConfig],
    ["README-APK-fa.md.txt", readmeApk],
    ["REVIEW-PROMPT-fa.md.txt", reviewPrompt],
    ["manifest.webmanifest.txt", manifestWebmanifest],
    ["sw.js.txt", serviceWorker],
    ["journal.json.txt", journalJson],
    ["README-SOURCE-fa.md.txt", readmeSource],
    ["PROJECT-STATE-fa.md.txt", projectState],
    ["android-build.gradle.txt", androidBuildGradle],
    ["android-manifest.xml.txt", androidManifest],
    ["MainActivity.java.txt", mainActivityJava],
    ["SecureTokenPlugin.java.txt", secureTokenPluginJava],
    ["android-strings.xml.txt", androidStrings],
    ["android-styles.xml.txt", androidStyles],
    ["android-colors.xml.txt", androidColors],
    ["android-styles-night.xml.txt", androidStylesNight],
    ["android-colors-night.xml.txt", androidColorsNight],
  ] as [string, string][]).map(([name, content]) => ({
    path: `client/src/source-snapshot/${name}`, content,
  }));
  const manifest = [
    "بسته سورس اپ دیابت (پاک‌شده برای بررسی)",
    "این بسته فقط کد، اسکیما، مایگریشن، پیکربندی نمونه و مستندات دارد.",
    "هیچ داده پزشکی، دفتر قند، دستور پزشک خانواده، رمز مدیر، توکن یا رازی در آن نیست؛",
    "نام کودک/والدین، بسته اندروید و کلیدهای حافظه با نام خنثی جایگزین شده‌اند؛",
    "عددهای پیش‌فرض دستور پزشک جای‌نگهدار خنثی و عددهای تست فیکسچر نمونه‌اند.",
    "شروع: README-APK-fa.md — پرامپت بررسی: REVIEW-PROMPT-fa.md",
    "تست‌ها: bun test server/src/dose-engine.test.ts client/src/snack-rule.test.ts client/src/alarms.test.ts client/src/tehran-time.test.ts client/src/food-search.test.ts client/src/entry-pagination.test.ts client/src/unknown-foods.test.ts client/src/storage-keys.test.ts client/src/local-db.test.ts client/src/day-states.test.ts client/src/learning.test.ts client/src/report-stats.test.ts client/src/fat-protein.test.ts client/src/platform.test.ts client/src/numeric-input.test.ts server/src/source-texts.test.ts server/src/actions-security.test.ts",
    "جدول ماتریس تست: TEST-MATRIX-fa.md",
    "",
    "فایل‌ها:",
    ...files.map((f) => `- ${f.path}`),
    ...snapshotFiles.map((f) => `- ${f.path}`),
    "- client/src/food-bank.json",
    "- public/icons/icon-192.png",
    "- public/icons/icon-512.png",
    "- public/fonts/vazirmatn-400.woff2",
    "- public/fonts/vazirmatn-700.woff2",
    "- public/fonts/vazirmatn-latin-400.woff2",
    "- public/fonts/vazirmatn-latin-700.woff2",
    "",
  ].join("\n");
  const all = [
    { path: "SOURCE-MANIFEST.txt", content: manifest },
    ...files, ...snapshotFiles,
  ];
  return all.map((f) => ({
    path: scrubFamilyIdentifiers(f.path),
    content: scrubFamilyIdentifiers(f.content),
  }));
}
