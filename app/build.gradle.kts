import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Firebase is optional for local development. The google-services plugin hard-fails
// the build when app/google-services.json is missing, and that file is git-ignored,
// so a clean clone could never build. Apply the plugin only when the file is there.
// Without it the app still compiles and runs; email/password and Google sign-in then
// fail at runtime with the message AuthScreens already shows.
val googleServicesConfig = rootProject.file("app/google-services.json")
if (googleServicesConfig.exists()) {
    apply(plugin = "com.google.gms.google-services")
} else {
    logger.lifecycle(
        "google-services.json not found in app/: building without Firebase. " +
            "Sign-in will fail at runtime until it is added.",
    )
}

// Read GEMINI_API_KEY safely from local.properties (git-ignored).
// Defaults to empty string if absent so clean checkouts still build safely.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}
val rawGeminiApiKey = localProperties.getProperty("GEMINI_API_KEY", "").trim()
val escapedGeminiApiKey = rawGeminiApiKey.replace("\\", "\\\\").replace("\"", "\\\"")

val rawSpotifyClientId = localProperties.getProperty("SPOTIFY_CLIENT_ID", "").trim()
val escapedSpotifyClientId = rawSpotifyClientId.replace("\\", "\\\\").replace("\"", "\\\"")
val rawSpotifyRedirectUri = localProperties.getProperty("SPOTIFY_REDIRECT_URI", "ganaai://spotify-callback").trim()
val escapedSpotifyRedirectUri = rawSpotifyRedirectUri.replace("\\", "\\\\").replace("\"", "\\\"")

// Read release signing config safely from keystore.properties (git-ignored).
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}
val hasReleaseKeystore = keystoreProperties.getProperty("storeFile")?.let {
    rootProject.file(it).exists()
} ?: false

android {
    namespace = "com.ganaai.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ganaai.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 6
        versionName = "1.0.5"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "GEMINI_API_KEY", "\"$escapedGeminiApiKey\"")
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$escapedSpotifyClientId\"")
        buildConfigField("String", "SPOTIFY_REDIRECT_URI", "\"$escapedSpotifyRedirectUri\"")
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"https://gana-ai-updates.pages.dev/version.json\"")
        buildConfigField("String", "UPDATE_ALLOWED_HOST", "\"gana-ai-updates.pages.dev\"")

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Never fall back to the debug key: a release build signed with the debug
            // certificate is not installable from Play and cannot be trusted for updates.
            // Without keystore.properties the release APK is left unsigned instead.
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                logger.lifecycle(
                    "keystore.properties not found: the release APK will be unsigned. " +
                        "Add keystore.properties to sign a release build.",
                )
                null
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            // When a release keystore is present the debug APK is signed with the same key, so
            // every APK we hand out carries the same certificate SHA-1 that is registered with
            // Firebase. Without a keystore the ordinary debug key is used as before.
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Navigation Compose
    implementation("androidx.navigation:navigation-compose:2.8.2")

    // Room (local chat history SQLite DB)
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // SQLCipher: encrypts the local chat database with a Keystore-held passphrase
    implementation("net.zetetic:sqlcipher-android:4.6.1")

    // DataStore Preferences (lightweight settings persistence)
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Firebase Authentication & Cloud Firestore (Phase 2 & 3)
    implementation(platform("com.google.firebase:firebase-bom:33.5.1"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    // Credential Manager & Google Identity (native Google Sign-In)
    implementation("androidx.credentials:credentials:1.2.0-rc01")
    implementation("androidx.credentials:credentials-play-services-auth:1.2.0-rc01")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.0")

    // Official Spotify App Remote SDK (requires Gson)
    implementation(files("libs/spotify-app-remote-release-0.8.0.aar"))
    implementation("com.google.code.gson:gson:2.10.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    // Pure-JVM unit tests (no device or Android SDK required to run them).
    testImplementation("junit:junit:4.13.2")

    // Instrumented tests run on an emulator (database encryption migration).
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
