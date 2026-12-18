plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Version scheme (see RELEASING.md in the repository root): versionName is set by hand, the
// build number is the git commit count. It is also the versionCode, so it always increases.
fun git(vararg args: String): String? = try {
    providers.exec { commandLine("git", *args) }.standardOutput.asText.get().trim()
} catch (_: Exception) {
    null
}
val gitBuildNumber = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1
val gitCommit = git("rev-parse", "--short=7", "HEAD") ?: "unknown"

android {
    namespace = "io.github.nanne118.noise_android"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.nanne118.noise_android"
        minSdk = 29
        targetSdk = 35
        versionCode = gitBuildNumber
        versionName = "0.2.0"
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.room:room-ktx:2.8.5")
    implementation("androidx.room:room-runtime:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("io.rebble.pebblekit2:client:1.3.2") // link to the watch, through the Pebble app

    testImplementation("junit:junit:4.13.2")
}
