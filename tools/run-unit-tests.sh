#!/usr/bin/env bash
# اجرای تست‌های واحد بدون Gradle Test Executor (در محیطی که TCP محلی جاوا بسته است).
# اول کلاس‌های تست با Gradle کامپایل می‌شوند، بعد JUnit مستقیم با java اجرا می‌شود.
# test34: class list is discovered from compiled test classes, so a
# renamed/new test can never be silently skipped or a missing class
# called. Screenshot/compose tests need Robolectric deps and are
# excluded here; they run via Gradle when available.
set -euo pipefail
cd "$(dirname "$0")/.."
TOOLCHAIN_DIR="${TOOLCHAIN_DIR:-$HOME/workspace/tools/android-toolchain}"
if [ ! -x "$TOOLCHAIN_DIR/jdk/bin/java" ]; then exec ./gradlew --no-daemon :app:testDebugUnitTest; fi
bash build.sh :app:compileDebugUnitTestKotlin --console=plain
C="$TOOLCHAIN_DIR/gradle-home/caches/modules-2/files-2.1"
JUNIT="$(find "$C/junit" -name 'junit-4*.jar' | head -1)"
HAMCREST="$(find "$C/org.hamcrest" -name 'hamcrest-core-*.jar' | head -1)"
STDLIB="$(find "$C/org.jetbrains.kotlin/kotlin-stdlib" -name 'kotlin-stdlib-2*.jar' | head -1)"
COROUTINES="$(find "$C/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm" -name 'kotlinx-coroutines-core-jvm-1.8*.jar' | head -1)"
# test74: appearance tests touch compose Color; add the transformed
# compose-ui runtime jar so they run instead of NoClassDefFound.
COMPOSE_UI="$(find "$TOOLCHAIN_DIR/gradle-home/caches" -name '*-release-runtime.jar' 2>/dev/null | paste -sd: -)"
CP="app/build/intermediates/compile_and_runtime_not_namespaced_r_class_jar/debug/processDebugResources/R.jar:app/build/tmp/kotlin-classes/debugUnitTest:app/build/tmp/kotlin-classes/debug:app/build/intermediates/javac/debug/classes:app/src/main/assets:$JUNIT:$HAMCREST:$STDLIB:$COROUTINES:$COMPOSE_UI:$TOOLCHAIN_DIR/sdk/platforms/android-35/android.jar"
# Discover top-level *Test classes (no inner classes, no screenshot).
CLASSES="$(cd app/build/tmp/kotlin-classes/debugUnitTest && find . -name '*Test.class' ! -name '*$*' \
  ! -name 'ScreenshotTest.class' ! -name 'AccordionUiTest.class' \
  ! -name 'BottomBarInsetsTest.class' ! -name 'FoodPickerUiTest.class' \
  ! -name 'Phase2UxTest.class' ! -name 'Phase3Test.class' \
  ! -name 'Phase8MultiDeviceSyncTest.class' \
  | sed 's|^\./||; s|/|.|g; s|\.class$||' | sort)"
echo "Unit test classes:"; echo "$CLASSES"
# shellcheck disable=SC2086
"$TOOLCHAIN_DIR/jdk/bin/java" -cp "$CP" org.junit.runner.JUnitCore $CLASSES
"$TOOLCHAIN_DIR/jdk/bin/java" -cp "$CP" ir.ckar.diabetesapp.domain.DomainGoldenTestsKt
