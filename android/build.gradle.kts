// PebbleKit Android 2 (the watch link) is compiled with Kotlin 2.4 and needs compileSdk 37, so
// these are the versions that library builds with. AGP 9 compiles Kotlin itself; the Kotlin
// plugin is listed only to choose the compiler version and is not applied in app/.
plugins {
    id("com.android.application") version "9.2.1" apply false
    id("org.jetbrains.kotlin.android") version "2.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
    id("com.google.devtools.ksp") version "2.3.16" apply false // generates the Room database code
}
