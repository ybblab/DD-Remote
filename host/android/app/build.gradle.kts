// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ybblab.ddremote"
    compileSdk = 35
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "com.ybblab.ddremote"
        // Keep regular builds on Android 13 until the Android 12 restrictions are acceptable.
        minSdk = if (providers.environmentVariable("DDREMOTE_ANDROID12").orNull == "1") 31 else 33
        resourceConfigurations += listOf("en", "zh")
        targetSdk = 35
        versionCode = 11
        // One version for every platform, kept in the repository's VERSION file.
        versionName = rootProject.file("../../VERSION").readText().trim()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild { cmake { targets += "remote_shell" } }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    // The shell launcher runs from the installer-owned native library directory.
    packaging { jniLibs.useLegacyPackaging = true }
    // Release builds are signed with the key named in the environment, so no key ever sits in the repository.
    signingConfigs {
        create("release") {
            System.getenv("DDREMOTE_KEYSTORE")?.let { storeFile = file(it) }
            storePassword = System.getenv("DDREMOTE_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("DDREMOTE_KEY_ALIAS")
            keyPassword = System.getenv("DDREMOTE_KEY_PASSWORD")
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }
    buildTypes {
        release {
            if (System.getenv("DDREMOTE_KEYSTORE") != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        aidl = true
        compose = true
    }
}
// The phone serves the controller page and the shared design assets copied into the APK at build time.
val controllerAssets = layout.buildDirectory.dir("generated/controllerAssets")
val copyControllerAssets = tasks.register<Copy>("copyControllerAssets") {
    from(rootProject.file("../../controller/web"))
    from(rootProject.file("../../design/ui.css"))
    // The page runs inside the controllers, so it shows their icon.
    from(rootProject.file("../../design/logo-controller.svg")) { rename { "logo.svg" } }
    into(controllerAssets.map { it.dir("controller") })
}
android.sourceSets.getByName("main").assets.srcDir(controllerAssets)
// Licences for what the APK ships: the repository's own, the texts in LICENSES/, and the Tailscale helper's modules.
val licenseAssets = layout.buildDirectory.dir("generated/licenseAssets")
val copyLicenseAssets = tasks.register<Copy>("copyLicenseAssets") {
    from(rootProject.file("../../LICENSE"), rootProject.file("../../NOTICE"))
    from(rootProject.file("../../LICENSES")) { exclude("NSIS-Zlib.txt") }
    from(rootProject.file("tsnet/THIRD_PARTY_LICENSES.txt")) { rename { "tsnet-THIRD_PARTY_LICENSES.txt" } }
    into(licenseAssets.map { it.dir("licenses") })
}
android.sourceSets.getByName("main").assets.srcDir(licenseAssets)
android.sourceSets.getByName("main").java.srcDir(rootProject.file("shared-updates/src/main/java"))
android.sourceSets.getByName("main").res.srcDir(rootProject.file("shared-updates/src/main/res"))
tasks.named("preBuild") { dependsOn(copyControllerAssets, copyLicenseAssets) }

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":adb"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.webrtc)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.kotlinx.coroutines.android)
    implementation("com.google.zxing:core:3.5.3")
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
