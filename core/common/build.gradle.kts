import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id("mihon.library")
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

kotlin {
    androidTarget()
    // Desktop app (Compose Desktop). Android never pulls jvmMain.
    jvm()

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain {
            dependencies {
                implementation(projects.i18n)

                api(libs.rxjava)

                api(libs.okhttp.core)
                api(libs.okhttp.logging)
                api(libs.okhttp.brotli)
                api(libs.okhttp.dnsoverhttps)
                api(libs.okio)

                api(kotlinx.coroutines.core)
                api(kotlinx.serialization.json)
                api(kotlinx.serialization.json.okio)

                implementation(libs.jsoup)

                // Sort
                implementation(libs.natural.comparator)
            }
        }
        androidMain {
            dependencies {
                api(libs.logcat)

                implementation(libs.image.decoder)

                implementation(libs.unifile)
                implementation(libs.libarchive)

                api(libs.preferencektx)

                // JavaScript engine
                implementation(libs.bundles.js.engine)

                // FFmpeg-kit
                implementation(aniyomilibs.ffmpeg.kit)

                // TorrServer
                implementation(aniyomilibs.torrserver)
            }
        }
        jvmTest {
            dependencies {
                implementation(libs.bundles.test)
            }
        }
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    compilerOptions {
        freeCompilerArgs.addAll(
            "-Xexpect-actual-classes",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
}

android {
    namespace = "eu.kanade.tachiyomi.core.common"
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
}
