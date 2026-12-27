#!/usr/bin/env bash
# Standalone domain test runner: pure Kotlin, no Gradle/Android/JUnit.
# Needs a JDK (java) and kotlinc on PATH, or set KOTLINC=/path/kotlinc
# and JAVA_HOME. Also usable inside the anonymized review package.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
KOTLINC="${KOTLINC:-kotlinc}"
OUT="${TMPDIR:-/tmp}/diabetes-domain-tests.jar"
"$KOTLINC" -nowarn -include-runtime -d "$OUT" \
  "$ROOT"/app/src/main/java/ir/ckar/diabetesapp/domain/*.kt \
  "$ROOT"/app/src/test/java/ir/ckar/diabetesapp/domain/DomainGoldenTests.kt
java -jar "$OUT"
