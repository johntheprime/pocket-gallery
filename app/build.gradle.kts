import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.pocketgallery"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.pocketgallery"
        minSdk = 31
        targetSdk = 34
        // versionName: semantic versioning (MAJOR.MINOR.PATCH). Bump when you ship user-facing changes.
        versionName = "1.33.3"
        // versionCode: must increase for every release APK that should upgrade in-place (same signing key).
        versionCode = 189
        buildConfigField("boolean", "ENABLE_COMPRESS_PROFILING", "false")

        buildConfigField(
            "String",
            "BUILD_DATE",
            "\"${SimpleDateFormat("yyyy-MM-dd HH:mm").format(Date())}\"",
        )

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // Ship per-ABI APKs so a phone only downloads the native libraries it
    // actually runs (ONNX Runtime + bundled ML Kit), instead of all four ABIs.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = false
        }
    }

    signingConfigs {
        create("release") {
            // Same layout as earlier Android template: secrets/keystore.properties, storeFile
            // resolved relative to the properties file's directory.
            val candidate = rootProject.file("secrets/keystore.properties")
            if (!candidate.exists()) return@create
            val p = Properties()
            candidate.inputStream().use { p.load(it) }
            val storeRel = p.getProperty("storeFile") ?: return@create
            val store = candidate.parentFile.resolve(storeRel)
            if (!store.exists()) return@create
            storeFile = store
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias") ?: "pocketgallery"
            keyPassword = p.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
        }
        // Temporary diagnostic build: release-signed so it upgrades in place
        // (no data wipe) but emits compression phase timings to logcat.
        create("profiling") {
            isMinifyEnabled = false
            isShrinkResources = false
            buildConfigField("boolean", "ENABLE_COMPRESS_PROFILING", "true")
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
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
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.5"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2023.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.2")
    implementation("androidx.activity:activity-compose:1.8.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.6.2")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    // ML Kit Task.await() for the OCR engine (phase 3).
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.7.3")

    // ONNX Runtime for offline CLIP embedding (semantic/NL image search). No network.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    // EXIF orientation for OCR box normalization + compression (phases 3–4).
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    // Manual OCR / compress batches: resumable WorkManager jobs (phases 3–4).
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    // Rule condition/action JSON (phase 4); framework-free for JVM tests.
    implementation("com.google.code.gson:gson:2.10.1")

    implementation("io.coil-kt:coil-compose:2.5.0")
    // Video thumbnails in the grid (read-only videos, phase 2).
    implementation("io.coil-kt:coil-video:2.5.0")

    implementation("androidx.datastore:datastore-preferences:1.0.0")

    // OCR engine #1: ML Kit Chinese text recognition, BUNDLED variant.
    // Never switch to "latest"/"thin" — those download models at runtime and
    // this app has no INTERNET permission by design (docs/CONTEXT.md §2).
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
}
