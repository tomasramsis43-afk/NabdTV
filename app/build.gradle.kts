plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.gms.google-services")
}

// Baseline Profile generation: `gradle -PgenProfile :app:generateBaselineProfile` (CI workflow baseline-profile.yml).
// The result is committed as src/main/baseline-prof.txt, which every normal build already compiles into the APK.
val genProfile = providers.gradleProperty("genProfile").isPresent
if (genProfile) apply(plugin = "androidx.baselineprofile")

android {
    namespace = "com.nabd.tv"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.jolo.tv"   // namespace stays com.nabd.tv (source packages); only the installed app id changes
        minSdk = 24
        targetSdk = 35
        // CI run number keeps versionCode increasing, so each build installs over the previous one.
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = run
        versionName = "2.0.$run"
        // The TMDB key lives only in GitHub Secrets (TMDB_API_KEY), baked in at build time.
        // Nothing secret is stored in the repo, and there is no Settings field for it.
        buildConfigField("String", "TMDB_API_KEY", "\"${System.getenv("TMDB_API_KEY") ?: ""}\"")
    }
    // One fixed key for every build (CI would otherwise generate a new debug key each run,
    // and Android refuses to update an app signed with a different key).
    // The signing key lives only in GitHub Secrets (KEYSTORE_B64 + KEYSTORE_PASS); nothing secret is stored in the repo.
    // Without them (e.g. a local build) the APK falls back to the standard Android debug key.
    val ksPass: String? = System.getenv("KEYSTORE_PASS")?.takeIf { it.isNotBlank() }
    val ksFile = file("nabd-release.jks")
    val canSign = ksPass != null && ksFile.exists()
    signingConfigs {
        if (canSign) {
            create("nabd") {
                storeFile = ksFile
                storePassword = ksPass
                keyAlias = System.getenv("KEYSTORE_ALIAS")?.takeIf { it.isNotBlank() } ?: "jolo"
                keyPassword = ksPass
            }
        }
    }
    buildTypes {
        debug { if (canSign) signingConfig = signingConfigs.getByName("nabd") }
        release {
            if (canSign) signingConfig = signingConfigs.getByName("nabd")
            // The profile generator installs release-type builds on an emulator: they need some signature.
            else if (genProfile) signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

// Export the exact Room schema produced by KSP for each database version.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // 1.9.x is the newest line that still compiles with compileSdk 35 / AGP 8.7 (1.10+ is built against compileSdk 36).
    val media3 = "1.9.4"
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.tv:tv-material:1.0.0")

    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.tvprovider:tvprovider:1.0.0")

    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.zxing:core:3.5.4")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    // Installs the app's Baseline Profile (and the Compose / Media3 library profiles) on sideloaded installs too,
    // where the Play Store would otherwise do it: faster start-up and smoother first scrolling.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    if (genProfile) add("baselineProfile", project(":baselineprofile"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
