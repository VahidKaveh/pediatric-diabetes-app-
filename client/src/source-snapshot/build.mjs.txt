// Client bundle for the space.
//
// Bundling is owned by the SDK so every space produces an identical
// production-mode React bundle. See @hatch/space-sdk/build for the
// canonical Bun.build() configuration (entrypoint, outdir, NODE_ENV
// define, asset naming, tailwind plugin).
//
// Before bundling, refresh the source snapshot: plain-text copies of the
// app's own source files under client/src/source-snapshot/, which
// client/src/source-package.ts embeds so the manager can download a clean
// source zip from inside the app. (Importing a .tsx file as text while it
// is also in the code graph breaks the bundler, hence the .txt copies.)
// The snapshot is regenerated from the real files on every build, so the
// downloadable package always matches the running app. It contains code
// and docs only — never data, PINs or tokens.

import { copyFile, mkdir, readdir } from "node:fs/promises";
import { dirname, join } from "node:path";
import { buildClient } from "@hatch/space-sdk/build";

const SNAPSHOT = {
  "App.tsx.txt": "client/src/App.tsx",
  "api.ts.txt": "client/src/api.ts",
  "main.tsx.txt": "client/src/main.tsx",
  "theme.css.txt": "client/src/theme.css",
  "platform.ts.txt": "client/src/platform.ts",
  "platform.test.ts.txt": "client/src/platform.test.ts",
  "snack-rule.ts.txt": "client/src/snack-rule.ts",
  "learning.ts.txt": "client/src/learning.ts",
  "learning.test.ts.txt": "client/src/learning.test.ts",
  "reports.tsx.txt": "client/src/reports.tsx",
  "report-stats.ts.txt": "client/src/report-stats.ts",
  "report-stats.test.ts.txt": "client/src/report-stats.test.ts",
  "snack-rule.test.ts.txt": "client/src/snack-rule.test.ts",
  "dose-engine.ts.txt": "client/src/dose-engine.ts",
  "fat-protein.ts.txt": "client/src/fat-protein.ts",
  "fat-protein.test.ts.txt": "client/src/fat-protein.test.ts",
  "alarms.ts.txt": "client/src/alarms.ts",
  "standards.test.ts.txt": "client/src/standards.test.ts",
  "standards.ts.txt": "client/src/standards.ts",
  "next-step.test.ts.txt": "client/src/next-step.test.ts",
  "next-step.ts.txt": "client/src/next-step.ts",
  "snack-suggestions.test.ts.txt": "client/src/snack-suggestions.test.ts",
  "snack-suggestions.ts.txt": "client/src/snack-suggestions.ts",
  "night-settings.test.ts.txt": "client/src/night-settings.test.ts",
  "night-settings.ts.txt": "client/src/night-settings.ts",
  "ketone-guidance.test.ts.txt": "client/src/ketone-guidance.test.ts",
  "ketone-guidance.ts.txt": "client/src/ketone-guidance.ts",
  "alarms.test.ts.txt": "client/src/alarms.test.ts",
  "food-bank.json.txt": "client/src/food-bank.json",
  "source-package.ts.txt": "client/src/source-package.ts",
  "tehran-time.ts.txt": "client/src/tehran-time.ts",
  "tehran-time.test.ts.txt": "client/src/tehran-time.test.ts",
  "food-search.ts.txt": "client/src/food-search.ts",
  "food-search.test.ts.txt": "client/src/food-search.test.ts",
  "entry-pagination.ts.txt": "client/src/entry-pagination.ts",
  "entry-pagination.test.ts.txt": "client/src/entry-pagination.test.ts",
  "unknown-foods.ts.txt": "client/src/unknown-foods.ts",
  "storage-keys.ts.txt": "client/src/storage-keys.ts",
  "storage-keys.test.ts.txt": "client/src/storage-keys.test.ts",
  "unknown-foods.test.ts.txt": "client/src/unknown-foods.test.ts",
  "local-db.ts.txt": "client/src/local-db.ts",
  "settings-validation.ts.txt": "client/src/settings-validation.ts",
  "numeric-input.tsx.txt": "client/src/numeric-input.tsx",
  "numeric-input.test.ts.txt": "client/src/numeric-input.test.ts",
  "settings-validation.test.ts.txt": "client/src/settings-validation.test.ts",
  "server-settings-validation.ts.txt": "server/src/settings-validation.ts",
  "UI-UX-ROADMAP-fa.md.txt": "docs/UI-UX-ROADMAP-fa.md",
  "local-db.test.ts.txt": "client/src/local-db.test.ts",
  "day-states.test.ts.txt": "client/src/day-states.test.ts",
  "TEST-TABLE-fa.md.txt": "docs/TEST-TABLE-fa.md",
  "globals.d.ts.txt": "client/src/globals.d.ts",
  "index.html.txt": "client/index.html",
  "build.mjs.txt": "client/build.mjs",
  "client-tsconfig.json.txt": "client/tsconfig.json",
  "server-actions.ts.txt": "server/src/actions.ts",
  "server-schema.ts.txt": "server/src/schema.ts",
  "server-food-units.ts.txt": "server/src/food-units.ts",
  "server-snack-rule.ts.txt": "server/src/snack-rule.ts",
  "server-learning.ts.txt": "server/src/learning.ts",
  "server-source-texts.ts.txt": "server/src/source-texts.ts",
  "server-dose-engine.ts.txt": "server/src/dose-engine.ts",
  "server-fat-protein.ts.txt": "server/src/fat-protein.ts",
  "server-dose-scenarios.ts.txt": "server/src/dose-scenarios.ts",
  "server-dose-engine.test.ts.txt": "server/src/dose-engine.test.ts",
  "server-generate-test-matrix.ts.txt": "server/src/generate-test-matrix.ts",
  "server-source-texts.test.ts.txt": "server/src/source-texts.test.ts",
  "server-actions-security.test.ts.txt": "server/src/actions-security.test.ts",
  "TEST-MATRIX-fa.md.txt": "docs/TEST-MATRIX-fa.md",
  "server-tsconfig.json.txt": "server/tsconfig.json",
  "0001_initial.sql.txt": "drizzle/0001_initial.sql",
  "0002_diabetes_app_tables.sql.txt": "drizzle/0002_diabetes_app_tables.sql",
  "0003_idempotency_keys.sql.txt": "drizzle/0003_idempotency_keys.sql",
  "0004_custom_foods_from_label.sql.txt": "drizzle/0004_custom_foods_from_label.sql",
  "0005_pin_lockout_zero_confirm_indexes.sql.txt":
    "drizzle/0005_pin_lockout_zero_confirm_indexes.sql",
  "0006_unknown_foods_shared_list.sql.txt":
    "drizzle/0006_unknown_foods_shared_list.sql",
  "0007_pin_attempts_per_viewer.sql.txt":
    "drizzle/0007_pin_attempts_per_viewer.sql",
  "0008_custom_food_fat_protein.sql.txt":
    "drizzle/0008_custom_food_fat_protein.sql",
  "SYNC-PROTOCOL-fa.md.txt": "docs/SYNC-PROTOCOL-fa.md",
  "package.json.txt": "package.json",
  "tsconfig.base.json.txt": "tsconfig.base.json",
  "space.json.txt": "space.json",
  "capacitor.config.ts.txt": "capacitor.config.ts",
  "README-APK-fa.md.txt": "docs/README-APK-fa.md",
  "REVIEW-PROMPT-fa.md.txt": "docs/REVIEW-PROMPT-fa.md",
  "manifest.webmanifest.txt": "public/manifest.webmanifest",
  "journal.json.txt": "drizzle/meta/_journal.json",
  "README-SOURCE-fa.md.txt": "docs/README-SOURCE-fa.md",
  "android-build.gradle.txt": "android/app/build.gradle",
  "android-manifest.xml.txt": "android/app/src/main/AndroidManifest.xml",
  "android-strings.xml.txt": "android/app/src/main/res/values/strings.xml",
  "android-styles.xml.txt": "android/app/src/main/res/values/styles.xml",
  "android-colors.xml.txt": "android/app/src/main/res/values/colors.xml",
  "android-styles-night.xml.txt": "android/app/src/main/res/values-night/styles.xml",
  "android-colors-night.xml.txt": "android/app/src/main/res/values-night/colors.xml",
  "sw.js.txt": "public/sw.js",
  "repack-apk.py.txt": "scripts/repack-apk.py",
  "check-apk-installable.py.txt": "scripts/check-apk-installable.py",
};

