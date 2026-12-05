// Desktop only: the Android classes that extensions and source-api's jvm target call
// (android.content.Context, SharedPreferences, androidx.preference.*, logcat...), written
// for the plain JVM. Android never depends on this module.
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    `java-library`
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(kotlinx.serialization.json)
}
