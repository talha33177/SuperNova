plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.supernova.assistant"
    // Compose 1.13 needs Android SDK 37.1 or newer, so compile against 37.2 (Android 17 with its latest additions).
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.supernova.assistant"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1-lab"

        // The wake-word engine ships native code for several kinds of phones; keep only 64-bit ARM
        // (your Galaxy M62) so the app stays small.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // Screenshot tests render the screens on the PC (Robolectric), with the app's real resources.
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.systemProperty("roborazzi.test.record", "true") }
        }
    }
}

dependencies {
    implementation(project(":brain"))
    // Offline "Hey Nova" detection (sherpa-onnx v2.0.3, Apache-2.0), from its GitHub release.
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp) // Gemini Live (WebSocket)
    implementation(libs.kotlinx.serialization.json)

    // Screenshots of the screens, made on the PC: ./gradlew :app:testDebugUnitTest (see ScreenshotTest).
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.androidx.test.core)
}
