#!/usr/bin/env bash
# اجرای تست‌های واحد بدون Gradle Test Executor (در محیطی که TCP محلی جاوا بسته است).
# اول کلاس‌های تست با Gradle کامپایل می‌شوند، بعد JUnit مستقیم با java اجرا می‌شود.
set -euo pipefail
cd "$(dirname "$0")/.."
TOOLCHAIN_DIR="${TOOLCHAIN_DIR:-$HOME/workspace/tools/android-toolchain}"
# Without the local toolchain, Gradle's own test task is the runner.
if [ ! -x "$TOOLCHAIN_DIR/jdk/bin/java" ]; then exec ./gradlew --no-daemon :app:testDebugUnitTest; fi
./build.sh :app:compileDebugUnitTestKotlin --console=plain
C="$TOOLCHAIN_DIR/gradle-home/caches/modules-2/files-2.1"
JUNIT="$(find "$C/junit" -name 'junit-4*.jar' | head -1)"
HAMCREST="$(find "$C/org.hamcrest" -name 'hamcrest-core-*.jar' | head -1)"
STDLIB="$(find "$C/org.jetbrains.kotlin/kotlin-stdlib" -name 'kotlin-stdlib-2*.jar' | head -1)"
COROUTINES="$(find "$C/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm" -name 'kotlinx-coroutines-core-jvm-1.8*.jar' | head -1)"
CP="app/build/intermediates/compile_and_runtime_not_namespaced_r_class_jar/debug/processDebugResources/R.jar:app/build/tmp/kotlin-classes/debugUnitTest:app/build/tmp/kotlin-classes/debug:app/build/intermediates/javac/debug/classes:app/src/main/assets:$JUNIT:$HAMCREST:$STDLIB:$COROUTINES:$TOOLCHAIN_DIR/sdk/platforms/android-35/android.jar"
"$TOOLCHAIN_DIR/jdk/bin/java" -cp "$CP" org.junit.runner.JUnitCore \
  ir.example.diabetesapp.data.BackupRestoreTest \
  ir.example.diabetesapp.data.LegacyMigrationTest \
  ir.example.diabetesapp.sync.JsonTest \
  ir.example.diabetesapp.sync.MutationQueueTest \
  ir.example.diabetesapp.sync.SettingsCasTest \
  ir.example.diabetesapp.sync.SyncProtocolTest \
  ir.example.diabetesapp.sync.SyncProtocolPairingAndPagingTest \
  ir.example.diabetesapp.integration.IntegrationTest \
  ir.example.diabetesapp.ui.CardTextTest \
  ir.example.diabetesapp.platform.WidgetStateTest \
  ir.example.diabetesapp.domain.FoodSourceLayerTest
"$TOOLCHAIN_DIR/jdk/bin/java" -cp "$CP" ir.example.diabetesapp.domain.DomainGoldenTestsKt
