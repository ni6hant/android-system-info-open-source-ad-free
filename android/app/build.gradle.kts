// App module build file — pure Android (no Flutter, no dependencies).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

// Release signing credentials live in android/key.properties (git-ignored,
// never committed). If the file is absent the release build is unsigned,
// so a fresh clone can still build and run debug builds.
val keyPropertiesFile = rootProject.file("key.properties")
val keyProperties = Properties()
if (keyPropertiesFile.exists()) {
    keyProperties.load(keyPropertiesFile.inputStream())
}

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

    signingConfigs {
        if (keyPropertiesFile.exists()) {
            create("release") {
                keyAlias = keyProperties["keyAlias"] as String
                keyPassword = keyProperties["keyPassword"] as String
                storeFile = file(keyProperties["storeFile"] as String)
                storePassword = keyProperties["storePassword"] as String
            }
        }
    }

    buildTypes {
        release {
            if (keyPropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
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