// H1: MainActivity lives under the app package, whose name differs
// between the family tree and the scrubbed clean package. Resolve it by
// search instead of a hard-coded package path that breaks one of them.
async function findMainActivity(dir) {
  let entries;
  try { entries = await readdir(dir, { withFileTypes: true }); }
  catch { return null; }
  for (const entry of entries) {
    const full = join(dir, entry.name);
    if (entry.isDirectory()) {
      const found = await findMainActivity(full);
      if (found) return found;
    } else if (entry.name === "MainActivity.java") return full;
  }
  return null;
}
const mainActivity = await findMainActivity("android/app/src/main/java");
if (!mainActivity) {
  throw new Error("MainActivity.java not found under android/app/src/main/java");
}
SNAPSHOT["MainActivity.java.txt"] = mainActivity;
async function findJavaFile(dir, name) {
  let entries;
  try { entries = await readdir(dir, { withFileTypes: true }); }
  catch { return null; }
  for (const entry of entries) {
    const full = join(dir, entry.name);
    if (entry.isDirectory()) {
      const found = await findJavaFile(full, name);
      if (found) return found;
    } else if (entry.name === name) return full;
  }
  return null;
}
const secureTokenPlugin = await findJavaFile(
  "android/app/src/main/java", "SecureTokenPlugin.java");
if (!secureTokenPlugin) {
  throw new Error("SecureTokenPlugin.java not found under android/app/src/main/java");
}
SNAPSHOT["SecureTokenPlugin.java.txt"] = secureTokenPlugin;

for (const [name, source] of Object.entries(SNAPSHOT)) {
  const dest = join("client/src/source-snapshot", name);
  await mkdir(dirname(dest), { recursive: true });
  await copyFile(source, dest);
}

await buildClient();
