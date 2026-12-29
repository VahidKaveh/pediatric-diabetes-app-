#!/usr/bin/env bash
# اجرای تست‌های واحد بدون Gradle Test Executor (در محیطی که TCP محلی جاوا بسته است).
# اول کلاس‌های تست با Gradle کامپایل می‌شوند، بعد JUnit مستقیم با java اجرا می‌شود.
set -euo pipefail
cd "$(dirname "$0")/.."
TOOLCHAIN_DIR="${TOOLCHAIN_DIR:-$HOME/workspace/tools/android-toolchain}"
# Without the local toolchain, Gradle's own test task is the runner.
if [ ! -x "$TOOLCHAIN_DIR/jdk/bin/java" ]; then exec ./gradlew --no-daemon :app:testDebugUnitTest; fi
bash build.sh :app:compileDebugUnitTestKotlin --console=plain
C="$TOOLCHAIN_DIR/gradle-home/caches/modules-2/files-2.1"
JUNIT="$(find "$C/junit" -name 'junit-4*.jar' | head -1)"
HAMCREST="$(find "$C/org.hamcrest" -name 'hamcrest-core-*.jar' | head -1)"
STDLIB="$(find "$C/org.jetbrains.kotlin/kotlin-stdlib" -name 'kotlin-stdlib-2*.jar' | head -1)"
COROUTINES="$(find "$C/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm" -name 'kotlinx-coroutines-core-jvm-1.8*.jar' | head -1)"
CP="app/build/intermediates/compile_and_runtime_not_namespaced_r_class_jar/debug/processDebugResources/R.jar:app/build/tmp/kotlin-classes/debugUnitTest:app/build/tmp/kotlin-classes/debug:app/build/intermediates/javac/debug/classes:app/src/main/assets:$JUNIT:$HAMCREST:$STDLIB:$COROUTINES:$TOOLCHAIN_DIR/sdk/platforms/android-35/android.jar"
"$TOOLCHAIN_DIR/jdk/bin/java" -cp "$CP" org.junit.runner.JUnitCore \
  ir.ckar.diabetesapp.data.BackupRestoreTest \
  ir.ckar.diabetesapp.data.LegacyMigrationTest \
  ir.ckar.diabetesapp.sync.JsonTest \
  ir.ckar.diabetesapp.sync.MutationQueueTest \
  ir.ckar.diabetesapp.sync.SettingsCasTest \
  ir.ckar.diabetesapp.sync.SyncProtocolTest \
  ir.ckar.diabetesapp.sync.SyncProtocolPairingAndPagingTest \
  ir.ckar.diabetesapp.integration.IntegrationTest \
  ir.ckar.diabetesapp.ui.CardTextTest \
  ir.ckar.diabetesapp.platform.WidgetStateTest \
  ir.ckar.diabetesapp.platform.AlarmFollowUpTest \
  ir.ckar.diabetesapp.domain.AlarmOccurrenceTest \
  ir.ckar.diabetesapp.domain.FoodSourceLayerTest \
  ir.ckar.diabetesapp.domain.FoodSearchPagingTest \
  ir.ckar.diabetesapp.domain.Test7RegressionTest \
  ir.ckar.diabetesapp.domain.Test9BedtimeMergeTest \
  ir.ckar.diabetesapp.domain.DailyTipTest \
  ir.ckar.diabetesapp.domain.IllnessFoodTest \
  ir.ckar.diabetesapp.domain.TodayAndCorrectionTest \
  ir.ckar.diabetesapp.domain.Test12ReviewTest \
  ir.ckar.diabetesapp.domain.Test13ReviewTest \
  ir.ckar.diabetesapp.Phase4RoutineLearningTest \
  ir.ckar.diabetesapp.Phase5Test \
  ir.ckar.diabetesapp.Phase6ScenarioTest \
  ir.ckar.diabetesapp.Phase7ReleaseAuditTest \
  ir.ckar.diabetesapp.domain.BackendAuditRegressionTest \
  ir.ckar.diabetesapp.integration.BackendAuditIntegrationTest \
  ir.ckar.diabetesapp.domain.Test23NextStepTimingTest \
  ir.ckar.diabetesapp.domain.Test24NextStepMealCardTest \
  ir.ckar.diabetesapp.domain.Test25NextStepWordingTest \
  ir.ckar.diabetesapp.domain.Test26SafetyFixesTest \
  ir.ckar.diabetesapp.domain.Test27RemainingFixesTest \
  ir.ckar.diabetesapp.domain.Test28StagedReviewTest \
  ir.ckar.diabetesapp.domain.Test29FixesTest \
  ir.ckar.diabetesapp.integration.Test29ControllerTest \
  ir.ckar.diabetesapp.domain.Test30DismissStaleTest \
  ir.ckar.diabetesapp.domain.Test31FoodFamilyDndTipTest \
  ir.ckar.diabetesapp.domain.Test31EditPolicyReportTest \
  ir.ckar.diabetesapp.domain.Test33DoctorTableTest
"$TOOLCHAIN_DIR/jdk/bin/java" -cp "$CP" ir.ckar.diabetesapp.domain.DomainGoldenTestsKt
