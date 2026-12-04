// Platform interfaces shared by every feature: Android implements them in app,
// the desktop app in desktop. Plain JVM, so nothing here can depend on Android.
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.bundles.test)
    // Aligns kotest's coroutines with the version the app uses.
    testImplementation(kotlinx.coroutines.core)
}

tasks.test {
    useJUnitPlatform()
}
