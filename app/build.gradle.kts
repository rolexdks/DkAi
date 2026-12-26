plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.dk.videoeditor"
    compileSdk = 35

    defaultConfig {
        // No native code inside the APK any more: the ONNX engine (.so) is downloaded on first use
        // (engine/ml/OrtNative.kt), so one small APK works on every phone.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        applicationId = "com.dk.videoeditor"
        minSdk = 26
        targetSdk = 34
        // CI passes the GitHub Actions run number, so every new build has a higher versionCode
        // (needed for in-app updates). Local builds stay at 1.
        val ciBuild = System.getenv("DK_BUILD_NUMBER")?.toIntOrNull() ?: 1
        versionCode = ciBuild
        versionName = "1.0.$ciBuild"
        // Repo whose GitHub Releases the in-app updater checks
        buildConfigField("String", "UPDATE_REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: "rolexdks/DkAi"}\"")
        vectorDrawables { useSupportLibrary = true }
    }

    // Fixed release key from GitHub secrets. The SAME key must sign every build,
    // otherwise Android refuses to install the update over the old app.
    val ksFile = System.getenv("DK_KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (ksFile != null) create("dkRelease") {
            storeFile = ksFile
            storePassword = System.getenv("DK_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("DK_KEY_ALIAS")
            keyPassword = System.getenv("DK_KEY_PASSWORD") ?: System.getenv("DK_KEYSTORE_PASSWORD")
        }
    }
    val dkSigning = if (ksFile != null) signingConfigs.getByName("dkRelease") else signingConfigs.getByName("debug")

    buildTypes {
        debug {
            signingConfig = dkSigning
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // CI: fixed DK release key (secrets). Local build without secrets: debug key.
            signingConfig = dkSigning
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.media3.common.util.UnstableApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }
    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
        // ONNX Runtime native files are downloaded when needed (keeps ~31 MB out of the APK)
        jniLibs {
            excludes += listOf("**/libonnxruntime.so", "**/libonnxruntime4j_jni.so")
            // Downloader: libpython.so (launcher) and libqjs.so are run as programs, so they must be
            // real files in the app's native folder (extracted on install), not kept inside the APK.
            useLegacyPackaging = true
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // UI screenshots are only rendered on request: gradle testDebugUnitTest -Pdk.screenshots
            it.systemProperty("dk.screenshots", if (project.hasProperty("dk.screenshots")) "true" else "false")
            it.systemProperty("roborazzi.test.record", "true")
            it.maxHeapSize = "3g"
            System.getProperty("javax.net.ssl.trustStore")?.let { ts -> it.systemProperty("javax.net.ssl.trustStore", ts) }
            System.getProperty("javax.net.ssl.trustStorePassword")?.let { pw -> it.systemProperty("javax.net.ssl.trustStorePassword", pw) }
        }
    }
}

dependencies {
    val media3 = "1.5.1"
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Media3: ExoPlayer (preview) + Transformer (export) + Effect (OpenGL pipeline)
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    // downloader "देखें": watch HLS / DASH streams without downloading
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-common:$media3")

    // On-device ML (free, offline): Subject segmentation from Google Play services (no APK size).
    // The person/selfie model is MediaPipe selfie_segmenter as ONNX, downloaded on first use.
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    // face box for eye contact / face tracking (model comes from Google Play services: no APK size)
    implementation("com.google.android.gms:play-services-mlkit-face-detection:17.1.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    implementation("com.google.guava:guava:33.2.1-android")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    // HD background remover + body tracking: ONNX Runtime (Java API only, native part downloaded)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.20.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.20.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test:runner:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
