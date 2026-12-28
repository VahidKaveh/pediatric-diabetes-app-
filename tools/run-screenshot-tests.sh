#!/usr/bin/env bash
# Robolectric screenshot + accordion UI tests without the Gradle Test
# Executor (its local TCP callback is blocked in some build
# environments). Compiles with Gradle, then runs JUnit directly with
# a classpath assembled from the Gradle cache (jars + AAR classes).
set -euo pipefail
cd "$(dirname "$0")/.."
TOOLCHAIN_DIR="${TOOLCHAIN_DIR:-$HOME/workspace/tools/android-toolchain}"
if [ ! -x "$TOOLCHAIN_DIR/jdk/bin/java" ]; then
  exec ./gradlew --no-daemon :app:testDebugUnitTest \
    --tests "ir.ckar.diabetesapp.ScreenshotTest" \
    --tests "ir.ckar.diabetesapp.ui.AccordionUiTest" \
    --tests "ir.ckar.diabetesapp.ui.FoodPickerUiTest" \
    --tests "ir.ckar.diabetesapp.ui.BottomBarInsetsTest"
fi
./build.sh :app:compileDebugUnitTestKotlin \
  :app:packageDebugUnitTestForUnitTest --console=plain

C="$TOOLCHAIN_DIR/gradle-home/caches/modules-2/files-2.1"
AAR_DIR="app/build/aar-classes"
mkdir -p "$AAR_DIR"
# Extract classes.jar from every cached AAR (idempotent by name+size).
python3 - "$C" "$AAR_DIR" <<'PY'
import os, sys, zipfile
cache, out = sys.argv[1], sys.argv[2]
for root, _dirs, files in os.walk(cache):
    for name in files:
        if not name.endswith(".aar"):
            continue
        path = os.path.join(root, name)
        dest = os.path.join(out, f"{name[:-4]}-{os.path.getsize(path)}.jar")
        if os.path.exists(dest):
            continue
        try:
            with zipfile.ZipFile(path) as z:
                data = z.read("classes.jar")
        except Exception:
            continue
        with open(dest, "wb") as f:
            f.write(data)
PY

ROOT="$PWD"
# AGP 8.5 no longer emits the old unit-test config directory in this
# environment; generate the Robolectric properties explicitly so the
# CKAR manifest/resources (not org.robolectric.default) are used.
ROBO_CONFIG="$ROOT/app/build/robolectric-config"
mkdir -p "$ROBO_CONFIG/com/android/tools"
cat > "$ROBO_CONFIG/com/android/tools/test_config.properties" <<EOF
android_merged_manifest=$ROOT/app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml
android_resource_apk=$ROOT/app/build/intermediates/apk_for_local_test/debugUnitTest/packageDebugUnitTestForUnitTest/apk-for-local-test.ap_
android_custom_package=ir.ckar.diabetesapp
EOF
CP="$ROBO_CONFIG"
CP="$CP:$ROOT/app/build/tmp/kotlin-classes/debugUnitTest"
CP="$CP:$ROOT/app/build/tmp/kotlin-classes/debug"
CP="$CP:$ROOT/app/build/intermediates/javac/debug/classes"
CP="$CP:$ROOT/app/build/intermediates/compile_and_runtime_not_namespaced_r_class_jar/debug/processDebugResources/R.jar"
CP="$CP:$ROOT/app/src/main/assets"
for jar in $(find "$C" -name "*.jar" | grep -v -- -sources.jar | grep -v -- -javadoc.jar); do
  CP="$CP:$jar"
done
for jar in "$ROOT/$AAR_DIR"/*.jar; do CP="$CP:$jar"; done
CP="$CP:$TOOLCHAIN_DIR/sdk/platforms/android-35/android.jar"

# Proxy + truststore for Robolectric's android-all download, derived
# from the environment without printing credentials.
JAVA_PROPS=(-Dscreenshot.dir=build/screenshots
  -Drobolectric.offline=true -Droborazzi.test.record=true
  -Drobolectric.dependency.dir="$HOME/.m2/repository/org/robolectric/android-all-instrumented/15-robolectric-12650502-i7")
if [ -f "$TOOLCHAIN_DIR/truststore.jks" ]; then
  JAVA_PROPS+=(-Djavax.net.ssl.trustStore="$TOOLCHAIN_DIR/truststore.jks"
               -Djavax.net.ssl.trustStorePassword=changeit)
fi
if [ -n "${https_proxy:-}" ]; then
  eval "$(python3 - <<'PY'
import os, urllib.parse, shlex
u = urllib.parse.urlparse(os.environ["https_proxy"])
props = []
if u.hostname:
    props += [f"-Dhttps.proxyHost={u.hostname}", f"-Dhttp.proxyHost={u.hostname}"]
if u.port:
    props += [f"-Dhttps.proxyPort={u.port}", f"-Dhttp.proxyPort={u.port}"]
if u.username:
    props += [f"-Dhttps.proxyUser={urllib.parse.unquote(u.username)}",
              f"-Dhttp.proxyUser={urllib.parse.unquote(u.username)}"]
if u.password:
    props += [f"-Dhttps.proxyPassword={urllib.parse.unquote(u.password)}",
              f"-Dhttp.proxyPassword={urllib.parse.unquote(u.password)}"]
print("JAVA_PROPS+=(" + " ".join(shlex.quote(p) for p in props) + ")")
PY
)"
fi

# Robolectric's android-all runtime: prefetch with curl into the
# local Maven repo (Java's proxy tunneling cannot auth in some
# environments; curl uses the same proxy fine).
ANDROID_ALL_V="15-robolectric-12650502-i7"
ANDROID_ALL_DIR="$HOME/.m2/repository/org/robolectric/android-all-instrumented/$ANDROID_ALL_V"
if [ ! -s "$ANDROID_ALL_DIR/android-all-instrumented-$ANDROID_ALL_V.jar" ]; then
  mkdir -p "$ANDROID_ALL_DIR"
  curl -sSL -o "$ANDROID_ALL_DIR/android-all-instrumented-$ANDROID_ALL_V.jar" \
    "https://repo1.maven.org/maven2/org/robolectric/android-all-instrumented/$ANDROID_ALL_V/android-all-instrumented-$ANDROID_ALL_V.jar"
  curl -sSL -o "$ANDROID_ALL_DIR/android-all-instrumented-$ANDROID_ALL_V.pom" \
    "https://repo1.maven.org/maven2/org/robolectric/android-all-instrumented/$ANDROID_ALL_V/android-all-instrumented-$ANDROID_ALL_V.pom"
fi

mkdir -p app/build/screenshots
cd app
"$TOOLCHAIN_DIR/jdk/bin/java" "${JAVA_PROPS[@]}" -cp "$CP" \
  org.junit.runner.JUnitCore \
  ir.ckar.diabetesapp.ui.AccordionUiTest \
  ir.ckar.diabetesapp.ui.BottomBarInsetsTest \
  ir.ckar.diabetesapp.ui.FoodPickerUiTest \
  ir.ckar.diabetesapp.Phase2UxTest \
  ir.ckar.diabetesapp.Phase3Test \
  ir.ckar.diabetesapp.Phase8MultiDeviceSyncTest \
  ir.ckar.diabetesapp.ScreenshotTest
echo "screenshots: app/build/screenshots"
ls build/screenshots
