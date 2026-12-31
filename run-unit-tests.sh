#!/bin/bash
# Direct JUnit runner (Gradle test executor NPEs in this env).
set -u
cd "$(dirname "$0")"
GH=$HOME/workspace/tools/android-toolchain/gradle-home/caches/modules-2/files-2.1
JUNIT=$(find $GH/junit -name "junit-4.13.2.jar" | head -1)
HAM=$(find $GH/org.hamcrest -name "hamcrest-core-1.3.jar" | head -1)
STD=$(find $GH/org.jetbrains.kotlin/kotlin-stdlib -name "kotlin-stdlib-2*.jar" | grep -v sources | sort | tail -1)
COR=$(find $GH/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm -name "*.jar" | sort | tail -1)
CORT=$(find $GH/org.jetbrains.kotlinx/kotlinx-coroutines-test-jvm -name "*.jar" 2>/dev/null | sort | tail -1)
AJ=$(ls $HOME/workspace/tools/android-toolchain/sdk/platforms/*/android.jar | tail -1)
CP="$AJ:app/build/tmp/kotlin-classes/debugUnitTest:app/build/tmp/kotlin-classes/debug:app/build/intermediates/compile_app_classes_jar/debug/bundleDebugClassesToCompileJar/classes.jar:$JUNIT:$HAM:$STD:$COR:$CORT:app/src/test/resources:app/src/main/resources"
# add all cached jars as fallback for androidx etc.
for j in $(find $HOME/workspace/tools/android-toolchain/gradle-home/caches/8.9/transforms -name "classes.jar" 2>/dev/null); do CP="$CP:$j"; done
for j in $(find $GH -name "*.jar" | grep -v sources | grep -v javadoc); do CP="$CP:$j"; done
CLASSES=$(cd app/build/tmp/kotlin-classes/debugUnitTest && find . -name "*Test.class" | grep -v '\$' | sed 's|^\./||; s|/|.|g; s|\.class$||' | sort)
echo "test classes: $(echo "$CLASSES" | wc -l)"
~/workspace/tools/android-toolchain/jdk/bin/java -cp "$CP" org.junit.runner.JUnitCore $CLASSES 2>&1 | cat
