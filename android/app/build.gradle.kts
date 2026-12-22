// App module build file — pure Android (no Flutter, no dependencies).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Release signing is intentionally NOT configured here: no key material
// lives in this project. Signed builds are produced externally via
// built_version.bat + signing.init.gradle (signing material kept in a
// keystore.properties outside the repo). Plain assembleRelease/bundleRelease
// without the init script stays unsigned, so fresh clones build freely.

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ni6hant.systeminfo"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ni6hant.systeminfo"
        minSdk = 24
        targetSdk = 36
        // Version source of truth (was pubspec.yaml in the Flutter era).
        // Keep versionCode monotonic for Play Store uploads: 14 is the first
        // native (post-Flutter) release; every later upload must exceed it.
        versionCode = 14
        versionName = "2.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Test-only: packaged nowhere in the APK. The app itself has zero runtime deps.
    testImplementation("junit:junit:4.13.2")
}
