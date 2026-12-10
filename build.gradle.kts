plugins {
    id("com.android.application") version "8.7.0" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
    id("com.google.devtools.ksp") version "2.0.20-1.0.25" apply false
    id("com.google.gms.google-services") version "4.4.2" apply false
    // Baseline Profile generation (only applied when -PgenProfile is passed; see .github/workflows/baseline-profile.yml)
    id("com.android.test") version "8.7.0" apply false
    id("androidx.baselineprofile") version "1.3.3" apply false
}
