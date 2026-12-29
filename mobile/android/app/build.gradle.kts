plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

// Release signing (docs/guides/android-release-signing.md, ADR-0048).
//
// The release key belongs to the repository owner and is never in the repository. For a published
// GitHub Release, .github/workflows/release-apk.yml decodes it from the Actions secrets into the
// runner's temp directory and names it here through these four environment variables. Passwords
// come only from the environment: never from a file in the checkout, never from the command line.
val releaseKeyVariables = listOf(
    "ANDROID_KEYSTORE_PATH",
    "ANDROID_KEYSTORE_PASSWORD",
    "ANDROID_KEY_ALIAS",
    "ANDROID_KEY_PASSWORD",
)
val releaseKey: Map<String, String?> = releaseKeyVariables.associateWith { name ->
    providers.environmentVariable(name).orNull?.takeIf { it.isNotEmpty() }
}
val releaseKeyMissing = releaseKey.filterValues { it == null }.keys
val hasReleaseKey = releaseKeyMissing.isEmpty()

// Some but not all: a secret missing or misspelt. That is a mistake to fix, never a reason to fall
// back to the debug key and ship an APK that cannot update the one already on people's phones.
if (!hasReleaseKey && releaseKeyMissing.size < releaseKeyVariables.size) {
    throw GradleException(
        "Release signing is half-configured. Set all of ${releaseKeyVariables.joinToString()}, " +
            "or none of them. Missing: ${releaseKeyMissing.joinToString()}.",
    )
}
// CI's release workflow sets this, so a build that would fall back to the debug key fails there.
if (!hasReleaseKey && providers.environmentVariable("BUDGET_OWL_REQUIRE_RELEASE_KEY").orNull == "true") {
    throw GradleException(
        "BUDGET_OWL_REQUIRE_RELEASE_KEY is set, but the release key is not: set " +
            "${releaseKeyVariables.joinToString()}.",
    )
}
if (hasReleaseKey && !file(releaseKey.getValue("ANDROID_KEYSTORE_PATH")!!).isFile) {
    throw GradleException("ANDROID_KEYSTORE_PATH does not name a readable file.")
}
val buildsRelease = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
if (!hasReleaseKey && buildsRelease) {
    // Printed to the error stream so it shows through Flutter's quiet Gradle output.
    System.err.println(
        """
        |
        |WARNING: Nightjar Budget release build signed with this computer's DEBUG key.
        |  No release key is configured (${releaseKeyVariables.joinToString()}).
        |  This APK cannot update one from GitHub Releases, and theirs cannot update it.
        |  Fine for trying the app on your own phone; never hand it out.
        |  See docs/guides/android-release-signing.md.
        |
        """.trimMargin(),
    )
}

android {
    namespace = "app.nightjar.night_jar"
    // 37, not Flutter's 36: flutter_local_notifications 23 brings androidx.core 1.19, which must be
    // compiled against API 37 (docs/features/mobile-app.md, "Card reminders"). Compile only:
    // minSdk and targetSdk stay Flutter's, so what the app may run on and how it behaves are unchanged.
    compileSdk = 37
    ndkVersion = flutter.ndkVersion

    compileOptions {
        // flutter_local_notifications schedules with java.time, which Android before 8 lacks.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(releaseKey.getValue("ANDROID_KEYSTORE_PATH")!!)
                storePassword = releaseKey.getValue("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = releaseKey.getValue("ANDROID_KEY_ALIAS")
                keyPassword = releaseKey.getValue("ANDROID_KEY_PASSWORD")
            }
        }
    }

    defaultConfig {
        // Permanent. Android lets an APK update an installed app only when this id and the
        // signing certificate both match, so changing either strands every installed phone.
        // Changed once, in 0.10.0, from app.budgetowl.budget_owl (ADR-0091): Google's developer
        // verification refused the old name, so every phone installed this as a new app.
        // This id is registered with Google with the release certificate; never change it again.
        applicationId = "app.nightjar.night_jar"
        // You can update the following values to match your application needs.
        // For more information, see: https://flutter.dev/to/review-gradle-config.
        minSdk = flutter.minSdkVersion
        targetSdk = flutter.targetSdkVersion
        // Uses the version code from pubspec.yaml. When using split APKs, 1000 * ABI_VERSION
        // is added automatically by Flutter. (https://developer.android.com/studio/build/configure-apk-splits#configure-APK-versions)
        // You can force using the value of versionCode by specifying the `-P force-version-code-ignoring-abi=true`
        // flag during build.
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    buildTypes {
        release {
            // The owner's release key when it is configured (CI, for a published Release).
            // Otherwise this computer's debug key, so `flutter run --release` and a local
            // `flutter build apk --release` still work; the warning above says what that means.
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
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

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
}
