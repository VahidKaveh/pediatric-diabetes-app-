#!/usr/bin/env bash
# Reproducible build. Uses a local toolchain when TOOLCHAIN_DIR points to
# one (jdk/, sdk/, gradle-8.9/, gradle-home/); otherwise uses JAVA_HOME,
# ANDROID_HOME and the Gradle wrapper from the environment.
set -euo pipefail
cd "$(dirname "$0")"
TOOLCHAIN_DIR="${TOOLCHAIN_DIR:-$HOME/workspace/tools/android-toolchain}"
if [ -x "$TOOLCHAIN_DIR/jdk/bin/java" ] && [ -d "$TOOLCHAIN_DIR/sdk" ]; then
  export JAVA_HOME="$TOOLCHAIN_DIR/jdk"
  export ANDROID_HOME="$TOOLCHAIN_DIR/sdk"
  export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$TOOLCHAIN_DIR/gradle-home}"
  GRADLE="$TOOLCHAIN_DIR/gradle-8.9/bin/gradle"
  export GRADLE_INPROCESS_JAVAC=1
  [ -x "$GRADLE" ] || GRADLE="./gradlew"
  # Optional local TLS truststore for proxied build environments.
  if [ -f "$TOOLCHAIN_DIR/truststore.jks" ]; then
    export GRADLE_OPTS="${GRADLE_OPTS:-} -Djavax.net.ssl.trustStore=$TOOLCHAIN_DIR/truststore.jks -Djavax.net.ssl.trustStorePassword=changeit"
  fi
else
  : "${JAVA_HOME:?Set JAVA_HOME to a JDK 17}"
  : "${ANDROID_HOME:?Set ANDROID_HOME to an Android SDK with platform 35}"
  GRADLE="./gradlew"
fi
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_OPTS="-Xmx1536m -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8 ${GRADLE_OPTS:-}"
echo "sdk.dir=$ANDROID_HOME" > local.properties
if [ "$#" -eq 0 ]; then set -- :app:assembleDebug; fi
"$GRADLE" --no-daemon --max-workers=1 "$@"
