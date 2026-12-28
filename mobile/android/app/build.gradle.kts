import java.util.Properties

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

// Release signing comes from android/key.properties (ignored by git) or the environment.
val keyProperties = Properties().apply {
    val file = rootProject.file("key.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
fun signingValue(property: String, env: String): String? =
    keyProperties.getProperty(property) ?: System.getenv(env)
val releaseStore = signingValue("storeFile", "BUMI_KEYSTORE_FILE")
val releaseStorePassword = signingValue("storePassword", "BUMI_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "BUMI_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "BUMI_KEY_PASSWORD")
val canSignRelease =
    listOf(releaseStore, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { !it.isNullOrBlank() }

// A release is never signed with the debug key, and never left unsigned by accident.
gradle.taskGraph.whenReady {
    val wantsRelease = allTasks.any {
        it.project == project && (it.name == "assembleRelease" || it.name == "bundleRelease")
    }
    if (wantsRelease && !canSignRelease) {
        throw GradleException(
            "Release signing is not set up. Create android/key.properties with storeFile, " +
                "storePassword, keyAlias and keyPassword, or set BUMI_KEYSTORE_FILE, " +
                "BUMI_KEYSTORE_PASSWORD, BUMI_KEY_ALIAS and BUMI_KEY_PASSWORD.",
        )
    }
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

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = rootProject.file(releaseStore!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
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
            signingConfig = signingConfigs.findByName("release")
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
