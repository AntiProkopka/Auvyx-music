plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val stableSigningFile = file("auvyx-signing.jks")
val stableStorePassword = System.getenv("AUVYX_SIGNING_STORE_PASSWORD") ?: ""
val stableKeyAlias = System.getenv("AUVYX_SIGNING_KEY_ALIAS") ?: ""
val stableKeyPassword = System.getenv("AUVYX_SIGNING_KEY_PASSWORD") ?: ""
val hasStableSigning = stableSigningFile.exists() && stableStorePassword.isNotBlank() &&
    stableKeyAlias.isNotBlank() && stableKeyPassword.isNotBlank()

val spotifyClientId = providers.gradleProperty("auvyx.spotifyClientId")
    .orElse(providers.environmentVariable("AUVYX_SPOTIFY_CLIENT_ID"))
    .getOrElse("").trim()
require(spotifyClientId.isEmpty() || spotifyClientId.matches(Regex("[a-fA-F0-9]{32}"))) {
    "AUVYX_SPOTIFY_CLIENT_ID must be the public Client ID of AUVYX's Spotify application."
}

val providerReview = providers.gradleProperty("auvyx.providerReview").isPresent
val youtubeApiKey = if (providerReview) {
    providers.gradleProperty("auvyx.youtubeApiKey")
        .orElse(providers.environmentVariable("AUVYX_YOUTUBE_API_KEY"))
        .getOrElse("").trim()
} else ""
require(youtubeApiKey.isEmpty() || youtubeApiKey.matches(Regex("[A-Za-z0-9_-]+"))) {
    "AUVYX_YOUTUBE_API_KEY must be an owner-provided YouTube Data API key."
}

android {
    namespace = "com.nexus.music"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.nexus.music"
        minSdk = 29
        targetSdk = 34
        versionCode = 20
        versionName = "Alpha 2.1"
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")
        buildConfigField("String", "YOUTUBE_API_KEY", "\"\"")
    }

    val libraryTest = providers.gradleProperty("auvyx.libraryTest").isPresent

    signingConfigs {
        create("stableCi") {
            storeFile = stableSigningFile
            storePassword = stableStorePassword
            keyAlias = stableKeyAlias
            keyPassword = stableKeyPassword
        }
    }

    buildTypes {
        debug {
            if (providerReview && !libraryTest) {
                buildConfigField("String", "YOUTUBE_API_KEY", "\"$youtubeApiKey\"")
            }
            applicationIdSuffix = when {
                libraryTest -> ".librarytest"
                providerReview -> ".providerreview"
                else -> null
            }
            versionNameSuffix = if (providerReview || libraryTest) " Library Test" else null
            // GitHub Actions uses this only after the owner adds the signing secrets.
            // Without them Android's normal debug key remains the fallback.
            if (hasStableSigning) signingConfig = signingConfigs.getByName("stableCi")
        }
        release {
            isMinifyEnabled = false
            if (hasStableSigning) signingConfig = signingConfigs.getByName("stableCi")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.all {
        it.jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED")
        it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
        it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.14.1")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("dev.chrisbanes.haze:haze:1.7.3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.navigation:navigation-compose:2.8.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")

    implementation("androidx.documentfile:documentfile:1.0.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.8.1")
}
