import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Signing lives ONLY outside the source tree: env
// CKAR_KEYSTORE_PROPERTIES or a sibling private folder. It must
// never be committed (a previous public commit exposed it; deleting
// from HEAD does not erase history — rotate key/passwords before
// any public release). Public source builds unsigned.
val localProps = Properties().apply {
    val envPath = System.getenv("CKAR_KEYSTORE_PROPERTIES")
    val f = when {
        !envPath.isNullOrBlank() -> File(envPath)
        else -> rootProject.file("../diabetes-private/keystore.properties")
    }
    if (f.exists()) f.inputStream().use { load(it) }
}
fun localProp(name: String): String? =
    localProps.getProperty(name)?.takeIf { it.isNotBlank() }

android {
    namespace = "ir.ckar.diabetesapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.ckar.diabetesapp"
        minSdk = 26
        targetSdk = 35
        versionCode = 54
        versionName = "2.0.0-native-test24"
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (localProp("storeFile") != null) {
            create("familyRelease") {
                storeFile = file(localProp("storeFile")!!)
                storePassword = localProp("storePassword")
                keyAlias = localProp("keyAlias")
                keyPassword = localProp("keyPassword")
            }
        }
    }
    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("familyRelease")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// محیط ساخت بدون TCP محلی برای جاوا (worker daemon وصل نمی‌شود): با
// GRADLE_INPROCESS_JAVAC=1 کامپایل جاوا داخل همان فرایند Gradle انجام می‌شود.
if (System.getenv("GRADLE_INPROCESS_JAVAC") == "1") {
    tasks.withType<JavaCompile>().configureEach {
        val compileTask = this
        actions.clear()
        doLast {
            val compiler = javax.tools.ToolProvider.getSystemJavaCompiler()
            val dest = compileTask.destinationDirectory.get().asFile
            dest.mkdirs()
            val sources = compileTask.source.files.filter { it.extension == "java" }
            if (sources.isNotEmpty()) {
                val androidJar = File(System.getenv("ANDROID_HOME"), "platforms/android-35/android.jar")
                val cp = (compileTask.classpath.files + androidJar)
                    .joinToString(File.pathSeparator) { it.absolutePath }
                val args = listOf(
                    "-proc:none", "-source", "17", "-target", "17",
                    "-encoding", "UTF-8", "-classpath", cp, "-d", dest.absolutePath,
                ) + sources.map { it.absolutePath }
                val rc = compiler.run(null, System.out, System.err, *args.toTypedArray())
                check(rc == 0) { "in-process javac failed with code $rc" }
            }
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.32.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.32.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
