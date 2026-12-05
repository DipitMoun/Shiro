// Desktop only: runs Aniyomi anime extensions (Android APKs) on the JVM.
// The APK's dex is turned into a jar with dex2jar; the Android classes extensions call
// are written here (android.*, androidx.preference.*). Android never depends on this module.
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    `java-library`
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.add("kotlinx.serialization.ExperimentalSerializationApi")
    }
}

dependencies {
    implementation("de.femtopedia.dex2jar:dex-translator:2.4.39")
    api(projects.core.common)
    api(projects.androidCompat)
    api(projects.sourceApi)
    api(libs.okhttp.core)
    implementation(libs.okhttp.brotli)
    api(libs.okio)
    api(libs.jsoup)
    api(libs.rxjava)
    api(libs.injekt)
    api(aniyomilibs.nanohttpd)
    api(kotlinx.serialization.json)
    implementation(kotlinx.serialization.json.okio)
    api(kotlinx.coroutines.core)
    // @Stable on source-api models; the desktop app already ships Compose runtime.
    implementation("org.jetbrains.compose.runtime:runtime-desktop:1.12.2")

    testImplementation(libs.bundles.test)
    testImplementation(kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
}
