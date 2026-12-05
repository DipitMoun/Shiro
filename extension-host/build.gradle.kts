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

// source-api without its expect declarations (the JVM ones live here) and without
// torrent support, which needs the torrent server.
val sourceApiJvm by tasks.registering(Sync::class) {
    from("../source-api/src/commonMain/kotlin") {
        exclude(
            "**/PreferenceScreen.kt",
            "eu/kanade/tachiyomi/util/RxExtension.kt",
            "eu/kanade/tachiyomi/torrentutils/TorrentUtils.kt",
        )
    }
    into(layout.buildDirectory.dir("generated/source-api-jvm"))
}

// The pure JVM pieces of core:common that extensions call (GET, awaitSuccess, rateLimit...).
val coreCommonJvm by tasks.registering(Sync::class) {
    from("../core/common/src/main/java") {
        include(
            "eu/kanade/tachiyomi/network/Requests.kt",
            "eu/kanade/tachiyomi/network/OkHttpExtensions.kt",
            "eu/kanade/tachiyomi/network/ProgressResponseBody.kt",
            "eu/kanade/tachiyomi/network/ProgressListener.kt",
            "eu/kanade/tachiyomi/network/HttpException.kt",
            "eu/kanade/tachiyomi/network/interceptor/RateLimitInterceptor.kt",
            "eu/kanade/tachiyomi/network/interceptor/SpecificHostRateLimitInterceptor.kt",
            "eu/kanade/tachiyomi/network/interceptor/UserAgentInterceptor.kt",
            "mihon/core/common/extensions/JsonObject.kt",
            "tachiyomi/core/common/util/lang/RxCoroutineBridge.kt",
        )
    }
    into(layout.buildDirectory.dir("generated/core-common-jvm"))
}

sourceSets.main {
    kotlin.srcDir(sourceApiJvm)
    kotlin.srcDir(coreCommonJvm)
}

// Generated and copied code: its warnings are not ours to fix here.
tasks.compileKotlin {
    compilerOptions.suppressWarnings.set(true)
}

dependencies {
    implementation("de.femtopedia.dex2jar:dex-translator:2.4.39")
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
