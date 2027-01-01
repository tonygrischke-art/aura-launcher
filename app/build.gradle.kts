import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.gradle.api.GradleException

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("kotlin-android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val composeBomVersion: String by project
val activityComposeVersion: String by project
val lifecycleVersion: String by project
val coreKtxVersion: String by project
val coroutinesVersion: String by project

android {
    namespace = "com.aetheria.aura"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aetheria.aura"
        minSdk = 31
        targetSdk = 36
        versionCode = 100
        versionName = "0.1.0-eve-Chat100"
        buildConfigField("String", "CHAT_LABEL", "\"Chat100\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Unit tests touch android.util.Log; return defaults instead of "not mocked" errors.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        // QNN/LiteRT .so files must be extracted to nativeLibraryDir at install time,
        // not loaded directly from the APK.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,LICENSE,LICENSE.txt,NOTICE,NOTICE.txt}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// GenieX SDK AAR with the QNN libraries that duplicate com.qualcomm.qti:qnn-runtime
// stripped out. geniex-android bundles its own QAIRT libs; without this AGP fails with
// "2 files found with path 'lib/arm64-v8a/libQnnHtp.so'", and when it does not fail the
// wrong QAIRT build can win. Both engines therefore share qnn-runtime:2.52.0,
// required by the SM8850 LFM3 Omni context binary. Done in the build script so
// a local Termux build and CI resolve identically.
val geniexVersion = "0.14.0"
val shizukuVersion = "13.1.5"
val geniexDir = File(rootProject.projectDir, "app/geniex")
val geniexAar = File(geniexDir, "geniex-android-$geniexVersion-nodup.aar")
val geniexOriginal = File(geniexDir, "geniex-android-$geniexVersion.aar")
val qnnDuplicates = setOf(
    "libQnnHtp.so", "libQnnHtpPrepare.so", "libQnnSystem.so",
    "libQnnHtpV79Skel.so", "libQnnHtpV79Stub.so",
    "libQnnHtpV81Skel.so", "libQnnHtpV81Stub.so"
)
// CI-safe: the vendored AAR under app/geniex/ is authoritative. geniex-android is not
// published on Maven Central, so the URL download below 404s at configure time on CI.
// It stays as a local-dev fallback only; a missing AAR fails the build explicitly.
if (!geniexAar.exists()) {
    geniexDir.mkdirs()
    if (!geniexOriginal.exists()) {
        val url = "https://repo1.maven.org/maven2/com/qualcomm/qti/geniex-android/" +
            "$geniexVersion/geniex-android-$geniexVersion.aar"
        logger.lifecycle("Downloading $url")
        try {
            geniexOriginal.outputStream().use { out ->
                URL(url).openStream().use { it.copyTo(out) }
            }
        } catch (e: Exception) {
            logger.lifecycle("GenieX download failed ($e); required: $geniexAar")
        }
    }
    if (geniexOriginal.exists() && !geniexAar.exists()) {
        ZipFile(geniexOriginal).use { zin ->
            ZipOutputStream(geniexAar.outputStream()).use { zout ->
                zin.entries().asSequence()
                    .filter { File(it.name).name !in qnnDuplicates }
                    .forEach { e ->
                        zout.putNextEntry(ZipEntry(e.name))
                        if (!e.isDirectory) zin.getInputStream(e).use { it.copyTo(zout) }
                        zout.closeEntry()
                    }
            }
        }
        logger.lifecycle("Stripped ${qnnDuplicates.size} duplicate QNN libs -> $geniexAar")
    }
}
if (!geniexAar.exists()) {
    throw GradleException("GenieX AAR not found at $geniexAar. Vendor geniex-android-$geniexVersion-nodup.aar under app/geniex/ or fix the download URL.")
}

dependencies {
    // Compose BOM
    val composeBom = platform("androidx.compose:compose-bom:$composeBomVersion")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.compose.runtime:runtime-livedata")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.foundation:foundation-layout")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.animation:animation-core")
    implementation("androidx.activity:activity-compose:$activityComposeVersion")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:$lifecycleVersion")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:$lifecycleVersion")
    implementation("androidx.core:core-ktx:$coreKtxVersion")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:$coroutinesVersion")
    // Material Components for View-based themes
    implementation("com.google.android.material:material:1.12.0")

    // Chat19: the old LiteRT-LM (LFM3 Omni) engine is gone. The app runs the
    // staged GenieX Qwen3-1.7B QAIRT bundle only; litertlm-* deps removed.
    implementation("com.qualcomm.qti:qnn-runtime:2.52.0")
    // Transitive deps of the GenieX SDK AAR
    implementation("com.google.code.gson:gson:2.14.0")

    // GenieX SDK (Qualcomm AI Engine Direct / QAIRT + llama.cpp) for the Qwen3-VL-4B
    // QAIRT bundle. AAR prepared above with duplicate QNN libs removed.
    implementation(files(geniexAar))
    // Shizuku API for privileged device actions (MIT License)
    implementation("dev.rikka.shizuku:api:$shizukuVersion")
    implementation("dev.rikka.shizuku:provider:$shizukuVersion")
    implementation("com.jakewharton.timber:timber:5.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    // Debug
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.compose.ui:ui-test-manifest")
}