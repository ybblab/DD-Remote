// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val repo = rootProject.file("../..")

android {
    namespace = "com.ybblab.ddremote.controller"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.ybblab.ddremote.controller"
        minSdk = 26
        resourceConfigurations += listOf("en", "zh")
        targetSdk = 35
        versionCode = 10
        // One version for every platform, kept in the repository's VERSION file.
        versionName = File(repo, "VERSION").readText().trim()
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    // Release builds are signed with the key named in the environment, as the host's are.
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
}

// Licences for what the APK ships: the repository's own and the core's Go modules. The core reads them from files.
val licenseAssets = layout.buildDirectory.dir("generated/licenseAssets")
val copyLicenseAssets = tasks.register<Copy>("copyLicenseAssets") {
    from(File(repo, "LICENSE"), File(repo, "NOTICE"), File(repo, "controller/core/mobile/THIRD_PARTY_LICENSES.txt"))
    into(licenseAssets.map { it.dir("licenses") })
}
android.sourceSets.getByName("main").assets.srcDir(licenseAssets)
android.sourceSets.getByName("main").java.srcDir(File(repo, "host/android/shared-updates/src/main/java"))
android.sourceSets.getByName("main").res.srcDir(File(repo, "host/android/shared-updates/src/main/res"))
tasks.named("preBuild") { dependsOn(copyLicenseAssets) }

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    // The shared core, bound by gomobile (scripts/build-android-controller.sh builds it first).
    implementation(files(File(repo, "build/android-core/ddcore.aar")))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.biometric)
}
