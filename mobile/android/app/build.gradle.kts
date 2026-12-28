plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

// Firebase push needs google-services.json from the Firebase console.
// Without it, or with a file made for another app ID, the app still builds and push stays off.
val hasGoogleServices = listOf(
    "google-services.json",
    "src/debug/google-services.json",
    "src/profile/google-services.json",
    "src/release/google-services.json",
).any { file(it).exists() && file(it).readText().contains("\"com.bumi.agropastura.") }
if (hasGoogleServices) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.bumi.agropastura.bumi_mobile"
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        // Build types append .dev (debug/profile) or .prd (release) to match Firebase client configs.
        applicationId = "com.bumi.agropastura"
        // You can update the following values to match your application needs.
        // For more information, see: https://flutter.dev/to/review-gradle-config.
        minSdk = flutter.minSdkVersion
        targetSdk = flutter.targetSdkVersion
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".dev"
        }
        maybeCreate("profile").apply {
            applicationIdSuffix = ".dev"
        }
        release {
            applicationIdSuffix = ".prd"
            // TODO: Add your own signing config for the release build.
            // Signing with the debug keys for now, so `flutter run --release` works.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}
